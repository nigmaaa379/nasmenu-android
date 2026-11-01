package ru.nasmenu.app.ui.employer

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.BottomActions
import ru.nasmenu.app.ui.components.ConfirmDialog
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.InfoRow
import ru.nasmenu.app.ui.components.RatingDialog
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
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.service.CheckinWindow
import java.time.LocalDateTime

data class EmployerShiftState(val shift: Shift, val roster: List<RosterEntry>, val window: CheckinWindow, val now: LocalDateTime)

class EmployerShiftVm(c: AppContainer, private val userId: Long, private val shiftId: Long) : BaseVm(c) {
    val state = observe {
        val shift = app.shifts.require(shiftId)
        if (shift.employerId != userId) throw ru.nasmenu.core.DomainError("Смена не найдена.")
        EmployerShiftState(shift, app.bookings.roster(userId, shiftId), app.attendance.window(shift), c.clock.now())
    }

    fun confirm(bookingId: Long) = act(success = "Смена подтверждена, оплата начислена") {
        val r = app.attendance.confirm(userId, bookingId)
        c.plan(r.booking, r.shift)
    }

    fun noShow(bookingId: Long) = act(success = "Отмечен невыход — исполнителю начислен штраф") {
        val r = app.attendance.markNoShow(userId, bookingId)
        c.plan(r.booking, r.shift)
    }

    fun rate(bookingId: Long, score: Int) = act(success = "Спасибо за оценку!") { app.ratings.rate(userId, bookingId, score) }

    fun cancelShift() = act(onSuccess = { n: Int ->
        say(if (n == 0) "Смена отменена" else "Смена отменена, ${n} ${Format.plural(n, "исполнитель получил", "исполнителя получили", "исполнителей получили")} уведомление")
    }) {
        val active = app.bookings.roster(userId, shiftId).filter { it.booking.status.isActive }.map { it.booking.id }
        val notified = app.bookings.cancelShift(userId, shiftId)
        active.forEach(c::unplan)
        notified.size
    }
}

