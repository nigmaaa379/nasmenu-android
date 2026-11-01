package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.DomainError
import ru.nasmenu.core.Field
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.Validation
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.User
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.util.toDb

data class WorkerForm(
    val fullName: String,
    val birthDate: String,
    val phone: String,
    val city: String,
    val inn: String,
    val consent: Boolean,
)

data class EmployerForm(
    val companyName: String,
    val contactName: String,
    val phone: String,
    val city: String,
    val inn: String,
    val consent: Boolean,
)

class UserService(
    private val store: Store,
    private val clock: Clock,
    private val rules: Rules,
    private val notices: NoticeService,
) {
    private val q get() = store.db.usersQueries

    fun get(id: Long): User? = store.read { q.byId(id).executeAsOneOrNull()?.toModel() }

    /** Пользователь, включая обезличенных, — для истории выплат и составов смен. */
    fun getAny(id: Long): User? = store.read { q.byIdAny(id).executeAsOneOrNull()?.toModel() }

    fun require(id: Long): User = get(id) ?: fail("Аккаунт не найден. Зарегистрируйтесь заново.")

    fun accounts(): List<User> = store.read { q.accounts().executeAsList().map { it.toModel() } }

    private fun region(city: String): String =
        Regions.regionOf(city) ?: fail("Сервис работает только в Крыму, ДНР и ЛНР.", Field.CITY)

    private fun ensureNewPhone(phone: String, role: Role) {
        if (q.byPhoneAndRole(phone, role.code).executeAsOneOrNull() != null) {
            fail("Аккаунт с этим номером уже есть на устройстве — переключитесь на него в профиле.", Field.PHONE)
        }
    }

    fun registerWorker(form: WorkerForm, demo: Boolean = false): User = store.write {
        val now = clock.now()
        val name = Validation.cleanName(form.fullName, "ФИО", field = Field.FULL_NAME)
        val born = Validation.parseBirthDate(form.birthDate, now.toLocalDate())
        val phone = Validation.normalizePhone(form.phone)
        val region = region(form.city)
        val inn = Validation.cleanInn(form.inn, personOnly = true)
        if (!form.consent) fail("Нужно согласие на обработку персональных данных.", Field.CONSENT)
        ensureNewPhone(phone, Role.WORKER)
        q.insertWorker(name, phone, region, form.city, inn, born.toString(), now.toDb(), now.toDb(), if (demo) 1 else 0)
        require(store.lastId())
    }

    fun registerEmployer(form: EmployerForm, demo: Boolean = false, verified: Boolean = false): User = store.write {
        val now = clock.now()
        val company = Validation.cleanName(form.companyName, "Название компании", 150, Field.COMPANY_NAME)
        val contact = Validation.cleanName(form.contactName, "Контактное лицо", field = Field.CONTACT_NAME)
        val phone = Validation.normalizePhone(form.phone)
        val region = region(form.city)
        val inn = Validation.cleanInn(form.inn, personOnly = false)
        if (!form.consent) fail("Нужно согласие на обработку персональных данных.", Field.CONSENT)
        ensureNewPhone(phone, Role.EMPLOYER)
        q.insertEmployer(
            contact, phone, region, form.city, inn, company, now.toDb(), now.toDb(),
            if (demo) 1 else 0, if (verified) 1 else 0,
        )
        require(store.lastId())
    }

    /** Отзыв согласия на обработку ПДн: обезличиваем данные, историю смен и выплат сохраняем. */
    fun deleteAccount(id: Long) = store.write {
        require(id)
        val db = store.db
        val active = db.bookingsQueries.countActiveForWorker(id).executeAsOne()
        val openShifts = db.shiftsQueries.countOpenForEmployer(id).executeAsOne()
        if (active > 0 || openShifts > 0) fail("Сначала завершите или отмените активные смены.")
        if (db.payoutsQueries.countPendingForWorker(id).executeAsOne() > 0) {
            fail("У вас есть невыплаченные смены. Удалить аккаунт можно после выплаты.")
        }
        q.anonymize(id)
    }

    fun setCity(id: Long, city: String): User = store.write {
        q.setCity(city, region(city), id)
        require(id)
    }

    fun setNotify(id: Long, enabled: Boolean): User = store.write {
        q.setNotify(if (enabled) 1 else 0, id)
        require(id)
    }

    fun setPayoutBank(id: Long, raw: String): User = store.write {
        val user = require(id)
        if (!user.isWorker) fail("Банк для выплат указывают исполнители.")
        q.setPayoutBank(Validation.cleanBankName(raw), id)
        require(id)
    }

    fun unverifiedEmployers(): List<User> = store.read { q.unverifiedEmployers().executeAsList().map { it.toModel() } }

    /** Поиск по имени, компании, телефону и ИНН без учёта регистра (в том числе кириллицы). */
    fun search(query: String): List<User> {
        val needle = query.trim().lowercase()
        return accounts().asReversed().filter { u ->
            needle.isEmpty() || listOfNotNull(u.fullName, u.companyName, u.phone, u.inn).any { needle in it.lowercase() }
        }.take(100)
    }

    fun verifyEmployer(id: Long): User {
        val user = store.write {
            val user = require(id)
            if (!user.isEmployer) fail("Пользователь не работодатель.")
            if (user.verified) fail("Компания уже проверена.")
            q.setVerified(id)
            require(id)
        }
        notices.send(id, NoticeKind.COMPANY_VERIFIED, "Компания проверена",
            "Теперь можно публиковать смены: «Создать смену».")
        return user
    }

    fun rejectEmployer(id: Long): User {
        val user = store.write {
            val user = require(id)
            if (!user.isEmployer) fail("Пользователь не работодатель.")
            q.setBlocked(1, id)
            require(id)
        }
        notices.send(id, NoticeKind.COMPANY_REJECTED, "Заявка компании отклонена",
            "Свяжитесь с поддержкой, чтобы уточнить причину.")
        return user
    }

    fun setBlocked(id: Long, blocked: Boolean): User {
        val user = store.write {
            require(id)
            q.setBlocked(if (blocked) 1 else 0, id)
            if (!blocked) q.resetStrikes(id)
            require(id)
        }
        if (blocked) {
            notices.send(id, NoticeKind.BLOCKED, "Аккаунт заблокирован", "Напишите в поддержку, чтобы разобраться.")
        } else {
            notices.send(id, NoticeKind.UNBLOCKED, "Аккаунт разблокирован", "Штрафы обнулены — можно снова брать смены.")
        }
        return user
    }

    /** Штраф исполнителю (поздняя отмена, невыход). Блокирует при достижении лимита. */
    internal fun addStrike(id: Long): User = store.write {
        q.addStrike(rules.maxStrikes.toLong(), id)
        getAny(id) ?: throw DomainError("Аккаунт не найден.")
    }

    fun workerIdsForCity(city: String): List<Long> = store.read { q.workerIdsForCity(city).executeAsList() }
}
