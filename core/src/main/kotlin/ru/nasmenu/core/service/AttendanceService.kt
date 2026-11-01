package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Field
import ru.nasmenu.core.Format
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.User
import ru.nasmenu.core.util.Geo
import ru.nasmenu.core.util.toDb
import java.security.MessageDigest
import java.time.LocalDateTime
import kotlin.math.roundToInt

data class AttendanceResult(val booking: Booking, val shift: Shift, val worker: User)

/** Окно отметки прихода для смены. */
data class CheckinWindow(val opens: LocalDateTime, val closes: LocalDateTime)

/** Отметки на смене: приход, уход, подтверждение работодателем, невыходы. */
class AttendanceService(
    private val store: Store,
    private val clock: Clock,
    private val rules: Rules,
    private val users: UserService,
    private val shifts: ShiftService,
    private val bookings: BookingService,
    private val notices: NoticeService,
) {
    private val q get() = store.db.bookingsQueries

    /** Неверные коды по записи: 4 цифры легко перебрать, поэтому после серии ошибок — пауза. */
    private class CodeAttempts(var fails: Int = 0, var lockedUntil: LocalDateTime? = null)
    private val codeAttempts = java.util.concurrent.ConcurrentHashMap<Long, CodeAttempts>()

    fun window(shift: Shift) = CheckinWindow(
        opens = shift.startsAt.minusMinutes(rules.checkinBeforeMin.toLong()),
        closes = shift.startsAt.plusMinutes(rules.checkinAfterMin.toLong()),
    )

    /** Атомарная смена статуса: срабатывает только из ожидаемого состояния. */
    private fun transition(bookingId: Long, from: Collection<BookingStatus>, to: BookingStatus) {
        q.transition(to.code, bookingId, from.map { it.code })
        if (store.changes() != 1L) fail("Статус записи уже изменился. Обновите список.")
    }

    private fun result(bookingId: Long): AttendanceResult {
        val booking = bookings.require(bookingId)
        return AttendanceResult(booking, shifts.require(booking.shiftId), users.getAny(booking.workerId)!!)
    }

    private fun checkWindow(shift: Shift) {
        val now = clock.now()
        val w = window(shift)
        if (now.isBefore(w.opens)) {
            fail("Отметиться можно с ${Format.time(w.opens)} (за ${rules.checkinBeforeMin} мин до начала).")
        }
        if (now.isAfter(w.closes)) fail("Время для отметки прихода истекло. Свяжитесь с работодателем.")
    }

    private fun checkInPrecondition(workerId: Long, bookingId: Long): Pair<Booking, Shift> {
        val booking = bookings.requireOwn(workerId, bookingId)
        val shift = shifts.require(booking.shiftId)
        if (booking.status == BookingStatus.CHECKED_IN) fail("Вы уже отметились на этой смене.")
        if (booking.status != BookingStatus.BOOKED) fail("По этой записи отметка недоступна.")
        if (shift.status != ShiftStatus.OPEN) fail("Смена отменена работодателем.")
        checkWindow(shift)
        return booking to shift
    }

    /**
     * Отметка по геопозиции. [isMock] — признак подменённой геопозиции от системы
     * (аналог пересланной геопозиции в боте): такие отметки не принимаем.
     */
    fun checkInByLocation(workerId: Long, bookingId: Long, lat: Double, lon: Double, isMock: Boolean = false): AttendanceResult {
        val result = store.write {
            val (booking, shift) = checkInPrecondition(workerId, bookingId)
            if (isMock) fail("Геопозиция подменена приложением — отметиться так нельзя. Введите код у работодателя.", Field.LOCATION)
            val distance = Geo.distanceM(lat, lon, shift.lat, shift.lon)
            if (distance > rules.checkinRadiusM) {
                fail(
                    "Вы в ${distance.roundToInt()} м от объекта, нужно не дальше ${rules.checkinRadiusM} м. " +
                        "Подойдите ближе или введите код у работодателя.",
                    Field.LOCATION,
                )
            }
            checkIn(booking)
        }
        notifyCheckedIn(result)
        return result
    }

    fun checkInByCode(workerId: Long, bookingId: Long, code: String): AttendanceResult {
        val result = store.write {
            val (booking, shift) = checkInPrecondition(workerId, bookingId)
            val now = clock.now()
            val attempts = codeAttempts.getOrPut(booking.id) { CodeAttempts() }
            synchronized(attempts) {
                attempts.lockedUntil?.let { until ->
                    if (now.isBefore(until)) {
                        val left = java.time.Duration.between(now, until).toMinutes() + 1
                        fail("Слишком много неверных кодов. Повторите через $left мин. или отметьтесь по геопозиции.", Field.CODE)
                    }
                    attempts.lockedUntil = null
                }
                // Сравнение без утечки по времени.
                val ok = shift.checkinCode.isNotEmpty() &&
                    MessageDigest.isEqual(code.trim().toByteArray(), shift.checkinCode.toByteArray())
                if (!ok) {
                    attempts.fails++
                    if (attempts.fails >= MAX_CODE_FAILS) {
                        attempts.fails = 0
                        attempts.lockedUntil = now.plusMinutes(CODE_LOCK_MIN)
                        fail("Неверный код. Ввод заблокирован на $CODE_LOCK_MIN мин.", Field.CODE)
                    }
                    fail("Неверный код. Уточните его у работодателя на объекте.", Field.CODE)
                }
            }
            checkIn(booking).also { codeAttempts.remove(booking.id) }
        }
        notifyCheckedIn(result)
        return result
    }

    private fun checkIn(booking: Booking): AttendanceResult {
        q.checkIn(clock.now().toDb(), booking.id)
        if (store.changes() != 1L) fail("Статус записи уже изменился. Обновите список.")
        return result(booking.id)
    }

    private fun notifyCheckedIn(r: AttendanceResult) = notices.send(
        r.shift.employerId, NoticeKind.CHECKED_IN, "На месте: ${r.worker.fullName}",
        "Отметился на смене «${r.shift.title}» в ${Format.time(r.booking.checkinAt!!)}.",
        shiftId = r.shift.id, bookingId = r.booking.id,
    )

    fun checkOut(workerId: Long, bookingId: Long): AttendanceResult {
        val r = store.write {
            val booking = bookings.requireOwn(workerId, bookingId)
            if (booking.status != BookingStatus.CHECKED_IN) fail("Сначала отметьте приход на смену.")
            q.checkOut(clock.now().toDb(), bookingId)
            if (store.changes() != 1L) fail("Статус записи уже изменился. Обновите список.")
            result(bookingId)
        }
        notices.send(
            r.shift.employerId, NoticeKind.CHECKED_OUT, "Смена завершена: ${r.worker.fullName}",
            "«${r.shift.title}» — подтвердите выполнение, чтобы исполнитель получил оплату.",
            shiftId = r.shift.id, bookingId = bookingId,
        )
        return r
    }

    // --- работодатель ----------------------------------------------------------------------------
    private fun employerBooking(employerId: Long, bookingId: Long): Pair<Booking, Shift> {
        val booking = bookings.require(bookingId)
        val shift = shifts.require(booking.shiftId)
        if (shift.employerId != employerId) fail("Запись не найдена.")
        return booking to shift
    }

    /** Работодатель подтверждает выполненную смену → создаётся начисление к выплате. */
    fun confirm(employerId: Long, bookingId: Long): AttendanceResult {
        val r = store.write {
            val (booking, shift) = employerBooking(employerId, bookingId)
            if (booking.status != BookingStatus.CHECKED_IN && booking.status != BookingStatus.CHECKED_OUT) {
                fail("Подтвердить можно только смену, на которую исполнитель отметился.")
            }
            complete(booking, shift)
            result(bookingId)
        }
        notices.send(
            r.worker.id, NoticeKind.CONFIRMED, "Смена подтверждена: ${r.shift.title}",
            "К выплате ${Format.money(r.shift.pay)} — смотрите «Заработок». Оцените работодателя.",
            shiftId = r.shift.id, bookingId = bookingId,
        )
        return r
    }

    private fun complete(booking: Booking, shift: Shift) {
        transition(booking.id, listOf(BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT), BookingStatus.COMPLETED)
        store.db.payoutsQueries.insertOrIgnore(booking.id, booking.workerId, shift.pay.toLong(), clock.now().toDb())
    }

    /**
     * Фоновая задача: работодатель не подтвердил смену за N часов после окончания —
     * подтверждаем сами, чтобы исполнитель, отметившийся на месте, получил оплату.
     */
    fun autoConfirm(): List<AttendanceResult> {
        val results = store.write {
            val deadline = clock.now().minusHours(rules.autoConfirmAfterH.toLong()).toDb()
            q.dueAutoConfirm(deadline).executeAsList().map { id ->
                val booking = bookings.require(id)
                complete(booking, shifts.require(booking.shiftId))
                result(id)
            }
        }
        for (r in results) {
            notices.send(
                r.worker.id, NoticeKind.AUTO_CONFIRMED, "Смена подтверждена автоматически",
                "«${r.shift.title}»: к выплате ${Format.money(r.shift.pay)}. Оцените работодателя.",
                shiftId = r.shift.id, bookingId = r.booking.id,
            )
            notices.send(
                r.shift.employerId, NoticeKind.AUTO_CONFIRMED, "Смена подтверждена автоматически",
                "${r.worker.fullName}, «${r.shift.title}»: не было подтверждения ${rules.autoConfirmAfterH} ч " +
                    "после окончания. Оцените исполнителя.",
                shiftId = r.shift.id, bookingId = r.booking.id,
            )
        }
        return results
    }

    fun markNoShow(employerId: Long, bookingId: Long): AttendanceResult {
        val r = store.write {
            val (booking, shift) = employerBooking(employerId, bookingId)
            if (booking.status != BookingStatus.BOOKED) fail("Исполнитель уже отметился или запись неактивна.")
            if (!clock.now().isAfter(window(shift).closes)) {
                fail("Отметить невыход можно после закрытия окна отметки прихода.")
            }
            transition(bookingId, listOf(BookingStatus.BOOKED), BookingStatus.NO_SHOW)
            users.addStrike(booking.workerId)
            result(bookingId)
        }
        notifyNoShow(r)
        return r
    }

    /** Фоновая задача: записи без отметки прихода после окна → невыход и штраф. */
    fun autoNoShows(): List<AttendanceResult> {
        val results = store.write {
            val deadline = clock.now().minusMinutes(rules.noShowAfterMin.toLong()).toDb()
            q.dueNoShows(deadline).executeAsList().map { id ->
                transition(id, listOf(BookingStatus.BOOKED), BookingStatus.NO_SHOW)
                users.addStrike(bookings.require(id).workerId)
                result(id)
            }
        }
        for (r in results) {
            notifyNoShow(r)
            notices.send(
                r.shift.employerId, NoticeKind.NO_SHOW, "Невыход: ${r.worker.fullName}",
                "Не отметился на смене «${r.shift.title}» ${Format.dateTime(r.shift.startsAt)} — засчитан невыход.",
                shiftId = r.shift.id, bookingId = r.booking.id,
            )
        }
        return results
    }

    private fun notifyNoShow(r: AttendanceResult) {
        val blocked = if (r.worker.blocked) " Аккаунт заблокирован — напишите в поддержку." else ""
        notices.send(
            r.worker.id, NoticeKind.NO_SHOW, "Засчитан невыход",
            "Смена «${r.shift.title}» ${Format.dateTime(r.shift.startsAt)}. " +
                "Штрафов: ${r.worker.strikes} из ${rules.maxStrikes}.$blocked",
            shiftId = r.shift.id, bookingId = r.booking.id,
        )
    }

    companion object {
        /** Неверных кодов подряд до паузы. */
        const val MAX_CODE_FAILS = 5

        /** Пауза после серии неверных кодов, минут. */
        const val CODE_LOCK_MIN = 10L
    }
}
