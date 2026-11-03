package ru.nasmenu.app.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import java.time.Instant

/** Нажатие на карточку — лёгкое затемнение и уменьшение, как CardButtonStyle в iOS. */
fun Modifier.cardClickable(label: String, onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(if (pressed) 0.85f else 1f, tween(150), label = "cardAlpha")
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, tween(150), label = "cardScale")
    this
        .graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
        }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
}

/** Строка с адресом и значком метки. */
@Composable
fun AddressRow(address: String, maxLines: Int = 2) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(SIcons.pin, contentDescription = null, tint = Theme.colors.inkSoft, modifier = Modifier.size(15.dp).padding(top = 1.dp))
        SText(address, TextRole.CAPTION, color = Theme.colors.ink, maxLines = maxLines)
    }
}

/** Значок категории и заголовок с подписью. */
@Composable
fun TitleBlock(category: String, title: String, subtitle: String, modifier: Modifier = Modifier, iconSize: androidx.compose.ui.unit.Dp = 40.dp,
               trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        CategoryIcon(category, iconSize)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SText(title, TextRole.HEADLINE, color = Theme.colors.ink)
            SText(subtitle, TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
        trailing()
    }
}

/** Ряд, который переносится в колонку, если не помещается по ширине (ViewThatFits). */
@Composable
fun FitsRow(first: @Composable () -> Unit, second: @Composable () -> Unit, trailing: @Composable () -> Unit) {
    Layout(contents = listOf(first, second, trailing)) { (a, b, t), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val pa = a.map { it.measure(loose.copy(maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
        val pb = b.map { it.measure(loose.copy(maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
        val pt = t.map { it.measure(loose.copy(maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
        val gap = 8.dp.roundToPx()
        val total = pa.sumOf { it.width } + gap + pb.sumOf { it.width } + gap + pt.sumOf { it.width }
        val width = constraints.maxWidth
        if (total <= width) {
            val all = pa + pb + pt
            fun base(p: androidx.compose.ui.layout.Placeable): Int =
                p[androidx.compose.ui.layout.FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: p.height
            val baseline = all.maxOf { base(it) }
            val height = all.maxOf { baseline - base(it) + it.height }
            layout(width, height) {
                var x = 0
                pa.forEach { it.place(x, baseline - base(it)); x += it.width + gap }
                pb.forEach { it.place(x, baseline - base(it)); x += it.width }
                pt.forEach { it.place(width - it.width, baseline - base(it)) }
            }
        } else {
            val rows = listOf(pa, pb, pt)
            val vGap = 4.dp.roundToPx()
            val height = rows.sumOf { r -> r.maxOfOrNull { it.height } ?: 0 } + vGap * 2
            layout(width, height) {
                var y = 0
                rows.forEach { row ->
                    row.forEach { it.place(0, y) }
                    y += (row.maxOfOrNull { it.height } ?: 0) + vGap
                }
            }
        }
    }
}

/** Карточка смены в ленте: вид работы, время, адрес, оплата, свободные места. */
@Composable
fun ShiftCard(shift: Shift, now: Instant, onClick: () -> Unit) {
    val c = Theme.colors
    val employer = shift.employer
    val subtitle = if (employer == null) shift.categoryTitle
    else "${employer.name} · ★${Format.NBSP}${Format.rating(employer.rating, employer.ratingCount)}"
    PaperCard(Modifier.cardClickable("Открыть подробности смены", onClick).semantics(mergeDescendants = true) {}) {
        TitleBlock(shift.category, shift.title, subtitle)
        LeaderRow(Format.shiftWhen(shift.startsAt, shift.endsAt, now), Format.hours(shift.hours), icon = SIcons.clock)
        AddressRow(shift.address)
        ShiftBadges(shift)
        DashedDivider()
        FitsRow(
            first = { MarkedText(Format.money(shift.pay), TextRole.TOTAL) },
            second = { SText("${Format.money(shift.hourlyPay)}/ч", TextRole.CAPTION, color = c.inkSoft) },
            trailing = {
                SText(
                    if (shift.freeSlots > 0) "Свободно ${shift.freeSlots} из${Format.NBSP}${shift.slots}" else "Мест нет",
                    TextRole.CAPTION_BOLD,
                    color = if (shift.freeSlots > 0) c.ink else c.negative,
                )
            },
        )
    }
}

/** Статус смены для работодателя. */
@Composable
fun ShiftStatusBadge(shift: Shift, now: Instant) {
    val (title, tone) = when (shift.status) {
        ShiftStatus.OPEN -> when {
            now >= shift.endsAt -> "Прошла" to StatusTone.NEUTRAL
            now >= shift.startsAt -> "Идёт" to StatusTone.POSITIVE
            else -> "Открыта" to StatusTone.POSITIVE
        }
        ShiftStatus.CANCELLED -> "Отменена" to StatusTone.NEUTRAL
        ShiftStatus.CLOSED -> "Закрыта" to StatusTone.NEUTRAL
    }
    StatusBadge(title, tone)
}

@Composable
fun HSpace(width: androidx.compose.ui.unit.Dp) = Spacer(Modifier.width(width))

/** Метки смены: «Оплата гарантирована», «Для своей команды», «Срочно», гарантия выхода, страховка. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ShiftBadges(shift: Shift) {
    val badges = ru.nasmenu.core.domain.BusinessText.badges(shift)
    if (!shift.funded && badges.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        if (shift.funded) GuaranteedBadge()
        badges.forEach { (title, tone) -> StatusBadge(title, tone) }
    }
}
