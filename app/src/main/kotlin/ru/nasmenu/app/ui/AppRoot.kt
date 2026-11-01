package ru.nasmenu.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.admin.AdminGate
import ru.nasmenu.app.ui.admin.AdminHome
import ru.nasmenu.app.ui.components.Loading
import ru.nasmenu.app.ui.employer.EmployerHome
import ru.nasmenu.app.ui.onboarding.Onboarding
import ru.nasmenu.app.ui.worker.WorkerHome
import ru.nasmenu.core.model.User

/** Переход из уведомления: открыть аккаунт [userId] и, если есть, смену [shiftId]. */
data class DeepLink(val userId: Long, val shiftId: Long?)

/** Общие действия, доступные из любого режима. */
class RootActions(
    val openAdmin: () -> Unit,
    val consumeLink: () -> Unit,
)

/**
 * Корень интерфейса: выбирает режим по активному аккаунту устройства —
 * знакомство, исполнитель, работодатель или администратор.
 */
@Composable
fun AppRoot(container: AppContainer, deepLink: MutableStateFlow<DeepLink?>) {
    val snackbar = remember { SnackbarHostState() }
    CompositionLocalProvider(LocalContainer provides container, LocalSnackbar provides snackbar) {
        val session = container.session
        val activeId by session.activeUserId.collectAsStateWithLifecycle()
        val adminUnlocked by session.adminUnlocked.collectAsStateWithLifecycle()
        val link by deepLink.collectAsStateWithLifecycle()
        var adminRequested by rememberSaveable { mutableStateOf(false) }

        // Уведомление другого аккаунта устройства — сначала переключаемся на него.
        LaunchedEffect(link) {
            val target = link ?: return@LaunchedEffect
            adminRequested = false
            if (target.userId != session.activeUserId.value) {
                val exists = withContext(Dispatchers.IO) { container.app.users.get(target.userId) != null }
                if (exists) session.switchTo(target.userId) else deepLink.value = null
            }
        }

        // Текущий аккаунт перечитывается при любом изменении данных (блокировка, проверка компании).
        val currentFlow = remember(activeId) {
            container.refresh.map { Ui.Ready(activeId?.let { container.app.users.get(it) }) }.flowOn(Dispatchers.IO)
        }
        val current by currentFlow.collectAsStateWithLifecycle<Ui<User?>>(Ui.Loading)

        val actions = remember(deepLink) {
            RootActions(openAdmin = { adminRequested = true }, consumeLink = { deepLink.value = null })
        }

        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val state = current
            when {
                adminUnlocked -> AdminHome(onExit = { session.lockAdmin(); adminRequested = false })
                adminRequested -> AdminGate(onClose = { adminRequested = false })
                state is Ui.Ready -> {
                    val user = state.value
                    when {
                        user == null -> Onboarding(actions)
                        else -> key(user.id) {
                            NotificationPermission()
                            val pending = link?.takeIf { it.userId == user.id }
                            if (user.isWorker) WorkerHome(user, pending, actions) else EmployerHome(user, pending, actions)
                        }
                    }
                }
                else -> Loading()
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 80.dp),
            )
        }
    }
}

/** Один раз просим разрешение на уведомления (Android 13+), когда появился первый аккаунт. */
@Composable
private fun NotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val session = LocalContainer.current.session
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (!session.notificationsAsked) {
            session.notificationsAsked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
