package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** Оплата смены работодателем (безопасная сделка). */
@Serializable
enum class FundingStatus {
    @SerialName("unfunded") UNFUNDED,
    @SerialName("pending") PENDING,
    @SerialName("funded") FUNDED,
    @SerialName("settled") SETTLED,
}

/** Блок `funding` смены — приходит только владельцу. */
@Serializable
data class Funding(
    val required: Boolean = false,
    val status: FundingStatus = FundingStatus.UNFUNDED,
    val amount: Int = 0,
    val fee: Int = 0,
    val total: Int = 0,
    /** Страница оплаты у платёжного партнёра — пока платёж ожидает оплаты. */
    val confirmationUrl: String? = null,
    @Serializable(InstantSerializer::class) val paidAt: Instant? = null,
    val refundedAmount: Int? = null,
    /** Чем оплачена смена (или идёт оплата). */
    val source: FundingSource? = null,
    /** Расшифровка цены: выплаты, комиссия, опции и НДС. Старый сервер не присылает. */
    val breakdown: PriceBreakdown? = null,
    /** Итог после смены: комиссия только по тем, кто вышел. */
    val charged: PriceBreakdown? = null,
    /** Сколько сервис взял фактически (с НДС), когда расчёт по смене закрыт. */
    val feeCharged: Int? = null,
)

/** Ответ `GET/POST /shifts/{id}/funding`: статус оплаты и смена после него. */
data class FundingState(val funding: Funding, val shift: Shift)

/** Деньги по одной записи. */
@Serializable
enum class EscrowStatus {
    /** Зарезервированы у платёжного партнёра до подтверждения смены. */
    @SerialName("held") HELD,
    /** Заморожены спором. */
    @SerialName("disputed") DISPUTED,
    /** Начислены исполнителю, выплата в пути. */
    @SerialName("released") RELEASED,
    @SerialName("paid") PAID,
    /** Возвращены работодателю по решению спора. */
    @SerialName("refunded") REFUNDED,
    /** Запись не состоялась — доля вернётся работодателю. */
    @SerialName("returned") RETURNED,
}

@Serializable
data class BookingEscrow(
    val status: EscrowStatus = EscrowStatus.HELD,
    val amount: Int = 0,
    @Serializable(InstantSerializer::class) val releaseAt: Instant? = null,
    val payoutStatus: PayoutStatus? = null,
    val payoutError: String? = null,
)

@Serializable
enum class DisputeParty {
    @SerialName("worker") WORKER,
    @SerialName("employer") EMPLOYER,
}

@Serializable
enum class DisputeStatus {
    @SerialName("open") OPEN,
    @SerialName("resolved") RESOLVED,
}

@Serializable
enum class DisputeResolution {
    @SerialName("worker") WORKER,
    @SerialName("employer") EMPLOYER,
    @SerialName("split") SPLIT,
}

@Serializable
data class Dispute(
    val id: Int,
    val bookingId: Int,
    val openedBy: DisputeParty,
    val reason: String,
    val reasonTitle: String = reason,
    val comment: String = "",
    val status: DisputeStatus = DisputeStatus.OPEN,
    val resolution: DisputeResolution? = null,
    val workerAmount: Int? = null,
    val resolutionComment: String? = null,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val resolvedAt: Instant? = null,
)

/** Ответ `POST /bookings/{id}/dispute`. */
@Serializable
data class DisputeOpened(
    val dispute: Dispute,
    val escrow: BookingEscrow? = null,
    val canDispute: Boolean = false,
    val bookingId: Int,
    val bookingStatus: BookingStatus,
)

@Serializable
data class DisputeReason(val code: String, val title: String)

@Serializable
data class DisputeReasons(
    val worker: List<DisputeReason> = emptyList(),
    val employer: List<DisputeReason> = emptyList(),
)

/** Настройки безопасной сделки из `/meta`. */
@Serializable
data class EscrowRules(
    val enabled: Boolean = false,
    val required: Boolean = false,
    val feePct: Int = 0,
    val autoReleaseH: Int = 24,
    val disputeWindowH: Int = 72,
    val commentMin: Int = 10,
    val commentMax: Int = 1000,
)

@Serializable
data class DisputeBooking(
    val id: Int,
    val status: BookingStatus,
    @Serializable(InstantSerializer::class) val checkinAt: Instant? = null,
    @Serializable(InstantSerializer::class) val checkoutAt: Instant? = null,
)

@Serializable
data class DisputeShift(
    val id: Int,
    val title: String,
    val city: String = "",
    val address: String = "",
    @Serializable(InstantSerializer::class) val startsAt: Instant,
    @Serializable(InstantSerializer::class) val endsAt: Instant,
    val pay: Int,
    val funded: Boolean = false,
)

@Serializable
data class DisputeParticipant(val id: Long, val name: String, val phone: String = "")

/** Спор для администратора: суть, смена, обе стороны. */
data class AdminDispute(
    val dispute: Dispute,
    val booking: DisputeBooking,
    val shift: DisputeShift,
    val worker: DisputeParticipant?,
    val employer: DisputeParticipant?,
) {
    val id: Int get() = dispute.id
}

@Serializable
internal data class AdminDisputeParts(
    val booking: DisputeBooking,
    val shift: DisputeShift,
    val worker: DisputeParticipant? = null,
    val employer: DisputeParticipant? = null,
)

enum class DisputeScope(val wire: String) { OPEN("open"), RESOLVED("resolved"), ALL("all") }

data class AdminDisputes(val items: List<AdminDispute>, val open: Int)
