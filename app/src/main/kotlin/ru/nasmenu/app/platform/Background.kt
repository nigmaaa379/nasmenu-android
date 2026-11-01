package ru.nasmenu.app.platform

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.nasmenu.app.NaSmenuApp
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Планирование фоновых проверок: напоминания, невыходы, автоподтверждение. */
interface BackgroundScheduler {
    /** Периодическая проверка раз в 15 минут (минимум Android) — переживает перезагрузку. */
    fun schedulePeriodic()

    /** Точная разовая проверка к моменту [at] — например, к напоминанию за 2 часа до смены. */
    fun scheduleAt(key: String, at: LocalDateTime, now: LocalDateTime)

    fun cancel(key: String)

    object None : BackgroundScheduler {
        override fun schedulePeriodic() = Unit
        override fun scheduleAt(key: String, at: LocalDateTime, now: LocalDateTime) = Unit
        override fun cancel(key: String) = Unit
    }
}

class WorkManagerScheduler(private val context: Context) : BackgroundScheduler {
    private val wm get() = WorkManager.getInstance(context)

    override fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(15, TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun scheduleAt(key: String, at: LocalDateTime, now: LocalDateTime) {
        val delay = Duration.between(now, at).coerceAtLeast(Duration.ZERO)
        val request = OneTimeWorkRequestBuilder<MaintenanceWorker>()
            .setInitialDelay(delay.seconds, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        wm.enqueueUniqueWork("$TAG:$key", ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel(key: String) {
        wm.cancelUniqueWork("$TAG:$key")
    }

    companion object {
        const val PERIODIC = "nasmenu.maintenance"
        const val TAG = "nasmenu.at"
    }
}

/** Фоновый проход бизнес-правил. Сами уведомления создаёт ядро, показывает их [Notifier]. */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as? NaSmenuApp ?: return@withContext Result.failure()
        try {
            val report = app.container.app.maintenance.tick()
            if (report.any) Log.i("NaSmenu", "maintenance: $report")
            Result.success()
        } catch (e: Exception) {
            Log.e("NaSmenu", "maintenance failed", e)
            Result.retry()
        }
    }
}
