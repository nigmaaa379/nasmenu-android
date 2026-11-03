package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.SupportText
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.SupportAuthor
import ru.nasmenu.core.model.SupportMeta
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupportTest {
    private val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)

    private val ticketJson = """{"id":3,"topic":"payment","topic_title":"Оплата и выплаты","subject":"Не пришла выплата",
        "status":"answered","status_title":"Есть ответ","unread":true,"booking_id":null,
        "created_at":"2026-11-02T10:00:00+03:00","updated_at":"2026-11-02T11:00:00+03:00",
        "last_message":{"id":2,"author":"support","body":"Проверили — деньги ушли.","created_at":"2026-11-02T11:00:00+03:00"},
        "messages":[{"id":1,"author":"user","body":"Не пришла выплата за смену","created_at":"2026-11-02T10:00:00+03:00"},
        {"id":2,"author":"support","body":"Проверили — деньги ушли.","created_at":"2026-11-02T11:00:00+03:00"}]}"""

    @Test fun decodesTicketMeAndMeta() {
        val ticket = SmenaJson.json.decodeFromString(SupportTicket.serializer(), ticketJson)
        assertEquals(SupportStatus.ANSWERED, ticket.status)
        assertTrue(ticket.unread)
        assertEquals(SupportAuthor.SUPPORT, ticket.messages.last().author)
        assertEquals("Поддержка: Проверили — деньги ушли.", SupportText.preview(ticket))
        val me = SmenaJson.json.decodeFromString(Me.serializer(), """{"user_id":1,"registered":true,"support_unread":2}""")
        assertEquals(2, me.supportUnread)
        val meta = SmenaJson.json.decodeFromString(Meta.serializer(), """{"regions":[],"categories":[],"rules":{},"consent_text":"",
            "timezone":"Europe/Moscow","support":{"topics":[{"code":"payment","title":"Оплата"}],"message_min":10,"message_max":2000,
            "contact":"@nasmenu_help"},"push":{"ios":true,"android":true}}""")
        assertTrue(meta.push.android)
        assertEquals("https://t.me/nasmenu_help", SupportText.contactUrl(meta.support.contact))
        // старый сервер без блоков — значения по умолчанию
        val old = SmenaJson.json.decodeFromString(Meta.serializer(), """{"regions":[],"categories":[],"rules":{},"consent_text":"","timezone":"Europe/Moscow"}""")
        assertFalse(old.push.android)
        assertEquals(5, old.support.topics.size)
    }

    @Test fun messageRulesAndContacts() {
        val meta = SupportMeta()
        assertNull(SupportText.messageError("", meta))
        assertEquals("Опишите вопрос подробнее — от 10 символов.", SupportText.messageError("коротко", meta))
        assertFalse(SupportText.canSend("коротко", meta))
        assertTrue(SupportText.canSend("ок", meta, minimum = 2))
        assertTrue(SupportText.canSend("Не пришли деньги за смену", meta))
        assertEquals("Не длиннее 2000 символов.", SupportText.messageError("а".repeat(2001), meta))
        assertEquals("mailto:help@nasmenu.ru", SupportText.contactUrl("help@nasmenu.ru"))
        assertNull(SupportText.contactUrl("javascript:alert(1)"))
        assertNull(SupportText.contactUrl("@bad name"))
    }

    @Test fun clientCallsSupportAndDevices() = runTest {
        val seen = mutableListOf<String>()
        val client = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = HttpTransport { request ->
            seen += "${request.method} ${request.url.substringAfter("api.example.ru")} ${request.body?.toString(Charsets.UTF_8) ?: ""}".trim()
            val path = request.url.substringAfter("api.example.ru")
            when {
                path.startsWith("/api/v1/devices") && request.method == "DELETE" -> HttpResponse(204)
                path.startsWith("/api/v1/devices") -> HttpResponse(200, """{"data":{"platform":"android","environment":"production","push_enabled":true}}""".toByteArray())
                path.startsWith("/api/v1/support/tickets?") -> HttpResponse(200, """{"data":[$ticketJson],"meta":{"offset":0,"limit":50,"has_more":false,"unread":1}}""".toByteArray())
                path.startsWith("/api/v1/admin/support?") -> HttpResponse(200, """{"data":[${ticketJson.dropLast(1)},"user":{"id":7,"name":"Анна","role":"worker","phone":"+79780000000"}}],"meta":{"open":4}}""".toByteArray())
                path.startsWith("/api/v1/admin/support/") -> HttpResponse(200, """{"data":${ticketJson.dropLast(1)},"user":{"id":7,"name":"Анна","role":"worker"}}}""".toByteArray())
                path.startsWith("/api/v1/support/tickets") -> HttpResponse(if (request.method == "POST" && path.endsWith("tickets")) 201 else 200, """{"data":$ticketJson}""".toByteArray())
                else -> HttpResponse(404, """{"error":{"code":"not_found","message":"Нет"}}""".toByteArray())
            }
        })
        assertTrue(client.registerDevice("fcm:abc-1_2", appVersion = "1.0.0").pushEnabled)
        client.unregisterDevice("fcm:abc-1_2")
        val page = client.supportTickets()
        assertEquals(1, page.unread)
        assertEquals(2, client.supportTicket(3).messages.size)
        client.createSupportTicket("payment", "Не пришла выплата за смену", bookingId = 7)
        client.replySupport(3, "Спасибо")
        client.closeSupportTicket(3)
        val admin = client.adminSupport()
        assertEquals(4, admin.open)
        assertEquals("Анна", admin.items.single().user.name)
        assertEquals(Role.WORKER, client.adminReplySupport(3, "Деньги ушли").user.role)
        assertEquals(
            listOf(
                """POST /api/v1/devices {"platform":"android","token":"fcm:abc-1_2","environment":"production","provider":"fcm","app_version":"1.0.0"}""",
                "DELETE /api/v1/devices/fcm%3Aabc-1_2",
                "GET /api/v1/support/tickets?offset=0&limit=50",
                "GET /api/v1/support/tickets/3",
                """POST /api/v1/support/tickets {"topic":"payment","message":"Не пришла выплата за смену","booking_id":7}""",
                """POST /api/v1/support/tickets/3/messages {"message":"Спасибо"}""",
                "POST /api/v1/support/tickets/3/close",
                "GET /api/v1/admin/support?status=open",
                """POST /api/v1/admin/support/3/reply {"message":"Деньги ушли"}""",
            ),
            seen,
        )
    }

    @Test fun demoSupportFlow() = runTest {
        val api = DemoApi(registeredAs = Role.WORKER)
        assertEquals(1, api.me().supportUnread)
        val list = api.supportTickets()
        assertEquals(2, list.items.size)
        val answered = list.items.first { it.unread }
        val opened = api.supportTicket(answered.id)
        assertFalse(opened.unread)
        assertEquals(0, api.me().supportUnread)
        val error = assertFailsWith<ApiError.Server> { api.createSupportTicket("shift", "мало") }
        assertEquals("message", error.details.single().field)
        val created = api.createSupportTicket("shift", "Не могу отметиться на смене — пишет, что далеко")
        assertEquals(SupportStatus.OPEN, created.status)
        assertEquals("Смена и запись", created.topicTitle)
        // администратор (демо-пользователь) отвечает — у пользователя непрочитанный ответ
        val admin = api.adminSupport()
        assertEquals(created.id, admin.items.first().ticket.id)
        api.adminReplySupport(created.id, "Подойдите ко входу и нажмите ещё раз")
        assertEquals(1, api.me().supportUnread)
        val closed = api.closeSupportTicket(created.id)
        assertEquals(SupportStatus.CLOSED, closed.status)
        assertEquals(SupportStatus.OPEN, api.replySupport(created.id, "Снова не получается").status)
        api.registerDevice("token-1")
        assertTrue("token-1" in api.devices)
        api.unregisterDevice("token-1")
        assertTrue(api.devices.isEmpty())
    }

    @Test fun demoLimitsOpenTickets() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        repeat(4) { api.createSupportTicket("other", "Вопрос номер $it про сервис") }
        assertFailsWith<ApiError.Server> { api.createSupportTicket("other", "Шестой открытый вопрос") }
    }
}
