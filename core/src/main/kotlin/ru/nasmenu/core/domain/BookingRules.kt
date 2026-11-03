package ru.nasmenu.core.domain

import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.Rules
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.TaxInfo
import java.time.Duration
import java.time.Instant

sealed interface CheckInWindow {
    data class NotYet(val opensAt: Instant) : CheckInWindow
    data class Open(val closesAt: Instant) : CheckInWindow
    data object Expired : CheckInWindow
    data object Unavailable : CheckInWindow
}

/** Что исполнитель может сделать со своей записью прямо сейчас. */
data class BookingActions(
    val canCancel: Boolean,
    val cancelIsLate: Boolean,
    val checkIn: CheckInWindow,
    val canCheckOut: Boolean,
    val canRate: Boolean,
) {
    companion object {
        fun of(booking: Booking, now: Instant): BookingActions {
            val record = booking.record
            val shiftOpen = booking.shift.status == ShiftStatus.OPEN
            val canCancel = record.status == BookingStatus.BOOKED && shiftOpen && now < booking.shift.startsAt
            val checkIn = if (record.status == BookingStatus.BOOKED && shiftOpen) {
                when {
                    now < record.checkinOpensAt -> CheckInWindow.NotYet(record.checkinOpensAt)
                    now > record.checkinClosesAt -> CheckInWindow.Expired
                    else -> CheckInWindow.Open(record.checkinClosesAt)
                }
            } else CheckInWindow.Unavailable
            return BookingActions(
                canCancel = canCancel,
                cancelIsLate = canCancel && now >= record.freeCancelUntil,
                checkIn = checkIn,
                canCheckOut = record.status == BookingStatus.CHECKED_IN,
                canRate = record.status == BookingStatus.COMPLETED && record.rated != true && now <= record.rateUntil,
            )
        }
    }
}

enum class StatusTone { ACCENT, POSITIVE, NEUTRAL, NEGATIVE }

val BookingStatus.title: String
    get() = when (this) {
        BookingStatus.BOOKED -> "Вы записаны"
        BookingStatus.CHECKED_IN -> "На смене"
        BookingStatus.CHECKED_OUT -> "Ждёт подтверждения"
        BookingStatus.COMPLETED -> "Завершена"
        BookingStatus.CANCELLED -> "Отменена"
        BookingStatus.LATE_CANCEL -> "Поздняя отмена"
        BookingStatus.NO_SHOW -> "Невыход"
        BookingStatus.SHIFT_CANCELLED -> "Смена отменена"
    }

val BookingStatus.rosterTitle: String
    get() = when (this) {
        BookingStatus.BOOKED -> "Записан"
        BookingStatus.CHECKED_IN -> "На месте"
        BookingStatus.CHECKED_OUT -> "Ушёл, ждёт подтверждения"
        BookingStatus.COMPLETED -> "Подтверждено"
        BookingStatus.CANCELLED -> "Отменил"
        BookingStatus.LATE_CANCEL -> "Отменил поздно"
        BookingStatus.NO_SHOW -> "Не вышел"
        BookingStatus.SHIFT_CANCELLED -> "Смена отменена"
    }

val BookingStatus.tone: StatusTone
    get() = when (this) {
        BookingStatus.BOOKED -> StatusTone.ACCENT
        BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED -> StatusTone.POSITIVE
        BookingStatus.CANCELLED, BookingStatus.SHIFT_CANCELLED -> StatusTone.NEUTRAL
        BookingStatus.LATE_CANCEL, BookingStatus.NO_SHOW -> StatusTone.NEGATIVE
    }

/** Что работодатель может сделать со строкой состава. */
data class RosterActions(
    val canConfirm: Boolean,
    val canMarkNoShow: Boolean,
    val canRate: Boolean,
    val noShowAvailableAt: Instant?,
    /** Спор по смене: деньги замораживаются до решения поддержки. */
    val canDispute: Boolean = false,
) {
    companion object {
        fun of(entry: RosterEntry, shift: Shift, rules: Rules, now: Instant): RosterActions {
            val windowCloses = shift.startsAt.plusSeconds(rules.checkinAfterMin * 60L)
            val rateUntil = shift.endsAt.plusSeconds(rules.ratingWindowDays * 86_400L)
            return RosterActions(
                canConfirm = (entry.status == BookingStatus.CHECKED_IN || entry.status == BookingStatus.CHECKED_OUT) &&
                    entry.dispute?.status != DisputeStatus.OPEN,
                canMarkNoShow = entry.status == BookingStatus.BOOKED && now > windowCloses,
                canRate = entry.status == BookingStatus.COMPLETED && !entry.rated && now <= rateUntil,
                noShowAvailableAt = if (entry.status == BookingStatus.BOOKED && now <= windowCloses) windowCloses else null,
                canDispute = entry.canDispute,
            )
        }
    }
}

/** Можно ли записаться на смену и почему нет. */
sealed interface Bookability {
    data object Available : Bookability
    data class AlreadyBooked(val record: BookingRecord) : Bookability
    data object Full : Bookability
    data object Closed : Bookability
    data object Cancelled : Bookability
    data object NotWorker : Bookability
    data class Overlaps(val title: String) : Bookability
    /** Исполнитель не подтвердил статус самозанятого или ИП; [text] — что делать (от сервера). */
    data class TaxRequired(val text: String) : Bookability

    val message: String?
        get() = when (this) {
            Available, is AlreadyBooked -> null
            Full -> "Свободных мест не осталось."
            Closed -> "Запись на эту смену закрыта."
            Cancelled -> "Смена отменена работодателем."
            NotWorker -> "Записываться на смены могут исполнители."
            is Overlaps -> "Пересекается с вашей сменой «$title»."
            is TaxRequired -> text
        }

    companion object {
        fun of(
            shift: Shift, myBooking: BookingRecord?, role: Role?, rules: Rules, now: Instant, conflict: Shift? = null,
            tax: TaxInfo? = null,
        ): Bookability =
            when {
                myBooking != null && (myBooking.status.isActive || myBooking.status == BookingStatus.COMPLETED) ->
                    AlreadyBooked(myBooking)
                shift.status == ShiftStatus.CANCELLED -> Cancelled
                shift.status != ShiftStatus.OPEN ||
                    Duration.between(now, shift.startsAt).seconds < rules.minBookBeforeMin * 60L -> Closed
                shift.freeSlots <= 0 -> Full
                role != Role.WORKER -> NotWorker
                tax != null && !tax.canBook -> TaxRequired(tax.message.ifBlank { "Брать смены могут только самозанятые или ИП." })
                conflict != null -> Overlaps(conflict.title)
                else -> Available
            }

        fun conflict(shift: Shift, among: List<Booking>): Shift? = among.firstOrNull { b ->
            b.shift.id != shift.id && b.record.status.isActive && b.shift.startsAt < shift.endsAt && shift.startsAt < b.shift.endsAt
        }?.shift
    }
}

fun Shift.canBeCancelledByOwner(now: Instant): Boolean = status == ShiftStatus.OPEN && now < startsAt
fun Shift.isUpcoming(now: Instant): Boolean = endsAt > now
