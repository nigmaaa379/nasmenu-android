package ru.nasmenu.app.ui.employer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.platform.Intents
import ru.nasmenu.app.platform.LocationResult
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalContainer
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.components.BottomActions
import ru.nasmenu.app.ui.components.CategoryBadge
import ru.nasmenu.app.ui.components.CityPickerDialog
import ru.nasmenu.app.ui.components.DatePickDialog
import ru.nasmenu.app.ui.components.FormField
import ru.nasmenu.app.ui.components.PickerField
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.components.TimePickDialog
import ru.nasmenu.app.ui.components.rememberLocationAccess
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.core.DomainError
import ru.nasmenu.core.Field
import ru.nasmenu.core.Format
import ru.nasmenu.core.Validation
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.service.ShiftDraft
import ru.nasmenu.core.service.ShiftService
import ru.nasmenu.core.util.Geo
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** Введённые данные формы — как есть, проверяет ядро. */
data class ShiftForm(
    val title: String,
    val category: Category,
    val city: String,
    val address: String,
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime,
    val pay: String,
    val slots: String,
    val description: String,
    val lat: Double?,
    val lon: Double?,
)

class CreateShiftVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val employer = observe { app.users.require(userId) }

    private val _locating = MutableStateFlow(false)
    val locating = _locating.asStateFlow()

    val today: LocalDate get() = c.clock.now().toLocalDate()

    fun locate(onFix: (Double, Double) -> Unit) {
        if (_locating.value) return
        viewModelScope.launch {
            _locating.value = true
            val result = try {
                c.location.current()
            } finally {
                _locating.value = false
            }
            when (result) {
                is LocationResult.Success -> {
                    onFix(result.fix.lat, result.fix.lon)
                    clearFieldError(Field.LOCATION)
                }
                LocationResult.NoPermission -> say("Нет доступа к геопозиции — вставьте ссылку на точку из карт.")
                LocationResult.Disabled -> say("Геолокация выключена — включите её или вставьте ссылку на карту.")
                LocationResult.Timeout -> say("Не удалось определить место. Вставьте ссылку на точку из карт.")
            }
        }
    }

    /** Тихий разбор при вводе: без сообщений, пока пользователь печатает. */
    fun pointFrom(raw: String): Pair<Double, Double>? =
        Validation.parseCoordinates(raw)?.also { clearFieldError(Field.LOCATION) }

    /** Ссылка Яндекс Карт, 2ГИС, Google или координаты «44.95, 34.10». */
    fun parsePoint(raw: String): Pair<Double, Double>? {
        val point = Validation.parseCoordinates(raw)
        if (point == null) say("Не удалось найти координаты. Вставьте ссылку на точку или «широта, долгота».")
        else clearFieldError(Field.LOCATION)
        return point
    }

    fun publish(form: ShiftForm, onCreated: (Long) -> Unit) =
        act(success = "Смена опубликована — исполнители города получили уведомление", onSuccess = { s: Shift -> onCreated(s.id) }) {
            val (start, end) = Validation.shiftInterval(form.date, form.start, form.end)
            val pay = Validation.parsePositiveInt(form.pay, "Оплата", ShiftService.MIN_PAY, ShiftService.MAX_PAY, Field.PAY)
            val slots = Validation.parsePositiveInt(form.slots, "Количество мест", 1, ShiftService.MAX_SLOTS, Field.SLOTS)
            if (form.lat == null || form.lon == null) {
                throw DomainError("Укажите место смены: текущая геопозиция или ссылка на точку в картах.", Field.LOCATION)
            }
            app.shifts.create(
                userId,
                ShiftDraft(form.title, form.category, form.city, form.address, form.lat, form.lon, start, end, pay, slots, form.description),
            )
        }
}

