package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.nasmenu.app.env.LocationException
import ru.nasmenu.app.env.LocationProvider
import ru.nasmenu.app.env.rememberLocationProvider
import ru.nasmenu.app.feature.MyBookingsModel
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.ui.design.AddressRow
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DisputeNote
import ru.nasmenu.app.ui.design.DisputeSheet
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.EscrowRow
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.MetaLine
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.RateSheet
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.StateMessage
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.TickRow
import ru.nasmenu.app.ui.design.TitleBlock
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.core.domain.BookingActions
import ru.nasmenu.core.domain.CheckInWindow
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.workerHint
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.CheckInProof
import ru.nasmenu.core.model.EscrowStatus
import ru.nasmenu.core.model.Rules
import java.time.Instant

/** «Мои смены» исполнителя: активные записи-чеки и история. */
@Composable
fun MyShiftsScreen(state: MainTabsState) {
    val app = state.app
    val model = state.bookings
    val router = state.router
    val rules = app.rules
    val location = rememberLocationProvider()
    var codeTarget by remember { mutableStateOf<Booking?>(null) }
    var rateTarget by remember { mutableStateOf<Booking?>(null) }
    var cancelTarget by remember { mutableStateOf<Booking?>(null) }
    var checkOutTarget by remember { mutableStateOf<Booking?>(null) }
    var disputeTarget by remember { mutableStateOf<Booking?>(null) }
    // Обновление отсчётов раз в минуту, как TimelineView(.everyMinute).
    var now by remember { mutableStateOf(app.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = app.now()
            delay(60_000 - (System.currentTimeMillis() % 60_000))
        }
    }
    LaunchedEffect(router.bookingsVersion) { model.load() }

    GroundScreen(
        title = "Мои смены",
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
    ) {
        val error = model.errorMessage
        when {
            !model.hasLoaded -> item { LoadingState() }
            error != null && model.active.isEmpty() && model.history.isEmpty() -> item { ErrorState(error) { model.load() } }
            else -> {
                if (model.active.isEmpty()) {
                    item {
                        StateMessage(SIcons.addEvent, "Нет записей", "Выберите смену в ленте и запишитесь одной кнопкой.") {
                            SmenaButton("Найти смену", onClick = { router.selection = MainTab.FEED }, kind = ButtonKind.PAPER,
                                modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth())
                        }
                    }
                } else {
                    items(model.active, key = { "a${it.id}" }) { booking ->
                        BookingTicket(
                            booking = booking,
                            actions = model.actions(booking),
                            rules = rules,
                            now = now,
                            isBusy = model.busyId == booking.id,
                            isNext = booking.id == model.next?.id,
                            checkInHere = { checkInHere(model, location, booking) },
                            enterCode = { codeTarget = booking },
                            checkOut = { checkOutTarget = booking },
                            cancel = { cancelTarget = booking },
                            rate = { rateTarget = booking },
                            dispute = { disputeTarget = booking },
                        )
                    }
                }
                if (model.history.isNotEmpty()) {
                    item { SectionHeading("История", Modifier.padding(top = 8.dp)) }
                    items(model.history, key = { "h${it.id}" }) { booking ->
                        HistoryRow(booking, model.actions(booking).canRate, now, rate = { rateTarget = booking },
                            dispute = { disputeTarget = booking })
                    }
                }
            }
        }
    }

    codeTarget?.let { booking ->
        CheckInCodeSheet(booking, onDismiss = { codeTarget = null }) { code -> model.checkIn(booking, CheckInProof.Code(code)) }
    }
    rateTarget?.let { booking ->
        RateSheet(
            title = "Оценка компании",
            subtitle = "Как прошла смена «${booking.shift.title}» у${Format.NBSP}${booking.shift.employer?.name ?: "работодателя"}?",
            onRate = { score -> model.rate(booking, score) },
            onDismiss = { rateTarget = null },
        )
    }
    disputeTarget?.let { booking ->
        val meta = app.meta
        if (meta != null) {
            DisputeSheet(
                subtitle = "Смена «${booking.shift.title}» ${Format.dayMonth(booking.shift.startsAt)}" +
                    (booking.shift.employer?.name?.let { " у${Format.NBSP}$it" } ?: "") + ".",
                reasons = meta.disputeReasons.worker, rules = meta.escrow,
                onSubmit = { reason, comment -> model.openDispute(booking, reason, comment) },
                onDismiss = { disputeTarget = null },
            )
        }
    }
    val scope = ru.nasmenu.app.ui.design.LocalAppScope.current
    cancelTarget?.let { booking ->
        val hours = Format.count(rules.freeCancelHours, "часа", "часов", "часов")
        val message = if (!model.actions(booking).cancelIsLate) {
            "До начала больше $hours — отмена бесплатная."
        } else {
            val strikes = (app.profile?.strikes ?: 0) + 1
            "До начала меньше $hours — будет штраф ($strikes из ${rules.maxStrikes}). При ${rules.maxStrikes} штрафах аккаунт блокируется."
        }
        ConfirmDialog("Отменить запись?", message, "Отменить запись", "Не отменять",
            onConfirm = { scope.launch { model.cancel(booking) } }, onDismiss = { cancelTarget = null })
    }
    checkOutTarget?.let { booking ->
        ConfirmDialog(
            "Завершить смену?",
            "Компания подтвердит смену, после этого начислим оплату. Если она молчит " +
                "${Format.count(rules.autoConfirmAfterH, "час", "часа", "часов")}, смена подтвердится автоматически.",
            "Да, я ушёл", "Ещё работаю",
            onConfirm = { scope.launch { model.checkOut(booking) } }, onDismiss = { checkOutTarget = null }, destructive = false,
        )
    }
}

