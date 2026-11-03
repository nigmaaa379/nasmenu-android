package ru.nasmenu.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.feature.TariffsModel
import ru.nasmenu.app.feature.TeamModel
import ru.nasmenu.app.feature.WorkerTeamsModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.Stepper
import ru.nasmenu.app.ui.design.ToggleRow
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.BusinessText
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.HireOffer
import ru.nasmenu.core.model.HireStatus
import ru.nasmenu.core.model.MemberStatus
import ru.nasmenu.core.model.Autopay
import ru.nasmenu.core.model.Subscription
import ru.nasmenu.core.model.Tariff
import ru.nasmenu.core.model.TeamMember
import ru.nasmenu.core.model.WorkerLevel
import ru.nasmenu.core.model.WorkerTeam

// region Тарифы

/** Тариф компании: текущий, сравнение «Старт / Бизнес / Сеть», переход с предпросмотром списания. */
@Composable
fun TariffsScreen(state: MainTabsState) {
    val model = state.tariffs
    LaunchedEffect(model) { model.load() }
    GroundScreen(
        title = "Тариф",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        val data = model.state
        val error = model.errorMessage
        when {
            data != null -> {
                item(key = "current") { CurrentTariff(data.current, data.balance, data.vatPct, data.autopay) }
                if (data.enabled && (data.autopay.available || data.autopay.enabled)) {
                    item(key = "autopay") { AutopayCard(data.autopay, onChange = { model.setAutopay(it) }) }
                }
                if (!data.enabled) {
                    item(key = "flat") { InfoNote("Тарифы пока не подключены: действует единая комиссия сервиса.") }
                }
                item(key = "compare") { SectionHeading("Тарифы", Modifier.padding(top = 6.dp)) }
                items(data.tariffs, key = { "tariff-${it.code}" }) { tariff ->
                    TariffCard(tariff, current = model.isCurrent(tariff), enabled = data.enabled, freeHireHours = data.freeHireHours,
                        onChoose = { model.choose(tariff) })
                }
                item(key = "extras") {
                    InfoNote(
                        "Цены без НДС ${BusinessText.percent(data.vatPct)}. Тариф оплачивается с баланса компании на " +
                            "${Format.count(data.periodDays, "день", "дня", "дней")}. Первые ${data.newPairShifts} смены исполнителя " +
                            "у вас — по ставке новой пары, дальше — по ставке своей команды. Перевод в штат бесплатный после " +
                            "${data.freeHireHours}${Format.NBSP}ч совместной работы. Опции: «Срочно» — ${Format.money(data.extras.urgentFee)}, " +
                            "страховка — ${Format.money(data.extras.insuranceFee)} за человека.",
                        icon = SIcons.ruble,
                    )
                }
            }
            error != null -> item(key = "error") { ErrorState(error) { model.load() } }
            else -> item(key = "loading") { LoadingState() }
        }
    }
    val pending = model.pending
    val preview = model.preview
    if (pending != null && preview != null) TariffSheet(model, pending)
}

@Composable
private fun CurrentTariff(sub: Subscription, balance: Int, vatPct: Double, autopay: Autopay) {
    ReceiptCard {
        ReceiptTitle("Ваш тариф")
        LeaderRow("Тариф", BusinessText.current(sub), icon = SIcons.company)
        LeaderRow("Комиссия новой пары", BusinessText.percent(sub.newPct), icon = SIcons.people)
        LeaderRow("Своя команда", BusinessText.percent(sub.teamPct), icon = SIcons.star)
        LeaderRow("Гарантия выхода", if (sub.guaranteeIncluded) "Включена" else "+${BusinessText.percent(sub.guaranteePct)}", icon = SIcons.shield)
        if (sub.price > 0) LeaderRow("Стоимость", "${Format.money(sub.priceWithVat)} с НДС", icon = SIcons.calendar)
        DoubleRule()
        ReceiptTotal("Баланс", Format.money(balance))
        val next = sub.nextTitle
        val until = sub.until
        if (next != null && until != null) {
            InfoNote("С ${Format.dayMonth(until)} — тариф «$next». Передумали — подключите «${sub.title}» снова.", icon = SIcons.calendar)
        } else if (until != null) {
            val card = autopay.card
            SText(
                if (autopay.enabled && card != null) {
                    "Продлится ${Format.dayMonth(until)} с баланса, а если не хватит — с карты ${card.title} " +
                        "(НДС ${BusinessText.percent(vatPct)})."
                } else {
                    "Продлится ${Format.dayMonth(until)} с баланса, если на нём хватит денег (НДС ${BusinessText.percent(vatPct)})."
                },
                TextRole.CAPTION, color = Theme.colors.inkSoft,
            )
        }
    }
}

