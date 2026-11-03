package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.feature.AdminModel
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.core.model.AdminPayout
import ru.nasmenu.core.model.Topup
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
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
import ru.nasmenu.app.ui.design.TickRow
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.DisputeVerdict
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.Requisites
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.rosterTitle
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.model.AdminDispute
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.BookingStatus

/** Панель администратора: сводка, проверка компаний, выплаты, блокировка. */
@Composable
fun AdminScreen(state: MainTabsState) {
    val model = state.admin
    var resolveTarget by remember { mutableStateOf<AdminDispute?>(null) }
    var paidTarget by remember { mutableStateOf<AdminPayout?>(null) }
    var topupTarget by remember { mutableStateOf<Topup?>(null) }
    var confirmBlock by remember { mutableStateOf(false) }
    val scope = LocalAppScope.current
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
                model.supportOpen?.let { open -> item(key = "support") { SupportAdminCard(open) { state.push(Route.Support(admin = true)) } } }
                disputes(model) { resolveTarget = it }
                employers(model)
                payouts(model) { paidTarget = it }
                topups(model) { topupTarget = it }
                item { BlockCard(model) { confirmBlock = true } }
            }
            error != null -> item { ErrorState(error) { model.load() } }
            else -> item { LoadingState() }
        }
    }
    resolveTarget?.let { dispute ->
        ResolveDisputeSheet(dispute, onResolve = { amount, comment -> model.resolve(dispute, amount, comment) },
            onDismiss = { resolveTarget = null })
    }
    topupTarget?.let { topup ->
        ConfirmTopupSheet(topup, onConfirm = { ref -> model.confirmTopup(topup, ref) }, onDismiss = { topupTarget = null })
    }
    // Необратимые действия админа — только после подтверждения.
    paidTarget?.let { payout ->
        ConfirmDialog(
            "Отметить выплату?",
            "${payout.worker.name} — ${Format.money(payout.amount)} по СБП на ${Format.phone(payout.worker.phone)}. " +
                "Отмечайте только после перевода: отменить отметку нельзя.",
            "Выплачено", "Не сейчас", onConfirm = { scope.launch { model.markPaid(payout) } }, onDismiss = { paidTarget = null },
            destructive = false,
        )
    }
    if (confirmBlock) {
        ConfirmDialog(
            "Заблокировать пользователя?",
            "Telegram ID ${model.userIdDraft}. Активные записи пользователя будут отменены.",
            "Заблокировать", "Не блокировать", onConfirm = { scope.launch { model.setBlocked(true) } }, onDismiss = { confirmBlock = false },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.disputes(model: AdminModel, resolve: (AdminDispute) -> Unit) {
    item { SectionHeading("Споры", Modifier.padding(top = 8.dp)) }
    if (model.disputes.isEmpty()) {
        item { SText("Открытых споров нет.", TextRole.CALLOUT, color = Theme.colors.onGroundDim) }
    }
    items(model.disputes, key = { "d${it.id}" }) { item ->
        val dispute = item.dispute
        val shift = item.shift
        PaperCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SText(shift.title, TextRole.HEADLINE, color = Theme.colors.ink, modifier = Modifier.weight(1f))
                MarkedText(Format.money(shift.pay), TextRole.BODY_BOLD)
            }
            SText("${Format.dateTime(shift.startsAt)}–${Format.time(shift.endsAt)} · ${shift.city}, ${shift.address}", TextRole.CAPTION,
                color = Theme.colors.inkSoft)
            LeaderRow("Открыл", "${dispute.openedBy.title}, ${Format.dateTime(dispute.createdAt)}", icon = SIcons.dispute)
            LeaderRow("Причина", dispute.reasonTitle, icon = SIcons.info)
            if (dispute.comment.isNotBlank()) SText("«${dispute.comment}»", TextRole.CALLOUT, color = Theme.colors.ink)
            DashedDivider()
            item.worker?.let { LeaderRow("Исполнитель", "${it.name} · ${Format.phone(it.phone)}", icon = SIcons.person) }
            item.employer?.let { LeaderRow("Работодатель", "${it.name} · ${Format.phone(it.phone)}", icon = SIcons.company) }
            TickRow("Пришёл", item.booking.checkinAt?.let(Format::dateTime), done = item.booking.checkinAt != null)
            TickRow("Ушёл", item.booking.checkoutAt?.let(Format::dateTime), done = item.booking.checkoutAt != null)
            LeaderRow("Запись", item.booking.status.rosterTitle, icon = SIcons.document)
            if (!shift.funded) {
                SText("Смена не оплачена через безопасную сделку — выплату по решению проведите вручную.", TextRole.CAPTION,
                    color = Theme.colors.inkSoft)
            }
            SmenaButton("Решить спор", onClick = { resolve(item) }, kind = ButtonKind.INK, compact = true, icon = SIcons.verified,
                enabled = !model.isBusy("dispute-${item.id}"))
        }
    }
}