private suspend fun checkInHere(model: MyBookingsModel, location: LocationProvider, booking: Booking) {
    try {
        val (lat, lon) = location.current()
        model.checkIn(booking, CheckInProof.Location(lat, lon))
    } catch (e: LocationException) {
        model.notice = Notice(e.message ?: LocationProvider.FAILED, Notice.Style.ERROR)
    }
}

/** Чек записи: условия, этапы смены и действия, доступные прямо сейчас. */
@Composable
private fun BookingTicket(
    booking: Booking,
    actions: BookingActions,
    rules: Rules,
    now: Instant,
    isBusy: Boolean,
    isNext: Boolean,
    checkInHere: suspend () -> Unit,
    enterCode: () -> Unit,
    checkOut: () -> Unit,
    cancel: () -> Unit,
    rate: () -> Unit,
    dispute: () -> Unit,
) {
    val shift = booking.shift
    val record = booking.record
    val c = Theme.colors
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isNext && record.status == BookingStatus.BOOKED) {
            MetaLine("Ближайшая смена · начало ${Format.countdown(shift.startsAt, now)}")
        }
        ReceiptCard {
            ReceiptTitle("Запись №${record.id}")
            TitleBlock(shift.category, shift.title, shift.employer?.name ?: shift.categoryTitle) { StatusBadge(record.status) }
            LeaderRow(Format.shiftWhen(shift.startsAt, shift.endsAt, now), Format.hours(shift.hours), icon = SIcons.clock)
            AddressRow(shift.address, maxLines = Int.MAX_VALUE)
            DashedDivider()
            TickRow("Запись", Format.dateTime(record.createdAt), done = true)
            TickRow("Я на месте", record.checkinAt?.let(Format::time), done = record.checkinAt != null)
            TickRow("Смена завершена", record.checkoutAt?.let(Format::time), done = record.checkoutAt != null)
            TickRow("Подтверждено", if (record.status == BookingStatus.COMPLETED) "да" else null, done = record.status == BookingStatus.COMPLETED)
            DoubleRule()
            ReceiptTotal(if (record.status == BookingStatus.COMPLETED) "Начислено" else "К выплате",
                Format.money(record.escrow?.amount ?: shift.pay))
            record.escrow?.let { EscrowRow(it, it.workerHint(now)) }
            record.dispute?.let { DisputeNote(it, shift.pay) }
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (val window = actions.checkIn) {
                    is CheckInWindow.Open -> {
                        AsyncButton("Я на месте", action = checkInHere, kind = ButtonKind.PINK, icon = SIcons.location,
                            enabled = !isBusy, modifier = Modifier.fillMaxWidth())
                        SmenaButton("Ввести код от работодателя", onClick = enterCode, kind = ButtonKind.OUTLINE, enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth())
                        SText("Отметиться можно до ${Format.time(window.closesAt)} · в${Format.NBSP}радиусе ${rules.checkinRadiusM}${Format.NBSP}м от адреса",
                            TextRole.CAPTION, color = c.inkSoft)
                    }
                    is CheckInWindow.NotYet -> InfoNote(
                        "Отметка «Я на месте» откроется в ${Format.time(window.opensAt)} — ${Format.countdown(window.opensAt, now)}.",
                        icon = SIcons.clock,
                    )
                    CheckInWindow.Expired -> InfoNote("Время отметки прихода вышло. Если вы на месте — позвоните работодателю.",
                        icon = SIcons.warning, tone = ru.nasmenu.core.domain.StatusTone.NEGATIVE)
                    CheckInWindow.Unavailable -> Unit
                }
                if (actions.canCheckOut) {
                    SmenaButton("Завершить смену", onClick = checkOut, kind = ButtonKind.INK, icon = SIcons.finish, enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth())
                }
                if (record.status == BookingStatus.CHECKED_OUT) {
                    InfoNote("Ждём подтверждения компании. Если она молчит ${Format.count(rules.autoConfirmAfterH, "час", "часа", "часов")}, смена подтвердится автоматически.",
                        icon = SIcons.hourglass)
                }
                if (actions.canRate) {
                    SmenaButton("Оценить компанию", onClick = rate, kind = ButtonKind.OUTLINE, icon = SIcons.star, enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth())
                }
                if (record.canDispute) {
                    SmenaButton("Открыть спор", onClick = dispute, kind = ButtonKind.OUTLINE, icon = SIcons.dispute, enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth())
                }
                val phone = booking.employerPhone?.takeIf { Dial.uri(it) != null }
                booking.contactsOpenAt?.takeIf { phone == null }?.let { opensAt ->
                    SText("Телефон компании откроется ${Format.dateTime(opensAt)} — за 2 часа до начала.", TextRole.CAPTION, color = c.inkSoft)
                }
                if (phone != null || actions.canCancel) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (phone != null) {
                            SmenaButton("Позвонить", onClick = { Dial.call(context, phone) }, kind = ButtonKind.OUTLINE, compact = true,
                                icon = SIcons.phone, enabled = !isBusy)
                        }
                        if (actions.canCancel) {
                            SmenaButton("Отменить", onClick = cancel, kind = ButtonKind.DANGER, compact = true, icon = SIcons.close,
                                enabled = !isBusy)
                        }
                    }
                }
                if (actions.canCancel) {
                    SText(
                        if (actions.cancelIsLate) "Бесплатная отмена закончилась — будет штраф."
                        else "Бесплатная отмена до ${Format.dateTime(record.freeCancelUntil)}.",
                        TextRole.CAPTION,
                        color = if (actions.cancelIsLate) c.negative else c.inkSoft,
                    )
                }
            }
        }
    }
}

