package ru.nasmenu.app

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.CompanyFormModel
import ru.nasmenu.app.feature.OtpModel
import ru.nasmenu.app.feature.RegistrationModel
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.demo.DemoMeta
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.model.Prefill
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.net.HttpRequest
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.SmenaJson
import ru.nasmenu.core.model.Meta

/** Вход по коду, через Яндекс ID / VK ID и автозаполнение анкеты — без интерфейса. */
class SignInTest {
    private val now = MoscowTime.date(2026, 6, 2, 9, 30)
    private val base = "https://api.example.ru/api/v1"
    private val loginId = "login_id_0000000000000001"

    private fun data(obj: JsonObject, status: Int = 200) =
        HttpResponse(status, buildJsonObject { put("data", obj) }.toString().toByteArray())

    private val meta = SmenaJson.json.encodeToJsonElement(Meta.serializer(), DemoMeta.meta).jsonObject

    /** Сервер: Яндекс ID → вход (новый аккаунт без анкеты). */
    private fun server(requests: MutableList<HttpRequest>) = HttpTransport { request ->
        requests += request
        when (request.url) {
            "$base/meta" -> data(meta)
            "$base/auth/oauth/yandex" -> data(buildJsonObject {
                put("id", loginId); put("secret", "s3cret"); put("expires_at", "2026-06-02T09:40:00+03:00")
                put("authorize_url", "https://oauth.yandex.ru/authorize?client_id=1&state=$loginId"); put("callback_scheme", "nasmenu")
            }, 201)
            "$base/auth/logins/$loginId/session" -> data(buildJsonObject {
                put("access_token", "a1"); put("expires_at", "2026-06-02T10:30:00+03:00"); put("refresh_token", "r1")
                put("refresh_expires_at", "2026-08-01T09:30:00+03:00"); put("user_id", 4_503_599_627_370_497); put("method", "yandex")
            }, 201)
            "$base/me" -> data(buildJsonObject {
                put("user_id", 4_503_599_627_370_497); put("registered", false); put("is_admin", false)
                put("prefill", buildJsonObject { put("full_name", "Смирнова Анна Сергеевна") })
            })
            else -> HttpResponse(404, """{"error":{"code":"not_found","message":"нет"}}""".toByteArray())
        }
    }

    private fun app(requests: MutableList<HttpRequest>): AppModel {
        val client = SmenaClient("https://api.example.ru", MemoryTokenStore(), transport = server(requests), now = { now })
        return AppModel(client, now = { now }, makeDemoApi = { DemoApi() })
    }

    @Test fun oauthRoundTripSignsIn() = runBlocking {
        val requests = mutableListOf<HttpRequest>()
        val app = app(requests)
        app.start()
        assertEquals(AppModel.Phase.SignedOut, app.phase)
        assertTrue(AuthMethod.YANDEX in app.authMethods)
        val url = app.beginOAuth(AuthMethod.YANDEX)!!
        assertTrue(url.startsWith("https://oauth.yandex.ru/"))
        // Чужой возврат не трогает ожидающий вход.
        app.handleAuthRedirect("nasmenu://auth?login=someone_elses_login_00&code=x")
        assertNotNull(app.pendingOAuth)
        app.handleAuthRedirect("nasmenu://auth?login=$loginId&code=done_code")
        assertNull(app.pendingOAuth)
        assertEquals(AppModel.Phase.Registration, app.phase)
        val exchange = requests.first { it.url.endsWith("/session") }
        val body = Json.parseToJsonElement(String(exchange.body!!)).jsonObject
        assertEquals("s3cret", body["secret"]!!.jsonPrimitive.content)
        assertEquals("done_code", body["code"]!!.jsonPrimitive.content)
        assertEquals("Смирнова Анна Сергеевна", app.me?.prefill?.fullName)
    }

