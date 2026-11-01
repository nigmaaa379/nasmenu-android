package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.FormField
import ru.nasmenu.app.ui.components.InputDialog
import ru.nasmenu.app.ui.components.InfoRow
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.Receipt
import ru.nasmenu.app.ui.components.ReceiptDivider
import ru.nasmenu.app.ui.components.ReceiptLine
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.components.highlighted
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.app.ui.theme.extraColors
import ru.nasmenu.core.Field
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.PayoutView
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.Earnings

data class EarningsState(val earnings: Earnings, val user: User)

class EarningsVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val state = observe { EarningsState(app.payouts.earnings(userId), app.users.require(userId)) }

    fun setBank(raw: String, onDone: () -> Unit) =
        act(success = "Банк для выплат сохранён", onSuccess = { _: User -> onDone() }) { app.users.setPayoutBank(userId, raw) }
}

@Composable
fun EarningsTab(userId: Long) {
    val vm = rememberVm(key = "earn-$userId") { EarningsVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    var editBank by rememberSaveable { mutableStateOf(false) }

    UiContent(state) { s ->
        val e = s.earnings
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Заработок", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Receipt(Modifier.fillMaxWidth()) {
                    Text("НАСМЕНУ · ВЫПИСКА", style = Mono.small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(highlighted("К выплате"), style = MaterialTheme.typography.titleSmall)
                    Text(Format.money(e.pending), style = Mono.big)
                    ReceiptDivider()
                    ReceiptLine("Выплачено всего", Format.money(e.paid))
                    ReceiptLine("Начислено в этом месяце", Format.money(e.month))
                    ReceiptLine("Выполнено смен", "${e.completed}")
                }
            }
            item {
                InfoRow(
                    Icons.Outlined.AccountBalance,
                    s.user.payoutBank?.let { "Банк для выплат: $it" } ?: "Укажите банк для выплат",
                    secondary = "Выплаты по СБП на номер ${Format.phone(s.user.phone)} · изменить",
                    onClick = { editBank = true },
                )
            }
            item { SectionTitle("Начисления") }
            if (e.recent.isEmpty()) {
                item {
                    EmptyState(Icons.Outlined.Savings, "Пока без начислений", "Оплата появится здесь, как только работодатель подтвердит смену.")
                }
            }
            items(e.recent, key = { it.payout.id }) { PayoutRow(it) }
        }
        if (editBank) BankDialog(vm, s.user.payoutBank.orEmpty(), onDismiss = { editBank = false })
    }
}

@Composable
private fun PayoutRow(p: PayoutView) {
    val x = extraColors
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(p.shift.title, style = MaterialTheme.typography.titleSmall)
            Text(
                Format.date(p.shift.startsAt) + (p.payout.paidAt?.let { " · выплачено ${Format.date(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Format.money(p.payout.amount), style = Mono.amount)
            if (p.payout.status == PayoutStatus.PAID) Pill("выплачено", x.successContainer, x.success)
            else Pill("ожидает", x.warningContainer, x.warning)
        }
    }
}

@Composable
private fun BankDialog(vm: EarningsVm, initial: String, onDismiss: () -> Unit) {
    var bank by rememberSaveable { mutableStateOf(initial) }
    val errors by vm.fieldErrors.collectAsStateWithLifecycle()
    InputDialog(
        title = "Банк для выплат",
        onDismiss = onDismiss,
        content = {
            Column {
                Text("Выплаты приходят по СБП на ваш номер телефона. Укажите банк, в котором открыт счёт.")
                FormField("Банк", bank, { bank = it; vm.clearFieldError(Field.BANK) }, error = errors[Field.BANK], placeholder = "Например, Сбербанк")
            }
        },
        confirmButton = { TextButton(onClick = { vm.setBank(bank, onDismiss) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
