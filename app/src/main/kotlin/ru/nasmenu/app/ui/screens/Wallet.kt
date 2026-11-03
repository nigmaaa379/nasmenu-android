package ru.nasmenu.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.feature.WalletModel
import ru.nasmenu.app.ui.design.ActionSheet
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.LocalAppScope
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
import ru.nasmenu.app.ui.design.cardClickable
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.WalletText
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.MethodStatus
import ru.nasmenu.core.model.PaymentMethod
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletTransaction

/**
 * Кошелёк. Исполнитель: сколько гарантировано и к выплате, куда выплачивать (СБП, карта), история.
 * Компания: баланс, карты для оплаты смен, пополнение по счёту, история.
 */
@Composable
fun WalletScreen(state: MainTabsState) {
    val model = state.wallet
    val context = LocalContext.current
    val scope = LocalAppScope.current
    var sbpOpen by remember { mutableStateOf(false) }
    var methodTarget by remember { mutableStateOf<PaymentMethod?>(null) }
    var removeTarget by remember { mutableStateOf<PaymentMethod?>(null) }
    LaunchedEffect(model) { model.load() }
    // Страницы ввода и подтверждения карты открываются в браузере; после возврата обновляем кошелёк.
    LaunchedEffect(model.externalUrl) {
        val url = model.externalUrl ?: return@LaunchedEffect
        model.externalUrl = null
        if (!Dial.open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            model.notice = Notice("Не удалось открыть страницу — установите браузер.", Notice.Style.ERROR)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { model.onResume() } }

    GroundScreen(
        title = "Кошелёк",
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 14.dp,
    ) {
        val wallet = model.wallet
        val error = model.errorMessage
        when {
            wallet != null -> {
                if (wallet.isWorker) {
                    workerItems(wallet, model, onSbp = {
                        sbpOpen = true
                        scope.launch { model.prepareSbp() }
                    }, onMethod = { methodTarget = it })
                    instantItems(model, state.app.profile?.level?.instantFree == true, state.app.meta?.pricing)
                } else {
                    employerItems(wallet, model, onMethod = { methodTarget = it })
                }
                historyItems(model)
            }
            error != null -> item { ErrorState(error) { model.load() } }
            else -> item { LoadingState() }
        }
    }

    if (sbpOpen) SbpSheet(model) { sbpOpen = false }
    model.openedTopup?.let { topup -> InvoiceSheet(topup, model) { model.openedTopup = null } }
    methodTarget?.let { method ->
        val options = buildList<Pair<String, () -> Unit>> {
            if (method.status == MethodStatus.PENDING) add("Продолжить подтверждение" to { model.continueConfirmation(method) })
            if (method.isActive && !method.isDefault) add("Сделать основным" to { scope.launch { model.makeDefault(method) } })
            add("Удалить" to { removeTarget = method })
        }
        ActionSheet(method.title, WalletText.subtitle(method), options, onDismiss = { methodTarget = null })
    }
    removeTarget?.let { method ->
        ConfirmDialog(
            "Удалить ${method.title}?",
            if (method.purpose == ru.nasmenu.core.model.MethodPurpose.PAYOUT) "Выплаты перестанут приходить на этот способ." +
                " Если он основной, основным станет следующий." else "Карту больше нельзя будет выбрать для оплаты смен.",
            "Удалить", "Отмена", onConfirm = { scope.launch { model.remove(method) } }, onDismiss = { removeTarget = null },
        )
    }
}

// region Исполнитель

/** «Получить сейчас»: выплаты, которые иначе уйдут через `payout_delay_h` часов. */
private fun LazyListScope.instantItems(model: WalletModel, free: Boolean, pricing: ru.nasmenu.core.model.PricingInfo?) {
    if (model.instantPayouts.isEmpty()) return
    val pct = pricing?.extras?.instantPayoutPct ?: 1.0
    item(key = "instant-title") { SectionHeading("Можно получить сейчас", Modifier.padding(top = 6.dp)) }
    items(model.instantPayouts, key = { "instant-${it.id}" }) { payout ->
        PaperCard {
            LeaderRow(payout.shift.title, Format.money(payout.amount), icon = SIcons.ruble)
            payout.availableAt?.let {
                SText("Без удержаний придёт ${Format.dateTime(it)}.", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            AsyncButton(ru.nasmenu.core.domain.BusinessText.instantLabel(payout, free, pct), action = { model.takeNow(payout) },
                kind = ButtonKind.PINK, compact = true, icon = SIcons.speed)
        }
    }
}

private fun LazyListScope.workerItems(wallet: Wallet, model: WalletModel, onSbp: () -> Unit, onMethod: (PaymentMethod) -> Unit) {
    val summary = wallet.summary ?: return
    item(key = "summary") {
        ReceiptCard {
            ReceiptTitle("Кошелёк")
            LeaderRow("Выплачено всего", Format.money(summary.paid), icon = SIcons.checkOutline)
            LeaderRow("За этот месяц", Format.money(summary.month), icon = SIcons.calendar)
            LeaderRow("Смен завершено", "${summary.completed}", icon = SIcons.finish)
            if (summary.guaranteed > 0) {
                LeaderRow("Гарантировано", Format.money(summary.guaranteed), icon = SIcons.shield)
                SText("Оплата предстоящих смен, которую работодатели уже внесли.", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            DoubleRule()
            ReceiptTotal("К выплате", Format.money(summary.pending))
            val main = wallet.payoutMethods.firstOrNull { it.isDefault && it.isActive }
            // Без способа выплаты подсказка ниже — здесь её не повторяем.
            main?.let { SText("Выплаты: ${it.title}.", TextRole.CAPTION, color = Theme.colors.inkSoft) }
        }
    }
    val hint = WalletText.payoutHint(wallet) ?: WalletText.NO_PAYOUT_METHOD.takeIf { wallet.payoutMethods.none { it.isActive } }
    hint?.let { text ->
        item(key = "hint") { InfoNote(text, icon = SIcons.bank, tone = StatusTone.ACCENT) }
    }
    item(key = "methods-title") { SectionHeading("Куда выплачивать", Modifier.padding(top = 6.dp)) }
    items(wallet.payoutMethods, key = { "method-${it.id}" }) { MethodRow(it, model.busyMethodId == it.id) { onMethod(it) } }
    item(key = "methods-add") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SmenaButton("Добавить номер для СБП", onClick = onSbp, kind = ButtonKind.PAPER, icon = SIcons.phone, modifier = Modifier.fillMaxWidth())
            if (wallet.canAddCard) {
                AsyncButton("Добавить карту", action = { model.addPayoutCard() }, kind = ButtonKind.PAPER, icon = SIcons.card,
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** Номер для СБП: телефон и банк из списка участников СБП. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SbpSheet(model: WalletModel, onDismiss: () -> Unit) {
    SmenaSheet("Номер для СБП", onDismiss = onDismiss) { handle ->
        SText("Выплаты придут по номеру телефона в выбранный банк. Номер карты не нужен.", TextRole.CALLOUT, color = Theme.colors.inkSoft)
        FormField("Телефон", error = model.sbpIssues["phone"]) {
            SmenaTextField(
                model.sbp.phone,
                onValueChange = { model.sbp = model.sbp.copy(phone = it) },
                placeholder = "+7 900 000-00-00",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            )
        }
        SText("Банк", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f)
        if (model.banks.isEmpty()) {
            LoadingState("Загружаем список банков…")
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                model.banks.forEach { bank ->
                    ChipButton(model.sbp.bank == bank, onClick = { model.sbp = model.sbp.copy(bank = bank) }, onGround = false) {
                        ChipLabel(bank)
                    }
                }
            }
        }
        model.sbpIssues["bank"]?.let { FieldError(it) }
        AsyncButton("Сохранить", action = {
            if (model.addSbp()) handle.dismiss()
        }, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth())
    }
}

// endregion
// region Компания

private fun LazyListScope.employerItems(wallet: Wallet, model: WalletModel, onMethod: (PaymentMethod) -> Unit) {
    val balance = wallet.balance ?: return
    item(key = "balance") {
        ReceiptCard {
            ReceiptTitle("Баланс компании")
            LeaderRow("В резерве по сменам", Format.money(balance.reserved), icon = SIcons.shield)
            if (balance.awaiting > 0) LeaderRow("Ждёт поступления", Format.money(balance.awaiting), icon = SIcons.hourglass)
            DoubleRule()
            ReceiptTotal("Доступно", Format.money(balance.available))
            SText("С баланса можно оплачивать смены без страницы оплаты. Не пригодившееся по смене возвращается на баланс.",
                TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
    }
    item(key = "cards-title") { SectionHeading("Карты для оплаты смен", Modifier.padding(top = 6.dp)) }
    if (wallet.paymentMethods.isEmpty()) {
        item(key = "cards-empty") {
            InfoNote("Сохраните карту — смены можно будет оплачивать в одно нажатие.", icon = SIcons.card)
        }
    }
    items(wallet.paymentMethods, key = { "method-${it.id}" }) { MethodRow(it, model.busyMethodId == it.id) { onMethod(it) } }
    if (wallet.canAddCard) {
        item(key = "cards-add") {
            AsyncButton("Привязать карту", action = { model.addPaymentCard() }, kind = ButtonKind.PAPER, icon = SIcons.card,
                modifier = Modifier.fillMaxWidth())
        }
    }
    if (wallet.canTopup) {
        item(key = "topup-title") { SectionHeading("Пополнение по счёту", Modifier.padding(top = 6.dp)) }
        item(key = "topup-form") { TopupForm(wallet, model) }
    }
    if (wallet.topups.isNotEmpty()) {
        item(key = "topups-title") { SectionHeading("Счета", Modifier.padding(top = 6.dp)) }
        items(wallet.topups, key = { "topup-${it.id}" }) { topup -> TopupRow(topup) { model.openedTopup = topup } }
    }
}

@Composable
private fun TopupForm(wallet: Wallet, model: WalletModel) {
    PaperCard {
        FormField("Сумма", hint = "Не меньше ${Format.money(wallet.topupMin)}. Счёт оплачивают с расчётного счёта компании.",
            error = model.topupIssue) {
            SmenaTextField(
                model.topupText,
                onValueChange = { text -> model.topupText = text.filter(Char::isDigit).take(9) },
                placeholder = "Например, 50 000",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            )
        }
        AsyncButton("Выставить счёт", action = { model.createTopup() }, kind = ButtonKind.INK, icon = SIcons.document,
            compact = true, enabled = model.topupText.isNotEmpty())
    }
}

@Composable
private fun TopupRow(topup: Topup, onOpen: () -> Unit) {
    PaperCard(Modifier.cardClickable("Счёт ${topup.number}", onOpen)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText("Счёт ${topup.number}", TextRole.HEADLINE, color = Theme.colors.ink)
                SText(Format.dateTime(topup.paidAt ?: topup.createdAt), TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SText(Format.money(topup.amount), TextRole.BODY_BOLD, color = Theme.colors.ink)
                StatusBadge(topup.status.title, topup.status.tone)
            }
        }
    }
}

/** Счёт на пополнение: реквизиты для банк-клиента, копирование и отмена неоплаченного счёта. */
@Composable
private fun InvoiceSheet(topup: Topup, model: WalletModel, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var confirmCancel by remember { mutableStateOf(false) }
    SmenaSheet("Счёт ${topup.number}", onDismiss = onDismiss, closeLabel = "Готово") { handle ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(Format.money(topup.amount), TextRole.TITLE, color = Theme.colors.ink, modifier = Modifier.weight(1f))
            StatusBadge(topup.status.title, topup.status.tone)
        }
        val recipient = topup.invoice.recipient
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recipient != null) {
                    LeaderRow("Получатель", recipient.name)
                    LeaderRow("ИНН", recipient.inn)
                    if (recipient.kpp.isNotBlank()) LeaderRow("КПП", recipient.kpp)
                    LeaderRow("Расчётный счёт", recipient.account)
                    LeaderRow("Банк", recipient.bank)
                    LeaderRow("БИК", recipient.bik)
                    if (recipient.corr.isNotBlank()) LeaderRow("Корр. счёт", recipient.corr)
                }
                topup.invoice.payer?.let { LeaderRow("Плательщик", "${it.name}, ИНН ${it.inn}") }
                SText("Назначение платежа", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f)
                SText(topup.invoice.purpose, TextRole.BODY, color = Theme.colors.ink)
            }
        }
        if (topup.documentId != null) {
            AsyncButton("Счёт в PDF", action = { model.openInvoicePdf(topup) }, kind = ButtonKind.OUTLINE, icon = SIcons.document,
                modifier = Modifier.fillMaxWidth())
        }
        if (recipient == null) {
            InfoNote("Реквизиты для оплаты пришлёт поддержка — номер счёта ${topup.number}.", tone = StatusTone.ACCENT)
        }
        if (topup.status == TopupStatus.AWAITING) {
            InfoNote(WalletText.TOPUP_HOW, icon = SIcons.bank)
            SmenaButton("Скопировать реквизиты", onClick = {
                clipboard.setText(AnnotatedString(WalletText.invoiceText(topup)))
                model.notice = Notice("Реквизиты скопированы.")
                handle.dismiss()
            }, kind = ButtonKind.INK, icon = SIcons.document, modifier = Modifier.fillMaxWidth())
            SmenaButton("Отменить счёт", onClick = { confirmCancel = true }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
        }
    }
    if (confirmCancel) {
        val scope = LocalAppScope.current
        ConfirmDialog("Отменить счёт ${topup.number}?", "Если вы уже оплатили его, не отменяйте — деньги зачислятся после поступления.",
            "Отменить счёт", "Не отменять", onConfirm = { scope.launch { model.cancelTopup(topup) } }, onDismiss = { confirmCancel = false })
    }
}

// endregion
// region Общее

/** Сохранённая карта или номер СБП: название, пояснение, «Основной». Нажатие — действия. */
@Composable
private fun MethodRow(method: PaymentMethod, busy: Boolean, onClick: () -> Unit) {
    PaperCard(Modifier.cardClickable(method.title, onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(
                if (method.type == ru.nasmenu.core.model.MethodType.SBP) SIcons.phone else SIcons.card,
                contentDescription = null, tint = Theme.colors.inkSoft,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(method.title, TextRole.HEADLINE, color = Theme.colors.ink)
                SText(if (busy) "Сохраняем…" else WalletText.subtitle(method), TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            when {
                method.status == MethodStatus.PENDING -> StatusBadge("Не подтверждена", StatusTone.ACCENT)
                method.isDefault -> StatusBadge("Основной", StatusTone.POSITIVE)
            }
        }
    }
}

private fun LazyListScope.historyItems(model: WalletModel) {
    item(key = "history-title") { SectionHeading("История", Modifier.padding(top = 6.dp)) }
    if (model.transactions.isEmpty()) {
        item(key = "history-empty") { InfoNote("Операций пока нет.") }
        return
    }
    items(model.transactions, key = { "tx-${it.id}" }) { TransactionRow(it) }
    if (model.hasMore) {
        item(key = "history-more") {
            AsyncButton("Показать ещё", action = { model.loadMore() }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TransactionRow(tx: WalletTransaction) {
    PaperCard(Modifier.semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(tx.title, TextRole.HEADLINE, color = Theme.colors.ink)
                SText(listOfNotNull(Format.dateTime(tx.at), tx.methodTitle).joinToString(" · "), TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SText(WalletText.signedMoney(tx.amount), TextRole.BODY_BOLD,
                    color = if (tx.amount > 0) Theme.colors.positive else Theme.colors.ink)
                if (tx.statusTitle.isNotEmpty()) StatusBadge(tx.statusTitle, tx.status.tone)
            }
        }
        tx.error?.let { SText(it, TextRole.CAPTION, color = Theme.colors.negative) }
    }
}

// endregion
