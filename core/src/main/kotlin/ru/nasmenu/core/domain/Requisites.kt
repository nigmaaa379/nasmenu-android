package ru.nasmenu.core.domain

import ru.nasmenu.core.model.CompanyMeta
import ru.nasmenu.core.model.CompanyRequisites

/**
 * Проверка реквизитов компании перед отправкой — те же правила, что у сервера.
 * Ключи ошибок — `company.<поле>`, как в ответе сервера, чтобы форма подсвечивала их одинаково.
 */
object Requisites {
    fun check(draft: CompanyRequisites, meta: CompanyMeta = CompanyMeta()): Pair<CompanyRequisites?, Map<String, String>> {
        val issues = linkedMapOf<String, String>()
        val individual = draft.legalForm == "ip"
        if (draft.legalForm !in setOf("ooo", "ip")) issues["company.legal_form"] = "Выберите форму: юрлицо или ИП."
        val inn = Validation.companyInn(draft.inn, individual).collect(issues)
        val kpp = if (individual) "" else Validation.kpp(draft.kpp).collect(issues)
        val ogrn = Validation.ogrn(draft.ogrn, individual).collect(issues)
        val fullName = Validation.text(draft.fullName, "full_name", "Полное наименование").collect(issues)
        val shortName = Validation.text(draft.shortName.ifBlank { draft.fullName }, "short_name", "Краткое наименование",
            maxLength = 150).collect(issues)
        val address = if (individual && draft.legalAddress.isBlank()) "" else
            Validation.text(draft.legalAddress, "legal_address", "Юридический адрес", minLength = 5).collect(issues)
        val signatory = Validation.name(draft.signatoryName, field = "company.signatory_name", label = "ФИО подписанта").collect(issues)
        val position = Validation.text(draft.signatoryPosition.ifBlank { if (individual) "Индивидуальный предприниматель" else "" },
            "signatory_position", "Должность", maxLength = 100).collect(issues)
        val bases = meta.bases(draft.legalForm).map { it.code }
        if (draft.signatoryBasis !in bases) {
            issues["company.signatory_basis"] = "Для юрлица — устав или доверенность, для ИП — запись в ЕГРИП или доверенность."
        }
        val doc = if (draft.signatoryBasis == "power_of_attorney") {
            Validation.text(draft.signatoryDoc, "signatory_doc", "Доверенность", minLength = 3, maxLength = 120).collect(issues)
        } else ""
        val bik = Validation.bik(draft.bik).collect(issues)
        val bank = Validation.text(draft.bankName, "bank_name", "Банк", maxLength = 150).collect(issues)
        val account = bik?.let { Validation.account(draft.account, it).collect(issues) }
        val corr = bik?.let { Validation.corrAccount(draft.corrAccount, it).collect(issues) }
        val email = Validation.email(draft.docEmail, field = "company.doc_email").collect(issues)
        if (issues.isNotEmpty()) return null to issues
        return CompanyRequisites(
            legalForm = draft.legalForm, inn = inn!!, kpp = kpp!!, ogrn = ogrn!!, fullName = fullName!!, shortName = shortName!!,
            legalAddress = address!!, signatoryName = signatory!!, signatoryPosition = position!!,
            signatoryBasis = draft.signatoryBasis, signatoryDoc = doc!!, bik = bik!!, bankName = bank!!, account = account!!,
            corrAccount = corr!!, docEmail = email!!,
        ) to issues
    }

    /** Группы цифр для чтения: счёт `40702 810 9 3800 0012345`, БИК и ИНН — как есть. */
    fun formatAccount(account: String): String =
        if (account.length == 20) "${account.substring(0, 5)} ${account.substring(5, 8)} ${account[8]} ${account.substring(9, 13)} ${account.substring(13)}"
        else account
}
