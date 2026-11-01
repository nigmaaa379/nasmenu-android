package ru.nasmenu.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.material.icons.outlined.DeliveryDining
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.app.ui.theme.extraColors
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.User
import ru.nasmenu.core.reference.Category

val Category.icon: ImageVector
    get() = when (this) {
        Category.WAREHOUSE -> Icons.Outlined.Inventory2
        Category.HOSPITALITY -> Icons.Outlined.Hotel
        Category.FOOD -> Icons.Outlined.Restaurant
        Category.CLEANING -> Icons.Outlined.CleaningServices
        Category.RETAIL -> Icons.Outlined.Storefront
        Category.AGRO -> Icons.Outlined.Agriculture
        Category.CONSTRUCTION -> Icons.Outlined.Construction
        Category.PROMO -> Icons.Outlined.Campaign
        Category.DELIVERY -> Icons.Outlined.DeliveryDining
    }

@Composable
fun CategoryBadge(category: Category, modifier: Modifier = Modifier) {
    Box(
        modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(category.icon, contentDescription = category.title, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** Рейтинг «★ 4,8 (12)» или «новый», если оценок нет. */
@Composable
fun RatingText(user: User, modifier: Modifier = Modifier) {
    val rating = user.rating
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Star, null, Modifier.size(16.dp), tint = if (rating != null) Color(0xFFF2A900) else MaterialTheme.colorScheme.outline)
        Spacer(Modifier.width(2.dp))
        Text(
            if (rating != null) "${Format.rating(rating)} (${user.ratingCount})" else "нет оценок",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Карточка смены в списках. */
@Composable
fun ShiftCard(
    shift: Shift,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    employer: User? = null,
    showSlots: Boolean = true,
    badge: @Composable (() -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Смена ${shift.title}" },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                CategoryBadge(shift.category)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(shift.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${Format.range(shift.startsAt, shift.endsAt)} · ${Format.hours(shift.hours)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(Format.money(shift.pay), style = Mono.amount, color = MaterialTheme.colorScheme.onSurface)
                    Text("за смену", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "${shift.city}, ${shift.address}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (employer != null) {
                    // Имя компании занимает всё свободное место и сокращается последним.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            employer.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        RatingText(employer)
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (badge != null) badge()
                else if (showSlots) {
                    Pill(
                        if (shift.freeSlots > 0) "${shift.freeSlots} ${Format.plural(shift.freeSlots, "место", "места", "мест")}" else "мест нет",
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = container, contentColor = content) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** Человеческие названия статусов записи. */
fun BookingStatus.label(): String = when (this) {
    BookingStatus.BOOKED -> "Записан"
    BookingStatus.CHECKED_IN -> "На месте"
    BookingStatus.CHECKED_OUT -> "Ждёт подтверждения"
    BookingStatus.COMPLETED -> "Выполнено"
    BookingStatus.CANCELLED -> "Отменено"
    BookingStatus.LATE_CANCEL -> "Поздняя отмена"
    BookingStatus.NO_SHOW -> "Невыход"
    BookingStatus.SHIFT_CANCELLED -> "Смена отменена"
}

@Composable
fun StatusPill(status: BookingStatus, modifier: Modifier = Modifier) {
    val x = extraColors
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (status) {
        BookingStatus.BOOKED -> cs.primaryContainer to cs.onPrimaryContainer
        BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT -> x.warningContainer to x.warning
        BookingStatus.COMPLETED -> x.successContainer to x.success
        BookingStatus.NO_SHOW, BookingStatus.LATE_CANCEL -> cs.errorContainer to cs.onErrorContainer
        BookingStatus.CANCELLED, BookingStatus.SHIFT_CANCELLED -> cs.surfaceContainerHigh to cs.onSurfaceVariant
    }
    Pill(status.label(), bg, fg, modifier)
}

@Composable
fun ShiftStatusPill(shift: Shift, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    when (shift.status) {
        ShiftStatus.OPEN -> Pill("${shift.booked} из ${shift.slots}", cs.primaryContainer, cs.onPrimaryContainer, modifier)
        ShiftStatus.CANCELLED -> Pill("Отменена", cs.errorContainer, cs.onErrorContainer, modifier)
        ShiftStatus.CLOSED -> Pill("Закрыта", cs.surfaceContainerHigh, cs.onSurfaceVariant, modifier)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier.padding(top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
    )
}

/** Строка «иконка — текст» для карточек и профиля. */
@Composable
fun InfoRow(icon: ImageVector, text: String, modifier: Modifier = Modifier, secondary: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (secondary != null) {
                Text(secondary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Пунктирная «линия отрыва» внутри чека. */
@Composable
fun ReceiptDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** Строка чека: слева подпись, справа значение моноширинным шрифтом. */
@Composable
fun ReceiptLine(label: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = if (strong) Mono.amount else Mono.small.copy(fontWeight = FontWeight.SemiBold))
    }
}

val ListPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)
