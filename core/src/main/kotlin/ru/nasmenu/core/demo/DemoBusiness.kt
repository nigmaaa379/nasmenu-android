package ru.nasmenu.core.demo

import ru.nasmenu.core.domain.Pricing
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.HireOffer
import ru.nasmenu.core.model.HireStatus
import ru.nasmenu.core.model.LevelCode
import ru.nasmenu.core.model.MemberStatus
import ru.nasmenu.core.model.PartyRef
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.ShiftQuote
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.Subscription
import ru.nasmenu.core.model.Autopay
import ru.nasmenu.core.model.AutopayCard
import ru.nasmenu.core.model.Tariff
import ru.nasmenu.core.model.TariffPreview
import ru.nasmenu.core.model.TariffsState
import ru.nasmenu.core.model.Team
import ru.nasmenu.core.model.TeamEmployer
import ru.nasmenu.core.model.TeamJoin
import ru.nasmenu.core.model.TeamMember
import ru.nasmenu.core.model.TeamSource
import ru.nasmenu.core.model.TeamWorker
import ru.nasmenu.core.model.TransactionKind
import ru.nasmenu.core.model.WorkerLevel
import ru.nasmenu.core.model.WorkerTeam
import ru.nasmenu.core.net.ApiError
import java.time.Duration
import java.time.Instant

/** Участие исполнителя в команде компании; base* — смены и часы до начала демо-истории. */
internal data class DemoMember(
    val employerId: Long,
    val workerId: Long,
    val source: TeamSource,
    val since: Instant,
    val status: MemberStatus = MemberStatus.ACTIVE,
    val baseCompleted: Int = 0,
    val baseHours: Double = 0.0,
)

internal data class DemoOffer(val offer: HireOffer, val employerId: Long, val workerId: Long)

/**
 * Бизнес-модель демо-сервера: тариф компании, своя команда, перевод в штат, уровни исполнителя
 * и мгновенные выплаты — те же правила, что `services/billing.py` и `services/team.py` сервера.
 * Вызывается из [DemoApi] под его блокировкой.
 */
internal class DemoBusiness(private val store: DemoStore, private val purse: DemoWallet, private val clock: () -> Instant) {
    companion object {
        const val REGULAR_SHIFTS = 3
        const val RELIABLE_SHIFTS = 10
        const val RELIABLE_RATING = 4.7
        const val RELIABLE_MIN_RATINGS = 3
        const val HIRED_TEXT = "Вы перешли в штат этой компании. По закону о самозанятых (422-ФЗ) брать её смены " +
            "как самозанятый нельзя два года после увольнения."
        private fun error(status: Int, code: String, message: String) = ApiError.Server(status, code, message)
    }

    private val info get() = store.meta.pricing
    private val vat get() = info.vatPct
    private val userId get() = store.userId

    // Подписка компании демо-пользователя
    private var tariff = "start"
    private var points = 1
    private var until: Instant? = null
    private var next: String? = null
    /** Автопродление с карты: какая карта выбрана (null — выключено). */
    private var autopayCard: Int? = null

    /** Коды приглашения компаний (у демо-компании — свой). */
    private val codes = linkedMapOf(50L to "SKLAD777", 51L to "HTL5RVRA", 52L to "KAFE2NAB", 53L to "KLNPLUS8", 54L to "AGRSLNCH")
    private val members = mutableListOf<DemoMember>()
    private val offers = linkedMapOf<Int, DemoOffer>()

    /** Смены демо-исполнителя до начала истории — чтобы был виден уровень «Опытный». */
    private var workerBaseCompleted = 0

    // region Сид

    fun seedEmployer(now: Instant) {
        codes[userId] = "YUGSKLD8"
        members += DemoMember(userId, 70, TeamSource.AUTO, now.minusSeconds(40 * 86_400L), baseCompleted = 11, baseHours = 92.0)
        members += DemoMember(userId, 74, TeamSource.INVITE, now.minusSeconds(5 * 86_400L))
        members += DemoMember(userId, 71, TeamSource.PLATFORM, now.minusSeconds(200 * 86_400L), baseCompleted = 38, baseHours = 312.0)
    }

