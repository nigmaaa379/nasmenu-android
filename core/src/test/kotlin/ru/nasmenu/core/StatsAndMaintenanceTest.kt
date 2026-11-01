package ru.nasmenu.core

import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.service.TickReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatsAndMaintenanceTest {
    private val env = TestEnv()

    @Test
    fun `статистика по пользователям, сменам, выходимости и выплатам`() {
        assertNull(env.app.stats.overview().fillRate)
        val e = env.employer()
        env.employer("Ялта", verified = false)
        val w1 = env.worker()
        val w2 = env.worker("Донецк")
        val s = env.shift(e)
        val b1 = env.app.bookings.book(w1.id, s.id)
        val b2 = env.app.bookings.book(w2.id, s.id)
        env.atStart(s)
        env.app.attendance.checkInByCode(w1.id, b1.id, s.checkinCode)
        env.app.attendance.confirm(e.id, b1.id)
        env.atStart(s, 61)
        env.app.attendance.markNoShow(e.id, b2.id)

        val st = env.app.stats.overview()
        assertEquals(2, st.workers)
        assertEquals(1, st.employers)
        assertEquals(1, st.employersPending)
        assertEquals(0, st.blocked)
        assertEquals(1, st.bookings30d[BookingStatus.COMPLETED])
        assertEquals(1, st.bookings30d[BookingStatus.NO_SHOW])
        assertEquals(50.0, st.fillRate)
        assertEquals(2500, st.payoutsPending)
        assertEquals(mapOf("Крым" to 1, "ДНР" to 1), st.workersByRegion)
        env.app.payouts.markPaid(env.app.payouts.listPending().single().payout.id)
        assertEquals(2500, env.app.stats.overview().payoutsPaid30d)
    }

    @Test
    fun `фоновый проход — напоминание, невыход, автоподтверждение, закрытие`() {
        val e = env.employer()
        val late = env.worker()
        val good = env.worker()
        val s = env.shift(e, env.draft(startsIn = 3, hours = 4))
        env.app.bookings.book(late.id, s.id)
        val bg = env.app.bookings.book(good.id, s.id)
        assertEquals(TickReport(0, 0, 0, 0), env.app.maintenance.tick())

        env.clock.set(s.startsAt.minusMinutes(100))
        assertEquals(TickReport(2, 0, 0, 0), env.app.maintenance.tick())
        assertEquals(NoticeKind.REMINDER, env.app.notices.forUser(late.id).first().kind)

        env.atStart(s)
        env.app.attendance.checkInByCode(good.id, bg.id, s.checkinCode)
        env.atStart(s, 60)
        assertEquals(TickReport(0, 1, 0, 0), env.app.maintenance.tick())

        env.clock.set(s.endsAt.plusHours(24))
        val report = env.app.maintenance.tick()
        assertEquals(1, report.autoConfirmed)
        assertEquals(1, report.closed)
        assertTrue(report.any)
        assertEquals(ShiftStatus.CLOSED, env.app.shifts.require(s.id).status)
        assertEquals(TickReport(0, 0, 0, 0), env.app.maintenance.tick())
        assertTrue(env.errors.isEmpty(), env.errors.toString())
    }
}
