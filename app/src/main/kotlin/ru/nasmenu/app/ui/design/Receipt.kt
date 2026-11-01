package ru.nasmenu.app.ui.design

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import kotlin.math.max
import kotlin.math.roundToInt

/** Край термобумаги: зубцы сверху и/или снизу. */
class ZigzagShape(private val tooth: Dp = Theme.tooth, private val top: Boolean = true, private val bottom: Boolean = true) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(path(size, with(density) { tooth.toPx() }))

    fun path(size: Size, tooth: Float): Path {
        val count = max(1, (size.width / (tooth * 2.4f)).roundToInt())
        val step = size.width / count
        return Path().apply {
            moveTo(0f, if (top) tooth else 0f)
            if (top) {
                for (i in 0 until count) {
                    val x = i * step
                    lineTo(x + step / 2, 0f)
                    lineTo(x + step, tooth)
                }
            } else {
                lineTo(size.width, 0f)
            }
            lineTo(size.width, size.height - if (bottom) tooth else 0f)
            if (bottom) {
                for (i in 0 until count) {
                    val x = size.width - i * step
                    lineTo(x - step / 2, size.height)
                    lineTo(x - step, size.height - tooth)
                }
            } else {
                lineTo(0f, size.height)
            }
            close()
        }
    }
}

/** Чек: бумага с зубцами, мягкая тень, отступы 20/18. */
@Composable
fun ReceiptCard(
    modifier: Modifier = Modifier,
    top: Boolean = true,
    bottom: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val paper = Theme.colors.paper
    val shape = ZigzagShape(top = top, bottom = bottom)
    val drawn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Modifier.drawBehind {
            val toothPx = Theme.tooth.toPx()
            val path = shape.path(size, toothPx).asAndroidPath()
            drawIntoCanvas { canvas ->
                val paint = Paint().asFrameworkPaint().apply {
                    isAntiAlias = true
                    color = paper.toArgb()
                    setShadowLayer(18.dp.toPx() / 2, 0f, 10.dp.toPx(), Color.Black.copy(alpha = 0.22f).toArgb())
                }
                canvas.nativeCanvas.drawPath(path, paint)
            }
        }
    } else {
        Modifier.shadow(10.dp, shape, clip = false).background(paper, shape)
    }
    Column(
        modifier
            .fillMaxWidth()
            .then(drawn)
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp + if (top) Theme.tooth else 0.dp, bottom = 18.dp + if (bottom) Theme.tooth else 0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Theme.colors.ink) { content() }
    }
}

/** Бумажная карточка без зубцов. */
@Composable
fun PaperCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Theme.colors.paper, RoundedCornerShape(6.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Theme.colors.ink) { content() }
    }
}

/** Заголовок чека между двойными линейками. */
@Composable
fun ReceiptTitle(text: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.semanticsHeading()) {
        val textMax = maxWidth - 44.dp
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            DoubleRule(Modifier.weight(1f))
            SText(text, TextRole.SECTION, color = Theme.colors.ink, uppercase = true, tracking = 1.4f,
                align = TextAlign.Center, maxLines = 2, modifier = Modifier.widthIn(max = textMax))
            DoubleRule(Modifier.weight(1f))
        }
    }
}

@Composable
fun DoubleRule(modifier: Modifier = Modifier, color: Color = Theme.colors.ink) {
    Canvas(modifier.fillMaxWidth().height(5.dp)) {
        val h = 1.5.dp.toPx()
        drawRect(color, Offset(0f, 0f), Size(size.width, h))
        drawRect(color, Offset(0f, h + 2.dp.toPx()), Size(size.width, h))
    }
}

@Composable
fun DashedDivider(modifier: Modifier = Modifier, color: Color = Theme.colors.ink) {
    Canvas(modifier.fillMaxWidth().height(1.5.dp)) {
        drawLine(
            color.copy(alpha = 0.45f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        )
    }
}

/** Пунктирная «отточка» между подписью и значением (точки шагом 5). */
private fun Modifier.dottedLeader(color: Color, from: () -> Float, to: () -> Float, y: () -> Float) = drawBehind {
    val start = from()
    val end = to()
    if (end - start < 4.dp.toPx()) return@drawBehind
    drawLine(
        color, Offset(start, y()), Offset(end, y()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 5.dp.toPx())),
    )
}

/**
 * Раскладка «подпись ……… значение». Если `stack` и строка не помещается — значение уходит под подпись
 * (как `ViewThatFits` в iOS).
 */