    fun seedWorker(now: Instant, city: String) {
        workerBaseCompleted = 3
        members += DemoMember(50, userId, TeamSource.AUTO, now.minusSeconds(30 * 86_400L), baseCompleted = 4, baseHours = 32.0)
        members += DemoMember(52, userId, TeamSource.INVITE, now.minusSeconds(3 * 86_400L))
        val id = store.makeId()
        offers[id] = DemoOffer(HireOffer(
            id = id, status = HireStatus.PENDING, fee = Pricing.withVat(Pricing.defaultTariffs[0].hireFee, vat), hours = 32.0,
            message = "Приглашаем в штат кладовщиком: 5/2, официальное оформление, от 65 000 ₽.",
            createdAt = now.minusSeconds(3 * 3600L), employer = PartyRef(50, name(50)),
        ), 50, userId)
        // Смена «только для своей команды» и срочная — чтобы в ленте были видны метки.
        val upcoming = store.shifts.values.filter { it.shift.city == city && it.ownerId != userId && it.shift.status == ShiftStatus.OPEN &&
                it.shift.startsAt.isAfter(now.plusSeconds(store.meta.rules.minBookBeforeMin * 60L + 3600L)) }
            .sortedBy { it.shift.startsAt }
        val teamShift = upcoming.firstOrNull { it.ownerId == 50L } ?: upcoming.firstOrNull { it.ownerId == 52L }
        teamShift?.let {
            store.shifts[it.shift.id] = it.copy(shift = it.shift.copy(audience = "team", guarantee = true))
        }
        upcoming.firstOrNull { it.shift.id != teamShift?.shift?.id && it.ownerId != teamShift?.ownerId }?.let {
            store.shifts[it.shift.id] = it.copy(shift = it.shift.copy(urgent = true))
        }
    }

    // endregion
    // region Тарифы

    private fun tariffOf(code: String?): Tariff = info.tariffs.firstOrNull { it.code == code } ?: Pricing.defaultTariffs.first()

    /** Оплаченный период закончился: переход на запланированный тариф или продление с баланса. */
    private fun renew() {
        val end = until ?: return
        if (end > clock()) return
        val planned = next
        if (planned != null) {
            tariff = planned; points = 1; until = null; next = null
            return
        }
        val current = tariffOf(tariff)
        val price = Pricing.withVat(current.price(points), vat)
        val card = autopayCard?.let { purse.paymentCard(it) }
        val title = "Тариф «${current.title}», продление на ${info.periodDays} дней"
        when {
            purse.balanceAvailable >= price -> {
                purse.charge(TransactionKind.SUBSCRIPTION, title, price, "Продление")
                until = end.plusSeconds(info.periodDays * 86_400L)
            }
            card != null -> {
                purse.chargeCard(TransactionKind.SUBSCRIPTION, "$title (автопродление)", price, card)
                until = end.plusSeconds(info.periodDays * 86_400L)
            }
            else -> {
                tariff = "start"; points = 1; until = null
            }
        }
    }

    fun subscription(): Subscription {
        renew()
        val t = tariffOf(tariff)
        val price = t.price(points)
        return Subscription(t.code, t.title, points, until, next, next?.let { tariffOf(it).title }, price,
            Pricing.withVat(price, vat), t.newPct, t.teamPct, t.guaranteePct, t.guaranteeIncluded, t.hireFee)
    }

    fun rates(): Pricing.Rates = if (info.enabled) Pricing.rates(info, subscription()) else Pricing.flat(store.meta.escrow.feePct)

    fun state(charged: Int? = null): TariffsState = TariffsState(
        enabled = info.enabled, vatPct = vat, newPairShifts = info.newPairShifts, freeHireHours = info.freeHireHours,
        periodDays = info.periodDays, tariffs = info.tariffs.map { it.copy(monthlyWithVat = Pricing.withVat(it.monthly, vat)) },
        extras = info.extras, current = subscription(), balance = purse.balanceAvailable, charged = charged, autopay = autopay(),
    )

