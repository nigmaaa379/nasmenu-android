package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.CityPicker
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.MetaLine
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.ShiftCard
import ru.nasmenu.app.ui.design.StateMessage
import ru.nasmenu.app.ui.design.bleed
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format

/** Лента открытых смен: город, категории, подгрузка страниц. */
@Composable
fun FeedScreen(state: MainTabsState) {
    val app = state.app
    val model = state.feed
    val meta = app.meta
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) { if (!model.hasLoaded) model.refresh() }

    val summary = if (!model.hasLoaded) model.city else {
        val count = Format.count(model.shifts.size, "смена", "смены", "смен")
        "${model.city} · ${if (model.hasMore) "больше $count" else count}"
    }

    GroundScreen(
        title = "Смены",
        actions = {
            if (meta != null) CityPicker(meta, model.city, onSelect = { scope.launch { model.selectCity(it) } }, onGround = true)
        },
        onRefresh = { model.refresh() },
        spacing = 12.dp,
    ) {
        item { MetaLine(summary) }
        item {
            LazyRow(
                Modifier.bleed(Theme.gutter).semantics { contentDescription = "Вид работы" },
                contentPadding = PaddingValues(horizontal = Theme.gutter, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    val selected = model.category == null
                    ChipButton(selected, onClick = { scope.launch { model.selectCategory(null) } },
                        modifier = Modifier.semantics { this.selected = selected }) { ChipLabel("Все") }
                }
                items(meta?.categories ?: emptyList(), key = { it.code }) { category ->
                    val selected = model.category == category.code
                    ChipButton(selected, onClick = { scope.launch { model.selectCategory(category.code) } },
                        modifier = Modifier.semantics { this.selected = selected }) {
                        ChipLabel(category.title, SIcons.category(category.code))
                    }
                }
            }
        }
        val error = model.errorMessage
        when {
            !model.hasLoaded || (model.isLoading && model.shifts.isEmpty()) -> item { LoadingState("Ищем смены…") }
            error != null && model.shifts.isEmpty() -> item { ErrorState(error) { model.refresh() } }
            model.shifts.isEmpty() -> item {
                val kind = if (model.category == null) "" else " этого вида"
                StateMessage(SIcons.noShifts, "Пока нет смен",
                    "В городе ${model.city} сейчас нет открытых смен$kind. Загляните позже или выберите другой город.") {
                    if (model.category != null) {
                        AsyncButton("Показать все", action = { model.selectCategory(null) }, kind = ButtonKind.PAPER,
                            modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth())
                    }
                }
            }
            else -> {
                items(model.shifts, key = { it.id }) { shift ->
                    LaunchedEffect(shift.id) { model.loadMoreIfNeeded(shift) }
                    ShiftCard(shift, app.now()) { state.push(Route.ShiftDetail(shift.id, shift)) }
                }
                item {
                    if (model.isLoadingMore) {
                        Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Theme.colors.onGround, strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp).semantics { contentDescription = "Загружаем ещё" })
                        }
                    } else if (error != null) {
                        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(SIcons.warning, null, tint = Theme.colors.onGround, modifier = Modifier.size(15.dp))
                            SText(error, TextRole.CAPTION, color = Theme.colors.onGround)
                        }
                    }
                }
            }
        }
    }
}
