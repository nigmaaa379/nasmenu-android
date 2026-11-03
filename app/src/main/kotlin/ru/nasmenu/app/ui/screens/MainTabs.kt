package ru.nasmenu.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AdminModel
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.EmployerShiftsModel
import ru.nasmenu.app.feature.MyBookingsModel
import ru.nasmenu.app.feature.ShiftFeedModel
import ru.nasmenu.app.feature.DocumentsModel
import ru.nasmenu.app.feature.SupportModel
import ru.nasmenu.app.feature.TariffsModel
import ru.nasmenu.app.feature.TeamModel
import ru.nasmenu.app.feature.WorkerTeamsModel
import ru.nasmenu.app.push.Notifications
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.feature.WalletModel
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SmenaTabBar
import ru.nasmenu.app.ui.design.TabItem
import ru.nasmenu.core.model.Shift

enum class MainTab { FEED, BOOKINGS, EMPLOYER_SHIFTS, WALLET, ADMIN, PROFILE }

/** Вложенный экран вкладки. */
sealed interface Route {
    data class ShiftDetail(val shiftId: Int, val preview: Shift?) : Route
    data class Roster(val shift: Shift) : Route
    data object Documents : Route
    /** Поддержка пользователя или обращения в админке. */
    data class Support(val admin: Boolean = false) : Route
    data class SupportTicket(val id: Int, val admin: Boolean = false) : Route
    /** Компания: тарифы и своя команда. */
    data object Tariffs : Route
    data object Team : Route
    /** Исполнитель: уровень, команды компаний, приглашения в штат. */
    data object WorkerTeams : Route
}

/** Переключение вкладок из глубины экранов и сигнал «Мои смены» обновиться. */
class TabRouter(initial: MainTab) {
    var selection by mutableStateOf(initial)
    var bookingsVersion by mutableIntStateOf(0)
}

/** Состояние вкладок: модели экранов живут, пока пользователь не сменился, у каждой вкладки свой стек. */
class MainTabsState(val app: AppModel, val apiBase: String = "") {
    private val profile = requireNotNull(app.profile)
    val initialTab = if (profile.isWorker) MainTab.FEED else MainTab.EMPLOYER_SHIFTS
    val router = TabRouter(initialTab)
    private val stacks = MainTab.entries.associateWith { mutableStateListOf<Route>() }

    val feed by lazy { ShiftFeedModel(app.api, profile.city) }
    val bookings by lazy { MyBookingsModel(app.api, app.now) { app.refreshMe() } }
    val wallet by lazy { WalletModel(app.api, apiBase, BuildConfig.DEBUG) }
    val employerShifts by lazy { EmployerShiftsModel(app.api, app.now) }
    val admin by lazy { AdminModel(app.api) }
    val documents by lazy { DocumentsModel(app.api, apiBase, BuildConfig.DEBUG) { app.refreshMe() } }
    val support by lazy { SupportModel(app.api) { app.refreshMe() } }
    val adminSupport by lazy { SupportModel(app.api, admin = true) }
    val tariffs by lazy { TariffsModel(app.api) { app.refreshMe() } }
    val team by lazy { TeamModel(app.api) { app.refreshMe() } }
    val workerTeams by lazy { WorkerTeamsModel(app.api) { app.refreshMe() } }

    /** Лист оферты открыт вручную (из профиля или раздела «Документы»). */
    var offerOpen by mutableStateOf(false)

    /** Открыта форма новой смены (поверх вкладок, как полноэкранный лист). */
    var formOpen by mutableStateOf(false)

