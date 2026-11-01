package ru.nasmenu.app.ui.design

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.rosterTitle
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Meta

/** Заголовок раздела на синем фоне: крупно прописными + двойная линейка до края. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier, color: Color = Theme.colors.onGround) {
    Row(
        modifier.fillMaxWidth().semanticsHeading(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SText(text, TextRole.TITLE, color = color, uppercase = true, tracking = -0.4f)
        Canvas(Modifier.weight(1f).widthIn(min = 24.dp).height(7.dp)) {
            val h = 2.dp.toPx()
            drawRect(color, Offset(0f, 0f), Size(size.width, h))
            drawRect(color, Offset(0f, h + 3.dp.toPx()), Size(size.width, h))
        }
    }
}

@Composable
fun MetaLine(text: String, modifier: Modifier = Modifier) {
    SText(text, TextRole.CAPTION, modifier, color = Theme.colors.onGroundDim)
}

@Composable
fun StatusBadge(title: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val c = Theme.colors
    val foreground = when (tone) {
        StatusTone.ACCENT -> c.markerInk
        StatusTone.POSITIVE -> c.positive
        StatusTone.NEUTRAL -> c.inkSoft
        StatusTone.NEGATIVE -> c.negative
    }
    val border = when (tone) {
        StatusTone.ACCENT -> c.pink
        StatusTone.POSITIVE -> c.positive
        StatusTone.NEUTRAL -> c.inkSoft.copy(alpha = 0.6f)
        StatusTone.NEGATIVE -> c.negative
    }
    val shape = RoundedCornerShape(4.dp)
    SText(
        title, TextRole.CAPTION_BOLD, color = foreground, uppercase = true, tracking = 0.4f, maxLines = 2,
        modifier = modifier
            .background(if (tone == StatusTone.ACCENT) c.pink else Color.Transparent, shape)
            .border(BorderStroke(1.5.dp, border), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun StatusBadge(status: BookingStatus, modifier: Modifier = Modifier, roster: Boolean = false) {
    StatusBadge(if (roster) status.rosterTitle else status.title, status.tone, modifier)
}

/** Пустое состояние или ошибка: значок, заголовок, пояснение, действия. */
@Composable
fun StateMessage(
    icon: ImageVector,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).padding(horizontal = 28.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = Theme.colors.pink, modifier = Modifier.size(40.dp))
            SText(title, TextRole.TITLE, color = Theme.colors.onGround, uppercase = true, align = TextAlign.Center)
            if (message != null) SText(message, TextRole.BODY, color = Theme.colors.onGroundDim, align = TextAlign.Center)
            Column(Modifier.padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) { actions() }
        }
    }
}

@Composable
fun ErrorState(message: String, retry: suspend () -> Unit) {
    StateMessage(SIcons.offline, "Не загрузилось", message) {
        AsyncButton("Повторить", retry, kind = ButtonKind.PAPER, modifier = Modifier.widthIn(max = 260.dp))
    }
}

@Composable
fun LoadingState(text: String = "Загружаем…") {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 240.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(color = Theme.colors.onGround, strokeWidth = 3.dp)
        SText(text, TextRole.CAPTION, color = Theme.colors.onGroundDim)
    }
}

