package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
enum class ShiftStatus {
    @SerialName("open") OPEN,
    @SerialName("cancelled") CANCELLED,
    @SerialName("closed") CLOSED,
}

@Serializable
data class EmployerSummary(
    val name: String,
    val rating: Double? = null,
    val ratingCount: Int = 0,
)

@Serializable
data class Shift(
    val id: Int,
    val title: String,
    val category: String,
    val categoryTitle: String,
    val region: String,
    val city: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    @Serializable(InstantSerializer::class) val startsAt: Instant,
    @Serializable(InstantSerializer::class) val endsAt: Instant,
    val hours: Double = hoursBetween(startsAt, endsAt),
    val pay: Int,
    val slots: Int,
    val booked: Int = 0,
    val freeSlots: Int = max(slots - booked, 0),
    val description: String = "",
    val status: ShiftStatus = ShiftStatus.OPEN,
    val employer: EmployerSummary? = null,
    /** Код отметки прихода — приходит только владельцу смены. */
    val checkinCode: String? = null,
    /** «Оплата гарантирована»: работодатель внёс оплату до начала смены. */
    val funded: Boolean = false,
    /** Статус оплаты — только владельцу смены, если подключена безопасная сделка. */
    val funding: Funding? = null,
    /** `all` — всем, `team` — только своей команде компании (ставка команды). */
    val audience: String = "all",
    /** Гарантия выхода: замена исполнителя или возврат денег. */
    val guarantee: Boolean = false,
    /** «Срочно»: поднята в ленте и разослана сразу. */
    val urgent: Boolean = false,
    /** Страховка от несчастного случая на смене. */
    val insurance: Boolean = false,
) {
    val teamOnly: Boolean get() = audience == "team"

    /** Оплата за час — для сравнения смен разной длины. */
    val hourlyPay: Int get() = if (hours > 0) (pay / hours).roundToInt() else pay

    companion object {
        fun hoursBetween(start: Instant, end: Instant): Double =
            (Duration.between(start, end).seconds / 360.0).roundToInt() / 10.0
    }
}

/** Карточка смены с записью текущего исполнителя (`GET /api/v1/shifts/{id}`). */
data class ShiftDetail(val shift: Shift, val myBooking: BookingRecord?)

@Serializable
data class ShiftDraft(
    val title: String,
    val category: String,
    val city: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    @Serializable(InstantSerializer::class) val startsAt: Instant,
    @Serializable(InstantSerializer::class) val endsAt: Instant,
    val pay: Int,
    val slots: Int,
    val description: String = "",
    val guarantee: Boolean = false,
    val urgent: Boolean = false,
    val insurance: Boolean = false,
    val audience: String = "all",
)

@Serializable
data class ShiftCancellation(val shift: Shift, val notified: Int)

data class Page<T>(val items: List<T>, val hasMore: Boolean, val offset: Int)
