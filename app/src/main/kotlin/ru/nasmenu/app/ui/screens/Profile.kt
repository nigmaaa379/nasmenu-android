package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.CityPicker
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.ToggleRow
import ru.nasmenu.app.ui.design.semanticsHeading
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate

/** Профиль: анкета чеком, настройки уведомлений и города, выход и удаление аккаунта. */
@Composable
fun ProfileScreen(app: AppModel, env: AppEnvironment) {
    val profile = app.profile ?: return
    var showDelete by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    val appScope = LocalAppScope.current
    GroundScreen(title = "Профиль") {
        if (app.isDemo) {
            item { InfoNote("Демо-режим: данные выдуманные и не уходят на сервер.", icon = SIcons.demo, tone = StatusTone.ACCENT) }
        }
        item { ProfileReceipt(profile, app.me?.telegramId) }
        item { SignInMethods(app) }
        item { Settings(app, profile) }
        item {
            PaperCard {
                CardSectionTitle("Аккаунт")
                AsyncButton(if (app.isDemo) "Выйти из демо" else "Выйти", action = { app.signOut() }, kind = ButtonKind.OUTLINE,
                    icon = SIcons.logout, modifier = Modifier.fillMaxWidth())
                if (!app.isDemo) {
                    SmenaButton("Сервер: ${env.serverHost}", onClick = { showServer = true }, kind = ButtonKind.OUTLINE, compact = true,
                        icon = SIcons.server)
                }
                SmenaButton("Удалить аккаунт", onClick = { showDelete = true }, kind = ButtonKind.DANGER, compact = true, icon = SIcons.trash)
            }
        }
        item { LegalLinks(env) }
        item {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SText("НаСмену ${env.appVersion}", TextRole.CAPTION, color = Theme.colors.onGroundDim)
                SText("Шрифт Martian Mono — SIL Open Font License 1.1", TextRole.CAPTION, color = Theme.colors.onGroundDim)
            }
        }
    }
    if (showDelete) {
        ConfirmDialog(
            "Удалить аккаунт?",
            "Анкета, телефон и ИНН будут удалены. Активные записи отменятся. Это нельзя отменить.",
            "Удалить аккаунт и данные", "Отмена",
            onConfirm = { appScope.launch { app.deleteAccount() } },
            onDismiss = { showDelete = false },
        )
    }
    if (showServer) ServerSettingsSheet(app, env) { showServer = false }
}

@Composable
private fun Settings(app: AppModel, profile: Profile) {
    val scope = rememberCoroutineScope()
    // Локальные значения, чтобы переключатель и город менялись сразу; при ошибке вернутся к профилю.
    var city by remember(profile.city) { mutableStateOf(profile.city) }
    var notifyNew by remember(profile.notifyNew) { mutableStateOf(profile.notifyNew) }
    PaperCard {
        CardSectionTitle("Настройки")
        app.meta?.let { meta ->
            FormField(if (profile.isWorker) "Город для смен" else "Город компании") {
                CityPicker(meta, city, onSelect = { selected ->
                    if (selected != profile.city && selected.isNotEmpty()) {
                        city = selected
                        scope.launch { if (!app.updateProfile(ProfileUpdate(city = selected))) city = app.profile?.city ?: profile.city }
                    }
                })
            }
        }
        if (profile.isWorker) {
            ToggleRow(notifyNew, onChange = { value ->
                notifyNew = value
                scope.launch {
                    if (!app.updateProfile(ProfileUpdate(notifyNew = value))) notifyNew = app.profile?.notifyNew ?: profile.notifyNew
                }
            }) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SText("Новые смены в моём городе", TextRole.CALLOUT, color = Theme.colors.ink)
                    SText(if (app.me?.telegramId != null) "Бот пришлёт сообщение в Telegram"
                        else "Нужен Telegram — привяжите его в «Способах входа»", TextRole.CAPTION, color = Theme.colors.inkSoft)
                }
            }
        }
    }
}

