package ru.nasmenu.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.demo.DemoMeta
import ru.nasmenu.core.domain.AuthRedirect
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.LoginPoll
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.HttpRequest
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.SmenaJson
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Вход по коду, Яндекс ID / VK ID, привязка способов и продление сессии refresh-токеном. */
class AuthTest {
    private val now = Instant.parse("2026-06-02T06:30:00Z")
    private val base = "https://api.example.ru/api/v1"

    private fun token(access: String, expiresIn: Long = 3600, refresh: String? = "r1", refreshIn: Long = 86_400) = SessionToken(
        access, expiresAt = now.plusSeconds(expiresIn), refreshToken = refresh,
        refreshExpiresAt = refresh?.let { now.plusSeconds(refreshIn) }, userId = 4_503_599_627_370_497, method = "email",
    )

    private fun tokenJson(access: String, refresh: String) = buildJsonObject {
        put("access_token", access); put("token_type", "Bearer"); put("expires_at", "2026-06-02T10:30:00+03:00")
        put("refresh_token", refresh); put("refresh_expires_at", "2026-08-01T09:30:00+03:00")
        put("user_id", 4_503_599_627_370_497); put("method", "email")
    }

    private fun data(obj: JsonObject, status: Int = 200) = HttpResponse(status, buildJsonObject { put("data", obj) }.toString().toByteArray())

    private fun error(status: Int, code: String) =
        HttpResponse(status, """{"error":{"code":"$code","message":"m"}}""".toByteArray())

    private fun body(request: HttpRequest): JsonObject = Json.parseToJsonElement(String(request.body!!)).jsonObject

    private fun client(tokens: MemoryTokenStore, onUnauthorized: suspend () -> Unit = {}, reply: suspend (HttpRequest) -> HttpResponse) =
        SmenaClient("https://api.example.ru", tokens, transport = HttpTransport { reply(it) }, now = { now }, onUnauthorized = onUnauthorized)

    private val meJson = buildJsonObject {
        put("user_id", 4_503_599_627_370_497); put("is_admin", false); put("registered", false)
    }

    @Test fun otpLoginSavesSessionWithRefreshToken() = runTest {
        val tokens = MemoryTokenStore()
        val requests = mutableListOf<HttpRequest>()
        val api = client(tokens) { request ->
            requests += request
            when (request.url) {
                "$base/auth/otp" -> data(buildJsonObject {
                    put("id", "challenge_000000000000001"); put("channel", "email"); put("masked_destination", "a***@ya.ru")
                    put("expires_at", "2026-06-02T09:40:00+03:00"); put("resend_after_s", 60); put("code_length", 6)
                }, 201)
                else -> data(tokenJson("a1", "r1"), 201)
            }
        }
        val challenge = api.startOtp(OtpChannel.EMAIL, "anna@ya.ru")
        assertEquals("a***@ya.ru", challenge.maskedDestination)
        assertEquals("email", body(requests[0])["channel"]!!.jsonPrimitive.content)
        assertNull(requests[0].headers["Authorization"])
        api.verifyOtp(challenge.id, "123456")
        assertEquals("$base/auth/otp/challenge_000000000000001/session", requests[1].url)
        assertEquals("123456", body(requests[1])["code"]!!.jsonPrimitive.content)
        val saved = assertNotNull(tokens.load())
        assertEquals("r1", saved.refreshToken)
        assertEquals("email", saved.method)
    }

    @Test fun oauthCompletionSendsCodeAndRecognisesLinking() = runTest {
        val tokens = MemoryTokenStore(token("a0"))
        val sent = mutableListOf<JsonObject>()
        var linked = false
        val api = client(tokens) { request ->
            sent += body(request)
            if (linked) {
                data(buildJsonObject {
                    put("status", "linked")
                    put("identity", buildJsonObject {
                        put("id", 7); put("provider", "yandex"); put("title", "Яндекс ID"); put("display", "anna@yandex.ru")
                        put("created_at", "2026-06-02T09:30:00+03:00"); put("removable", true)
                    })
                })
            } else {
                data(tokenJson("a1", "r1"), 201)
            }
        }
        assertIs<LoginPoll.Approved>(api.pollLogin("login_id_000000000000001", "secret", "done-code"))
        assertEquals("done-code", sent[0]["code"]!!.jsonPrimitive.content)
        linked = true
        val result = assertIs<LoginPoll.Linked>(api.pollLogin("login_id_000000000000002", "secret", "c2"))
        assertEquals("yandex", result.identity.provider)
        assertEquals("a1", tokens.load()?.accessToken) // привязка не меняет сессию
        // Telegram без кода — поле не отправляется.
        api.pollLogin("login_id_000000000000003", "secret")
        assertFalse("code" in sent[2])
    }

