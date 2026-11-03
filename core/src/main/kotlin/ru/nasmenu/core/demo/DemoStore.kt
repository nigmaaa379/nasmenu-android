package ru.nasmenu.core.demo

import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.City
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeParty
import ru.nasmenu.core.model.EmployerSummary
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutShift
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.TaxInfo
import ru.nasmenu.core.model.TaxStatus
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal data class DemoShift(
    val shift: Shift,
    val ownerId: Long,
    val extraBooked: Int = 0,
    /** Когда работодатель внёс оплату смены (безопасная сделка). */
    val paidAt: Instant? = null,
    /** Чем оплачена: страница оплаты, сохранённая карта или баланс. */
    val source: ru.nasmenu.core.model.FundingSource? = null,
    val methodTitle: String? = null,
)

internal data class DemoBooking(
    val record: BookingRecord,
    val workerId: Long,
    val ratedByWorker: Boolean = false,
    val ratedByEmployer: Boolean = false,
)

internal data class DemoPerson(val id: Long, val profile: Profile, val inn: String)

internal data class DemoPayout(val payout: Payout, val workerId: Long, val bookingId: Int? = null)

/** Состояние демо-сервера: чужие работодатели, исполнители, смены во всех городах. */
internal class DemoStore(val meta: Meta, val userId: Long) {
    var me = freshMe(userId, Instant.EPOCH)
    val shifts = linkedMapOf<Int, DemoShift>()
    val bookings = linkedMapOf<Int, DemoBooking>()
    val payouts = linkedMapOf<Int, DemoPayout>()
    val people = linkedMapOf<Long, DemoPerson>()
    val disputes = linkedMapOf<Int, Dispute>()
    /** Ставки компании по её тарифу (подключает [DemoApi]); `null` — одна комиссия `escrow.fee_pct`. */
    var pricingRates: (() -> ru.nasmenu.core.domain.Pricing.Rates)? = null
    private var nextId = 100

    companion object {
        fun confirmedTax(now: Instant) = TaxInfo(
            status = TaxStatus.CONFIRMED, form = "npd", formTitle = "Самозанятый (НПД)", checkedAt = now, canBook = true,
            message = "Статус подтверждён: Самозанятый (НПД).",
        )

        fun notRegisteredTax(now: Instant) = TaxInfo(
            status = TaxStatus.NOT_REGISTERED, checkedAt = now, canBook = false,
            message = "По данным ФНС вы не самозанятый и не ИП. Брать смены могут только самозанятые или ИП. " +
                "Оформите статус самозанятого в приложении «Мой налог» — это бесплатно и занимает 5–10 минут: " +
                "нужен паспорт или вход через Госуслуги. Затем нажмите «Проверить снова».",
        )

        const val DEMO_BIK = "044525225"

        /** Реквизиты демо-компании: проходят те же проверки, что на сервере. */
        fun demoCompany(inn: String, name: String, signatory: String, individual: Boolean = inn.length == 12) = Company(
            legalForm = if (individual) "ip" else "ooo",
            legalFormTitle = if (individual) "Индивидуальный предприниматель" else "Юрлицо (ООО, АО)",
            inn = inn, kpp = if (individual) "" else inn.take(4) + "01001",
            ogrn = if (individual) "304500116000157" else "1027700132195",
            fullName = if (individual) "Индивидуальный предприниматель $signatory" else name,
            shortName = name, legalAddress = "295000, Республика Крым, г. Симферополь, ул. Киевская, д. 1",
            source = "registry", registryStatus = "active", signatoryName = signatory,
            signatoryPosition = if (individual) "Индивидуальный предприниматель" else "Генеральный директор",
            signatoryBasis = if (individual) "egrip" else "charter",
            signatoryBasisTitle = if (individual) "Запись в ЕГРИП (ИП подписывает сам)" else "Устав",
            bik = DEMO_BIK, bankName = "ПАО Сбербанк", corrAccount = "30101810400000000225",
            account = Validation.withAccountKey(DEMO_BIK, "40702810000000012345"), docEmail = "docs@example.ru",
        )

        /** Новый демо-аккаунт: вход через Telegram. */
        fun freshMe(userId: Long, now: Instant) = Me(
            userId = userId, telegramId = 100_000 + userId, isAdmin = true, registered = false, profile = null,
            identities = listOf(Identity(1, "telegram", "Telegram", "@demo_user", now, removable = true)),
        )

        const val NO_BANK = "Исполнитель не указал банк для выплаты по СБП"
        /** Участники СБП — как список сервера, пока платёжный партнёр не отдал свой. */
        val SBP_BANKS = listOf(
            "Сбербанк", "Т-Банк", "ВТБ", "Альфа-Банк", "Газпромбанк", "Райффайзенбанк", "Озон Банк", "Яндекс Банк",
            "Совкомбанк", "Почта Банк", "ПСБ", "Росбанк", "МТС Банк", "Россельхозбанк", "Уралсиб", "Открытие",
            "Банк РНКБ", "Генбанк", "ЧБРР", "Банк Санкт-Петербург", "Ак Барс", "Хоум Банк", "Ренессанс Банк",
        )
    }