    private fun autopay(): Autopay {
        val card = autopayCard?.let { purse.paymentCard(it) }
        return Autopay(available = info.enabled && store.meta.wallet.cards, enabled = card != null,
            card = card?.let { AutopayCard(it.id, it.title) })
    }

    /** Включить автопродление (основная карта, если не выбрана другая) или выключить. */
    fun setAutopay(enabled: Boolean, methodId: Int?): TariffsState {
        if (!enabled) {
            autopayCard = null
            return state()
        }
        if (!info.enabled || !store.meta.wallet.cards) throw error(409, "conflict", "Автопродление с карты пока не подключено.")
        val card = if (methodId != null) {
            purse.paymentCard(methodId) ?: throw error(404, "not_found", "Карта не найдена.")
        } else {
            purse.paymentCard() ?: throw error(409, "conflict", "Сначала привяжите карту компании в кошельке.")
        }
        autopayCard = card.id
        return state()
    }

    fun cardRemoved(id: Int) {
        if (autopayCard == id) autopayCard = null
    }

    private fun validate(code: String, points: Int): Tariff {
        if (!info.enabled) throw error(422, "rule_violation", "Тарифы не подключены: сервис работает с единой комиссией.")
        val t = info.tariffs.firstOrNull { it.code == code } ?: throw error(422, "rule_violation", "Неизвестный тариф.")
        if (points !in 1..t.maxPoints) throw error(422, "rule_violation", "На тарифе «${t.title}» — от 1 до ${t.maxPoints} точек.")
        return t
    }

    private fun remainingDays(): Double = until?.let { maxOf(Duration.between(clock(), it).seconds / 86_400.0, 0.0) } ?: 0.0

    private fun charge(new: Tariff, newPoints: Int): Int {
        if (new.monthly == 0) return 0
        val current = tariffOf(tariff)
        val net = if (current.monthly > 0) Pricing.switchCharge(current, points, remainingDays(), new, newPoints, info.periodDays)
        else new.price(newPoints)
        return Pricing.withVat(net, vat)
    }

    fun preview(code: String, points: Int): TariffPreview {
        renew()
        return TariffPreview(code, points, charge(validate(code, points), points), purse.balanceAvailable)
    }

    fun change(code: String, newPoints: Int): TariffsState {
        renew()
        val new = validate(code, newPoints)
        val current = tariffOf(tariff)
        if (new.code == current.code && newPoints == points) {
            if (next != null) {
                next = null
                return state(0)
            }
            throw error(409, "conflict", "Тариф «${new.title}» уже подключён.")
        }
        if (new.monthly == 0) {
            val active = until?.let { it > clock() } ?: false
            if (current.monthly > 0 && active) next = new.code else { tariff = new.code; points = 1; until = null; next = null }
            return state(0)
        }
        val price = charge(new, newPoints)
        purse.charge(TransactionKind.SUBSCRIPTION,
            "Тариф «${new.title}»" + (if (new.perPoint) ", точек: $newPoints" else "") + ", ${info.periodDays} дней",
            price, "Для тарифа «${new.title}»")
        tariff = new.code; points = newPoints; until = clock().plusSeconds(info.periodDays * 86_400L); next = null
        return state(price)
    }

    // endregion
    // region Своя команда (компания)

    private fun name(id: Long): String = store.people[id]?.profile?.displayName
        ?: if (id == userId) store.me.profile?.displayName ?: "Компания" else "Компания"

    private data class Stats(val completed: Int, val hours: Double)

    /** Смены пары «компания — исполнитель»: подтверждённые записи и отработанные часы. */
    private fun stats(employerId: Long, workerId: Long): Stats {
        val done = store.bookings.values.filter { b ->
            b.workerId == workerId && b.record.status == BookingStatus.COMPLETED && store.shifts[b.record.shiftId]?.ownerId == employerId
        }
        val base = members.firstOrNull { it.employerId == employerId && it.workerId == workerId }
        val hours = done.sumOf { store.shifts[it.record.shiftId]?.shift?.hours ?: 0.0 }
        return Stats(done.size + (base?.baseCompleted ?: 0), Math.round((hours + (base?.baseHours ?: 0.0)) * 10) / 10.0)
    }

