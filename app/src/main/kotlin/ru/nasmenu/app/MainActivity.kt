package ru.nasmenu.app

import android.app.Application
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.screens.AppRoot
import ru.nasmenu.app.ui.theme.SmenaTheme
import ru.nasmenu.core.model.Role

/** Состояние приложения переживает пересоздание экрана; клиент API и сессия — общие. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    val env = AppEnvironment(application)
    val app: AppModel = AppModel(env.makeClient(), makeDemoApi = env::makeDemo)
    private var started = false

    init {
        env.onUnauthorized = { withContext(Dispatchers.Main) { app.sessionExpired() } }
    }

    /** Первый запуск: обычный старт или сразу демо (`--es smena.demo worker|employer|new`). */
    fun launch(demo: String?) {
        if (started) return
        started = true
        viewModelScope.launch {
            when (demo) {
                "worker" -> app.enterDemo(Role.WORKER)
                "employer" -> app.enterDemo(Role.EMPLOYER)
                "new" -> app.enterDemo(null)
                else -> app.start()
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    companion object {
        const val DEMO_EXTRA = "smena.demo"
    }

    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Синий фон и тёмный «корпус» панели вкладок — светлые значки системных панелей в обеих темах.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        // Запуск сразу в демо — только для отладочной сборки (скриншоты, ручные проверки), не для релиза.
        model.launch(if (BuildConfig.DEBUG) intent?.getStringExtra(DEMO_EXTRA) else null)
        setContent {
            SmenaTheme {
                CompositionLocalProvider(LocalAppScope provides model.viewModelScope) {
                    AppRoot(model.app, model.env)
                }
            }
        }
    }
}