/** Поддержка: сколько обращений ждут ответа, переход к ним. Отвечать можно и реплаем в Telegram. */
@Composable
private fun SupportAdminCard(open: Int, onOpen: () -> Unit) {
    PaperCard {
        CardSectionTitle("Поддержка")
        LeaderRow("Ждут ответа", icon = SIcons.support) {
            if (open > 0) MarkedText(Format.count(open, "обращение", "обращения", "обращений"), TextRole.BODY_BOLD)
            else SText("нет", TextRole.BODY_BOLD, color = Theme.colors.ink)
        }
        SText("Ответ уйдёт пользователю пушем и в Telegram. В боте можно ответить реплаем на «🆘 Обращение №…».",
            TextRole.CAPTION, color = Theme.colors.inkSoft)
        SmenaButton("Обращения", onClick = onOpen, kind = if (open > 0) ButtonKind.PINK else ButtonKind.OUTLINE, icon = SIcons.support,
            modifier = Modifier.fillMaxWidth())
    }
}

/** Решение спора: всё исполнителю, всё работодателю или поровну/другая сумма. */
@Composable
private fun ResolveDisputeSheet(dispute: AdminDispute, onResolve: suspend (Int, String) -> Boolean, onDismiss: () -> Unit) {
    val pay = dispute.shift.pay
    var verdict by remember { mutableStateOf<DisputeVerdict>(DisputeVerdict.ToWorker) }
    var amountText by remember { mutableStateOf((pay / 2).toString()) }
    var comment by remember { mutableStateOf("") }
    val amount = when (val v = verdict) {
        is DisputeVerdict.Split -> DisputeVerdict.parseAmount(amountText, pay)
        else -> v.workerAmount(pay)
    }
    SmenaSheet("Решение спора", onDismiss, closeLabel = "Отмена") { handle ->
        SText("«${dispute.shift.title}», ${Format.dayMonth(dispute.shift.startsAt)}. Оплата смены — ${Format.money(pay)}. " +
            "Остаток вернётся работодателю при расчёте по смене.", TextRole.CALLOUT, color = Theme.colors.ink)
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(
                DisputeVerdict.ToWorker to "Всё исполнителю — ${Format.money(pay)}",
                DisputeVerdict.ToEmployer to "Всё работодателю",
                DisputeVerdict.Split(pay / 2) to "Разделить",
            ).forEach { (option, label) ->
                val selected = option::class == verdict::class
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = { verdict = option }),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                        tint = if (selected) Theme.colors.ink else Theme.colors.inkSoft, modifier = Modifier.size(20.dp))
                    SText(label, if (selected) TextRole.BODY_BOLD else TextRole.BODY, color = Theme.colors.ink)
                }
            }
        }
        if (verdict is DisputeVerdict.Split) {
            FormField("Исполнителю, ₽", error = if (amount == null) "Сумма от 0 до ${Format.money(pay)}." else null,
                hint = amount?.let { "Работодателю вернётся ${Format.money(pay - it)}" }) {
                SmenaTextField(amountText, { amountText = it.filter(Char::isDigit).take(7) }, placeholder = "${pay / 2}",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
            }
        }
        FormField("Комментарий для сторон", hint = "Необязательно — придёт обеим сторонам в Telegram") {
            SmenaTextField(comment, { comment = it.take(1000) }, placeholder = "Например: отметки прихода и ухода подтверждают смену",
                singleLine = false, minLines = 2, maxLines = 6)
        }
        AsyncButton(
            amount?.let { "Решить: исполнителю ${Format.money(it)}" } ?: "Решить",
            action = {
                val value = amount
                if (value != null && onResolve(value, comment.trim())) handle.dismiss()
            },
            enabled = amount != null, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth(),
        )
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
            val company = user.company
            if (company == null) {
                InfoNote("Реквизиты не заполнены — подтвердить компанию пока нельзя.", icon = SIcons.warning, tone = StatusTone.NEGATIVE)
            } else {
                DashedDivider()
                SText(company.fullName, TextRole.BODY_BOLD, color = Theme.colors.ink)
                if (!company.isIndividual && company.kpp.isNotEmpty()) LeaderRow("КПП", company.kpp)
                LeaderRow(if (company.isIndividual) "ОГРНИП" else "ОГРН", company.ogrn)
                if (company.legalAddress.isNotEmpty()) LeaderRow("Адрес", company.legalAddress, icon = SIcons.pin)
                LeaderRow("Подписант", "${company.signatoryName}, ${company.signatoryPosition}")
                LeaderRow("Основание", (company.signatoryBasisTitle.ifEmpty { company.signatoryBasis }) +
                    company.signatoryDoc.takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty())
                LeaderRow("Банк", "${company.bankName}, БИК ${company.bik}", icon = SIcons.bank)
                LeaderRow("Р/с", Requisites.formatAccount(company.account))
                LeaderRow("Почта", company.docEmail, icon = SIcons.mail)
                InfoNote(
                    if (company.fromRegistry) "Сверено с ЕГРЮЛ/ЕГРИП${company.registryStatus.takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()}."
                    else "Введено вручную — сверьте с выпиской ЕГРЮЛ/ЕГРИП.",
                    icon = if (company.fromRegistry) SIcons.verified else SIcons.warning,
                    tone = if (company.fromRegistry) StatusTone.POSITIVE else StatusTone.ACCENT,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AsyncButton("Проверена", action = { model.verify(user) }, kind = ButtonKind.INK, compact = true, icon = SIcons.verified,
                    enabled = !busy && company != null)
                AsyncButton("Отклонить", action = { model.reject(user) }, kind = ButtonKind.DANGER, compact = true, icon = SIcons.close,
                    enabled = !busy)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.payouts(model: AdminModel, markPaid: (AdminPayout) -> Unit) {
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
            SmenaButton("Выплачено", onClick = { markPaid(payout) }, kind = ButtonKind.INK, compact = true, icon = SIcons.success,
                enabled = !model.isBusy("payout-${payout.id}"))
        }
    }
}

@Composable
private fun BlockCard(model: AdminModel, askBlock: () -> Unit) {
    val empty = model.userIdDraft.isBlank()
    PaperCard(Modifier.padding(top = 8.dp)) {
        CardSectionTitle("Блокировка")
        FormField("Telegram ID", hint = "Активные записи пользователя будут отменены") {
            SmenaTextField(model.userIdDraft, { model.userIdDraft = it.filter(Char::isDigit) }, placeholder = "123456789",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmenaButton("Заблокировать", onClick = askBlock, kind = ButtonKind.DANGER, compact = true, enabled = !empty)
            AsyncButton("Разблокировать", action = { model.setBlocked(false) }, kind = ButtonKind.OUTLINE, compact = true, enabled = !empty)
        }
    }
}

/** Название статуса записи по его имени в API (`late_cancel` → «Поздняя отмена»); неизвестный статус — как есть. */
private fun statusTitle(wire: String): String {
    val index = BookingStatus.serializer().descriptor.getElementIndex(wire)
    return BookingStatus.entries.getOrNull(index)?.title ?: wire
}

/** Статистика сервиса чеком. */
@Composable
private fun StatsReceipt(stats: AdminStats) {
    ReceiptCard {
        ReceiptTitle("Сводка")
        LeaderRow("Исполнители", Format.grouped(stats.workers), icon = SIcons.people)
        LeaderRow("Компании", Format.grouped(stats.employers), icon = SIcons.company)
        LeaderRow("На проверке", "${stats.employersPending}", icon = SIcons.hourglass)
        LeaderRow("Заблокировано", "${stats.blocked}", icon = SIcons.lock)
        LeaderRow("Открытых споров", "${stats.disputesOpen}", icon = SIcons.dispute)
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

private fun androidx.compose.foundation.lazy.LazyListScope.topups(model: AdminModel, confirm: (Topup) -> Unit) {
    if (model.topups.isEmpty()) return
    item { SectionHeading("Пополнения по счёту", Modifier.padding(top = 8.dp)) }
    items(model.topups, key = { "t${it.id}" }) { topup ->
        PaperCard {
            LeaderRow("Счёт ${topup.number}", Format.money(topup.amount), icon = SIcons.document)
            topup.invoice.payer?.let { LeaderRow("Плательщик", "${it.name} · ИНН ${it.inn}", icon = SIcons.company) }
            LeaderRow("Выставлен", Format.dateTime(topup.createdAt), icon = SIcons.calendar)
            SmenaButton("Деньги пришли", onClick = { confirm(topup) }, kind = ButtonKind.INK, compact = true, icon = SIcons.bank,
                enabled = !model.isBusy("topup-${topup.id}"))
        }
    }
}

/** Зачисление пополнения: админ сверяет поступление с выпиской и указывает номер платёжного поручения. */
@Composable
private fun ConfirmTopupSheet(topup: Topup, onConfirm: suspend (String) -> Boolean, onDismiss: () -> Unit) {
    var bankRef by remember { mutableStateOf("") }
    SmenaSheet("Зачислить пополнение", onDismiss, closeLabel = "Отмена") { handle ->
        SText("Счёт ${topup.number} на ${Format.money(topup.amount)}${topup.invoice.payer?.let { " от «${it.name}»" } ?: ""}. " +
            "Зачисляйте только после того, как деньги видны в выписке номинального счёта: отменить зачисление нельзя.",
            TextRole.CALLOUT, color = Theme.colors.ink)
        FormField("Платёжное поручение", hint = "Номер и дата из выписки — необязательно, сохранится в истории") {
            SmenaTextField(bankRef, { bankRef = it.take(120) }, placeholder = "Например, № 512 от 14.05")
        }
        AsyncButton("Зачислить ${Format.money(topup.amount)}", action = {
            if (onConfirm(bankRef)) handle.dismiss()
        }, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth())
    }
}
