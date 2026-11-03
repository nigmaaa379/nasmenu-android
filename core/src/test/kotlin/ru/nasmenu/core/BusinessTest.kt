package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.demo.DemoMeta
import ru.nasmenu.core.domain.BusinessText
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Pricing
import ru.nasmenu.core.model.Autopay
import ru.nasmenu.core.model.AutopayCard
import ru.nasmenu.core.model.HireStatus
import ru.nasmenu.core.model.LevelCode
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.Subscription
import ru.nasmenu.core.model.TeamSource
import ru.nasmenu.core.model.TransactionKind
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.HttpRequest
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BusinessTest {
    private val now = MoscowTime.date(2026, 6, 2, 9, 30)
    private val start = Pricing.defaultTariffs[0]
    private val business = Pricing.defaultTariffs[1]
    private val network = Pricing.defaultTariffs[2]

    private fun rates(tariff: String) = Pricing.rates(Pricing.defaultInfo, Subscription(tariff = tariff,
        newPct = Pricing.defaultInfo.tariff(tariff)!!.newPct, teamPct = Pricing.defaultInfo.tariff(tariff)!!.teamPct,
        guaranteePct = Pricing.defaultInfo.tariff(tariff)!!.guaranteePct, guaranteeIncluded = Pricing.defaultInfo.tariff(tariff)!!.guaranteeIncluded))

    // region Формулы — те же, что services/pricing.py

    @Test fun startQuoteWithAllOptionsMatchesServer() {
        val b = Pricing.quote(3000, 2, guarantee = true, urgent = true, insurance = true, teamOnly = false, rates = rates("start"))
        assertEquals(6000, b.amount)
        assertEquals(900, b.commission)
        assertEquals(300, b.guarantee)
        assertEquals(199, b.urgent)
        assertEquals(58, b.insurance)
        assertEquals(321, b.vat)
        assertEquals(1778, b.fee)
        assertEquals(7778, b.total)
    }

    @Test fun teamOnlyShiftUsesTeamRate() {
        val b = Pricing.quote(3000, 2, guarantee = false, urgent = false, insurance = false, teamOnly = true, rates = rates("start"))
        assertEquals(360, b.commission)
        assertEquals(6.0, b.commissionPct)
        assertTrue(b.teamOnly)
        assertEquals(6000 + 360 + Pricing.pct(360, 22.0), b.total)
    }

    @Test fun networkIncludesGuaranteeForFree() {
        val r = rates("network")
        assertTrue(r.guaranteeIncluded)
        val b = Pricing.quote(2000, 5, guarantee = true, urgent = false, insurance = false, teamOnly = false, rates = r)
        assertEquals(0, b.guarantee)
        assertEquals(1000, b.commission)
    }

    @Test fun flatModeHasNoVatAndOptions() {
        val b = Pricing.quote(2500, 2, guarantee = true, urgent = true, insurance = true, teamOnly = false, rates = Pricing.flat(10))
        assertEquals(500, b.commission)
        assertEquals(0, b.vat)
        assertEquals(500, b.fee)
    }

    @Test fun switchChargeCreditsUnusedDays() {
        assertEquals(14_900 - 2_450, Pricing.switchCharge(business, 1, 15.0, network, 1))
        assertEquals(9_800, Pricing.switchCharge(start, 1, 0.0, business, 2))
        assertEquals(0, Pricing.switchCharge(network, 1, 30.0, business, 1))
        assertEquals(15_189, Pricing.withVat(12_450, 22.0))
    }

    @Test fun hireFeeIsFreeAfterThreeHundredHours() {
        assertEquals(15_000, Pricing.hireFee(start, 120.0))
        assertEquals(0, Pricing.hireFee(start, 300.0))
        assertEquals(0, Pricing.hireFee(network, 10.0))
    }

    @Test fun instantFeeIsOnePercentRoundedUp() {
        assertEquals(26, Pricing.instantFee(2550, free = false))
        assertEquals(0, Pricing.instantFee(2550, free = true))
    }

    @Test fun tariffTermsAndPrices() {
        assertEquals("4\u00a0900\u00a0₽ за точку", BusinessText.price(business))
        assertTrue(BusinessText.terms(network, 300).contains("Гарантия выхода включена"))
        assertTrue(BusinessText.terms(start, 300).any { it.startsWith("Перевод в штат 15") })
    }

    @Test fun demoMetaCarriesPricing() {
        val pricing = DemoMeta.meta.pricing
        assertTrue(pricing.enabled)
        assertEquals(listOf("start", "business", "network"), pricing.tariffs.map { it.code })
        assertEquals(24, pricing.payoutDelayH)
        assertEquals(22.0, pricing.vatPct)
    }

    // endregion
    // region Клиент API

    private val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)

    private fun client(reply: (HttpRequest) -> String): Pair<SmenaClient, MutableList<String>> {
        val seen = mutableListOf<String>()
        val api = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = HttpTransport { request ->
            seen += "${request.method} ${request.url.substringAfter("api.example.ru")} ${request.body?.toString(Charsets.UTF_8) ?: ""}".trim()
            HttpResponse(200, """{"data":${reply(request)}}""".toByteArray())
        })
        return api to seen
    }

    @Test fun clientDecodesTariffsAndSendsChoice() = runTest {
        val (api, seen) = client { request ->
            if (request.url.endsWith("/tariffs/preview")) """{"tariff":"business","points":2,"charge":11956,"balance":30000}"""
            else """{"enabled":true,"vat_pct":22.0,"new_pair_shifts":3,"free_hire_hours":300,"period_days":30,
              "tariffs":[{"code":"start","title":"Старт","monthly":0,"monthly_with_vat":0,"per_point":false,"max_points":1,
                "new_pct":15,"team_pct":6,"guarantee_pct":5,"guarantee_included":false,"hire_fee":15000,"audience":"Разовые смены"}],
              "extras":{"instant_payout_pct":1,"urgent_fee":199,"insurance_fee":29},
              "current":{"tariff":"business","title":"Бизнес","points":2,"until":"2026-07-02T09:30:00+03:00","next":null,
                "next_title":null,"price":9800,"price_with_vat":11956,"new_pct":12,"team_pct":3,"guarantee_pct":3,
                "guarantee_included":false,"hire_fee":10000},"balance":18044,"charged":11956}"""
        }
        val preview = api.previewTariff("business", 2)
        assertEquals(11956, preview.charge)
        val state = api.changeTariff("business", 2)
        assertEquals("business", state.current.tariff)
        assertEquals(2, state.current.points)
        assertNotNull(state.current.until)
        assertEquals(11956, state.charged)
        assertEquals(15.0, state.tariffs.first().newPct)
        assertEquals("""POST /api/v1/tariffs/preview {"tariff":"business","points":2}""", seen[0])
        assertEquals("""POST /api/v1/tariff {"tariff":"business","points":2}""", seen[1])
    }

    @Test fun clientDecodesTeamLevelAndInstantPayout() = runTest {
        val (api, seen) = client { request ->
            when {
                request.url.endsWith("/team") -> """{"code":"ABCD2345","invite_url":"https://t.me/nasmenu_bot?start=team_ABCD2345",
                  "team_pct":6,"new_pct":15,"members":[{"worker":{"id":70,"name":"Иван Петров","phone":"+79783330070","rating":4.9,
                  "rating_count":18,"level":"reliable"},"source":"auto","status":"active","since":"2026-05-01T10:00:00+03:00",
                  "completed":12,"hours":96.5,"team_rate":true,"new_pair_left":0,"hire_fee":18300,"free_hire_hours_left":203.5,
                  "offer":{"id":5,"status":"pending","fee":18300,"hours":96.5,"message":"В штат","created_at":"2026-06-01T10:00:00+03:00",
                  "decided_at":null,"employer":{"id":1,"name":"ООО «Склад»"},"worker":null}}]}"""
                request.url.endsWith("/me/level") -> """{"code":"regular","title":"Опытный","completed":5,"rating":4.9,"rating_count":7,
                  "clean":true,"instant_free":false,"early_access":false,"perks":["Мгновенная выплата за 1%"],"hint":"До «Надёжного»: ещё 5 подтверждённых смен"}"""
                request.url.endsWith("/instant") -> """{"id":9,"amount":2550,"net":2524,"instant":true,"instant_fee":26,
                  "available_at":"2026-06-02T09:30:00+03:00","can_instant":false,"status":"paid","created_at":"2026-06-01T18:00:00+03:00",
                  "paid_at":"2026-06-02T09:30:00+03:00","error":null,"shift":{"id":3,"title":"Сборщик","starts_at":"2026-06-01T09:00:00+03:00"}}"""
                request.url.endsWith("/teams/join") -> """{"employer":{"id":50,"name":"ООО «Ромашка»"},"source":"invite","teams":[
                  {"employer":{"id":50,"name":"ООО «Ромашка»","rating":4.8,"rating_count":23},"source":"invite",
                  "since":"2026-06-02T09:30:00+03:00","completed":0,"hours":0}]}"""
                else -> """{"breakdown":{"amount":6000,"commission":900,"commission_pct":15,"guarantee":300,"urgent":199,"insurance":58,
                  "vat":321,"fee":1778,"total":7778,"team_only":false},"tariff":"start","guarantee_included":false}"""
            }
        }
        val team = api.team()
        val member = team.members.single()
        assertEquals(LevelCode.RELIABLE, member.worker.level)
        assertEquals(TeamSource.AUTO, member.source)
        assertEquals(HireStatus.PENDING, member.offer?.status)
        assertTrue(member.teamRate)
        val level = api.myLevel()
        assertEquals(LevelCode.REGULAR, level.code)
        val payout = api.instantPayout(9)
        assertEquals(2524, payout.net)
        assertEquals(26, payout.instantFee)
        assertEquals(PayoutStatus.PAID, payout.status)
        val joined = api.joinTeam(" abcd2345 ")
        assertEquals(50, joined.employer.id)
        assertEquals(TeamSource.INVITE, joined.source)
        val quote = api.quoteShift(ShiftDraft("Сборщик", "warehouse", "Симферополь", "ул. Ленина, 1", 44.95, 34.1, now,
            now.plusSeconds(8 * 3600), 3000, 2, guarantee = true, urgent = true, insurance = true))
        assertEquals(7778, quote.breakdown.total)
        assertTrue(seen.contains("""POST /api/v1/teams/join {"code":"abcd2345"}"""))
        assertTrue(seen.last().startsWith("""POST /api/v1/shifts/quote {"pay":3000,"slots":2,"guarantee":true,"urgent":true,"insurance":true,"audience":"all"}"""))
    }

    // endregion
    @Test fun clientDecodesAutopayAndSendsToggle() = runTest {
        val (api, seen) = client {
            """{"enabled":true,"vat_pct":22.0,"tariffs":[],"current":{"tariff":"business","title":"Бизнес","points":1},
              "balance":100,"autopay":{"available":true,"enabled":true,"card":{"id":7,"title":"Мир •• 4242"},
              "order":"balance_then_card"}}"""
        }
        val state = api.setAutopay(true, 7)
        assertTrue(state.autopay.active)
        assertEquals(7, state.autopay.card?.id)
        assertEquals("""POST /api/v1/tariffs/autopay {"enabled":true,"method_id":7}""", seen[0])
        api.setAutopay(false)
        assertEquals("""POST /api/v1/tariffs/autopay {"enabled":false}""", seen[1])
        // Старый сервер без автопродления: по умолчанию выключено и недоступно.
        val (old, _) = client { """{"enabled":true,"tariffs":[],"current":{"tariff":"start","title":"Старт"},"balance":0}""" }
        assertFalse(old.tariffs().autopay.available)
        assertFalse(old.tariffs().autopay.active)
    }

    @Test fun autopayTexts() {
        val on = Autopay(available = true, enabled = true, card = AutopayCard(1, "Мир •• 4242"))
        assertTrue(BusinessText.autopayHint(on).contains("Мир •• 4242"))
        assertEquals("Автопродление включено: Мир •• 4242.", BusinessText.autopayChanged(on))
        assertTrue(BusinessText.autopayHint(Autopay(available = true)).contains("только с баланса"))
        assertTrue(BusinessText.autopayChanged(Autopay()).startsWith("Автопродление выключено"))
    }

    // region Демо: компания

    @Test fun demoAutopayRenewsFromCardWhenBalanceIsShort() = runTest {
        var clock = now
        val api = DemoApi(clock = { clock }, registeredAs = Role.EMPLOYER)
        assertTrue(api.tariffs().autopay.available)
        assertFalse(api.tariffs().autopay.enabled)
        val on = api.setAutopay(true)
        assertTrue(on.autopay.active)
        assertEquals("Мир •• 4242", on.autopay.card?.title)
        // «Сеть»: 18 178 ₽ из 30 000 — на продление баланса уже не хватит.
        assertEquals(30_000 - 18_178, api.changeTariff("network", 1).balance)
        clock = now.plusSeconds(31 * 86_400L)
        val renewed = api.tariffs()
        assertEquals("network", renewed.current.tariff)
        assertEquals(30_000 - 18_178, renewed.balance)
        assertTrue(api.walletTransactions(0).items.any { it.kind == TransactionKind.SUBSCRIPTION && it.methodTitle == "Мир •• 4242" })
        // Без карты автопродление выключается; включить снова нельзя, пока карту не привяжут.
        api.removeMethod(renewed.autopay.card!!.id)
        assertFalse(api.tariffs().autopay.enabled)
        val error = assertFailsWith<ApiError.Server> { api.setAutopay(true) }
        assertEquals(409, error.status)
        assertFailsWith<ApiError.Server> { api.setAutopay(true, 999) }.let { assertEquals(404, it.status) }
        assertFalse(api.setAutopay(false).autopay.enabled)
    }

    @Test fun demoEmployerChangesTariffFromBalance() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.EMPLOYER)
        val before = api.tariffs()
        assertEquals("start", before.current.tariff)
        assertEquals(30_000, before.balance)
        assertEquals(11_956, api.previewTariff("business", 2).charge)
        val after = api.changeTariff("business", 2)
        assertEquals("business", after.current.tariff)
        assertEquals(11_956, after.charged)
        assertEquals(30_000 - 11_956, after.balance)
        assertEquals("business", api.me().profile?.tariff?.tariff)
        assertTrue(api.walletTransactions(0).items.any { it.kind == TransactionKind.SUBSCRIPTION && it.amount == -11_956 })
        // Уход на «Старт» — со следующего периода.
        val downgrade = api.changeTariff("start", 1)
        assertEquals("business", downgrade.current.tariff)
        assertEquals("start", downgrade.current.next)
        assertFailsWith<ApiError.Server> { api.changeTariff("network", 9) }
    }

    @Test fun demoTariffWithoutMoneyIsRejected() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.EMPLOYER)
        val error = assertFailsWith<ApiError.Server> { api.changeTariff("business", 20) }
        assertEquals(409, error.status)
        assertEquals("start", api.tariffs().current.tariff)
    }

    @Test fun demoFundingUsesTariffBreakdown() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.EMPLOYER)
        val starts = MoscowTime.date(2026, 6, 4, 9, 0)
        val shift = api.createShift(ShiftDraft("Фасовщик", "warehouse", "Симферополь", "ул. Ленина, 1", 44.95, 34.1, starts,
            starts.plusSeconds(8 * 3600), 3000, 2, guarantee = true, urgent = true, insurance = true))
        assertTrue(shift.guarantee && shift.urgent && shift.insurance)
        val funding = assertNotNull(shift.funding)
        assertEquals(1778, funding.fee)
        assertEquals(7778, funding.total)
        assertEquals(900, funding.breakdown?.commission)
        val quote = api.quoteShift(ShiftDraft("Фасовщик", "warehouse", "Симферополь", "ул. Ленина, 1", 44.95, 34.1, starts,
            starts.plusSeconds(8 * 3600), 3000, 2, audience = "team"))
        assertEquals(360, quote.breakdown.commission)
    }

    @Test fun demoTeamHireAndRefund() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.EMPLOYER)
        val team = api.team()
        assertEquals(3, team.members.size)
        assertTrue(team.inviteUrl.endsWith("team_${team.code}"))
        val ivan = team.members.first { it.worker.id == 70L }
        assertTrue(ivan.teamRate)
        val dmitry = team.members.first { it.worker.id == 74L }
        assertEquals(TeamSource.INVITE, dmitry.source)
        assertTrue(dmitry.teamRate)
        val veteran = team.members.first { it.worker.id == 71L }
        assertEquals(0, veteran.hireFee)
        assertEquals(18_300, ivan.hireFee)

        val offer = api.offerHire(70, "Кладовщик, 5/2")
        assertEquals(HireStatus.PENDING, offer.status)
        assertEquals(30_000 - 18_300, api.tariffs().balance)
        assertFailsWith<ApiError.Server> { api.offerHire(70) }
        assertEquals(HireStatus.CANCELLED, api.cancelHireOffer(offer.id).status)
        assertEquals(30_000, api.tariffs().balance)

        assertEquals(0, api.offerHire(71).fee)
        val renewed = api.regenerateTeamCode()
        assertFalse(renewed.code == team.code)
        assertEquals(2, api.removeTeamMember(74).members.size)
    }

    @Test fun demoRosterHidesPhoneOfNewPair() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.EMPLOYER)
        val tomorrow = api.myShifts(includePast = false).first { it.startsAt > now.plusSeconds(6 * 3600) }
        val roster = api.roster(tomorrow.id)
        val stranger = roster.first { it.worker.id == 73L }.worker
        assertTrue(stranger.phoneHidden)
        assertEquals("", stranger.phone)
        val member = roster.first { it.worker.id == 74L }.worker
        assertFalse(member.phoneHidden)
        assertTrue(member.phone.isNotEmpty())
    }

    // endregion
    // region Демо: исполнитель

    @Test fun demoWorkerLevelTeamsAndOffers() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        val level = api.myLevel()
        assertEquals(LevelCode.REGULAR, level.code)
        assertFalse(level.instantFree)
        assertTrue(level.hint.contains("подтверждённых смен"))
        assertEquals(LevelCode.REGULAR, api.me().profile?.level?.code)
        assertEquals(2, api.myTeams().size)

        val joined = api.joinTeam("klnplus8")
        assertEquals(53L, joined.employer.id)
        // С компанией 53 исполнитель уже работал — значит, «знакомы через платформу», а не по приглашению.
        assertEquals(TeamSource.PLATFORM, joined.source)
        assertEquals(54L, api.joinTeam(" agr-slnch ").employer.id)
        assertEquals(4, api.myTeams().size)
        assertFailsWith<ApiError.Server> { api.joinTeam("NOSUCH22") }

        val offer = api.hireOffers().single()
        assertEquals(HireStatus.PENDING, offer.status)
        assertEquals(HireStatus.ACCEPTED, api.decideHireOffer(offer.id, accept = true).status)
        assertEquals(3, api.myTeams().size)
        assertFailsWith<ApiError.Server> { api.joinTeam("SKLAD777") }
    }

    @Test fun demoTeamOnlyShiftsVisibleToTeam() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        val feed = api.shifts(null, null, 100, 0).items
        val teamShift = feed.firstOrNull { it.teamOnly }
        assertNotNull(teamShift)
        assertTrue(feed.any { it.urgent })
        api.leaveTeam(50)
        api.leaveTeam(52)
        assertTrue(api.shifts(null, null, 100, 0).items.none { it.teamOnly })
        assertFailsWith<ApiError.Server> { api.book(teamShift.id) }
    }

    @Test fun demoInstantPayout() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        val pending = api.earnings().recent.first { it.status == PayoutStatus.PENDING }
        assertTrue(pending.canInstant)
        assertNotNull(pending.availableAt)
        val instant = api.instantPayout(pending.id)
        assertTrue(instant.instant)
        assertEquals(Pricing.instantFee(pending.amount, free = false), instant.instantFee)
        assertEquals(pending.amount - instant.instantFee, instant.net)
        assertFalse(instant.canInstant)
    }

    @Test fun demoContactsOpenTwoHoursBefore() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        val bookings = api.myBookings(BookingScope.ACTIVE, 50)
        val soon = bookings.minBy { it.shift.startsAt }
        assertNotNull(soon.employerPhone)
        assertNull(soon.contactsOpenAt)
        val later = bookings.filter { it.shift.startsAt > now.plusSeconds(24 * 3600) && it.employerPhone == null }
        later.forEach { assertEquals(it.shift.startsAt.minusSeconds(2 * 3600), it.contactsOpenAt) }
    }

    @Test fun demoProfileInstantToggle() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        assertEquals(false, api.me().profile?.instantPayouts)
        val me = api.updateProfile(ru.nasmenu.core.model.ProfileUpdate(instantPayouts = true))
        assertEquals(true, me.profile?.instantPayouts)
    }

    // endregion
}
