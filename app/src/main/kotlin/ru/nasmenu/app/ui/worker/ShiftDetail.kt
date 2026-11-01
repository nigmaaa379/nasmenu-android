package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.platform.Intents
import ru.nasmenu.app.ui.LocalContainer
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.BottomActions
import ru.nasmenu.app.ui.components.CategoryBadge
import ru.nasmenu.app.ui.components.InfoRow
import ru.nasmenu.app.ui.components.RatingText
import ru.nasmenu.app.ui.components.Receipt
import ru.nasmenu.app.ui.components.ReceiptDivider
import ru.nasmenu.app.ui.components.ReceiptLine
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.components.ShiftStatusPill
import ru.nasmenu.app.ui.components.StatusPill
import ru.nasmenu.app.ui.components.highlighted
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.core.Format
import ru.nasmenu.core.Rules
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.CheckinWindow

data class ShiftDetail(
    val shift: Shift,
    val employer: User?,
    val booking: Booking?,
    val window: CheckinWindow,
    val canRate: Boolean,
)

class ShiftDetailVm(c: AppContainer, userId: Long, private val shiftId: Long) : WorkerActionsVm(c, userId) {
    val state = observe {
        val shift = app.shifts.require(shiftId)
        val booking = app.bookings.current(userId, shiftId)
        ShiftDetail(
            shift = shift,
            employer = app.users.getAny(shift.employerId),
            booking = booking,
            window = app.attendance.window(shift),
            canRate = booking != null && app.ratings.canRate(userId, booking, shift),
        )
    }
}

@Composable
fun ShiftDetailScreen(userId: Long, shiftId: Long, onBack: () -> Unit) {
    val vm = rememberVm(key = "shift-$userId-$shiftId") { ShiftDetailVm(it, userId, shiftId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var checkIn by rememberSaveable { mutableStateOf(false) }
    var rate by rememberSaveable { mutableStateOf(false) }
    val detail = (state as? Ui.Ready)?.value

    ScreenScaffold(
        title = detail?.shift?.title ?: "Смена",
        onBack = onBack,
        bottomBar = { if (detail != null) DetailActions(detail, busy, vm, onCheckIn = { checkIn = true }, onRate = { rate = true }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            UiContent(state) { d -> ShiftDetailBody(d, LocalContainer.current.rules) }
        }
    }
    CancelBookingDialog(vm)
    val booking = detail?.booking
    if (checkIn && booking != null) {
        CheckInDialog(vm, booking.id, windowText(detail.window.opens, detail.window.closes), onDismiss = { checkIn = false })
    }
    if (rate && booking != null) {
        RateDialog(vm, booking.id, detail.employer?.displayName ?: "Работодатель", onDismiss = { rate = false })
    }
}

@Composable
private fun DetailActions(d: ShiftDetail, busy: Boolean, vm: WorkerActionsVm, onCheckIn: () -> Unit, onRate: () -> Unit) {
    val booking = d.booking
    val shift = d.shift
    BottomActions {
        when {
            booking != null && booking.status == BookingStatus.BOOKED -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.askCancel(booking.id, shift.title) }, enabled = !busy, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Отменить")
                }
                Button(onClick = onCheckIn, enabled = !busy, modifier = Modifier.weight(1f).height(52.dp)) { Text("Отметиться") }
            }
            booking != null && booking.status == BookingStatus.CHECKED_IN ->
                Button(onClick = { vm.checkOut(booking.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Завершить смену")
                }
            booking != null && booking.status == BookingStatus.CHECKED_OUT ->
                Text("Смена завершена. Ждём подтверждения работодателя — оплата начислится сразу после него.", style = MaterialTheme.typography.bodyMedium)
            d.canRate && booking != null ->
                OutlinedButton(onClick = onRate, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Оценить работодателя") }
            booking != null && booking.status in setOf(BookingStatus.COMPLETED, BookingStatus.NO_SHOW, BookingStatus.LATE_CANCEL, BookingStatus.SHIFT_CANCELLED) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ваша запись:", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(8.dp))
                    StatusPill(booking.status)
                }
            shift.status != ShiftStatus.OPEN -> Text("Смена ${if (shift.status == ShiftStatus.CANCELLED) "отменена" else "завершена"}.")
            shift.freeSlots == 0 -> Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Мест нет") }
            else -> Button(onClick = { vm.book(shift.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Записаться · ${Format.money(shift.pay)}")
            }
        }
    }
}

@Composable
private fun ShiftDetailBody(d: ShiftDetail, rules: Rules) {
    val context = LocalContext.current
    val shift = d.shift
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(shift.category)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(shift.category.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(shift.title, style = MaterialTheme.typography.headlineSmall)
            }
        }
        Spacer(Modifier.height(16.dp))
        Receipt(Modifier.fillMaxWidth()) {
            ReceiptLine("Дата", "${Format.fullDate(shift.startsAt)}, ${Format.weekday(shift.startsAt)}")
            ReceiptLine("Время", "${Format.time(shift.startsAt)}–${Format.time(shift.endsAt)}")
            ReceiptLine("Длительность", Format.hours(shift.hours))
            ReceiptLine("Свободно мест", "${shift.freeSlots} из ${shift.slots}")
            ReceiptDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(highlighted("Оплата за смену"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(Format.money(shift.pay), style = Mono.big)
            }
        }
        Spacer(Modifier.height(12.dp))
        val booking = d.booking
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (booking != null) StatusPill(booking.status)
            if (shift.status != ShiftStatus.OPEN) ShiftStatusPill(shift)
        }
        if (booking != null && booking.status == BookingStatus.BOOKED) {
            InfoRow(Icons.Outlined.Schedule, windowText(d.window.opens, d.window.closes), secondary = "По геопозиции (до ${rules.checkinRadiusM} м) или по коду работодателя")
        }

        SectionTitle("Где")
        InfoRow(
            Icons.Outlined.Place,
            "${shift.city}, ${shift.address}",
            secondary = "Открыть на карте",
            onClick = { Intents.openMap(context, shift.lat, shift.lon, shift.address) },
        )

        val employer = d.employer
        if (employer != null) {
            SectionTitle("Работодатель")
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                InfoRow(Icons.Outlined.Business, employer.displayName, modifier = Modifier.weight(1f), secondary = if (employer.verified) "Компания проверена" else null)
                if (employer.verified) androidx.compose.material3.Icon(Icons.Outlined.Verified, contentDescription = "Проверена", tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                RatingText(employer)
            }
            if (booking != null && booking.status.isActive) {
                InfoRow(Icons.Outlined.Call, Format.phone(employer.phone), secondary = "Позвонить", onClick = { Intents.dial(context, employer.phone) })
            }
        }

        if (shift.description.isNotBlank()) {
            SectionTitle("Что делать")
            Text(shift.description, style = MaterialTheme.typography.bodyLarge)
        }

        SectionTitle("Условия")
        InfoRow(
            Icons.Outlined.Gavel,
            "Бесплатная отмена — не позже чем за ${rules.freeCancelHours} ч до начала.",
            secondary = "Поздняя отмена или невыход — штраф; после ${rules.maxStrikes} штрафов аккаунт блокируется.",
        )
        InfoRow(
            Icons.Outlined.Schedule,
            "Оплата — после подтверждения работодателем.",
            secondary = "Если работодатель молчит ${rules.autoConfirmAfterH} ч после конца смены, она подтверждается автоматически.",
        )
        Spacer(Modifier.height(24.dp))
    }
}
