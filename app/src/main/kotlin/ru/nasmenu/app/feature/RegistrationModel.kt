package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.EmployerRegistration
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Prefill
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant
import java.time.LocalDate

/** Регистрация исполнителя (самозанятый или ИП) или компании с реквизитами. Ошибки сервера по полям — там же, где локальные. */
class RegistrationModel(
    private val api: SmenaApi,
    val meta: Meta,
    private val now: () -> Instant = Instant::now,
    /** Имя, телефон и дата рождения от Яндекс ID, VK ID или Apple — подставляются, их можно поправить. */
    prefill: Prefill? = null,
) {
    var role by mutableStateOf(Role.WORKER)
    var fullName by mutableStateOf(prefill?.fullName?.trim().orEmpty())
    var birthDate: Instant by mutableStateOf(
        prefilledBirthDate(prefill?.birthDate) ?: MoscowTime.zoned(now()).minusYears(25).toInstant(),
    )
    var phone by mutableStateOf(prefill?.phone?.let { Validation.phone(it).valueOrNull()?.let(Format::phone) }.orEmpty())
    var city by mutableStateOf(meta.cities.firstOrNull()?.name ?: "")
    var inn by mutableStateOf("")
    /** Контактное лицо компании; пусто — подписант договора. */
    var contactName by mutableStateOf(prefill?.fullName?.trim().orEmpty())
    /** Реквизиты компании — для договоров и актов. */
    val company = CompanyFormModel(api, meta.company, signatoryPrefill = prefill?.fullName?.trim().orEmpty())
    var consent by mutableStateOf(false)

    val issues = mutableStateMapOf<String, String>()
    var isSubmitting by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set

    /** Дата `ГГГГ-ММ-ДД` от провайдера — полдень по Москве, чтобы день не сдвинулся; вне 18–100 лет не подставляется. */
    private fun prefilledBirthDate(raw: String?): Instant? {
        val date = raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val instant = MoscowTime.date(date.year, date.monthValue, date.dayOfMonth, 12)
        return instant.takeIf { it <= latestBirthDate && it >= earliestBirthDate }
    }

    /** Самая поздняя допустимая дата рождения (18 лет) — граница выбора даты. */
    val latestBirthDate: Instant get() = MoscowTime.zoned(now()).minusYears(18).toInstant()
    val earliestBirthDate: Instant get() = MoscowTime.zoned(now()).minusYears(100).toInstant()

    fun clearIssue(field: String) {
        issues.remove(field)
        errorMessage = null
    }

    fun validate(): Boolean {
        issues.clear()
        makeRequest()
        return issues.isEmpty() && (role == Role.WORKER || company.issues.isEmpty())
    }

    private sealed interface Request {
        data class Worker(val r: WorkerRegistration) : Request
        data class Employer(val r: EmployerRegistration) : Request
    }

    private fun makeRequest(): Request? {
        val found = linkedMapOf<String, String>()
        if (!consent) found["consent"] = "Нужно согласие на обработку персональных данных."
        if (meta.city(city) == null) found["city"] = "Выберите город из списка."
        val phoneValue = Validation.phone(phone).collect(found)
        val request: Request? = when (role) {
            Role.WORKER -> {
                val name = Validation.name(fullName, field = "full_name", label = "ФИО").collect(found)
                val birth = Validation.birthDate(birthDate, now()).collect(found)
                val innValue = Validation.inn(inn, personOnly = true).collect(found)
                if (name != null && birth != null && phoneValue != null && innValue != null && found.isEmpty()) {
                    Request.Worker(WorkerRegistration(consent = consent, fullName = name, birthDate = birth,
                        phone = phoneValue, city = city, inn = innValue))
                } else null
            }
            Role.EMPLOYER -> {
                val requisites = company.collect()
                val contact = if (contactName.isBlank()) "" else
                    Validation.name(contactName, field = "contact_name", label = "Контактное лицо").collect(found)
                if (requisites != null && contact != null && phoneValue != null && found.isEmpty()) {
                    Request.Employer(EmployerRegistration(consent = consent, contactName = contact,
                        phone = phoneValue, city = city, company = requisites))
                } else null
            }
        }
        issues.clear()
        issues.putAll(found)
        return request
    }

    /** Отправляет регистрацию. Возвращает обновлённого пользователя или `null` при ошибке. */
    suspend fun submit(): Me? {
        if (isSubmitting) return null
        errorMessage = null
        val request = makeRequest() ?: run {
            if (issues.isEmpty() && company.issues.isNotEmpty()) errorMessage = "Проверьте отмеченные поля реквизитов."
            return null
        }
        isSubmitting = true
        try {
            return attempt({
                when (request) {
                    is Request.Worker -> api.registerWorker(request.r)
                    is Request.Employer -> api.registerEmployer(request.r)
                }
            }) { error ->
                val fields = (error as? ApiError)?.fieldErrors ?: emptyMap()
                fields.filterKeys { !it.startsWith("company.") }.forEach { (k, v) -> issues.putIfAbsent(k, v) }
                company.absorb(fields)
                errorMessage = if (fields.isEmpty()) error.userMessage else "Проверьте отмеченные поля."
            }
        } finally {
            isSubmitting = false
        }
    }
}
