package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.SbpDraft
import ru.nasmenu.core.domain.WalletText
import ru.nasmenu.core.model.MethodStatus
import ru.nasmenu.core.model.PaymentMethod
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletTransaction
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/**
 * Кошелёк: у исполнителя — выплаты и способы выплат (СБП, карта), у компании — баланс, карты для оплаты смен
 * и пополнение по счёту. Ссылки на страницы ввода карты экран открывает в браузере ([externalUrl]).
 *
 * @param apiBase адрес API: страница ввода карты для выплат должна быть на нём.
 * @param debugLinks отладочная сборка: тестовый платёжный провайдер и сервер в локальной сети.
 */
class WalletModel(
    private val api: SmenaApi,
    private val apiBase: String,
    private val debugLinks: Boolean = false,
) {
    var wallet: Wallet? by mutableStateOf(null)
        private set
    /** История: первая страница из `GET /wallet`, дальше — по кнопке «Показать ещё». */
    val transactions = mutableStateListOf<WalletTransaction>()
    var hasMore by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)
    /** Способ, над которым идёт действие (сделать основным, удалить). */
    var busyMethodId: Int? by mutableStateOf(null)
        private set
    /** Страница ввода или подтверждения карты — экран открывает её и сбрасывает. */
    var externalUrl: String? by mutableStateOf(null)
    /** Ждём, пока карту подтвердят в браузере: после возврата в приложение обновляем кошелёк. */
    var awaitingCard by mutableStateOf(false)
        private set

    // Форма СБП
    var banks: List<String> by mutableStateOf(emptyList())
        private set
    var sbp by mutableStateOf(SbpDraft())
    var sbpIssues: Map<String, String> by mutableStateOf(emptyMap())
        private set

    // Пополнение по счёту
    var topupText by mutableStateOf("")
    var topupIssue: String? by mutableStateOf(null)
        private set
    /** Открытый счёт с реквизитами (после выставления или по нажатию в списке). */
    var openedTopup: Topup? by mutableStateOf(null)

    val hasPendingMethods: Boolean get() = wallet?.methods?.any { it.status == MethodStatus.PENDING } == true

    /** Исполнитель: выплаты, которые можно забрать сразу («Получить сейчас»), не дожидаясь обычного срока. */
    val instantPayouts = mutableStateListOf<Payout>()

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val loaded = attempt({ api.wallet() }) { errorMessage = it.userMessage } ?: return
            apply(loaded)
            if (loaded.isWorker) loadInstant()
        } finally {
            isLoading = false
        }
    }

    private fun apply(loaded: Wallet) {
        wallet = loaded
        transactions.clear()
        transactions.addAll(loaded.transactions)
        // Сервер отдаёт до 20 последних операций; полная история — постранично.
        hasMore = loaded.transactions.size >= FIRST_PAGE
        openedTopup = openedTopup?.let { opened -> loaded.topups.firstOrNull { it.id == opened.id } ?: opened }
    }

    /** Выплаты для «Получить сейчас»; старый сервер их не помечает — список останется пустым. */
    private suspend fun loadInstant() {
        val earnings = attempt({ api.earnings() }) {} ?: return
        instantPayouts.clear()
        instantPayouts.addAll(earnings.recent.filter { it.canInstant })
    }

    /** «Получить сейчас»: выплата уходит сразу, удержание — 1 % (у «Надёжных» — бесплатно). */
    suspend fun takeNow(payout: Payout) {
        val result = attempt({ api.instantPayout(payout.id) }) { notice = Notice.error(it) } ?: return
        notice = when {
            result.status == ru.nasmenu.core.model.PayoutStatus.PAID ->
                Notice("Выплата отправлена: ${ru.nasmenu.core.domain.Format.money(result.net)}" +
                    (if (result.instantFee > 0) " (удержано ${ru.nasmenu.core.domain.Format.money(result.instantFee)})." else "."))
            result.error != null -> Notice(result.error ?: "", Notice.Style.ERROR)
            else -> Notice("Выплата уйдёт в ближайшие минуты.", Notice.Style.INFO)
        }
        load()
    }

    suspend fun loadMore() {
        if (!hasMore) return
        val page = attempt({ api.walletTransactions(offset = transactions.size, limit = PAGE) }) { notice = Notice.error(it) } ?: return
        val known = transactions.map { it.id }.toSet()
        transactions.addAll(page.items.filter { it.id !in known })
        hasMore = page.hasMore
    }

    /** После возврата из браузера: карта подтверждена — обновить список. */
    suspend fun onResume() {
        if (!awaitingCard && !hasPendingMethods) return
        awaitingCard = false
        load()
    }

    // region Исполнитель: способы выплат

    suspend fun prepareSbp() {
        sbpIssues = emptyMap()
        if (banks.isEmpty()) banks = attempt({ api.sbpBanks() }) { notice = Notice.error(it) } ?: return
    }

    /** Добавить номер для СБП. `true` — добавлен (лист можно закрыть). */
    suspend fun addSbp(): Boolean {
        val issues = sbp.issues()
        sbpIssues = issues
        if (issues.isNotEmpty()) return false
        val phone = requireNotNull(sbp.normalizedPhone)
        val method = attempt({ api.addSbpPayout(phone, sbp.bank) }) { error ->
            val server = error as? ApiError.Server
            if (server != null && server.details.isNotEmpty()) {
                sbpIssues = server.details.associate { it.field.substringAfterLast('.') to it.message }
            } else {
                notice = Notice.error(error)
            }
        } ?: return false
        sbp = SbpDraft()
        notice = Notice("Добавлено: ${method.title}. Выплаты придут по СБП на этот номер.")
        load()
        return true
    }

    /** Карта для выплат: страница с виджетом платёжного партнёра на сервере API. */
    suspend fun addPayoutCard() {
        val link = attempt({ api.startPayoutCard() }) { notice = Notice.error(it) } ?: return
        val url = link.url
        if (url == null) {
            notice = Notice("Карта сохранена: ${link.method.title}.")
            load()
            return
        }
        if (!SafeLinks.isCardFormUrl(url, apiBase, allowHttp = debugLinks)) {
            notice = Notice("Сервер вернул некорректную ссылку на страницу карты. Обратитесь в поддержку.", Notice.Style.ERROR)
            return
        }
        awaitingCard = true
        externalUrl = url
    }

    // endregion
    // region Компания: карты и пополнение

    /** Привязать карту для оплаты смен: подтверждение на странице платёжного партнёра. */
    suspend fun addPaymentCard() {
        val method = attempt({ api.startCardBinding() }) { notice = Notice.error(it) } ?: return
        openConfirmation(method) ?: run {
            notice = Notice("Карта сохранена: ${method.title}.")
            load()
        }
    }

    /** Продолжить подтверждение карты, если пользователь закрыл страницу. */
    fun continueConfirmation(method: PaymentMethod) {
        if (openConfirmation(method) == null) notice = Notice("Ссылка на подтверждение устарела — удалите карту и добавьте снова.", Notice.Style.INFO)
    }

    private fun openConfirmation(method: PaymentMethod): Unit? {
        val url = method.confirmationUrl?.takeIf { method.status == MethodStatus.PENDING } ?: return null
        if (!SafeLinks.isPaymentUrl(url, allowAnyHttpsHost = debugLinks)) {
            notice = Notice("Сервер вернул некорректную ссылку на подтверждение карты. Обратитесь в поддержку.", Notice.Style.ERROR)
            return Unit
        }
        awaitingCard = true
        externalUrl = url
        return Unit
    }

    /** Выставить счёт на пополнение. `true` — счёт создан и открыт. */
    suspend fun createTopup(): Boolean {
        val min = wallet?.topupMin ?: 1000
        val amount = WalletText.parseAmount(topupText)
        topupIssue = WalletText.topupIssue(amount, min)
        if (topupIssue != null || amount == null) return false
        val topup = attempt({ api.createTopup(amount) }) { error ->
            val server = error as? ApiError.Server
            if (server?.details?.isNotEmpty() == true) topupIssue = server.details.first().message else notice = Notice.error(error)
        } ?: return false
        topupText = ""
        openedTopup = topup
        load()
        return true
    }

    /** Счёт в PDF: ссылка с сервера открывается в браузере. */
    suspend fun openInvoicePdf(topup: Topup) {
        val id = topup.documentId ?: return
        val link = attempt({ api.documentLink(id) }) { notice = Notice.error(it) } ?: return
        val url = SafeLinks.documentUrl(link.url, apiBase, allowHttp = debugLinks)
        if (url == null) {
            notice = Notice("Сервер вернул некорректную ссылку на счёт. Обратитесь в поддержку.", Notice.Style.ERROR)
            return
        }
        externalUrl = url
    }

    suspend fun cancelTopup(topup: Topup) {
        if (topup.status != TopupStatus.AWAITING) return
        val cancelled = attempt({ api.cancelTopup(topup.id) }) { notice = Notice.error(it) } ?: return
        openedTopup = null
        notice = Notice("Счёт ${cancelled.number} отменён.", Notice.Style.INFO)
        load()
    }

    // endregion
    // region Общие действия со способами

    suspend fun makeDefault(method: PaymentMethod) {
        if (method.isDefault || busyMethodId != null) return
        busyMethodId = method.id
        try {
            attempt({ api.setDefaultMethod(method.id) }) { notice = Notice.error(it) } ?: return
            notice = Notice("Основной способ: ${method.title}.")
            load()
        } finally {
            busyMethodId = null
        }
    }

    suspend fun remove(method: PaymentMethod) {
        if (busyMethodId != null) return
        busyMethodId = method.id
        try {
            attempt({ api.removeMethod(method.id) }) { notice = Notice.error(it) } ?: return
            notice = Notice("Удалено: ${method.title}.", Notice.Style.INFO)
            load()
        } finally {
            busyMethodId = null
        }
    }

    // endregion

    companion object {
        const val FIRST_PAGE = 20
        const val PAGE = 50
    }
}
