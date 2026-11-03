package ru.nasmenu.app.feature

import ru.nasmenu.core.domain.Pricing
import ru.nasmenu.core.model.PriceBreakdown
import ru.nasmenu.core.model.Subscription
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.FundingOption
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.RosterActions
import ru.nasmenu.core.domain.canBeCancelledByOwner
import ru.nasmenu.core.domain.issues
import ru.nasmenu.core.domain.trimmed
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.City
import ru.nasmenu.core.model.EscrowRules
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingState
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.Rules
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftCancellation
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletMeta
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** Смены работодателя: предстоящие и прошедшие. */
class EmployerShiftsModel(private val api: SmenaApi, private val now: () -> Instant = Instant::now) {
    val upcoming = mutableStateListOf<Shift>()
    val past = mutableStateListOf<Shift>()
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val all = attempt({ api.myShifts(includePast = true) }) { errorMessage = it.userMessage } ?: return
            val moment = now()
            upcoming.clear()
            upcoming.addAll(all.filter { it.endsAt > moment }.sortedBy { it.startsAt })
            past.clear()
            past.addAll(all.filter { it.endsAt <= moment }.sortedByDescending { it.startsAt })
        } finally {
            isLoading = false
            hasLoaded = true
        }
    }

    fun insert(shift: Shift) {
        upcoming.removeAll { it.id == shift.id }
        upcoming.add(shift)
        upcoming.sortBy { it.startsAt }
    }

    fun replace(shift: Shift) {
        upcoming.indexOfFirst { it.id == shift.id }.takeIf { it >= 0 }?.let { upcoming[it] = shift }
        past.indexOfFirst { it.id == shift.id }.takeIf { it >= 0 }?.let { past[it] = shift }
    }
}