    fun makeId(): Int = ++nextId

    /** Смена с актуальными счётчиками мест. */
    fun withCounts(shift: Shift): Shift {
        val counted = setOf(BookingStatus.BOOKED, BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED)
        val own = bookings.values.count { it.record.shiftId == shift.id && it.record.status in counted }
        val booked = min(shift.slots, own + (shifts[shift.id]?.extraBooked ?: 0))
        return shift.copy(booked = booked, freeSlots = max(0, shift.slots - booked))
    }

    fun makeRecord(shift: Shift, status: BookingStatus, createdAt: Instant): BookingRecord {
        val rules = meta.rules
        return BookingRecord(
            id = makeId(), shiftId = shift.id, status = status, createdAt = createdAt,
            checkinOpensAt = shift.startsAt.minusSeconds(rules.checkinBeforeMin * 60L),
            checkinClosesAt = shift.startsAt.plusSeconds(rules.checkinAfterMin * 60L),
            freeCancelUntil = shift.startsAt.minusSeconds(rules.freeCancelHours * 3600L),
            rateUntil = shift.endsAt.plusSeconds(rules.ratingWindowDays * 86_400L),
        )
    }

    private data class Template(
        val title: String, val category: String, val employer: Long, val pay: Int, val hours: Double,
        val slots: Int, val address: String, val description: String,
    )

    private data class Owner(val name: String, val rating: Double?, val count: Int)

    private val templates = listOf(
        Template("Сборщик заказов на склад", "warehouse", 50, 2800, 12.0, 6, "ул. Промышленная, 12",
            "Сборка заказов по ТСД, работа в тёплом складе. Обед за счёт компании."),
        Template("Горничная в отель", "hospitality", 51, 2600, 8.0, 3, "наб. Ленина, 5",
            "Уборка номеров после выезда гостей. Форма выдаётся."),
        Template("Помощник повара", "food", 52, 2400, 10.0, 2, "ул. Пушкина, 21",
            "Заготовки, нарезка, поддержание порядка на кухне. Нужна медкнижка."),
        Template("Уборка офиса после ремонта", "cleaning", 53, 3000, 6.0, 4, "пр. Победы, 88",
            "Мытьё окон и полов, вынос строительного мусора. Инвентарь наш."),
        Template("Сбор урожая черешни", "agro", 54, 2200, 8.0, 15, "с. Солнечное, сад № 3",
            "Сбор в ящики, развоз от точки сбора. Головной убор обязателен."),
        Template("Грузчик на разгрузку фуры", "warehouse", 50, 1800, 4.0, 2, "ул. Складская, 4",
            "Разгрузка коробок до 20 кг, есть тележки."),
        Template("Промоутер на дегустацию", "promo", 52, 1500, 5.0, 2, "ТЦ «Центральный», 1 этаж",
            "Угощать гостей и рассказывать о новинках меню."),
        Template("Продавец-кассир", "retail", 53, 2500, 10.0, 1, "ул. Гагарина, 14",
            "Работа на кассе и выкладка товара. Обучение на месте."),
        Template("Курьер на велосипеде", "delivery", 50, 2000, 6.0, 3, "ул. Киевская, 41",
            "Доставка по району до 3 км. Велосипед и сумка выдаются."),
        Template("Разнорабочий на стройку", "construction", 54, 3200, 9.0, 5, "мкр. Новый, участок 7",
            "Подсобные работы, перенос материалов. Спецодежда выдаётся."),
    )

