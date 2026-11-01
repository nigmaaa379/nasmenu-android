package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Store
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.util.toDb

data class Stats(
    val workers: Int,
    val employers: Int,
    val employersPending: Int,
    val blocked: Int,
    val openShifts: Int,
    val bookings30d: Map<BookingStatus, Int>,
    val payoutsPending: Int,
    val payoutsPaid30d: Int,
    val workersByRegion: Map<String, Int>,
) {
    /** Доля выполненных смен среди завершившихся записей за 30 дней, %. */
    val fillRate: Double?
        get() {
            val done = bookings30d[BookingStatus.COMPLETED] ?: 0
            val failed = (bookings30d[BookingStatus.NO_SHOW] ?: 0) + (bookings30d[BookingStatus.LATE_CANCEL] ?: 0)
            val total = done + failed
            return if (total == 0) null else Math.round(1000.0 * done / total) / 10.0
        }
}

/** Сводная статистика для администратора. */
class StatsService(private val store: Store, private val clock: Clock) {
    fun overview(): Stats = store.read {
        val db = store.db
        val now = clock.now()
        val since = now.minusDays(30).toDb()
        Stats(
            workers = db.usersQueries.countWorkers().executeAsOne().toInt(),
            employers = db.usersQueries.countVerifiedEmployers().executeAsOne().toInt(),
            employersPending = db.usersQueries.countPendingEmployers().executeAsOne().toInt(),
            blocked = db.usersQueries.countBlocked().executeAsOne().toInt(),
            openShifts = db.shiftsQueries.countOpenFuture(now.toDb()).executeAsOne().toInt(),
            bookings30d = db.bookingsQueries.statusCountsSince(since).executeAsList()
                .associate { BookingStatus.of(it.status) to it.n.toInt() },
            payoutsPending = db.payoutsQueries.pendingSummary().executeAsOne().total.toInt(),
            payoutsPaid30d = db.payoutsQueries.paidSince(since).executeAsOne().toInt(),
            workersByRegion = db.usersQueries.workersByRegion().executeAsList().associate { it.region to it.n.toInt() },
        )
    }
}
