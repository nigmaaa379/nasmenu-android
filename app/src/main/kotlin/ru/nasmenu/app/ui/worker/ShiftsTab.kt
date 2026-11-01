package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.CityPickerDialog
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.ShiftCard
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.User
import ru.nasmenu.core.reference.Category

data class ShiftItem(val shift: Shift, val employer: User?, val mine: Boolean)

data class ShiftsState(val city: String, val items: List<ShiftItem>)

class ShiftsVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val category = MutableStateFlow<Category?>(null)

    val state = observe(category) { cat ->
        val user = app.users.require(userId)
        val mine = app.bookings.listForWorker(userId).map { it.shift.id }.toSet()
        val shifts = app.shifts.listOpen(user.city, cat, limit = 100)
        val employers = shifts.map { it.employerId }.distinct().associateWith { app.users.getAny(it) }
        ShiftsState(user.city, shifts.map { ShiftItem(it, employers[it.employerId], it.id in mine) })
    }

    fun setCity(city: String) = act(success = "Показываем смены: $city") { app.users.setCity(userId, city) }
}

@Composable
fun ShiftsTab(userId: Long, onOpen: (Long) -> Unit) {
    val vm = rememberVm(key = "shifts-$userId") { ShiftsVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    var pickCity by rememberSaveable { mutableStateOf(false) }

    UiContent(state) { s ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Смены рядом", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            if (s.items.isEmpty()) "Пока пусто" else "Открыто: ${s.items.size}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AssistChip(
                        onClick = { pickCity = true },
                        label = { Text(s.city) },
                        leadingIcon = { Icon(Icons.Outlined.Place, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = { Icon(Icons.Outlined.ExpandMore, contentDescription = "Сменить город", modifier = Modifier.size(18.dp)) },
                    )
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                    item { FilterChip(selected = category == null, onClick = { vm.category.value = null }, label = { Text("Все") }) }
                    items(Category.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { vm.category.value = if (category == cat) null else cat },
                            label = { Text(cat.title) },
                        )
                    }
                }
            }
            if (s.items.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Outlined.WorkOutline,
                        "Открытых смен пока нет",
                        if (category == null) "Новые смены в городе ${s.city} придут уведомлением — если оно включено в профиле."
                        else "В категории «${category?.title}» сейчас пусто. Посмотрите все смены.",
                        modifier = Modifier.padding(top = 24.dp),
                    ) {
                        OutlinedButton(onClick = { pickCity = true }) { Text("Другой город") }
                    }
                }
            }
            items(s.items, key = { it.shift.id }) { item ->
                ShiftCard(
                    item.shift,
                    onClick = { onOpen(item.shift.id) },
                    employer = item.employer,
                    badge = if (item.mine) {
                        {
                            Pill("Вы записаны", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                        }
                    } else {
                        null
                    },
                )
            }
            item { Spacer(Modifier.size(1.dp)) }
        }
        if (pickCity) {
            CityPickerDialog(s.city, onPick = { vm.setCity(it); pickCity = false }, onDismiss = { pickCity = false })
        }
    }
}