    private val employers = listOf(
        50L to Owner("ООО «Ромашка Логистик»", 4.8, 23), 51L to Owner("Отель «Ривьера»", 4.6, 41),
        52L to Owner("Кафе «Набережная»", 4.9, 12), 53L to Owner("Клининг Плюс", 4.5, 8),
        54L to Owner("Агрохолдинг «Солнечный»", 4.7, 15),
    )

    private data class Worker(val id: Long, val name: String, val rating: Double?, val count: Int, val strikes: Int)

    private val workers = listOf(
        Worker(70, "Иван Петров", 4.9, 18, 0), Worker(71, "Мария Соколова", 4.7, 9, 0), Worker(72, "Артём Ким", null, 0, 0),
        Worker(73, "Алина Руденко", 4.4, 5, 1), Worker(74, "Дмитрий Ли", 5.0, 3, 0),
    )

    private fun startOfDay(now: Instant): Instant = MoscowTime.zoned(now).truncatedTo(ChronoUnit.DAYS).toInstant()

    private fun dayHour(today: Instant, day: Long, hour: Long): Instant =
        MoscowTime.zoned(today).plusDays(day).plusHours(hour).toInstant()

    private fun masked(inn: String) = "•".repeat(max(0, inn.length - 4)) + inn.takeLast(4)

    /** Чужие работодатели, исполнители и открытые смены во всех городах. */
    fun seedMarketplace(now: Instant) {
        for ((id, owner) in employers) {
            people[id] = DemoPerson(id, Profile(
                role = Role.EMPLOYER, fullName = "Менеджер", companyName = owner.name, displayName = owner.name,
                phone = "+7978555%04d".format(id), region = "Крым", city = "Симферополь", innMasked = "••••••7389",
                verified = true, rating = owner.rating, ratingCount = owner.count,
            ), "7707083893")
        }
        for ((id, name, city, region, inn) in listOf(
            listOf("60", "ИП Новиков", "Ялта", "Крым", "500100732259"),
            listOf("61", "ООО «Южный берег»", "Донецк", "ДНР", "7707083893"),
        )) {
            val pid = id.toLong()
            people[pid] = DemoPerson(pid, Profile(
                role = Role.EMPLOYER, fullName = "Новиков Сергей", companyName = name, displayName = name,
                phone = "+7978444%04d".format(pid), region = region, city = city, innMasked = masked(inn),
                company = demoCompany(inn, name, "Новиков Сергей Петрович").let {
                    if (pid == 61L) it.copy(source = "manual", registryStatus = "") else it
                },
            ), inn)
        }
        for (w in workers) {
            people[w.id] = DemoPerson(w.id, Profile(
                role = Role.WORKER, fullName = w.name, displayName = w.name, phone = "+7978333%04d".format(w.id),
                region = "Крым", city = "Симферополь", innMasked = "••••••2259", strikes = w.strikes,
                rating = w.rating, ratingCount = w.count, payoutBank = "Сбербанк", tax = confirmedTax(now),
            ), "500100732259")
        }
        val today = startOfDay(now)
        meta.cities.forEachIndexed { cityIndex, city ->
            for (slot in 0 until 4) {
                val template = templates[(cityIndex * 3 + slot) % templates.size]
                val start = when (slot) {
                    0 -> MoscowTime.nextRoundHour(now, plusHours = 2)
                    1 -> dayHour(today, 1, 8)
                    2 -> dayHour(today, 1, 14)
                    else -> dayHour(today, 2L + cityIndex % 3, 9)
                }
                val offset = (slot - 2) * 0.006
                val shift = makeShift(template, city, start, city.lat + offset, city.lon - offset)
                val taken = if (slot == 1) max(0, template.slots - 1) else template.slots / 3
                shifts[shift.id] = DemoShift(shift, template.employer, taken)
            }
        }
        seedDispute(now, today)
        for ((worker, amount, daysAgo, paid) in listOf(
            listOf(70L, 2800, 2, false), listOf(73L, 2200, 1, false), listOf(71L, 2600, 10, true),
        )) {
            val id = makeId()
            val created = now.minusSeconds((daysAgo as Int) * 86_400L)
            val isPaid = paid as Boolean
            payouts[id] = DemoPayout(Payout(
                id = id, amount = amount as Int, status = if (isPaid) PayoutStatus.PAID else PayoutStatus.PENDING,
                createdAt = created, paidAt = if (isPaid) created.plusSeconds(86_400) else null,
                shift = PayoutShift(0, "Сборщик заказов на склад", created.minusSeconds(43_200)),
            ), worker as Long)
        }
    }