    private fun member(employerId: Long, workerId: Long): DemoMember? =
        members.firstOrNull { it.employerId == employerId && it.workerId == workerId }

    /** Смены этого исполнителя идут по ставке своей команды. */
    fun isTeam(employerId: Long, workerId: Long): Boolean {
        val m = member(employerId, workerId)
        if (m?.source == TeamSource.INVITE && m.status == MemberStatus.ACTIVE) return true
        return stats(employerId, workerId).completed >= info.newPairShifts
    }

    private fun hirePrice(stats: Stats): Int =
        if (info.enabled) Pricing.withVat(Pricing.hireFee(tariffOf(tariff), stats.hours, info.freeHireHours), vat) else 0

    private fun pending(employerId: Long, workerId: Long): HireOffer? = offers.values
        .firstOrNull { it.employerId == employerId && it.workerId == workerId && it.offer.status == HireStatus.PENDING }?.offer

    fun team(): Team {
        renew()
        val code = codes.getOrPut(userId) { "YUGSKLD8" }
        val t = tariffOf(tariff)
        return Team(
            code = code, inviteUrl = "https://t.me/${store.meta.botUsername}?start=team_$code",
            teamPct = if (info.enabled) t.teamPct else null, newPct = if (info.enabled) t.newPct else null,
            members = members.filter { it.employerId == userId }.mapNotNull { m ->
                    val profile = store.people[m.workerId]?.profile ?: return@mapNotNull null
                    val s = stats(userId, m.workerId)
                    val teamRate = isTeam(userId, m.workerId)
                    TeamMember(
                        worker = TeamWorker(m.workerId, profile.fullName, profile.phone, profile.rating, profile.ratingCount,
                            level(m.workerId).code),
                        source = m.source, status = m.status, since = m.since, completed = s.completed, hours = s.hours,
                        teamRate = teamRate, newPairLeft = if (teamRate) 0 else maxOf(info.newPairShifts - s.completed, 0),
                        hireFee = hirePrice(s), freeHireHoursLeft = maxOf(Math.round((info.freeHireHours - s.hours) * 10) / 10.0, 0.0),
                        offer = pending(userId, m.workerId),
                    )
                },
        )
    }

    fun regenerateCode(): Team {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val seed = store.makeId()
        codes[userId] = (0 until 8).map { alphabet[(seed * 31 + it * 7 + it * it) % alphabet.length] }.joinToString("")
        return team()
    }

    fun remove(workerId: Long): Team {
        val m = member(userId, workerId)
        if (m == null || m.status != MemberStatus.ACTIVE) throw error(404, "not_found", "Исполнителя нет в вашей команде.")
        members.remove(m)
        return team()
    }

    fun offerHire(workerId: Long, message: String): HireOffer {
        val m = member(userId, workerId) ?: throw error(404, "not_found",
            "Перевести в штат можно исполнителя, который работал у вас или состоит в команде.")
        if (m.status == MemberStatus.HIRED) throw error(409, "conflict", "Исполнитель уже перешёл в ваш штат.")
        if (pending(userId, workerId) != null) throw error(409, "conflict", "Предложение уже отправлено — ждём ответа исполнителя.")
        val s = stats(userId, workerId)
        val fee = hirePrice(s)
        val worker = store.people[workerId]?.profile?.fullName ?: "Исполнитель"
        purse.charge(TransactionKind.HIRE, "Перевод в штат: $worker", fee, "Перевод в штат")
        val id = store.makeId()
        val offer = HireOffer(id, HireStatus.PENDING, fee, s.hours, message.trim().take(500), clock(),
            employer = PartyRef(userId, name(userId)), worker = PartyRef(workerId, worker))
        offers[id] = DemoOffer(offer, userId, workerId)
        return offer
    }

