package ru.nasmenu.core

import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.service.AttendanceService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttendanceServiceTest {
    private val env = TestEnv()
    private val att = env.app.attendance
    private val employer = env.employer()
    private val worker = env.worker()
    private val shift = env.shift(employer)
    private val booking = env.app.bookings.book(worker.id, shift.id)

    @Test
    fun `окно отметки — за 30 минут до и 60 после начала`() {
        env.atStart(shift, -31)
        assertDomain("Отметиться можно с 09:30") { att.checkInByCode(worker.id, booking.id, shift.checkinCode) }
        env.atStart(shift, 61)
        assertDomain("истекло") { att.checkInByCode(worker.id, booking.id, shift.checkinCode) }
        env.atStart(shift, -30)
        assertEquals(BookingStatus.CHECKED_IN, att.checkInByCode(worker.id, booking.id, shift.checkinCode).booking.status)
    }

    @Test
    fun `геоотметка в радиусе 300 метров`() {
        env.atStart(shift)
        // ~445 м к северу
        val far = assertDomain("Вы в 445 м от объекта") { att.checkInByLocation(worker.id, booking.id, shift.lat + 0.004, shift.lon) }
        assertEquals(Field.LOCATION, far.field)
        val r = att.checkInByLocation(worker.id, booking.id, shift.lat + 0.002, shift.lon)
        assertEquals(BookingStatus.CHECKED_IN, r.booking.status)
        assertEquals(env.clock.now(), r.booking.checkinAt)
        val n = env.app.notices.forUser(employer.id).first()
        assertEquals(NoticeKind.CHECKED_IN, n.kind)
        assertDomain("уже отметились") { att.checkInByCode(worker.id, booking.id, shift.checkinCode) }
    }

    @Test
    fun `подменённая геопозиция не принимается`() {
        env.atStart(shift)
        assertDomain("подменена") { att.checkInByLocation(worker.id, booking.id, shift.lat, shift.lon, isMock = true) }
        assertEquals(BookingStatus.BOOKED, env.app.bookings.require(booking.id).status)
    }

    @Test
    fun `отметка по коду`() {
        env.atStart(shift)
        val wrong = if (shift.checkinCode == "0000") "1111" else "0000"
        assertEquals(Field.CODE, assertDomain("Неверный код") { att.checkInByCode(worker.id, booking.id, wrong) }.field)
        assertDomain("Запись не найдена") { att.checkInByCode(env.worker().id, booking.id, shift.checkinCode) }
        att.checkInByCode(worker.id, booking.id, " ${shift.checkinCode} ")
    }

    @Test
    fun `перебор кода ограничен паузой`() {
        env.atStart(shift)
        val wrong = if (shift.checkinCode == "0000") "1111" else "0000"
        repeat(AttendanceService.MAX_CODE_FAILS - 1) { assertDomain("Неверный код") { att.checkInByCode(worker.id, booking.id, wrong) } }
        assertDomain("заблокирован") { att.checkInByCode(worker.id, booking.id, wrong) }
        // Во время паузы не принимается даже верный код (геоотметка при этом доступна)…
        assertDomain("Слишком много неверных кодов") { att.checkInByCode(worker.id, booking.id, shift.checkinCode) }
        // …а после паузы — принимается.
        env.clock.advanceMinutes(AttendanceService.CODE_LOCK_MIN)
        att.checkInByCode(worker.id, booking.id, shift.checkinCode)
        assertEquals(BookingStatus.CHECKED_IN, env.app.bookings.require(booking.id).status)
    }

    @Test
    fun `завершение и подтверждение создают начисление`() {
        env.atStart(shift)
        assertDomain("Сначала отметьте приход") { att.checkOut(worker.id, booking.id) }
        assertDomain("только смену, на которую исполнитель отметился") { att.confirm(employer.id, booking.id) }
        att.checkInByCode(worker.id, booking.id, shift.checkinCode)
        env.clock.set(shift.endsAt)
        val out = att.checkOut(worker.id, booking.id)
        assertEquals(BookingStatus.CHECKED_OUT, out.booking.status)
        assertNotNull(out.booking.checkoutAt)
        assertEquals(NoticeKind.CHECKED_OUT, env.app.notices.forUser(employer.id).first().kind)

        assertDomain("Запись не найдена") { att.confirm(env.employer().id, booking.id) }
        val done = att.confirm(employer.id, booking.id)
        assertEquals(BookingStatus.COMPLETED, done.booking.status)
        val payout = assertNotNull(env.app.payouts.forBooking(booking.id))
        assertEquals(2500, payout.amount)
        assertEquals(PayoutStatus.PENDING, payout.status)
        assertEquals(NoticeKind.CONFIRMED, env.app.notices.forUser(worker.id).first().kind)
        assertDomain("только смену") { att.confirm(employer.id, booking.id) }
    }

    @Test
    fun `подтвердить можно и без «Завершить» — сразу после прихода`() {
        env.atStart(shift)
        att.checkInByCode(worker.id, booking.id, shift.checkinCode)
        assertEquals(BookingStatus.COMPLETED, att.confirm(employer.id, booking.id).booking.status)
    }

    @Test
    fun `невыход вручную — только после окна отметки, со штрафом`() {
        env.atStart(shift, 60)
        assertDomain("после закрытия окна") { att.markNoShow(employer.id, booking.id) }
        env.atStart(shift, 61)
        val r = att.markNoShow(employer.id, booking.id)
        assertEquals(BookingStatus.NO_SHOW, r.booking.status)
        assertEquals(1, r.worker.strikes)
        assertTrue(env.app.notices.forUser(worker.id).first().body.contains("Штрафов: 1 из 3"))
        assertDomain("неактивна") { att.markNoShow(employer.id, booking.id) }
    }

    @Test
    fun `авто-невыход через час после начала`() {
        env.atStart(shift, 59)
        assertTrue(att.autoNoShows().isEmpty())
        env.atStart(shift, 60)
        val r = att.autoNoShows().single()
        assertEquals(BookingStatus.NO_SHOW, r.booking.status)
        assertEquals(1, env.app.users.require(worker.id).strikes)
        assertEquals(NoticeKind.NO_SHOW, env.app.notices.forUser(employer.id).first().kind)
        assertTrue(att.autoNoShows().isEmpty())
    }

    @Test
    fun `автоподтверждение через 24 часа молчания компании`() {
        env.atStart(shift)
        att.checkInByCode(worker.id, booking.id, shift.checkinCode)
        env.clock.set(shift.endsAt.plusHours(23))
        assertTrue(att.autoConfirm().isEmpty())
        assertNull(env.app.payouts.forBooking(booking.id))
        env.clock.set(shift.endsAt.plusHours(24))
        val r = att.autoConfirm().single()
        assertEquals(BookingStatus.COMPLETED, r.booking.status)
        assertNotNull(env.app.payouts.forBooking(booking.id))
        assertEquals(NoticeKind.AUTO_CONFIRMED, env.app.notices.forUser(worker.id).first().kind)
        assertEquals(NoticeKind.AUTO_CONFIRMED, env.app.notices.forUser(employer.id).first().kind)
        assertTrue(att.autoConfirm().isEmpty())
    }

    @Test
    fun `отметка невозможна на отменённой смене`() {
        env.app.bookings.cancelShift(employer.id, shift.id)
        env.atStart(shift)
        assertDomain("недоступна") { att.checkInByCode(worker.id, booking.id, shift.checkinCode) }
    }
}