@Composable
private fun LeaderLayout(
    modifier: Modifier,
    minLeader: Dp,
    stack: Boolean,
    label: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val rule = Theme.colors.rule
    val leader = remember { FloatArray(3) }
    Layout(
        content = {
            label()
            Box {
                CompositionLocalProvider(LocalTextStyle provides smena(TextRole.BODY_BOLD), LocalContentColor provides Theme.colors.ink) {
                    trailing()
                }
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .dottedLeader(rule, { leader[0] }, { leader[1] }, { leader[2] }),
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val minLeaderPx = minLeader.roundToPx()
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val inline = !stack || measurables[0].maxIntrinsicWidth(constraints.maxHeight) + 2 * gap + minLeaderPx +
            measurables[1].maxIntrinsicWidth(constraints.maxHeight) <= width
        if (inline) {
            val value = measurables[1].measure(loose)
            val label = measurables[0].measure(loose.copy(maxWidth = max(0, width - value.width - 2 * gap - minLeaderPx)))
            val labelBase = label[FirstBaseline].takeIf { it > 0 } ?: label.height
            val valueBase = value[FirstBaseline].takeIf { it > 0 } ?: value.height
            val base = max(labelBase, valueBase)
            val height = max(base - labelBase + label.height, base - valueBase + value.height)
            leader[0] = (label.width + gap).toFloat()
            leader[1] = (width - value.width - gap).toFloat()
            leader[2] = base - 4.dp.toPx()
            layout(width, height) {
                label.place(0, base - labelBase)
                value.place(width - value.width, base - valueBase)
            }
        } else {
            val label = measurables[0].measure(loose.copy(maxWidth = width))
            val value = measurables[1].measure(loose.copy(maxWidth = width))
            val spacing = 2.dp.roundToPx()
            leader[0] = 0f
            leader[1] = 0f
            layout(width, label.height + spacing + value.height) {
                label.place(0, 0)
                value.place(0, label.height + spacing)
            }
        }
    }
}

/** Строка чека «подпись ……… значение» с необязательной иконкой. */
@Composable
fun LeaderRow(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: @Composable () -> Unit,
) {
    LeaderLayout(modifier.semantics(mergeDescendants = true) {}, 16.dp, stack = true, label = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, contentDescription = null, tint = Theme.colors.inkSoft, modifier = Modifier.size(15.dp))
            SText(label, TextRole.CALLOUT, color = Theme.colors.ink)
        }
    }, trailing = trailing)
}

@Composable
fun LeaderRow(label: String, value: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    LeaderRow(label, modifier, icon) { SText(value, TextRole.BODY_BOLD, color = Theme.colors.ink) }
}

/** Розовый маркер под текстом: полоса 64% высоты от 24% сверху, как MarkerHighlight в iOS. */
fun Modifier.marked(color: Color): Modifier = drawBehind {
    drawRect(color, Offset(0f, size.height * 0.24f), Size(size.width, size.height * 0.64f))
}.padding(horizontal = 4.dp)

@Composable
fun MarkedText(text: String, role: TextRole, modifier: Modifier = Modifier, tracking: Float = 0f) {
    SText(text, role, modifier = modifier.marked(Theme.colors.pink), color = Theme.colors.markerInk, tracking = tracking)
}

/** Этап смены с галочкой: «Запись», «Я на месте», «Смена завершена»… */
@Composable
fun TickRow(title: String, value: String?, done: Boolean, modifier: Modifier = Modifier) {
    val color = if (done) Theme.colors.ink else Theme.colors.inkSoft
    val spoken = if (done) "$title: ${value ?: "выполнено"}" else "$title: ещё нет"
    LeaderLayout(modifier.clearAndSetSemantics { contentDescription = spoken }, 12.dp, stack = false, label = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (done) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, null, tint = color, modifier = Modifier.size(16.dp))
            SText(title, TextRole.CALLOUT, color = color)
        }
    }) { SText(value ?: "—", TextRole.BODY_BOLD, color = color) }
}

/** Итог чека: «К выплате ……… 2 500 ₽» с маркером. */
@Composable
fun ReceiptTotal(label: String, value: String, modifier: Modifier = Modifier) {
    Layout(
        content = {
            SText(label, TextRole.SECTION, color = Theme.colors.ink, uppercase = true, tracking = 1f)
            MarkedText(value, TextRole.TOTAL)
        },
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 12.dp.roundToPx()
        val labelIdeal = measurables[0].maxIntrinsicWidth(constraints.maxHeight)
        val valueIdeal = measurables[1].maxIntrinsicWidth(constraints.maxHeight)
        if (labelIdeal + gap + valueIdeal <= width) {
            val label = measurables[0].measure(loose)
            val value = measurables[1].measure(loose)
            val lb = label[FirstBaseline]
            val vb = value[FirstBaseline]
            val base = max(lb, vb)
            val height = max(base - lb + label.height, base - vb + value.height)
            layout(width, height) {
                label.place(0, base - lb)
                value.place(width - value.width, base - vb)
            }
        } else {
            val label = measurables[0].measure(loose)
            val value = measurables[1].measure(loose)
            val spacing = 4.dp.roundToPx()
            layout(width, label.height + spacing + value.height) {
                label.place(0, 0)
                value.place(0, label.height + spacing)
            }
        }
    }
}

@Composable
fun VSpace(height: Dp) = Spacer(Modifier.height(height))
