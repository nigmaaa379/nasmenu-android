package ru.nasmenu.core.demo

import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.model.AdminDispute
import ru.nasmenu.core.model.AdminPayout
import ru.nasmenu.core.model.AdminPayoutWorker
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.AdminUser
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.model.CompanyRequisites
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeBooking
import ru.nasmenu.core.model.DisputeParticipant
import ru.nasmenu.core.model.DisputeShift
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.Earnings
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ShiftStatus
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// Представления демо-данных: реквизиты компании, заработок исполнителя, раздел администратора.

/** Все пользователи демо, включая текущего, если он уже зарегистрирован. */
internal fun DemoStore.allPeople(userId: Long): List<DemoPerson> = buildList {
    addAll(people.values)
    val profile = me.profile
    if (profile != null && me.registered) add(DemoPerson(userId, profile, ""))
}

internal fun DemoStore.adminDispute(dispute: Dispute, everyone: List<DemoPerson>): AdminDispute? {
    val stored = bookings[dispute.bookingId] ?: return null
    val owned = shifts[stored.record.shiftId] ?: return null
    val shift = owned.shift
    fun participant(id: Long) = everyone.firstOrNull { it.id == id }?.let { p ->
        DisputeParticipant(p.id, if (p.profile.isEmployer) p.profile.displayName else p.profile.fullName, p.profile.phone)
    }
    return AdminDispute(
        dispute = dispute,
        booking = DisputeBooking(stored.record.id, stored.record.status, stored.record.checkinAt, stored.record.checkoutAt),
        shift = DisputeShift(shift.id, shift.title, shift.city, shift.address, shift.startsAt, shift.endsAt, shift.pay, shift.funded),
        worker = participant(stored.workerId), employer = participant(owned.ownerId),
    )
}

internal fun DemoPerson.toAdminUser(): AdminUser = AdminUser(
    id = id, role = profile.role, fullName = profile.fullName,
    companyName = profile.companyName, phone = profile.phone, region = profile.region,
    city = profile.city, inn = inn, verified = profile.verified, blocked = profile.blocked,
    strikes = profile.strikes, rating = profile.rating, ratingCount = profile.ratingCount,
    tax = profile.tax, company = profile.company,
)

internal fun DemoStore.adminPayout(entry: DemoPayout, userId: Long): AdminPayout {
    val person = if (entry.workerId == userId) allPeople(userId).firstOrNull { it.id == userId } else people[entry.workerId]
    return AdminPayout(
        id = entry.payout.id, amount = entry.payout.amount, status = entry.payout.status,
        createdAt = entry.payout.createdAt, paidAt = entry.payout.paidAt, shift = entry.payout.shift,
        worker = AdminPayoutWorker(
            id = entry.workerId, name = person?.profile?.fullName ?: "Исполнитель",
            phone = person?.profile?.phone ?: "", bank = person?.profile?.payoutBank, inn = person?.inn ?: "",
        ),
    )
}

/** Сводка для администратора за 30 дней — как `GET /api/v1/admin/stats`. */
internal fun DemoStore.adminStats(userId: Long, now: Instant): AdminStats {
    val everyone = allPeople(userId)
    val workers = everyone.filter { it.profile.isWorker }
    val employers = everyone.filter { it.profile.isEmployer }
    val monthAgo = now.minusSeconds(30 * 86_400L)
    val recent = bookings.values.filter { it.record.createdAt > monthAgo }
    val byStatus = recent.groupingBy { it.record.status.name.lowercase() }.eachCount()
    val finished = recent.filter { it.record.status == BookingStatus.COMPLETED || it.record.status == BookingStatus.NO_SHOW }
    val fill = if (finished.isEmpty()) null
    else finished.count { it.record.status == BookingStatus.COMPLETED }.toDouble() / finished.size * 100
    val paid = payouts.values.filter { it.payout.status == PayoutStatus.PAID && (it.payout.paidAt ?: Instant.MIN) > monthAgo }
    return AdminStats(
        workers = workers.size, employers = employers.size,
        employersPending = employers.count { !it.profile.verified },
        blocked = everyone.count { it.profile.blocked },
        openShifts = shifts.values.count { it.shift.status == ShiftStatus.OPEN && it.shift.startsAt > now },
        bookings30d = byStatus, fillRate = fill?.let { (it * 10).roundToInt() / 10.0 },
        payoutsPending = payouts.values.filter { it.payout.status == PayoutStatus.PENDING }.sumOf { it.payout.amount },
        payoutsPaid30d = paid.sumOf { it.payout.amount },
        workersByRegion = workers.groupingBy { it.profile.region }.eachCount(),
        disputesOpen = disputes.values.count { it.status == DisputeStatus.OPEN },
    )
}

/** Реквизиты компании из анкеты; найденные в демо-реестре помечаются как проверенные. */
internal fun Meta.companyOf(requisites: CompanyRequisites, checked: Instant): Company {
    val form = company.legalForms.firstOrNull { it.code == requisites.legalForm }?.title ?: ""
    val basis = company.signatoryBases.firstOrNull { it.code == requisites.signatoryBasis }?.title ?: ""
    val found = DemoRegistry.company(requisites.inn)
    return Company(
        legalForm = requisites.legalForm, legalFormTitle = form, inn = requisites.inn, kpp = requisites.kpp,
        ogrn = requisites.ogrn, fullName = requisites.fullName, shortName = requisites.shortName,
        legalAddress = requisites.legalAddress, source = if (found != null) "registry" else "manual",
        registryStatus = found?.status ?: "", signatoryName = requisites.signatoryName,
        signatoryPosition = requisites.signatoryPosition, signatoryBasis = requisites.signatoryBasis,
        signatoryBasisTitle = basis, signatoryDoc = requisites.signatoryDoc, bik = requisites.bik,
        bankName = requisites.bankName, account = requisites.account, corrAccount = requisites.corrAccount,
        docEmail = requisites.docEmail, checkedAt = if (found != null) checked else null, updatedAt = checked,
    )
}

/** Заработок исполнителя: начислено, выплачено, за месяц и последние выплаты. */
internal fun DemoStore.earnings(userId: Long, profile: Profile, now: Instant, guaranteed: Int, view: (Payout) -> Payout): Earnings {
    val mine = payouts.values.filter { it.workerId == userId }.map { it.payout }
    val monthStart = MoscowTime.zoned(now).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant()
    val completed = bookings.values.count { it.workerId == userId && it.record.status == BookingStatus.COMPLETED }
    return Earnings(
        pending = mine.filter { it.status == PayoutStatus.PENDING }.sumOf { it.amount },
        paid = mine.filter { it.status == PayoutStatus.PAID }.sumOf { it.amount },
        month = mine.filter { it.createdAt >= monthStart }.sumOf { it.amount },
        completed = completed, payoutBank = profile.payoutBank, payoutPhone = profile.phone,
        recent = mine.sortedByDescending { it.createdAt }.take(10).map(view),
        guaranteed = guaranteed,
    )
}