    fun cancelHire(id: Int): HireOffer {
        val stored = offers[id]
        if (stored == null || stored.employerId != userId) throw error(404, "not_found", "Предложение не найдено.")
        if (stored.offer.status != HireStatus.PENDING) throw error(409, "conflict", "На предложение уже ответили.")
        purse.refund(TransactionKind.HIRE, "Возврат: перевод в штат отменён", stored.offer.fee)
        val updated = stored.offer.copy(status = HireStatus.CANCELLED, decidedAt = clock())
        offers[id] = stored.copy(offer = updated)
        return updated
    }

    // endregion
    // region Команды и уровень (исполнитель)

    private fun employerOf(id: Long): TeamEmployer {
        val p = store.people[id]?.profile
        return TeamEmployer(id, p?.displayName ?: "Компания", p?.rating, p?.ratingCount ?: 0)
    }

    fun teams(): List<WorkerTeam> = members.filter { it.workerId == userId && it.status == MemberStatus.ACTIVE }.map { m ->
        val s = stats(m.employerId, userId)
        WorkerTeam(employerOf(m.employerId), m.source, m.since, s.completed, s.hours)
    }

    fun joinTeam(code: String): TeamJoin {
        val (employerId, source, teams) = join(code)
        return TeamJoin(PartyRef(employerId, name(employerId)), source, teams)
    }

    /** Предпросмотр цены смены — как `POST /shifts/quote` сервера. */
    fun quote(draft: ShiftDraft): ShiftQuote {
        val rates = rates()
        val included = info.enabled && rates.guaranteeIncluded
        val breakdown = Pricing.quote(draft.pay, draft.slots, draft.guarantee || included, draft.urgent, draft.insurance,
            draft.audience == "team", rates)
        return ShiftQuote(breakdown, if (info.enabled) subscription().tariff else "flat", included)
    }

    fun join(code: String): Triple<Long, TeamSource, List<WorkerTeam>> {
        val normalized = code.trim().uppercase().replace(" ", "").replace("-", "").removePrefix("TEAM_")
        val employerId = codes.entries.firstOrNull { it.value == normalized && it.key != userId }?.key
            ?: throw error(404, "not_found", "Код команды не найден. Проверьте его у компании.")
        val existing = member(employerId, userId)
        when {
            existing?.status == MemberStatus.HIRED -> throw error(409, "conflict", HIRED_TEXT)
            existing != null -> return Triple(employerId, existing.source, teams())
        }
        val met = store.bookings.values.any { it.workerId == userId && store.shifts[it.record.shiftId]?.ownerId == employerId }
        val source = if (met) TeamSource.PLATFORM else TeamSource.INVITE
        members += DemoMember(employerId, userId, source, clock())
        return Triple(employerId, source, teams())
    }

    fun leave(employerId: Long): List<WorkerTeam> {
        val m = member(employerId, userId)
        if (m == null || m.status != MemberStatus.ACTIVE) throw error(404, "not_found", "Вы не состоите в этой команде.")
        members.remove(m)
        return teams()
    }

    fun offersForWorker(): List<HireOffer> = offers.values.filter { it.workerId == userId }
        .sortedByDescending { it.offer.createdAt }.map { it.offer.copy(employer = PartyRef(it.employerId, name(it.employerId))) }

    fun decide(id: Int, accept: Boolean): HireOffer {
        val stored = offers[id]
        if (stored == null || stored.workerId != userId) throw error(404, "not_found", "Предложение не найдено.")
        if (stored.offer.status != HireStatus.PENDING) throw error(409, "conflict", "Предложение уже не действует.")
        val updated = stored.offer.copy(status = if (accept) HireStatus.ACCEPTED else HireStatus.DECLINED, decidedAt = clock())
        offers[id] = stored.copy(offer = updated)
        if (accept) {
            val m = member(stored.employerId, userId)
            if (m != null) members[members.indexOf(m)] = m.copy(status = MemberStatus.HIRED)
            else members += DemoMember(stored.employerId, userId, TeamSource.AUTO, clock(), MemberStatus.HIRED)
        }
        return updated.copy(employer = PartyRef(stored.employerId, name(stored.employerId)))
    }

    /** Исполнитель в команде компании (для смен «только своей команде» и открытых контактов). */
    fun inTeam(employerId: Long, workerId: Long): Boolean = member(employerId, workerId)?.status == MemberStatus.ACTIVE

