package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.feature.AdminModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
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
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.net.SmenaJson

/** Панель администратора: сводка, проверка компаний, выплаты, блокировка. */
@Composable
fun AdminScreen(state: MainTabsState) {
    val model = state.admin
    LaunchedEffect(Unit) { model.load() }
    GroundScreen(
        title = "Админ",
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        val stats = model.stats
        val error = model.errorMessage
        when {
            stats != null -> {
                item { StatsReceipt(stats) }
                employers(model)
                payouts(model)
                item { BlockCard(model) }
            }
            error != null -> item { ErrorState(error) { model.load() } }
            else -> item { LoadingState() }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.employers(model: AdminModel) {
    item { SectionHeading("Компании на проверке", Modifier.padding(top = 8.dp)) }
    if (model.employers.isEmpty()) {
        item { SText("Новых заявок нет.", TextRole.CALLOUT, color = Theme.colors.onGroundDim) }
    }
    items(model.employers, key = { "e${it.id}" }) { user ->
        val busy = model.isBusy("employer-${user.id}")
        PaperCard {
            SText(user.companyName ?: user.fullName, TextRole.HEADLINE, color = Theme.colors.ink)
            LeaderRow("Контакт", user.fullName, icon = SIcons.person)
            LeaderRow("Телефон", Format.phone(user.phone), icon = SIcons.phone)
            LeaderRow("Город", user.city, icon = SIcons.pin)
            LeaderRow("ИНН", user.inn, icon = SIcons.document)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AsyncButton("Проверена", action = { model.verify(user) }, kind = ButtonKind.INK, compact = true, icon = SIcons.verified,
                    enabled = !busy)
                AsyncButton("Отклонить", action = { model.reject(user) }, kind = ButtonKind.DANGER, compact = true, icon = SIcons.close,
                    enabled = !busy)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.payouts(model: AdminModel) {
    item { SectionHeading("Выплаты", Modifier.padding(top = 8.dp)) }
    val pending = model.payouts
    if (pending.items.isEmpty()) {
        item { SText("Все выплаты проведены.", TextRole.CALLOUT, color = Theme.colors.onGroundDim) }
    } else {
        item {
            ReceiptCard {
                ReceiptTitle("К выплате")
                LeaderRow("Начислений", "${pending.count}", icon = SIcons.listNumber)
                DoubleRule()
                ReceiptTotal("Итого", Format.money(pending.total))
            }
        }
    }
    items(pending.items, key = { "p${it.id}" }) { payout ->
        PaperCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SText(payout.worker.name, TextRole.HEADLINE, color = Theme.colors.ink, modifier = Modifier.weight(1f))
                MarkedText(Format.money(payout.amount), TextRole.BODY_BOLD)
            }
            LeaderRow("СБП", Format.phone(payout.worker.phone), icon = SIcons.phone)
            LeaderRow("Банк", payout.worker.bank ?: "не указан", icon = SIcons.bank)
            LeaderRow("ИНН", payout.worker.inn, icon = SIcons.document)
            LeaderRow("Смена", "${payout.shift.title}, ${Format.dayMonth(payout.shift.startsAt)}", icon = SIcons.calendar)
            AsyncButton("Выплачено", action = { model.markPaid(payout) }, kind = ButtonKind.INK, compact = true, icon = SIcons.success,
                enabled = !model.isBusy("payout-${payout.id}"))
        }
    }
}

@Composable
private fun BlockCard(model: AdminModel) {
    val empty = model.userIdDraft.isBlank()
    PaperCard(Modifier.padding(top = 8.dp)) {
        CardSectionTitle("Блокировка")
        FormField("Telegram ID", hint = "Активные записи пользователя будут отменены") {
            SmenaTextField(model.userIdDraft, { model.userIdDraft = it.filter(Char::isDigit) }, placeholder = "123456789",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AsyncButton("Заблокировать", action = { model.setBlocked(true) }, kind = ButtonKind.DANGER, compact = true, enabled = !empty)
            AsyncButton("Разблокировать", action = { model.setBlocked(false) }, kind = ButtonKind.OUTLINE, compact = true, enabled = !empty)
        }
    }
}

private fun statusTitle(wire: String): String =
    runCatching { SmenaJson.json.decodeFromString(BookingStatus.serializer(), "\"$wire\"").title }.getOrDefault(wire)

/** Статистика сервиса чеком. */
@Composable
private fun StatsReceipt(stats: AdminStats) {
    ReceiptCard {
        ReceiptTitle("Сводка")
        LeaderRow("Исполнители", Format.grouped(stats.workers), icon = SIcons.people)
        LeaderRow("Компании", Format.grouped(stats.employers), icon = SIcons.company)
        LeaderRow("На проверке", "${stats.employersPending}", icon = SIcons.hourglass)
        LeaderRow("Заблокировано", "${stats.blocked}", icon = SIcons.lock)
        LeaderRow("Открытых смен", "${stats.openShifts}", icon = SIcons.calendar)
        stats.fillRate?.let { LeaderRow("Заполняемость", "${Format.decimal(it)}${Format.NBSP}%", icon = SIcons.chart) }
        if (stats.bookings30d.isNotEmpty()) {
            DashedDivider()
            SText("Записи за 30 дней", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true)
            stats.bookings30d.entries.sortedByDescending { it.value }.forEach { (status, count) -> LeaderRow(statusTitle(status), "$count") }
        }
        if (stats.workersByRegion.isNotEmpty()) {
            DashedDivider()
            SText("Исполнители по регионам", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true)
            stats.workersByRegion.entries.sortedByDescending { it.value }.forEach { (region, count) -> LeaderRow(region, "$count") }
        }
        DoubleRule()
        LeaderRow("Выплачено за 30 дней", Format.money(stats.payoutsPaid30d))
        ReceiptTotal("Ждут выплаты", Format.money(stats.payoutsPending))
    }
}