    @Test fun expiredAccessTokenIsRefreshedBeforeRequest() = runTest {
        val tokens = MemoryTokenStore(token("old", expiresIn = -10))
        val seen = mutableListOf<String>()
        val api = client(tokens) { request ->
            seen += "${request.method} ${request.url.removePrefix(base)} ${request.headers["Authorization"] ?: "-"}"
            when (request.url) {
                "$base/auth/refresh" -> {
                    assertEquals("r1", body(request)["refresh_token"]!!.jsonPrimitive.content)
                    data(tokenJson("new", "r2"))
                }
                else -> data(meJson)
            }
        }
        assertTrue(api.hasSession())
        api.me()
        assertEquals(listOf("POST /auth/refresh -", "GET /me Bearer new"), seen)
        assertEquals("r2", tokens.load()?.refreshToken)
    }

    @Test fun unauthorizedResponseRefreshesOnceAndRetries() = runTest {
        val tokens = MemoryTokenStore(token("revoked"))
        val calls = AtomicInteger()
        val api = client(tokens) { request ->
            calls.incrementAndGet()
            when {
                request.url == "$base/auth/refresh" -> data(tokenJson("fresh", "r2"))
                request.headers["Authorization"] == "Bearer fresh" -> data(meJson)
                else -> error(401, "unauthorized")
            }
        }
        api.me()
        assertEquals(3, calls.get())
        assertEquals("fresh", tokens.load()?.accessToken)
    }

    @Test fun parallelRequestsShareOneRefresh() = runTest {
        val tokens = MemoryTokenStore(token("old", expiresIn = -1))
        val refreshes = AtomicInteger()
        val api = client(tokens) { request ->
            if (request.url == "$base/auth/refresh") {
                refreshes.incrementAndGet()
                delay(50)
                data(tokenJson("new", "r2"))
            } else {
                assertEquals("Bearer new", request.headers["Authorization"])
                data(meJson)
            }
        }
        (1..5).map { async { api.me() } }.awaitAll()
        assertEquals(1, refreshes.get())
    }

    @Test fun rejectedRefreshEndsSession() = runTest {
        val tokens = MemoryTokenStore(token("old", expiresIn = -1))
        var signedOut = false
        val api = client(tokens, onUnauthorized = { signedOut = true }) { request ->
            if (request.url == "$base/auth/refresh") error(401, "unauthorized") else data(meJson)
        }
        val failure = assertFailsWith<ApiError.Server> { api.me() }
        assertEquals(401, failure.status)
        assertTrue(signedOut)
        assertNull(tokens.load())
    }

    @Test fun offlineRefreshKeepsSession() = runTest {
        val tokens = MemoryTokenStore(token("old", expiresIn = -1))
        val api = client(tokens) { throw ApiError.Transport("offline") }
        assertFailsWith<ApiError.Transport> { api.me() }
        assertEquals("r1", tokens.load()?.refreshToken)
    }

    @Test fun expiredSessionWithoutRefreshIsGone() = runTest {
        val tokens = MemoryTokenStore(token("old", expiresIn = -1, refresh = null))
        val api = client(tokens) { data(meJson) }
        assertFalse(api.hasSession())
        assertNull(tokens.load())
    }

    @Test fun legacyStoredTokenStillDecodes() {
        val legacy = """{"access_token":"t","token_type":"Bearer","expires_at":"2026-06-02T10:30:00+03:00","telegram_id":42}"""
        val token = SmenaJson.json.decodeFromString(SessionToken.serializer(), legacy)
        assertEquals("t", token.accessToken)
        assertNull(token.refreshToken)
        assertFalse(token.canRefresh(now))
    }

