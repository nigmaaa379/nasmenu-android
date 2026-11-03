package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.summary
import ru.nasmenu.core.model.AdminDispute
import ru.nasmenu.core.model.AdminPayout
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.AdminUser
import ru.nasmenu.core.model.DisputeScope
import ru.nasmenu.core.model.PendingPayouts
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/** Панель администратора: статистика, проверка компаний, выплаты, блокировки. */
class AdminModel(private val api: SmenaApi) {
    var stats: AdminStats? by mutableStateOf(null)
        private set
    val employers = mutableStateListOf<AdminUser>()
    var payouts by mutableStateOf(PendingPayouts(emptyList(), 0, 0))
        private set
    /** Открытые споры: деньги по записи заморожены до решения. */
    val disputes = mutableStateListOf<AdminDispute>()
    /** Счета на пополнение баланса, которые ждут поступления денег. */
    val topups = mutableStateListOf<Topup>()
    /** Обращения в поддержку, которые ждут ответа (`null` — сервер без поддержки). */
    var supportOpen: Int? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    private val busyIds = mutableStateMapOf<String, Unit>()
    var userIdDraft by mutableStateOf("")
    var notice: Notice? by mutableStateOf(null)

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val loaded = attempt({
                coroutineScope {
                    val s = async { api.adminStats() }
                    val e = async { api.pendingEmployers() }
                    val p = async { api.pendingPayouts() }
                    val d = async { api.adminDisputes(DisputeScope.OPEN) }
                    // Пополнение по счёту может быть выключено на сервере — панель грузится и без него.
                    val t = async { quietly { api.adminTopups() } ?: emptyList() }
                    val h = async { quietly { api.adminSupport(SupportStatus.OPEN).open } }
                    Loaded(s.await(), e.await(), p.await(), d.await().items, t.await(), h.await())
                }
            }) { errorMessage = it.userMessage } ?: return
            stats = loaded.stats
            employers.clear()
            employers.addAll(loaded.employers)
            payouts = loaded.payouts
            disputes.clear()
            disputes.addAll(loaded.disputes)
            topups.clear()
            topups.addAll(loaded.topups)
            supportOpen = loaded.supportOpen
        } finally {
            isLoading = false
        }
    }

    suspend fun verify(user: AdminUser) {
        perform("employer-${user.id}") { api.verifyEmployer(user.id) } ?: return
        employers.removeAll { it.id == user.id }
        notice = Notice("Компания «${user.companyName ?: user.fullName}» проверена.")
        refreshStats()
    }

    suspend fun reject(user: AdminUser) {
        perform("employer-${user.id}") { api.rejectEmployer(user.id) } ?: return
        employers.removeAll { it.id == user.id }
        notice = Notice("Заявка отклонена.", Notice.Style.INFO)
        refreshStats()
    }

    suspend fun markPaid(payout: AdminPayout) {
        perform("payout-${payout.id}") { api.markPayoutPaid(payout.id) } ?: return
        val remaining = payouts.items.filter { it.id != payout.id }
        payouts = PendingPayouts(remaining, remaining.size, remaining.sumOf { it.amount })
        notice = Notice("Выплата ${Format.money(payout.amount)} отмечена.")
        refreshStats()
    }

    /** Блокировка по Telegram ID из поля ввода. */
    suspend fun setBlocked(blocked: Boolean) {
        val id = userIdDraft.filter { it.isDigit() }.toLongOrNull()
        if (id == null || id <= 0) {
            notice = Notice("Введите Telegram ID пользователя (только цифры).", Notice.Style.ERROR)
            return
        }
        val user = perform("user-$id") { api.setBlocked(id, blocked) } ?: return
        userIdDraft = ""
        notice = Notice("${user.companyName ?: user.fullName}: ${if (blocked) "заблокирован" else "разблокирован"}.")
        refreshStats()
    }

    /** Решение спора: сколько из оплаты смены получает исполнитель, остальное вернётся работодателю. */
    suspend fun resolve(dispute: AdminDispute, workerAmount: Int, comment: String): Boolean {
        val resolved = perform("dispute-${dispute.id}") { api.resolveDispute(dispute.id, workerAmount, comment) } ?: return false
        disputes.removeAll { it.id == dispute.id }
        notice = Notice(resolved.dispute.summary(resolved.shift.pay) + ".")
        refreshStats()
        quietly { api.pendingPayouts() }?.let { payouts = it }
        return true
    }

    /** Зачислить пополнение: деньги по счёту пришли на номинальный счёт (сверено с выпиской). */
    suspend fun confirmTopup(topup: Topup, bankRef: String): Boolean {
        val paid = perform("topup-${topup.id}") { api.confirmTopup(topup.id, bankRef.trim()) } ?: return false
        topups.removeAll { it.id == topup.id }
        notice = Notice("Счёт ${paid.number}: ${Format.money(paid.amount)} зачислено на баланс компании.")
        return true
    }

    fun isBusy(key: String): Boolean = key in busyIds

    private data class Loaded(
        val stats: AdminStats,
        val employers: List<AdminUser>,
        val payouts: PendingPayouts,
        val disputes: List<AdminDispute>,
        val topups: List<Topup>,
        val supportOpen: Int?,
    )

    private suspend fun refreshStats() {
        quietly { api.adminStats() }?.let { stats = it }
    }

    private suspend fun <T> perform(key: String, operation: suspend () -> T): T? {
        if (key in busyIds) return null
        busyIds[key] = Unit
        try {
            return attempt(operation) { notice = Notice.error(it) }
        } finally {
            busyIds.remove(key)
        }
    }
}
