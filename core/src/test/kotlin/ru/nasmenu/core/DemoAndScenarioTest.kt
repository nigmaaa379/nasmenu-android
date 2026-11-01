package ru.nasmenu.core

import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.EmployerForm
import ru.nasmenu.core.service.ShiftDraft
import ru.nasmenu.core.service.WorkerForm
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoAndScenarioTest {
    @Test
    fun `ИНН демо-аккаунтов проходят проверку`() {
        (1..50).forEach {
            assertTrue(Validation.isValidInn(DemoSeeder.demoInn10(it)))
            assertTrue(Validation.isValidInn(DemoSeeder.demoInn12(it)))
        }
    }

    @Test
    fun `демо-данные — компании, смены, записи, ожидание подтверждения и выплата`() {
        val env = TestEnv()
        val created = env.app.demo.seed()
        assertTrue(created >= 30, "$created")
        assertEquals(0, env.app.demo.seed(), "повторно не заполняет")
        val accounts = env.app.users.accounts()
        assertEquals(9, accounts.size)
        assertTrue(accounts.all { it.demo })
        assertTrue(accounts.filter { it.isEmployer }.all { it.verified })
        assertTrue(env.app.shifts.listOpen("Симферополь").size >= 5)
        assertEquals(1, env.app.payouts.pendingSummary().count)

        val tavrida = accounts.first { it.companyName == "Склад «Таврида»" }
        val waiting = env.app.shifts.listForEmployer(tavrida.id).flatMap { env.app.bookings.roster(tavrida.id, it.id) }
            .single { it.booking.status == BookingStatus.CHECKED_OUT }
        env.app.attendance.confirm(tavrida.id, waiting.booking.id)
        assertEquals(2, env.app.payouts.pendingSummary().count)

        // Новый исполнитель видит смены и записывается.
        val me = env.worker("Симферополь")
        val shift = env.app.shifts.listOpen(me.city).first()
        env.app.bookings.book(me.id, shift.id)
        assertEquals(0, env.app.maintenance.tick().noShows)
    }

    @Test
    fun `полный путь — регистрация, проверка, смена, отметка, выплата, оценки`() {
        val env = TestEnv()
        val app = env.app
        val worker = app.users.registerWorker(
            WorkerForm("Анна Ковалёва", "14.05.1999", "+7 978 111-22-33", "Севастополь", DemoSeeder.demoInn12(7), true),
        )
        val company = app.users.registerEmployer(
            EmployerForm("Кафе «Бриз»", "Артём Ильин", "+7 978 444-55-66", "Севастополь", DemoSeeder.demoInn10(7), true),
        )
        assertDomain("на проверке") { app.shifts.create(company.id, env.draft("Севастополь")) }
        app.users.verifyEmployer(app.users.unverifiedEmployers().single().id)

        val day = Validation.parseShiftDate("завтра", env.clock.now().toLocalDate())
        val (start, end) = Validation.shiftInterval(day, LocalTime.of(9, 0), LocalTime.of(18, 0))
        val point = Validation.parseCoordinates("https://yandex.ru/maps/?pt=33.525,44.616&z=17")!!
        val shift = app.shifts.create(
            company.id,
            ShiftDraft("Помощник повара", Category.FOOD, "Севастополь", "пр-т Нахимова, 5", point.first, point.second,
                start, end, 2700, 2, "Нарезка и заготовки"),
        )
        assertEquals(NoticeKind.NEW_SHIFT, app.notices.forUser(worker.id).single().kind)

        val booking = app.bookings.book(worker.id, app.shifts.listOpen("Севастополь", Category.FOOD).single().id)
        env.clock.set(start.minusHours(2))
        assertEquals(1, app.maintenance.tick().reminders)
        env.clock.set(start.minusMinutes(10))
        app.attendance.checkInByLocation(worker.id, booking.id, 44.6165, 33.5252)
        env.clock.set(end)
        app.attendance.checkOut(worker.id, booking.id)
        app.attendance.confirm(company.id, booking.id)

        app.users.setPayoutBank(worker.id, "РНКБ")
        val payout = app.payouts.listPending().single()
        assertEquals(2700, payout.payout.amount)
        assertEquals("РНКБ", payout.worker.payoutBank)
        app.payouts.markPaid(payout.payout.id)
        assertEquals(PayoutStatus.PAID, app.payouts.earnings(worker.id).recent.single().payout.status)

        app.ratings.rate(worker.id, booking.id, 5)
        app.ratings.rate(company.id, booking.id, 5)
        assertEquals(5.0, app.users.require(company.id).rating)
        assertEquals(5.0, app.users.require(worker.id).rating)

        env.clock.set(end.plusHours(25))
        assertEquals(1, app.maintenance.tick().closed)
        val kinds = app.notices.forUser(worker.id).map { it.kind }.toSet()
        assertTrue(kinds.containsAll(listOf(NoticeKind.NEW_SHIFT, NoticeKind.REMINDER, NoticeKind.CONFIRMED, NoticeKind.PAID, NoticeKind.RATED)))
        assertTrue(Regions.isSupported(worker.city))
    }
}
