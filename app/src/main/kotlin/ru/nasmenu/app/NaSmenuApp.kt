package ru.nasmenu.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Приложение. WorkManager инициализируется по требованию через [Configuration.Provider]
 * (стандартный инициализатор отключён в манифесте) — так запуск быстрее и предсказуем в тестах.
 */
class NaSmenuApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        internal set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.INFO else Log.WARN).build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        scope.launch {
            runCatching { container.replanAll() }.onFailure { Log.w("NaSmenu", "replan failed", it) }
            runCatching { container.app.maintenance.tick() }.onFailure { Log.w("NaSmenu", "tick failed", it) }
        }
    }
}
