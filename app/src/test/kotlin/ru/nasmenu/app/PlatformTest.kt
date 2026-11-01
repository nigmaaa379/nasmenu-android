package ru.nasmenu.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.nasmenu.app.platform.Notifier
import ru.nasmenu.app.platform.Session
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.PayoutStatus
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Фича 9: платформа Android — SQLite-драйвер, сессия и PIN, уведомления, фоновое расписание. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PlatformTest {
    @Test
    fun `полный сценарий смены на Android SQLite`() {
        val w = TestWorld()
        val employer = w.employer()
        val worker = w.worker()
        val shift = w.shift(employer, w.draft(startsIn = 2))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(10))
        w.app.attendance.checkInByCode(worker.id, booking.id, shift.checkinCode)
        w.clock.set(shift.endsAt)
        w.app.attendance.checkOut(worker.id, booking.id)
        w.app.attendance.confirm(employer.id, booking.id)
        assertEquals(BookingStatus.COMPLETED, w.app.bookings.require(booking.id).status)
        val payout = assertNotNull(w.app.payouts.forBooking(booking.id))
        assertEquals(PayoutStatus.PENDING, payout.status)
        assertEquals(2500, w.app.payouts.earnings(worker.id).pending)
    }

    @Test
    fun `внешние ключи включены в Android-драйвере`() {
        val w = TestWorld()
        val enabled = w.container.driver.executeQuery(null, "PRAGMA foreign_keys", { cursor ->
            cursor.next()
            app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0))
        }, 0).value
        assertEquals(1L, enabled)
        assertFailsWith<Exception> {
            w.container.driver.execute(null, "INSERT INTO bookings(shift_id, worker_id, status, created_at) VALUES (999, 999, 'booked', 0)", 0)
        }
    }

    @Test
    fun `сессия помнит активный аккаунт между запусками`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(Session.PREFS, Context.MODE_PRIVATE)
        Session(prefs).switchTo(42)
        assertEquals(42L, Session(prefs).activeUserId.value)
        Session(prefs).switchTo(null)
        assertNull(Session(prefs).activeUserId.value)
    }

    @Test
    fun `PIN администратора - хеш, попытки и блокировка`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var now = 1_000_000L
        val prefs = context.getSharedPreferences("pin-test", Context.MODE_PRIVATE)
        val session = Session(prefs) { now }
        assertFalse(session.hasAdminPin)
        assertEquals(Session.PinResult.Invalid, session.setAdminPin("12"))
        assertEquals(Session.PinResult.Ok, session.setAdminPin("2468"))
        assertTrue(session.adminUnlocked.value)
        assertFalse(prefs.all.values.any { it == "2468" }, "PIN не хранится открытым текстом")
        session.lockAdmin()

        val again = Session(prefs) { now }
        assertEquals(Session.PinResult.Wrong(4), again.unlockAdmin("0000"))
        repeat(3) { again.unlockAdmin("0000") }
        assertIs<Session.PinResult.Locked>(again.unlockAdmin("0000"))
        assertIs<Session.PinResult.Locked>(again.unlockAdmin("2468"), "во время блокировки даже верный PIN не принимается")
        now += 31_000
        assertEquals(Session.PinResult.Ok, again.unlockAdmin("2468"))
        assertTrue(again.adminUnlocked.value)
    }

    @Test
    fun `уведомления показываются реальным аккаунтам и не показываются демо`() {
        val w = TestWorld()
        shadowOf(w.context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        w.container.notifier.createChannels()
        val manager = w.context.getSystemService(NotificationManager::class.java)
        assertEquals(3, manager.notificationChannels.size)

        val employer = w.employer()
        val worker = w.worker()
        w.login(worker)
        manager.cancelAll() // уведомление компании о проверке нам здесь не нужно
        w.shift(employer) // рассылка «Новая смена» исполнителю города
        val shown = shadowOf(manager).allNotifications
        assertEquals(1, shown.size)
        val n = shown.single()
        assertEquals(Notifier.CHANNEL_NEWS, n.channelId)
        assertTrue(n.extras.getString("android.title")!!.startsWith("Новая смена"))

        // Демо-данные уведомлений не создают.
        w.app.demo.seed()
        val demoWorker = w.app.users.accounts().first { it.demo && it.isWorker }
        w.app.notices.send(demoWorker.id, ru.nasmenu.core.model.NoticeKind.REMINDER, "Напоминание", "Тест")
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun `уведомление другого аккаунта подписано именем получателя`() {
        val w = TestWorld()
        shadowOf(w.context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        w.container.notifier.createChannels()
        val employer = w.employer()
        w.worker(name = "Анна Ковальчук")
        w.login(employer)
        val manager = w.context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        w.shift(employer)
        val n = shadowOf(manager).allNotifications.single()
        assertTrue(n.extras.getString("android.title")!!.startsWith("Анна Ковальчук: "))
    }

    @Test
    fun `расписание фоновых проверок для записи`() {
        val w = TestWorld()
        val employer = w.employer()
        val worker = w.worker()
        val shift = w.shift(employer)
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.container.plan(booking, shift)
        val key = "b${booking.id}"
        assertEquals(shift.startsAt.minusMinutes(120), w.scheduler.scheduled["$key-remind"])
        assertEquals(shift.startsAt.plusMinutes(61), w.scheduler.scheduled["$key-noshow"])

        w.container.replanAll()
        assertEquals(1, w.scheduler.periodic)

        val cancelled = w.app.bookings.cancelByWorker(worker.id, booking.id)
        w.container.plan(cancelled.booking, cancelled.shift)
        assertTrue(w.scheduler.scheduled.keys.none { it.startsWith(key) })
    }
}
