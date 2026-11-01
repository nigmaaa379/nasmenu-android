package ru.nasmenu.app.ui.employer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.DeepLink
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.RootActions
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.common.HelpScreen
import ru.nasmenu.app.ui.common.InboxScreen
import ru.nasmenu.app.ui.common.ProfileTab
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.HomeNavBar
import ru.nasmenu.app.ui.components.InboxAction
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.Logo
import ru.nasmenu.app.ui.components.NavItem
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.RatingText
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.ShiftCard
import ru.nasmenu.app.ui.components.ShiftStatusPill
import ru.nasmenu.app.ui.components.StatusPill
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.app.ui.theme.extraColors
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.User

/** Отметившиеся исполнители, которых ждёт подтверждение, — по всем сменам компании. */
internal fun awaiting(c: AppContainer, employerId: Long): List<Pair<Shift, RosterEntry>> =
    c.app.shifts.listForEmployer(employerId, includePast = true).flatMap { shift ->
        c.app.bookings.roster(employerId, shift.id)
            .filter { it.booking.status == BookingStatus.CHECKED_OUT || it.booking.status == BookingStatus.CHECKED_IN && !shift.endsAt.isAfter(c.clock.now()) }
            .map { shift to it }
    }.sortedBy { it.first.endsAt }

class EmployerHomeVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    data class Badges(val unread: Int, val awaiting: Int)

    val badges = observe { Badges(app.notices.unreadCount(userId), awaiting(c, userId).size) }
}

@Composable
fun EmployerHome(user: User, pending: DeepLink?, actions: RootActions) {
    val nav = rememberNavController()
    LaunchedEffect(pending) {
        if (pending != null) {
            nav.navigate(pending.shiftId?.let { "eshift/$it" } ?: "inbox")
            actions.consumeLink()
        }
    }
    NavHost(nav, startDestination = "home") {
        composable("home") { EmployerTabs(user, nav, actions) }
        composable("create") {
            CreateShiftScreen(user.id, onBack = { nav.popBackStack() }, onCreated = { id ->
                nav.navigate("eshift/$id") { popUpTo("home") }
            })
        }
        composable("eshift/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            EmployerShiftScreen(user.id, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() })
        }
        composable("inbox") { InboxScreen(user.id, onBack = { nav.popBackStack() }, onOpenShift = { nav.navigate("eshift/$it") }) }
        composable("help") { HelpScreen(onBack = { nav.popBackStack() }) }
    }
}

@Composable
private fun EmployerTabs(user: User, nav: NavHostController, actions: RootActions) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val home = rememberVm(key = "ehome-${user.id}") { EmployerHomeVm(it, user.id) }
    val badges = (home.badges.collectAsStateWithLifecycle().value as? Ui.Ready)?.value
    val items = listOf(
        NavItem("Смены", Icons.Outlined.ViewAgenda),
        NavItem("Подтвердить", Icons.Outlined.FactCheck, badges?.awaiting ?: 0),
        NavItem("Профиль", Icons.Outlined.AccountCircle),
    )
    ScreenScaffold(
        title = "НаСмену",
        onBack = null,
        titleContent = { Logo() },
        actions = { InboxAction(badges?.unread ?: 0) { nav.navigate("inbox") } },
        bottomBar = { HomeNavBar(items, tab) { tab = it } },
        floatingActionButton = {
            if (tab == 0 && user.verified && !user.blocked) {
                ExtendedFloatingActionButton(
                    onClick = { nav.navigate("create") },
                    // Material 3 убирает подпись расширенной кнопки из семантики — озвучиваем явно.
                    modifier = Modifier.semantics { contentDescription = "Новая смена" },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text("Новая смена") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> EmployerShiftsTab(user, onOpen = { nav.navigate("eshift/$it") }, onCreate = { nav.navigate("create") })
                1 -> AwaitingTab(user.id, onOpen = { nav.navigate("eshift/$it") })
                else -> ProfileTab(user.id, onHelp = { nav.navigate("help") }, actions = actions)
            }
        }
    }
}

