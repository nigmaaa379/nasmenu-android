package ru.nasmenu.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.feature.RosterModel
import ru.nasmenu.app.ui.design.AddressRow
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DisputeNote
import ru.nasmenu.app.ui.design.DisputeSheet
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.EscrowRow
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.RateSheet
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.ShiftStatusBadge
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.StateMessage
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.TickRow
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.EscrowText
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.RosterActions
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.employerHint
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.EscrowRules
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.FundingStatus
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.WalletMeta
import ru.nasmenu.core.domain.FundingOption

/** Состав смены для работодателя: кто записался, подтверждение, невыход, оценка, отмена смены. */
@Composable
fun RosterScreen(route: Route.Roster, state: MainTabsState) {
    val app = state.app
    val model = remember(route.shift.id) { RosterModel(app.api, route.shift, app.rules, app.now, app.meta?.escrow ?: EscrowRules(), app.meta?.wallet ?: WalletMeta()) }
    val scope = LocalAppScope.current
    var rateTarget by remember { mutableStateOf<RosterEntry?>(null) }
    var noShowTarget by remember { mutableStateOf<RosterEntry?>(null) }
    var confirmCancel by remember { mutableStateOf(false) }
    var disputeTarget by remember { mutableStateOf<RosterEntry?>(null) }
    val context = LocalContext.current
    LaunchedEffect(model) { model.load() }
    LaunchedEffect(model.shift) { state.employerShifts.replace(model.shift) }
    // Страница оплаты открывается в браузере; после возврата в приложение проверяем, прошла ли оплата.
    LaunchedEffect(model.paymentUrl) {
        val url = model.paymentUrl ?: return@LaunchedEffect
        model.paymentUrl = null
        if (!SafeLinks.isPaymentUrl(url, allowAnyHttpsHost = BuildConfig.DEBUG)) {
            model.notice = Notice("Сервер вернул некорректную ссылку на оплату.", Notice.Style.ERROR)
            return@LaunchedEffect
        }
        if (!Dial.open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            model.notice = Notice("Не удалось открыть страницу оплаты — установите браузер.", Notice.Style.ERROR)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { model.refreshFunding() } }

    GroundScreen(
        title = "Смена №${model.shift.id}",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        item { Header(model, state) }
        if (model.funding != null) item { FundingCard(model) }
        item { SectionHeading("Состав", Modifier.padding(top = 6.dp)) }
        val error = model.errorMessage
        when {
            !model.hasLoaded -> item { LoadingState() }
            error != null && model.entries.isEmpty() -> item { ErrorState(error) { model.load() } }
            model.entries.isEmpty() -> item {
                StateMessage(SIcons.noShow, "Пока никто не записался",
                    "Исполнители видят смену в ленте. Мы пришлём уведомление, когда кто-то запишется.")
            }
            else -> items(model.entries, key = { it.id }) { entry ->
                RosterEntryCard(
                    entry, model.actions(entry), isBusy = model.busyId == entry.id,
                    confirm = { model.confirm(entry) },
                    noShow = { noShowTarget = entry },
                    rate = { rateTarget = entry },
                    dispute = { disputeTarget = entry },
                    now = app.now(),
                )
            }
        }
        if (model.canCancelShift) {
            item {
                SmenaButton("Отменить смену", onClick = { confirmCancel = true }, kind = ButtonKind.GHOST, icon = SIcons.cancelShift,
                    enabled = !model.isCancelling, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }

    rateTarget?.let { entry ->
        RateSheet("Оценка исполнителя", "Как отработал смену ${entry.worker.name}?", onRate = { model.rate(entry, it) },
            onDismiss = { rateTarget = null })
    }
    noShowTarget?.let { entry ->
        ConfirmDialog("Отметить невыход?",
            "${entry.worker.name} получит штраф. После ${app.rules.maxStrikes} штрафов аккаунт исполнителя блокируется.",
            "Не вышел на смену", "Отмена", onConfirm = { scope.launch { model.markNoShow(entry) } }, onDismiss = { noShowTarget = null })
    }
    disputeTarget?.let { entry ->
        val meta = app.meta
        if (meta != null) {
            DisputeSheet(
                subtitle = "${entry.worker.name}, смена «${model.shift.title}» ${Format.dayMonth(model.shift.startsAt)}.",
                reasons = meta.disputeReasons.employer, rules = meta.escrow,
                onSubmit = { reason, comment -> model.openDispute(entry, reason, comment) },
                onDismiss = { disputeTarget = null },
            )
        }
    }
    if (confirmCancel) {
        val refund = if (model.funding?.status == FundingStatus.FUNDED) " Оплата смены вернётся вам." else ""
        ConfirmDialog("Отменить смену?", "Записанные исполнители получат уведомление в Telegram. Смена исчезнет из ленты.$refund",
            "Отменить смену", "Не отменять", onConfirm = { scope.launch { model.cancelShift() } }, onDismiss = { confirmCancel = false })
    }
}

@Composable
private fun Header(model: RosterModel, state: MainTabsState) {
    val shift = model.shift
    val now = state.app.now()
    ReceiptCard {
        ReceiptTitle(shift.title)
        LeaderRow(Format.shiftWhen(shift.startsAt, shift.endsAt, now), Format.hours(shift.hours), icon = SIcons.clock)
        AddressRow(shift.address, maxLines = Int.MAX_VALUE)
        LeaderRow("Записались", "${shift.booked} из${Format.NBSP}${shift.slots}", icon = SIcons.people)
        LeaderRow("Оплата", Format.money(shift.pay), icon = SIcons.ruble)
        LeaderRow("Статус") { ShiftStatusBadge(shift, now) }
        val code = shift.checkinCode
        if (shift.status == ShiftStatus.OPEN && code != null) {
            DoubleRule()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardSectionTitle("Код прихода")
                SelectionContainer {
                    MarkedText(code, TextRole.NUMBER, tracking = 6f,
                        modifier = Modifier.semantics { contentDescription = "Код прихода ${code.toList().joinToString(" ")}" })
                }
                SText("Покажите или продиктуйте исполнителю, если геопозиция не сработала.", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
        }
    }
}

@Composable
private fun RosterEntryCard(
    entry: RosterEntry,
    actions: RosterActions,
    isBusy: Boolean,
    confirm: suspend () -> Unit,
    noShow: () -> Unit,
    rate: () -> Unit,
    dispute: () -> Unit,
    now: java.time.Instant,
) {
    val context = LocalContext.current
    val worker = entry.worker
    PaperCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(worker.name, TextRole.HEADLINE, color = Theme.colors.ink)
                SText("★${Format.NBSP}${Format.rating(worker.rating, worker.ratingCount)}${if (worker.strikes > 0) " · штрафов: ${worker.strikes}" else ""}",
                    TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            StatusBadge(entry.status, roster = true)
        }
        if (worker.level == ru.nasmenu.core.model.LevelCode.RELIABLE) StatusBadge("Надёжный", StatusTone.POSITIVE)
        if (entry.checkinAt != null || entry.checkoutAt != null) {
            TickRow("Пришёл", entry.checkinAt?.let(Format::time), done = entry.checkinAt != null)
            TickRow("Ушёл", entry.checkoutAt?.let(Format::time), done = entry.checkoutAt != null)
        }
        entry.escrow?.let { EscrowRow(it, it.employerHint(now)) }
        entry.dispute?.let { DisputeNote(it) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (actions.canConfirm) {
                val pays = entry.escrow?.status == EscrowStatus.HELD
                AsyncButton(if (pays) "Подтвердить и выплатить" else "Подтвердить смену", action = confirm, kind = ButtonKind.INK,
                    compact = true, icon = SIcons.verified, enabled = !isBusy)
            }
            val available = actions.noShowAvailableAt
            if (actions.canMarkNoShow) {
                SmenaButton("Не вышел", onClick = noShow, kind = ButtonKind.DANGER, compact = true, icon = SIcons.noShow, enabled = !isBusy)
            } else if (available != null) {
                SText("Отметить невыход можно после ${Format.time(available)}", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            if (actions.canDispute) {
                SmenaButton("Открыть спор", onClick = dispute, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.dispute, enabled = !isBusy)
            }
            if (actions.canRate) {
                SmenaButton("Оценить", onClick = rate, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.star, enabled = !isBusy)
            }
            if (Dial.uri(worker.phone) != null) {
                SmenaButton(Format.phone(worker.phone), onClick = { Dial.call(context, worker.phone) }, kind = ButtonKind.OUTLINE, compact = true,
                    icon = SIcons.phone, enabled = !isBusy)
            } else if (worker.phoneHidden) {
                SText(ru.nasmenu.core.domain.BusinessText.CONTACTS_HIDDEN, TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
        }
    }
}

/** Безопасная сделка: сколько внести, статус оплаты, кнопка оплаты. */
@Composable
private fun FundingCard(model: RosterModel) {
    val funding = model.funding ?: return
    val shift = model.shift
    ReceiptCard {
        ReceiptTitle("Оплата смены")
        LeaderRow("Статус") { StatusBadge(funding.status.title, funding.status.tone) }
        LeaderRow("Расчёт", EscrowText.fundingBreakdown(funding, shift), icon = SIcons.ruble)
        funding.breakdown?.takeIf { it.fee > 0 }?.let { b ->
            LeaderRow("Комиссия ${ru.nasmenu.core.domain.BusinessText.percent(b.commissionPct)}", Format.money(b.commission))
            if (b.guarantee > 0) LeaderRow("Гарантия выхода", Format.money(b.guarantee), icon = SIcons.shield)
            if (b.urgent > 0) LeaderRow("Срочно", Format.money(b.urgent), icon = SIcons.speed)
            if (b.insurance > 0) LeaderRow("Страховка", Format.money(b.insurance), icon = SIcons.verified)
            if (b.vat > 0) LeaderRow("НДС", Format.money(b.vat))
        }
        funding.feeCharged?.let { LeaderRow("Услуги по факту", Format.money(it), icon = SIcons.checkOutline) }
        funding.paidAt?.let { LeaderRow("Оплачена", Format.dateTime(it), icon = SIcons.calendar) }
        funding.refundedAmount?.takeIf { it > 0 }?.let { LeaderRow("Возврат вам", Format.money(it), icon = SIcons.bank) }
        DoubleRule()
        ReceiptTotal("К оплате", Format.money(funding.total))
        when (funding.status) {
            FundingStatus.UNFUNDED, FundingStatus.PENDING -> {
                InfoNote(
                    "Исполнители увидят смену после оплаты. Деньги хранятся у платёжного партнёра и уходят исполнителю " +
                        "по СБП только после подтверждения смены. Не пригодившееся вернётся вам.",
                    icon = SIcons.shield, tone = StatusTone.ACCENT,
                )
                if (model.canPay && funding.status == FundingStatus.UNFUNDED) {
                    val options = model.fundingOptions
                    val selected = model.selectedOption
                    if (options.size > 1) {
                        CardSectionTitle("Чем оплатить")
                        options.forEach { option ->
                            FundingOptionRow(option, selected = option.key == selected?.key) { model.selectedKey = option.key }
                        }
                    }
                    AsyncButton(
                        EscrowText.payButton(funding), action = { model.startFunding(selected) }, kind = ButtonKind.INK,
                        icon = if (selected?.source == FundingSource.BALANCE) SIcons.bank else SIcons.card,
                        enabled = !model.isFunding && selected?.enabled != false, modifier = Modifier.fillMaxWidth(),
                    )
                } else if (model.canPay) {
                    AsyncButton("Продолжить оплату", action = { model.continuePayment() }, kind = ButtonKind.INK, icon = SIcons.card,
                        enabled = !model.isFunding, modifier = Modifier.fillMaxWidth())
                }
                if (funding.status == FundingStatus.PENDING) {
                    AsyncButton("Я оплатил — проверить", action = { model.refreshFunding(attempts = 3) }, kind = ButtonKind.OUTLINE,
                        compact = true, enabled = !model.isFunding, modifier = Modifier.fillMaxWidth())
                }
            }
            FundingStatus.FUNDED -> SText(
                "Исполнители видят «${EscrowText.GUARANTEED}». Без подтверждения оплата уходит исполнителю " +
                    "автоматически через ${Format.count(model.autoReleaseH, "час", "часа", "часов")} после конца смены.",
                TextRole.CAPTION, color = Theme.colors.inkSoft,
            )
            FundingStatus.SETTLED -> SText("Расчёт по смене завершён.", TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
    }
}


/** Вариант оплаты смены: радиокнопка, название и пояснение (например, сколько доступно на балансе). */
@Composable
private fun FundingOptionRow(option: FundingOption, selected: Boolean, onSelect: () -> Unit) {
    val c = Theme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = option.enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = option.enabled,
            colors = RadioButtonDefaults.colors(selectedColor = c.ink, unselectedColor = c.inkSoft))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(option.title, TextRole.BODY_BOLD, color = if (option.enabled) c.ink else c.inkSoft)
            SText(option.subtitle, TextRole.CAPTION, color = if (option.enabled) c.inkSoft else c.negative)
        }
    }
}