    @Test fun meWithIdentitiesAndPrefill() {
        val raw = """{"user_id":4503599627370497,"telegram_id":null,"is_admin":false,"registered":false,"profile":null,
            "identities":[{"id":1,"provider":"vk","title":"VK ID","display":"Анна","created_at":"2026-06-02T09:30:00+03:00","removable":true}],
            "prefill":{"full_name":"Смирнова Анна","phone":"+79781234567","birth_date":"2000-04-12"}}"""
        val me = SmenaJson.json.decodeFromString(Me.serializer(), raw)
        assertNull(me.telegramId)
        assertTrue(me.hasIdentity("vk"))
        assertEquals("Смирнова Анна", me.prefill?.fullName)
        assertEquals("2000-04-12", me.prefill?.birthDate)
    }

    @Test fun metaAuthMethods() {
        val withoutAuth = SmenaJson.json.encodeToString(Meta.serializer(), DemoMeta.meta.copy(auth = ru.nasmenu.core.model.AuthSettings()))
        assertEquals(listOf(AuthMethod.TELEGRAM), SmenaJson.json.decodeFromString(Meta.serializer(), withoutAuth).auth.available)
        val custom = ru.nasmenu.core.model.AuthSettings(methods = listOf("email", "future", "vk", "email"))
        assertEquals(listOf(AuthMethod.EMAIL, AuthMethod.VK), custom.available)
        assertTrue(AuthMethod.YANDEX in DemoMeta.meta.auth.available)
    }

    @Test fun authRedirectParsing() {
        val ok = assertNotNull(AuthRedirect.parse("nasmenu://auth?login=abc_DEF-123&code=xyz"))
        assertEquals("abc_DEF-123", ok.loginId)
        assertEquals("xyz", ok.code)
        assertTrue(assertNotNull(AuthRedirect.parse("nasmenu://auth?login=abc&error=cancelled")).isCancelled)
        assertNull(AuthRedirect.parse("nasmenu://other?login=abc&code=x"))
        assertNull(AuthRedirect.parse("https://auth?login=abc&code=x"))
        assertNull(AuthRedirect.parse("nasmenu://auth?login=abc"))
        assertNull(AuthRedirect.parse("nasmenu://auth?login=a%20b&code=x"))
        assertNull(AuthRedirect.parse("nasmenu://auth?code=x"))
        assertNull(AuthRedirect.parse(null))
    }

    @Test fun oauthUrlCheck() {
        assertTrue(SafeLinks.isOAuthUrl("https://oauth.yandex.ru/authorize?client_id=1"))
        assertTrue(SafeLinks.isOAuthUrl("https://id.vk.com/authorize?x=1"))
        assertFalse(SafeLinks.isOAuthUrl("http://oauth.yandex.ru/authorize"))
        assertFalse(SafeLinks.isOAuthUrl("https://oauth.yandex.ru.evil.ru/authorize"))
        assertFalse(SafeLinks.isOAuthUrl("https://user@id.vk.com/authorize"))
        assertFalse(SafeLinks.isOAuthUrl("intent://id.vk.com"))
        assertFalse(SafeLinks.isOAuthUrl("http://10.0.2.2:8080/api/v1/auth/oauth/yandex/callback"))
        assertTrue(SafeLinks.isOAuthUrl("http://10.0.2.2:8080/api/v1/auth/oauth/yandex/callback", allowAnyHost = true))
        assertFalse(SafeLinks.isOAuthUrl("javascript:alert(1)", allowAnyHost = true))
    }

    @Test fun demoLinksAndUnlinksIdentities() = runTest {
        val api = DemoApi(clock = { now }, registeredAs = Role.WORKER)
        assertEquals(listOf("telegram"), api.me().identities.map { it.provider })
        assertFailsWith<ApiError.Server> { api.unlinkIdentity(api.me().identities.single().id) } // единственный
        val challenge = api.linkOtp(OtpChannel.EMAIL, " Anna@Yandex.RU ")
        assertFailsWith<ApiError.Server> { api.confirmLinkOtp(challenge.id, "12") }
        val identity = api.confirmLinkOtp(challenge.id, "123456")
        assertEquals("anna@yandex.ru", identity.display)
        assertEquals(2, api.me().identities.size)
        api.unlinkIdentity(api.me().identities.first { it.provider == "telegram" }.id)
        assertEquals(listOf("email"), api.me().identities.map { it.provider })
        assertFailsWith<ApiError.Server> { api.linkOAuth("yandex") }
    }
}
