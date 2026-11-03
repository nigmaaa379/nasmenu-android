package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.LoginModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ContentMaxWidth
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.GroundAlert
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.MetaLine
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.TickRow
import ru.nasmenu.app.ui.design.Wordmark
import ru.nasmenu.app.ui.design.semanticsHeading
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.LoginStart
import ru.nasmenu.core.model.OtpChannel
import java.time.Instant

private val nbsp = Format.NBSP

/**
 * Вход: способы, которые включил сервер — Telegram-бот, код на почту или по SMS, Яндекс ID, VK ID.
 * Аккаунт один: позже в профиле можно привязать остальные способы.
 */
@Composable
fun LoginScreen(app: AppModel, env: AppEnvironment) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val model = remember { LoginModel(app.api, scope, now = app.now) { app.didSignIn() } }
    var showServer by remember { mutableStateOf(false) }
    var showDemo by remember { mutableStateOf(false) }
    var otpChannel: OtpChannel? by remember { mutableStateOf(null) }
    DisposableEffect(model) { onDispose { model.cancel() } }

    fun open(start: LoginStart) = openTelegram(context, start)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.padding(horizontal = Theme.gutter).padding(bottom = 32.dp).widthIn(max = ContentMaxWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Wordmark()
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showServer = true }, modifier = Modifier.size(48.dp)) {
                    Icon(SIcons.server, contentDescription = "Адрес сервера", tint = Theme.colors.onGround)
                }
            }
            Hero(app)
            val pending = app.pendingOAuth
            when {
                model.state is LoginModel.State.Waiting -> (model.state as LoginModel.State.Waiting).let { state ->
                    WaitingTicket(state.login, app.meta?.botUsername, app.now, open = { open(state.login) }, cancel = { model.cancel() })
                }
                app.isFinishingOAuth -> FinishingTicket()
                pending != null && !pending.linking -> BrowserTicket(pending.method.title,
                    reopen = { openAuthPage(context, pending.start.authorizeUrl) }, cancel = { app.cancelOAuth() })
                else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val problem = when (val state = model.state) {
                        LoginModel.State.Denied -> "Вход отклонён в боте. Если это были не вы — ничего делать не нужно."
                        LoginModel.State.Expired -> "Время на подтверждение вышло. Нажмите «Войти» ещё раз."
                        is LoginModel.State.Failed -> state.message
                        else -> null
                    }
                    if (problem != null) GroundAlert(problem, boxed = true)
                    val methods = app.authMethods
                    if (methods.isEmpty()) GroundAlert("Вход временно недоступен. Попробуйте позже.", boxed = true)
                    methods.forEach { method ->
                        when {
                            method == AuthMethod.TELEGRAM -> AsyncButton(method.signInLabel(), action = { model.start()?.let { open(it) } },
                                kind = ButtonKind.PAPER, icon = method.icon(), modifier = Modifier.fillMaxWidth())
                            method.isOAuth -> AsyncButton(method.signInLabel(),
                                action = { app.beginOAuth(method)?.let { url -> openAuthPage(context, url) } },
                                kind = ButtonKind.PAPER, icon = method.icon(), modifier = Modifier.fillMaxWidth())
                            method.otpChannel != null -> SmenaButton(method.signInLabel(), onClick = { otpChannel = method.otpChannel },
                                kind = ButtonKind.PAPER, icon = method.icon(), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    SmenaButton("Посмотреть демо", onClick = { showDemo = true }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
                }
            }
            SText("Для исполнителей бесплатно. Аккаунт один — входите любым удобным способом.", TextRole.CAPTION,
                color = Theme.colors.onGroundDim)
            ExampleTicket()
        }
    }
    if (showDemo) DemoRolePicker(app) { showDemo = false }
    if (showServer) ServerSettingsSheet(app, env) { showServer = false }
    otpChannel?.let { channel -> OtpSheet(app, channel) { otpChannel = null } }
}