/** Форма новой смены. Ошибки показываются после первой попытки публикации и обновляются на лету. */
class ShiftFormModel(
    private val api: SmenaApi,
    val meta: Meta,
    city: String,
    private val now: () -> Instant = Instant::now,
    /** Тариф компании из профиля: ставки комиссии и опций. */
    val tariff: Subscription? = null,
) {
    var title by mutableStateOf("")
    var category by mutableStateOf(meta.categories.firstOrNull()?.code ?: "")
    private var cityState by mutableStateOf("")
    var city: String
        get() = cityState
        set(value) {
            val changed = value != cityState
            cityState = value
            if (changed) useCityCenter()
        }
    var address by mutableStateOf("")
    var lat by mutableStateOf(0.0)
    var lon by mutableStateOf(0.0)
    var startsAt: Instant by mutableStateOf(Instant.EPOCH)
        private set
    var endsAt: Instant by mutableStateOf(Instant.EPOCH)
    var pay by mutableStateOf(2500)
    var slots by mutableStateOf(1)
    var description by mutableStateOf("")
    /** Гарантия выхода: замена или возврат денег, если исполнитель не пришёл. */
    var guarantee by mutableStateOf(false)
    /** «Срочно»: смена поднята в ленте и разослана сразу. */
    var urgent by mutableStateOf(false)
    /** Страховка от несчастного случая для каждого исполнителя. */
    var insurance by mutableStateOf(false)
    /** Только своей команде — по ставке команды. */
    var teamOnly by mutableStateOf(false)
    var showIssues by mutableStateOf(false)
        private set
    var isSubmitting by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set

    init {
        val place = meta.city(city) ?: meta.cities.firstOrNull()
        cityState = place?.name ?: city
        lat = place?.lat ?: 0.0
        lon = place?.lon ?: 0.0
        // По умолчанию — завтра с 9:00 до 17:00 по Москве.
        val tomorrow = MoscowTime.zoned(now()).truncatedTo(ChronoUnit.DAYS).plusDays(1)
        startsAt = tomorrow.plusHours(9).toInstant()
        endsAt = tomorrow.plusHours(17).toInstant()
    }

    /** Тарифы и опции включены на сервере (иначе — одна комиссия `escrow.fee_pct`). */
    val tariffsEnabled: Boolean get() = meta.pricing.enabled
    val rates: Pricing.Rates
        get() = if (tariffsEnabled) Pricing.rates(meta.pricing, tariff) else Pricing.flat(meta.escrow.feePct)
    /** На тарифе «Сеть» гарантия входит в тариф. */
    val guaranteeIncluded: Boolean get() = tariffsEnabled && rates.guaranteeIncluded
    /** Цена смены: выплаты, комиссия по ставке новой пары (или команды), опции, НДС. */
    val breakdown: PriceBreakdown
        get() = Pricing.quote(pay, slots, guarantee || guaranteeIncluded, urgent, insurance, teamOnly, rates)

    val draft: ShiftDraft
        get() = ShiftDraft(title = title, category = category, city = city, address = address, lat = lat, lon = lon,
            startsAt = startsAt, endsAt = endsAt, pay = pay, slots = slots, description = description,
            guarantee = tariffsEnabled && (guarantee || guaranteeIncluded), urgent = tariffsEnabled && urgent,
            insurance = tariffsEnabled && insurance, audience = if (teamOnly) "team" else "all")

    val issues: Map<String, String> get() = if (showIssues) draft.issues(meta, now()) else emptyMap()

    val hours: Double get() = max(0.0, Duration.between(startsAt, endsAt).seconds / 3600.0)
    val hourlyPay: Int get() = if (hours > 0) (pay / hours).roundToInt() else 0
    /** Смену нужно оплатить заранее — исполнители увидят её после оплаты. */
    val needsPrepayment: Boolean get() = meta.escrow.enabled && meta.escrow.required
    /** Сколько внести за смену: оплата × места + комиссия сервиса. */
    val prepaymentTotal: Int
        get() {
            if (tariffsEnabled) return breakdown.total
            val amount = pay * slots
            return amount + (amount * meta.escrow.feePct / 100.0).roundToInt()
        }
    val cityCenter: City? get() = meta.city(city)
    val hasEdits: Boolean get() = title.isNotEmpty() || address.isNotEmpty() || description.isNotEmpty()

    fun useCityCenter() {
        val center = meta.city(city) ?: return
        lat = center.lat
        lon = center.lon
    }

    /** Новое начало: окончание сдвигается вместе с ним, длительность сохраняется (как в iOS). */
    fun moveStart(to: Instant) {
        val shift = Duration.between(startsAt, to)
        startsAt = to
        endsAt = endsAt.plus(shift)
    }

    suspend fun submit(): Shift? {
        if (isSubmitting) return null
        showIssues = true
        errorMessage = null
        val current = draft.trimmed()
        if (current.issues(meta, now()).isNotEmpty()) {
            errorMessage = "Исправьте отмеченные поля."
            return null
        }
        isSubmitting = true
        try {
            return attempt({ api.createShift(current) }) { errorMessage = it.userMessage }
        } finally {
            isSubmitting = false
        }
    }
}

