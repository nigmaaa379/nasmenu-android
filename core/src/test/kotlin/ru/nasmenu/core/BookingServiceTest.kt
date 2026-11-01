package ru.nasmenu.core

import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.ShiftStatus
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookingServiceTest {
    private val env = TestEnv()
    private val bookings = env.app.bookings
    private val employer = env.employer()

    @Test
    fun `запись на смену и уведомление компании`() {
        val s = env.shift(employer)
        val w = env.worker()
        val b = bookings.book(w.id, s.id)
        assertEquals(BookingStatus.BOOKED, b.status)
        assertEquals(1, env.app.shifts.require(s.id).freeSlots)
        val n = env.app.notices.forUser(employer.id).first()
        assertEquals(NoticeKind.BOOKED, n.kind)
        assertTrue(n.body.contains("Свободно мест: 1 из 2"), n.body)
        assertEquals(b, bookings.current(w.id, s.id))
    }

    @Test
    fun `нельзя записаться дважды, на пересекающуюся или полную смену`() {
        val s = env.shift(employer, env.draft(slots = 1))
        val w = env.worker()
        bookings.book(w.id, s.id)
        assertDomain("уже записаны") { bookings.book(w.id, s.id) }
        val overlapping = env.shift(employer, env.draft(startsIn = 26))
        assertDomain("Пересекается") { bookings.book(w.id, overlapping.id) }
        assertDomain("не осталось") { bookings.book(env.worker().id, s.id) }
    }

    @Test
    fun `запись закрывается за 30 минут и для отменённых смен`() {
        val s = env.shift(employer, env.draft(startsIn = 2))
        env.clock.set(s.startsAt.minusMinutes(29))
        assertDomain("уже закрыта") { bookings.book(env.worker().id, s.id) }
        val s2 = env.shift(employer)
        bookings.cancelShift(employer.id, s2.id)
        assertDomain("отменена") { bookings.book(env.worker().id, s2.id) }
    }

    @Test
    fun `записываются только активные исполнители`() {
        val s = env.shift(employer)
        assertDomain("только исполнители") { bookings.book(employer.id, s.id) }
        val w = env.worker()
        env.app.users.setBlocked(w.id, true)
        assertDomain("заблокирован") { bookings.book(w.id, s.id) }
        assertDomain("не найдена") { bookings.book(env.worker().id, 999) }
    }

    @Test
    fun `бесплатная отмена не позже чем за 12 часов`() {
        val s = env.shift(employer, env.draft(startsIn = 13))
        val w = env.worker()
        val b = bookings.book(w.id, s.id)
        assertFalse(bookings.cancelPreview(w.id, b.id).late)
        val r = bookings.cancelByWorker(w.id, b.id)
        assertFalse(r.late)
        assertEquals(BookingStatus.CANCELLED, r.booking.status)
        assertEquals(0, r.worker.strikes)
        assertEquals(2, env.app.shifts.require(s.id).freeSlots)
        assertEquals(NoticeKind.CANCELLED_BY_WORKER, env.app.notices.forUser(employer.id).first().kind)
        assertDomain("нельзя отменить") { bookings.cancelByWorker(w.id, b.id) }
    }

    @Test
    fun `поздняя отмена — штраф, третья блокирует`() {
        val w = env.worker()
        repeat(3) { i ->
            val s = env.shift(employer, env.draft(startsIn = 3L + i * 3))
            val b = bookings.book(w.id, s.id)
            val preview = bookings.cancelPreview(w.id, b.id)
            assertTrue(preview.late)
            assertEquals(i + 1, preview.strikesAfter)
            assertEquals(i == 2, preview.blocksAccount)
            val r = bookings.cancelByWorker(w.id, b.id)
            assertEquals(BookingStatus.LATE_CANCEL, r.booking.status)
            assertEquals(i + 1, r.worker.strikes)
        }
        assertTrue(env.app.users.require(w.id).blocked)
        assertEquals(NoticeKind.BLOCKED, env.app.notices.forUser(w.id).first().kind)
        assertDomain("заблокирован") { bookings.book(w.id, env.shift(employer, env.draft(startsIn = 50)).id) }
    }

    @Test
    fun `после начала отменить нельзя, чужую запись не видно`() {
        val s = env.shift(employer)
        val w = env.worker()
        val b = bookings.book(w.id, s.id)
        assertDomain("не найдена") { bookings.cancelByWorker(env.worker().id, b.id) }
        env.atStart(s)
        assertDomain("уже началась") { bookings.cancelByWorker(w.id, b.id) }
    }

    @Test
    fun `отмена смены компанией уведомляет записанных без штрафа`() {
        val s = env.shift(employer)
        val a = env.worker()
        val b = env.worker()
        val ba = bookings.book(a.id, s.id)
        bookings.book(b.id, s.id)
        assertDomain("не найдена") { bookings.cancelShift(env.employer().id, s.id) }
        val notified = bookings.cancelShift(employer.id, s.id)
        assertEquals(setOf(a.id, b.id), notified.toSet())
        assertEquals(ShiftStatus.CANCELLED, env.app.shifts.require(s.id).status)
        assertEquals(BookingStatus.SHIFT_CANCELLED, bookings.require(ba.id).status)
        assertEquals(0, env.app.users.require(a.id).strikes)
        assertEquals(NoticeKind.SHIFT_CANCELLED, env.app.notices.forUser(a.id).first().kind)
        assertDomain("уже отменена") { bookings.cancelShift(employer.id, s.id) }
    }

    @Test
    fun `компания не отменяет начавшуюся смену`() {
        val s = env.shift(employer)
        env.atStart(s)
        assertDomain("уже началась") { bookings.cancelShift(employer.id, s.id) }
    }

    @Test
    fun `мои смены — активные по возрастанию, история по убыванию`() {
        val w = env.worker()
        val s1 = env.shift(employer, env.draft(startsIn = 40))
        val s2 = env.shift(employer, env.draft(startsIn = 20))
        val s3 = env.shift(employer, env.draft(startsIn = 60))
        bookings.book(w.id, s1.id)
        bookings.book(w.id, s2.id)
        val b3 = bookings.book(w.id, s3.id)
        bookings.cancelByWorker(w.id, b3.id)
        assertEquals(listOf(s2.id, s1.id), bookings.listForWorker(w.id).map { it.shift.id })
        assertEquals(listOf(s3.id), bookings.listForWorker(w.id, activeOnly = false).map { it.shift.id })
        assertEquals(listOf(s2.id, s1.id).toSet(), bookings.upcomingForWorker(w.id).map { bookings.require(it.first).shiftId }.toSet())
    }

    @Test
    fun `напоминание за 2 часа приходит один раз`() {
        val s = env.shift(employer, env.draft(startsIn = 5))
        val w = env.worker()
        bookings.book(w.id, s.id)
        assertTrue(bookings.claimDueReminders().isEmpty())
        env.clock.set(s.startsAt.minusMinutes(120))
        assertEquals(1, bookings.claimDueReminders().size)
        assertTrue(bookings.claimDueReminders().isEmpty())
    }

    @Test
    fun `состав смены видит только её компания`() {
        val s = env.shift(employer)
        val w = env.worker()
        bookings.book(w.id, s.id)
        assertEquals(listOf(w.id), bookings.roster(employer.id, s.id).map { it.worker.id })
        assertDomain("не найдена") { bookings.roster(env.employer().id, s.id) }
        assertNull(bookings.current(env.worker().id, s.id))
    }

    @Test
    fun `гонка за последние места — мест не больше, чем слотов`() {
        val s = env.shift(employer, env.draft(slots = 3))
        val workers = (1..12).map { env.worker() }
        val pool = Executors.newFixedThreadPool(6)
        val start = CountDownLatch(1)
        val ok = Collections.synchronizedList(mutableListOf<Long>())
        val rejected = Collections.synchronizedList(mutableListOf<String>())
        workers.forEach { w ->
            pool.execute {
                start.await()
                try { ok += bookings.book(w.id, s.id).id } catch (e: DomainError) { rejected += e.message!! }
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(3, ok.size)
        assertEquals(9, rejected.size)
        assertTrue(rejected.all { it.contains("не осталось") })
        assertEquals(0, env.app.shifts.require(s.id).freeSlots)
    }
}