    fun stack(tab: MainTab): SnapshotStateList<Route> = stacks.getValue(tab)
    fun push(route: Route) = stack(router.selection).add(route)
    fun pop() {
        val stack = stack(router.selection)
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    val tabs: List<TabItem<MainTab>>
        get() = buildList {
            if (profile.isWorker) {
                add(TabItem(MainTab.FEED, "Смены", SIcons.tabFeed))
                add(TabItem(MainTab.BOOKINGS, "Мои смены", SIcons.tabBookings))
            } else {
                add(TabItem(MainTab.EMPLOYER_SHIFTS, "Мои смены", SIcons.tabEmployer))
            }
            add(TabItem(MainTab.WALLET, "Кошелёк", SIcons.tabWallet))
            if (app.me?.isAdmin == true) add(TabItem(MainTab.ADMIN, "Админ", SIcons.tabAdmin))
            add(TabItem(MainTab.PROFILE, "Профиль", SIcons.tabProfile))
        }
}

/** Вкладки: исполнитель — смены, мои смены; компания — свои смены; у обоих кошелёк; админ — панель; профиль. */
@Composable
fun MainTabs(app: AppModel, env: AppEnvironment) {
    val state = remember { MainTabsState(app, env.serverUrl) }
    val router = state.router
    val holder = rememberSaveableStateHolder()
    val selection = router.selection
    val stack = state.stack(selection)
    val top = stack.lastOrNull()
    // Карточка смены у исполнителя открывается без панели вкладок (hidesBottomBarWhenPushed).
    val showTabBar = top !is Route.ShiftDetail

    // Пуши: разрешение спрашивается один раз (Android 13+), токен уходит на сервер при каждом входе в приложение.
    val context = LocalContext.current
    val appScope = LocalAppScope.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) appScope.launch { app.registerPush() }
    }
    LaunchedEffect(app.me?.userId, app.isDemo) {
        if (!app.isDemo && Notifications.shouldAsk(context)) {
            Notifications.markAsked(context)
            runCatching { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        app.registerPush()
    }

    BackHandler(enabled = stack.isNotEmpty() && !state.formOpen) { state.pop() }
    BackHandler(enabled = stack.isEmpty() && selection != state.initialTab && !state.formOpen) { router.selection = state.initialTab }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (showTabBar) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
        ) {
            AnimatedContent(
                targetState = selection to stack.size,
                transitionSpec = {
                    val (fromTab, fromDepth) = initialState
                    val (toTab, toDepth) = targetState
                    if (fromTab != toTab) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    } else if (toDepth > fromDepth) {
                        slideInHorizontally(tween(260)) { it } togetherWith slideOutHorizontally(tween(260)) { -it / 4 } + fadeOut(tween(260))
                    } else {
                        slideInHorizontally(tween(260)) { -it / 4 } + fadeIn(tween(260)) togetherWith slideOutHorizontally(tween(260)) { it }
                    }
                },
                label = "tabs",
            ) { (tab, depth) ->
                val route = state.stack(tab).getOrNull(depth - 1)
                holder.SaveableStateProvider("$tab/$depth/${route?.hashCode() ?: 0}") {
                    if (route == null) TabRoot(tab, state, env) else RouteScreen(route, state)
                }
            }
        }
        if (showTabBar) {
            SmenaTabBar(state.tabs, selection) { tab ->
                if (tab == router.selection) {
                    // Повторное нажатие на вкладку возвращает к её началу.
                    state.stack(tab).clear()
                } else {
                    router.selection = tab
                }
            }
        }
    }
    AnimatedVisibility(
        visible = state.formOpen,
        enter = slideInVertically(tween(300)) { it },
        exit = slideOutVertically(tween(250)) { it },
    ) {
        ShiftFormScreen(state)
    }
    }
    if (state.offerOpen || app.offerPrompt) {
        OfferSheet(app, state.apiBase, BuildConfig.DEBUG) { state.offerOpen = false }
    }
}

@Composable
private fun TabRoot(tab: MainTab, state: MainTabsState, env: AppEnvironment) {
    when (tab) {
        MainTab.FEED -> FeedScreen(state)
        MainTab.BOOKINGS -> MyShiftsScreen(state)
        MainTab.EMPLOYER_SHIFTS -> EmployerShiftsScreen(state)
        MainTab.WALLET -> WalletScreen(state)
        MainTab.ADMIN -> AdminScreen(state)
        MainTab.PROFILE -> ProfileScreen(state.app, env, onDocuments = { state.push(Route.Documents) },
            onOffer = { state.app.offerPostponed = false; state.offerOpen = true },
            onSupport = { state.push(Route.Support()) },
            onTariffs = { state.push(Route.Tariffs) },
            onTeam = { state.push(Route.Team) },
            onWorkerTeams = { state.push(Route.WorkerTeams) })
    }
}

@Composable
private fun RouteScreen(route: Route, state: MainTabsState) {
    when (route) {
        is Route.ShiftDetail -> ShiftDetailScreen(route, state)
        is Route.Roster -> RosterScreen(route, state)
        Route.Documents -> DocumentsScreen(state)
        is Route.Support -> SupportScreen(state, route.admin)
        is Route.SupportTicket -> SupportTicketScreen(route, state)
        Route.Tariffs -> TariffsScreen(state)
        Route.Team -> TeamScreen(state)
        Route.WorkerTeams -> WorkerTeamsScreen(state)
    }
}
