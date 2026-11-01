package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.CategoryBadge
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.StatusPill
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.BookingView
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.CheckinWindow

data class MyShiftRow(val view: BookingView, val window: CheckinWindow, val employer: User?)

data class MyShiftsState(val active: List<MyShiftRow>, val history: List<MyShiftRow>)

class MyShiftsVm(c: AppContainer, userId: Long) : WorkerActionsVm(c, userId) {
    val state = observe {
        fun row(v: BookingView) = MyShiftRow(v, app.attendance.window(v.shift), app.users.getAny(v.shift.employerId))
        val active = app.bookings.listForWorker(userId, activeOnly = true)
        val all = app.bookings.listForWorker(userId, activeOnly = false, limit = 100)
        val activeIds = active.map { it.booking.id }.toSet()
        MyShiftsState(active.map(::row), all.filter { it.booking.id !in activeIds }.map(::row))
    }
}

@Composable
fun MyShiftsTab(userId: Long, onOpen: (Long) -> Unit, onFind: () -> Unit) {
    val vm = rememberVm(key = "my-$userId") { MyShiftsVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    var checkIn by rememberSaveable { mutableStateOf<Long?>(null) }
    var rate by rememberSaveable { mutableStateOf<Long?>(null) }

    UiContent(state) { s ->
        val rows = if (history) s.history else s.active
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Мои смены", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !history, onClick = { history = false }, label = { Text("Предстоящие · ${s.active.size}") })
                    FilterChip(selected = history, onClick = { history = true }, label = { Text("История") })
                }
            }
            if (rows.isEmpty()) {
                item {
                    if (history) {
                        EmptyState(Icons.Outlined.History, "История пуста", "Здесь появятся выполненные и отменённые смены.")
                    } else {
                        EmptyState(Icons.Outlined.EventBusy, "Нет записей", "Выберите смену в своём городе — запись в одно касание.") {
                            Button(onClick = onFind) { Text("Найти смену") }
                        }
                    }
                }
            }
            items(rows, key = { it.view.booking.id }) { row ->
                BookingCard(
                    row,
                    busy = busy,
                    onOpen = { onOpen(row.view.shift.id) },
                    onCheckIn = { checkIn = row.view.booking.id },
                    onCheckOut = { vm.checkOut(row.view.booking.id) },
                    onCancel = { vm.askCancel(row.view.booking.id, row.view.shift.title) },
                    onRate = { rate = row.view.booking.id },
                )
            }
        }
        val checkInRow = s.active.firstOrNull { it.view.booking.id == checkIn }
        if (checkInRow != null) {
            CheckInDialog(vm, checkInRow.view.booking.id, windowText(checkInRow.window.opens, checkInRow.window.closes), onDismiss = { checkIn = null })
        }
        val rateRow = s.history.firstOrNull { it.view.booking.id == rate }
        if (rateRow != null) {
            RateDialog(vm, rateRow.view.booking.id, rateRow.employer?.displayName ?: "Работодатель", onDismiss = { rate = null })
        }
    }
    CancelBookingDialog(vm)
}

@Composable
private fun BookingCard(
    row: MyShiftRow,
    busy: Boolean,
    onOpen: () -> Unit,
    onCheckIn: () -> Unit,
    onCheckOut: () -> Unit,
    onCancel: () -> Unit,
    onRate: () -> Unit,
) {
    val shift = row.view.shift
    val booking = row.view.booking
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                CategoryBadge(shift.category)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(shift.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        Format.range(shift.startsAt, shift.endsAt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    row.employer?.let {
                        Text(it.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    StatusPill(booking.status)
                }
                Spacer(Modifier.width(8.dp))
                Text(Format.money(shift.pay), style = Mono.amount)
            }
            when (booking.status) {
                BookingStatus.BOOKED -> {
                    Text(
                        windowText(row.window.opens, row.window.closes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCancel, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Отменить") }
                        Button(onClick = onCheckIn, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Отметиться") }
                    }
                }
                BookingStatus.CHECKED_IN -> Button(onClick = onCheckOut, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Text("Завершить смену")
                }
                BookingStatus.CHECKED_OUT -> Text(
                    "Ждём подтверждения работодателя. Оплата начислится сразу после него.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp),
                )
                else -> if (row.view.canRate) {
                    TextButton(onClick = onRate, modifier = Modifier.padding(top = 4.dp)) { Text("Оценить работодателя") }
                }
            }
        }
    }
}
