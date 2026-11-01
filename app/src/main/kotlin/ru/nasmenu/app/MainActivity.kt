package ru.nasmenu.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.nasmenu.app.platform.Notifier
import ru.nasmenu.app.ui.AppRoot
import ru.nasmenu.app.ui.DeepLink
import ru.nasmenu.app.ui.theme.NaSmenuTheme

class MainActivity : ComponentActivity() {
    private val deepLink = MutableStateFlow<DeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as NaSmenuApp).container
        handle(intent)
        setContent {
            NaSmenuTheme {
                AppRoot(container, deepLink)
            }
        }
        // Пока приложение на экране — проверяем правила раз в минуту, как планировщик бота.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(Dispatchers.IO) { runCatching { container.app.maintenance.tick() } }
                    delay(60_000)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val userId = intent?.getLongExtra(Notifier.EXTRA_USER_ID, -1L)?.takeIf { it > 0 } ?: return
        val shiftId = intent.getLongExtra(Notifier.EXTRA_SHIFT_ID, -1L).takeIf { it > 0 }
        deepLink.value = DeepLink(userId, shiftId)
    }
}
