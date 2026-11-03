package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.CompanyFormModel
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.CityPicker
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.FieldError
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
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.ToggleRow
import ru.nasmenu.app.ui.design.semanticsHeading
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.Requisites
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.TaxInfo
import ru.nasmenu.core.model.TaxStatus
import ru.nasmenu.app.push.Notifications
import ru.nasmenu.app.push.PushSetup
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Профиль: анкета чеком, настройки уведомлений и города, выход и удаление аккаунта. */
@Composable
fun ProfileScreen(
    app: AppModel,
    env: AppEnvironment,
    onDocuments: () -> Unit = {},
    onOffer: () -> Unit = {},
    onSupport: () -> Unit = {},
    onTariffs: () -> Unit = {},
    onTeam: () -> Unit = {},
    onWorkerTeams: () -> Unit = {},
) {
    val profile = app.profile ?: return
    var showDelete by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    val appScope = LocalAppScope.current
    GroundScreen(title = "Профиль") {
        if (app.isDemo) {
            item { InfoNote("Демо-режим: данные выдуманные и не уходят на сервер.", icon = SIcons.demo, tone = StatusTone.ACCENT) }
        }
        item { ProfileReceipt(profile, app.me?.telegramId) }
        val tax = profile.tax
        if (profile.isWorker && tax != null) item { TaxCard(app, tax) }
        if (profile.isEmployer) item { CompanyCard(app, profile.company) }
        if (profile.isEmployer && app.meta?.pricing?.enabled == true) item { BusinessCard(profile.tariff, onTariffs, onTeam) }
        item { DocumentsCard(app, onDocuments, onOffer) }
        if (profile.isWorker && profile.level != null) item { LevelEntryCard(profile.level, onWorkerTeams) }
        item { SupportCard(app, onSupport) }
        if (PushSetup.configured && !app.isDemo) item { NotificationsCard() }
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
    var instant by remember(profile.instantPayouts) { mutableStateOf(profile.instantPayouts == true) }
    val pricing = app.meta?.pricing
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
            if (pricing != null && pricing.payoutDelayH > 0 && profile.instantPayouts != null) {
                ToggleRow(instant, onChange = { value ->
                    instant = value
                    scope.launch {
                        if (!app.updateProfile(ProfileUpdate(instantPayouts = value))) instant = app.profile?.instantPayouts == true
                    }
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        SText("Мгновенные выплаты", TextRole.CALLOUT, color = Theme.colors.ink)
                        SText(if (profile.level?.instantFree == true) "Бесплатно для уровня «Надёжный» — деньги сразу после подтверждения"
                            else "${ru.nasmenu.core.domain.BusinessText.percent(pricing.extras.instantPayoutPct)} от суммы — сразу; " +
                                "иначе бесплатно через ${pricing.payoutDelayH}${Format.NBSP}ч", TextRole.CAPTION, color = Theme.colors.inkSoft)
                    }
                }
            }
        }
    }
}

