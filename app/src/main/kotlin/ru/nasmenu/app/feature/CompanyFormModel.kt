package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.Requisites
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.model.CompanyLookup
import ru.nasmenu.core.model.CompanyMeta
import ru.nasmenu.core.model.CompanyRequisites
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.SignatoryBasis
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/**
 * Реквизиты компании: юрлицо или ИП, автозаполнение по ИНН (ЕГРЮЛ/ЕГРИП) и БИК, подписант договора.
 * Ошибки — по ключам `company.<поле>`, как у сервера. Используется в регистрации и в профиле.
 *
 * @param saved уже сохранённые реквизиты: ИНН тогда менять нельзя.
 */
class CompanyFormModel(
    private val api: SmenaApi,
    val meta: CompanyMeta,
    saved: Company? = null,
    signatoryPrefill: String = "",
) {
    var legalForm by mutableStateOf(saved?.legalForm ?: "ooo")
        private set
    var inn by mutableStateOf(saved?.inn.orEmpty())
    var kpp by mutableStateOf(saved?.kpp.orEmpty())
    var ogrn by mutableStateOf(saved?.ogrn.orEmpty())
    var fullName by mutableStateOf(saved?.fullName.orEmpty())
    var shortName by mutableStateOf(saved?.shortName.orEmpty())
    var legalAddress by mutableStateOf(saved?.legalAddress.orEmpty())
    var signatoryName by mutableStateOf(saved?.signatoryName ?: signatoryPrefill)
    var signatoryPosition by mutableStateOf(saved?.signatoryPosition.orEmpty())
    var signatoryBasis by mutableStateOf(saved?.signatoryBasis ?: "charter")
    var signatoryDoc by mutableStateOf(saved?.signatoryDoc.orEmpty())
    var bik by mutableStateOf(saved?.bik.orEmpty())
    var bankName by mutableStateOf(saved?.bankName.orEmpty())
    var account by mutableStateOf(saved?.account.orEmpty())
    var corrAccount by mutableStateOf(saved?.corrAccount.orEmpty())
    var docEmail by mutableStateOf(saved?.docEmail.orEmpty())

    /** ИНН уже сохранён на сервере — поле только для чтения. */
    val innLocked: Boolean = saved != null

    val issues = mutableStateMapOf<String, String>()
    /** Подсказка автозаполнения: «Заполнили по ЕГРЮЛ», «Справочник недоступен — заполните вручную». */
    var lookupNote: String? by mutableStateOf(null)
        private set
    /** Компания не действует (ликвидирована, в процессе ликвидации) — регистрация на неё не пройдёт. */
    var lookupWarning: String? by mutableStateOf(null)
        private set
    var isLookingUp by mutableStateOf(false)
        private set
    var isLookingUpBank by mutableStateOf(false)
        private set

    private var lookedUpInn: String? = saved?.inn
    private var lookedUpBik: String? = saved?.bik

    val isIndividual: Boolean get() = legalForm == "ip"
    val bases: List<SignatoryBasis> get() = meta.bases(legalForm)
    val needsDoc: Boolean get() = signatoryBasis == "power_of_attorney"

    fun selectForm(form: String) {
        if (form == legalForm || innLocked) return
        legalForm = form
        val codes = bases.map { it.code }
        if (signatoryBasis !in codes) {
            // Обычно подписывает сам руководитель: по уставу у юрлица, по записи в ЕГРИП у ИП.
            val own = if (form == "ip") "egrip" else "charter"
            signatoryBasis = if (own in codes) own else codes.firstOrNull() ?: ""
        }
        if (form == "ip") {
            kpp = ""
            if (signatoryPosition.isBlank()) signatoryPosition = IP_POSITION
        } else if (signatoryPosition == IP_POSITION) {
            signatoryPosition = ""
        }
        issues.keys.filter { it in FORM_FIELDS }.forEach { issues.remove(it) }
    }

    fun selectBasis(code: String) {
        signatoryBasis = code
        clearIssue("signatory_basis")
    }

    fun clearIssue(field: String) {
        issues.remove("company.$field")
    }

    /** ИНН набран целиком и ещё не искали — можно искать в справочнике. */
    val innReadyForLookup: Boolean
        get() {
            val digits = inn.filter { it.isDigit() }
            return meta.lookupEnabled && !innLocked && digits.length == (if (isIndividual) 12 else 10) &&
                digits != lookedUpInn && Validation.isValidInn(digits)
        }

    val bikReadyForLookup: Boolean
        get() {
            val digits = bik.filter { it.isDigit() }
            return meta.lookupEnabled && digits.length == 9 && digits != lookedUpBik
        }

    /** Найти организацию по ИНН и подставить наименование, адрес, КПП, ОГРН и руководителя. */
    suspend fun findByInn() {
        val digits = inn.filter { it.isDigit() }
        if (isLookingUp || !meta.lookupEnabled) return
        lookedUpInn = digits
        isLookingUp = true
        lookupWarning = null
        try {
            val found = attempt({ api.lookupCompany(digits) }) { error -> lookupFailed(error, "inn") }
            if (found != null) apply(found)
        } finally {
            isLookingUp = false
        }
    }

    suspend fun findBank() {
        val digits = bik.filter { it.isDigit() }
        if (isLookingUpBank || !meta.lookupEnabled) return
        lookedUpBik = digits
        isLookingUpBank = true
        try {
            val found = attempt({ api.lookupBank(digits) }) { error -> lookupFailed(error, "bik") } ?: return
            bankName = found.name
            if (found.corrAccount.isNotEmpty()) corrAccount = found.corrAccount
            clearIssue("bik")
            clearIssue("bank_name")
            clearIssue("corr_account")
        } finally {
            isLookingUpBank = false
        }
    }

    private fun lookupFailed(error: Exception, field: String) {
        val api = error as? ApiError
        when {
            api?.status == 422 -> issues["company.$field"] = api.fieldErrors[field] ?: api.userMessage
            api?.status == 503 -> lookupNote = "Автозаполнение сейчас недоступно — заполните реквизиты вручную."
            api?.status == 404 -> lookupNote = if (field == "inn") "Не нашли организацию в ЕГРЮЛ/ЕГРИП — проверьте ИНН или заполните вручную."
                else "Банк с таким БИК не найден — проверьте БИК."
            else -> lookupNote = error.userMessage
        }
    }

    private fun apply(found: CompanyLookup) {
        if (found.legalForm != legalForm) selectForm(found.legalForm)
        if (found.kpp.isNotEmpty()) kpp = found.kpp
        if (found.ogrn.isNotEmpty()) ogrn = found.ogrn
        fullName = found.fullName
        shortName = found.shortName
        if (found.legalAddress.isNotEmpty()) legalAddress = found.legalAddress
        if (found.managerName.isNotEmpty() && (signatoryName.isBlank() || isIndividual)) signatoryName = found.managerName
        if (found.managerPost.isNotEmpty() && signatoryPosition.isBlank()) signatoryPosition = found.managerPost
        listOf("inn", "kpp", "ogrn", "full_name", "short_name", "legal_address", "legal_form").forEach(::clearIssue)
        lookupNote = (if (found.legalForm == "ip") "Заполнили по ЕГРИП" else "Заполнили по ЕГРЮЛ") + " — проверьте и дополните."
        lookupWarning = if (found.active) null else
            "Организация не действует${found.statusTitle.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""} — заключать договоры от её имени нельзя."
    }

    fun draft(): CompanyRequisites = CompanyRequisites(
        legalForm = legalForm, inn = inn, kpp = if (isIndividual) "" else kpp, ogrn = ogrn, fullName = fullName,
        shortName = shortName, legalAddress = legalAddress, signatoryName = signatoryName,
        signatoryPosition = signatoryPosition, signatoryBasis = signatoryBasis,
        signatoryDoc = if (needsDoc) signatoryDoc else "", bik = bik, bankName = bankName, account = account,
        corrAccount = corrAccount, docEmail = docEmail,
    )

    /** Проверить форму; ошибки — в [issues]. */
    fun collect(): CompanyRequisites? {
        val (requisites, found) = Requisites.check(draft(), meta)
        issues.clear()
        issues.putAll(found)
        if (requisites != null && lookupWarning != null) {
            issues["company.inn"] = lookupWarning!!
            return null
        }
        return requisites
    }

    /** Ошибки сервера `company.<поле>` — к полям формы. */
    fun absorb(fields: Map<String, String>) {
        fields.filterKeys { it.startsWith("company.") }.forEach { (k, v) -> issues[k] = v }
    }

    var isSaving by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set

    /** Сохранить реквизиты из профиля (`PUT /me/company`). */
    suspend fun save(): Me? {
        if (isSaving) return null
        errorMessage = null
        val requisites = collect() ?: run {
            errorMessage = "Проверьте отмеченные поля."
            return null
        }
        isSaving = true
        try {
            return attempt({ api.updateCompany(requisites) }) { error ->
                val fields = (error as? ApiError)?.fieldErrors ?: emptyMap()
                absorb(fields)
                errorMessage = if (fields.isEmpty()) error.userMessage else "Проверьте отмеченные поля."
            }
        } finally {
            isSaving = false
        }
    }

    companion object {
        const val IP_POSITION = "Индивидуальный предприниматель"
        private val FORM_FIELDS = setOf("company.inn", "company.kpp", "company.ogrn", "company.signatory_basis", "company.legal_form")
    }
}
