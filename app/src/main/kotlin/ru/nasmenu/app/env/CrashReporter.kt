package ru.nasmenu.app.env

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import ru.nasmenu.core.domain.CrashQueue
import ru.nasmenu.core.domain.CrashReports
import ru.nasmenu.core.model.CrashKind
import ru.nasmenu.core.net.SmenaApi
import java.io.File

/**
 * Свои отчёты о падениях, без сторонних SDK: необработанное исключение сохраняется в файл в момент сбоя,
 * ANR и нативные падения Android сообщает после перезапуска (Android 11+). При следующем запуске отчёты
 * уходят на сервер (`POST /api/v1/crashes`) и видны в Центре контроля. Личных данных в отчёте нет.
 */
object CrashReporter {
    private const val PREFS = "smena.crashes"
    private const val LAST_EXIT = "lastExitAt"
    private const val TRACE_MAX_CHARS = 64_000

    @Volatile
    private var installed = false

    fun queue(context: Context): CrashQueue = CrashQueue(File(context.applicationContext.filesDir, "crashes"))

    /** Перехват падений до первого экрана. Предыдущий обработчик (система, тестовый раннер) вызывается после записи. */
    fun install(context: Context) {
        if (installed || Build.FINGERPRINT == "robolectric") return
        installed = true
        val app = context.applicationContext
        val queue = queue(app)
        val version = appVersion(app)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                queue.save(CrashReports.fromThrowable(error, version, osVersion(), device(), System.currentTimeMillis(), thread.name))
            } catch (ignored: Throwable) {
                // отчёт не должен мешать системе закрыть приложение
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** ANR и нативные падения прошлых запусков: Android хранит причины завершения процесса. */
    fun collectExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val app = context.applicationContext
        val manager = app.getSystemService(ActivityManager::class.java) ?: return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(LAST_EXIT, 0L)
        val exits = try {
            manager.getHistoricalProcessExitReasons(null, 0, 10)
        } catch (e: Exception) {
            return
        }
        val queue = queue(app)
        val version = appVersion(app)
        exits.filter { it.timestamp > last }.forEach { info ->
            val kind = when (info.reason) {
                ApplicationExitInfo.REASON_ANR -> CrashKind.ANR
                ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashKind.NATIVE
                else -> return@forEach // Java-падения уже записал обработчик
            }
            val trace = if (kind == CrashKind.ANR) readTrace(info) else ""
            queue.save(CrashReports.fromExit(kind, info.description.orEmpty(), trace, version, osVersion(), device(), info.timestamp))
        }
        val newest = exits.maxOfOrNull { it.timestamp } ?: return
        if (newest > last) prefs.edit().putLong(LAST_EXIT, newest).apply()
    }

    /** Отправить накопленные отчёты; без связи они подождут следующего запуска. */
    suspend fun flush(context: Context, api: SmenaApi): Int =
        queue(context).flush(System.currentTimeMillis()) { report -> api.reportCrash(report) }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readTrace(info: ApplicationExitInfo): String = try {
        info.traceInputStream?.bufferedReader()?.use { reader ->
            val buffer = CharArray(TRACE_MAX_CHARS)
            var total = 0
            while (total < buffer.size) {
                val read = reader.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            String(buffer, 0, total)
        }.orEmpty()
    } catch (e: Exception) {
        ""
    }

    private fun appVersion(context: Context): String = try {
        AppEnvironment(context).appVersion
    } catch (e: Exception) {
        ""
    }

    private fun osVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    private fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
}