/** Статус самозанятого или ИП: без него смены не взять. Здесь же — «Мой налог» и повторная проверка. */
@Composable
private fun TaxCard(app: AppModel, tax: TaxInfo) {
    val c = Theme.colors
    val uri = LocalUriHandler.current
    var editInn by remember { mutableStateOf(false) }
    var inn by remember { mutableStateOf("") }
    PaperCard {
        CardSectionTitle("Статус самозанятого")
        LeaderRow("Статус", icon = SIcons.verified) {
            when (tax.status) {
                TaxStatus.CONFIRMED -> MarkedText(tax.formTitle ?: "Подтверждён", TextRole.BODY_BOLD)
                TaxStatus.NOT_REGISTERED -> SText("Не найден в ФНС", TextRole.BODY_BOLD, color = c.negative)
                TaxStatus.PENDING -> SText("Проверяем", TextRole.BODY_BOLD, color = c.ink)
                TaxStatus.ERROR -> SText("ФНС не ответила", TextRole.BODY_BOLD, color = c.ink)
            }
        }
        tax.ogrnip?.takeIf { it.isNotEmpty() }?.let { LeaderRow("ОГРНИП", it, icon = SIcons.document) }
        tax.checkedAt?.let { LeaderRow("Проверено", Format.dateTime(it), icon = SIcons.clock) }
        if (tax.message.isNotEmpty()) {
            InfoNote(tax.message, icon = if (tax.canBook) SIcons.success else SIcons.info, tone = when {
                tax.canBook -> StatusTone.POSITIVE
                tax.status == TaxStatus.NOT_REGISTERED -> StatusTone.NEGATIVE
                else -> StatusTone.NEUTRAL
            })
        }
        if (!tax.canBook) {
            if (tax.status == TaxStatus.NOT_REGISTERED && tax.myTaxUrl.startsWith("https://")) {
                SmenaButton("Открыть «Мой налог»", onClick = { runCatching { uri.openUri(tax.myTaxUrl) } }, kind = ButtonKind.PINK,
                    icon = SIcons.link, modifier = Modifier.fillMaxWidth())
            }
            if (editInn) {
                FormField("ИНН", hint = "12 цифр — как в «Мой налог»") {
                    SmenaTextField(inn, onValueChange = { inn = it }, placeholder = "123456789012",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
            AsyncButton("Проверить снова", action = {
                if (app.checkTax(inn.trim().takeIf { editInn && it.isNotEmpty() })) {
                    editInn = false
                    inn = ""
                }
            }, kind = ButtonKind.OUTLINE, icon = SIcons.verified, modifier = Modifier.fillMaxWidth())
            if (!editInn && tax.status == TaxStatus.NOT_REGISTERED) {
                SmenaButton("Исправить ИНН", onClick = { editInn = true }, kind = ButtonKind.GHOST, compact = true)
            }
        }
    }
}

/** Реквизиты компании: что попадёт в договор и акты; изменить — в листе с той же формой, что при регистрации. */
@Composable
private fun CompanyCard(app: AppModel, company: Company?) {
    val c = Theme.colors
    var editing by remember { mutableStateOf(false) }
    PaperCard {
        CardSectionTitle("Реквизиты")
        if (company == null) {
            InfoNote("Реквизиты не заполнены — без них компанию не проверить и договор с исполнителями не заключить.",
                icon = SIcons.warning, tone = StatusTone.NEGATIVE)
            SmenaButton("Заполнить реквизиты", onClick = { editing = true }, kind = ButtonKind.PINK, modifier = Modifier.fillMaxWidth())
        } else {
            SText(company.fullName, TextRole.BODY_BOLD, color = c.ink)
            LeaderRow("ИНН", company.inn, icon = SIcons.document)
            if (!company.isIndividual && company.kpp.isNotEmpty()) LeaderRow("КПП", company.kpp)
            LeaderRow(if (company.isIndividual) "ОГРНИП" else "ОГРН", company.ogrn)
            LeaderRow("Подписант", company.signatoryName, icon = SIcons.person)
            LeaderRow("Основание", company.signatoryBasisTitle.ifEmpty { company.signatoryBasis })
            LeaderRow("Банк", company.bankName, icon = SIcons.bank)
            LeaderRow("Р/с", Requisites.formatAccount(company.account))
            LeaderRow("Почта", company.docEmail, icon = SIcons.mail)
            InfoNote(
                if (company.fromRegistry) "Сверено с ЕГРЮЛ/ЕГРИП." else "Введено вручную — сверит администратор при проверке.",
                icon = if (company.fromRegistry) SIcons.verified else SIcons.info,
                tone = if (company.fromRegistry) StatusTone.POSITIVE else StatusTone.NEUTRAL,
            )
            SmenaButton("Изменить реквизиты", onClick = { editing = true }, kind = ButtonKind.OUTLINE, compact = true)
        }
    }
    if (editing) CompanySheet(app, company) { editing = false }
}

@Composable
private fun CompanySheet(app: AppModel, company: Company?, onClose: () -> Unit) {
    val meta = app.meta ?: return
    val model = remember { CompanyFormModel(app.api, meta.company, company, signatoryPrefill = app.profile?.fullName.orEmpty()) }
    SmenaSheet("Реквизиты", onDismiss = onClose, closeLabel = "Отмена") { handle ->
        CompanyFields(model)
        model.errorMessage?.let { FieldError(it) }
        AsyncButton("Сохранить", action = {
            model.save()?.let {
                app.update(it)
                app.notice = Notice("Реквизиты сохранены.")
                handle.dismiss()
            }
        }, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth())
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

/** Оферта, договоры и акты: статус оферты, сколько актов ждут подписи, переход к списку. */
@Composable
private fun DocumentsCard(app: AppModel, onDocuments: () -> Unit, onOffer: () -> Unit) {
    val me = app.me ?: return
    val offer = me.offer
    PaperCard {
        CardSectionTitle("Документы")
        when {
            offer == null -> Unit
            offer.needsAcceptance -> {
                InfoNote(ru.nasmenu.core.domain.DocumentText.OFFER_WHY, icon = SIcons.document, tone = StatusTone.ACCENT)
                SmenaButton("Принять оферту", onClick = onOffer, kind = ButtonKind.PINK, icon = SIcons.verified,
                    modifier = Modifier.fillMaxWidth())
            }
            offer.accepted -> LeaderRow("Оферта", icon = SIcons.verified) {
                MarkedText(offer.acceptedAt?.let { "Принята ${Format.dayMonth(it)}" } ?: "Принята", TextRole.BODY_BOLD)
            }
        }
        if (me.documentsAwaiting > 0) {
            LeaderRow("Ждут подписи", Format.count(me.documentsAwaiting, "акт", "акта", "актов"), icon = SIcons.hourglass)
        }
        SText("Договоры и акты по сменам${if (app.profile?.isEmployer == true) ", счета на пополнение" else ""} — в PDF.",
            TextRole.CAPTION, color = Theme.colors.inkSoft)
        SmenaButton("Все документы", onClick = onDocuments, kind = ButtonKind.OUTLINE, icon = SIcons.document,
            modifier = Modifier.fillMaxWidth())
    }
}

/** Поддержка: новые ответы и переход к обращениям. */
@Composable
private fun SupportCard(app: AppModel, onSupport: () -> Unit) {
    val unread = app.me?.supportUnread ?: 0
    PaperCard {
        CardSectionTitle("Поддержка")
        if (unread > 0) {
            LeaderRow("Новые ответы", icon = SIcons.support) {
                MarkedText(Format.count(unread, "ответ", "ответа", "ответов"), TextRole.BODY_BOLD)
            }
        }
        SText("Вопрос по оплате, смене или документам — напишите, ответ придёт уведомлением.", TextRole.CAPTION,
            color = Theme.colors.inkSoft)
        SmenaButton(if (unread > 0) "Открыть обращения" else "Написать в поддержку", onClick = onSupport,
            kind = if (unread > 0) ButtonKind.PINK else ButtonKind.OUTLINE, icon = SIcons.support, modifier = Modifier.fillMaxWidth())
    }
}

/** Пуши выключены в системе — подсказать, где включить. */
@Composable
private fun NotificationsCard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(Notifications.enabled(context)) }
    LifecycleResumeEffect(Unit) {
        enabled = Notifications.enabled(context)
        onPauseOrDispose { }
    }
    PaperCard {
        CardSectionTitle("Уведомления")
        LeaderRow("Пуш-уведомления", if (enabled) "Включены" else "Выключены", icon = SIcons.bell)
        if (!enabled) {
            SText("Без уведомлений можно пропустить запись на смену, оплату или ответ поддержки.", TextRole.CAPTION,
                color = Theme.colors.inkSoft)
            SmenaButton("Включить в настройках", onClick = {
                val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            }, kind = ButtonKind.OUTLINE, icon = SIcons.bell, modifier = Modifier.fillMaxWidth())
        }
    }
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
        CardSectionTitle("Правовая информация")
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
