package ru.nasmenu.app.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.app.ui.theme.tracking
import kotlin.math.min

/** Контур логотипа: чек со скруглённым верхом и зубцами снизу (сетка 24×24, как в iOS). */
fun receiptLogoPath(size: Size): Path {
    val scale = min(size.width, size.height) / 24f
    val ox = size.width / 2 - 12 * scale
    val oy = size.height / 2 - 12 * scale
    fun x(v: Float) = ox + v * scale
    fun y(v: Float) = oy + v * scale
    val r = 3 * scale
    return Path().apply {
        moveTo(x(7f), y(2f))
        lineTo(x(17f), y(2f))
        arcTo(Rect(x(20f) - 2 * r, y(2f), x(20f), y(2f) + 2 * r), -90f, 90f, false)
        lineTo(x(20f), y(21.5f))
        listOf(18f to 20f, 16f to 21.5f, 14f to 20f, 12f to 21.5f, 10f to 20f, 8f to 21.5f, 6f to 20f, 4f to 21.5f)
            .forEach { (a, b) -> lineTo(x(a), y(b)) }
        lineTo(x(4f), y(5f))
        arcTo(Rect(x(4f), y(2f), x(4f) + 2 * r, y(2f) + 2 * r), 180f, 90f, false)
        close()
    }
}

@Composable
fun LogoMark(size: Dp = 28.dp, modifier: Modifier = Modifier) {
    val pink = Theme.colors.pink
    val ink = Theme.colors.markerInk
    Canvas(modifier.size(size)) {
        drawPath(receiptLogoPath(this.size), pink)
        val scale = min(this.size.width, this.size.height) / 24f
        val ox = this.size.width / 2 - 12 * scale
        val oy = this.size.height / 2 - 12 * scale
        val check = Path().apply {
            moveTo(ox + 8.3f * scale, oy + 11.3f * scale)
            lineTo(ox + 10.9f * scale, oy + 13.9f * scale)
            lineTo(ox + 15.8f * scale, oy + 8.7f * scale)
        }
        drawPath(check, ink, style = Stroke(width = 2.5f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** «на» светлым + «смену» сверхжирным, с логотипом. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, color: Color = Theme.colors.onGround, scale: Float = 1f) {
    val light = smena(TextRole.BRAND_LIGHT)
    val heavy = smena(TextRole.BRAND_HEAVY)
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontFamily = light.fontFamily, fontWeight = light.fontWeight)) { append("на") }
        withStyle(SpanStyle(fontFamily = heavy.fontFamily, fontWeight = heavy.fontWeight)) { append("смену") }
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = "НаСмену" },
        horizontalArrangement = Arrangement.spacedBy((9 * scale).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoMark(size = (28 * scale).dp)
        androidx.compose.material3.Text(
            text,
            style = heavy.copy(fontSize = heavy.fontSize * scale, letterSpacing = tracking(-0.6f, 19f)),
            color = color,
        )
    }
}