    @Test fun cancelledOAuthShowsNotice() = runBlocking {
        val app = app(mutableListOf())
        app.start()
        app.beginOAuth(AuthMethod.YANDEX)
        app.handleAuthRedirect("nasmenu://auth?login=$loginId&error=cancelled")
        assertNull(app.pendingOAuth)
        assertEquals(AppModel.Phase.SignedOut, app.phase)
        assertTrue(app.notice!!.text.contains("отменён"))
    }

    @Test fun otpFlow() = runBlocking {
        var clock = now
        val model = OtpModel(DemoApi(clock = { clock }), OtpChannel.EMAIL, now = { clock })
        model.destination = "не почта"
        assertTrue(!model.send())
        assertNotNull(model.error)
        model.destination = "Anna@Yandex.ru"
        assertTrue(model.send())
        assertEquals(30L, model.secondsUntilResend())
        assertTrue(!model.resend())
        model.updateCode("12a3")
        assertEquals("123", model.code)
        assertNull(model.verify())
        assertEquals("Введите код из 6 цифр.", model.error)
        model.updateCode("123456")
        assertEquals(OtpModel.Outcome.SignedIn, model.verify())
        clock = clock.plusSeconds(31)
        assertEquals(0L, model.secondsUntilResend())
    }

    @Test fun registrationPrefill() {
        val prefill = Prefill(fullName = " Смирнова Анна ", phone = "89781234567", birthDate = "2000-04-12")
        val model = RegistrationModel(DemoApi(), DemoMeta.meta, { now }, prefill)
        assertEquals("Смирнова Анна", model.fullName)
        assertEquals("Смирнова Анна", model.contactName)
        assertEquals("+7 978 123-45-67", model.phone)
        assertEquals(2000, MoscowTime.zoned(model.birthDate).year)
        assertEquals(12, MoscowTime.zoned(model.birthDate).dayOfMonth)
        // Несовершеннолетнему дату не подставляем.
        val young = RegistrationModel(DemoApi(), DemoMeta.meta, { now }, Prefill(birthDate = "2015-01-01"))
        assertEquals(2001, MoscowTime.zoned(young.birthDate).year)
    }

    @Test fun companyFormLooksUpInnAndBik() = runBlocking {
        val form = CompanyFormModel(DemoApi(signedIn = true), DemoMeta.meta.company)
        form.inn = "7707083893"
        assertTrue(form.innReadyForLookup)
        form.findByInn()
        assertEquals("770701001", form.kpp)
        assertTrue(form.fullName.startsWith("Общество"))
        assertEquals("Петров Пётр Петрович", form.signatoryName)
        assertTrue(!form.innReadyForLookup)
        form.bik = "044525225"
        form.findBank()
        assertEquals("ПАО Сбербанк", form.bankName)
        assertEquals("30101810400000000225", form.corrAccount)
        // ИП: основание «Запись в ЕГРИП», КПП не нужен.
        form.selectForm("ip")
        assertEquals("egrip", form.signatoryBasis)
        assertEquals("", form.kpp)
        form.inn = "7728168971"
        form.selectForm("ooo")
        form.findByInn()
        assertNotNull(form.lookupWarning)
    }

    @Test fun employerRegistrationSendsRequisites() = runBlocking {
        val model = RegistrationModel(DemoApi(signedIn = true), DemoMeta.meta, { now })
        model.role = Role.EMPLOYER
        model.consent = true
        model.phone = "+79787654321"
        assertNull(model.submit())
        assertTrue(model.company.issues.containsKey("company.inn"))
        val form = model.company
        form.inn = "7707083893"
        form.findByInn()
        form.bik = "044525225"
        form.findBank()
        form.account = Validation.withAccountKey("044525225", "40702810000000012345")
        form.docEmail = "docs@example.ru"
        val me = model.submit()
        assertNotNull(me)
        assertEquals("7707083893", me!!.profile?.company?.inn)
        assertEquals("Петров Пётр Петрович", me.profile?.fullName)
    }
}
