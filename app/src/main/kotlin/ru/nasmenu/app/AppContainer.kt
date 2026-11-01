package ru.nasmenu.app

import android.content.Context
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import ru.nasmenu.app.platform.AndroidLocationSource
import ru.nasmenu.app.platform.BackgroundScheduler
import ru.nasmenu.app.platform.LocationSource
import ru.nasmenu.app.platform.Notifier
import ru.nasmenu.app.platform.Session
import ru.nasmenu.app.platform.WorkManagerScheduler
import ru.nasmenu.core.Clock
import ru.nasmenu.core.MoscowClock
import ru.nasmenu.core.NaSmenu
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.db.NaSmenuDb
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Shift
import java.security.SecureRandom
import java.util.Random

/** Зависимости приложения. Один экземпляр на процесс; в тестах — с базой в памяти. */
class AppContainer(
    context: Context,
    dbName: String? = DB_NAME,
    val clock: Clock = MoscowClock,
    val rules: Rules = Rules(),
    val scheduler: BackgroundScheduler = WorkManagerScheduler(context.applicationContext),
    val location: LocationSource = AndroidLocationSource(context.applicationContext),
    random: Random = SecureRandom(),
    refreshEveryMs: Long = 30_000,
) {
    private val appContext = context.applicationContext

    val driver: SqlDriver = AndroidSqliteDriver(
        schema = NaSmenuDb.Schema,
        context = appContext,
        name = dbName,
        callback = object : AndroidSqliteDriver.Callback(NaSmenuDb.Schema) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                super.onConfigure(db)
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
    val store = Store(driver)
    val app = NaSmenu(store, clock, rules, random) { job, e -> Log.e("NaSmenu", "job $job failed", e) }
    val session = Session(appContext.getSharedPreferences(Session.PREFS, Context.MODE_PRIVATE))
    val notifier = Notifier(appContext)

    /** Сигнал «перечитать данные»: любое изменение в базе и раз в [refreshEveryMs] — время идёт. */
    val refresh: Flow<Unit> = merge(
        store.version.map { },
        flow {
            while (true) {
                delay(refreshEveryMs)
                emit(Unit)
            }
        },
    )

    init {
        app.notices.addListener { notice ->
            notifier.post(notice, app.users.getAny(notice.userId), session.activeUserId.value)
        }
    }

    /** Точные фоновые проверки для записи: напоминание, авто-невыход, автоподтверждение. */
    fun plan(booking: Booking, shift: Shift) {
        val now = clock.now()
        val key = "b${booking.id}"
        when (booking.status) {
            BookingStatus.BOOKED -> {
                scheduler.scheduleAt("$key-remind", shift.startsAt.minusMinutes(rules.reminderBeforeMin.toLong()), now)
                scheduler.scheduleAt("$key-noshow", shift.startsAt.plusMinutes(rules.noShowAfterMin + 1L), now)
            }
            BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT -> {
                scheduler.cancel("$key-noshow")
                scheduler.scheduleAt("$key-confirm", shift.endsAt.plusHours(rules.autoConfirmAfterH.toLong()).plusMinutes(1), now)
            }
            else -> listOf("remind", "noshow", "confirm").forEach { scheduler.cancel("$key-$it") }
        }
    }

    /** Запись больше не активна (смену отменили) — снимаем её фоновые проверки. */
    fun unplan(bookingId: Long) {
        listOf("remind", "noshow", "confirm").forEach { scheduler.cancel("b$bookingId-$it") }
    }

    /** При запуске: восстанавливаем расписание для будущих записей всех аккаунтов устройства. */
    fun replanAll() {
        scheduler.schedulePeriodic()
        for (user in app.users.accounts().filter { it.isWorker && !it.demo }) {
            for ((bookingId, _) in app.bookings.upcomingForWorker(user.id)) {
                val booking = app.bookings.get(bookingId) ?: continue
                plan(booking, app.shifts.require(booking.shiftId))
            }
        }
    }

    companion object {
        const val DB_NAME = "nasmenu.db"
    }
}
