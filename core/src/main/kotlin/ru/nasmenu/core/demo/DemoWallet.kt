package ru.nasmenu.core.demo

import ru.nasmenu.core.domain.SbpDraft
import ru.nasmenu.core.domain.WalletText
import ru.nasmenu.core.model.CardLink
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.net.FieldError
import ru.nasmenu.core.model.Invoice
import ru.nasmenu.core.model.InvoicePayer
import ru.nasmenu.core.model.InvoiceRecipient
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.MethodPurpose
import ru.nasmenu.core.model.MethodType
import ru.nasmenu.core.model.PaymentMethod
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.TransactionKind
import ru.nasmenu.core.model.TransactionStatus
import ru.nasmenu.core.model.WalletTransaction
import ru.nasmenu.core.net.ApiError
import java.time.Instant
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.EmployerBalance
import ru.nasmenu.core.model.EscrowRules
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletRole
import ru.nasmenu.core.model.WorkerSummary
import java.time.temporal.ChronoUnit

/**
 * Кошелёк демо-пользователя: карты, номера СБП, счета на пополнение, баланс компании.
 * Те же правила, что у сервера; вызывается из [DemoApi] под его блокировкой.
 */
internal class DemoWallet(private val meta: Meta, private val makeId: () -> Int, private val clock: () -> Instant) {
    val methods = linkedMapOf<Int, PaymentMethod>()
    val topups = linkedMapOf<Int, Topup>()
    var balanceAvailable = 0
        private set
    /** Списания и зачисления баланса. */
    val balanceLedger = mutableListOf<WalletTransaction>()

    fun methodsOf(purpose: MethodPurpose): List<PaymentMethod> = methods.values.filter { it.purpose == purpose }
    fun hasActive(purpose: MethodPurpose): Boolean = methods.values.any { it.purpose == purpose && it.isActive }
    fun defaultTitle(purpose: MethodPurpose): String? = methods.values.firstOrNull { it.purpose == purpose && it.isDefault }?.title

    /** Стартовый кошелёк компании в демо: основная карта и оплаченный счёт на 30 000 ₽. */
    fun seedEmployer(now: Instant, company: Company?) {
        val card = PaymentMethod(
            id = makeId(), purpose = MethodPurpose.PAYMENT, type = MethodType.CARD, title = "Мир •• 4242",
            cardLast4 = "4242", cardType = "Мир", isDefault = true, createdAt = now.minusSeconds(20 * 86_400L),
        )
        methods[card.id] = card
        val created = makeTopup(30_000, now.minusSeconds(10 * 86_400L), company)
        val paid = created.copy(status = TopupStatus.PAID, paidAt = created.createdAt.plusSeconds(86_400))
        topups[paid.id] = paid
        credit(paid, paid.paidAt ?: now)
    }

    fun addSbp(phone: String, bank: String): PaymentMethod {
        val draft = SbpDraft(phone, bank)
        throwIfInvalid(draft.issues())
        if (bank !in DemoStore.SBP_BANKS) throwIfInvalid(mapOf("bank" to "Выберите банк из списка участников СБП."))
        val normalized = requireNotNull(draft.normalizedPhone)
        val masked = "+7 ${normalized.substring(2, 5)} ***-**-${normalized.takeLast(2)}"
        if (methodsOf(MethodPurpose.PAYOUT).any { it.type == MethodType.SBP && it.phoneMasked == masked && it.bank == bank }) {
            throw error(409, "conflict", "Этот номер с этим банком уже добавлен.")
        }
        return add(PaymentMethod(
            id = makeId(), purpose = MethodPurpose.PAYOUT, type = MethodType.SBP, title = "СБП · $bank · $masked", bank = bank,
            phoneMasked = masked, isDefault = !hasActive(MethodPurpose.PAYOUT), createdAt = clock(),
        ))
    }

