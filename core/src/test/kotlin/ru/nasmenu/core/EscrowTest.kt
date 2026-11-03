package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.DisputeDraft
import ru.nasmenu.core.domain.DisputeVerdict
import ru.nasmenu.core.domain.RosterActions
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.DisputeParty
import ru.nasmenu.core.model.DisputeResolution
import ru.nasmenu.core.model.DisputeScope
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EscrowTest {
    @Test fun metaDescribesEscrow() = runTest {
        val meta = DemoApi().meta()
        assertTrue(meta.escrow.enabled && meta.escrow.required)
        assertEquals(listOf("wrong_no_show", "not_confirmed", "conditions", "other"), meta.disputeReasons.worker.map { it.code })
        assertEquals(3, meta.disputeReasons.employer.size)
    }

    @Test fun newShiftIsHiddenUntilFunded() = runTest {
        val employer = DemoApi(registeredAs = Role.EMPLOYER)
        val start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS)
        val shift = employer.createShift(ShiftDraft(
            title = "Сборщик заказов", category = "warehouse", city = "Симферополь", address = "ул. Ленина, 1",
            lat = 44.95, lon = 34.1, startsAt = start, endsAt = start.plus(8, ChronoUnit.HOURS), pay = 2400, slots = 2,
        ))
        assertFalse(shift.funded)
        val funding = assertNotNull(shift.funding)
        assertEquals(FundingStatus.UNFUNDED, funding.status)
        assertEquals(4800, funding.amount)
        val paid = employer.startFunding(shift.id)
        assertEquals(FundingStatus.FUNDED, paid.funding.status)
        assertTrue(paid.shift.funded)
        assertNotNull(paid.funding.paidAt)
        assertEquals(FundingStatus.FUNDED, employer.funding(shift.id).funding.status)
        // Повторная оплата отклоняется, как на сервере: деньги не спишутся дважды.
        val again = assertFailsWith<ApiError.Server> { employer.startFunding(shift.id) }
        assertEquals(409, again.httpStatus)
    }

    @Test fun workerSeesGuaranteedPayAndDisputes() = runTest {
        val api = DemoApi(registeredAs = Role.WORKER)
        val feed = api.shifts("Симферополь", null, 50, 0)
        assertTrue(feed.items.all { it.funded })
        val active = api.myBookings(BookingScope.ACTIVE, 50)
        assertTrue(active.all { it.record.escrow?.status == EscrowStatus.HELD })
        assertTrue(active.none { it.record.canDispute }) // смены ещё не начались
        val earnings = api.earnings()
        assertEquals(active.sumOf { it.shift.pay }, earnings.guaranteed)
        val pending = earnings.recent.first { it.status == PayoutStatus.PENDING }
        assertNotNull(pending.error)
        // Банк указан — выплата по оплаченной смене уходит автоматически.
        api.updateProfile(ProfileUpdate(payoutBank = "Т-Банк"))
        val after = api.earnings()
        assertEquals(0, after.pending)
        assertTrue(after.recent.first { it.id == pending.id }.status == PayoutStatus.PAID)
    }

    @Test fun employerConfirmPaysOutAndDisputeFreezes() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        val now = Instant.now()
        val meta = api.meta()
        val running = api.myShifts(includePast = true).first { it.startsAt < now && it.endsAt > now }
        val roster = api.roster(running.id)
        val present = roster.first { it.status == BookingStatus.CHECKED_IN }
        assertEquals(EscrowStatus.HELD, present.escrow?.status)
        val confirmed = api.confirm(present.id)
        assertEquals(EscrowStatus.PAID, confirmed.escrow?.status)
        assertEquals(PayoutStatus.PAID, confirmed.escrow?.payoutStatus)

        val left = roster.first { it.status == BookingStatus.CHECKED_OUT }
        assertTrue(left.canDispute)
        assertTrue(RosterActions.of(left, running, meta.rules, now).canDispute)
        assertFailsWith<ApiError> { api.openDispute(left.id, "unknown", "Ушёл через час после начала смены.") }
        assertFailsWith<ApiError> { api.openDispute(left.id, "not_worked", "коротко") }
        val opened = api.openDispute(left.id, "not_worked", "Ушёл через час после начала смены.")
        assertEquals(DisputeParty.EMPLOYER, opened.dispute.openedBy)
        assertEquals(EscrowStatus.DISPUTED, opened.escrow?.status)
        assertFalse(opened.canDispute)
        val frozen = api.roster(running.id).first { it.id == left.id }
        assertFalse(RosterActions.of(frozen, running, meta.rules, now).canConfirm)
        assertFailsWith<ApiError> { api.confirm(left.id) }

        val disputes = api.adminDisputes(DisputeScope.OPEN)
        assertEquals(2, disputes.open) // + спор из демо-маркетплейса
        assertEquals(2, api.adminStats().disputesOpen)
        val mine = disputes.items.first { it.dispute.bookingId == left.id }
        assertEquals(running.pay, mine.shift.pay)
        assertFailsWith<ApiError> { api.resolveDispute(mine.id, running.pay + 1, "") }
        val resolved = api.resolveDispute(mine.id, 1000, "Отработал половину смены.")
        assertEquals(DisputeStatus.RESOLVED, resolved.dispute.status)
        assertEquals(DisputeResolution.SPLIT, resolved.dispute.resolution)
        assertEquals(BookingStatus.COMPLETED, resolved.booking.status)
        val after = api.roster(running.id).first { it.id == left.id }
        assertEquals(EscrowStatus.PAID, after.escrow?.status)
        assertEquals(1000, after.escrow?.amount)
        assertFailsWith<ApiError> { api.resolveDispute(mine.id, 0, "") }
        assertEquals(1, api.adminDisputes(DisputeScope.OPEN).open)
    }

    @Test fun disputeDraftAndVerdict() {
        val rules = ru.nasmenu.core.demo.DemoMeta.meta.escrow
        assertNotNull(DisputeDraft().issue(rules))
        assertNotNull(DisputeDraft("other", "мало").issue(rules))
        assertNull(DisputeDraft("other", "Работодатель не отвечает").issue(rules))
        assertEquals(2800, DisputeVerdict.ToWorker.workerAmount(2800))
        assertEquals(0, DisputeVerdict.ToEmployer.workerAmount(2800))
        assertEquals(1200, DisputeVerdict.parseAmount("1 200", 2800))
        assertNull(DisputeVerdict.parseAmount("3000", 2800))
    }
}
