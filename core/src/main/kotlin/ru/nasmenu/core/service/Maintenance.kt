package ru.nasmenu.core.service

import ru.nasmenu.core.Format
import ru.nasmenu.core.Rules
import ru.nasmenu.core.model.NoticeKind

data class TickReport(val reminders: Int, val noShows: Int, val autoConfirmed: Int, val closed: Int) {
    val any: Boolean get() = reminders + noShows + autoConfirmed + closed != 0
}

/**
 * Фоновые задачи (в боте — планировщик раз в минуту): напоминания, авто-невыходы,
 * автоподтверждение и закрытие прошедших смен. Ошибка одной задачи не мешает остальным (−1 в отчёте).
 */
class Maintenance(
    private val rules: Rules,
    private val bookings: BookingService,
    private val attendance: AttendanceService,
    private val shifts: ShiftService,
    private val notices: NoticeService,
    private val onError: (String, Throwable) -> Unit = { _, _ -> },
) {
    fun tick(): TickReport = TickReport(
        reminders = job("reminders") { reminders() },
        noShows = job("no_shows") { attendance.autoNoShows().size },
        autoConfirmed = job("auto_confirm") { attendance.autoConfirm().size },
        closed = job("close") { shifts.closeFinished() },
    )

    private inline fun job(name: String, block: () -> Int): Int = try {
        block()
    } catch (e: Exception) {
        onError(name, e)
        -1
    }

    private fun reminders(): Int {
        val views = bookings.claimDueReminders()
        for (v in views) {
            val s = v.shift
            notices.send(
                v.booking.workerId, NoticeKind.REMINDER, "Скоро смена: ${s.title}",
                "${Format.dateTime(s.startsAt)}, ${s.city}, ${s.address}. Отметка откроется за " +
                    "${rules.checkinBeforeMin} мин до начала — на месте нажмите «Я на месте».",
                shiftId = s.id, bookingId = v.booking.id,
            )
        }
        return views.size
    }
}