    /** Спор для раздела администратора: работодатель не подтверждает отработанную смену. */
    private fun seedDispute(now: Instant, today: Instant) {
        val city = meta.cities.firstOrNull() ?: return
        val shift = makeShift(templates[1], city, dayHour(today, -1, 10), city.lat + 0.01, city.lon + 0.01)
            .let { it.copy(status = ShiftStatus.CLOSED) }
        shifts[shift.id] = DemoShift(shift, templates[1].employer, paidAt = shift.startsAt.minusSeconds(2 * 86_400))
        val record = makeRecord(shift, BookingStatus.CHECKED_OUT, shift.startsAt.minusSeconds(86_400))
            .copy(checkinAt = shift.startsAt.minusSeconds(420), checkoutAt = shift.endsAt)
        bookings[record.id] = DemoBooking(record, 73)
        val id = makeId()
        disputes[id] = Dispute(
            id = id, bookingId = record.id, openedBy = DisputeParty.WORKER, reason = "not_confirmed",
            reasonTitle = "Работодатель не подтверждает смену",
            comment = "Отработала всю смену, ушла в 18:00 с разрешения администратора, но смену не подтверждают и не отвечают на звонки.",
            createdAt = maxOf(shift.endsAt, now.minusSeconds(3 * 3600)),
        )
    }

    private fun makeShift(template: Template, city: City, start: Instant, lat: Double, lon: Double, owner: Owner? = null): Shift {
        val category = meta.category(template.category)
        val region = meta.regionOfCity(city.name)?.name ?: ""
        val employer = owner ?: employers.firstOrNull { it.first == template.employer }?.second ?: Owner("Работодатель", null, 0)
        val id = makeId()
        val end = start.plusSeconds((template.hours * 3600).roundToLong())
        return Shift(
            id = id, title = template.title, category = template.category,
            categoryTitle = category?.title ?: template.category, region = region, city = city.name,
            address = template.address, lat = lat, lon = lon, startsAt = start, endsAt = end,
            pay = template.pay, slots = template.slots, description = template.description,
            employer = EmployerSummary(employer.name, employer.rating, employer.count),
            checkinCode = "%04d".format(1000 + (id * 37) % 9000),
            funded = true,
        )
    }

    /** Регистрация исполнителя + его история: смена скоро (окно отметки открыто), завершённые смены, выплаты. */
    fun applyWorker(fullName: String, birthDate: String, phone: String, city: String, inn: String, now: Instant,
                    tax: TaxInfo = confirmedTax(now)) {
        val region = meta.regionOfCity(city)?.name ?: ""
        me = me.copy(registered = true, profile = Profile(
            role = Role.WORKER, fullName = fullName, displayName = fullName, phone = phone, region = region, city = city,
            innMasked = masked(inn), birthDate = birthDate, verified = true, maxStrikes = meta.rules.maxStrikes,
            rating = 4.9, ratingCount = 7, tax = tax,
        ))
        val place = meta.city(city) ?: return
        val today = startOfDay(now)
        val minute = MoscowTime.zoned(now).minute
        val soonStart = MoscowTime.zoned(now).plusMinutes(20L + (5 - minute % 5) % 5).withSecond(0).withNano(0).toInstant()
        data class Plan(val t: Template, val start: Instant, val status: BookingStatus, val rated: Boolean, val payout: PayoutStatus?)
        val plan = listOf(
            Plan(templates[0], soonStart, BookingStatus.BOOKED, false, null),
            Plan(templates[3], dayHour(today, 3, 9), BookingStatus.BOOKED, false, null),
            Plan(templates[2], dayHour(today, -1, 9), BookingStatus.COMPLETED, false, PayoutStatus.PENDING),
            Plan(templates[1], dayHour(today, -6, 10), BookingStatus.COMPLETED, true, PayoutStatus.PAID),
            Plan(templates[5], dayHour(today, -9, 8), BookingStatus.CANCELLED, false, null),
        )
        plan.forEachIndexed { index, p ->
            val offset = 0.002 * (index + 1)
            val shift = makeShift(p.t, place, p.start, place.lat + offset, place.lon + offset)
            shifts[shift.id] = DemoShift(shift, p.t.employer, p.t.slots / 2)
            var record = makeRecord(shift, p.status, p.start.minusSeconds(2 * 86_400))
            if (p.status == BookingStatus.COMPLETED) {
                record = record.copy(checkinAt = p.start.minusSeconds(600), checkoutAt = shift.endsAt)
            }
            if (p.status == BookingStatus.CANCELLED) record = record.copy(cancelledAt = p.start.minusSeconds(86_400))
            bookings[record.id] = DemoBooking(record, userId, ratedByWorker = p.rated)
            if (p.payout != null) {
                val id = makeId()
                payouts[id] = DemoPayout(Payout(
                    id = id, amount = shift.pay, status = p.payout, createdAt = shift.endsAt,
                    paidAt = if (p.payout == PayoutStatus.PAID) shift.endsAt.plusSeconds(86_400) else null,
                    shift = PayoutShift(shift.id, shift.title, shift.startsAt),
                    error = if (p.payout == PayoutStatus.PENDING) NO_BANK else null,
                ), userId, record.id)
            }
        }
    }

