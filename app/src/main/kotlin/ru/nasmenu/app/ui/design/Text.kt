package ru.nasmenu.app.ui.design

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.app.ui.theme.tracking

/** Текст в роли дизайн-системы. `tracking` — в пунктах, как `.tracking()` в SwiftUI. */
@Composable
fun SText(
    text: String,
    role: TextRole,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    uppercase: Boolean = false,
    tracking: Float = 0f,
    align: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    val style = smena(role)
    Text(
        text = if (uppercase) text.uppercase() else text,
        modifier = modifier,
        style = if (tracking != 0f) style.copy(letterSpacing = tracking(tracking, style.fontSize.value)) else style,
        color = color,
        textAlign = align,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
    )
}

@Composable
fun SText(text: AnnotatedString, role: TextRole, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(text = text, modifier = modifier, style = smena(role), color = color)
}

/** Заголовок раздела внутри бумажной карточки («О работе», «Адрес», «Настройки»). */
@Composable
fun CardSectionTitle(text: String, modifier: Modifier = Modifier) {
    SText(text, TextRole.SECTION, modifier = modifier.semanticsHeading(), color = Theme.colors.ink, uppercase = true, tracking = 1f)
}
