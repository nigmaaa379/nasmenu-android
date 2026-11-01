package ru.nasmenu.core.model

import ru.nasmenu.core.reference.Category
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

enum class Role(val code: String) {
    WORKER("worker"), EMPLOYER("employer");

    companion object {
        fun of(code: String): Role = entries.first { it.code == code }
    }
}

enum class ShiftStatus(val code: String) {
    OPEN("open"), CANCELLED("cancelled"), CLOSED("closed");

    companion object {
        fun of(code: String): ShiftStatus = entries.first { it.code == code }
    }
}

enum class BookingStatus(val code: String) {
    BOOKED("booked"),
    CANCELLED("cancelled"),
    LATE_CANCEL("late_cancel"),
    CHECKED_IN("checked_in"),
    CHECKED_OUT("checked_out"),
    COMPLETED("completed"),
    NO_SHOW("no_show"),
    SHIFT_CANCELLED("shift_cancelled");

    val isActive: Boolean get() = this in ACTIVE

    companion object {
        /** Запись «в работе». */
        val ACTIVE = setOf(BOOKED, CHECKED_IN, CHECKED_OUT)

        /** Занимает место на смене. */
        val COUNTED = ACTIVE + COMPLETED

        fun of(code: String): BookingStatus = entries.first { it.code == code }
    }
}

enum class PayoutStatus(val code: String) {
    PENDING("pending"), PAID("paid");

    companion object {
        fun of(code: String): PayoutStatus = entries.first { it.code == code }
    }
}

data class User(
    val id: Long,
    val role: Role,
    val fullName: String,
    val phone: String,
    val region: String,
    val city: String,
    val inn: String,
    val birthDate: LocalDate?,
    val companyName: String?,
    val verified: Boolean,
    val blocked: Boolean,
    val strikes: Int,
    val notifyNew: Boolean,
    val ratingSum: Int,
    val ratingCount: Int,
    val payoutBank: String?,
    val deleted: Boolean,
    val demo: Boolean,
    val createdAt: LocalDateTime,
) {
    val isWorker: Boolean get() = role == Role.WORKER
    val isEmployer: Boolean get() = role == Role.EMPLOYER

    /** Средняя оценка с точностью до сотых или null, если оценок нет. */
    val rating: Double?
        get() = if (ratingCount == 0) null else Math.round(ratingSum * 100.0 / ratingCount) / 100.0

    val displayName: String get() = companyName ?: fullName
}

data class Shift(
    val id: Long,
    val employerId: Long,
    val title: String,
    val category: Category,
    val region: String,
    val city: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val startsAt: LocalDateTime,
    val endsAt: LocalDateTime,
    val pay: Int,
    val slots: Int,
    val description: String,
    val status: ShiftStatus,
    val checkinCode: String,
    val booked: Int,
) {
    val freeSlots: Int get() = (slots - booked).coerceAtLeast(0)

    /** Длительность в часах с точностью до десятых. */
    val hours: Double get() = Math.round(Duration.between(startsAt, endsAt).toMinutes() / 6.0) / 10.0
}

data class Booking(
    val id: Long,
    val shiftId: Long,
    val workerId: Long,
    val status: BookingStatus,
    val createdAt: LocalDateTime,
    val cancelledAt: LocalDateTime?,
    val checkinAt: LocalDateTime?,
    val checkoutAt: LocalDateTime?,
)

data class Payout(
    val id: Long,
    val bookingId: Long,
    val workerId: Long,
    val amount: Int,
    val status: PayoutStatus,
    val createdAt: LocalDateTime,
    val paidAt: LocalDateTime?,
    val paidBy: String?,
)

enum class NoticeKind {
    NEW_SHIFT, BOOKED, CANCELLED_BY_WORKER, SHIFT_CANCELLED, REMINDER, CHECKED_IN, CHECKED_OUT,
    CONFIRMED, AUTO_CONFIRMED, NO_SHOW, PAID, COMPANY_VERIFIED, COMPANY_REJECTED, BLOCKED, UNBLOCKED, RATED,
}

data class Notice(
    val id: Long,
    val userId: Long,
    val kind: NoticeKind,
    val title: String,
    val body: String,
    val shiftId: Long?,
    val bookingId: Long?,
    val createdAt: LocalDateTime,
    val read: Boolean,
)

/** Запись вместе со сменой — для экранов исполнителя. */
data class BookingView(val booking: Booking, val shift: Shift, val canRate: Boolean = false)

/** Строка состава смены — для работодателя. */
data class RosterEntry(val booking: Booking, val worker: User, val canRate: Boolean)

data class PayoutView(val payout: Payout, val shift: Shift, val worker: User)
