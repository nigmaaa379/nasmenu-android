package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.nasmenu.core.domain.Bookability
import ru.nasmenu.core.domain.BookingActions
import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingCancellation
import ru.nasmenu.core.model.CheckInProof
import ru.nasmenu.core.model.Earnings
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.Rules
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftDetail
import ru.nasmenu.core.model.TaxInfo
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant

/** Лента открытых смен в городе с фильтром по категории и подгрузкой страниц. */
class ShiftFeedModel(private val api: SmenaApi, city: String, category: String? = null) {
    companion object {
        const val PAGE_SIZE = 20
    }

    val shifts = mutableStateListOf<Shift>()
    var hasMore by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoadingMore by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var city by mutableStateOf(city)
        private set
    var category: String? by mutableStateOf(category)
        private set
    private var generation = 0

    suspend fun refresh() {
        val current = ++generation
        isLoading = true
        errorMessage = null
        val page = attempt({ api.shifts(city, category, PAGE_SIZE, 0) }) { error ->
            if (current == generation) errorMessage = error.userMessage
        }
        if (current != generation) return
        isLoading = false
        hasLoaded = true
        if (page != null) {
            shifts.clear()
            shifts.addAll(page.items)
            hasMore = page.hasMore
        }
    }

    /** Подгружает следующую страницу, когда пользователь долистал до последних карточек. */
    suspend fun loadMoreIfNeeded(after: Shift) {
        val index = shifts.indexOfFirst { it.id == after.id }
        if (!hasMore || isLoading || isLoadingMore || index < 0 || index < shifts.size - 3) return
        val current = generation
        isLoadingMore = true
        try {
            val page = attempt({ api.shifts(city, category, PAGE_SIZE, shifts.size) }) { errorMessage = it.userMessage }
            if (current != generation || page == null) return
            val known = shifts.map { it.id }.toSet()
            shifts.addAll(page.items.filter { it.id !in known })
            hasMore = page.hasMore
        } finally {
            isLoadingMore = false
        }
    }

    suspend fun selectCategory(category: String?) {
        if (category == this.category) return
        this.category = category
        refresh()
    }

    suspend fun selectCity(city: String) {
        if (city == this.city) return
        this.city = city
        refresh()
    }

    fun replace(shift: Shift) {
        val index = shifts.indexOfFirst { it.id == shift.id }
        if (index >= 0) shifts[index] = shift
    }
}

/** Карточка смены: подробности, запись исполнителя. */
class ShiftDetailModel(
    private val api: SmenaApi,
    val shiftId: Int,
    preview: Shift?,
    private val role: Role?,
    private val rules: Rules,
    private val now: () -> Instant = Instant::now,
    /** Налоговый статус исполнителя из профиля — берётся при каждом расчёте, чтобы «Проверить снова» сразу открыло запись. */
    private val tax: () -> TaxInfo? = { null },
    /** Сервер отказал из-за статуса самозанятого — обновить профиль. */
    private val onTaxRequired: suspend () -> Unit = {},
) {
    var detail: ShiftDetail? by mutableStateOf(preview?.let { ShiftDetail(it, null) })
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isBooking by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)

    /** Активные записи исполнителя — чтобы заранее показать пересечение по времени. */
    private var activeBookings by mutableStateOf<List<Booking>>(emptyList())

    val shift: Shift? get() = detail?.shift

    val bookability: Bookability?
        get() {
            val d = detail ?: return null
            return Bookability.of(d.shift, d.myBooking, role, rules, now(), Bookability.conflict(d.shift, activeBookings), tax())
        }

    suspend fun load() = coroutineScope {
        isLoading = true
        errorMessage = null
        try {
            // Свои записи нужны только исполнителю; если запрос не удался, пересечение всё равно проверит сервер.
            val mine = if (role == Role.WORKER) async { quietly { api.myBookings(BookingScope.ACTIVE, 50) } } else null
            val loaded = attempt({ api.shift(shiftId) }) { errorMessage = it.userMessage }
            if (loaded != null) detail = loaded
            mine?.await()?.let { activeBookings = it }
        } finally {
            isLoading = false
        }
    }

    /** Записаться на смену. Возвращает запись (для перехода в «Мои смены»). */
    suspend fun book(): Booking? {
        if (isBooking || bookability != Bookability.Available) return null
        isBooking = true
        try {
            var taxRequired = false
            val booking = attempt({ api.book(shiftId) }) {
                taxRequired = (it as? ApiError)?.code == "tax_status_required"
                notice = Notice.error(it)
            }
            if (booking == null) {
                if (taxRequired) onTaxRequired()
                load()
                return null
            }
            detail = ShiftDetail(booking.shift, booking.record)
            notice = Notice("Вы записаны! Напомним о смене заранее.")
            return booking
        } finally {
            isBooking = false
        }
    }
}

