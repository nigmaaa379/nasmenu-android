package ru.nasmenu.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.nasmenu.app.ui.theme.Brand

private const val SLIP = "M7 2h10a3 3 0 0 1 3 3v16.5l-2-1.5-2 1.5-2-1.5-2 1.5-2-1.5-2 1.5-2-1.5-2 1.5V5a3 3 0 0 1 3-3z"
private const val CHECK = "M8.3 11.3l2.6 2.6 4.9-5.2"

/** Знак НаСмену: розовый чек с зубчатым краем и галочкой — как на лендинге. */
@Composable
fun BrandMark(size: Dp = 28.dp, slip: Color = Brand.Pink, check: Color = Brand.Ink, modifier: Modifier = Modifier) {
    val vector = remember(slip, check) {
        ImageVector.Builder("nasmenu", 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(SLIP), fill = SolidColor(slip))
            .addPath(
                addPathNodes(CHECK), stroke = SolidColor(check), strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }
    Image(rememberVectorPainter(vector), contentDescription = null, modifier = modifier.size(size))
}

/** Словесный знак: «на» тонким и «смену» жирным, строчными. */
@Composable
fun Wordmark(fontSize: TextUnit = 22.sp, color: Color = LocalContentColor.current, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val style = TextStyle(fontSize = fontSize, letterSpacing = (-0.4).sp, color = color)
        Text("на", style = style.copy(fontWeight = FontWeight.Light))
        Text("смену", style = style.copy(fontWeight = FontWeight.ExtraBold))
    }
}

@Composable
fun Logo(modifier: Modifier = Modifier, markSize: Dp = 28.dp, fontSize: TextUnit = 22.sp, color: Color = LocalContentColor.current) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BrandMark(markSize)
        Wordmark(fontSize, color)
    }
}