    /** Регистрация работодателя (в демо компания сразу проверена) + смены с составом в разных статусах. */
    fun applyEmployer(requisites: Company, contact: String, phone: String, city: String, now: Instant) {
        val region = meta.regionOfCity(city)?.name ?: ""
        val company = requisites.shortName.ifEmpty { requisites.fullName }
        me = me.copy(registered = true, profile = Profile(
            role = Role.EMPLOYER, fullName = contact, companyName = company, displayName = company, phone = phone,
            region = region, city = city, innMasked = masked(requisites.inn), verified = true, maxStrikes = meta.rules.maxStrikes,
            rating = 4.8, ratingCount = 11, company = requisites.copy(updatedAt = now),
        ))
        val place = meta.city(city) ?: return
        val today = startOfDay(now)
        val owner = Owner(company, 4.8, 11)
        val started = now.minusSeconds(90 * 60).truncatedTo(ChronoUnit.MINUTES)
        val plan = listOf(
            Triple(templates[0], started, listOf(Triple(70L, BookingStatus.CHECKED_IN, false),
                Triple(71L, BookingStatus.BOOKED, false), Triple(72L, BookingStatus.CHECKED_OUT, false))),
            Triple(templates[8], dayHour(today, 1, 9), listOf(Triple(73L, BookingStatus.BOOKED, false),
                Triple(74L, BookingStatus.BOOKED, false))),
            Triple(templates[5], dayHour(today, -2, 9), listOf(Triple(70L, BookingStatus.COMPLETED, false),
                Triple(74L, BookingStatus.COMPLETED, true))),
        )
        plan.forEachIndexed { index, (template, start, roster) ->
            val offset = 0.003 * (index + 1)
            val shift = makeShift(template, place, start, place.lat - offset, place.lon + offset, owner)
            shifts[shift.id] = DemoShift(shift, userId)
            for ((worker, status, rated) in roster) {
                var record = makeRecord(shift, status, start.minusSeconds(86_400))
                if (status in setOf(BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED)) {
                    record = record.copy(checkinAt = start.minusSeconds(300))
                }
                if (status in setOf(BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED)) {
                    record = record.copy(checkoutAt = minOf(now, shift.endsAt))
                }
                bookings[record.id] = DemoBooking(record, worker, ratedByEmployer = rated)
                if (status == BookingStatus.COMPLETED) {
                    val id = makeId()
                    payouts[id] = DemoPayout(Payout(
                        id = id, amount = shift.pay, status = PayoutStatus.PAID, createdAt = shift.endsAt,
                        paidAt = shift.endsAt.plusSeconds(600), shift = PayoutShift(shift.id, shift.title, shift.startsAt),
                    ), worker, record.id)
                }
            }
        }
    }
}
