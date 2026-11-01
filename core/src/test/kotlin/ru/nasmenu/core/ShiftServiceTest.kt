package ru.nasmenu.core

import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.reference.Category
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShiftServiceTest {
    private val env = TestEnv()
    private val shifts = env.app.shifts

    @Test
    fun `проверенная компания публикует смену с кодом отметки`() {
        val e = env.employer()
        val s = env.shift(e)
        assertEquals(ShiftStatus.OPEN, s.status)
        assertEquals("Крым", s.region)
        assertEquals(8.0, s.hours)
        assertEquals(2, s.freeSlots)
        assertTrue(Regex("\\d{4}").matches(s.checkinCode), s.checkinCode)
        assertEquals(s, shifts.require(s.id))
    }

    @Test
    fun `публиковать могут только проверенные незаблокированные компании`() {
        val w = env.worker()
        assertDomain("только работодатели") { shifts.create(w.id, env.draft()) }
        val pending = env.employer(verified = false)
        assertDomain("на проверке") { shifts.create(pending.id, env.draft()) }
        val blocked = env.employer()
        env.app.users.setBlocked(blocked.id, true)
        assertDomain("заблокирован") { shifts.create(blocked.id, env.draft()) }
    }

    @Test
    fun `проверки полей смены`() {
        val e = env.employer()
        fun bad(field: Field, message: String, draft: ru.nasmenu.core.service.ShiftDraft) =
            assertEquals(field, assertDomain(message) { shifts.create(e.id, draft) }.field)
        bad(Field.TITLE, "Название", env.draft().copy(title = "ab"))
        bad(Field.ADDRESS, "Адрес", env.draft().copy(address = "ул"))
        bad(Field.DESCRIPTION, "Описание", env.draft().copy(description = "x".repeat(1001)))
        bad(Field.PAY, "Оплата", env.draft(pay = 299))
        bad(Field.PAY, "Оплата", env.draft(pay = 50_001))
        bad(Field.SLOTS, "мест", env.draft(slots = 0))
        bad(Field.SLOTS, "мест", env.draft(slots = 101))
        bad(Field.TIME, "через час", env.draft(startsIn = 0))
        bad(Field.DATE, "60 дней", env.draft(startsIn = 24 * 61))
        bad(Field.TIME, "от 1 до 16", env.draft(hours = 17))
        bad(Field.LOCATION, "далеко от города", env.draft(dLat = 0.5))
        assertTrue(shifts.listForEmployer(e.id).isEmpty())
    }

    @Test
    fun `новая смена приходит подписчикам города`() {
        val yalta = env.worker("Ялта")
        val muted = env.worker("Ялта")
        env.app.users.setNotify(muted.id, false)
        val other = env.worker("Донецк")
        val s = env.shift(env.employer("Ялта"))
        val notice = env.app.notices.forUser(yalta.id).single()
        assertEquals(NoticeKind.NEW_SHIFT, notice.kind)
        assertEquals(s.id, notice.shiftId)
        assertTrue(env.app.notices.forUser(muted.id).isEmpty())
        assertTrue(env.app.notices.forUser(other.id).isEmpty())
    }

    @Test
    fun `поиск открытых смен — город, категория, порядок, свободные места`() {
        val e = env.employer()
        val later = env.shift(e, env.draft(startsIn = 48))
        val sooner = env.shift(e, env.draft(startsIn = 5, category = Category.FOOD, title = "Помощник повара"))
        env.shift(env.employer("Ялта"), env.draft("Ялта"))
        val full = env.shift(e, env.draft(startsIn = 30, slots = 1))
        env.app.bookings.book(env.worker().id, full.id)

        assertEquals(listOf(sooner.id, later.id), shifts.listOpen("Симферополь").map { it.id })
        assertEquals(listOf(sooner.id), shifts.listOpen("Симферополь", Category.FOOD).map { it.id })
        assertEquals(listOf(later.id), shifts.listOpen("Симферополь", limit = 1, offset = 1).map { it.id })
        env.clock.set(sooner.startsAt.plusMinutes(1))
        assertEquals(listOf(later.id), shifts.listOpen("Симферополь").map { it.id })
    }

    @Test
    fun `смены компании — ближайшие и все`() {
        val e = env.employer()
        val a = env.shift(e, env.draft(startsIn = 2))
        val b = env.shift(e, env.draft(startsIn = 30))
        env.app.bookings.cancelShift(e.id, b.id)
        assertEquals(listOf(a.id), shifts.listForEmployer(e.id).map { it.id })
        assertEquals(listOf(b.id, a.id), shifts.listForEmployer(e.id, includePast = true).map { it.id })
    }

    @Test
    fun `прошедшие смены закрываются через сутки без активных записей`() {
        val e = env.employer()
        val s = env.shift(e, env.draft(startsIn = 2, hours = 4))
        val busy = env.shift(e, env.draft(startsIn = 2, hours = 4))
        val w = env.worker()
        val b = env.app.bookings.book(w.id, busy.id)
        env.atStart(busy)
        env.app.attendance.checkInByCode(w.id, b.id, busy.checkinCode)
        env.clock.set(s.endsAt.plusHours(23))
        assertEquals(0, shifts.closeFinished())
        env.clock.set(s.endsAt.plusHours(24))
        // Вторая смена ждёт подтверждения (исполнитель отметился) — её не закрываем.
        assertEquals(1, shifts.closeFinished())
        assertEquals(ShiftStatus.CLOSED, shifts.require(s.id).status)
        assertEquals(ShiftStatus.OPEN, shifts.require(busy.id).status)
    }
}
