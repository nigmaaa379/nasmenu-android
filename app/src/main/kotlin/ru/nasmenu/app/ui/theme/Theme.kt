package ru.nasmenu.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Цвета бренда из лендинга: кобальт, бумага, чернила, розовый маркер, графит корпуса принтера. */
object Brand {
    val Cobalt = Color(0xFF2443E3)
    val Paper = Color(0xFFF5F6F3)
    val Ink = Color(0xFF17181C)
    val InkSoft = Color(0xFF50545C)
    val Pink = Color(0xFFFF4F8B)
    val PinkSoft = Color(0xFFFFB3CC)
    val Housing = Color(0xFF222429)
    val HousingHi = Color(0xFF383B43)
    val OnHousing = Color(0xFFE9EAE6)
    val Success = Color(0xFF1E8E5A)
    val Warning = Color(0xFFB7791F)
}

@Immutable
data class ExtraColors(
    val receipt: Color,
    val onReceipt: Color,
    val highlight: Color,
    val onHighlight: Color,
    val bar: Color,
    val barSelected: Color,
    val onBar: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
)

private val LightExtra = ExtraColors(
    receipt = Color.White, onReceipt = Brand.Ink, highlight = Brand.PinkSoft, onHighlight = Brand.Ink,
    bar = Brand.Housing, barSelected = Brand.HousingHi, onBar = Brand.OnHousing,
    success = Brand.Success, successContainer = Color(0xFFDDF3E7), warning = Brand.Warning, warningContainer = Color(0xFFFBEFD9),
)

private val DarkExtra = ExtraColors(
    receipt = Color(0xFF1F2126), onReceipt = Brand.OnHousing, highlight = Color(0xFF8C2A50), onHighlight = Color.White,
    bar = Color(0xFF0B0C0F), barSelected = Brand.HousingHi, onBar = Brand.OnHousing,
    success = Color(0xFF6FD3A0), successContainer = Color(0xFF153826), warning = Color(0xFFF2C26B), warningContainer = Color(0xFF3B2C10),
)

val LocalExtraColors = staticCompositionLocalOf { LightExtra }

private val LightScheme = lightColorScheme(
    primary = Brand.Cobalt, onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF), onPrimaryContainer = Color(0xFF0B1A6E),
    secondary = Color(0xFFC2185B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE0EA), onSecondaryContainer = Color(0xFF5A0A26),
    tertiary = Brand.Housing, onTertiary = Brand.OnHousing,
    background = Brand.Paper, onBackground = Brand.Ink,
    surface = Brand.Paper, onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFE6E7E3), onSurfaceVariant = Brand.InkSoft,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFAF8),
    surfaceContainer = Color(0xFFEFF0EC), surfaceContainerHigh = Color(0xFFE9EAE6), surfaceContainerHighest = Color(0xFFE2E3DF),
    outline = Color(0xFFB9BCB5), outlineVariant = Color(0xFFDDDFDA),
    error = Color(0xFFC62828), onError = Color.White, errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF9AAAFF), onPrimary = Color(0xFF0B1A6E),
    primaryContainer = Color(0xFF1C33B5), onPrimaryContainer = Color(0xFFDDE3FF),
    secondary = Color(0xFFFF8FB4), onSecondary = Color(0xFF5A0A26),
    secondaryContainer = Color(0xFF5A1631), onSecondaryContainer = Color(0xFFFFD9E5),
    tertiary = Brand.OnHousing, onTertiary = Brand.Housing,
    background = Color(0xFF121317), onBackground = Brand.OnHousing,
    surface = Color(0xFF121317), onSurface = Brand.OnHousing,
    surfaceVariant = Color(0xFF2A2C32), onSurfaceVariant = Color(0xFFB4B7BE),
    surfaceContainerLowest = Color(0xFF0D0E11), surfaceContainerLow = Color(0xFF1A1B20),
    surfaceContainer = Color(0xFF1E2025), surfaceContainerHigh = Color(0xFF282A30), surfaceContainerHighest = Color(0xFF32343B),
    outline = Color(0xFF5B5E66), outlineVariant = Color(0xFF34363D),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

private val base = Typography()
private val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

/** Цифры «как на чеке»: моноширинные. */
object Mono {
    val amount = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    val big = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp)
    val code = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 44.sp, letterSpacing = 8.sp)
    val small = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 13.sp)
}

@Composable
fun NaSmenuTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtraColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = AppTypography, content = content)
    }
}

val extraColors: ExtraColors
    @Composable get() = LocalExtraColors.current
