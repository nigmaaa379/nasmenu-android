package ru.nasmenu.core

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.User
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.EmployerForm
import ru.nasmenu.core.service.ShiftDraft
import ru.nasmenu.core.service.WorkerForm
import java.time.LocalDateTime
import java.util.Properties
import java.util.Random

/** Тестовое окружение: база SQLite в памяти, управляемые часы, детерминированный генератор. */
class TestEnv(start: LocalDateTime = LocalDateTime.of(2026, 7, 10, 10, 0), rules: Rules = Rules()) {
    val clock = FixedClock(start)
    val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
    val store = Store.create(driver)
    val errors = mutableListOf<String>()
    val app = NaSmenu(store, clock, rules, Random(42)) { job, e -> errors += "$job: ${e.message}" }
    private var phoneSeq = 0
    private var innSeq = 0

    fun nextPhone(prefix: String = "978"): String = "+7$prefix" + (1_000_000 + ++phoneSeq).toString().takeLast(7)

    fun worker(city: String = "Симферополь", name: String = "Иван Петров", birth: String = "01.01.1995"): User =
        app.users.registerWorker(WorkerForm(name, birth, nextPhone(), city, DemoSeeder.demoInn12(++innSeq), consent = true))

    fun employer(city: String = "Симферополь", name: String = "ООО Ромашка", verified: Boolean = true): User {
        val user = app.users.registerEmployer(
            EmployerForm(name, "Ольга Иванова", nextPhone(), city, DemoSeeder.demoInn10(++innSeq), consent = true),
        )
        return if (verified) app.users.verifyEmployer(user.id) else user
    }

    fun draft(
        city: String = "Симферополь",
        startsIn: Long = 24,          // часов от текущего момента
        hours: Long = 8,
        pay: Int = 2500,
        slots: Int = 2,
        title: String = "Сборщик заказов",
        category: Category = Category.WAREHOUSE,
        dLat: Double = 0.0,
    ): ShiftDraft {
        val c = Regions.city(city)!!
        val start = clock.now().plusHours(startsIn)
        return ShiftDraft(title, category, city, "ул. Киевская, 1", c.lat + dLat, c.lon, start, start.plusHours(hours), pay, slots, "Описание")
    }

    fun shift(employer: User = employer(), draft: ShiftDraft = draft(employer.city)): Shift =
        app.shifts.create(employer.id, draft)

    /** Переводит часы на начало смены плюс [minutes]. */
    fun atStart(shift: Shift, minutes: Long = 0) = clock.set(shift.startsAt.plusMinutes(minutes))
}

fun assertDomain(message: String? = null, block: () -> Unit): DomainError {
    val e = kotlin.test.assertFailsWith<DomainError> { block() }
    if (message != null) kotlin.test.assertTrue(e.message!!.contains(message), "«${e.message}» не содержит «$message»")
    return e
}
