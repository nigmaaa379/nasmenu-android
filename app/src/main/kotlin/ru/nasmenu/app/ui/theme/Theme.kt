package ru.nasmenu.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Палитра «НаСмену» — те же цвета, что в iOS (Theme.swift).
 * Синий «стол» (ground), на нём бумажные чеки (paper) с чернилами (ink) и розовым маркером.
 */
@Immutable
data class SmenaColors(
    val ground: Color,
    val paper: Color,
    val ink: Color,
    val inkSoft: Color,
    val onGround: Color,
    val pink: Color = Color(0xFFFF4F8B),
    val pinkSoft: Color = Color(0xFFFFB3CC),
    val markerInk: Color = Color(0xFF17181C),
    val housing: Color = Color(0xFF222429),
    val housingHi: Color = Color(0xFF383B43),
    val onHousing: Color = Color(0xFFE9EAE6),
    val positive: Color,
    val negative: Color,
) {
    val onGroundDim: Color get() = onGround.copy(alpha = 0.82f)
    val rule: Color get() = ink.copy(alpha = 0.32f)
}

val LightSmenaColors = SmenaColors(
    ground = Color(0xFF2443E3),
    paper = Color(0xFFF5F6F3),
    ink = Color(0xFF17181C),
    inkSoft = Color(0xFF50545C),
    onGround = Color(0xFFF5F6F3),
    positive = Color(0xFF1B7F45),
    negative = Color(0xFFC2263A),
)

val DarkSmenaColors = SmenaColors(
    ground = Color(0xFF16258A),
    paper = Color(0xFF25272D),
    ink = Color(0xFFECEDE9),
    inkSoft = Color(0xFFA9ADB5),
    onGround = Color(0xFFF5F6F3),
    positive = Color(0xFF5BD08A),
    negative = Color(0xFFFF7A86),
)

/** Тёмный текст на светлой «бумажной» кнопке — не меняется в тёмной теме. */
val PaperButtonInk = Color(0xFF17181C)

val LocalSmenaColors = staticCompositionLocalOf { LightSmenaColors }

/** Токены дизайна: цвета и размеры, как `Theme` в iOS. */
object Theme {
    val colors: SmenaColors
        @Composable @ReadOnlyComposable get() = LocalSmenaColors.current

    val gutter = 18.dp
    val tooth = 8.dp
    val radius = 10.dp
}

@Composable
fun SmenaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkSmenaColors else LightSmenaColors
    // Material-компоненты (календарь, переключатели, меню, листы) — в цветах бумаги и маркера.
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = colors.ink,
        onPrimary = colors.paper,
        primaryContainer = colors.pink,
        onPrimaryContainer = colors.markerInk,
        secondary = colors.pink,
        onSecondary = colors.markerInk,
        secondaryContainer = colors.pinkSoft,
        onSecondaryContainer = colors.markerInk,
        tertiary = colors.pink,
        onTertiary = colors.markerInk,
        background = colors.ground,
        onBackground = colors.onGround,
        surface = colors.paper,
        onSurface = colors.ink,
        surfaceVariant = colors.paper,
        onSurfaceVariant = colors.inkSoft,
        surfaceContainerLowest = colors.paper,
        surfaceContainerLow = colors.paper,
        surfaceContainer = colors.paper,
        surfaceContainerHigh = colors.paper,
        surfaceContainerHighest = colors.paper,
        surfaceTint = Color.Transparent,
        outline = colors.ink.copy(alpha = 0.5f),
        outlineVariant = colors.rule,
        error = colors.negative,
        onError = colors.paper,
        scrim = Color.Black.copy(alpha = 0.45f),
    )
    CompositionLocalProvider(LocalSmenaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = SmenaTypography, content = content)
    }
}