// --- Смены компании ------------------------------------------------------------------------

class EmployerShiftsVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val showAll = kotlinx.coroutines.flow.MutableStateFlow(false)

    val state = observe(showAll) { all -> app.shifts.listForEmployer(userId, includePast = all) }
}

@Composable
private fun EmployerShiftsTab(user: User, onOpen: (Long) -> Unit, onCreate: () -> Unit) {
    val vm = rememberVm(key = "eshifts-${user.id}") { EmployerShiftsVm(it, user.id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val all by vm.showAll.collectAsStateWithLifecycle()
    UiContent(state) { shifts ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Смены компании", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !all, onClick = { vm.showAll.value = false }, label = { Text("Актуальные") })
                    FilterChip(selected = all, onClick = { vm.showAll.value = true }, label = { Text("Все, включая архив") })
                }
            }
            if (!user.verified || user.blocked) item { VerificationBanner(user) }
            if (shifts.isEmpty()) {
                item {
                    EmptyState(Icons.Outlined.ViewAgenda, "Смен пока нет", "Опубликуйте смену — исполнители города получат уведомление.") {
                        if (user.verified && !user.blocked) Button(onClick = onCreate) { Text("Создать смену") }
                    }
                }
            }
            items(shifts, key = { it.id }) { shift ->
                ShiftCard(
                    shift,
                    onClick = { onOpen(shift.id) },
                    badge = {
                        if (shift.status != ShiftStatus.OPEN) ShiftStatusPill(shift)
                        else Pill("${shift.booked} из ${shift.slots}", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    },
                )
            }
        }
    }
}

@Composable
private fun VerificationBanner(user: User) {
    val x = extraColors
    Surface(color = x.warningContainer, contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.HourglassTop, contentDescription = null, tint = x.warning)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(if (user.blocked) "Аккаунт компании заблокирован" else "Компания на проверке", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (user.blocked) "Публикация смен недоступна. Свяжитесь с администратором сервиса."
                    else "Администратор проверит ИНН и контакты, после этого можно публиковать смены. " +
                        "Проверка — в «Профиль → Режим администратора → Компании».",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// --- Ждут подтверждения ------------------------------------------------------------------------

class AwaitingVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val state = observe { awaiting(c, userId) }

    fun confirm(bookingId: Long, pay: Int) = act(success = "Смена подтверждена, исполнителю начислено ${Format.money(pay)}") {
        val result = app.attendance.confirm(userId, bookingId)
        c.plan(result.booking, result.shift)
    }
}

@Composable
private fun AwaitingTab(userId: Long, onOpen: (Long) -> Unit) {
    val vm = rememberVm(key = "await-$userId") { AwaitingVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val rules = ru.nasmenu.app.ui.LocalContainer.current.rules
    UiContent(state) { list ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Ждут подтверждения", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Подтвердите отработанные смены — оплата начислится исполнителю. Без ответа смена подтвердится сама через ${rules.autoConfirmAfterH} ч.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list.isEmpty()) {
                item { EmptyState(Icons.Outlined.TaskAlt, "Всё подтверждено", "Новые завершённые смены появятся здесь.") }
            }
            items(list, key = { it.second.booking.id }) { (shift, entry) ->
                Card(
                    onClick = { onOpen(shift.id) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.worker.fullName, style = MaterialTheme.typography.titleMedium)
                                Text("${shift.title} · ${Format.range(shift.startsAt, shift.endsAt)}", style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Format.money(shift.pay), style = Mono.amount, maxLines = 1, softWrap = false)
                                RatingText(entry.worker)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(entry.booking.status)
                            entry.booking.checkinAt?.let {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "пришёл ${Format.time(it)}" + (entry.booking.checkoutAt?.let { o -> " · ушёл ${Format.time(o)}" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Row(Modifier.padding(top = 8.dp)) {
                            TextButton(onClick = { onOpen(shift.id) }) { Text("Состав смены") }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { vm.confirm(entry.booking.id, shift.pay) }, enabled = !busy) { Text("Подтвердить") }
                        }
                    }
                }
            }
        }
    }
}
