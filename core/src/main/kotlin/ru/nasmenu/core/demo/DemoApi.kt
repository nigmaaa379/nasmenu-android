package ru.nasmenu.core.demo

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.Geo
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.domain.issues
import ru.nasmenu.core.domain.trimmed
import ru.nasmenu.core.model.AdminPayout
import ru.nasmenu.core.model.AdminPayoutWorker
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.AdminUser
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingCancellation
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.CheckInProof
import ru.nasmenu.core.model.Earnings
import ru.nasmenu.core.model.EmployerRegistration
import ru.nasmenu.core.model.EmployerSummary
import ru.nasmenu.core.model.LoginPoll
import ru.nasmenu.core.model.LoginStart
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Page
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutShift
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.PendingPayouts
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.RatingResult
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.RosterWorker
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftCancellation
import ru.nasmenu.core.model.ShiftDetail
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.FieldError
import ru.nasmenu.core.net.SmenaApi
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Демо-сервер в памяти: те же правила, что у настоящего API, но без сети и Telegram.
 * Нужен для демо-режима (посмотреть приложение без аккаунта), превью и тестов.
 *
 * @param registeredAs сразу зарегистрированный пользователь (для тестов); `null` — пройти регистрацию.
 * @param latencyMs искусственная задержка, чтобы в демо были видны состояния загрузки.
 */
