package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.FundingOption
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.SbpDraft
import ru.nasmenu.core.domain.WalletText
import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.MethodPurpose
import ru.nasmenu.core.model.MethodType
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.TransactionKind
import ru.nasmenu.core.model.TransactionStatus
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletRole
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.SmenaJson
import ru.nasmenu.core.model.SessionToken
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalletTest {
    private val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)

    private fun shiftDraft(start: Instant) = ShiftDraft(
        title = "Сборщик заказов", category = "warehouse", city = "Симферополь", address = "ул. Ленина, 1",
        lat = 44.95, lon = 34.1, startsAt = start, endsAt = start.plus(8, ChronoUnit.HOURS), pay = 2400, slots = 2,
    )

    @Test fun decodesServerWallet() {
        val text = """
            {"role":"employer","balance":{"available":12000,"reserved":4800,"awaiting":50000},
             "payment_methods":[{"id":7,"purpose":"payment","type":"card","status":"active","title":"Мир •• 4242",
               "card_last4":"4242","card_type":"Мир","bank":null,"phone_masked":null,"is_default":true,
               "confirmation_url":null,"created_at":"2026-06-01T10:00:00+03:00"},
              {"id":8,"purpose":"payment","type":"card","status":"pending","title":"Карта •• ****","is_default":false,
               "confirmation_url":"https://yoomoney.ru/checkout/x","created_at":"2026-06-01T10:00:00+03:00"}],
             "can_add_card":true,"can_topup":true,"topup_min":1000,
             "topups":[{"id":3,"number":"НС-000003","amount":50000,"status":"awaiting","created_at":"2026-06-01T10:00:00+03:00",
               "paid_at":null,"invoice":{"recipient":{"name":"ООО «НаСмену»","inn":"9102012345","kpp":"910201001",
               "account":"40702810900000012345","bik":"044525974","bank":"АО «ТБанк»","corr":"30101810145250000974"},
               "purpose":"Пополнение баланса по счёту НС-000003. Без НДС","payer":{"name":"ООО «Склад»","inn":"7707083893","kpp":null}}}],
             "transactions":[{"id":"funding-5","kind":"shift_payment","title":"Оплата смены №5","amount":-4800,"status":"held",
               "status_title":"В резерве","at":"2026-06-01T10:00:00+03:00","shift_id":5,"method_title":"Мир •• 4242","error":null},
              {"id":"x-1","kind":"bonus","title":"Новое","amount":1,"status":"weird","at":"2026-06-01T10:00:00+03:00"}]}
        """.trimIndent()
        val wallet = SmenaJson.json.decodeFromString(Wallet.serializer(), text)
        assertEquals(WalletRole.EMPLOYER, wallet.role)
        assertEquals(12000, wallet.balance?.available)
        assertEquals(listOf(7), wallet.activeCards.map { it.id })
        assertEquals(TopupStatus.AWAITING, wallet.topups.single().status)
        assertEquals("044525974", wallet.topups.single().invoice.recipient?.bik)
        assertEquals(listOf(TransactionKind.SHIFT_PAYMENT, TransactionKind.OTHER), wallet.transactions.map { it.kind })
        assertEquals("Новое", wallet.transactions.last().title)
        assertEquals("−4\u00A0800\u00A0₽", WalletText.signedMoney(wallet.transactions.first().amount))
        assertEquals("+1\u00A0₽", WalletText.signedMoney(1))
    }

    @Test fun clientSendsFundingSourceAndWalletRequests() = runTest {
        val seen = mutableListOf<String>()
        val shift = """{"id":5,"title":"Смена","category":"warehouse","category_title":"Склад","region":"Крым","city":"Симферополь","address":"ул. Ленина, 1","lat":44.9,"lon":34.1,
            "starts_at":"2026-06-04T09:00:00+03:00","ends_at":"2026-06-04T17:00:00+03:00","pay":2400,"slots":2,"booked":0,"status":"open"}"""
        val client = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = HttpTransport { request ->
            seen += "${request.method} ${request.url.substringAfter("api.example.ru")} ${request.body?.toString(Charsets.UTF_8) ?: ""}".trim()
            when {
                request.url.contains("/funding") -> HttpResponse(200, """{"data":{"required":true,"status":"funded","amount":4800,"fee":0,
                    "total":4800,"source":"card","shift":$shift}}""".toByteArray())
                request.method == "DELETE" -> HttpResponse(204)
                request.url.contains("sbp-banks") -> HttpResponse(200, """{"data":["Сбербанк","Т-Банк"]}""".toByteArray())
                request.url.contains("/topups") -> HttpResponse(201, """{"data":{"id":3,"number":"НС-000003","amount":5000,"status":"awaiting",
                    "created_at":"2026-06-01T10:00:00+03:00","invoice":{"recipient":null,"purpose":"Пополнение"}}}""".toByteArray())
                else -> HttpResponse(404, """{"error":{"code":"not_found","message":"Нет"}}""".toByteArray())
            }
        })
        val state = client.startFunding(5, FundingSource.CARD, methodId = 7)
        assertEquals(FundingSource.CARD, state.funding.source)
        client.startFunding(5)
        assertEquals(listOf("Сбербанк", "Т-Банк"), client.sbpBanks())
        client.removeMethod(9)
        assertEquals("НС-000003", client.createTopup(5000).number)
        assertEquals(
            listOf(
                """POST /api/v1/shifts/5/funding {"source":"card","method_id":7}""",
                "POST /api/v1/shifts/5/funding",
                "GET /api/v1/wallet/sbp-banks",
                "DELETE /api/v1/wallet/methods/9",
                """POST /api/v1/wallet/topups {"amount":5000}""",
            ),
            seen,
        )
    }

    @Test fun workerAddsSbpAndStuckPayoutGoesOut() = runTest {
        val api = DemoApi(registeredAs = Role.WORKER)
        val before = api.wallet()
        assertTrue(before.isWorker)
        assertTrue(before.payoutMethods.isEmpty())
        assertTrue(before.summary!!.pending > 0)
        assertEquals(WalletText.NO_PAYOUT_METHOD, WalletText.payoutHint(before))
        val bad = assertFailsWith<ApiError.Server> { api.addSbpPayout("123", "") }
        assertEquals(setOf("phone", "bank"), bad.details.map { it.field }.toSet())
        val method = api.addSbpPayout("8 978 123-45-67", "Т-Банк")
        assertEquals(MethodType.SBP, method.type)
        assertTrue(method.isDefault)
        assertEquals("+7 978 ***-**-67", method.phoneMasked)
        val after = api.wallet()
        assertEquals(0, after.summary!!.pending)
        assertNull(WalletText.payoutHint(after))
        assertTrue(after.transactions.filter { it.kind == TransactionKind.PAYOUT }.all { it.status == TransactionStatus.DONE })
        // Вторая карта не становится основной; удаление основной передаёт роль следующей.
        val card = api.startPayoutCard().method
        assertFalse(card.isDefault)
        api.removeMethod(method.id)
        assertTrue(api.wallet().payoutMethods.single().isDefault)
    }

    @Test fun employerPaysFromBalanceAndTopsUp() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        val wallet = api.wallet()
        assertEquals(30_000, wallet.balance?.available)
        val reservedBefore = wallet.balance?.reserved ?: 0
        val card = wallet.activeCards.single()
        val shift = api.createShift(shiftDraft(Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS)))
        val funding = assertNotNull(shift.funding)
        val options = FundingOption.of(funding, wallet)
        assertEquals(listOf(FundingSource.CHECKOUT, FundingSource.CARD, FundingSource.BALANCE), options.map { it.source })
        assertEquals(card.id, FundingOption.preferred(options, wallet)?.methodId)
        val paid = api.startFunding(shift.id, FundingSource.BALANCE)
        assertEquals(FundingStatus.FUNDED, paid.funding.status)
        assertEquals(FundingSource.BALANCE, paid.funding.source)
        val after = api.wallet()
        assertEquals(30_000 - funding.total, after.balance?.available)
        assertEquals(reservedBefore + funding.total, after.balance?.reserved)
        // Не хватает денег — 409, как на сервере.
        val big = api.createShift(shiftDraft(Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS)).copy(pay = 20_000, slots = 3))
        assertFalse(FundingOption.of(big.funding!!, after).last().enabled)
        assertEquals(409, assertFailsWith<ApiError.Server> { api.startFunding(big.id, FundingSource.BALANCE) }.httpStatus)
        assertEquals(422, assertFailsWith<ApiError.Server> { api.startFunding(big.id, FundingSource.CARD) }.httpStatus)
        assertEquals(FundingStatus.FUNDED, api.startFunding(big.id, FundingSource.CARD, card.id).funding.status)

        assertEquals(422, assertFailsWith<ApiError.Server> { api.createTopup(500) }.httpStatus)
        val topup = api.createTopup(50_000)
        assertEquals(TopupStatus.AWAITING, topup.status)
        assertTrue(WalletText.invoiceText(topup).contains("БИК: 044525974"))
        assertTrue(WalletText.invoiceText(topup).contains(topup.invoice.purpose))
        assertEquals(50_000, api.wallet().balance?.awaiting)
        assertEquals(TopupStatus.CANCELLED, api.cancelTopup(topup.id).status)
        assertEquals(409, assertFailsWith<ApiError.Server> { api.cancelTopup(topup.id) }.httpStatus)
    }

    @Test fun walletRules() {
        assertEquals("Укажите сумму пополнения.", WalletText.topupIssue(null, 1000))
        assertNotNull(WalletText.topupIssue(999, 1000))
        assertNull(WalletText.topupIssue(1000, 1000))
        assertNotNull(WalletText.topupIssue(WalletText.TOPUP_MAX + 1, 1000))
        assertEquals(15000, WalletText.parseAmount("15 000 ₽"))
        assertNull(WalletText.parseAmount("₽"))
        assertNull(WalletText.parseAmount("99999999999"))
        assertTrue(SbpDraft("+7 978 123-45-67", "Сбербанк").issues().isEmpty())
        assertEquals(setOf("phone"), SbpDraft("12345", "Сбербанк").issues().keys)
        val funding = Funding(required = true, status = FundingStatus.UNFUNDED, amount = 4800, total = 4800)
        assertEquals(listOf(FundingSource.CHECKOUT), FundingOption.of(funding, null).map { it.source })
        assertEquals(FundingSource.CHECKOUT, FundingOption.preferred(FundingOption.of(funding, null), null)?.source)
        assertEquals(MethodPurpose.PAYOUT, MethodPurpose.valueOf("PAYOUT"))
    }

    @Test fun cardFormLinkMustPointToApiHost() {
        val api = "https://api.nasmenu.ru"
        val nonce = "AbCdEfGhIjKlMnOpQrStUvWxYz012345_-"
        assertTrue(SafeLinks.isCardFormUrl("https://api.nasmenu.ru/api/v1/wallet/card-form/$nonce", api))
        assertFalse(SafeLinks.isCardFormUrl("https://evil.ru/api/v1/wallet/card-form/$nonce", api))
        assertFalse(SafeLinks.isCardFormUrl("http://api.nasmenu.ru/api/v1/wallet/card-form/$nonce", api))
        assertFalse(SafeLinks.isCardFormUrl("https://api.nasmenu.ru:8443/api/v1/wallet/card-form/$nonce", api))
        assertFalse(SafeLinks.isCardFormUrl("https://api.nasmenu.ru/api/v1/wallet/card-form/", api))
        assertFalse(SafeLinks.isCardFormUrl("https://api.nasmenu.ru/api/v1/wallet/card-form/$nonce?x=1", api))
        assertFalse(SafeLinks.isCardFormUrl("https://user@api.nasmenu.ru/api/v1/wallet/card-form/$nonce", api))
        assertFalse(SafeLinks.isCardFormUrl("https://api.nasmenu.ru/api/v1/me", api))
        assertTrue(SafeLinks.isCardFormUrl("http://192.168.1.5:8080/api/v1/wallet/card-form/$nonce", "http://192.168.1.5:8080", allowHttp = true))
        assertFalse(SafeLinks.isCardFormUrl("http://192.168.1.5:8080/api/v1/wallet/card-form/$nonce", "http://192.168.1.5:8080"))
    }
}