/** Прошедшая или отменённая запись. */
@Composable
private fun HistoryRow(booking: Booking, canRate: Boolean, now: Instant, rate: () -> Unit, dispute: () -> Unit) {
    PaperCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(booking.shift.title, TextRole.HEADLINE, color = Theme.colors.ink)
                SText("${Format.dateTime(booking.shift.startsAt)} · ${Format.money(booking.shift.pay)}", TextRole.CAPTION,
                    color = Theme.colors.inkSoft)
            }
            StatusBadge(booking.status)
        }
        booking.record.escrow?.takeIf { it.status != EscrowStatus.RETURNED }?.let { EscrowRow(it, it.workerHint(now)) }
        booking.record.dispute?.let { DisputeNote(it, booking.shift.pay) }
        if (canRate) {
            SmenaButton("Оценить компанию", onClick = rate, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.star)
        }
        if (booking.record.canDispute) {
            SmenaButton("Открыть спор", onClick = dispute, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.dispute)
        }
    }
}

/** Отметка прихода по коду, который показывает работодатель. */
@Composable
private fun CheckInCodeSheet(booking: Booking, onDismiss: () -> Unit, submit: suspend (String) -> Boolean) {
    var code by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    SmenaSheet("Код прихода", onDismiss) { handle ->
        SText("Код прихода есть у работодателя на месте смены «${booking.shift.title}».", TextRole.BODY, color = Theme.colors.ink)
        FormField("Код", error = issue) {
            SmenaTextField(
                code,
                onValueChange = {
                    code = it.filter(Char::isDigit).take(8)
                    issue = null
                },
                placeholder = "0000",
                textStyle = smena(TextRole.TITLE),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                modifier = Modifier.focusRequester(focus).padding(vertical = 6.dp),
            )
        }
        AsyncButton("Отметиться", action = {
            val digits = code.filter(Char::isDigit)
            if (digits.length !in 4..8) {
                issue = "Введите код из 4 цифр."
            } else if (submit(digits)) {
                handle.dismiss()
            }
        }, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth())
    }
    LaunchedEffect(Unit) {
        delay(300)
        runCatching { focus.requestFocus() }
    }
}