/** «Мои смены» исполнителя: активные записи и история, отметка прихода/ухода, отмена, оценка. */
class MyBookingsModel(
    private val api: SmenaApi,
    private val now: () -> Instant = Instant::now,
    private val onProfileChange: suspend () -> Unit = {},
) {
    val active = mutableStateListOf<Booking>()
    val history = mutableStateListOf<Booking>()
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    /** Запись, по которой сейчас идёт запрос (кнопки блокируются). */
    var busyId: Int? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)

    fun actions(booking: Booking): BookingActions = BookingActions.of(booking, now())

    /** Ближайшая активная запись — для пометки «Ближайшая смена». */
    val next: Booking? get() = active.firstOrNull()

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val loaded = attempt({
                coroutineScope {
                    val current = async { api.myBookings(BookingScope.ACTIVE, 50) }
                    val all = async { api.myBookings(BookingScope.ALL, 50) }
                    current.await() to all.await()
                }
            }) { errorMessage = it.userMessage } ?: return
            active.clear()
            active.addAll(loaded.first)
            history.clear()
            history.addAll(loaded.second.filter { !it.status.isActive })
        } finally {
            isLoading = false
            hasLoaded = true
        }
    }

    suspend fun cancel(booking: Booking): BookingCancellation? {
        val result = perform(booking) { api.cancelBooking(booking.id) } ?: return null
        apply(result.booking)
        notice = when {
            result.blocked -> Notice("Запись отменена. Аккаунт заблокирован: ${result.strikes} из ${result.maxStrikes} штрафов.",
                Notice.Style.ERROR)
            result.late -> Notice("Запись отменена поздно — начислен штраф (${result.strikes} из ${result.maxStrikes}).",
                Notice.Style.INFO)
            else -> Notice("Запись отменена без штрафа.")
        }
        if (result.late) onProfileChange()
        return result
    }

    suspend fun checkIn(booking: Booking, proof: CheckInProof): Boolean {
        val updated = perform(booking) { api.checkIn(booking.id, proof) } ?: return false
        apply(updated)
        notice = Notice("Приход отмечен. Хорошей смены!")
        return true
    }

    suspend fun checkOut(booking: Booking) {
        val updated = perform(booking) { api.checkOut(booking.id) } ?: return
        apply(updated)
        notice = Notice("Уход отмечен. После подтверждения работодателем начислим оплату.")
    }

    suspend fun rate(booking: Booking, score: Int) {
        perform(booking) { api.rate(booking.id, score) } ?: return
        apply(booking.copy(record = booking.record.copy(rated = true)))
        notice = Notice("Спасибо за оценку!")
    }

    /** Спор по смене: оплата замораживается до решения поддержки. */
    suspend fun openDispute(booking: Booking, reason: String, comment: String): Boolean {
        val opened = perform(booking) { api.openDispute(booking.id, reason, comment) } ?: return false
        apply(booking.copy(record = booking.record.copy(
            status = opened.bookingStatus, dispute = opened.dispute, escrow = opened.escrow ?: booking.record.escrow,
            canDispute = opened.canDispute,
        )))
        notice = Notice("Спор открыт. Оплата заморожена — поддержка разберётся и сообщит решение в Telegram.", Notice.Style.INFO)
        return true
    }

    private suspend fun <T> perform(booking: Booking, operation: suspend () -> T): T? {
        if (busyId != null) return null
        busyId = booking.id
        try {
            return attempt(operation) { notice = Notice.error(it) }
        } finally {
            busyId = null
        }
    }

    /** Обновляет запись в списках: активные — по времени начала, завершённые уходят в историю. */
    private fun apply(booking: Booking) {
        active.removeAll { it.id == booking.id }
        history.removeAll { it.id == booking.id }
        if (booking.status.isActive) {
            active.add(booking)
            active.sortBy { it.shift.startsAt }
        } else {
            history.add(0, booking)
        }
    }
}

/** Заработок исполнителя и банк для выплат по СБП. */
class EarningsModel(private val api: SmenaApi, private val onProfileChange: (Me) -> Unit = {}) {
    var earnings: Earnings? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var bankDraft by mutableStateOf("")
    var bankIssue: String? by mutableStateOf(null)
        private set
    var isSavingBank by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val loaded = attempt({ api.earnings() }) { errorMessage = it.userMessage } ?: return
            earnings = loaded
            if (bankDraft.isEmpty()) bankDraft = loaded.payoutBank ?: ""
        } finally {
            isLoading = false
        }
    }

    /** Сохраняет название банка. Пустая строка — убрать банк. */
    suspend fun saveBank(): Boolean {
        bankIssue = null
        val trimmed = bankDraft.trim()
        var value = ""
        if (trimmed.isNotEmpty()) {
            when (val checked = Validation.bankName(trimmed)) {
                is Checked.Ok -> value = checked.value
                is Checked.Bad -> {
                    bankIssue = checked.issue.message
                    return false
                }
            }
        }
        isSavingBank = true
        try {
            val me = attempt({ api.updateProfile(ProfileUpdate(payoutBank = value)) }) { error ->
                bankIssue = (error as? ApiError)?.fieldErrors?.get("payout_bank") ?: error.userMessage
            } ?: return false
            onProfileChange(me)
            bankDraft = me.profile?.payoutBank ?: ""
            earnings = earnings?.copy(payoutBank = me.profile?.payoutBank)
            notice = Notice(if (value.isEmpty()) "Банк для выплат удалён." else "Банк для выплат сохранён.")
            // Задержанные выплаты по оплаченным сменам уходят, как только указан банк.
            if (value.isNotEmpty() && earnings?.recent?.any { it.error != null } == true) {
                attempt({ api.earnings() }) {}?.let { earnings = it }
            }
            return true
        } finally {
            isSavingBank = false
        }
    }
}
