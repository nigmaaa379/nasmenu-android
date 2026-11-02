package ru.nasmenu.core.domain

import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.MethodStatus
import ru.nasmenu.core.model.MethodType
import ru.nasmenu.core.model.PaymentMethod
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.TransactionStatus
import ru.nasmenu.core.model.Wallet

/** Тексты и правила кошелька — одинаковые в Android и iOS. */
object WalletText {
    const val TOPUP_MAX = 100_000_000

    /** Сумма операции со знаком: «+2 400 ₽», «−5 000 ₽». */
    fun signedMoney(amount: Int): String = (if (amount > 0) "+" else "") + Format.money(amount)

    /** Вторая строка способа (название с банком и номером уже в `title`). */
    fun subtitle(method: PaymentMethod): String = when {
        method.status == MethodStatus.PENDING -> "Ждёт подтверждения карты"
        method.type == MethodType.SBP -> "Перевод по номеру телефона"
        method.purpose == ru.nasmenu.core.model.MethodPurpose.PAYOUT -> "Выплаты на карту"
        else -> "Оплата смен"
    }

    const val NO_PAYOUT_METHOD = "Добавьте номер для СБП или карту — без них выплаты за смены не дойдут."

    /** Подсказка, если выплаты не прошли или выплачивать некуда. */
    fun payoutHint(wallet: Wallet): String? {
        val summary = wallet.summary ?: return null
        val hasActive = wallet.payoutMethods.any { it.isActive }
        return when {
            !hasActive && (summary.pending > 0 || summary.guaranteed > 0) -> NO_PAYOUT_METHOD
            summary.failed > 0 -> "Выплаты не прошли: ${Format.money(summary.failed)}. Проверьте номер и банк или добавьте другой способ — повторим автоматически."
            else -> null
        }
    }

    /** Проверка суммы пополнения: `null` — сумма подходит. */
    fun topupIssue(amount: Int?, min: Int): String? = when {
        amount == null || amount <= 0 -> "Укажите сумму пополнения."
        amount < min -> "Минимальная сумма — ${Format.money(min)}."
        amount > TOPUP_MAX -> "Слишком большая сумма — не больше ${Format.money(TOPUP_MAX)}."
        else -> null
    }

    /** Сумма из поля ввода: цифры без пробелов и «₽». */
    fun parseAmount(text: String): Int? = text.filter(Char::isDigit).takeIf { it.isNotEmpty() && it.length <= 10 }?.toLongOrNull()
        ?.takeIf { it <= Int.MAX_VALUE }?.toInt()

    /** Реквизиты счёта одним текстом — для копирования в банк-клиент. */
    fun invoiceText(topup: Topup): String {
        val r = topup.invoice.recipient ?: return "Счёт ${topup.number} на ${Format.money(topup.amount)}\n${topup.invoice.purpose}"
        return buildList {
            add("Получатель: ${r.name}")
            add("ИНН: ${r.inn}")
            if (r.kpp.isNotBlank()) add("КПП: ${r.kpp}")
            add("Расчётный счёт: ${r.account}")
            add("Банк: ${r.bank}")
            add("БИК: ${r.bik}")
            if (r.corr.isNotBlank()) add("Корр. счёт: ${r.corr}")
            add("Сумма: ${topup.amount} ₽")
            add("Назначение платежа: ${topup.invoice.purpose}")
        }.joinToString("\n")
    }

    const val TOPUP_HOW =
        "Оплатите счёт с расчётного счёта компании — назначение платежа укажите точно как в счёте. " +
            "Деньги зачислятся на баланс, когда поступят (обычно 1 рабочий день)."
}

val TopupStatus.title: String
    get() = when (this) {
        TopupStatus.AWAITING -> "Ждёт оплаты"
        TopupStatus.PAID -> "Зачислено"
        TopupStatus.CANCELLED -> "Отменён"
    }

val TopupStatus.tone: StatusTone
    get() = when (this) {
        TopupStatus.AWAITING -> StatusTone.ACCENT
        TopupStatus.PAID -> StatusTone.POSITIVE
        TopupStatus.CANCELLED -> StatusTone.NEUTRAL
    }

val TransactionStatus.tone: StatusTone
    get() = when (this) {
        TransactionStatus.DONE -> StatusTone.POSITIVE
        TransactionStatus.PENDING, TransactionStatus.HELD -> StatusTone.ACCENT
        TransactionStatus.FAILED -> StatusTone.NEGATIVE
        TransactionStatus.CANCELLED -> StatusTone.NEUTRAL
    }

/** Вариант оплаты смены на экране оплаты. */
data class FundingOption(
    val source: FundingSource,
    val methodId: Int?,
    val title: String,
    val subtitle: String,
    val enabled: Boolean = true,
) {
    val key: String get() = "${source.wire}:${methodId ?: 0}"

    companion object {
        /**
         * Чем можно оплатить смену: страница оплаты всегда, сохранённые карты, баланс (если денег хватает).
         * Без кошелька — только страница оплаты.
         */
        fun of(funding: Funding, wallet: Wallet?): List<FundingOption> = buildList {
            add(FundingOption(FundingSource.CHECKOUT, null, "Картой или СБП", "На странице оплаты платёжного партнёра"))
            if (wallet == null || wallet.isWorker) return@buildList
            wallet.activeCards.sortedByDescending { it.isDefault }.forEach { card ->
                add(FundingOption(FundingSource.CARD, card.id, card.title, "Сохранённая карта" + if (card.isDefault) " · основная" else ""))
            }
            val balance = wallet.balance ?: return@buildList
            if (balance.available > 0 || wallet.canTopup) {
                val enough = balance.available >= funding.total
                add(FundingOption(
                    FundingSource.BALANCE, null, "С баланса компании",
                    if (enough) "Доступно ${Format.money(balance.available)}"
                    else "Доступно ${Format.money(balance.available)} — не хватает ${Format.money(funding.total - balance.available)}",
                    enabled = enough,
                ))
            }
        }

        /** Вариант по умолчанию: основная карта, иначе баланс (если хватает), иначе страница оплаты. */
        fun preferred(options: List<FundingOption>, wallet: Wallet?): FundingOption? {
            val defaultCard = wallet?.activeCards?.firstOrNull { it.isDefault }?.id
            return options.firstOrNull { it.source == FundingSource.CARD && it.methodId == defaultCard && defaultCard != null }
                ?: options.firstOrNull { it.source == FundingSource.BALANCE && it.enabled }
                ?: options.firstOrNull()
        }
    }
}

/** Форма номера для выплат по СБП: телефон и банк из списка участников СБП. */
data class SbpDraft(val phone: String = "", val bank: String = "") {
    /** Ошибки по полям `phone`, `bank`; пусто — можно отправлять. */
    fun issues(): Map<String, String> = buildMap {
        when (val checked = Validation.phone(phone)) {
            is Checked.Bad -> put("phone", checked.issue.message)
            is Checked.Ok -> Unit
        }
        if (bank.isBlank()) put("bank", "Выберите банк, в котором открыт счёт на этот номер.")
    }

    val normalizedPhone: String? get() = Validation.phone(phone).valueOrNull()
}