/** Автопродление с карты: переключатель сразу уходит на сервер, при ошибке возвращается назад. */
@Composable
private fun AutopayCard(autopay: Autopay, onChange: suspend (Boolean) -> Boolean) {
    val scope = rememberCoroutineScope()
    var checked by remember(autopay.enabled) { mutableStateOf(autopay.enabled) }
    var busy by remember { mutableStateOf(false) }
    PaperCard {
        ToggleRow(checked, onChange = { value ->
            if (busy) return@ToggleRow
            checked = value
            busy = true
            scope.launch {
                try {
                    if (!onChange(value)) checked = autopay.enabled
                } finally {
                    busy = false
                }
            }
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText("Автопродление с карты", TextRole.CALLOUT, color = Theme.colors.ink)
                SText(BusinessText.autopayHint(autopay), TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
        }
    }
}

@Composable
private fun TariffCard(tariff: Tariff, current: Boolean, enabled: Boolean, freeHireHours: Int, onChoose: suspend () -> Unit) {
    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SText(tariff.title, TextRole.HEADLINE, color = Theme.colors.ink, modifier = Modifier.weight(1f))
            if (current) StatusBadge("Подключён", StatusTone.POSITIVE)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarkedText(BusinessText.price(tariff), TextRole.TOTAL)
            if (!tariff.isFree) SText("в месяц", TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
        if (tariff.audience.isNotEmpty()) SText(tariff.audience, TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft)
        DashedDivider()
        BusinessText.terms(tariff, freeHireHours).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SText("•", TextRole.CALLOUT, color = Theme.colors.inkSoft)
                SText(line, TextRole.CALLOUT, color = Theme.colors.ink)
            }
        }
        if (!current && enabled) {
            AsyncButton("Перейти на «${tariff.title}»", action = onChoose, kind = if (tariff.isFree) ButtonKind.OUTLINE else ButtonKind.PINK,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TariffSheet(model: TariffsModel, tariff: Tariff) {
    val scope = rememberCoroutineScope()
    val preview = model.preview ?: return
    SmenaSheet("Тариф «${tariff.title}»", onDismiss = { model.dismiss() }, closeLabel = "Отмена") { handle ->
        if (tariff.perPoint) {
            FormField("Точек", hint = "От 1 до ${tariff.maxPoints}") {
                Stepper(model.points, 1..tariff.maxPoints, onChange = { scope.launch { model.changePoints(it) } },
                    modifier = Modifier.padding(vertical = 4.dp)) {
                    SText(Format.count(model.points, "точка", "точки", "точек"), TextRole.BODY_BOLD, color = Theme.colors.ink)
                }
            }
        }
        LeaderRow("Спишется с баланса", Format.money(preview.charge), icon = SIcons.ruble)
        LeaderRow("На балансе", Format.money(preview.balance), icon = SIcons.bank)
        when {
            tariff.isFree -> InfoNote("«${tariff.title}» бесплатный. Если оплачен другой тариф, он действует до конца периода, " +
                "дальше — «${tariff.title}».", icon = SIcons.info)
            preview.charge > preview.balance -> InfoNote("Не хватает ${Format.money(preview.charge - preview.balance)}. " +
                "Пополните баланс по счёту в кошельке.", icon = SIcons.warning, tone = StatusTone.NEGATIVE)
            else -> InfoNote("Тариф подключится сразу на 30 дней; остаток оплаченного тарифа уже зачтён.", icon = SIcons.success,
                tone = StatusTone.POSITIVE)
        }
        AsyncButton("Подключить «${tariff.title}»", action = { if (model.confirm()) handle.dismiss() },
            enabled = tariff.isFree || preview.charge <= preview.balance, kind = ButtonKind.PINK, modifier = Modifier.fillMaxWidth())
    }
}

// endregion
// region Своя команда (компания)

/** Своя команда: код приглашения, состав с прогрессом до ставки команды и перевод в штат. */
@Composable
fun TeamScreen(state: MainTabsState) {
    val model = state.team
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var removeTarget by remember { mutableStateOf<TeamMember?>(null) }
    var hireTarget by remember { mutableStateOf<TeamMember?>(null) }
    var regenerate by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.load() }
    GroundScreen(
        title = "Своя команда",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        val team = model.team
        val error = model.errorMessage
        when {
            team != null -> {
                item(key = "code") {
                    ReceiptCard {
                        ReceiptTitle("Код команды")
                        SelectionContainer { MarkedText(team.code, TextRole.TOTAL, tracking = 2f) }
                        SText(BusinessText.TEAM_WHY, TextRole.CAPTION, color = Theme.colors.inkSoft)
                        if (team.teamPct != null && team.newPct != null) {
                            LeaderRow("Ставка команды", BusinessText.percent(team.teamPct ?: 0.0), icon = SIcons.star)
                            LeaderRow("Новая пара", BusinessText.percent(team.newPct ?: 0.0), icon = SIcons.people)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SmenaButton("Поделиться", onClick = {
                                val text = "Вступайте в нашу команду в «НаСмену»: ${team.inviteUrl.ifEmpty { team.code }} (код ${team.code})"
                                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                if (!Dial.open(context, Intent.createChooser(intent, "Пригласить в команду"))) {
                                    clipboard.setText(AnnotatedString(text))
                                    model.notice = Notice("Ссылка скопирована.")
                                }
                            }, kind = ButtonKind.PINK, compact = true, icon = SIcons.link)
                            SmenaButton("Скопировать", onClick = {
                                clipboard.setText(AnnotatedString(team.code))
                                model.notice = Notice("Код скопирован.")
                            }, kind = ButtonKind.OUTLINE, compact = true)
                        }
                        SmenaButton("Новый код", onClick = { regenerate = true }, kind = ButtonKind.GHOST, compact = true)
                    }
                }
                item(key = "members-title") {
                    SectionHeading("В команде · ${team.members.count { it.status == MemberStatus.ACTIVE }}", Modifier.padding(top = 6.dp))
                }
                if (team.members.isEmpty()) {
                    item(key = "empty") {
                        InfoNote("Пока никого. Отправьте код исполнителям, с которыми уже работаете, — их смены сразу пойдут по ставке команды.",
                            icon = SIcons.people)
                    }
                }
                items(team.members, key = { "member-${it.worker.id}" }) { member ->
                    MemberCard(member, team.teamPct, team.newPct, busy = model.busyId == member.worker.id,
                        onHire = { hireTarget = member }, onCancelOffer = { scope.launch { model.cancelOffer(member) } },
                        onRemove = { removeTarget = member })
                }
                item(key = "hire-note") { InfoNote(BusinessText.HIRE_WHY, icon = SIcons.document) }
            }
            error != null -> item(key = "error") { ErrorState(error) { model.load() } }
            else -> item(key = "loading") { LoadingState() }
        }
    }
    removeTarget?.let { member ->
        ConfirmDialog("Убрать ${member.worker.name} из команды?", "Новые смены пойдут по ставке новой пары, смены «для своей команды» он больше не увидит.",
            "Убрать", "Отмена", onConfirm = { scope.launch { model.remove(member) } }, onDismiss = { removeTarget = null })
    }
    if (regenerate) {
        ConfirmDialog("Выпустить новый код?", "Старый код и ссылка перестанут работать. Те, кто уже в команде, останутся.",
            "Новый код", "Отмена", onConfirm = { scope.launch { model.regenerateCode() } }, onDismiss = { regenerate = false }, destructive = false)
    }
    hireTarget?.let { member -> HireSheet(model, member) { hireTarget = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberCard(member: TeamMember, teamPct: Double?, newPct: Double?, busy: Boolean, onHire: () -> Unit,
                       onCancelOffer: () -> Unit, onRemove: () -> Unit) {
    val worker = member.worker
    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(worker.name, TextRole.BODY_BOLD, color = Theme.colors.ink)
                SText("★${Format.NBSP}${Format.rating(worker.rating, worker.ratingCount)} · ${BusinessText.source(member.source)}",
                    TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            BusinessText.level(worker.level)?.let { (title, tone) -> StatusBadge(title, tone) }
        }
        LeaderRow("Смен у вас", "${member.completed} · ${Format.hours(member.hours)}", icon = SIcons.finish)
        LeaderRow("Ставка", BusinessText.memberRate(member, teamPct, newPct), icon = SIcons.ruble)
        if (worker.phone.isNotEmpty()) LeaderRow("Телефон", Format.phone(worker.phone), icon = SIcons.phone)
        val offer = member.offer
        when {
            member.status == MemberStatus.HIRED -> InfoNote("Перешёл к вам в штат.", icon = SIcons.success, tone = StatusTone.POSITIVE)
            offer != null && offer.status == HireStatus.PENDING -> {
                InfoNote("Предложение о переходе в штат ждёт ответа" + (if (offer.fee > 0) " · ${Format.money(offer.fee)} в резерве" else "") + ".",
                    icon = SIcons.hourglass, tone = StatusTone.ACCENT)
                SmenaButton("Отозвать предложение", onClick = onCancelOffer, kind = ButtonKind.OUTLINE, compact = true, enabled = !busy)
            }
            else -> {
                LeaderRow("Перевод в штат", BusinessText.hirePrice(member), icon = SIcons.company)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmenaButton("Пригласить в штат", onClick = onHire, kind = ButtonKind.PAPER, compact = true, enabled = !busy, icon = SIcons.company)
                    SmenaButton("Убрать", onClick = onRemove, kind = ButtonKind.GHOST, compact = true, enabled = !busy, icon = SIcons.trash)
                }
            }
        }
    }
}

@Composable
private fun HireSheet(model: TeamModel, member: TeamMember, onClose: () -> Unit) {
    var message by remember { mutableStateOf("") }
    SmenaSheet("Перевод в штат", onDismiss = onClose, closeLabel = "Отмена") { handle ->
        SText(member.worker.name, TextRole.HEADLINE, color = Theme.colors.ink)
        LeaderRow("Плата за перевод", if (member.hireFee == 0) "Бесплатно" else "${Format.money(member.hireFee)} с НДС", icon = SIcons.ruble)
        LeaderRow("Часов вместе", Format.hours(member.hours), icon = SIcons.hourglass)
        FormField("Сообщение", hint = "Должность, график, зарплата — исполнитель увидит в приложении") {
            SmenaTextField(message, { message = it.take(500) }, placeholder = "Например, «Кладовщик, 5/2, от 65 000 ₽»", singleLine = false,
                minLines = 3, maxLines = 6, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        }
        InfoNote(if (member.hireFee > 0) "Плата спишется с баланса сейчас и вернётся, если исполнитель откажется или вы отзовёте предложение."
            else "Вы проработали вместе достаточно часов — перевод бесплатный.",
            icon = SIcons.info)
        AsyncButton("Отправить предложение", action = { if (model.offerHire(member, message)) handle.dismiss() }, kind = ButtonKind.PINK,
            modifier = Modifier.fillMaxWidth())
    }
}

// endregion
// region Исполнитель: уровень и команды

/** Уровень исполнителя, команды компаний, вступление по коду и предложения перейти в штат. */
@Composable
fun WorkerTeamsScreen(state: MainTabsState) {
    val model = state.workerTeams
    val scope = rememberCoroutineScope()
    var leaveTarget by remember { mutableStateOf<WorkerTeam?>(null) }
    var acceptTarget by remember { mutableStateOf<HireOffer?>(null) }
    LaunchedEffect(model) { model.load() }
    GroundScreen(
        title = "Уровень и команды",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        val error = model.errorMessage
        when {
            model.loaded -> {
                model.level?.let { level -> item(key = "level") { LevelCard(level) } }
                if (model.pendingOffers.isNotEmpty()) {
                    item(key = "offers-title") { SectionHeading("Приглашения в штат", Modifier.padding(top = 6.dp)) }
                    items(model.pendingOffers, key = { "offer-${it.id}" }) { offer ->
                        OfferCard(offer, onAccept = { acceptTarget = offer }, onDecline = { model.decide(offer, accept = false) })
                    }
                }
                item(key = "teams-title") { SectionHeading("Мои команды", Modifier.padding(top = 6.dp)) }
                if (model.teams.isEmpty()) item(key = "teams-empty") { InfoNote(BusinessText.WORKER_TEAMS_WHY, icon = SIcons.people) }
                items(model.teams, key = { "team-${it.employer.id}" }) { team ->
                    TeamRow(team, busy = model.busyId == team.employer.id) { leaveTarget = team }
                }
                item(key = "join") { JoinCard(model) }
            }
            error != null -> item(key = "error") { ErrorState(error) { model.load() } }
            else -> item(key = "loading") { LoadingState() }
        }
    }
    leaveTarget?.let { team ->
        ConfirmDialog("Выйти из команды «${team.employer.name}»?", "Смены «для своей команды» этой компании пропадут из ленты.",
            "Выйти", "Отмена", onConfirm = { scope.launch { model.leave(team) } }, onDismiss = { leaveTarget = null })
    }
    acceptTarget?.let { offer ->
        ConfirmDialog("Перейти в штат «${BusinessText.offerFrom(offer)}»?", BusinessText.HIRE_WHY, "Принять", "Отмена",
            onConfirm = { scope.launch { model.decide(offer, accept = true) } }, onDismiss = { acceptTarget = null }, destructive = false)
    }
}

@Composable
private fun LevelCard(level: WorkerLevel) {
    ReceiptCard {
        ReceiptTitle("Ваш уровень")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MarkedText(level.title, TextRole.TOTAL)
            BusinessText.level(level.code)?.let { (_, tone) -> StatusBadge("${level.completed} смен", tone) }
        }
        LeaderRow("Рейтинг", "★${Format.NBSP}${Format.rating(level.rating, level.ratingCount)}", icon = SIcons.star)
        LeaderRow("Без невыходов 60 дней", if (level.clean) "Да" else "Нет", icon = SIcons.verified)
        DashedDivider()
        level.perks.forEach { perk ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SText("✓", TextRole.CALLOUT, color = Theme.colors.positive)
                SText(perk, TextRole.CALLOUT, color = Theme.colors.ink)
            }
        }
        if (level.hint.isNotEmpty()) SText(level.hint + ".", TextRole.CAPTION, color = Theme.colors.inkSoft)
    }
}

@Composable
private fun OfferCard(offer: HireOffer, onAccept: () -> Unit, onDecline: suspend () -> Unit) {
    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SText(BusinessText.offerFrom(offer), TextRole.BODY_BOLD, color = Theme.colors.ink, modifier = Modifier.weight(1f))
            val (title, tone) = BusinessText.hireStatus(offer.status)
            StatusBadge(title, tone)
        }
        if (offer.message.isNotEmpty()) SText("«${offer.message}»", TextRole.CALLOUT, color = Theme.colors.ink)
        SText("Предложение от ${Format.dateTime(offer.createdAt)}. Компания предлагает трудовой договор.", TextRole.CAPTION,
            color = Theme.colors.inkSoft)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmenaButton("Принять", onClick = onAccept, kind = ButtonKind.PINK, compact = true, icon = SIcons.success)
            AsyncButton("Отказаться", action = onDecline, kind = ButtonKind.OUTLINE, compact = true)
        }
    }
}

