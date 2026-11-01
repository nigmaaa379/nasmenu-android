package ru.nasmenu.app.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.MoscowTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))
private val shortDateFormat = DateTimeFormatter.ofPattern("EE, d MMM", Locale.forLanguageTag("ru"))

/**
 * Дата и время по Москве: две кнопки («пт, 5 июн.» и «09:00»), по нажатию — системные диалоги Material.
 * Границы [min]/[max] ограничивают выбор дней; время за границами поправит [onChange] вызывающего.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeField(
    label: String,
    value: Instant,
    onChange: (Instant) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    min: Instant? = null,
    max: Instant? = null,
    showTime: Boolean = true,
) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val zoned = MoscowTime.zoned(value)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SText(label, TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickerButton(
                text = if (showTime) zoned.format(shortDateFormat) else zoned.format(dateFormat),
                icon = SIcons.calendar,
                description = "$label, дата",
                error = error != null,
                modifier = Modifier.weight(1f),
            ) { pickDate = true }
            if (showTime) {
                PickerButton(zoned.toLocalTime().toString().take(5), SIcons.clock, "$label, время", error != null) { pickTime = true }
            }
        }
        if (error != null) FieldError(error) else if (hint != null) SText(hint, TextRole.CAPTION, color = Theme.colors.inkSoft)
    }

    if (pickDate) {
        val minDay = min?.let { MoscowTime.zoned(it).toLocalDate() }
        val maxDay = max?.let { MoscowTime.zoned(it).toLocalDate() }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = zoned.toLocalDate().utcMillis(),
            yearRange = (minDay?.year ?: 1900)..(maxDay?.year ?: 2100),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val day = Instant.ofEpochMilli(utcTimeMillis).atOffset(ZoneOffset.UTC).toLocalDate()
                    return (minDay == null || !day.isBefore(minDay)) && (maxDay == null || !day.isAfter(maxDay))
                }
                override fun isSelectableYear(year: Int): Boolean =
                    (minDay == null || year >= minDay.year) && (maxDay == null || year <= maxDay.year)
            },
        )
        val c = Theme.colors
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    state.selectedDateMillis?.let { millis ->
                        val day = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()
                        onChange(day.atTime(zoned.toLocalTime()).atZone(MoscowTime.zone).toInstant())
                    }
                }) { SText("Готово", TextRole.BUTTON, color = c.ink) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { SText("Отмена", TextRole.BUTTON, color = c.inkSoft) } },
            colors = DatePickerDefaults.colors(containerColor = c.paper),
        ) {
            DatePicker(
                state = state,
                showModeToggle = false,
                colors = DatePickerDefaults.colors(
                    containerColor = c.paper,
                    selectedDayContainerColor = c.pink,
                    selectedDayContentColor = c.markerInk,
                    todayDateBorderColor = c.pink,
                    todayContentColor = c.ink,
                    selectedYearContainerColor = c.pink,
                    selectedYearContentColor = c.markerInk,
                ),
            )
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(zoned.hour, zoned.minute, is24Hour = true)
        val c = Theme.colors
        AlertDialog(
            onDismissRequest = { pickTime = false },
            containerColor = c.paper,
            title = { SText(label, TextRole.HEADLINE, color = c.ink) },
            text = {
                TimePicker(
                    state,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = c.ink.copy(alpha = 0.06f),
                        selectorColor = c.pink,
                        timeSelectorSelectedContainerColor = c.pink,
                        timeSelectorSelectedContentColor = c.markerInk,
                        timeSelectorUnselectedContainerColor = c.ink.copy(alpha = 0.06f),
                        timeSelectorUnselectedContentColor = c.ink,
                        clockDialSelectedContentColor = c.markerInk,
                        clockDialUnselectedContentColor = c.ink,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    onChange(zoned.toLocalDate().atTime(LocalTime.of(state.hour, state.minute)).atZone(MoscowTime.zone).toInstant())
                }) { SText("Готово", TextRole.BUTTON, color = c.ink) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { SText("Отмена", TextRole.BUTTON, color = c.inkSoft) } },
        )
    }
}

private fun LocalDate.utcMillis(): Long = atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

@Composable
private fun PickerButton(
    text: String,
    icon: ImageVector,
    description: String,
    error: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = Theme.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .background(c.ink.copy(alpha = 0.05f), shape)
            .border(BorderStroke(1.5.dp, if (error) c.negative else c.ink.copy(alpha = 0.35f)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = text
            }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.inkSoft, modifier = Modifier.size(16.dp))
        SText(text, TextRole.BODY_BOLD, color = c.ink, maxLines = 1)
    }
}