    fun level(workerId: Long = userId): WorkerLevel {
        val profile = if (workerId == userId) store.me.profile else store.people[workerId]?.profile
        val completed = store.bookings.values.count { it.workerId == workerId && it.record.status == BookingStatus.COMPLETED } +
            (if (workerId == userId) workerBaseCompleted else profile?.ratingCount ?: 0)
        val since = clock().minusSeconds(60 * 86_400L)
        val bad = store.bookings.values.any { b ->
            b.workerId == workerId && (b.record.status == BookingStatus.NO_SHOW || b.record.status == BookingStatus.LATE_CANCEL) &&
                (store.shifts[b.record.shiftId]?.shift?.startsAt ?: Instant.EPOCH) >= since
        }
        val clean = !bad && (profile?.strikes ?: 0) == 0
        val ratingCount = profile?.ratingCount ?: 0
        val ratingOk = ratingCount < RELIABLE_MIN_RATINGS || (profile?.rating ?: 0.0) >= RELIABLE_RATING
        val reliable = completed >= RELIABLE_SHIFTS && clean && ratingOk
        val code = when {
            reliable -> LevelCode.RELIABLE
            completed >= REGULAR_SHIFTS -> LevelCode.REGULAR
            else -> LevelCode.NEW
        }
        val hint = if (reliable) "" else "До «Надёжного»: " + buildList {
            if (completed < RELIABLE_SHIFTS) add("ещё ${RELIABLE_SHIFTS - completed} подтверждённых смен")
            if (!clean) add("60 дней без невыходов, поздних отмен и штрафов")
            if (!ratingOk) add("рейтинг от 4,7")
        }.joinToString(", ")
        val perks = when (code) {
            LevelCode.RELIABLE -> listOf("Мгновенные выплаты бесплатно", "Ранний доступ к новым сменам", "Значок «Надёжный» для компаний")
            LevelCode.REGULAR -> listOf("Мгновенная выплата за 1%", "Можно вступать в команды компаний")
            LevelCode.NEW -> listOf("Мгновенная выплата за 1%")
        }
        val title = when (code) {
            LevelCode.RELIABLE -> "Надёжный"
            LevelCode.REGULAR -> "Опытный"
            LevelCode.NEW -> "Новичок"
        }
        return WorkerLevel(code, title, completed, profile?.rating, ratingCount, clean, reliable, reliable, perks, hint)
    }

    // endregion
    // region Выплаты и контакты

    /** Выплата с полями мгновенной выплаты: обычная уходит через `payout_delay_h`, «Получить сейчас» — сразу. */
    fun payoutView(p: Payout): Payout {
        val delay = info.payoutDelayH.toLong()
        val waiting = p.status == PayoutStatus.PENDING && !p.instant && delay > 0
        return p.copy(net = p.amount - p.instantFee,
            availableAt = p.availableAt ?: if (waiting) p.createdAt.plusSeconds(delay * 3600) else null,
            canInstant = waiting)
    }

    fun makeInstant(p: Payout): Payout {
        if (info.payoutDelayH <= 0) throw error(422, "rule_violation", "Мгновенные выплаты не подключены.")
        if (p.status != PayoutStatus.PENDING) throw error(409, "conflict", "Эта выплата уже отправлена.")
        if (p.instant) return p
        val fee = Pricing.instantFee(p.amount, level().instantFree, info.extras.instantPayoutPct)
        return p.copy(instant = true, instantFee = fee, net = p.amount - fee, availableAt = clock(), canInstant = false)
    }

    /** Контакты пары открыты: своя команда, уже работали вместе или до начала смены меньше 2 часов. */
    fun contactsOpen(employerId: Long, workerId: Long, shift: Shift): Boolean =
        !info.enabled || inTeam(employerId, workerId) || stats(employerId, workerId).completed > 0 ||
            clock() >= contactsOpenAt(shift)

    fun contactsOpenAt(shift: Shift): Instant = shift.startsAt.minusSeconds(info.contactsBeforeH * 3600L)

    // endregion
}
