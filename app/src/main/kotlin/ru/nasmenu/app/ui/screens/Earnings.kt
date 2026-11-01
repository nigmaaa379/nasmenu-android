package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.EscrowText
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.Earnings
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutStatus

/** Заработок: чек «к выплате», выплаченное, банк для СБП и последние начисления. */
@Composable
fun EarningsScreen(state: MainTabsState) {
    val model = state.earnings
    LaunchedEffect(Unit) { model.load() }
    GroundScreen(
        title = "Заработок",
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
    ) {
        val earnings = model.earnings
        val error = model.errorMessage
        when {
            earnings != null -> {
                item { Summary(earnings) }
                if (earnings.recent.any { it.status == PayoutStatus.PENDING && it.error != null } && earnings.payoutBank == null) {
                    item { InfoNote(EscrowText.NO_BANK_HINT, icon = SIcons.bank, tone = StatusTone.ACCENT) }
                }
                item { BankCard(state) }
                if (earnings.recent.isNotEmpty()) {
                    item { SectionHeading("Начисления", Modifier.padding(top = 8.dp)) }
                    items(earnings.recent, key = { it.id }) { PayoutRow(it) }
                }
            }
            error != null -> item { ErrorState(error) { model.load() } }
            else -> item { LoadingState() }
        }
    }
}

@Composable
private fun Summary(earnings: Earnings) {
    ReceiptCard {
        ReceiptTitle("Заработок")
        LeaderRow("Выплачено всего", Format.money(earnings.paid), icon = SIcons.checkOutline)
        LeaderRow("За этот месяц", Format.money(earnings.month), icon = SIcons.calendar)
        LeaderRow("Смен завершено", "${earnings.completed}", icon = SIcons.finish)
        if (earnings.guaranteed > 0) {
            LeaderRow("Гарантировано", Format.money(earnings.guaranteed), icon = SIcons.shield)
            SText("Оплата предстоящих смен, которую работодатели уже внесли.", TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
        DoubleRule()
        ReceiptTotal("К выплате", Format.money(earnings.pending))
        SText("СБП · на номер ${Format.phone(earnings.payoutPhone)}${earnings.payoutBank?.let { ", $it" } ?: ""}. Номер карты не нужен.",
            TextRole.CAPTION, color = Theme.colors.inkSoft)
    }
}

@Composable
private fun BankCard(state: MainTabsState) {
    val model = state.earnings
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    PaperCard {
        FormField("Банк для СБП", hint = "Например, Сбербанк, РНКБ или Т-Банк. Можно оставить пустым.", error = model.bankIssue) {
            SmenaTextField(
                model.bankDraft,
                onValueChange = { model.bankDraft = it },
                placeholder = "Название банка",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    focus.clearFocus()
                    scope.launch { model.saveBank() }
                }),
            )
        }
        AsyncButton("Сохранить банк", action = {
            focus.clearFocus()
            model.saveBank()
        }, kind = ButtonKind.INK, compact = true, enabled = model.bankDraft != (model.earnings?.payoutBank ?: ""))
    }
}

/** Строка начисления: смена, дата, сумма, статус. */
@Composable
private fun PayoutRow(payout: Payout) {
    PaperCard(Modifier.semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(payout.shift.title, TextRole.HEADLINE, color = Theme.colors.ink)
                SText(Format.dateTime(payout.shift.startsAt), TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SText(Format.money(payout.amount), TextRole.BODY_BOLD, color = Theme.colors.ink)
                val paid = payout.status == PayoutStatus.PAID
                StatusBadge(if (paid) "Выплачено" else "Ждёт выплаты", if (paid) StatusTone.POSITIVE else StatusTone.ACCENT)
            }
        }
        payout.error?.takeIf { payout.status == PayoutStatus.PENDING }?.let { error ->
            SText("Выплата задерживается: $error.", TextRole.CAPTION, color = Theme.colors.negative)
        }
    }
}