/** Способы входа аккаунта: список с отвязкой и кнопки, чтобы добавить остальные включённые на сервере. */
@Composable
private fun SignInMethods(app: AppModel) {
    val me = app.me ?: return
    val context = LocalContext.current
    val appScope = LocalAppScope.current
    var unlinking: Identity? by remember { mutableStateOf(null) }
    var otpChannel: OtpChannel? by remember { mutableStateOf(null) }
    var linkTelegram by remember { mutableStateOf(false) }
    val c = Theme.colors
    PaperCard {
        CardSectionTitle("Способы входа")
        me.identities.forEach { identity ->
            val method = AuthMethod.of(identity.provider)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(method?.icon() ?: SIcons.key, contentDescription = null, tint = c.ink, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SText(identity.title.ifEmpty { method?.title ?: identity.provider }, TextRole.CALLOUT, color = c.ink)
                    if (identity.display.isNotEmpty()) SText(identity.display, TextRole.CAPTION, color = c.inkSoft)
                }
                if (identity.removable && me.identities.size > 1) {
                    SmenaButton("Отвязать", onClick = { unlinking = identity }, kind = ButtonKind.OUTLINE, compact = true)
                }
            }
        }
        val missing = app.authMethods.filter { !me.hasIdentity(it.wire) }
        if (missing.isNotEmpty()) {
            DashedDivider()
            SText("Добавьте запасной способ — войдёте, даже если потеряете доступ к одному из них.", TextRole.CAPTION, color = c.inkSoft)
            missing.forEach { method ->
                val label = method.linkLabel()
                when {
                    method == AuthMethod.TELEGRAM -> SmenaButton(label, onClick = { linkTelegram = true }, kind = ButtonKind.OUTLINE,
                        compact = true, icon = method.icon())
                    method.isOAuth -> AsyncButton(label, action = {
                        app.beginOAuth(method, linking = true)?.let { url -> openAuthPage(context, url) }
                    }, kind = ButtonKind.OUTLINE, compact = true, icon = method.icon())
                    method.otpChannel != null -> SmenaButton(label, onClick = { otpChannel = method.otpChannel }, kind = ButtonKind.OUTLINE,
                        compact = true, icon = method.icon())
                }
            }
        }
        app.pendingOAuth?.takeIf { it.linking }?.let { pending ->
            InfoNote("Подтвердите привязку на странице ${pending.method.title} — приложение откроется само.", icon = SIcons.key)
        }
    }
    unlinking?.let { identity ->
        ConfirmDialog(
            "Отвязать ${identity.title.ifEmpty { identity.provider }}?",
            "Входить этим способом больше не получится. Аккаунт, анкета и смены останутся.",
            "Отвязать", "Отмена",
            onConfirm = { appScope.launch { app.unlink(identity) } },
            onDismiss = { unlinking = null },
        )
    }
    otpChannel?.let { channel -> OtpSheet(app, channel, linking = true) { otpChannel = null } }
    if (linkTelegram) TelegramLinkSheet(app) { linkTelegram = false }
}

/** Документы на сайте сервера: те же ссылки указаны в карточках App Store, Google Play и RuStore. */
@Composable
private fun LegalLinks(env: AppEnvironment) {
    val uri = LocalUriHandler.current
    val base = env.serverUrl.trimEnd('/')
    fun open(path: String) {
        runCatching { uri.openUri("$base/legal/$path") }
    }
    PaperCard {
        CardSectionTitle("Документы")
        SmenaButton("Политика конфиденциальности", onClick = { open("privacy") }, kind = ButtonKind.OUTLINE, compact = true,
            icon = SIcons.document)
        SmenaButton("Пользовательское соглашение", onClick = { open("terms") }, kind = ButtonKind.OUTLINE, compact = true,
            icon = SIcons.document)
    }
}

/** Анкета чеком: имя, телефон, город, ИНН, рейтинг, штрафы или статус проверки. */
@Composable
private fun ProfileReceipt(profile: Profile, telegramId: Long?) {
    val c = Theme.colors
    ReceiptCard {
        ReceiptTitle(if (profile.isWorker) "Исполнитель" else "Компания")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SText(profile.displayName, TextRole.TITLE, color = c.ink, modifier = Modifier.semanticsHeading())
            if (profile.isEmployer) SText("Контакт: ${profile.fullName}", TextRole.CAPTION, color = c.inkSoft)
        }
        DashedDivider()
        LeaderRow("Телефон", Format.phone(profile.phone), icon = SIcons.phone)
        LeaderRow("Город", profile.city, icon = SIcons.pin)
        LeaderRow("ИНН", profile.innMasked, icon = SIcons.document)
        LeaderRow("Рейтинг", Format.rating(profile.rating, profile.ratingCount), icon = SIcons.star)
        if (telegramId != null) LeaderRow("Telegram ID", telegramId.toString(), icon = SIcons.telegram)
        DoubleRule()
        if (profile.isWorker) {
            LeaderRow("Штрафы", icon = SIcons.warning) {
                SText("${profile.strikes} из ${profile.maxStrikes}", TextRole.BODY_BOLD, color = if (profile.strikes > 0) c.negative else c.ink)
            }
        } else {
            LeaderRow("Проверка компании", icon = SIcons.verified) {
                if (profile.verified) MarkedText("Пройдена", TextRole.BODY_BOLD) else SText("На проверке", TextRole.BODY_BOLD, color = c.ink)
            }
        }
        if (profile.blocked) {
            InfoNote("Аккаунт заблокирован. Напишите в поддержку бота, чтобы разобраться.", icon = SIcons.lock, tone = StatusTone.NEGATIVE)
        }
    }
}
