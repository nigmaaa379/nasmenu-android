package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.RosterModel
import ru.nasmenu.app.ui.design.AddressRow
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.RateSheet
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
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
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.RosterActions
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.ShiftStatus

/** Состав смены для работодателя: кто записался, подтверждение, невыход, оценка, отмена смены. */
@Composable
fun RosterScreen(route: Route.Roster, state: MainTabsState) {
    val app = state.app
    val model = remember(route.shift.id) { RosterModel(app.api, route.shift, app.rules, app.now) }
    val scope = LocalAppScope.current
    var rateTarget by remember { mutableStateOf<RosterEntry?>(null) }
    var noShowTarget by remember { mutableStateOf<RosterEntry?>(null) }
    var confirmCancel by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.load() }
    LaunchedEffect(model.shift) { state.employerShifts.replace(model.shift) }

    GroundScreen(
        title = "Смена №${model.shift.id}",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        item { Header(model, state) }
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
    if (confirmCancel) {
        ConfirmDialog("Отменить смену?", "Записанные исполнители получат уведомление в Telegram. Смена исчезнет из ленты.",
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
        if (entry.checkinAt != null || entry.checkoutAt != null) {
            TickRow("Пришёл", entry.checkinAt?.let(Format::time), done = entry.checkinAt != null)
            TickRow("Ушёл", entry.checkoutAt?.let(Format::time), done = entry.checkoutAt != null)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (actions.canConfirm) {
                AsyncButton("Подтвердить смену", action = confirm, kind = ButtonKind.INK, compact = true, icon = SIcons.verified, enabled = !isBusy)
            }
            val available = actions.noShowAvailableAt
            if (actions.canMarkNoShow) {
                SmenaButton("Не вышел", onClick = noShow, kind = ButtonKind.DANGER, compact = true, icon = SIcons.noShow, enabled = !isBusy)
            } else if (available != null) {
                SText("Отметить невыход можно после ${Format.time(available)}", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            if (actions.canRate) {
                SmenaButton("Оценить", onClick = rate, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.star, enabled = !isBusy)
            }
            if (Dial.uri(worker.phone) != null) {
                SmenaButton(Format.phone(worker.phone), onClick = { Dial.call(context, worker.phone) }, kind = ButtonKind.OUTLINE, compact = true,
                    icon = SIcons.phone, enabled = !isBusy)
            }
        }
    }
}
