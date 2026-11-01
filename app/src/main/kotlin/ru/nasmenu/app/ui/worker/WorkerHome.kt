package ru.nasmenu.app.ui.worker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import ru.nasmenu.app.ui.RootActions
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.common.HelpScreen
import ru.nasmenu.app.ui.common.InboxScreen
import ru.nasmenu.app.ui.common.ProfileTab
import ru.nasmenu.app.ui.components.HomeNavBar
import ru.nasmenu.app.ui.components.InboxAction
import ru.nasmenu.app.ui.components.Logo
import ru.nasmenu.app.ui.components.NavItem
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.core.model.User

/** Счётчики для шапки и нижней панели. */
class HomeVm(c: AppContainer, userId: Long, activeCount: (AppContainer) -> Int) : BaseVm(c) {
    data class Badges(val unread: Int, val active: Int)

    val badges = observe { Badges(app.notices.unreadCount(userId), activeCount(c)) }
}

@Composable
fun WorkerHome(user: User, pending: DeepLink?, actions: RootActions) {
    val nav = rememberNavController()
    LaunchedEffect(pending) {
        if (pending != null) {
            nav.navigate(pending.shiftId?.let { "shift/$it" } ?: "inbox")
            actions.consumeLink()
        }
    }
    NavHost(nav, startDestination = "home") {
        composable("home") { WorkerTabs(user, nav, actions) }
        composable("shift/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            ShiftDetailScreen(user.id, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() })
        }
        composable("inbox") { InboxScreen(user.id, onBack = { nav.popBackStack() }, onOpenShift = { nav.navigate("shift/$it") }) }
        composable("help") { HelpScreen(onBack = { nav.popBackStack() }) }
    }
}

@Composable
private fun WorkerTabs(user: User, nav: NavHostController, actions: RootActions) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val home = rememberVm(key = "home-${user.id}") { c ->
        HomeVm(c, user.id) { it.app.bookings.listForWorker(user.id).size }
    }
    val badges = (home.badges.collectAsStateWithLifecycle().value as? Ui.Ready)?.value
    val items = listOf(
        NavItem("Смены", Icons.Outlined.Search),
        NavItem("Мои смены", Icons.Outlined.EventAvailable, badges?.active ?: 0),
        NavItem("Заработок", Icons.Outlined.Payments),
        NavItem("Профиль", Icons.Outlined.AccountCircle),
    )
    ScreenScaffold(
        title = "НаСмену",
        onBack = null,
        titleContent = { Logo() },
        actions = { InboxAction(badges?.unread ?: 0) { nav.navigate("inbox") } },
        bottomBar = { HomeNavBar(items, tab) { tab = it } },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> ShiftsTab(user.id, onOpen = { nav.navigate("shift/$it") })
                1 -> MyShiftsTab(user.id, onOpen = { nav.navigate("shift/$it") }, onFind = { tab = 0 })
                2 -> EarningsTab(user.id)
                else -> ProfileTab(user.id, onHelp = { nav.navigate("help") }, actions = actions)
            }
        }
    }
}
