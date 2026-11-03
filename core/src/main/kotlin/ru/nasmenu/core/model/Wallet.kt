package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** Для чего сохранён способ: оплата смен (работодатель) или выплаты (исполнитель). */
@Serializable
enum class MethodPurpose {
    @SerialName("payment") PAYMENT,
    @SerialName("payout") PAYOUT,
}

@Serializable
enum class MethodType {
    @SerialName("card") CARD,
    @SerialName("sbp") SBP,
}

@Serializable
enum class MethodStatus {
    /** Карту ещё подтверждают на странице платёжного партнёра. */
    @SerialName("pending") PENDING,
    @SerialName("active") ACTIVE,
}

/** Сохранённая карта или номер для СБП. Полный номер карты и токен провайдера сервер не отдаёт. */
@Serializable
data class PaymentMethod(
    val id: Int,
    val purpose: MethodPurpose,
    val type: MethodType,
    val status: MethodStatus = MethodStatus.ACTIVE,
    val title: String,
    val cardLast4: String? = null,
    val cardType: String? = null,
    val bank: String? = null,
    val phoneMasked: String? = null,
    val isDefault: Boolean = false,
    /** Страница подтверждения карты у платёжного партнёра — пока карта не подтверждена. */
    val confirmationUrl: String? = null,
    @Serializable(InstantSerializer::class) val createdAt: Instant? = null,
) {
    val isActive: Boolean get() = status == MethodStatus.ACTIVE
}

@Serializable
enum class TransactionKind {
    @SerialName("payout") PAYOUT,
    @SerialName("shift_payment") SHIFT_PAYMENT,
    @SerialName("refund") REFUND,
    @SerialName("topup") TOPUP,
    /** Оплата тарифа компании. */
    @SerialName("subscription") SUBSCRIPTION,
    /** Перевод исполнителя в штат (или возврат платы). */
    @SerialName("hire") HIRE,
    /** Новый вид операции, которого приложение ещё не знает (показываем название и сумму с сервера). */
    @SerialName("other") OTHER,
}

@Serializable
enum class TransactionStatus {
    @SerialName("pending") PENDING,
    @SerialName("held") HELD,
    @SerialName("done") DONE,
    @SerialName("failed") FAILED,
    @SerialName("cancelled") CANCELLED,
}

/** Операция в истории кошелька: выплата, оплата смены, возврат, пополнение. Сумма со знаком. */
@Serializable
data class WalletTransaction(
    val id: String,
    val kind: TransactionKind = TransactionKind.OTHER,
    val title: String,
    val amount: Int,
    val status: TransactionStatus = TransactionStatus.PENDING,
    val statusTitle: String = "",
    @Serializable(InstantSerializer::class) val at: Instant,
    val shiftId: Int? = null,
    val methodTitle: String? = null,
    val error: String? = null,
)

@Serializable
enum class TopupStatus(val wire: String) {
    @SerialName("awaiting") AWAITING("awaiting"),
    @SerialName("paid") PAID("paid"),
    @SerialName("cancelled") CANCELLED("cancelled"),
}

/** Получатель платежа по счёту — номинальный счёт сервиса. */
@Serializable
data class InvoiceRecipient(
    val name: String,
    val inn: String,
    val kpp: String = "",
    val account: String,
    val bik: String,
    val bank: String,
    val corr: String = "",
)

@Serializable
data class InvoicePayer(val name: String, val inn: String, val kpp: String? = null)

@Serializable
data class Invoice(
    /** `null` — реквизиты получателя на сервере не настроены. */
    val recipient: InvoiceRecipient? = null,
    val purpose: String,
    val payer: InvoicePayer? = null,
)

/** Пополнение баланса компании по счёту: компания платит со своего расчётного счёта, поддержка зачисляет. */
@Serializable
data class Topup(
    val id: Int,
    val number: String,
    val amount: Int,
    val status: TopupStatus,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val paidAt: Instant? = null,
    val invoice: Invoice,
    /** Счёт в PDF (`GET /documents/{id}`); `null` — старый сервер. */
    val documentId: Int? = null,
)

/** Деньги исполнителя: гарантировано по будущим сменам, к выплате, выплачено. */
@Serializable
data class WorkerSummary(
    val guaranteed: Int = 0,
    val pending: Int = 0,
    val paid: Int = 0,
    val month: Int = 0,
    val completed: Int = 0,
    /** Выплаты, которые не прошли (например, банк отклонил перевод). */
    val failed: Int = 0,
)

/** Баланс компании: свободно, зарезервировано под оплаченные смены, ждёт поступления по счетам. */
@Serializable
data class EmployerBalance(val available: Int = 0, val reserved: Int = 0, val awaiting: Int = 0)

@Serializable
enum class WalletRole {
    @SerialName("worker") WORKER,
    @SerialName("employer") EMPLOYER,
}

/** Ответ `GET /wallet`: у исполнителя — выплаты, у компании — баланс, карты и счета. */
@Serializable
data class Wallet(
    val role: WalletRole,
    val summary: WorkerSummary? = null,
    val balance: EmployerBalance? = null,
    val payoutMethods: List<PaymentMethod> = emptyList(),
    val paymentMethods: List<PaymentMethod> = emptyList(),
    val canAddCard: Boolean = false,
    val canTopup: Boolean = false,
    val topupMin: Int = 1000,
    val topups: List<Topup> = emptyList(),
    val transactions: List<WalletTransaction> = emptyList(),
) {
    val isWorker: Boolean get() = role == WalletRole.WORKER
    /** Способы своей роли: выплаты исполнителя или карты компании. */
    val methods: List<PaymentMethod> get() = if (isWorker) payoutMethods else paymentMethods
    val activeCards: List<PaymentMethod> get() = paymentMethods.filter { it.isActive && it.type == MethodType.CARD }
}

/** Ответ `POST /wallet/payout-methods/card`: карту вводят на странице по [url] (виджет платёжного партнёра). */
@Serializable
data class CardLink(
    val method: PaymentMethod,
    val url: String? = null,
    @Serializable(InstantSerializer::class) val expiresAt: Instant? = null,
)

/** Что включено в кошельке на сервере (`meta.wallet`). */
@Serializable
data class WalletMeta(
    val cards: Boolean = false,
    val topups: Boolean = false,
    val topupMin: Int = 1000,
    val sbp: Boolean = true,
)

/** Чем оплатить смену. */
@Serializable
enum class FundingSource(val wire: String) {
    /** Картой или СБП на странице платёжного партнёра. */
    @SerialName("checkout") CHECKOUT("checkout"),
    /** Сохранённой картой. */
    @SerialName("card") CARD("card"),
    /** С баланса компании. */
    @SerialName("balance") BALANCE("balance"),
}
