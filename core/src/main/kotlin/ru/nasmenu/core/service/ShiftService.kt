package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Field
import ru.nasmenu.core.Format
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.User
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.util.Geo
import ru.nasmenu.core.util.toDb
import java.time.Duration
import java.time.LocalDateTime
import java.util.Random

data class ShiftDraft(
    val title: String,
    val category: Category,
    val city: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val startsAt: LocalDateTime,
    val endsAt: LocalDateTime,
    val pay: Int,
    val slots: Int,
    val description: String = "",
)

class ShiftService(
    private val store: Store,
    private val clock: Clock,
    private val rules: Rules,
    private val users: UserService,
    private val notices: NoticeService,
    private val random: Random,
) {
    private val q get() = store.db.shiftsQueries

    companion object {
        /** Смену нельзя опубликовать менее чем за час до начала. */
        val MIN_LEAD: Duration = Duration.ofHours(1)
        val MAX_AHEAD: Duration = Duration.ofDays(60)
        val MIN_DURATION: Duration = Duration.ofHours(1)
        val MAX_DURATION: Duration = Duration.ofHours(16)
        const val MIN_PAY = 300
        const val MAX_PAY = 50_000
        const val MAX_SLOTS = 100
        const val PAGE = 50L
    }

    // --- проверки -------------------------------------------------------------------------
    fun validateTime(startsAt: LocalDateTime, endsAt: LocalDateTime) {
        val now = clock.now()
        if (startsAt.isBefore(now.plus(MIN_LEAD))) fail("Смена должна начинаться не раньше чем через час.", Field.TIME)
        if (startsAt.isAfter(now.plus(MAX_AHEAD))) fail("Публиковать смены можно не более чем на 60 дней вперёд.", Field.DATE)
        val duration = Duration.between(startsAt, endsAt)
        if (duration < MIN_DURATION || duration > MAX_DURATION) fail("Длительность смены — от 1 до 16 часов.", Field.TIME)
    }

    fun validateLocation(city: String, lat: Double, lon: Double) {
        val center = Regions.city(city) ?: fail("Сервис работает только в Крыму, ДНР и ЛНР.", Field.CITY)
        if (Geo.distanceM(lat, lon, center.lat, center.lon) > Regions.MAX_DISTANCE_FROM_CITY_KM * 1000) {
            fail("Точка на карте далеко от города $city. Укажите место проведения смены.", Field.LOCATION)
        }
    }

    fun validate(draft: ShiftDraft) {
        if (draft.title.trim().length !in 3..100) fail("Название смены — от 3 до 100 символов.", Field.TITLE)
        if (draft.address.trim().length !in 5..200) fail("Адрес — от 5 до 200 символов.", Field.ADDRESS)
        if (draft.description.length > 1000) fail("Описание — не длиннее 1000 символов.", Field.DESCRIPTION)
        if (draft.pay !in MIN_PAY..MAX_PAY) fail("Оплата за смену — от $MIN_PAY до $MAX_PAY ₽.", Field.PAY)
        if (draft.slots !in 1..MAX_SLOTS) fail("Количество мест — от 1 до $MAX_SLOTS.", Field.SLOTS)
        validateTime(draft.startsAt, draft.endsAt)
        validateLocation(draft.city, draft.lat, draft.lon)
    }

    private fun requireActiveEmployer(employerId: Long): User {
        val employer = users.require(employerId)
        if (!employer.isEmployer) fail("Создавать смены могут только работодатели.")
        if (employer.blocked) fail("Аккаунт компании заблокирован.")
        if (!employer.verified) fail("Компания ещё на проверке — публиковать смены пока нельзя.")
        return employer
    }

    // --- команды ----------------------------------------------------------------------------
    fun create(employerId: Long, draft: ShiftDraft, notify: Boolean = true): Shift {
        val (shift, employer) = store.write {
            val employer = requireActiveEmployer(employerId)
            validate(draft)
            val now = clock.now()
            q.insert(
                employerId, draft.title.trim(), draft.category.code, Regions.regionOf(draft.city)!!, draft.city,
                draft.address.trim(), draft.lat, draft.lon, draft.startsAt.toDb(), draft.endsAt.toDb(),
                draft.pay.toLong(), draft.slots.toLong(), draft.description.trim(),
                String.format("%04d", random.nextInt(10_000)), now.toDb(),
            )
            require(store.lastId()) to employer
        }
        if (notify) broadcast(shift, employer)
        return shift
    }

    /** Рассылка новой смены исполнителям города, подписанным на уведомления. */
    private fun broadcast(shift: Shift, employer: User) {
        val body = "${employer.displayName} · ${Format.range(shift.startsAt, shift.endsAt)} · " +
            "${Format.money(shift.pay)} · ${shift.address}"
        for (workerId in users.workerIdsForCity(shift.city)) {
            if (workerId == employer.id) continue
            notices.send(workerId, NoticeKind.NEW_SHIFT, "Новая смена: ${shift.title}", body, shiftId = shift.id)
        }
    }

    // --- запросы --------------------------------------------------------------------------
    fun get(id: Long): Shift? = store.read { q.byId(id).executeAsOneOrNull()?.toModel() }

    fun require(id: Long): Shift = get(id) ?: fail("Смена не найдена.")

    /** Открытые будущие смены со свободными местами, ближайшие — первыми. */
    fun listOpen(city: String, category: Category? = null, limit: Long = PAGE, offset: Long = 0): List<Shift> = store.read {
        val now = clock.now().toDb()
        val rows = if (category == null) q.listOpen(city, now, limit, offset).executeAsList()
        else q.listOpenByCategory(city, category.code, now, limit, offset).executeAsList()
        rows.map { it.toModel() }
    }

    fun listForEmployer(employerId: Long, includePast: Boolean = false): List<Shift> = store.read {
        val rows = if (includePast) q.forEmployerAll(employerId).executeAsList()
        else q.forEmployerUpcoming(employerId, clock.now().minusDays(1).toDb()).executeAsList()
        rows.map { it.toModel() }
    }

    /** Закрывает прошедшие смены, по которым не осталось незавершённых записей. */
    fun closeFinished(): Int = store.write {
        q.closeFinished(clock.now().minusHours(rules.autoConfirmAfterH.toLong()).toDb())
        store.changes().toInt()
    }
}
