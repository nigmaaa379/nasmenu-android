package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.util.toDb

data class RatingResult(val bookingId: Long, val fromId: Long, val toId: Long, val score: Int)

/** Взаимные оценки исполнителя и работодателя после подтверждённой смены. */
class RatingService(
    private val store: Store,
    private val clock: Clock,
    private val rules: Rules,
    private val notices: NoticeService,
) {
    private val q get() = store.db.ratingsQueries

    fun hasRated(fromId: Long, bookingId: Long): Boolean = store.read { q.countFrom(bookingId, fromId).executeAsOne() > 0 }

    /** Можно ли оценить: смена подтверждена, срок не истёк, оценки ещё не было. */
    fun canRate(fromId: Long, booking: Booking, shift: Shift): Boolean =
        booking.status == BookingStatus.COMPLETED &&
            (fromId == booking.workerId || fromId == shift.employerId) &&
            !clock.now().isAfter(shift.endsAt.plusDays(rules.ratingWindowDays.toLong())) &&
            !hasRated(fromId, booking.id)

    fun rate(fromId: Long, bookingId: Long, score: Int): RatingResult {
        if (score !in 1..5) fail("Оценка — от 1 до 5.")
        val result = store.write {
            val booking = store.db.bookingsQueries.byId(bookingId).executeAsOneOrNull()?.toModel()
            val shift = booking?.let { store.db.shiftsQueries.byId(it.shiftId).executeAsOneOrNull()?.toModel() }
            if (booking == null || shift == null || (fromId != booking.workerId && fromId != shift.employerId)) {
                fail("Запись не найдена.") // не раскрываем чужие записи
            }
            if (booking.status != BookingStatus.COMPLETED) fail("Оценить можно только подтверждённую смену.")
            if (clock.now().isAfter(shift.endsAt.plusDays(rules.ratingWindowDays.toLong()))) {
                fail("Срок для оценки этой смены истёк.")
            }
            val toId = if (fromId == booking.workerId) shift.employerId else booking.workerId
            // UNIQUE(booking_id, from_id) не даёт оценить дважды; рейтинг обновляет триггер.
            q.insertOrIgnore(bookingId, fromId, toId, score.toLong(), clock.now().toDb())
            if (store.changes() != 1L) fail("Вы уже оценили эту смену.")
            RatingResult(bookingId, fromId, toId, score) to shift
        }
        val (r, shift) = result
        notices.send(r.toId, NoticeKind.RATED, "Новая оценка: ${"★".repeat(score)}", "За смену «${shift.title}».",
            shiftId = shift.id, bookingId = bookingId)
        return r
    }
}
