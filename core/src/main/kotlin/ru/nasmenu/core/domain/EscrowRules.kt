package ru.nasmenu.core.domain

import ru.nasmenu.core.model.BookingEscrow
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeParty
import ru.nasmenu.core.model.DisputeResolution
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.EscrowRules
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.Shift
import java.time.Instant

/** Тексты и правила безопасной сделки — общие для экранов исполнителя, работодателя и администратора. */
object EscrowText {
    const val GUARANTEED = "Оплата гарантирована"
    const val GUARANTEED_HINT = "Работодатель уже внёс оплату — деньги ждут у платёжного партнёра и придут вам по СБП после смены."
    const val NO_BANK_HINT = "Укажите банк в профиле — выплата по СБП уйдёт автоматически."

    fun funding(funding: Funding): String = when (funding.status) {
        FundingStatus.UNFUNDED -> "Не оплачена — исполнители увидят смену после оплаты"
        FundingStatus.PENDING -> "Ожидаем оплату"
        FundingStatus.FUNDED -> "Оплачена · ${Format.money(funding.total)} на безопасной сделке"
        FundingStatus.SETTLED -> funding.refundedAmount?.takeIf { it > 0 }
            ?.let { "Расчёт завершён · возврат ${Format.money(it)}" } ?: "Расчёт завершён"
    }

    fun payButton(funding: Funding): String = "Оплатить ${Format.money(funding.total)}"

    /** Пояснение к оплате смены: сколько и за что. */
    fun fundingBreakdown(funding: Funding, shift: Shift): String {
        val base = "${Format.money(shift.pay)} × ${Format.count(shift.slots, "место", "места", "мест")} = ${Format.money(funding.amount)}"
        return when {
            funding.fee <= 0 -> base
            funding.breakdown != null -> "$base + услуги сервиса ${Format.money(funding.fee)}"
            else -> "$base + комиссия сервиса ${Format.money(funding.fee)}"
        }
    }
}

val FundingStatus.title: String
    get() = when (this) {
        FundingStatus.UNFUNDED -> "Не оплачена"
        FundingStatus.PENDING -> "Ждём оплату"
        FundingStatus.FUNDED -> "Оплачена"
        FundingStatus.SETTLED -> "Расчёт завершён"
    }

val FundingStatus.tone: StatusTone
    get() = when (this) {
        FundingStatus.UNFUNDED -> StatusTone.NEGATIVE
        FundingStatus.PENDING -> StatusTone.ACCENT
        FundingStatus.FUNDED -> StatusTone.POSITIVE
        FundingStatus.SETTLED -> StatusTone.NEUTRAL
    }

val EscrowStatus.title: String
    get() = when (this) {
        EscrowStatus.HELD -> "Оплата гарантирована"
        EscrowStatus.DISPUTED -> "Оплата заморожена спором"
        EscrowStatus.RELEASED -> "Оплата начислена"
        EscrowStatus.PAID -> "Оплата выплачена"
        EscrowStatus.REFUNDED -> "Оплата возвращена работодателю"
        EscrowStatus.RETURNED -> "Оплата вернётся работодателю"
    }

val EscrowStatus.tone: StatusTone
    get() = when (this) {
        EscrowStatus.HELD, EscrowStatus.RELEASED -> StatusTone.ACCENT
        EscrowStatus.PAID -> StatusTone.POSITIVE
        EscrowStatus.DISPUTED -> StatusTone.NEGATIVE
        EscrowStatus.REFUNDED, EscrowStatus.RETURNED -> StatusTone.NEUTRAL
    }

/** Подробности о деньгах по записи для исполнителя. */
fun BookingEscrow.workerHint(now: Instant): String? = when (status) {
    EscrowStatus.HELD -> releaseAt?.takeIf { it > now }
        ?.let { "Деньги зарезервированы. Если работодатель не подтвердит смену, оплата придёт автоматически ${Format.dateTime(it)}." }
        ?: "Деньги зарезервированы и придут после подтверждения смены."
    EscrowStatus.DISPUTED -> "Деньги ждут решения поддержки — обычно это занимает до 3 рабочих дней."
    EscrowStatus.RELEASED -> payoutError?.let { "Выплата не прошла: $it." } ?: "Выплата по СБП в пути."
    EscrowStatus.PAID -> "${Format.money(amount)} отправлены вам по СБП."
    EscrowStatus.REFUNDED -> "По решению поддержки оплата возвращена работодателю."
    EscrowStatus.RETURNED -> null
}

/** Подробности о деньгах по записи для работодателя. */
fun BookingEscrow.employerHint(now: Instant): String? = when (status) {
    EscrowStatus.HELD -> releaseAt?.takeIf { it > now }
        ?.let { "Без подтверждения оплата уйдёт исполнителю автоматически ${Format.dateTime(it)}." }
    EscrowStatus.DISPUTED -> "Оплата заморожена до решения поддержки."
    EscrowStatus.RELEASED -> payoutError?.let { "Выплата задерживается: $it." } ?: "Выплата исполнителю в пути."
    EscrowStatus.PAID -> "${Format.money(amount)} выплачены исполнителю."
    EscrowStatus.REFUNDED -> "Оплата вернётся вам."
    EscrowStatus.RETURNED -> "Доля вернётся вам после расчёта по смене."
}

/** Строка о споре для карточек. */
fun Dispute.summary(pay: Int? = null): String = when (status) {
    DisputeStatus.OPEN -> "Спор открыт: $reasonTitle"
    DisputeStatus.RESOLVED -> when (resolution) {
        DisputeResolution.WORKER -> "Спор решён в пользу исполнителя"
        DisputeResolution.EMPLOYER -> "Спор решён в пользу работодателя"
        DisputeResolution.SPLIT, null -> workerAmount?.let { amount ->
            "Спор решён: исполнителю ${Format.money(amount)}" + (pay?.let { " из ${Format.money(it)}" } ?: "")
        } ?: "Спор решён"
    }
}

val DisputeParty.title: String
    get() = when (this) {
        DisputeParty.WORKER -> "Исполнитель"
        DisputeParty.EMPLOYER -> "Работодатель"
    }

/** Черновик спора: причина из списка + комментарий нужной длины. */
data class DisputeDraft(val reason: String? = null, val comment: String = "") {
    fun issue(rules: EscrowRules): String? {
        val length = comment.trim().length
        return when {
            reason == null -> "Выберите причину."
            length < rules.commentMin -> "Опишите ситуацию подробнее — минимум ${Format.count(rules.commentMin, "символ", "символа", "символов")}."
            length > rules.commentMax -> "Слишком длинный комментарий — до ${rules.commentMax} символов."
            else -> null
        }
    }
}

/** Решение спора администратором: сколько получит исполнитель. */
sealed interface DisputeVerdict {
    data object ToWorker : DisputeVerdict
    data object ToEmployer : DisputeVerdict
    data class Split(val workerAmount: Int) : DisputeVerdict

    fun workerAmount(pay: Int): Int = when (this) {
        ToWorker -> pay
        ToEmployer -> 0
        is Split -> workerAmount
    }

    companion object {
        /** Сумма из поля ввода: `null` — если не число или вне 0…pay. */
        fun parseAmount(text: String, pay: Int): Int? = text.filter(Char::isDigit).toIntOrNull()?.takeIf { it in 0..pay }
    }
}
