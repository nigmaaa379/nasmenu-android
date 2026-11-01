package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.ui.design.ActionSheet
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ContentMaxWidth
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.NoticeHost
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.Wordmark
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.model.Role
import kotlinx.coroutines.launch

/** Корень приложения: заставка, вход, регистрация, вкладки или экран ошибки — по фазе [AppModel]. */
@Composable
fun AppRoot(app: AppModel, env: AppEnvironment) {
    Box(Modifier.fillMaxSize().background(Theme.colors.ground)) {
        when (val phase = app.phase) {
            AppModel.Phase.Launching -> LaunchView()
            AppModel.Phase.SignedOut -> key(app.api) { LoginScreen(app, env) }
            AppModel.Phase.Registration -> key(app.api, app.me?.telegramId) { RegistrationScreen(app) }
            AppModel.Phase.Ready -> {
                val me = app.me
                val meta = app.meta
                if (me != null && meta != null) key(app.api, me.telegramId) { MainTabs(app, env) }
            }
            is AppModel.Phase.Failed -> FailureView(app, env, phase.message)
        }
        NoticeHost(app.notice, onDismiss = { app.notice = null }, modifier = Modifier.statusBarsPadding())
    }
}

@Composable
private fun LaunchView() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
            Wordmark(scale = 1.4f)
            CircularProgressIndicator(
                color = Theme.colors.onGround,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp).semantics { contentDescription = "Загрузка" },
            )
        }
    }
}

/** Сервер недоступен: повторить, посмотреть демо или сменить адрес. */
@Composable
private fun FailureView(app: AppModel, env: AppEnvironment, message: String) {
    var showDemo by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(Theme.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Wordmark()
            ErrorState(message) { app.retry() }
            SmenaButton("Посмотреть демо", onClick = { showDemo = true }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
            SmenaButton("Адрес сервера", onClick = { showServer = true }, kind = ButtonKind.GHOST, compact = true, icon = SIcons.server)
        }
    }
    if (showDemo) DemoRolePicker(app) { showDemo = false }
    if (showServer) ServerSettingsSheet(app, env) { showServer = false }
}

/** Выбор роли для демо-режима. */
@Composable
fun DemoRolePicker(app: AppModel, onDismiss: () -> Unit) {
    val scope = LocalAppScope.current
    ActionSheet(
        title = "Демо-режим",
        message = "Данные выдуманные и хранятся только на телефоне. Telegram и сервер не нужны.",
        options = listOf(
            "Как исполнитель" to { scope.launch { app.enterDemo(Role.WORKER) }; Unit },
            "Как работодатель" to { scope.launch { app.enterDemo(Role.EMPLOYER) }; Unit },
            "С регистрации" to { scope.launch { app.enterDemo(null) }; Unit },
        ),
        onDismiss = onDismiss,
    )
}