/** Уведомление сверху экрана: тёмная плашка, исчезает через 4 секунды, с тактильным откликом. */
@Composable
fun BoxScope.NoticeHost(notice: Notice?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val dismiss by rememberUpdatedState(onDismiss)
    var shown by remember { mutableStateOf<Notice?>(null) }
    if (notice != null) shown = notice
    LaunchedEffect(notice?.id) {
        val current = notice ?: return@LaunchedEffect
        val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            when (current.style) {
                Notice.Style.ERROR -> HapticFeedbackConstants.REJECT
                else -> HapticFeedbackConstants.CONFIRM
            }
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(feedback)
        delay(4_000)
        dismiss()
    }
    AnimatedVisibility(
        visible = notice != null,
        modifier = modifier.align(Alignment.TopCenter),
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        val n = shown ?: return@AnimatedVisibility
        val tint = when (n.style) {
            Notice.Style.SUCCESS -> Color(0xFF5BD08A)
            Notice.Style.INFO -> Theme.colors.pinkSoft
            Notice.Style.ERROR -> Theme.colors.pink
        }
        val icon = when (n.style) {
            Notice.Style.SUCCESS -> SIcons.success
            Notice.Style.INFO -> SIcons.info
            Notice.Style.ERROR -> SIcons.warning
        }
        val shape = RoundedCornerShape(Theme.radius)
        Row(
            Modifier
                .padding(horizontal = Theme.gutter, vertical = 8.dp)
                .fillMaxWidth()
                .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
                .background(Theme.colors.housing, shape)
                .border(BorderStroke(1.5.dp, tint.copy(alpha = 0.7f)), shape)
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            SText(n.text, TextRole.CALLOUT, color = Theme.colors.onHousing, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .padding(top = 0.dp)
                    .size(40.dp)
                    .clickable(role = Role.Button) { dismiss() }
                    .semantics { contentDescription = "Закрыть уведомление" },
                contentAlignment = Alignment.TopCenter,
            ) {
                Icon(SIcons.close, contentDescription = null, tint = Theme.colors.onHousing.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Поле формы: подпись прописными, рамка, ошибка или подсказка под полем. */
@Composable
fun FormField(
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    onClick: (() -> Unit)? = null,
    field: @Composable BoxScope.() -> Unit,
) {
    val c = Theme.colors
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SText(label, TextRole.CAPTION_BOLD, color = c.inkSoft, uppercase = true, tracking = 0.4f)
        Box(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .background(c.ink.copy(alpha = 0.05f), shape)
                .border(BorderStroke(1.5.dp, if (error == null) c.ink.copy(alpha = 0.35f) else c.negative), shape)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides c.ink) { field() }
        }
        if (error != null) {
            FieldError(error)
        } else if (hint != null) {
            SText(hint, TextRole.CAPTION, color = c.inkSoft)
        }
    }
}

@Composable
fun FieldError(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        Icon(SIcons.errorCircle, contentDescription = null, tint = Theme.colors.negative, modifier = Modifier.size(15.dp).padding(top = 1.dp))
        SText(text, TextRole.CAPTION, color = Theme.colors.negative)
    }
}

/** Текстовое поле без рамки (рамку рисует [FormField]) с подсказкой-плейсхолдером. */
@Composable
fun SmenaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle = smena(TextRole.BODY),
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val c = Theme.colors
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
        textStyle = textStyle.copy(color = c.ink),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        cursorBrush = SolidColor(c.pink),
        visualTransformation = visualTransformation,
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = textStyle, color = c.inkSoft.copy(alpha = 0.7f))
                inner()
            }
        },
    )
}