/** Вход в браузере (Яндекс ID, VK ID): ждём возврата в приложение. */
@Composable
private fun BrowserTicket(title: String, reopen: () -> Unit, cancel: () -> Unit) {
    ReceiptCard {
        ReceiptTitle("Вход через $title")
        SText("Подтвердите вход на странице $title — приложение откроется само.", TextRole.BODY, color = Theme.colors.ink)
        DoubleRule()
        SmenaButton("Открыть страницу входа", onClick = reopen, kind = ButtonKind.INK, icon = SIcons.key, modifier = Modifier.fillMaxWidth())
        SmenaButton("Отмена", onClick = cancel, kind = ButtonKind.OUTLINE, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FinishingTicket() {
    ReceiptCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics(mergeDescendants = true) {}) {
            CircularProgressIndicator(color = Theme.colors.ink, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            SText("Входим…", TextRole.CALLOUT, color = Theme.colors.inkSoft)
        }
    }
}

@Composable
private fun Hero(app: AppModel) {
    val count = app.meta?.cities?.size ?: 0
    val cities = if (count > 0) Format.count(count, "город", "города", "городов") + " Крыма, ДНР и ЛНР" else "Крым, ДНР и ЛНР"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetaLine("Сменная подработка · $cities")
        SText("Смены рядом с${nbsp}домом. Оплата по${nbsp}СБП.", TextRole.DISPLAY, color = Theme.colors.onGround, uppercase = true,
            tracking = -0.6f, modifier = Modifier.semanticsHeading())
        SText("Склады, кафе, магазины, отели, стройка и сезонные работы. Записались, вышли на${nbsp}смену, получили деньги.",
            TextRole.BODY, color = Theme.colors.onGroundDim)
    }
}

/** Ожидание подтверждения в боте — чек с обратным отсчётом. */
@Composable
internal fun WaitingTicket(
    start: LoginStart,
    botUsername: String?,
    now: () -> Instant,
    open: () -> Unit,
    cancel: () -> Unit,
    linking: Boolean = false,
) {
    var tick by remember { mutableStateOf(now()) }
    LaunchedEffect(start.id) {
        while (true) {
            tick = now()
            delay(1_000)
        }
    }
    ReceiptCard {
        ReceiptTitle(if (linking) "Привязка Telegram" else "Вход через Telegram")
        val bot = botUsername?.takeIf { it.isNotEmpty() }?.let { " @$it" } ?: ""
        SText(if (linking) "Откройте бота$bot и подтвердите привязку. Приложение увидит это само."
            else "Откройте бота$bot и нажмите «Подтвердить вход». Приложение войдёт само.", TextRole.BODY, color = Theme.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics(mergeDescendants = true) {}) {
            CircularProgressIndicator(color = Theme.colors.ink, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            SText("Ждём подтверждения…", TextRole.CALLOUT, color = Theme.colors.inkSoft)
        }
        LeaderRow("Ссылка действует", Format.countdown(start.expiresAt, tick), icon = SIcons.timer)
        DoubleRule()
        SmenaButton("Открыть Telegram", onClick = open, kind = ButtonKind.INK, icon = SIcons.telegram, modifier = Modifier.fillMaxWidth())
        SmenaButton("Отмена", onClick = cancel, kind = ButtonKind.OUTLINE, modifier = Modifier.fillMaxWidth())
    }
}

/** Пример смены с лендинга: чек с этапами и суммой к выплате. */
@Composable
private fun ExampleTicket() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 6.dp).rotate(-1.2f).semantics { contentDescription = "Пример смены" }) {
        ReceiptCard {
            ReceiptTitle("Пример смены")
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText("Сборщик заказов · склад", TextRole.HEADLINE, color = Theme.colors.ink)
                SText("Симферополь, ул.${nbsp}Киевская, 1", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            LeaderRow("Вт 02.06 · 09:00–17:00", "8${nbsp}ч")
            DashedDivider()
            TickRow("Запись", "18:40", done = true)
            TickRow("Я на месте · 128${nbsp}м", "08:52", done = true)
            TickRow("Смена завершена", "17:04", done = true)
            TickRow("Подтверждено", "17:10", done = true)
            DoubleRule()
            ReceiptTotal("К выплате", Format.money(2500))
            SText("СБП · на номер из профиля, банк выбираете сами", TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
    }
}