@Composable
fun CreateShiftScreen(userId: Long, onBack: () -> Unit, onCreated: (Long) -> Unit) {
    val vm = rememberVm(key = "create-$userId") { CreateShiftVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val errors by vm.fieldErrors.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val employer = (vm.employer.collectAsStateWithLifecycle().value as? Ui.Ready)?.value
    val context = LocalContext.current
    val today = vm.today

    var title by rememberSaveable { mutableStateOf("") }
    var categoryCode by rememberSaveable { mutableStateOf(Category.WAREHOUSE.code) }
    var city by rememberSaveable { mutableStateOf<String?>(null) }
    var address by rememberSaveable { mutableStateOf("") }
    var dateDay by rememberSaveable { mutableStateOf(today.plusDays(1).toEpochDay()) }
    var startMin by rememberSaveable { mutableStateOf(9 * 60) }
    var endMin by rememberSaveable { mutableStateOf(18 * 60) }
    var pay by rememberSaveable { mutableStateOf("") }
    var slots by rememberSaveable { mutableStateOf("1") }
    var description by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableStateOf<Double?>(null) }
    var lon by rememberSaveable { mutableStateOf<Double?>(null) }
    var pointText by rememberSaveable { mutableStateOf("") }
    var dialog by rememberSaveable { mutableStateOf("") }

    val category = Category.fromCode(categoryCode) ?: Category.WAREHOUSE
    val cityName = city ?: employer?.city.orEmpty()
    val date = LocalDate.ofEpochDay(dateDay)
    val start = LocalTime.of(startMin / 60, startMin % 60)
    val end = LocalTime.of(endMin / 60, endMin % 60)
    val withLocation = rememberLocationAccess(onDenied = { vm.say("Без доступа к геопозиции вставьте ссылку на точку из карт.") })
    val form = ShiftForm(title, category, cityName, address, date, start, end, pay, slots, description, lat, lon)

    ScreenScaffold(
        title = "Новая смена",
        onBack = onBack,
        bottomBar = {
            BottomActions {
                Button(onClick = { vm.publish(form, onCreated) }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Опубликовать смену")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            FormField("Название", title, { title = it; vm.clearFieldError(Field.TITLE) }, error = errors[Field.TITLE], placeholder = "Комплектовщик на склад")
            PickerField("Категория", category.title, onClick = { dialog = "category" })
            SectionTitle("Когда")
            PickerField("Дата", "${Format.fullDate(date.atStartOfDay())}, ${Format.weekday(date.atStartOfDay())}", onClick = { dialog = "date" }, error = errors[Field.DATE])
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField("Начало", String.format(Locale.ROOT, "%02d:%02d", start.hour, start.minute), onClick = { dialog = "start" }, modifier = Modifier.weight(1f))
                PickerField(
                    "Конец",
                    String.format(Locale.ROOT, "%02d:%02d", end.hour, end.minute) + if (!end.isAfter(start)) " (+1 день)" else "",
                    onClick = { dialog = "end" },
                    modifier = Modifier.weight(1f),
                )
            }
            errors[Field.TIME]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            SectionTitle("Оплата и места")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FormField("Оплата за смену, ₽", pay, { pay = it.filter(Char::isDigit).take(6); vm.clearFieldError(Field.PAY) },
                    modifier = Modifier.weight(1.4f), error = errors[Field.PAY], keyboardType = KeyboardType.Number)
                FormField("Мест", slots, { slots = it.filter(Char::isDigit).take(3); vm.clearFieldError(Field.SLOTS) },
                    modifier = Modifier.weight(1f), error = errors[Field.SLOTS], keyboardType = KeyboardType.Number)
            }
            SectionTitle("Где")
            PickerField("Город", cityName, onClick = { dialog = "city" }, error = errors[Field.CITY])
            FormField("Адрес", address, { address = it; vm.clearFieldError(Field.ADDRESS) }, error = errors[Field.ADDRESS], placeholder = "ул. Промышленная, 12, склад 3")
            LocationBlock(
                city = cityName,
                lat = lat,
                lon = lon,
                error = errors[Field.LOCATION],
                locating = locating,
                pointText = pointText,
                onPointText = { text ->
                    pointText = text
                    // Вставили ссылку или координаты — точка определяется сразу, без кнопки.
                    vm.pointFrom(text)?.let { (a, b) -> lat = a; lon = b }
                },
                onApply = { vm.parsePoint(pointText)?.let { (a, b) -> lat = a; lon = b } },
                onLocate = { withLocation { vm.locate { a, b -> lat = a; lon = b } } },
                onSearch = { Intents.searchMap(context, "$cityName, $address") },
                onShow = { if (lat != null && lon != null) Intents.openMap(context, lat!!, lon!!, address.ifBlank { title }) },
            )
            SectionTitle("Описание")
            FormField(
                "Что делать, дресс-код, как найти вход",
                description,
                { description = it.take(1000); vm.clearFieldError(Field.DESCRIPTION) },
                error = errors[Field.DESCRIPTION],
                singleLine = false,
                minLines = 3,
                imeAction = ImeAction.Default,
                hint = "${description.length}/1000",
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    when (dialog) {
        "category" -> CategoryPickerDialog(category, onPick = { categoryCode = it.code; dialog = "" }, onDismiss = { dialog = "" })
        "date" -> DatePickDialog(date, today, today.plusDays(60), onPick = { dateDay = it.toEpochDay(); dialog = ""; vm.clearFieldError(Field.DATE) }, onDismiss = { dialog = "" })
        "start" -> TimePickDialog("Начало смены", start, onPick = { startMin = it.hour * 60 + it.minute; dialog = ""; vm.clearFieldError(Field.TIME) }, onDismiss = { dialog = "" })
        "end" -> TimePickDialog("Конец смены", end, onPick = { endMin = it.hour * 60 + it.minute; dialog = ""; vm.clearFieldError(Field.TIME) }, onDismiss = { dialog = "" })
        "city" -> CityPickerDialog(cityName, onPick = { city = it; dialog = ""; vm.clearFieldError(Field.CITY) }, onDismiss = { dialog = "" })
    }
}

@Composable
private fun LocationBlock(
    city: String,
    lat: Double?,
    lon: Double?,
    error: String?,
    locating: Boolean,
    pointText: String,
    onPointText: (String) -> Unit,
    onApply: () -> Unit,
    onLocate: () -> Unit,
    onSearch: () -> Unit,
    onShow: () -> Unit,
) {
    val rules = LocalContainer.current.rules
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Place, contentDescription = null, tint = if (lat != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Точка на карте", style = MaterialTheme.typography.titleSmall)
                    val center = Regions.city(city)
                    Text(
                        if (lat == null || lon == null) "Нужна для отметки прихода в радиусе ${rules.checkinRadiusM} м"
                        else String.format(Locale.ROOT, "%.5f, %.5f", lat, lon) +
                            (center?.let { " · " + String.format(Locale.ROOT, "%.1f", Geo.distanceM(lat, lon, it.lat, it.lon) / 1000).replace('.', ',') + " км от центра" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (lat != null) TextButton(onClick = onShow) { Text("Проверить") }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLocate, enabled = !locating, modifier = Modifier.weight(1f)) {
                    if (locating) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Я на месте")
                }
                OutlinedButton(onClick = onSearch, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Найти в картах")
                }
            }
            OutlinedTextField(
                value = pointText,
                onValueChange = onPointText,
                label = { Text("Ссылка на точку или координаты") },
                placeholder = { Text("https://yandex.ru/maps/?pt=…") },
                singleLine = true,
                supportingText = { Text("Ссылка из Яндекс Карт, 2ГИС или Google — точка определится сама") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onApply() }),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CategoryPickerDialog(selected: Category, onPick: (Category) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Категория") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Category.entries.forEach { cat ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { onPick(cat) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = cat == selected, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        CategoryBadge(cat)
                        Spacer(Modifier.width(10.dp))
                        Text(cat.title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}
