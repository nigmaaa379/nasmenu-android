package ru.nasmenu.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.LoginModel
import ru.nasmenu.app.feature.OtpModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.LoginStart
import ru.nasmenu.core.model.OtpChannel

/** Иконка способа входа. */
fun AuthMethod.icon() = when (this) {
    AuthMethod.TELEGRAM -> SIcons.telegram
    AuthMethod.EMAIL -> SIcons.mail
    AuthMethod.PHONE -> SIcons.phone
    AuthMethod.YANDEX, AuthMethod.VK, AuthMethod.APPLE -> SIcons.key
}

/** Подпись кнопки входа. */
fun AuthMethod.signInLabel() = when (this) {
    AuthMethod.TELEGRAM -> "Войти через Telegram"
    AuthMethod.EMAIL -> "Войти по почте"
    AuthMethod.PHONE -> "Войти по номеру телефона"
    AuthMethod.YANDEX -> "Войти с Яндекс ID"
    AuthMethod.VK -> "Войти через VK ID"
    AuthMethod.APPLE -> "Войти через Apple"
}

/** Подпись кнопки привязки в профиле. */
fun AuthMethod.linkLabel() = when (this) {
    AuthMethod.EMAIL -> "Добавить почту"
    AuthMethod.PHONE -> "Добавить телефон"
    else -> "Привязать $title"
}

/** Открыть страницу входа провайдера в браузере; возврат придёт ссылкой `nasmenu://auth`. */
fun openAuthPage(context: Context, url: String): Boolean =
    Dial.open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))

/** Открыть бота в приложении Telegram, а если его нет — в браузере. Открываются только ссылки Telegram. */
fun openTelegram(context: Context, start: LoginStart) {
    val links = listOf(start.appLink, start.deepLink).filter(SafeLinks::isTelegramLink)
    links.firstOrNull { Dial.open(context, Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
}

/**
 * Лист входа или привязки по коду: адрес → код из письма или SMS. Код из [OtpModel.codeLength] цифр
 * проверяется сам, как только введён полностью.
 */
@Composable
fun OtpSheet(app: AppModel, channel: OtpChannel, linking: Boolean = false, onDismiss: () -> Unit) {
    val model = remember(app.api, channel) {
        OtpModel(app.api, channel, linking = linking, now = app.now,
            initialDestination = if (channel == OtpChannel.PHONE && linking) app.profile?.phone.orEmpty() else "")
    }
    val appScope = LocalAppScope.current
    val c = Theme.colors
    val title = when {
        linking && channel == OtpChannel.EMAIL -> "Привязать почту"
        linking -> "Привязать телефон"
        channel == OtpChannel.EMAIL -> "Вход по почте"
        else -> "Вход по телефону"
    }
    SmenaSheet(title, onDismiss = onDismiss) { handle ->
        suspend fun verify() {
            when (val outcome = model.verify()) {
                OtpModel.Outcome.SignedIn -> {
                    handle.dismiss()
                    app.didSignIn()
                }
                is OtpModel.Outcome.Linked -> {
                    handle.dismiss()
                    app.didLink(outcome.identity)
                }
                null -> Unit
            }
        }
        val challenge = model.challenge
        if (challenge == null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            SText(
                if (model.isPhone) "Пришлём SMS с кодом. Новый номер — новый аккаунт, знакомый — вход в ваш."
                else "Пришлём письмо с кодом. Новый адрес — новый аккаунт, знакомый — вход в ваш.",
                TextRole.CALLOUT, color = c.inkSoft,
            )
            FormField(if (model.isPhone) "Номер телефона" else "Почта") {
                SmenaTextField(
                    model.destination,
                    onValueChange = { model.destination = it },
                    placeholder = if (model.isPhone) "+7 978 123-45-67" else "name@yandex.ru",
                    modifier = Modifier.focusRequester(focus),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (model.isPhone) KeyboardType.Phone else KeyboardType.Email,
                        imeAction = ImeAction.Send, autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onSend = { appScope.launch { model.send() } }),
                )
            }
            model.error?.let { FieldError(it) }
            AsyncButton("Получить код", action = { model.send() }, kind = ButtonKind.INK, enabled = !model.isBusy,
                modifier = Modifier.fillMaxWidth())
        } else {
            var tick by remember { mutableStateOf(app.now()) }
            LaunchedEffect(challenge.id) {
                while (true) {
                    tick = app.now()
                    delay(1_000)
                }
            }
            val focus = remember { FocusRequester() }
            LaunchedEffect(challenge.id) { runCatching { focus.requestFocus() } }
            SText("Код отправлен на ${challenge.maskedDestination}.", TextRole.CALLOUT, color = c.ink)
            FormField("Код из ${if (model.isPhone) "SMS" else "письма"}") {
                SmenaTextField(
                    model.code,
                    onValueChange = { value ->
                        model.updateCode(value)
                        if (model.code.length == model.codeLength && !model.isBusy) appScope.launch { verify() }
                    },
                    placeholder = "•".repeat(model.codeLength),
                    modifier = Modifier.focusRequester(focus),
                    textStyle = smena(TextRole.TITLE).copy(letterSpacing = smena(TextRole.TITLE).fontSize * 0.3f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { appScope.launch { verify() } }),
                )
            }
            model.error?.let { message ->
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { FieldError(message) }
            }
            AsyncButton(if (linking) "Привязать" else "Войти", action = { verify() }, kind = ButtonKind.INK,
                enabled = !model.isBusy, modifier = Modifier.fillMaxWidth())
            val wait = model.secondsUntilResend(tick)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (wait > 0) {
                    SText("Отправить код ещё раз можно через $wait с", TextRole.CAPTION, color = c.inkSoft)
                } else {
                    AsyncButton("Отправить код ещё раз", action = { model.resend() }, kind = ButtonKind.OUTLINE, compact = true,
                        enabled = !model.isBusy)
                }
                SmenaButton(if (model.isPhone) "Изменить номер" else "Изменить адрес", onClick = { model.editDestination() },
                    kind = ButtonKind.OUTLINE, compact = true)
            }
        }
    }
}

