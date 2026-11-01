package ru.nasmenu.core

import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.PayoutService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PayoutAndRatingTest {
    private val env = TestEnv()
    private val employer = env.employer()

    /** Проводит смену до подтверждения и возвращает запись. */
    private fun completed(worker: User, pay: Int = 2500, startsIn: Long = 24): Pair<Booking, Shift> {
        val s = env.shift(employer, env.draft(startsIn = startsIn, pay = pay))
        val b = env.app.bookings.book(worker.id, s.id)
        val back = env.clock.now()
        env.atStart(s)
        env.app.attendance.checkInByCode(worker.id, b.id, s.checkinCode)
        env.app.attendance.confirm(employer.id, b.id)
        env.clock.set(back)
        return env.app.bookings.require(b.id) to s
    }

    @Test
    fun `заработок — к выплате, выплачено, за месяц`() {
        val w = env.worker()
        completed(w, pay = 2500)
        completed(w, pay = 3000, startsIn = 48)
        val e1 = env.app.payouts.earnings(w.id)
        assertEquals(5500, e1.pending)
        assertEquals(0, e1.paid)
        assertEquals(5500, e1.month)
        assertEquals(2, e1.completed)
        assertEquals(2, e1.recent.size)

        val paid = env.app.payouts.markPaid(e1.recent.last().payout.id)
        assertEquals(PayoutStatus.PAID, paid.payout.status)
        assertEquals("admin", paid.payout.paidBy)
        assertEquals(NoticeKind.PAID, env.app.notices.forUser(w.id).first().kind)
        assertDomain("уже отмечена") { env.app.payouts.markPaid(paid.payout.id) }
        assertDomain("не найдена") { env.app.payouts.markPaid(999) }

        val e2 = env.app.payouts.earnings(w.id)
        assertEquals(3000 to 2500, e2.pending to e2.paid)
        assertEquals(1 to 3000, env.app.payouts.pendingSummary().let { it.count to it.total })
    }

    @Test
    fun `в начале месяца «за месяц» обнуляется`() {
        val w = env.worker()
        completed(w)
        env.clock.set(env.clock.now().plusMonths(1).withDayOfMonth(1))
        assertEquals(0, env.app.payouts.earnings(w.id).month)
    }

    @Test
    fun `реестр CSV — BOM, точка с запятой, защита от формул`() {
        val w = env.worker(name = "=HYPERLINK(1)")
        env.app.users.setPayoutBank(w.id, "Банк «Россия»")
        completed(w)
        val (csv, count) = env.app.payouts.exportPendingCsv()
        assertEquals(1, count)
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").trimEnd().split("\r\n")
        assertEquals(PayoutService.CSV_HEADER.joinToString(";"), lines[0])
        val cells = lines[1].split(";")
        assertEquals("'=HYPERLINK(1)", cells[4])
        assertEquals("'" + w.phone, cells[6]) // «+7…» тоже начинается с формульного символа
        assertEquals("Банк «Россия»", cells[7])
        assertEquals("2500", cells[8])
        assertEquals("'-5", PayoutService.csvSafe(-5))
        assertEquals("ok", PayoutService.csvSafe("ok"))
    }

    @Test
    fun `взаимные оценки обновляют рейтинг`() {
        val w1 = env.worker()
        val w2 = env.worker()
        val (b1, s1) = completed(w1)
        val (b2, _) = completed(w2, startsIn = 48)
        assertTrue(env.app.ratings.canRate(w1.id, b1, s1))
        env.app.ratings.rate(w1.id, b1.id, 5)
        env.app.ratings.rate(w2.id, b2.id, 4)
        env.app.ratings.rate(employer.id, b1.id, 3)
        assertEquals(4.5, env.app.users.require(employer.id).rating)
        assertEquals(2, env.app.users.require(employer.id).ratingCount)
        assertEquals(3.0, env.app.users.require(w1.id).rating)
        assertFalse(env.app.ratings.canRate(w1.id, b1, s1))
        assertDomain("уже оценили") { env.app.ratings.rate(w1.id, b1.id, 5) }
        assertEquals(NoticeKind.RATED, env.app.notices.forUser(w1.id).first().kind)
    }

    @Test
    fun `оценка — от 1 до 5, только участникам, только подтверждённой смены, 7 дней`() {
        val w = env.worker()
        val (b, s) = completed(w)
        assertDomain("от 1 до 5") { env.app.ratings.rate(w.id, b.id, 6) }
        assertDomain("не найдена") { env.app.ratings.rate(env.worker().id, b.id, 5) }
        val open = env.shift(employer, env.draft(startsIn = 72))
        val pending = env.app.bookings.book(w.id, open.id)
        assertDomain("только подтверждённую") { env.app.ratings.rate(w.id, pending.id, 5) }
        env.clock.set(s.endsAt.plusDays(7).plusMinutes(1))
        assertFalse(env.app.ratings.canRate(w.id, b, s))
        assertDomain("истёк") { env.app.ratings.rate(w.id, b.id, 5) }
    }

    @Test
    fun `экраны знают, можно ли оценить`() {
        val w = env.worker()
        val (b, s) = completed(w)
        assertTrue(env.app.bookings.listForWorker(w.id, activeOnly = false).single().canRate)
        assertTrue(env.app.bookings.roster(employer.id, s.id).single().canRate)
        env.app.ratings.rate(employer.id, b.id, 5)
        assertFalse(env.app.bookings.roster(employer.id, s.id).single().canRate)
    }
}
