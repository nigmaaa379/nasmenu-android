package ru.nasmenu.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.extraColors

/** Форма «чек»: скруглённый верх и зубчатый нижний край отрывной ленты. */
class ReceiptShape(private val corner: Dp = 18.dp, private val tooth: Dp = 7.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { corner.toPx() }
        val t = with(density) { tooth.toPx() }
        val teeth = (size.width / (t * 2)).toInt().coerceAtLeast(1)
        val step = size.width / teeth
        val bottom = size.height - t
        val path = Path().apply {
            moveTo(0f, r)
            quadraticTo(0f, 0f, r, 0f)
            lineTo(size.width - r, 0f)
            quadraticTo(size.width, 0f, size.width, r)
            lineTo(size.width, bottom)
            for (i in teeth downTo 1) {
                val x = i * step
                lineTo(x - step / 2, size.height)
                lineTo(x - step, bottom)
            }
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Карточка-чек — фирменный элемент: сводки, коды, суммы.
 * Фон рисуется по форме чека без обрезки содержимого: обрезка по невыпуклому контуру
 * усложняет попадание нажатий по кнопкам внутри чека и не нужна — отступы и так держат текст внутри.
 */
@Composable
fun Receipt(
    modifier: Modifier = Modifier,
    color: Color = extraColors.receipt,
    contentColor: Color = extraColors.onReceipt,
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier.background(color, ReceiptShape()).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 26.dp),
            content = content,
        )
    }
}

/** Текст с подложкой «розовый маркер», как «К выплате» на лендинге. */
@Composable
fun highlighted(text: String, background: Color = extraColors.highlight, color: Color = extraColors.onHighlight) =
    buildAnnotatedString { withStyle(SpanStyle(background = background, color = color)) { append(" $text ") } }
