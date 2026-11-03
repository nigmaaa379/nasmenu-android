package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.demo.DemoMeta
import ru.nasmenu.core.demo.DemoStore
import ru.nasmenu.core.domain.Bookability
import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.Requisites
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.CompanyRequisites
import ru.nasmenu.core.model.EmployerRegistration
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.TaxStatus
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.HttpRequest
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompanyTest {
    private val sberAccount = Validation.withAccountKey(DemoStore.DEMO_BIK, "40702810000000012345")

    private fun requisites(inn: String = "7707083893") = CompanyRequisites(
        legalForm = if (inn.length == 12) "ip" else "ooo", inn = inn, kpp = if (inn.length == 12) "" else "770701001",
        ogrn = if (inn.length == 12) "304500116000157" else "1027700132195",
        fullName = "Общество с ограниченной ответственностью «Южный склад»", shortName = "ООО «Южный склад»",
        legalAddress = "295000, г. Симферополь, ул. Киевская, д. 1", signatoryName = "Олег Савченко",
        signatoryPosition = "Генеральный директор", signatoryBasis = if (inn.length == 12) "egrip" else "charter",
        bik = DemoStore.DEMO_BIK, bankName = "ПАО Сбербанк", account = sberAccount, corrAccount = "30101810400000000225",
        docEmail = "docs@example.ru",
    )

    @Test fun accountKeys() {
        assertTrue(Validation.accountKeyOk(DemoStore.DEMO_BIK, sberAccount))
        assertTrue(Validation.accountKeyOk(DemoStore.DEMO_BIK, "30101810400000000225", corr = true))
        val broken = sberAccount.substring(0, 19) + ((sberAccount.last() - '0' + 1) % 10)
        assertFalse(Validation.accountKeyOk(DemoStore.DEMO_BIK, broken))
        assertIs<Checked.Bad>(Validation.account(broken, DemoStore.DEMO_BIK))
        assertIs<Checked.Bad>(Validation.account("30101810400000000225", DemoStore.DEMO_BIK))
        assertIs<Checked.Bad>(Validation.bik("123456789"))
        assertIs<Checked.Bad>(Validation.corrAccount("30101810400000000226", DemoStore.DEMO_BIK))
    }

    @Test fun ogrnAndKpp() {
        assertTrue(Validation.isValidOgrn("1027700132195"))
        assertTrue(Validation.isValidOgrn("304500116000157"))
        assertFalse(Validation.isValidOgrn("1027700132196"))
        assertIs<Checked.Ok<String>>(Validation.kpp("7707 01001"))
        assertIs<Checked.Bad>(Validation.kpp("77070100"))
        assertIs<Checked.Bad>(Validation.companyInn("500100732259", individual = false))
    }

    @Test fun requisitesCheck() {
        val (ok, none) = Requisites.check(requisites(), DemoMeta.meta.company)
        assertNotNull(ok)
        assertTrue(none.isEmpty())
        val (bad, issues) = Requisites.check(
            requisites().copy(inn = "1", kpp = "", ogrn = "1", signatoryBasis = "egrip", account = "1", docEmail = "x"),
            DemoMeta.meta.company,
        )
        assertNull(bad)
        assertEquals(
            setOf("company.inn", "company.kpp", "company.ogrn", "company.signatory_basis", "company.account", "company.doc_email"),
            issues.keys,
        )
        // Доверенность требует реквизитов документа.
        val poa = Requisites.check(requisites().copy(signatoryBasis = "power_of_attorney"), DemoMeta.meta.company).second
        assertEquals(setOf("company.signatory_doc"), poa.keys)
        // ИП: КПП и адрес не нужны, должность подставляется.
        val (ip, ipIssues) = Requisites.check(
            requisites("500100732259").copy(legalAddress = "", signatoryPosition = ""), DemoMeta.meta.company,
        )
        assertTrue(ipIssues.isEmpty(), ipIssues.toString())
        assertEquals("Индивидуальный предприниматель", ip?.signatoryPosition)
        assertEquals("40702 810 ${sberAccount[8]} 0000 0012345", Requisites.formatAccount(sberAccount))
    }

    @Test fun employerRegistersWithRequisites() = runTest {
        val api = DemoApi(signedIn = true)
        val error = assertFailsWith<ApiError> {
            api.registerEmployer(EmployerRegistration(consent = true, phone = "+79787654321", city = "Ялта",
                company = requisites().copy(bik = "1")))
        }
        assertEquals(setOf("company.bik"), error.fieldErrors.keys)
        val me = api.registerEmployer(EmployerRegistration(consent = true, phone = "+79787654321", city = "Ялта",
            company = requisites()))
        val company = assertNotNull(me.profile?.company)
        assertEquals("ООО «Южный склад»", me.profile?.companyName)
        assertEquals("Олег Савченко", me.profile?.fullName)
        assertTrue(company.fromRegistry)
        assertEquals("Устав", company.signatoryBasisTitle)
        assertEquals(company, api.company())
        // ИНН после сохранения не меняется, остальное — да.
        val locked = assertFailsWith<ApiError> { api.updateCompany(requisites("7728168971")) }
        assertEquals(setOf("company.inn"), locked.fieldErrors.keys)
        val updated = api.updateCompany(requisites().copy(shortName = "ООО «Склад»"))
        assertEquals("ООО «Склад»", updated.profile?.companyName)
    }

    @Test fun lookups() = runTest {
        val api = DemoApi(signedIn = true)
        val company = api.lookupCompany("7707083893")
        assertEquals("ooo", company.legalForm)
        assertIs<Checked.Ok<String>>(Validation.kpp(company.kpp))
        assertTrue(Validation.isValidOgrn(company.ogrn))
        assertFalse(api.lookupCompany("7728168971").active)
        assertEquals("ip", api.lookupCompany("500100732259").legalForm)
        val invalid = assertFailsWith<ApiError> { api.lookupCompany("7707083894") }
        assertEquals(422, invalid.status)
        assertEquals(setOf("inn"), invalid.fieldErrors.keys)
        assertEquals("ПАО Сбербанк", api.lookupBank("044525225").name)
        val other = api.lookupBank("044030653")
        assertIs<Checked.Ok<String>>(Validation.corrAccount(other.corrAccount, "044030653"))
    }

    @Test fun workerWithoutSelfEmploymentCannotBook() = runTest {
        val api = DemoApi(signedIn = true).apply { npdRegistered = false }
        val me = api.registerWorker(WorkerRegistration(consent = true, fullName = "Анна Смирнова",
            birthDate = "2000-04-12", phone = "+79781234567", city = "Симферополь", inn = "500100732259"))
        val tax = assertNotNull(me.profile?.tax)
        assertEquals(TaxStatus.NOT_REGISTERED, tax.status)
        assertFalse(me.profile!!.canBook)
        val mine = api.myBookings(BookingScope.ACTIVE, 50)
        val shift = api.shifts(null, null, 50, 0).items.first { it.freeSlots > 0 && Bookability.conflict(it, mine) == null }
        val bookability = Bookability.of(shift, null, Role.WORKER, DemoMeta.meta.rules, Instant.now(), tax = tax)
        assertIs<Bookability.TaxRequired>(bookability)
        val refused = assertFailsWith<ApiError> { api.book(shift.id) }
        assertEquals("tax_status_required", refused.code)
        // Оформил самозанятость в «Мой налог» и проверил снова.
        api.npdRegistered = true
        val checked = api.checkTaxStatus("500100732259")
        assertTrue(checked.profile!!.canBook)
        api.book(shift.id)
        assertFailsWith<ApiError> { api.checkTaxStatus("500100732259") }
    }

    @Test fun adminSeesRequisitesAndNeedsThemToVerify() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        val pending = api.pendingEmployers()
        assertTrue(pending.all { it.company != null })
        assertEquals("manual", pending.first { it.id == 61L }.company?.source)
        assertTrue(api.verifyEmployer(60).verified)
    }

    @Test fun oldServerProfileDecodes() {
        val json = """{"role":"worker","full_name":"А","display_name":"А","phone":"+79781234567","region":"Крым","city":"Ялта",
            "inn_masked":"••••","rating":null,"rating_count":0}"""
        val profile = SmenaJson.json.decodeFromString(Profile.serializer(), json)
        assertNull(profile.tax)
        assertTrue(profile.canBook)
        val withTax = SmenaJson.json.decodeFromString(Profile.serializer(), json.dropLast(1) +
            ""","tax":{"status":"not_registered","can_book":false,"message":"Нет статуса","my_tax_url":"https://npd.nalog.ru/app/"}}""")
        assertFalse(withTax.canBook)
        assertEquals(TaxStatus.NOT_REGISTERED, withTax.tax?.status)
    }

    @Test fun clientSendsNestedSnakeCaseCompany() = runTest {
        val sample = DemoApi(registeredAs = Role.EMPLOYER).me()
        val sent = mutableListOf<HttpRequest>()
        val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)
        val api = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = HttpTransport { request ->
            sent += request
            val data = when {
                "/lookup/bank" in request.url -> """{"bik":"044525225","name":"ПАО Сбербанк","corr_account":"30101810400000000225"}"""
                else -> SmenaJson.json.encodeToString(Me.serializer(), sample)
            }
            HttpResponse(200, """{"data":$data}""".toByteArray())
        })
        val me = api.registerEmployer(EmployerRegistration(consent = true, phone = "+79787654321", city = "Ялта", company = requisites()))
        assertEquals(sample.profile?.company?.requisites(), me.profile?.company?.requisites())
        val body = Json.parseToJsonElement(sent.last().body!!.decodeToString()).jsonObject
        assertEquals("employer", body["role"]?.jsonPrimitive?.content)
        val company = body["company"]!!.jsonObject
        assertEquals("charter", company["signatory_basis"]?.jsonPrimitive?.content)
        assertEquals(sberAccount, company["account"]?.jsonPrimitive?.content)
        assertEquals("30101810400000000225", api.lookupBank("044525225").corrAccount)
        assertTrue(sent.last().url.endsWith("/api/v1/lookup/bank?bik=044525225"), sent.last().url)
        api.checkTaxStatus()
        assertTrue(sent.last().url.endsWith("/api/v1/me/tax-check"))
        assertEquals("POST", sent.last().method)
    }
}
