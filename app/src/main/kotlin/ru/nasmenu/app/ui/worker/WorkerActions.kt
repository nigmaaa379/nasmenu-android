package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.platform.LocationResult
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalContainer
import ru.nasmenu.app.ui.components.ConfirmDialog
import ru.nasmenu.app.ui.components.InputDialog
import ru.nasmenu.app.ui.components.RatingDialog
import ru.nasmenu.app.ui.components.rememberLocationAccess
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.core.Format
import ru.nasmenu.core.service.CancelPreview

/** Действия исполнителя с записью — общие для карточки смены и списка «Мои смены». */
open class WorkerActionsVm(c: AppContainer, val userId: Long) : BaseVm(c) {
    data class CancelAsk(val bookingId: Long, val title: String, val preview: CancelPreview)

    private val _cancelAsk = MutableStateFlow<CancelAsk?>(null)
    val cancelAsk: StateFlow<CancelAsk?> = _cancelAsk.asStateFlow()

    private val _locating = MutableStateFlow(false)
    val locating: StateFlow<Boolean> = _locating.asStateFlow()

    fun book(shiftId: Long) = act(success = "Вы записаны! Напомним за ${c.rules.reminderBeforeMin / 60} ч до начала.") {
        val booking = app.bookings.book(userId, shiftId)
        c.plan(booking, app.shifts.require(shiftId))
    }

    fun askCancel(bookingId: Long, title: String) =
        act(onSuccess = { p: CancelPreview -> _cancelAsk.value = CancelAsk(bookingId, title, p) }) {
            app.bookings.cancelPreview(userId, bookingId)
        }

    fun dismissCancel() {
        _cancelAsk.value = null
    }

    fun confirmCancel() {
        val ask = _cancelAsk.value ?: return
        _cancelAsk.value = null
        act(onSuccess = { late: Boolean ->
            say(if (late) "Запись отменена. Начислен штраф за позднюю отмену." else "Запись отменена без штрафа.")
        }) {
            val result = app.bookings.cancelByWorker(userId, ask.bookingId)
            c.plan(result.booking, result.shift)
            result.late
        }
    }

    fun checkInByCode(bookingId: Long, code: String) = act(success = "Приход отмечен. Хорошей смены!") {
        val result = app.attendance.checkInByCode(userId, bookingId, code)
        c.plan(result.booking, result.shift)
    }

    /** Геоотметка: берём свежую позицию, ядро сверяет расстояние и окно отметки. */
    fun checkInByLocation(bookingId: Long) {
        if (_locating.value) return
        viewModelScope.launch {
            _locating.value = true
            say("Определяем местоположение…")
            val result = try {
                c.location.current()
            } finally {
                _locating.value = false
            }
            when (result) {
                is LocationResult.Success -> act(success = "Приход отмечен. Хорошей смены!") {
                    val fix = result.fix
                    val done = app.attendance.checkInByLocation(userId, bookingId, fix.lat, fix.lon, fix.isMock)
                    c.plan(done.booking, done.shift)
                }
                LocationResult.NoPermission -> say("Нет доступа к геопозиции. Отметьтесь по коду работодателя.")
                LocationResult.Disabled -> say("Включите геолокацию в настройках телефона или отметьтесь по коду.")
                LocationResult.Timeout -> say("Не удалось определить место. Выйдите на открытое место или введите код.")
            }
        }
    }

    fun checkOut(bookingId: Long) = act(success = "Смена завершена. Работодатель подтвердит её и начислит оплату.") {
        val result = app.attendance.checkOut(userId, bookingId)
        c.plan(result.booking, result.shift)
    }

    fun rate(bookingId: Long, score: Int) = act(success = "Спасибо за оценку!") { app.ratings.rate(userId, bookingId, score) }
}

/** Подтверждение отмены с честным предупреждением о штрафе. */
@Composable
fun CancelBookingDialog(vm: WorkerActionsVm) {
    val ask by vm.cancelAsk.collectAsStateWithLifecycle()
    val current = ask ?: return
    val p = current.preview
    val rules = LocalContainer.current.rules
    val text = when {
        !p.late -> "До начала больше ${rules.freeCancelHours} ч — отмена бесплатная."
        p.blocksAccount -> "До начала меньше ${rules.freeCancelHours} ч. Это будет ${p.strikesAfter}-й штраф из ${rules.maxStrikes} — аккаунт заблокируют."
        else -> "До начала меньше ${rules.freeCancelHours} ч — будет штраф (${p.strikesAfter} из ${rules.maxStrikes}). " +
            "После ${rules.maxStrikes} штрафов аккаунт блокируется."
    }
    ConfirmDialog(
        title = "Отменить запись?",
        text = "«${current.title}». $text",
        confirm = if (p.late) "Отменить со штрафом" else "Отменить запись",
        onConfirm = vm::confirmCancel,
        onDismiss = vm::dismissCancel,
        dismiss = "Оставить",
        destructive = p.late,
    )
}

/** Отметка прихода: по геопозиции или по коду, который показывает работодатель. */
@Composable
fun CheckInDialog(vm: WorkerActionsVm, bookingId: Long, window: String, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val locating by vm.locating.collectAsStateWithLifecycle()
    val withLocation = rememberLocationAccess(onDenied = { vm.say("Без доступа к геопозиции отметьтесь по коду работодателя.") })
    InputDialog(
        title = "Отметить приход",
        onDismiss = onDismiss,
        content = {
            Column {
                Text(window, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { withLocation { vm.checkInByLocation(bookingId); onDismiss() } },
                    enabled = !locating,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Я на месте — по геопозиции")
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text("Или введите код от работодателя", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = code,
                    onValueChange = { v -> code = v.filter { it.isDigit() }.take(4) },
                    textStyle = Mono.amount,
                    singleLine = true,
                    placeholder = { Text("0000", style = Mono.amount) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.checkInByCode(bookingId, code); onDismiss() }, enabled = code.length == 4) { Text("Отметиться по коду") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

/** Окно отметки прихода в человеческом виде. */
fun windowText(opens: java.time.LocalDateTime, closes: java.time.LocalDateTime): String =
    "Отметка прихода — с ${Format.time(opens)} до ${Format.time(closes)}, ${Format.date(opens)}."

@Composable
fun RateDialog(vm: WorkerActionsVm, bookingId: Long, employer: String, onDismiss: () -> Unit) {
    RatingDialog(title = "Оцените работодателя «$employer»", onRate = { vm.rate(bookingId, it); onDismiss() }, onDismiss = onDismiss)
}
