package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.HttpRequest
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.OkHttpTransport
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.SmenaJson
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmenaClientTest {
    private val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), telegramId = 1)

    private fun client(tokens: MemoryTokenStore = MemoryTokenStore(token), reply: (HttpRequest) -> HttpResponse) =
        SmenaClient("https://api.example.ru", tokens, transport = HttpTransport { reply(it) })

    private fun ok(data: JsonObject) = HttpResponse(200, buildJsonObject { put("data", data) }.toString().toByteArray())

    private suspend fun sampleBooking(): JsonObject {
        val booking: Booking = DemoApi(registeredAs = Role.WORKER, latencyMs = 0).myBookings(BookingScope.ACTIVE, 50).first()
        val record = SmenaJson.json.encodeToJsonElement(BookingRecord.serializer(), booking.record).jsonObject
        return JsonObject(record + ("shift" to SmenaJson.json.encodeToJsonElement(Shift.serializer(), booking.shift)))
    }

    @Test fun cancelBookingParsesTypedFields() = runTest {
        val booking = sampleBooking()
        val api = client {
            ok(buildJsonObject {
                put("booking", booking); put("late", true); put("strikes", 2); put("max_strikes", 3); put("blocked", false)
            })
        }
        val result = api.cancelBooking(1)
        assertTrue(result.late)
        assertEquals(2, result.strikes)
        assertEquals(3, result.maxStrikes)
        assertEquals(false, result.blocked)
    }

    @Test fun incompleteCancellationIsDecodingError() = runTest {
        val booking = sampleBooking()
        val api = client { ok(buildJsonObject { put("booking", booking); put("late", "yes") }) }
        assertFailsWith<ApiError.Decoding> { api.cancelBooking(1) }
    }

    @Test fun malformedListIsDecodingError() = runTest {
        val api = client { ok(buildJsonObject { put("items", JsonPrimitive(1)) }) }
        assertFailsWith<ApiError.Decoding> { api.myBookings(BookingScope.ACTIVE, 10) }
        val notArray = client { HttpResponse(200, """{"data": 5}""".toByteArray()) }
        assertFailsWith<ApiError.Decoding> { notArray.myBookings(BookingScope.ACTIVE, 10) }
    }

    @Test fun logoutClearsTokenWhenServerUnreachable() = runTest {
        val tokens = MemoryTokenStore(token)
        val api = client(tokens) { throw ApiError.Transport("offline") }
        api.logout()
        assertNull(tokens.load())
    }

    @Test fun transportRejectsOversizedBody() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(2048)))
            server.enqueue(MockResponse().setBody("""{"data":{}}"""))
            val transport = OkHttpTransport(maxBodyBytes = 1024)
            val url = server.url("/").toString()
            assertFailsWith<ApiError.Transport> { transport.send(HttpRequest("GET", url)) }
            assertEquals("""{"data":{}}""", transport.send(HttpRequest("GET", url)).text)
        }
    }
}
