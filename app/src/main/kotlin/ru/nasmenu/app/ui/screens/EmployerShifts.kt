package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.ShiftStatusBadge
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.StateMessage
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.TitleBlock
import ru.nasmenu.app.ui.design.cardClickable
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import java.time.Instant

/** Смены компании: предстоящие и прошедшие, публикация новой. */
@Composable
fun EmployerShiftsScreen(state: MainTabsState) {
    val app = state.app
    val model = state.employerShifts
    val verified = app.profile?.verified == true
    LaunchedEffect(Unit) { model.load() }
    GroundScreen(
        title = "Мои смены",
        actions = {
            IconButton(onClick = { state.formOpen = true }, enabled = verified) {
                Icon(SIcons.plus, contentDescription = "Новая смена",
                    tint = if (verified) Theme.colors.onGround else Theme.colors.onGround.copy(alpha = 0.4f))
            }
        },
        onRefresh = { model.load() },
    ) {
        if (!verified) {
            item {
                InfoNote("Компания на проверке. Публиковать смены можно после проверки — обычно в течение рабочего дня.",
                    icon = SIcons.hourglass, tone = StatusTone.ACCENT)
            }
        }
        val error = model.errorMessage
        when {
            !model.hasLoaded -> item { LoadingState() }
            error != null && model.upcoming.isEmpty() && model.past.isEmpty() -> item { ErrorState(error) { model.load() } }
            else -> {
                if (verified) {
                    item { SmenaButton("Опубликовать смену", onClick = { state.formOpen = true }, kind = ButtonKind.PAPER, icon = SIcons.plus) }
                }
                if (model.upcoming.isEmpty() && model.past.isEmpty()) {
                    item {
                        StateMessage(SIcons.addEvent, "Смен пока нет",
                            "Опубликуйте смену — исполнители города увидят её в ленте и получат уведомление в Telegram.")
                    }
                }
                if (model.upcoming.isNotEmpty()) {
                    item { SectionHeading("Предстоящие", Modifier.padding(top = 8.dp)) }
                    items(model.upcoming, key = { "u${it.id}" }) { shift ->
                        EmployerShiftCard(shift, app.now(), showsCode = true) { state.push(Route.Roster(shift)) }
                    }
                }
                if (model.past.isNotEmpty()) {
                    item { SectionHeading("Прошедшие", Modifier.padding(top = 8.dp)) }
                    items(model.past, key = { "p${it.id}" }) { shift ->
                        EmployerShiftCard(shift, app.now(), showsCode = false) { state.push(Route.Roster(shift)) }
                    }
                }
            }
        }
    }
}

/** Карточка смены компании: время, сколько записалось, код прихода. */
@Composable
private fun EmployerShiftCard(shift: Shift, now: Instant, showsCode: Boolean, onClick: () -> Unit) {
    PaperCard(Modifier.cardClickable("Открыть состав смены", onClick).semantics(mergeDescendants = true) {}) {
        TitleBlock(shift.category, shift.title, Format.shiftWhen(shift.startsAt, shift.endsAt, now)) { ShiftStatusBadge(shift, now) }
        DashedDivider()
        LeaderRow("Записались", "${shift.booked} из${Format.NBSP}${shift.slots}", icon = SIcons.people)
        LeaderRow("Оплата", Format.money(shift.pay), icon = SIcons.ruble)
        shift.funding?.let { funding ->
            LeaderRow("Безопасная сделка", icon = SIcons.shield) { StatusBadge(funding.status.title, funding.status.tone) }
        }
        val code = shift.checkinCode
        if (showsCode && shift.status == ShiftStatus.OPEN && shift.endsAt > now && code != null) {
            LeaderRow("Код прихода", icon = SIcons.number) { MarkedText(code, TextRole.BODY_BOLD) }
        }
    }
}