    /** Карта для выплат: в демо «сохраняется» сразу — без страницы ввода карты. */
    fun addPayoutCard(): CardLink {
        if (!meta.wallet.cards) throw error(409, "conflict", "Выплаты на карту пока не подключены.")
        return CardLink(add(PaymentMethod(
            id = makeId(), purpose = MethodPurpose.PAYOUT, type = MethodType.CARD, title = "Карта •• 1881", cardLast4 = "1881",
            cardType = "Мир", isDefault = !hasActive(MethodPurpose.PAYOUT), createdAt = clock(),
        )))
    }

    fun bindCard(): PaymentMethod {
        if (!meta.wallet.cards) throw error(409, "conflict", "Сохранение карт пока не подключено.")
        val last4 = "%04d".format(1000 + methods.size * 1111 % 9000)
        return add(PaymentMethod(
            id = makeId(), purpose = MethodPurpose.PAYMENT, type = MethodType.CARD, title = "Visa •• $last4", cardLast4 = last4,
            cardType = "Visa", isDefault = !hasActive(MethodPurpose.PAYMENT), createdAt = clock(),
        ))
    }

    private fun add(method: PaymentMethod): PaymentMethod {
        methods[method.id] = method
        return method
    }

    fun setDefault(id: Int): PaymentMethod {
        val method = methods[id] ?: throw error(404, "not_found", "Способ не найден.")
        if (!method.isActive) throw error(409, "conflict", "Карта ещё не подтверждена.")
        methods.replaceAll { _, m -> if (m.purpose == method.purpose) m.copy(isDefault = m.id == id) else m }
        return methods.getValue(id)
    }

    fun remove(id: Int) {
        val method = methods.remove(id) ?: throw error(404, "not_found", "Способ не найден.")
        if (method.isDefault) {
            methods.values.firstOrNull { it.purpose == method.purpose && it.isActive }?.let { next ->
                methods[next.id] = next.copy(isDefault = true)
            }
        }
    }

    /** Сохранённая карта компании для оплаты смены: 422 без карты, 404 — чужая или не подтверждённая. */
    fun requirePaymentCard(methodId: Int?): PaymentMethod {
        if (methodId == null) throw error(422, "validation_failed", "Выберите карту.", listOf(FieldError("method_id", "Выберите карту.")))
        val card = methods[methodId]
        if (card == null || card.purpose != MethodPurpose.PAYMENT || !card.isActive) throw error(404, "not_found", "Карта не найдена.")
        return card
    }

    /** Действующая карта компании для оплаты: конкретная или основная. */
    fun paymentCard(id: Int? = null): PaymentMethod? = methods.values.firstOrNull {
        it.purpose == MethodPurpose.PAYMENT && it.type == MethodType.CARD && it.isActive && (if (id != null) it.id == id else it.isDefault)
    } ?: if (id == null) methods.values.firstOrNull { it.purpose == MethodPurpose.PAYMENT && it.type == MethodType.CARD && it.isActive } else null

    /** Списание с сохранённой карты (автопродление тарифа): баланс не меняется, в истории — строка с картой. */
    fun chargeCard(kind: TransactionKind, title: String, amount: Int, card: PaymentMethod) {
        if (amount <= 0) return
        balanceLedger += WalletTransaction("autopay-${makeId()}", kind, title, -amount, TransactionStatus.DONE, "Списано с карты", clock(),
            methodTitle = card.title)
    }

    /** Списать оплату смены с баланса; 409 — денег не хватает. */
    fun debit(shiftId: Int, title: String, total: Int) {
        if (balanceAvailable < total) {
            throw error(409, "conflict", "На балансе недостаточно денег: нужно $total ₽, доступно $balanceAvailable ₽. " +
                "Пополните баланс по счёту или оплатите картой.")
        }
        balanceAvailable -= total
        balanceLedger += WalletTransaction("funding-$shiftId", TransactionKind.SHIFT_PAYMENT, "Оплата смены №$shiftId «$title»",
            -total, TransactionStatus.HELD, "В резерве", clock(), shiftId = shiftId, methodTitle = BALANCE_TITLE)
    }

