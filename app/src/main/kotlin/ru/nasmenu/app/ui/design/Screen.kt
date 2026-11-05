package ru.nasmenu.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena

/** Максимальная ширина содержимого на планшетах и в альбомной ориентации. */
val ContentMaxWidth = 560.dp

/**
 * Экран на синем фоне. Корневой экран вкладки — заголовок «КАПС ═══» слева в одной строке с действиями;
 * вложенный ([onBack] задан) — с заголовком по центру и кнопкой «Назад».
 * Содержимое — ленивый список, центрированный по ширине [ContentMaxWidth].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroundScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    onRefresh: (suspend () -> Unit)? = null,
    notice: Notice? = null,
    onNoticeDismiss: () -> Unit = {},
    spacing: androidx.compose.ui.unit.Dp = 16.dp,
    listState: LazyListState = rememberLazyListState(),
    inlineTitle: Boolean = onBack != null,
    navigation: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val c = Theme.colors
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = c.ground,
        scrolledContainerColor = c.ground,
        titleContentColor = c.onGround,
        navigationIconContentColor = c.onGround,
        actionIconContentColor = c.onGround,
    )
    val behavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(behavior.nestedScrollConnection),
        containerColor = c.ground,
        contentColor = c.onGround,
        topBar = {
            if (!inlineTitle) {
                // Компактная шапка без пустой полосы сверху: «КОШЕЛЁК ═══════» и действия в одной строке.
                TopAppBar(
                    title = { RuledTitle(title) },
                    actions = actions,
                    colors = colors,
                    scrollBehavior = behavior,
                )
            } else {
                Column(Modifier.background(c.ground)) {
                    CenterAlignedTopAppBar(
                        title = { BarTitle(title) },
                        navigationIcon = { if (navigation != null) navigation() else if (onBack != null) BackButton(onBack) },
                        actions = actions,
                        colors = colors,
                        scrollBehavior = behavior,
                    )
                    HeaderRule()
                }
            }
        },
        bottomBar = bottomBar,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            RefreshContainer(onRefresh) {
                CenteredList(listState, spacing, content)
            }
            NoticeHost(notice, onNoticeDismiss)
        }
    }
}

/**
 * Заголовок корневого экрана в стиле лендинга: КАПС и двойная линия до края — «КОШЕЛЁК ═══════».
 */
@Composable
private fun RuledTitle(title: String) {
    val color = Theme.colors.onGround
    Row(
        Modifier.fillMaxWidth().padding(end = 16.dp).headerSemantics(title),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = smena(TextRole.TITLE).copy(fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = (-0.01).em))
        Canvas(Modifier.weight(1f).widthIn(min = 24.dp).height(7.dp)) {
            val h = 2.dp.toPx()
            drawRect(color, Offset(0f, 0f), Size(size.width, h))
            drawRect(color, Offset(0f, h + 3.dp.toPx()), Size(size.width, h))
        }
    }
}

/** Заголовок вложенного экрана: компактный КАПС брендовым шрифтом по центру. */
@Composable
private fun BarTitle(title: String) {
    Text(
        title.uppercase(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = smena(TextRole.TITLE).copy(fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = 0.02.em),
        modifier = Modifier.headerSemantics(title),
    )
}

/** Двойная «чековая» линия под панелью: отделяет шапку от прокручиваемого содержимого. */
@Composable
private fun HeaderRule() {
    val color = Theme.colors.onGround.copy(alpha = 0.45f)
    BoxWithConstraints(Modifier.fillMaxWidth().background(Theme.colors.ground)) {
        val side = maxOf(Theme.gutter, (maxWidth - ContentMaxWidth) / 2)
        Canvas(Modifier.fillMaxWidth().padding(start = side, end = side, bottom = 6.dp).height(5.dp)) {
            val h = 1.5.dp.toPx()
            drawRect(color, Offset(0f, 0f), Size(size.width, h))
            drawRect(color, Offset(0f, size.height - h), Size(size.width, h))
        }
    }
}

/** Экранный диктор и тесты читают заголовок как есть, а не по буквам капсом. */
private fun Modifier.headerSemantics(title: String): Modifier = clearAndSetSemantics {
    text = AnnotatedString(title)
    heading()
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(SIcons.back, contentDescription = "Назад") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshContainer(onRefresh: (suspend () -> Unit)?, content: @Composable () -> Unit) {
    if (onRefresh == null) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                try {
                    onRefresh()
                } finally {
                    refreshing = false
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { content() }
}

/** Ленивый список с полями [Theme.gutter] и шириной не больше [ContentMaxWidth]. */
@Composable
fun CenteredList(
    state: LazyListState,
    spacing: androidx.compose.ui.unit.Dp,
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxOf(Theme.gutter, (maxWidth - ContentMaxWidth) / 2)
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

/** Панель действий внизу экрана (кнопка записи на смену): синий фон, тонкая линия сверху. */
@Composable
fun BottomActionBar(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Theme.colors.ground)) {
        HorizontalDivider(color = Theme.colors.onGround.copy(alpha = 0.25f), thickness = 1.dp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = maxOf(Theme.gutter, (maxWidth - ContentMaxWidth) / 2)
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = side, end = side, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

/** Вкладка нижней панели. */
data class TabItem<T>(val key: T, val title: String, val icon: ImageVector)

/** Нижняя панель вкладок: «корпус» кассового аппарата, выбранная вкладка — розовая, без «пилюли». */
@Composable
fun <T> SmenaTabBar(items: List<TabItem<T>>, selected: T, onSelect: (T) -> Unit) {
    val c = Theme.colors
    NavigationBar(containerColor = c.housing, contentColor = c.onHousing, tonalElevation = 0.dp) {
        items.forEach { item ->
            NavigationBarItem(
                selected = item.key == selected,
                onClick = { onSelect(item.key) },
                icon = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text(item.title, style = smena(TextRole.CHIP).copy(fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = c.pink,
                    selectedTextColor = c.pink,
                    unselectedIconColor = c.onHousing.copy(alpha = 0.62f),
                    unselectedTextColor = c.onHousing.copy(alpha = 0.62f),
                    indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            )
        }
    }
}

/** Отступ в списке. */
fun LazyListScope.spacer(height: androidx.compose.ui.unit.Dp) = item { Box(Modifier.height(height)) }

/** Растянуть элемент за поля экрана (горизонтальная лента чипов от края до края). */
fun Modifier.bleed(horizontal: androidx.compose.ui.unit.Dp): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val extra = horizontal.roundToPx()
        val width = constraints.maxWidth + extra * 2
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
    },
)
