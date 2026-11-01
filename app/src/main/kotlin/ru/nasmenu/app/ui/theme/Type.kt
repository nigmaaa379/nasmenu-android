package ru.nasmenu.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ru.nasmenu.app.R

/** Martian Mono (SIL OFL 1.1), как в iOS: начертания Light, Regular, Bold, Heavy и узкое Condensed Heavy. */
val SmenaMono = FontFamily(
    Font(R.font.smena_mono_light, FontWeight.Light),
    Font(R.font.smena_mono_regular, FontWeight.Normal),
    Font(R.font.smena_mono_bold, FontWeight.Bold),
    Font(R.font.smena_mono_heavy, FontWeight.Black),
)
val SmenaMonoCondensed = FontFamily(Font(R.font.smena_mono_condensed_heavy, FontWeight.Black))

/** Роли текста — один в один с `TextRole` в iOS. Размеры в sp: масштабируются системной настройкой шрифта. */
enum class TextRole { DISPLAY, TITLE, HEADLINE, SECTION, TOTAL, NUMBER, BODY, BODY_BOLD, CALLOUT, CAPTION, CAPTION_BOLD, BUTTON, CHIP, BRAND_HEAVY, BRAND_LIGHT }

private fun style(family: FontFamily, weight: FontWeight, size: TextUnit, lineHeight: Float = 1.28f) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size,
    lineHeight = (size.value * lineHeight).sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

fun smena(role: TextRole): TextStyle = when (role) {
    TextRole.DISPLAY -> style(SmenaMonoCondensed, FontWeight.Black, 34.sp, 1.08f)
    TextRole.TITLE -> style(SmenaMonoCondensed, FontWeight.Black, 24.sp, 1.15f)
    TextRole.HEADLINE -> style(SmenaMono, FontWeight.Bold, 16.sp)
    TextRole.SECTION -> style(SmenaMonoCondensed, FontWeight.Black, 14.sp)
    TextRole.TOTAL -> style(SmenaMonoCondensed, FontWeight.Black, 28.sp, 1.15f)
    TextRole.NUMBER -> style(SmenaMonoCondensed, FontWeight.Black, 44.sp, 1.1f)
    TextRole.BODY -> style(SmenaMono, FontWeight.Normal, 15.sp, 1.35f)
    TextRole.BODY_BOLD -> style(SmenaMono, FontWeight.Bold, 15.sp)
    TextRole.CALLOUT -> style(SmenaMono, FontWeight.Normal, 13.5.sp, 1.35f)
    TextRole.CAPTION -> style(SmenaMono, FontWeight.Normal, 12.5.sp, 1.35f)
    TextRole.CAPTION_BOLD -> style(SmenaMono, FontWeight.Bold, 12.5.sp)
    TextRole.BUTTON -> style(SmenaMono, FontWeight.Bold, 15.sp)
    TextRole.CHIP -> style(SmenaMono, FontWeight.Bold, 12.5.sp)
    TextRole.BRAND_HEAVY -> style(SmenaMono, FontWeight.Black, 19.sp)
    TextRole.BRAND_LIGHT -> style(SmenaMono, FontWeight.Light, 19.sp)
}

/** Трекинг iOS в пунктах → em для шрифта заданного размера. */
fun tracking(points: Float, fontSize: Float): TextUnit = (points / fontSize).em

val SmenaTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = SmenaMonoCondensed, fontWeight = FontWeight.Black),
        displayMedium = displayMedium.copy(fontFamily = SmenaMonoCondensed, fontWeight = FontWeight.Black),
        displaySmall = displaySmall.copy(fontFamily = SmenaMonoCondensed, fontWeight = FontWeight.Black),
        // Крупный заголовок экрана (как large title iOS) и заголовок свёрнутой панели.
        headlineLarge = headlineLarge.copy(fontFamily = SmenaMonoCondensed, fontWeight = FontWeight.Black),
        headlineMedium = style(SmenaMonoCondensed, FontWeight.Black, 32.sp, 1.1f),
        headlineSmall = style(SmenaMonoCondensed, FontWeight.Black, 22.sp, 1.15f),
        titleLarge = style(SmenaMonoCondensed, FontWeight.Black, 17.sp, 1.2f),
        titleMedium = style(SmenaMono, FontWeight.Bold, 15.sp),
        titleSmall = style(SmenaMono, FontWeight.Bold, 13.5.sp),
        bodyLarge = smena(TextRole.BODY),
        bodyMedium = smena(TextRole.CALLOUT),
        bodySmall = smena(TextRole.CAPTION),
        labelLarge = style(SmenaMono, FontWeight.Bold, 14.sp),
        labelMedium = style(SmenaMono, FontWeight.Bold, 12.sp),
        labelSmall = style(SmenaMono, FontWeight.Bold, 10.sp),
    )
}