/** Привязка Telegram к аккаунту: бот подтверждает, приложение ждёт. Нужна для уведомлений бота. */
@Composable
fun TelegramLinkSheet(app: AppModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val appScope = LocalAppScope.current
    var close: (() -> Unit)? by remember { mutableStateOf(null) }
    val model = remember(app.api) {
        LoginModel(app.api, appScope, now = app.now, begin = { app.api.linkTelegram() },
            onLinked = { identity ->
                close?.invoke()
                app.didLink(identity)
            },
            onApproved = { close?.invoke() })
    }
    DisposableEffect(model) { onDispose { model.cancel() } }
    SmenaSheet("Привязать Telegram", onDismiss = onDismiss) { handle ->
        close = handle.dismiss
        when (val state = model.state) {
            is LoginModel.State.Waiting -> WaitingTicket(state.login, app.meta?.botUsername, app.now,
                open = { openTelegram(context, state.login) }, cancel = { model.cancel() }, linking = true)
            else -> {
                SText("Бот пришлёт уведомления о новых сменах и записях, а войти можно будет и через Telegram.",
                    TextRole.CALLOUT, color = Theme.colors.inkSoft)
                val problem = when (state) {
                    LoginModel.State.Denied -> "Привязка отклонена в боте."
                    LoginModel.State.Expired -> "Время на подтверждение вышло. Попробуйте ещё раз."
                    is LoginModel.State.Failed -> state.message
                    else -> null
                }
                problem?.let { FieldError(it) }
                AsyncButton("Открыть бота", action = { model.start()?.let { openTelegram(context, it) } }, kind = ButtonKind.INK,
                    icon = SIcons.telegram, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
