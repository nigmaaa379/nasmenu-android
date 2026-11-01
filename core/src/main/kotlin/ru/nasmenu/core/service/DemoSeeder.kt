package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Store
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.util.toDb
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Random

/**
 * Демо-данные: проверенные компании со сменами на ближайшие дни, исполнители с записями,
 * смена, ожидающая подтверждения, и начисление к выплате. Позволяет пройти весь путь
 * на одном телефоне. Все демо-аккаунты помечены флагом demo.
 */
class DemoSeeder(
    private val store: Store,
    private val clock: Clock,
    private val users: UserService,
    private val random: Random,
) {
    private data class Company(
        val name: String, val contact: String, val phone: String, val city: String,
        val category: Category, val address: String, val templates: List<Template>,
    )

    private data class Template(
        val title: String, val start: LocalTime, val end: LocalTime, val pay: Int, val slots: Int, val description: String,
    )

    private val companies = listOf(
        Company(
            "Склад «Таврида»", "Ольга Соколова", "+79780000101", "Симферополь", Category.WAREHOUSE, "ул. Киевская, 189",
            listOf(
                Template("Сборщик заказов", LocalTime.of(8, 0), LocalTime.of(20, 0), 3200, 6,
                    "Сборка заказов по терминалу, работа в паре. Перчатки и спецодежда выдаём."),
                Template("Грузчик на разгрузку фуры", LocalTime.of(18, 0), LocalTime.of(23, 0), 2000, 3,
                    "Разгрузка коробок до 15 кг. Оплата после подтверждения смены."),
            ),
        ),
        Company(
            "Кафе «Морской бриз»", "Артём Ильин", "+79780000102", "Севастополь", Category.FOOD, "пр-т Нахимова, 5",
            listOf(
                Template("Помощник повара", LocalTime.of(9, 0), LocalTime.of(18, 0), 2700, 2,
                    "Нарезка, заготовки, чистота на кухне. Нужна санитарная книжка."),
                Template("Официант на банкет", LocalTime.of(17, 0), LocalTime.of(23, 0), 2400, 4,
                    "Свадебный банкет на 60 гостей. Белый верх, чёрный низ."),
            ),
        ),
        Company(
            "Отель «Ялта-Парк»", "Наталья Белова", "+79780000103", "Ялта", Category.HOSPITALITY, "ул. Свердлова, 12",
            listOf(
                Template("Горничная", LocalTime.of(9, 0), LocalTime.of(17, 0), 2600, 3,
                    "Уборка номеров по чек-листу, 12–14 номеров за смену."),
            ),
        ),
        Company(
            "Маркет «Донбасс»", "Игорь Ткаченко", "+79490000104", "Донецк", Category.RETAIL, "ул. Артёма, 120",
            listOf(
                Template("Выкладка товара", LocalTime.of(7, 0), LocalTime.of(15, 0), 2200, 4,
                    "Выкладка и ротация товара в торговом зале."),
                Template("Кассир на выходные", LocalTime.of(10, 0), LocalTime.of(22, 0), 3000, 2,
                    "Работа на кассе, обучение в начале смены."),
            ),
        ),
        Company(
            "Порт-Логистик", "Сергей Мельник", "+79490000105", "Мариуполь", Category.DELIVERY, "пр-т Мира, 48",
            listOf(
                Template("Курьер пешком по району", LocalTime.of(10, 0), LocalTime.of(18, 0), 2500, 5,
                    "Доставка заказов в радиусе 2 км. Термосумку выдаём."),
            ),
        ),
        Company(
            "Клининг «Чистый город»", "Елена Гриценко", "+79590000106", "Луганск", Category.CLEANING, "ул. Советская, 54",
            listOf(
                Template("Уборка офиса после ремонта", LocalTime.of(9, 0), LocalTime.of(16, 0), 2800, 3,
                    "Генеральная уборка, инвентарь и химия наши."),
            ),
        ),
    )

    private val workers = listOf(
        WorkerForm("Анна Ковалёва", "14.05.1999", "+79780000201", "Симферополь", "", true),
        WorkerForm("Дмитрий Орлов", "02.11.1996", "+79490000202", "Донецк", "", true),
        WorkerForm("Мария Литвин", "23.08.2001", "+79590000203", "Луганск", "", true),
    )

    fun isSeeded(): Boolean = store.read { store.db.usersQueries.countDemo().executeAsOne() > 0 }

    /** Заполняет базу примерами. Повторный вызов ничего не делает. Возвращает число созданных смен. */
    fun seed(): Int {
        if (isSeeded()) return 0
        return store.write {
            val now = clock.now()
            val today = now.toLocalDate()
            val employerIds = companies.mapIndexed { i, c ->
                users.registerEmployer(
                    EmployerForm(c.name, c.contact, c.phone, c.city, demoInn10(1001 + i), consent = true),
                    demo = true, verified = true,
                ).id
            }
            val workerIds = workers.mapIndexed { i, w -> users.registerWorker(w.copy(inn = demoInn12(2001 + i)), demo = true).id }

            var created = 0
            val shiftIds = mutableListOf<Long>()
            companies.forEachIndexed { ci, c ->
                for (day in 1..5) {
                    val t = c.templates[(day + ci) % c.templates.size]
                    val date = today.plusDays(day.toLong())
                    shiftIds += insertShift(employerIds[ci], c, t, date.atTime(t.start), endOf(date.atTime(t.start), t.end))
                    created++
                }
            }
            // Сегодняшняя вечерняя смена «Таврида» — если до неё больше часа.
            val tonight = today.atTime(19, 0)
            if (tonight.isAfter(now.plusHours(2))) {
                val c = companies[0]
                shiftIds += insertShift(employerIds[0], c, c.templates[1], tonight, tonight.plusHours(4))
                created++
            }

            val b = store.db.bookingsQueries
            // Анна записана на завтрашнюю смену склада, Дмитрий — на смену маркета.
            b.insert(shiftIds[0], workerIds[0], now.toDb())
            b.insert(shiftIds[3 * 5 + 0], workerIds[1], now.toDb())

            // Вчерашняя смена склада: Анна отметилась и завершила — ждёт подтверждения компании.
            val c0 = companies[0]
            val yStart = today.minusDays(1).atTime(8, 0)
            val pastShift = insertShift(employerIds[0], c0, c0.templates[0], yStart, yStart.plusHours(12))
            b.insert(pastShift, workerIds[0], yStart.minusDays(2).toDb())
            val waiting = store.lastId()
            b.checkIn(yStart.minusMinutes(10).toDb(), waiting)
            b.checkOut(yStart.plusHours(12).toDb(), waiting)

            // Неделю назад: смена склада подтверждена и выплачена, стороны оценили друг друга.
            val wStart = today.minusDays(7).atTime(8, 0)
            val weekShift = insertShift(employerIds[0], c0, c0.templates[0], wStart, wStart.plusHours(12))
            b.insert(weekShift, workerIds[0], wStart.minusDays(2).toDb())
            val paid = store.lastId()
            b.checkIn(wStart.minusMinutes(7).toDb(), paid)
            b.checkOut(wStart.plusHours(12).toDb(), paid)
            b.transition(BookingStatus.COMPLETED.code, paid, listOf(BookingStatus.CHECKED_OUT.code))
            store.db.payoutsQueries.insertOrIgnore(paid, workerIds[0], c0.templates[0].pay.toLong(), wStart.plusHours(13).toDb())
            store.db.payoutsQueries.markPaid(wStart.plusDays(1).toDb(), "demo", store.lastId())
            store.db.ratingsQueries.insertOrIgnore(paid, employerIds[0], workerIds[0], 5, wStart.plusHours(14).toDb())
            store.db.ratingsQueries.insertOrIgnore(paid, workerIds[0], employerIds[0], 5, wStart.plusHours(15).toDb())

            // Позавчерашняя смена в Луганске: подтверждена, начисление ждёт выплаты.
            val c5 = companies[5]
            val dStart = today.minusDays(2).atTime(9, 0)
            val doneShift = insertShift(employerIds[5], c5, c5.templates[0], dStart, dStart.plusHours(7))
            b.insert(doneShift, workerIds[2], dStart.minusDays(1).toDb())
            val done = store.lastId()
            b.checkIn(dStart.minusMinutes(5).toDb(), done)
            b.checkOut(dStart.plusHours(7).toDb(), done)
            b.transition(BookingStatus.COMPLETED.code, done, listOf(BookingStatus.CHECKED_OUT.code))
            store.db.payoutsQueries.insertOrIgnore(done, workerIds[2], c5.templates[0].pay.toLong(), dStart.plusHours(8).toDb())
            created
        }
    }

    private fun endOf(start: LocalDateTime, end: LocalTime): LocalDateTime {
        val e = start.toLocalDate().atTime(end)
        return if (e.isAfter(start)) e else e.plusDays(1)
    }

    private fun insertShift(employerId: Long, c: Company, t: Template, start: LocalDateTime, end: LocalDateTime): Long {
        val center = Regions.city(c.city)!!
        // Точка объекта — в пределах 1–2 км от центра города.
        val lat = center.lat + (random.nextDouble() - 0.5) * 0.02
        val lon = center.lon + (random.nextDouble() - 0.5) * 0.02
        store.db.shiftsQueries.insert(
            employerId, t.title, c.category.code, center.region, c.city, c.address, lat, lon,
            start.toDb(), end.toDb(), t.pay.toLong(), t.slots.toLong(), t.description,
            String.format("%04d", random.nextInt(10_000)), clock.now().toDb(),
        )
        return store.lastId()
    }

    companion object {
        private val W10 = intArrayOf(2, 4, 10, 3, 5, 9, 4, 6, 8)
        private val W11 = intArrayOf(7, 2, 4, 10, 3, 5, 9, 4, 6, 8)
        private val W12 = intArrayOf(3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8)

        private fun check(d: String, w: IntArray) = w.indices.sumOf { (d[it] - '0') * w[it] } % 11 % 10

        /** Корректный по контрольной сумме ИНН юрлица из 9-значной основы (только для демо и тестов). */
        fun demoInn10(seed: Int): String {
            val base = "91" + seed.toString().padStart(7, '0')
            return base + check(base, W10)
        }

        /** Корректный ИНН физлица из 10-значной основы (только для демо и тестов). */
        fun demoInn12(seed: Int): String {
            val base = "91" + seed.toString().padStart(8, '0')
            val d11 = base + check(base, W11)
            return d11 + check(d11, W12)
        }
    }
}
