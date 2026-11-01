package ru.nasmenu.app

import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.nasmenu.app.platform.MaintenanceWorker
import ru.nasmenu.app.platform.Notifier
import ru.nasmenu.app.platform.WorkManagerScheduler
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.WorkerForm
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Фича 14: фон и запуск — WorkManager, воркер правил, старт настоящего приложения и переход из уведомления. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class BackgroundTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: NaSmenuApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `воркер выполняет напоминания, невыходы и автоподтверждение`() {
        val w = TestWorld()
        app.container = w.container
        val employer = w.employer()
        val worker = w.worker()
        val soon = w.shift(employer, w.draft(startsIn = 2))
        val booking = w.app.bookings.book(worker.id, soon.id)
        w.clock.set(soon.startsAt.minusMinutes(90)) // окно напоминания (за 2 ч)

        val result = runBlocking { TestListenableWorkerBuilder<MaintenanceWorker>(app).build().doWork() }
        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(w.app.notices.forUser(worker.id).any { it.kind == NoticeKind.REMINDER })

        w.clock.set(soon.startsAt.plusMinutes(61))
        runBlocking { TestListenableWorkerBuilder<MaintenanceWorker>(app).build().doWork() }
        assertEquals(BookingStatus.NO_SHOW, w.app.bookings.require(booking.id).status)
    }

    @Test
    fun `планировщик WorkManager - уникальные задачи и отмена`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context, Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        val wm = WorkManager.getInstance(context)
        val scheduler = WorkManagerScheduler(context)
        val now = START
        scheduler.schedulePeriodic()
        scheduler.scheduleAt("b1-remind", now.plusMinutes(30), now)
        scheduler.scheduleAt("b1-remind", now.plusMinutes(40), now) // замена, не дубль
        assertEquals(1, wm.getWorkInfosForUniqueWork("${WorkManagerScheduler.TAG}:b1-remind").get().size)
        assertEquals(WorkInfo.State.ENQUEUED, wm.getWorkInfosForUniqueWork(WorkManagerScheduler.PERIODIC).get().single().state)
        scheduler.cancel("b1-remind")
        assertEquals(WorkInfo.State.CANCELLED, wm.getWorkInfosForUniqueWork("${WorkManagerScheduler.TAG}:b1-remind").get().single().state)
    }

    @Test
    fun `настоящий запуск приложения показывает знакомство`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitText("Ищу подработку")
            rule.waitText("Посмотреть на демо-данных")
        }
    }

    @Test
    fun `переход из уведомления открывает аккаунт и смену`() {
        val core = app.container.app
        val worker = core.users.registerWorker(WorkerForm("Анна Ковальчук", "01.01.1995", "+79780000001", "Симферополь", DemoSeeder.demoInn12(9), true))
        core.demo.seed()
        val shift = core.shifts.listOpen("Симферополь").first()
        val intent = Intent(app, MainActivity::class.java)
            .putExtra(Notifier.EXTRA_USER_ID, worker.id)
            .putExtra(Notifier.EXTRA_SHIFT_ID, shift.id)
        ActivityScenario.launch<MainActivity>(intent).use {
            rule.waitText(shift.title)
            rule.waitText("Записаться", substring = true)
        }
        assertEquals(worker.id, app.container.session.activeUserId.value)
    }
}
