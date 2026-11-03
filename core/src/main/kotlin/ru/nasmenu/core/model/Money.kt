package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class PayoutStatus {
    @SerialName("pending") PENDING,
    @SerialName("paid") PAID,
}

@Serializable
data class PayoutShift(
    val id: Int,
    val title: String,
    @Serializable(InstantSerializer::class) val startsAt: Instant,
)

@Serializable
data class Payout(
    val id: Int,
    val amount: Int,
    val status: PayoutStatus,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val paidAt: Instant? = null,
    val shift: PayoutShift,
    /** Почему автоматическая выплата ещё не прошла (например, не указан банк). */
    val error: String? = null,
    /** Сколько придёт на счёт: сумма за вычетом платы за мгновенную выплату. */
    val net: Int = amount,
    val instant: Boolean = false,
    val instantFee: Int = 0,
    /** Обычная выплата уходит не раньше этого времени. */
    @Serializable(InstantSerializer::class) val availableAt: Instant? = null,
    /** Можно забрать сразу («Получить сейчас»). */
    val canInstant: Boolean = false,
)

/** Заработок исполнителя: начислено к выплате, выплачено, за месяц. */
@Serializable
data class Earnings(
    val pending: Int,
    val paid: Int,
    val month: Int,
    val completed: Int,
    val payoutBank: String? = null,
    val payoutPhone: String,
    val recent: List<Payout>,
    /** Оплата по предстоящим сменам, которую работодатели уже внесли. */
    val guaranteed: Int = 0,
)
