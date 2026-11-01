package ru.nasmenu.core

import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.EmployerForm
import ru.nasmenu.core.service.WorkerForm
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserServiceTest {
    private val env = TestEnv()
    private val users = env.app.users
    private val inn12 = DemoSeeder.demoInn12(1)
    private val inn10 = DemoSeeder.demoInn10(1)

    private fun form(
        name: String = "  Иван   Петров ", birth: String = "05.03.2001", phone: String = "8 (978) 123-45-67",
        city: String = "Мариуполь", inn: String = inn12, consent: Boolean = true,
    ) = WorkerForm(name, birth, phone, city, inn, consent)

    @Test
    fun `регистрация исполнителя нормализует данные`() {
        val u = users.registerWorker(form())
        assertEquals(Role.WORKER, u.role)
        assertEquals("Иван Петров", u.fullName)
        assertEquals("+79781234567", u.phone)
        assertEquals("ДНР", u.region)
        assertEquals("Мариуполь", u.city)
        assertEquals(LocalDate.of(2001, 3, 5), u.birthDate)
        assertTrue(u.notifyNew)
        assertFalse(u.blocked)
        assertNull(u.rating)
        assertEquals(listOf(u.id), users.accounts().map { it.id })
    }

    @Test
    fun `исполнитель — 18+, город сервиса, ИНН из 12 цифр, согласие`() {
        assertEquals(Field.BIRTH_DATE, assertDomain("с 18 лет") { users.registerWorker(form(birth = "11.07.2008")) }.field)
        assertEquals(Field.CITY, assertDomain("Крыму, ДНР и ЛНР") { users.registerWorker(form(city = "Москва")) }.field)
        assertEquals(Field.INN, assertDomain("12 цифр") { users.registerWorker(form(inn = inn10)) }.field)
        assertEquals(Field.CONSENT, assertDomain("согласие") { users.registerWorker(form(consent = false)) }.field)
        assertEquals(Field.FULL_NAME, assertDomain("ФИО") { users.registerWorker(form(name = "Я")) }.field)
        assertTrue(users.accounts().isEmpty(), "ни одна ошибочная форма не должна создать аккаунт")
    }

    @Test
    fun `один номер — один аккаунт каждой роли`() {
        users.registerWorker(form())
        assertDomain("уже есть") { users.registerWorker(form(phone = "+79781234567")) }
        // Тот же человек может зарегистрировать компанию.
        val e = users.registerEmployer(EmployerForm("ИП Петров", "Иван Петров", "+79781234567", "Ялта", inn12, true))
        assertEquals(Role.EMPLOYER, e.role)
        assertEquals("ИП Петров", e.displayName)
    }

    @Test
    fun `компания проходит проверку администратором`() {
        val e = users.registerEmployer(EmployerForm("ООО «Ромашка»", "Ольга", "+79591112233", "Луганск", inn10, true))
        assertFalse(e.verified)
        assertEquals(listOf(e.id), users.unverifiedEmployers().map { it.id })
        val v = users.verifyEmployer(e.id)
        assertTrue(v.verified)
        assertTrue(users.unverifiedEmployers().isEmpty())
        assertEquals(NoticeKind.COMPANY_VERIFIED, env.app.notices.forUser(e.id).single().kind)
        assertDomain("уже проверена") { users.verifyEmployer(e.id) }
    }

    @Test
    fun `отклонение компании блокирует её`() {
        val e = users.registerEmployer(EmployerForm("ООО Тест", "Ольга", "+79591112233", "Луганск", inn10, true))
        val r = users.rejectEmployer(e.id)
        assertTrue(r.blocked)
        assertTrue(users.unverifiedEmployers().isEmpty())
        assertEquals(NoticeKind.COMPANY_REJECTED, env.app.notices.forUser(e.id).single().kind)
        val w = env.worker()
        assertDomain("не работодатель") { users.verifyEmployer(w.id) }
    }

    @Test
    fun `штрафы блокируют на третьем, разблокировка обнуляет`() {
        val w = env.worker()
        assertEquals(1, users.addStrike(w.id).strikes)
        assertFalse(users.addStrike(w.id).blocked)
        val third = users.addStrike(w.id)
        assertEquals(3, third.strikes)
        assertTrue(third.blocked)
        val unblocked = users.setBlocked(w.id, false)
        assertFalse(unblocked.blocked)
        assertEquals(0, unblocked.strikes)
        assertEquals(NoticeKind.UNBLOCKED, env.app.notices.forUser(w.id).first().kind)
    }

    @Test
    fun `город, уведомления и банк`() {
        val w = env.worker()
        val moved = users.setCity(w.id, "Керчь")
        assertEquals("Керчь" to "Крым", moved.city to moved.region)
        assertDomain("Крыму") { users.setCity(w.id, "Киев") }
        assertFalse(users.setNotify(w.id, false).notifyNew)
        assertEquals("РНКБ", users.setPayoutBank(w.id, "  РНКБ ").payoutBank)
        assertDomain("номер карты") { users.setPayoutBank(w.id, "2202 2000 0000 0000") }
        val e = env.employer()
        assertDomain("исполнители") { users.setPayoutBank(e.id, "Сбер") }
    }

    @Test
    fun `рассылка только подписанным исполнителям города`() {
        val a = env.worker("Ялта")
        val b = env.worker("Ялта")
        env.worker("Донецк")
        users.setNotify(b.id, false)
        env.employer("Ялта")
        assertEquals(listOf(a.id), users.workerIdsForCity("Ялта"))
    }

    @Test
    fun `поиск без учёта регистра кириллицы и без спецсимволов LIKE`() {
        env.worker(name = "Анна Ковалёва")
        env.worker(name = "Пётр 100% Иванов")
        assertEquals(1, users.search("ковал").size)
        assertEquals(1, users.search("КОВАЛ").size)
        assertEquals(1, users.search("100%").size)
        assertEquals(0, users.search("_").size)
        assertEquals(2, users.search("").size)
    }

    @Test
    fun `удаление аккаунта обезличивает и сохраняет историю`() {
        val w = env.worker()
        users.setPayoutBank(w.id, "Сбер")
        users.deleteAccount(w.id)
        assertNull(users.get(w.id))
        val archived = assertNotNull(users.getAny(w.id))
        assertEquals("Удалённый пользователь", archived.fullName)
        assertEquals("", archived.phone)
        assertEquals("", archived.inn)
        assertNull(archived.payoutBank)
        assertNull(archived.birthDate)
        assertTrue(archived.deleted)
        assertTrue(users.accounts().isEmpty())
        // Номер освобождается для новой регистрации.
        env.app.users.registerWorker(form(phone = w.phone))
    }

    @Test
    fun `нельзя удалить аккаунт с активной сменой`() {
        val e = env.employer()
        env.shift(e)
        assertDomain("активные смены") { users.deleteAccount(e.id) }
    }
}