@Composable
private fun TeamRow(team: WorkerTeam, busy: Boolean, onLeave: () -> Unit) {
    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(team.employer.name, TextRole.BODY_BOLD, color = Theme.colors.ink)
                SText("★${Format.NBSP}${Format.rating(team.employer.rating, team.employer.ratingCount)} · ${BusinessText.workerSource(team.source)}",
                    TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            SmenaButton("Выйти", onClick = onLeave, kind = ButtonKind.GHOST, compact = true, enabled = !busy)
        }
        LeaderRow("Смен у компании", "${team.completed} · ${Format.hours(team.hours)}", icon = SIcons.finish)
    }
}

@Composable
private fun JoinCard(model: WorkerTeamsModel) {
    PaperCard {
        CardSectionTitle("Вступить по коду")
        FormField("Код команды", hint = "8 символов — компания пришлёт его или ссылку") {
            SmenaTextField(model.code, { model.code = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' }.take(16) },
                placeholder = "ABCD2345",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done))
        }
        model.codeIssue?.let { FieldError(it) }
        AsyncButton("Вступить", action = { model.join() }, kind = ButtonKind.PAPER, icon = SIcons.people, modifier = Modifier.fillMaxWidth())
    }
}

// endregion
// region Карточки для профиля

/** Профиль компании: тариф и своя команда. */
@Composable
fun BusinessCard(sub: Subscription?, onTariffs: () -> Unit, onTeam: () -> Unit) {
    PaperCard {
        CardSectionTitle("Тариф и команда")
        if (sub != null) {
            LeaderRow("Тариф", BusinessText.current(sub), icon = SIcons.company)
            LeaderRow("Комиссия", "${BusinessText.percent(sub.newPct)} · команда ${BusinessText.percent(sub.teamPct)}", icon = SIcons.ruble)
        } else {
            SText("Сравните тарифы и пригласите своих исполнителей — их смены дешевле.", TextRole.CALLOUT, color = Theme.colors.ink)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmenaButton("Тарифы", onClick = onTariffs, kind = ButtonKind.PINK, compact = true, icon = SIcons.ruble)
            SmenaButton("Своя команда", onClick = onTeam, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.people)
        }
    }
}

/** Профиль исполнителя: уровень, команды и приглашения. */
@Composable
fun LevelEntryCard(level: WorkerLevel?, onOpen: () -> Unit) {
    PaperCard {
        CardSectionTitle("Уровень и команды")
        if (level != null) {
            LeaderRow("Уровень", level.title, icon = SIcons.star)
            if (level.hint.isNotEmpty()) SText(level.hint + ".", TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
        SmenaButton("Команды компаний", onClick = onOpen, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.people)
    }
}

// endregion