@Composable
fun EmployerShiftScreen(userId: Long, shiftId: Long, onBack: () -> Unit) {
    val vm = rememberVm(key = "eshift-$userId-$shiftId") { EmployerShiftVm(it, userId, shiftId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var noShow by rememberSaveable { mutableStateOf<Long?>(null) }
    var rate by rememberSaveable { mutableStateOf<Long?>(null) }
    val s = (state as? Ui.Ready)?.value
    val canCancel = s != null && s.shift.status == ShiftStatus.OPEN && s.now.isBefore(s.shift.startsAt)

    ScreenScaffold(
        title = s?.shift?.title ?: "Смена",
        onBack = onBack,
        bottomBar = {
            if (canCancel) {
                BottomActions {
                    OutlinedButton(onClick = { confirmCancel = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Отменить смену", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            UiContent(state) { st ->
                EmployerShiftBody(st, busy, onConfirm = vm::confirm, onNoShow = { noShow = it }, onRate = { rate = it })
            }
        }
    }
    if (confirmCancel && s != null) {
        val booked = s.roster.count { it.booking.status.isActive }
        ConfirmDialog(
            title = "Отменить смену?",
            text = if (booked == 0) "Смена исчезнет из поиска." else "Записано: $booked. Все получат уведомление об отмене без штрафа.",
            confirm = "Отменить смену",
            onConfirm = { confirmCancel = false; vm.cancelShift() },
            onDismiss = { confirmCancel = false },
            dismiss = "Не отменять",
            destructive = true,
        )
    }
    val noShowEntry = s?.roster?.firstOrNull { it.booking.id == noShow }
    if (noShowEntry != null) {
        ConfirmDialog(
            title = "Отметить невыход?",
            text = "${noShowEntry.worker.fullName} не отметился на смене. Исполнителю будет начислен штраф.",
            confirm = "Не вышел",
            onConfirm = { noShow = null; vm.noShow(noShowEntry.booking.id) },
            onDismiss = { noShow = null },
            destructive = true,
        )
    }
    val rateEntry = s?.roster?.firstOrNull { it.booking.id == rate }
    if (rateEntry != null) {
        RatingDialog(title = "Оцените исполнителя: ${rateEntry.worker.fullName}", onRate = { vm.rate(rateEntry.booking.id, it); rate = null }, onDismiss = { rate = null })
    }
}

@Composable
private fun EmployerShiftBody(
    s: EmployerShiftState,
    busy: Boolean,
    onConfirm: (Long) -> Unit,
    onNoShow: (Long) -> Unit,
    onRate: (Long) -> Unit,
) {
    val context = LocalContext.current
    val shift = s.shift
    val live = shift.status == ShiftStatus.OPEN && s.now.isBefore(shift.endsAt)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shift.category.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            ShiftStatusPill(shift)
        }
        Spacer(Modifier.height(12.dp))
        Receipt(Modifier.fillMaxWidth()) {
            if (live) {
                Text(highlighted("Код отметки"), style = MaterialTheme.typography.titleSmall)
                Text(shift.checkinCode, style = Mono.code)
                Text(
                    "Покажите код исполнителям на месте, если геопозиция не сработает. Отметка — с ${Format.time(s.window.opens)} до ${Format.time(s.window.closes)}.",
                    style = MaterialTheme.typography.bodySmall,
                )
                ReceiptDivider()
            }
            ReceiptLine("Дата", "${Format.fullDate(shift.startsAt)}, ${Format.weekday(shift.startsAt)}")
            ReceiptLine("Время", "${Format.time(shift.startsAt)}–${Format.time(shift.endsAt)} · ${Format.hours(shift.hours)}")
            ReceiptLine("Записано", "${shift.booked} из ${shift.slots}")
            ReceiptLine("Оплата за смену", Format.money(shift.pay), strong = true)
            ReceiptLine("Фонд оплаты", Format.money(shift.pay * shift.slots))
        }
        SectionTitle("Где")
        InfoRow(Icons.Outlined.Place, "${shift.city}, ${shift.address}", secondary = "Открыть на карте", onClick = { Intents.openMap(context, shift.lat, shift.lon, shift.address) })
        if (shift.description.isNotBlank()) {
            SectionTitle("Описание")
            Text(shift.description, style = MaterialTheme.typography.bodyLarge)
        }
        SectionTitle("Состав смены")
        if (s.roster.isEmpty()) {
            EmptyState(Icons.Outlined.Groups, "Пока никто не записался", "Исполнители города уже получили уведомление о смене.")
        }
        s.roster.forEach { entry ->
            RosterCard(
                entry,
                busy = busy,
                canMarkNoShow = entry.booking.status == BookingStatus.BOOKED && s.now.isAfter(s.window.closes),
                onConfirm = { onConfirm(entry.booking.id) },
                onNoShow = { onNoShow(entry.booking.id) },
                onRate = { onRate(entry.booking.id) },
                onCall = { Intents.dial(context, entry.worker.phone) },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RosterCard(
    entry: RosterEntry,
    busy: Boolean,
    canMarkNoShow: Boolean,
    onConfirm: () -> Unit,
    onNoShow: () -> Unit,
    onRate: () -> Unit,
    onCall: () -> Unit,
) {
    val b = entry.booking
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.worker.fullName, style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RatingText(entry.worker)
                        if (entry.worker.strikes > 0) {
                            Text("штрафов: ${entry.worker.strikes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (entry.worker.phone.isNotBlank() && b.status.isActive) {
                    IconButton(onClick = onCall) { Icon(Icons.Outlined.Call, contentDescription = "Позвонить ${entry.worker.fullName}") }
                }
                StatusPill(b.status)
            }
            val times = listOfNotNull(b.checkinAt?.let { "пришёл ${Format.time(it)}" }, b.checkoutAt?.let { "ушёл ${Format.time(it)}" })
            if (times.isNotEmpty()) {
                Text(times.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                if (canMarkNoShow) TextButton(onClick = onNoShow, enabled = !busy) { Text("Не вышел", color = MaterialTheme.colorScheme.error) }
                if (entry.canRate) TextButton(onClick = onRate) { Text("Оценить") }
                if (b.status == BookingStatus.CHECKED_IN || b.status == BookingStatus.CHECKED_OUT) {
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onConfirm, enabled = !busy) { Text("Подтвердить") }
                }
            }
        }
    }
}