    /** Списать с баланса тариф или плату за перевод в штат; 409 — денег не хватает. */
    fun charge(kind: TransactionKind, title: String, amount: Int, what: String) {
        if (amount <= 0) return
        if (balanceAvailable < amount) {
            throw error(409, "conflict", "$what: нужно $amount ₽ с НДС, на балансе $balanceAvailable ₽. " +
                "Пополните баланс по счёту в кошельке.")
        }
        balanceAvailable -= amount
        balanceLedger += WalletTransaction("${kind.name.lowercase()}-${makeId()}", kind, title, -amount,
            TransactionStatus.DONE, "Списано", clock(), methodTitle = BALANCE_TITLE)
    }

    /** Вернуть на баланс (исполнитель отказался от перехода в штат). */
    fun refund(kind: TransactionKind, title: String, amount: Int) {
        if (amount <= 0) return
        balanceAvailable += amount
        balanceLedger += WalletTransaction("${kind.name.lowercase()}-${makeId()}", kind, title, amount,
            TransactionStatus.DONE, "Возвращено", clock(), methodTitle = BALANCE_TITLE)
    }

    fun createTopup(amount: Int, company: Company?): Topup {
        if (!meta.wallet.topups) throw error(409, "conflict", "Пополнение по счёту пока не подключено.")
        WalletText.topupIssue(amount, meta.wallet.topupMin)?.let { throwIfInvalid(mapOf("amount" to it)) }
        if (topups.values.count { it.status == TopupStatus.AWAITING } >= 5) {
            throw error(409, "conflict", "Уже выставлено 5 неоплаченных счетов — оплатите или отмените их.")
        }
        return makeTopup(amount, clock(), company).also { topups[it.id] = it }
    }

    fun cancelTopup(id: Int): Topup {
        val topup = topups[id] ?: throw error(404, "not_found", "Счёт не найден.")
        if (topup.status != TopupStatus.AWAITING) throw error(409, "conflict", "Счёт уже оплачен или отменён.")
        return topup.copy(status = TopupStatus.CANCELLED).also { topups[id] = it }
    }

    fun confirmTopup(id: Int): Topup {
        val topup = topups[id] ?: throw error(404, "not_found", "Счёт не найден.")
        if (topup.status != TopupStatus.AWAITING) throw error(409, "conflict", "Счёт уже зачислен или отменён.")
        val paid = topup.copy(status = TopupStatus.PAID, paidAt = clock())
        topups[id] = paid
        credit(paid, clock())
        return paid
    }

    fun awaiting(): Int = topups.values.filter { it.status == TopupStatus.AWAITING }.sumOf { it.amount }

    private fun credit(paid: Topup, at: Instant) {
        balanceAvailable += paid.amount
        balanceLedger += WalletTransaction("topup-${paid.id}", TransactionKind.TOPUP, "Пополнение по счёту ${paid.number}", paid.amount,
            TransactionStatus.DONE, "Готово", at)
    }

    private fun makeTopup(amount: Int, at: Instant, company: Company?): Topup {
        val id = makeId()
        val number = "НС-%06d".format(id)
        return Topup(
            id = id, number = number, amount = amount, status = TopupStatus.AWAITING, createdAt = at,
            invoice = Invoice(
                recipient = DEMO_RECIPIENT,
                purpose = "Пополнение баланса по счёту $number. Без НДС",
                payer = company?.let { InvoicePayer(it.fullName, it.inn, it.kpp.ifEmpty { null }) },
            ),
            documentId = DemoDocuments.INVOICE_BASE + id,
        )
    }

    private fun throwIfInvalid(issues: Map<String, String>) {
        if (issues.isEmpty()) return
        throw error(422, "validation_failed", "Проверьте поля формы.", issues.toSortedMap().map { (k, v) -> FieldError(k, v) })
    }

    companion object {
        const val BALANCE_TITLE = "Баланс компании"

        /** Номинальный счёт сервиса для пополнения по счёту (демо-реквизиты). */
        private val DEMO_RECIPIENT = InvoiceRecipient(
            name = "ООО «НаСмену»", inn = "9102012345", kpp = "910201001", account = "40702810900000012345",
            bik = "044525974", bank = "АО «ТБанк»", corr = "30101810145250000974",
        )

        private fun error(status: Int, code: String, message: String, details: List<FieldError> = emptyList()) =
            ApiError.Server(status, code, message, details)
    }
}

