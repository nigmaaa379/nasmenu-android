package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class BookingStatus {
    @SerialName("booked") BOOKED,
    @SerialName("cancelled") CANCELLED,
    @SerialName("late_cancel") LATE_CANCEL,
    @SerialName("checked_in") CHECKED_IN,
    @SerialName("checked_out") CHECKED_OUT,
    @SerialName("completed") COMPLETED,
    @SerialName("no_show") NO_SHOW,
    @SerialName("shift_cancelled") SHIFT_CANCELLED;

    /** Запись «в работе»: занимает время исполнителя. */
    val isActive: Boolean get() = this == BOOKED || this == CHECKED_IN || this == CHECKED_OUT
}

/** Запись на смену без вложенной смены — окна отметки и сроки уже посчитаны сервером. */
@Serializable
data class BookingRecord(
    val id: Int,
    val shiftId: Int,
    val status: BookingStatus,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val cancelledAt: Instant? = null,
    @Serializable(InstantSerializer::class) val checkinAt: Instant? = null,
    @Serializable(InstantSerializer::class) val checkoutAt: Instant? = null,
    @Serializable(InstantSerializer::class) val checkinOpensAt: Instant,
    @Serializable(InstantSerializer::class) val checkinClosesAt: Instant,
    @Serializable(InstantSerializer::class) val freeCancelUntil: Instant,
    @Serializable(InstantSerializer::class) val rateUntil: Instant,
    val rated: Boolean? = null,
    val escrow: BookingEscrow? = null,
    val dispute: Dispute? = null,
    val canDispute: Boolean = false,
)

/** Запись исполнителя вместе со сменой и телефоном работодателя (пока запись активна). */
data class Booking(
    val record: BookingRecord,
    val shift: Shift,
    val employerPhone: String? = null,
    /** Когда откроются контакты работодателя, если пока скрыты. */
    val contactsOpenAt: Instant? = null,
) {
    val id: Int get() = record.id
    val status: BookingStatus get() = record.status
}

data class BookingCancellation(
    val booking: Booking,
    val late: Boolean,
    val strikes: Int,
    val maxStrikes: Int,
    val blocked: Boolean,
)

/** Способ отметки прихода: геопозиция у объекта или код, который показывает работодатель. */
sealed interface CheckInProof {
    data class Location(val lat: Double, val lon: Double) : CheckInProof
    data class Code(val code: String) : CheckInProof
}

@Serializable
data class RosterWorker(
    val name: String,
    val phone: String = "",
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val strikes: Int = 0,
    val id: Long? = null,
    /** Телефон откроется после первой смены, в своей команде или за 2 часа до начала. */
    val phoneHidden: Boolean = false,
    val level: LevelCode? = null,
)

/** Строка состава смены для работодателя. */
@Serializable
data class RosterEntry(
    val id: Int,
    val status: BookingStatus,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val checkinAt: Instant? = null,
    @Serializable(InstantSerializer::class) val checkoutAt: Instant? = null,
    val rated: Boolean = false,
    val worker: RosterWorker,
    val escrow: BookingEscrow? = null,
    val dispute: Dispute? = null,
    val canDispute: Boolean = false,
)

@Serializable
data class RatingResult(val bookingId: Int, val score: Int)