class DemoApi(
    private val clock: () -> Instant = Instant::now,
    registeredAs: Role? = null,
    signedIn: Boolean = false,
    private val latencyMs: Long = 0,
) : SmenaApi {
    companion object {
        const val USER_ID: Long = 1
        private fun error(status: Int, code: String, message: String, details: List<FieldError> = emptyList()) =
            ApiError.Server(status, code, message, details)
    }

    private val meta: Meta = DemoMeta.meta
    private val lock = Mutex()
    private var signedIn = signedIn || registeredAs != null
    private val store = DemoStore(meta, USER_ID)

    init {
        val start = clock()
        store.seedMarketplace(start)
        when (registeredAs) {
            Role.WORKER -> store.applyWorker("Анна Смирнова", "2000-04-12", "+79781234567", "Симферополь", "500100732259", start)
            Role.EMPLOYER -> store.applyEmployer("ООО «Южный склад»", "Олег Савченко", "+79787654321", "Симферополь", "7707083893", start)
            null -> Unit
        }
    }

    private var me: Me
        get() = store.me
        set(value) { store.me = value }
    private val shifts get() = store.shifts
    private val bookings get() = store.bookings
    private val payouts get() = store.payouts
    private val people get() = store.people

    private suspend fun <T> op(block: () -> T): T {
        if (latencyMs > 0) delay(latencyMs)
        return lock.withLock { block() }
    }

    // region Вход

    override suspend fun startLogin(): LoginStart = op {
        LoginStart(
            id = "demo", secret = "demo", expiresAt = clock().plusSeconds(600),
            deepLink = "https://t.me/${meta.botUsername}?start=login_demo",
            appLink = "tg://resolve?domain=${meta.botUsername}&start=login_demo",
        )
    }

    override suspend fun pollLogin(id: String, secret: String): LoginPoll = op {
        signedIn = true
        LoginPoll.Approved(SessionToken("demo", expiresAt = clock().plusSeconds(30 * 86_400L), telegramId = USER_ID))
    }

    override suspend fun hasSession(): Boolean = lock.withLock { signedIn }

    override suspend fun logout() {
        lock.withLock { signedIn = false }
    }

    // endregion
    // region Профиль

    override suspend fun meta(): Meta = op { meta }

    override suspend fun me(): Me = op {
        requireSession()
        me
    }

    override suspend fun registerWorker(registration: WorkerRegistration): Me = op {
        requireSession()
        val issues = linkedMapOf<String, String>()
        if (!registration.consent) issues["consent"] = "Нужно согласие на обработку данных."
        val name = Validation.name(registration.fullName, field = "full_name", label = "ФИО").collect(issues)
        val phone = Validation.phone(registration.phone).collect(issues)
        val inn = Validation.inn(registration.inn, personOnly = true).collect(issues)
        if (meta.city(registration.city) == null) issues["city"] = "Выберите город из списка."
        throwIfInvalid(issues)
        store.applyWorker(name!!, registration.birthDate, phone!!, registration.city, inn!!, clock())
        me
    }

    override suspend fun registerEmployer(registration: EmployerRegistration): Me = op {
        requireSession()
        val issues = linkedMapOf<String, String>()
        if (!registration.consent) issues["consent"] = "Нужно согласие на обработку данных."
        val company = Validation.name(registration.companyName, field = "company_name", label = "Название компании").collect(issues)
        val contact = Validation.name(registration.contactName, field = "contact_name", label = "Контактное лицо").collect(issues)
        val phone = Validation.phone(registration.phone).collect(issues)
        val inn = Validation.inn(registration.inn, personOnly = false).collect(issues)
        if (meta.city(registration.city) == null) issues["city"] = "Выберите город из списка."
        throwIfInvalid(issues)
        store.applyEmployer(company!!, contact!!, phone!!, registration.city, inn!!, clock())
        me
    }

    override suspend fun updateProfile(update: ProfileUpdate): Me = op {
        var profile = requireProfile()
        val issues = linkedMapOf<String, String>()
        update.city?.let { city ->
            val region = meta.regionOfCity(city)
            if (region != null) profile = profile.copy(city = city, region = region.name)
            else issues["city"] = "Выберите город из списка."
        }
        update.notifyNew?.let { profile = profile.copy(notifyNew = it) }
        update.payoutBank?.let { bank ->
            if (bank.isEmpty()) profile = profile.copy(payoutBank = null)
            else Validation.bankName(bank).collect(issues)?.let { profile = profile.copy(payoutBank = it) }
        }
        throwIfInvalid(issues)
        me = me.copy(profile = profile)
        me
    }

    override suspend fun deleteAccount() = op {
        requireSession()
        bookings.entries.removeAll { it.value.workerId == USER_ID }
        shifts.entries.removeAll { it.value.ownerId == USER_ID }
        me = Me(USER_ID, isAdmin = true, registered = false, profile = null)
        signedIn = false
    }

    // endregion
    // region Смены

    override suspend fun shifts(city: String?, category: String?, limit: Int, offset: Int): Page<Shift> = op {
        val profile = requireProfile()
        val target = city ?: profile.city
        val now = clock()
        val minBook = meta.rules.minBookBeforeMin * 60L
        val open = shifts.values
            .filter { it.shift.city == target && it.shift.status == ShiftStatus.OPEN && it.ownerId != USER_ID }
            .filter { Duration.between(now, it.shift.startsAt).seconds >= minBook }
            .filter { category == null || it.shift.category == category }
            .map { store.withCounts(it.shift) }
            .sortedWith(compareBy<Shift> { it.startsAt }.thenBy { it.id })
        Page(open.drop(offset).take(limit), hasMore = open.size > offset + limit, offset = offset)
    }

    override suspend fun shift(id: Int): ShiftDetail = op {
        requireProfile()
        val stored = requireShift(id)
        var shift = store.withCounts(stored.shift)
        if (stored.ownerId != USER_ID) shift = shift.copy(checkinCode = null)
        val mine = bookings.values
            .filter { it.record.shiftId == id && it.workerId == USER_ID }
            .maxByOrNull { it.record.createdAt }
            ?.let { recordWithRating(it, forEmployer = false) }
        ShiftDetail(shift, mine)
    }

    override suspend fun createShift(draft: ShiftDraft): Shift = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Создавать смены могут только работодатели.")
        val clean = draft.trimmed()
        val issues = clean.issues(meta, clock())
        issues.values.sorted().firstOrNull()?.let { throw error(422, "rule_violation", it) }
        val category = meta.category(clean.category)
        val region = meta.regionOfCity(clean.city)
        if (category == null || region == null) throw error(422, "rule_violation", "Выберите категорию и город.")
        val id = store.makeId()
        val shift = Shift(
            id = id, title = clean.title, category = category.code, categoryTitle = category.title,
            region = region.name, city = clean.city, address = clean.address, lat = clean.lat, lon = clean.lon,
            startsAt = clean.startsAt, endsAt = clean.endsAt, pay = clean.pay, slots = clean.slots,
            description = clean.description,
            employer = EmployerSummary(profile.displayName, profile.rating, profile.ratingCount),
            checkinCode = "%04d".format(1000 + id % 9000),
        )
        shifts[id] = DemoShift(shift, USER_ID)
        shift
    }

    override suspend fun cancelShift(id: Int): ShiftCancellation = op {
        val stored = requireOwnShift(id)
        if (stored.shift.status != ShiftStatus.OPEN) throw error(409, "conflict", "Смена уже отменена или закрыта.")
        if (clock() >= stored.shift.startsAt) throw error(409, "conflict", "Смена уже началась — отменить её нельзя.")
        val updated = stored.copy(shift = stored.shift.copy(status = ShiftStatus.CANCELLED))
        shifts[id] = updated
        var notified = 0
        for ((key, booking) in bookings.entries.toList()) {
            if (booking.record.shiftId == id && booking.record.status.isActive) {
                bookings[key] = booking.copy(record = booking.record.copy(status = BookingStatus.SHIFT_CANCELLED))
                notified++
            }
        }
        ShiftCancellation(store.withCounts(updated.shift), notified)
    }

    override suspend fun myShifts(includePast: Boolean): List<Shift> = op {
        if (!requireProfile().isEmployer) throw error(403, "forbidden", "Раздел для работодателей.")
        val now = clock()
        val mine = shifts.values
            .filter { it.ownerId == USER_ID && (includePast || it.shift.endsAt > now) }
            .map { store.withCounts(it.shift) }
        if (includePast) mine.sortedByDescending { it.startsAt } else mine.sortedBy { it.startsAt }
    }

    override suspend fun roster(shiftId: Int): List<RosterEntry> = op {
        requireOwnShift(shiftId)
        bookings.values
            .filter { it.record.shiftId == shiftId }
            .sortedBy { it.record.createdAt }
            .map { stored ->
                val person = people[stored.workerId]
                RosterEntry(
                    id = stored.record.id, status = stored.record.status, createdAt = stored.record.createdAt,
                    checkinAt = stored.record.checkinAt, checkoutAt = stored.record.checkoutAt, rated = stored.ratedByEmployer,
                    worker = RosterWorker(
                        name = person?.profile?.fullName ?: "Исполнитель",
                        phone = person?.profile?.phone ?: "+79780000000",
                        rating = person?.profile?.rating, ratingCount = person?.profile?.ratingCount ?: 0,
                        strikes = person?.profile?.strikes ?: 0,
                    ),
                )
            }
    }

    // endregion
    // region Записи

    override suspend fun book(shiftId: Int): Booking = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Записываться на смены могут только исполнители.")
        if (profile.blocked) throw error(403, "forbidden", "Аккаунт заблокирован за отмены или невыходы. Напишите в поддержку.")
        val shift = store.withCounts(requireShift(shiftId).shift)
        val now = clock()
        if (shift.status != ShiftStatus.OPEN) throw error(409, "conflict", "Смена отменена работодателем.")
        if (Duration.between(now, shift.startsAt).seconds < meta.rules.minBookBeforeMin * 60L) {
            throw error(409, "conflict", "Запись на эту смену уже закрыта.")
        }
        val mine = bookings.values.filter { it.workerId == USER_ID }
        if (mine.any { it.record.shiftId == shiftId && (it.record.status.isActive || it.record.status == BookingStatus.COMPLETED) }) {
            throw error(409, "conflict", "Вы уже записаны на эту смену.")
        }
        val overlap = mine.firstOrNull { b ->
            val other = shifts[b.record.shiftId]?.shift
            b.record.status.isActive && other != null && other.startsAt < shift.endsAt && shift.startsAt < other.endsAt
        }
        overlap?.let { o -> shifts[o.record.shiftId]?.shift?.title }?.let { title ->
            throw error(409, "conflict", "Пересекается с другой вашей сменой: «$title».")
        }
        if (shift.freeSlots <= 0) throw error(409, "conflict", "Свободных мест не осталось.")
        val record = store.makeRecord(shift, BookingStatus.BOOKED, now)
        bookings[record.id] = DemoBooking(record, USER_ID)
        view(record.id)
    }

    override suspend fun myBookings(scope: BookingScope, limit: Int): List<Booking> = op {
        if (!requireProfile().isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        val mine = bookings.values.filter { it.workerId == USER_ID }
        val picked = if (scope == BookingScope.ACTIVE) mine.filter { it.record.status.isActive } else mine
        val key = { b: DemoBooking -> shifts[b.record.shiftId]?.shift?.startsAt ?: Instant.MIN }
        val sorted = if (scope == BookingScope.ACTIVE) picked.sortedBy(key) else picked.sortedByDescending(key)
        sorted.take(limit).map { view(it.record.id) }
    }

    override suspend fun cancelBooking(id: Int): BookingCancellation = op {
        val stored = requireOwnBooking(id)
        if (stored.record.status != BookingStatus.BOOKED) throw error(409, "conflict", "Эту запись уже нельзя отменить.")
        val shift = requireShift(stored.record.shiftId).shift
        val now = clock()
        if (now >= shift.startsAt) throw error(409, "conflict", "Смена уже началась — отменить запись нельзя.")
        val late = now >= stored.record.freeCancelUntil
        bookings[id] = stored.copy(record = stored.record.copy(
            status = if (late) BookingStatus.LATE_CANCEL else BookingStatus.CANCELLED, cancelledAt = now,
        ))
        var profile = requireProfile()
        if (late) {
            val strikes = profile.strikes + 1
            profile = profile.copy(strikes = strikes, blocked = strikes >= meta.rules.maxStrikes)
            me = me.copy(profile = profile)
        }
        BookingCancellation(view(id), late, profile.strikes, meta.rules.maxStrikes, profile.blocked)
    }

    override suspend fun checkIn(bookingId: Int, proof: CheckInProof): Booking = op {
        val stored = requireOwnBooking(bookingId)
        if (stored.record.status == BookingStatus.CHECKED_IN) throw error(409, "conflict", "Вы уже отметились на этой смене.")
        if (stored.record.status != BookingStatus.BOOKED) throw error(409, "conflict", "По этой записи отметка недоступна.")
        val shift = requireShift(stored.record.shiftId).shift
        val now = clock()
        if (now < stored.record.checkinOpensAt) {
            throw error(422, "rule_violation",
                "Отметиться можно с ${Format.time(stored.record.checkinOpensAt)} (${meta.rules.checkinBeforeMin} мин до начала).")
        }
        if (now > stored.record.checkinClosesAt) {
            throw error(422, "rule_violation", "Время для отметки прихода истекло. Свяжитесь с работодателем.")
        }
        when (proof) {
            is CheckInProof.Location -> {
                val distance = Geo.distanceMeters(proof.lat, proof.lon, shift.lat, shift.lon)
                if (distance > meta.rules.checkinRadiusM) {
                    throw error(422, "rule_violation",
                        "Вы в ${distance.toInt()} м от объекта, нужно не дальше ${meta.rules.checkinRadiusM} м. " +
                            "Подойдите ближе или введите код у работодателя.")
                }
            }
            is CheckInProof.Code -> if (proof.code.trim() != shift.checkinCode) {
                throw error(422, "rule_violation", "Неверный код. Уточните его у работодателя на объекте.")
            }
        }
        bookings[bookingId] = stored.copy(record = stored.record.copy(status = BookingStatus.CHECKED_IN, checkinAt = now))
        view(bookingId)
    }

    override suspend fun checkOut(bookingId: Int): Booking = op {
        val stored = requireOwnBooking(bookingId)
        if (stored.record.status != BookingStatus.CHECKED_IN) throw error(409, "conflict", "Сначала отметьте приход на смену.")
        bookings[bookingId] = stored.copy(record = stored.record.copy(status = BookingStatus.CHECKED_OUT, checkoutAt = clock()))
        view(bookingId)
    }

    override suspend fun confirm(bookingId: Int): BookingRecord = op {
        var stored = requireEmployerBooking(bookingId)
        if (stored.record.status != BookingStatus.CHECKED_IN && stored.record.status != BookingStatus.CHECKED_OUT) {
            throw error(409, "conflict", "Подтвердить можно только смену, на которую исполнитель отметился.")
        }
        stored = stored.copy(record = stored.record.copy(status = BookingStatus.COMPLETED))
        bookings[bookingId] = stored
        val shift = requireShift(stored.record.shiftId).shift
        val id = store.makeId()
        payouts[id] = DemoPayout(Payout(id, shift.pay, PayoutStatus.PENDING, clock(),
            shift = PayoutShift(shift.id, shift.title, shift.startsAt)), stored.workerId)
        recordWithRating(stored, forEmployer = true)
    }

    override suspend fun markNoShow(bookingId: Int): BookingRecord = op {
        var stored = requireEmployerBooking(bookingId)
        if (stored.record.status != BookingStatus.BOOKED) {
            throw error(409, "conflict", "Исполнитель уже отметился или запись неактивна.")
        }
        if (clock() <= stored.record.checkinClosesAt) {
            throw error(422, "rule_violation", "Отметить невыход можно после закрытия окна отметки прихода.")
        }
        stored = stored.copy(record = stored.record.copy(status = BookingStatus.NO_SHOW))
        bookings[bookingId] = stored
        people[stored.workerId]?.let { p -> people[p.id] = p.copy(profile = p.profile.copy(strikes = p.profile.strikes + 1)) }
        recordWithRating(stored, forEmployer = true)
    }

    override suspend fun rate(bookingId: Int, score: Int): RatingResult = op {
        if (score !in 1..5) throw error(422, "rule_violation", "Оценка — от 1 до 5.")
        val stored = bookings[bookingId]
        val owner = stored?.let { shifts[it.record.shiftId]?.ownerId }
        if (stored == null || owner == null) throw error(404, "not_found", "Запись не найдена.")
        val byWorker = stored.workerId == USER_ID
        if (!byWorker && owner != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        if (stored.record.status != BookingStatus.COMPLETED) throw error(409, "conflict", "Оценить можно только подтверждённую смену.")
        if (clock() > stored.record.rateUntil) throw error(422, "rule_violation", "Срок для оценки этой смены истёк.")
        if (if (byWorker) stored.ratedByWorker else stored.ratedByEmployer) throw error(409, "conflict", "Вы уже оценили эту смену.")
        bookings[bookingId] = if (byWorker) stored.copy(ratedByWorker = true) else stored.copy(ratedByEmployer = true)
        RatingResult(bookingId, score)
    }

    override suspend fun earnings(): Earnings = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        val mine = payouts.values.filter { it.workerId == USER_ID }.map { it.payout }
        val monthStart = MoscowTime.zoned(clock()).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant()
        val completed = bookings.values.count { it.workerId == USER_ID && it.record.status == BookingStatus.COMPLETED }
        Earnings(
            pending = mine.filter { it.status == PayoutStatus.PENDING }.sumOf { it.amount },
            paid = mine.filter { it.status == PayoutStatus.PAID }.sumOf { it.amount },
            month = mine.filter { it.createdAt >= monthStart }.sumOf { it.amount },
            completed = completed, payoutBank = profile.payoutBank, payoutPhone = profile.phone,
            recent = mine.sortedByDescending { it.createdAt }.take(10),
        )
    }

    // endregion
    // region Администратор

    override suspend fun adminStats(): AdminStats = op {
        requireAdmin()
        val everyone = allPeople()
        val workers = everyone.filter { it.profile.isWorker }
        val employers = everyone.filter { it.profile.isEmployer }
        val now = clock()
        val monthAgo = now.minusSeconds(30 * 86_400L)
        val recent = bookings.values.filter { it.record.createdAt > monthAgo }
        val byStatus = recent.groupingBy { it.record.status.name.lowercase() }.eachCount()
        val finished = recent.filter { it.record.status == BookingStatus.COMPLETED || it.record.status == BookingStatus.NO_SHOW }
        val fill = if (finished.isEmpty()) null
        else finished.count { it.record.status == BookingStatus.COMPLETED }.toDouble() / finished.size * 100
        val paid = payouts.values.filter { it.payout.status == PayoutStatus.PAID && (it.payout.paidAt ?: Instant.MIN) > monthAgo }
        AdminStats(
            workers = workers.size, employers = employers.size,
            employersPending = employers.count { !it.profile.verified },
            blocked = everyone.count { it.profile.blocked },
            openShifts = shifts.values.count { it.shift.status == ShiftStatus.OPEN && it.shift.startsAt > now },
            bookings30d = byStatus, fillRate = fill?.let { (it * 10).roundToInt() / 10.0 },
            payoutsPending = payouts.values.filter { it.payout.status == PayoutStatus.PENDING }.sumOf { it.payout.amount },
            payoutsPaid30d = paid.sumOf { it.payout.amount },
            workersByRegion = workers.groupingBy { it.profile.region }.eachCount(),
        )
    }

    override suspend fun pendingEmployers(): List<AdminUser> = op {
        requireAdmin()
        allPeople().filter { it.profile.isEmployer && !it.profile.verified && !it.profile.blocked }
            .sortedBy { it.id }.map(::adminUser)
    }

    override suspend fun verifyEmployer(id: Long): AdminUser = op {
        requireAdmin()
        val person = requirePendingEmployer(id).let { it.copy(profile = it.profile.copy(verified = true)) }
        save(person)
        adminUser(person)
    }

    override suspend fun rejectEmployer(id: Long): AdminUser = op {
        requireAdmin()
        val person = requirePendingEmployer(id).let { it.copy(profile = it.profile.copy(blocked = true)) }
        save(person)
        adminUser(person)
    }

    override suspend fun setBlocked(userId: Long, blocked: Boolean): AdminUser = op {
        requireAdmin()
        val found = allPeople().firstOrNull { it.id == userId } ?: throw error(404, "not_found", "Пользователь не найден.")
        val profile = found.profile.copy(blocked = blocked).let { if (!blocked) it.copy(strikes = 0) else it }
        val person = found.copy(profile = profile)
        save(person)
        adminUser(person)
    }

    override suspend fun pendingPayouts(): PendingPayouts = op {
        requireAdmin()
        val items = payouts.values.filter { it.payout.status == PayoutStatus.PENDING }
            .sortedBy { it.payout.createdAt }.map(::adminPayout)
        PendingPayouts(items, items.size, items.sumOf { it.amount })
    }

    override suspend fun markPayoutPaid(id: Int): AdminPayout = op {
        requireAdmin()
        val entry = payouts[id] ?: throw error(404, "not_found", "Выплата не найдена.")
        if (entry.payout.status != PayoutStatus.PENDING) throw error(409, "conflict", "Выплата уже отмечена.")
        val updated = entry.copy(payout = entry.payout.copy(status = PayoutStatus.PAID, paidAt = clock()))
        payouts[id] = updated
        adminPayout(updated)
    }

    // endregion
    // region Вспомогательное

    private fun requireSession() {
        if (!signedIn) throw error(401, "unauthorized", "Войдите заново.")
    }

    private fun requireProfile(): Profile {
        requireSession()
        val profile = me.profile
        if (profile == null || !me.registered) throw error(403, "registration_required", "Сначала завершите регистрацию.")
        return profile
    }

    private fun requireAdmin() {
        requireSession()
        if (!me.isAdmin) throw error(403, "forbidden", "Доступно только администратору.")
    }

    private fun throwIfInvalid(issues: Map<String, String>) {
        if (issues.isEmpty()) return
        val details = issues.toSortedMap().map { (k, v) -> FieldError(k, v) }
        throw error(422, "validation_failed", "Проверьте поля формы.", details)
    }

    private fun requireShift(id: Int): DemoShift = shifts[id] ?: throw error(404, "not_found", "Смена не найдена.")

    private fun requireOwnShift(id: Int): DemoShift {
        requireProfile()
        val stored = requireShift(id)
        if (stored.ownerId != USER_ID) throw error(404, "not_found", "Смена не найдена.")
        return stored
    }

    private fun requireOwnBooking(id: Int): DemoBooking {
        requireProfile()
        val stored = bookings[id]
        if (stored == null || stored.workerId != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        return stored
    }

    private fun requireEmployerBooking(id: Int): DemoBooking {
        requireProfile()
        val stored = bookings[id]
        if (stored == null || shifts[stored.record.shiftId]?.ownerId != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        return stored
    }

    private fun recordWithRating(stored: DemoBooking, forEmployer: Boolean): BookingRecord =
        stored.record.copy(rated = if (forEmployer) stored.ratedByEmployer else stored.ratedByWorker)

    /** Запись исполнителя в формате API: телефон работодателя — только пока запись активна. */
    private fun view(id: Int): Booking {
        val stored = bookings[id]
        val owned = stored?.let { shifts[it.record.shiftId] }
        if (stored == null || owned == null) throw error(404, "not_found", "Запись не найдена.")
        val shift = store.withCounts(owned.shift).copy(checkinCode = null)
        val phone = if (stored.record.status.isActive) people[owned.ownerId]?.profile?.phone ?: "+79785550050" else null
        return Booking(recordWithRating(stored, forEmployer = false), shift, phone)
    }

    private fun allPeople(): List<DemoPerson> = buildList {
        addAll(people.values)
        val profile = me.profile
        if (profile != null && me.registered) add(DemoPerson(USER_ID, profile, ""))
    }

    private fun save(person: DemoPerson) {
        if (person.id == USER_ID) me = me.copy(profile = person.profile) else people[person.id] = person
    }

    private fun requirePendingEmployer(id: Long): DemoPerson {
        val person = people[id]
        if (person == null || !person.profile.isEmployer || person.profile.verified || person.profile.blocked) {
            throw error(404, "not_found", "Заявка компании не найдена.")
        }
        return person
    }

    private fun adminUser(person: DemoPerson): AdminUser = AdminUser(
        id = person.id, role = person.profile.role, fullName = person.profile.fullName,
        companyName = person.profile.companyName, phone = person.profile.phone, region = person.profile.region,
        city = person.profile.city, inn = person.inn, verified = person.profile.verified, blocked = person.profile.blocked,
        strikes = person.profile.strikes, rating = person.profile.rating, ratingCount = person.profile.ratingCount,
    )

    private fun adminPayout(entry: DemoPayout): AdminPayout {
        val person = if (entry.workerId == USER_ID) allPeople().firstOrNull { it.id == USER_ID } else people[entry.workerId]
        return AdminPayout(
            id = entry.payout.id, amount = entry.payout.amount, status = entry.payout.status,
            createdAt = entry.payout.createdAt, paidAt = entry.payout.paidAt, shift = entry.payout.shift,
            worker = AdminPayoutWorker(
                id = entry.workerId, name = person?.profile?.fullName ?: "Исполнитель",
                phone = person?.profile?.phone ?: "", bank = person?.profile?.payoutBank, inn = person?.inn ?: "",
            ),
        )
    }

    // endregion
}