@Composable
fun CategoryIcon(code: String, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).background(Theme.colors.pinkSoft, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(SIcons.category(code), contentDescription = null, tint = Color(0xFF17181C), modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun RatingPicker(score: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    Row(modifier.semantics { contentDescription = "Оценка" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (value in 1..5) {
            val filled = value <= score
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(role = Role.RadioButton) {
                        onChange(value)
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    .semantics {
                        contentDescription = Format.count(value, "звезда", "звезды", "звёзд")
                        selected = value == score
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (filled) SIcons.starFill else SIcons.star, null, tint = if (filled) Theme.colors.pink else Theme.colors.inkSoft,
                    modifier = Modifier.size(34.dp))
            }
        }
    }
}

/** Выбор города: меню, сгруппированное по регионам. */
@Composable
fun CityPicker(meta: Meta, selection: String, onSelect: (String) -> Unit, onGround: Boolean = false, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val tint = if (onGround) Theme.colors.onGround else Theme.colors.ink
    Box(modifier) {
        Row(
            Modifier
                .defaultMinSize(minHeight = 48.dp)
                .then(if (onGround) Modifier else Modifier.fillMaxWidth())
                .clickable(role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = "Город"
                    stateDescription = selection
                }
                .padding(horizontal = if (onGround) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onGround) Icon(SIcons.pin, null, tint = tint, modifier = Modifier.size(18.dp))
            SText(selection.ifEmpty { "Выберите город" }, if (onGround) TextRole.CHIP else TextRole.BODY, color = tint, maxLines = 1,
                modifier = if (onGround) Modifier else Modifier.weight(1f))
            Icon(SIcons.unfold, null, tint = tint, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Theme.colors.paper) {
            meta.regions.forEachIndexed { index, region ->
                if (index > 0) HorizontalDivider(color = Theme.colors.rule)
                SText(region.name, TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semanticsHeading())
                region.cities.forEach { city ->
                    DropdownMenuItem(
                        text = { SText(city.name, if (city.name == selection) TextRole.BODY_BOLD else TextRole.BODY, color = Theme.colors.ink) },
                        trailingIcon = if (city.name == selection) {
                            { Icon(SIcons.success, null, tint = Theme.colors.pink) }
                        } else null,
                        onClick = {
                            open = false
                            onSelect(city.name)
                        },
                    )
                }
            }
        }
    }
}

/** Пояснение на бумаге: значок + текст на лёгкой подложке. */
@Composable
fun InfoNote(text: String, modifier: Modifier = Modifier, icon: ImageVector = SIcons.info, tone: StatusTone = StatusTone.NEUTRAL) {
    val c = Theme.colors
    val iconColor = when (tone) {
        StatusTone.ACCENT -> c.markerInk
        StatusTone.POSITIVE -> c.positive
        StatusTone.NEUTRAL -> c.inkSoft
        StatusTone.NEGATIVE -> c.negative
    }
    val background = if (tone == StatusTone.ACCENT) c.pinkSoft else c.ink.copy(alpha = 0.06f)
    val textColor = if (tone == StatusTone.ACCENT) Color(0xFF17181C) else c.ink
    Row(
        modifier.fillMaxWidth().background(background, RoundedCornerShape(8.dp)).padding(12.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(18.dp))
        SText(text, TextRole.CALLOUT, color = textColor)
    }
}

/** Плашка-предупреждение на синем фоне (ошибка входа, ошибка формы). */
@Composable
fun GroundAlert(text: String, modifier: Modifier = Modifier, boxed: Boolean = false) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (boxed) Modifier.background(Theme.colors.onGround.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(12.dp) else Modifier)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(SIcons.warning, contentDescription = null, tint = Theme.colors.onGround, modifier = Modifier.size(18.dp))
        SText(text, TextRole.CALLOUT, color = Theme.colors.onGround)
    }
}

/** Строка с переключателем: нажатие на всю строку меняет значение. */
@Composable
fun ToggleRow(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.weight(1f)) { label() }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Theme.colors.pink,
                checkedBorderColor = Theme.colors.pink,
                uncheckedThumbColor = Theme.colors.inkSoft,
                uncheckedTrackColor = Theme.colors.ink.copy(alpha = 0.08f),
                uncheckedBorderColor = Theme.colors.inkSoft,
            ),
        )
    }
}

/** Счётчик «− N +» (аналог Stepper). */
@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).semantics(mergeDescendants = true) {}) { label() }
        SmenaButton("−", onClick = { onChange((value - 1).coerceIn(range)) }, kind = ButtonKind.OUTLINE, compact = true,
            enabled = value > range.first, modifier = Modifier.semantics { contentDescription = "Меньше" })
        SmenaButton("+", onClick = { onChange((value + 1).coerceIn(range)) }, kind = ButtonKind.OUTLINE, compact = true,
            enabled = value < range.last, modifier = Modifier.semantics { contentDescription = "Больше" })
    }
}

/** Звонок и внешние ссылки. */
object Dial {
    fun uri(phone: String): Uri? {
        val digits = phone.filter { it.isDigit() || it == '+' }
        return if (digits.isEmpty()) null else Uri.parse("tel:$digits")
    }

    fun call(context: Context, phone: String) {
        val uri = uri(phone) ?: return
        open(context, Intent(Intent.ACTION_DIAL, uri))
    }

    fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))
