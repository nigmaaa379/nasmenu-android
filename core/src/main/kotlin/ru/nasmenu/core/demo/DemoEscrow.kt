package ru.nasmenu.core.demo

import ru.nasmenu.core.model.BookingEscrow
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeParty
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.EscrowRules
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.ShiftStatus
import java.time.Instant
import kotlin.math.roundToInt

// Правила безопасной сделки демо-сервера: оплата смены, деньги по записи, споры — как на сервере.

internal fun DemoStore.fundingOf(stored: DemoShift, escrow: EscrowRules, now: Instant): Funding? {
    if (!escrow.enabled) return null
    val shift = stored.shift
    val amount = shift.pay * shift.slots
    val rates = pricingRates?.takeIf { meta.pricing.enabled }?.invoke()
    val breakdown = rates?.let {
        ru.nasmenu.core.domain.Pricing.quote(shift.pay, shift.slots, shift.guarantee, shift.urgent, shift.insurance, shift.teamOnly, it)
    }
    val fee = breakdown?.fee ?: (amount * escrow.feePct / 100.0).roundToInt()
    val records = bookings.values.filter { it.record.shiftId == shift.id }
    val finished = shift.status == ShiftStatus.CANCELLED || (
        shift.endsAt <= now && records.none { it.record.status.isActive } &&
            records.none { disputeFor(it.record.id)?.status == DisputeStatus.OPEN })
    val spent = records.sumOf { b -> payoutFor(b.record.id)?.amount ?: 0 }
    val settled = shift.funded && finished
    return Funding(
        required = escrow.required,
        status = when {
            settled -> FundingStatus.SETTLED
            shift.funded -> FundingStatus.FUNDED
            else -> FundingStatus.UNFUNDED
        },
        amount = amount, fee = fee, total = amount + fee,
        paidAt = if (shift.funded) stored.paidAt ?: shift.startsAt.minusSeconds(2 * 86_400L) else null,
        refundedAmount = if (settled) maxOf(0, amount + fee - spent) else null,
        source = if (shift.funded) stored.source else null,
        breakdown = breakdown,
    )
}

internal fun DemoStore.disputeFor(bookingId: Int): Dispute? = disputes.values.firstOrNull { it.bookingId == bookingId }

internal fun DemoStore.payoutFor(bookingId: Int): Payout? = payouts.values.firstOrNull { it.bookingId == bookingId }?.payout

/** Деньги по записи — как `booking_escrow` на сервере. */
internal fun DemoStore.escrowOf(stored: DemoBooking, escrow: EscrowRules): BookingEscrow? {
    val shift = shifts[stored.record.shiftId]?.shift ?: return null
    if (!escrow.enabled || !shift.funded) return null
    val dispute = disputeFor(stored.record.id)
    val payout = payoutFor(stored.record.id)
    var releaseAt: Instant? = null
    val status = when {
        dispute?.status == DisputeStatus.OPEN -> EscrowStatus.DISPUTED
        payout != null -> if (payout.status == PayoutStatus.PAID) EscrowStatus.PAID else EscrowStatus.RELEASED
        stored.record.status.isActive -> {
            releaseAt = shift.endsAt.plusSeconds(escrow.autoReleaseH * 3600L)
            EscrowStatus.HELD
        }
        stored.record.status == BookingStatus.COMPLETED -> EscrowStatus.REFUNDED
        else -> EscrowStatus.RETURNED
    }
    return BookingEscrow(
        status = status, amount = payout?.amount ?: shift.pay, releaseAt = releaseAt,
        payoutStatus = payout?.status, payoutError = payout?.error?.takeIf { payout.status == PayoutStatus.PENDING },
    )
}

/** Почему спор открыть нельзя: (HTTP-статус, сообщение) или `null`. */
internal fun DemoStore.disputeProblem(stored: DemoBooking, party: DisputeParty, escrow: EscrowRules, now: Instant): Pair<Int, String>? {
    val shift = shifts[stored.record.shiftId]?.shift ?: return 404 to "Запись не найдена."
    val allowed = if (party == DisputeParty.WORKER) {
        setOf(BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT, BookingStatus.NO_SHOW)
    } else {
        setOf(BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT)
    }
    if (disputeFor(stored.record.id) != null) return 409 to "Спор по этой записи уже открыт."
    if (stored.record.status !in allowed) {
        return 409 to "По этой записи спор открыть нельзя: смена не состоялась или уже подтверждена."
    }
    if (payoutFor(stored.record.id) != null) return 409 to "Смена уже подтверждена — оплата начислена исполнителю."
    if (now < shift.startsAt) return 422 to "Спор можно открыть после начала смены."
    val hours = if (party == DisputeParty.EMPLOYER) escrow.autoReleaseH else escrow.disputeWindowH
    if (now >= shift.endsAt.plusSeconds(hours * 3600L)) return 422 to "Срок для открытия спора истёк."
    return null
}
