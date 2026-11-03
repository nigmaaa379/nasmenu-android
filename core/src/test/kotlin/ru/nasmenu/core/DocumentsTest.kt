package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.DocumentText
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.model.DocumentParty
import ru.nasmenu.core.model.DocumentStatus
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.SmenaJson
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentsTest {
    private val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)

    private val actJson = """{"id":12,"kind":"act","kind_title":"Акт","number":"А-000007","title":"Акт об оказании услуг: Сборщик",
        "status":"awaiting","status_title":"Ждёт подписи","amount":3000,"created_at":"2026-06-02T17:00:00+03:00","shift_id":5,
        "booking_id":7,"topup_id":null,"counterparty":"ООО «Ромашка»","can_sign":true,"content_hash":"ab12",
        "signatures":[{"party":"employer","signer":"Генеральный директор Анна Смирнова, ООО Ромашка",
        "signed_at":"2026-06-02T17:00:00+03:00","how":"подтверждение смены в аккаунте заказчика"}]}"""

    @Test fun decodesServerDocument() {
        val doc = SmenaJson.json.decodeFromString(Document.serializer(), actJson)
        assertEquals(DocumentKind.ACT, doc.kind)
        assertEquals(DocumentStatus.AWAITING, doc.status)
        assertTrue(doc.canSign)
        assertNotNull(doc.signature(DocumentParty.EMPLOYER))
        assertNull(doc.signature(DocumentParty.WORKER))
        assertTrue(DocumentText.subtitle(doc).startsWith("№ А-000007 · 3\u00a0000\u00a0₽"))
    }

    @Test fun decodesOfferInMe() {
        val me = SmenaJson.json.decodeFromString(Me.serializer(), """{"user_id":1,"registered":true,"documents_awaiting":2,
            "offer":{"version":"2026-11-01","accepted":false,"url":"https://api.example.ru/api/v1/legal/offer","accepted_at":null,"required":true}}""")
        assertEquals(2, me.documentsAwaiting)
        assertTrue(me.offer!!.needsAcceptance)
        val old = SmenaJson.json.decodeFromString(Me.serializer(), """{"user_id":1,"registered":true}""")
        assertNull(old.offer)
    }

    @Test fun clientRequestsDocuments() = runTest {
        val seen = mutableListOf<String>()
        val client = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = HttpTransport { request ->
            seen += "${request.method} ${request.url.substringAfter("api.example.ru")} ${request.body?.toString(Charsets.UTF_8) ?: ""}".trim()
            when {
                request.url.contains("/link") -> HttpResponse(200, """{"data":{"url":"https://api.example.ru/api/v1/documents/12/pdf?exp=1780000000&sig=0123456789abcdef0123","expires_at":"2026-06-02T17:10:00+03:00","filename":"Акт А-000007.pdf"}}""".toByteArray())
                request.url.contains("/sign") -> HttpResponse(200, """{"data":${actJson.replace("\"awaiting\"", "\"signed\"")}}""".toByteArray())
                request.url.contains("/legal/offer/accept") -> HttpResponse(200, """{"data":{"offer":{"version":"2026-11-01","accepted":true,"url":"","accepted_at":"2026-06-02T10:00:00+03:00","required":true},
                    "document":${actJson.replace("\"act\"", "\"offer\"")}}}""".toByteArray())
                request.url.contains("/documents") -> HttpResponse(200, """{"data":[$actJson],"meta":{"offset":0,"limit":50,"has_more":true,"awaiting":1}}""".toByteArray())
                else -> HttpResponse(404, """{"error":{"code":"not_found","message":"Нет"}}""".toByteArray())
            }
        })
        val page = client.documents(DocumentKind.ACT, 0, 50)
        assertEquals(1, page.items.size)
        assertTrue(page.hasMore)
        assertEquals(1, page.awaiting)
        assertEquals(DocumentStatus.SIGNED, client.signDocument(12).status)
        assertEquals("Акт А-000007.pdf", client.documentLink(12).filename)
        assertTrue(client.acceptOffer("2026-11-01").offer.accepted)
        assertEquals(
            listOf(
                "GET /api/v1/documents?kind=act&offset=0&limit=50",
                "POST /api/v1/documents/12/sign",
                "POST /api/v1/documents/12/link",
                """POST /api/v1/legal/offer/accept {"version":"2026-11-01"}""",
            ),
            seen,
        )
    }

    @Test fun documentLinksStayOnApiHost() {
        val api = "https://api.example.ru"
        val pdf = "https://api.example.ru/api/v1/documents/12/pdf?exp=1780000000&sig=0123456789abcdef0123"
        assertEquals(pdf, SafeLinks.documentUrl(pdf, api))
        assertEquals("https://api.example.ru/api/v1/legal/offer", SafeLinks.documentUrl("/api/v1/legal/offer", api))
        assertEquals("https://api.example.ru/api/v1/legal/offer", SafeLinks.documentUrl("https://api.example.ru/api/v1/legal/offer", api))
        // чужой хост, другой порт, http, лишние части, другой путь
        assertNull(SafeLinks.documentUrl(pdf.replace("api.example.ru", "evil.ru"), api))
        assertNull(SafeLinks.documentUrl(pdf.replace("api.example.ru", "api.example.ru:8443"), api))
        assertNull(SafeLinks.documentUrl(pdf.replace("https", "http"), api))
        assertNull(SafeLinks.documentUrl("$pdf#x", api))
        assertNull(SafeLinks.documentUrl("https://user@api.example.ru/api/v1/legal/offer", api))
        assertNull(SafeLinks.documentUrl("https://api.example.ru/api/v1/documents/12/pdf", api))
        assertNull(SafeLinks.documentUrl("https://api.example.ru/api/v1/wallet", api))
        assertNull(SafeLinks.documentUrl("//evil.ru/api/v1/legal/offer", api))
        assertNull(SafeLinks.documentUrl("javascript:alert(1)", api))
        // отладка: сервер в локальной сети по HTTP
        val local = "http://192.168.1.5:8080"
        assertEquals("$local/api/v1/legal/offer", SafeLinks.documentUrl("$local/api/v1/legal/offer", local, allowHttp = true))
        assertFalse(SafeLinks.documentUrl("$local/api/v1/legal/offer", local) != null)
    }

    @Test fun demoWorkerSignsActAndOfferGatesBooking() = runTest {
        val api = DemoApi(registeredAs = Role.WORKER, offerAccepted = false)
        val me = api.me()
        assertTrue(me.offer!!.needsAcceptance)
        val shift = api.shifts("Симферополь", null, 20, 0).items.first { it.freeSlots > 0 && it.funded }
        val error = assertFailsWith<ApiError.Server> { api.book(shift.id) }
        assertEquals("offer_required", error.code)
        assertFailsWith<ApiError.Server> { api.acceptOffer("2020-01-01") }
        val accepted = api.acceptOffer(me.offer!!.version)
        assertTrue(accepted.offer.accepted)
        assertEquals(DocumentKind.OFFER, accepted.document.kind)

        val all = api.documents()
        assertTrue(all.items.any { it.kind == DocumentKind.CONTRACT && it.status == DocumentStatus.CANCELLED })
        val awaiting = all.items.filter { it.canSign }
        assertEquals(1, awaiting.size)
        assertEquals(1, all.awaiting)
        assertEquals(1, api.me().documentsAwaiting)
        val signed = api.signDocument(awaiting.single().id)
        assertEquals(DocumentStatus.SIGNED, signed.status)
        assertNotNull(signed.signature(DocumentParty.WORKER))
        assertEquals(0, api.documents().awaiting)
        assertFailsWith<ApiError.Server> { api.signDocument(signed.id) }

        // первая смена, на которую можно записаться (без пересечений с демо-записями)
        val booking = api.shifts("Симферополь", null, 50, 0).items.filter { it.freeSlots > 0 && it.funded }
            .firstNotNullOf { s -> runCatching { api.book(s.id) }.getOrNull() }
        val contracts = api.documents(DocumentKind.CONTRACT).items
        assertTrue(contracts.any { it.bookingId == booking.record.id && it.status == DocumentStatus.SIGNED && it.signatures.size == 2 })
        assertEquals("method_unavailable", assertFailsWith<ApiError.Server> { api.documentLink(signed.id) }.code)
    }

    @Test fun demoEmployerInvoiceFollowsTopup() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        val topup = api.createTopup(15_000)
        val id = assertNotNull(topup.documentId)
        val invoice = api.document(id)
        assertEquals(DocumentKind.INVOICE, invoice.kind)
        assertEquals(DocumentStatus.ISSUED, invoice.status)
        assertEquals(topup.number, invoice.number)
        api.cancelTopup(topup.id)
        assertEquals(DocumentStatus.CANCELLED, api.document(id).status)
        val invoices = api.documents(DocumentKind.INVOICE).items
        assertTrue(invoices.any { it.status == DocumentStatus.PAID })
        assertTrue(api.documents(DocumentKind.CONTRACT).items.isNotEmpty())
    }
}