// Ответы `GET /wallet` демо-сервера: кошелёк исполнителя и компании из состояния демо.

internal fun DemoStore.workerWallet(purse: DemoWallet, guaranteed: Int, now: Instant): Wallet {
    val mine = payouts.values.filter { it.workerId == userId }.map { it.payout }
    val monthStart = MoscowTime.zoned(now).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant()
    return Wallet(
        role = WalletRole.WORKER,
        summary = WorkerSummary(
            guaranteed = guaranteed,
            pending = mine.filter { it.status == PayoutStatus.PENDING }.sumOf { it.amount },
            paid = mine.filter { it.status == PayoutStatus.PAID }.sumOf { it.amount },
            month = mine.filter { it.createdAt >= monthStart }.sumOf { it.amount },
            completed = bookings.values.count { it.workerId == userId && it.record.status == BookingStatus.COMPLETED },
        ),
        payoutMethods = purse.methodsOf(MethodPurpose.PAYOUT),
        canAddCard = meta.wallet.cards,
        transactions = workerTransactions(purse).take(20),
    )
}

internal fun DemoStore.workerTransactions(purse: DemoWallet): List<WalletTransaction> = payouts.values.filter { it.workerId == userId }.map { entry ->
    val p = entry.payout
    val paid = p.status == PayoutStatus.PAID
    WalletTransaction(
        id = "payout-${p.id}", kind = TransactionKind.PAYOUT, title = "Смена «${p.shift.title}»", amount = p.amount,
        status = if (paid) TransactionStatus.DONE else TransactionStatus.PENDING,
        statusTitle = if (paid) "Выплачено" else "Ждёт выплаты", at = p.paidAt ?: p.createdAt, shiftId = p.shift.id,
        methodTitle = if (paid) purse.defaultTitle(MethodPurpose.PAYOUT) ?: "СБП" else null,
        error = p.error?.takeIf { !paid },
    )
}.sortedByDescending { it.at }

internal fun DemoStore.employerWallet(purse: DemoWallet, escrow: EscrowRules, now: Instant): Wallet {
    val own = shifts.values.filter { it.ownerId == userId }
    val reserved = own.mapNotNull { stored -> fundingOf(stored, escrow, now)?.takeIf { it.status == FundingStatus.FUNDED }?.total }.sum()
    return Wallet(
        role = WalletRole.EMPLOYER,
        balance = EmployerBalance(
            available = purse.balanceAvailable, reserved = reserved, awaiting = purse.awaiting(),
        ),
        paymentMethods = purse.methodsOf(MethodPurpose.PAYMENT),
        canAddCard = meta.wallet.cards, canTopup = meta.wallet.topups, topupMin = meta.wallet.topupMin,
        topups = purse.topups.values.sortedByDescending { it.createdAt }.take(10),
        transactions = employerTransactions(purse, escrow, now).take(20),
    )
}

internal fun DemoStore.employerTransactions(purse: DemoWallet, escrow: EscrowRules, now: Instant): List<WalletTransaction> {
    val fromShifts = shifts.values.filter { it.ownerId == userId && it.shift.funded && it.source != FundingSource.BALANCE }.mapNotNull { stored ->
        val funding = fundingOf(stored, escrow, now) ?: return@mapNotNull null
        val done = funding.status == FundingStatus.SETTLED
        WalletTransaction(
            id = "funding-${stored.shift.id}", kind = TransactionKind.SHIFT_PAYMENT, title = "Оплата смены №${stored.shift.id} «${stored.shift.title}»",
            amount = -funding.total, status = if (done) TransactionStatus.DONE else TransactionStatus.HELD,
            statusTitle = if (done) "Готово" else "В резерве", at = funding.paidAt ?: now, shiftId = stored.shift.id,
            methodTitle = stored.methodTitle ?: "Карта",
        )
    }
    return (fromShifts + purse.balanceLedger).sortedByDescending { it.at }
}