/** Состав смены для работодателя: подтверждение, невыход, оценка, отмена смены. */
class RosterModel(
    private val api: SmenaApi,
    shift: Shift,
    private val rules: Rules,
    private val now: () -> Instant = Instant::now,
    private val escrow: EscrowRules = EscrowRules(),
    private val walletMeta: WalletMeta = WalletMeta(),
) {
    /** Через сколько часов после конца смены оплата уходит исполнителю без подтверждения. */
    val autoReleaseH: Int get() = escrow.autoReleaseH
    var shift by mutableStateOf(shift)
        private set
    val entries = mutableStateListOf<RosterEntry>()
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var busyId: Int? by mutableStateOf(null)
        private set
    var isCancelling by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)

    fun actions(entry: RosterEntry): RosterActions = RosterActions.of(entry, shift, rules, now())

    /** Идёт создание платежа или проверка статуса оплаты. */
    var isFunding by mutableStateOf(false)
        private set
    /** Страница оплаты у платёжного партнёра — экран открывает её в браузере и сбрасывает. */
    var paymentUrl: String? by mutableStateOf(null)

    val funding: Funding? get() = shift.funding

    /** Оплату можно внести, пока смена открыта и не началась. */
    val canPay: Boolean
        get() = funding?.let { it.status == FundingStatus.UNFUNDED || it.status == FundingStatus.PENDING } == true &&
            shift.canBeCancelledByOwner(now())

    val canCancelShift: Boolean get() = shift.canBeCancelledByOwner(now())

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val loaded = attempt({
                coroutineScope {
                    val detail = async { api.shift(shift.id) }
                    val roster = async { api.roster(shift.id) }
                    detail.await() to roster.await()
                }
            }) { errorMessage = it.userMessage } ?: return
            shift = loaded.first.shift
            entries.clear()
            entries.addAll(loaded.second)
            if (wallet == null) loadWallet()
        } finally {
            isLoading = false
            hasLoaded = true
        }
    }

    suspend fun confirm(entry: RosterEntry) {
        val record = perform(entry) { api.confirm(entry.id) } ?: return
        update(entry.id) { it.with(record) }
        val escrow = record.escrow
        notice = when {
            escrow?.status == EscrowStatus.PAID -> Notice("Смена подтверждена — ${Format.money(escrow.amount)} отправлены исполнителю по СБП.")
            escrow?.payoutError != null -> Notice("Смена подтверждена. Выплата задерживается: ${escrow.payoutError}.", Notice.Style.INFO)
            escrow != null -> Notice("Смена подтверждена — выплата исполнителю в пути.")
            else -> Notice("Смена подтверждена — исполнителю начислена оплата.")
        }
    }

    /** Спор по записи: оплата замораживается до решения поддержки. */
    suspend fun openDispute(entry: RosterEntry, reason: String, comment: String): Boolean {
        val opened = perform(entry) { api.openDispute(entry.id, reason, comment) } ?: return false
        update(entry.id) {
            it.copy(status = opened.bookingStatus, dispute = opened.dispute, escrow = opened.escrow ?: it.escrow, canDispute = opened.canDispute)
        }
        notice = Notice("Спор открыт. Оплата заморожена — поддержка свяжется с вами и исполнителем.", Notice.Style.INFO)
        return true
    }

    /** Кошелёк компании: сохранённые карты и баланс для оплаты смены. `null` — только страница оплаты. */
    var wallet: Wallet? by mutableStateOf(null)
        private set
    /** Выбранный способ оплаты ([FundingOption.key]); `null` — предложенный по умолчанию. */
    var selectedKey: String? by mutableStateOf(null)

    val fundingOptions: List<FundingOption>
        get() = funding?.let { FundingOption.of(it, wallet) } ?: emptyList()

    val selectedOption: FundingOption?
        get() = fundingOptions.firstOrNull { it.key == selectedKey && it.enabled } ?: FundingOption.preferred(fundingOptions, wallet)

    /** Тихо подгружает кошелёк, если смену ещё не оплатили и на сервере включены карты или пополнение. */
    suspend fun loadWallet() {
        if (!(walletMeta.cards || walletMeta.topups) || funding?.status != FundingStatus.UNFUNDED) return
        wallet = quietly { api.wallet() }
    }

    /** Создать оплату смены выбранным способом. Ссылку на страницу оплаты экран откроет в браузере. */
    suspend fun startFunding(option: FundingOption? = selectedOption) {
        if (isFunding) return
        isFunding = true
        try {
            val source = option?.source ?: FundingSource.CHECKOUT
            val state = attempt({ api.startFunding(shift.id, source, option?.methodId) }) { error ->
                notice = Notice.error(error)
            } ?: return
            apply(state)
            when (state.funding.status) {
                FundingStatus.PENDING -> openPayment(state.funding.confirmationUrl)
                FundingStatus.FUNDED -> {
                    notice = Notice(when (source) {
                        FundingSource.BALANCE -> "Оплачено с баланса компании — смену видят исполнители."
                        FundingSource.CARD -> "Оплачено картой${option?.title?.let { " $it" }.orEmpty()} — смену видят исполнители."
                        FundingSource.CHECKOUT -> "Смена оплачена — теперь её видят исполнители."
                    })
                    wallet = null
                }
                else -> Unit
            }
        } finally {
            isFunding = false
        }
    }

    /** Вернуться на страницу оплаты, начатой раньше (её ссылка уже есть в статусе). */
    suspend fun continuePayment() {
        val url = funding?.confirmationUrl
        if (url != null && funding?.status == FundingStatus.PENDING) openPayment(url) else startFunding(fundingOptions.firstOrNull())
    }

    private fun openPayment(url: String?) {
        // Открываем только страницу платёжного партнёра: ссылка с сервера не должна вести куда угодно.
        if (SafeLinks.isPaymentUrl(url, allowAnyHttpsHost = BuildConfig.DEBUG)) {
            paymentUrl = url
        } else {
            notice = Notice("Сервер вернул некорректную ссылку на оплату. Обратитесь в поддержку.", Notice.Style.ERROR)
        }
    }

    /**
     * Проверить оплату после возврата из браузера: платёжный партнёр подтверждает платёж с задержкой,
     * поэтому опрашиваем статус, пока он «ожидает оплаты» (до [attempts] раз).
     */
    suspend fun refreshFunding(attempts: Int = 10, intervalMs: Long = 3_000) {
        if (isFunding || funding?.status != FundingStatus.PENDING) return
        isFunding = true
        try {
            repeat(attempts) { index ->
                val state = attempt({ api.funding(shift.id) }) { notice = Notice.error(it) } ?: return
                apply(state)
                when (state.funding.status) {
                    FundingStatus.PENDING -> if (index < attempts - 1) delay(intervalMs)
                    FundingStatus.FUNDED -> {
                        notice = Notice("Оплата прошла — смена опубликована для исполнителей.")
                        return
                    }
                    FundingStatus.UNFUNDED -> {
                        notice = Notice("Оплата не прошла или отменена. Попробуйте ещё раз.", Notice.Style.ERROR)
                        return
                    }
                    FundingStatus.SETTLED -> return
                }
            }
        } finally {
            isFunding = false
        }
    }

    private fun apply(state: FundingState) {
        shift = state.shift.copy(funding = state.funding)
    }

    suspend fun markNoShow(entry: RosterEntry) {
        val record = perform(entry) { api.markNoShow(entry.id) } ?: return
        update(entry.id) { it.with(record) }
        notice = Notice("Невыход отмечен.", Notice.Style.INFO)
    }

    suspend fun rate(entry: RosterEntry, score: Int) {
        perform(entry) { api.rate(entry.id, score) } ?: return
        update(entry.id) { it.copy(rated = true) }
        notice = Notice("Оценка сохранена.")
    }

    /** Отменяет смену; записанным исполнителям придёт уведомление в Telegram. */
    suspend fun cancelShift(): ShiftCancellation? {
        if (isCancelling) return null
        isCancelling = true
        try {
            val result = attempt({ api.cancelShift(shift.id) }) { notice = Notice.error(it) } ?: return null
            shift = result.shift
            val updated = entries.map { if (it.status.isActive) it.copy(status = BookingStatus.SHIFT_CANCELLED) else it }
            entries.clear()
            entries.addAll(updated)
            notice = Notice(
                if (result.notified > 0) {
                    "Смена отменена. Уведомили ${Format.count(result.notified, "исполнителя", "исполнителей", "исполнителей")}."
                } else {
                    "Смена отменена."
                },
                Notice.Style.INFO,
            )
            return result
        } finally {
            isCancelling = false
        }
    }

    private suspend fun <T> perform(entry: RosterEntry, operation: suspend () -> T): T? {
        if (busyId != null) return null
        busyId = entry.id
        try {
            return attempt(operation) { notice = Notice.error(it) }
        } finally {
            busyId = null
        }
    }

    private fun RosterEntry.with(record: BookingRecord) = copy(
        status = record.status, escrow = record.escrow, dispute = record.dispute, canDispute = record.canDispute,
    )

    private fun update(id: Int, change: (RosterEntry) -> RosterEntry) {
        val index = entries.indexOfFirst { it.id == id }
        if (index >= 0) entries[index] = change(entries[index])
    }
}
