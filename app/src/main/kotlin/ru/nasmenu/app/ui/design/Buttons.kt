package ru.nasmenu.app.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.theme.PaperButtonInk
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.app.ui.theme.tracking

enum class ButtonKind { INK, PAPER, GHOST, OUTLINE, PINK, DANGER }

/**
 * Область для действий кнопок, которые должны доработать даже после закрытия экрана
 * (как `Task {}` в iOS): подключение к серверу, выход, отправка формы.
 */
val LocalAppScope = staticCompositionLocalOf<CoroutineScope> { MainScope() }

private val shape = RoundedCornerShape(Theme.radius)

/** Кнопка «НаСмену»: прописные буквы, рамка 2, нажатие — лёгкое уменьшение. Высота 54 (компактная — 48). */
@Composable
fun SmenaButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.INK,
    compact: Boolean = false,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val c = Theme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val foreground = when (kind) {
        ButtonKind.INK -> c.paper
        ButtonKind.PAPER -> PaperButtonInk
        ButtonKind.GHOST -> if (pressed) PaperButtonInk else c.onGround
        ButtonKind.OUTLINE -> c.ink
        ButtonKind.PINK -> c.markerInk
        ButtonKind.DANGER -> c.negative
    }
    val background = when (kind) {
        ButtonKind.INK -> if (pressed) c.ink.copy(alpha = 0.85f) else c.ink
        ButtonKind.PAPER -> if (pressed) Color.White else c.onGround
        ButtonKind.GHOST -> if (pressed) c.onGround else Color.Transparent
        ButtonKind.OUTLINE -> if (pressed) c.ink.copy(alpha = 0.08f) else Color.Transparent
        ButtonKind.PINK -> if (pressed) c.pinkSoft else c.pink
        ButtonKind.DANGER -> if (pressed) c.negative.copy(alpha = 0.1f) else Color.Transparent
    }
    val border = when (kind) {
        ButtonKind.INK, ButtonKind.PAPER, ButtonKind.PINK -> background
        ButtonKind.GHOST -> if (pressed) c.onGround else c.onGround.copy(alpha = 0.72f)
        ButtonKind.OUTLINE -> c.ink
        ButtonKind.DANGER -> c.negative
    }
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, tween(150), label = "press")
    val role = if (compact) TextRole.CHIP else TextRole.BUTTON
    Row(
        modifier
            .then(if (compact) Modifier else Modifier.fillMaxWidth())
            .scale(scale)
            .alpha(if (enabled) 1f else 0.45f)
            .background(background, shape)
            .border(BorderStroke(2.dp, border), shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = if (compact) 48.dp else 54.dp)
            .padding(horizontal = if (compact) 14.dp else 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground, LocalTextStyle provides smena(role)) {
            content()
        }
    }
}

/** Подпись кнопки: иконка + текст прописными. */
@Composable
fun ButtonLabel(text: String, icon: ImageVector? = null, compact: Boolean = false) {
    if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(if (compact) 16.dp else 18.dp))
    androidx.compose.material3.Text(
        text.uppercase(),
        style = smena(if (compact) TextRole.CHIP else TextRole.BUTTON),
        color = LocalContentColor.current,
        textAlign = TextAlign.Center,
        maxLines = 2,
    )
}

@Composable
fun SmenaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.INK,
    compact: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    SmenaButton(onClick, modifier, kind, compact, enabled) { ButtonLabel(text, icon, compact) }
}

/** Кнопка с асинхронным действием: пока идёт запрос — спиннер вместо подписи и повторное нажатие заблокировано. */
@Composable
fun AsyncButton(
    text: String,
    action: suspend () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.INK,
    compact: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val scope = LocalAppScope.current
    var running by remember { mutableStateOf(false) }
    SmenaButton(
        onClick = {
            if (running) return@SmenaButton
            running = true
            scope.launch {
                try {
                    action()
                } finally {
                    running = false
                }
            }
        },
        modifier = modifier.semantics { if (running) stateDescription = "Загрузка" },
        kind = kind,
        compact = compact,
        enabled = enabled && !running,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(
                Modifier.alpha(if (running) 0f else 1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { ButtonLabel(text, icon, compact) }
            if (running) {
                CircularProgressIndicator(
                    Modifier.size(20.dp).semantics { contentDescription = "Загрузка" },
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

/** Фильтр-«чип»: на синем фоне (по умолчанию) или на бумаге. */
@Composable
fun ChipButton(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onGround: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val c = Theme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val foreground = if (onGround) (if (selected) PaperButtonInk else c.onGround) else (if (selected) c.paper else c.ink)
    val background = if (onGround) {
        if (selected) c.onGround else if (pressed) c.onGround.copy(alpha = 0.18f) else Color.Transparent
    } else {
        if (selected) c.ink else if (pressed) c.ink.copy(alpha = 0.08f) else Color.Transparent
    }
    val border = if (onGround) (if (selected) c.onGround else c.onGround.copy(alpha = 0.6f)) else (if (selected) c.ink else c.ink.copy(alpha = 0.5f))
    Row(
        modifier
            .background(background, shape)
            .border(BorderStroke(1.5.dp, border), shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = smena(TextRole.CHIP)
        CompositionLocalProvider(
            LocalContentColor provides foreground,
            LocalTextStyle provides style.copy(letterSpacing = tracking(0.5f, style.fontSize.value)),
        ) { content() }
    }
}

@Composable
fun ChipLabel(text: String, icon: ImageVector? = null) {
    if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
    androidx.compose.material3.Text(text.uppercase(), style = LocalTextStyle.current, color = LocalContentColor.current, maxLines = 1)
}
