package ru.nasmenu.app.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme

/** Открытый лист с кнопкой закрытия в шапке. Закрытие анимируется, затем вызывается [onDismiss]. */
class SheetHandle(val dismiss: () -> Unit)

/**
 * Лист на бумажном фоне: заголовок по центру и «Закрыть»/«Готово» справа, как лист iOS со строкой навигации.
 * Содержимое прокручивается и поднимается над клавиатурой.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmenaSheet(
    title: String,
    onDismiss: () -> Unit,
    closeLabel: String = "Закрыть",
    confirmDismiss: (() -> Boolean)? = null,
    content: @Composable ColumnScope.(SheetHandle) -> Unit,
) {
    val state = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != androidx.compose.material3.SheetValue.Hidden || confirmDismiss?.invoke() != false },
    )
    val scope = rememberCoroutineScope()
    val handle = remember(state) {
        SheetHandle {
            scope.launch { runCatching { state.hide() } }.invokeOnCompletion { onDismiss() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Theme.colors.paper,
        contentColor = Theme.colors.ink,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Box(Modifier.fillMaxWidth().padding(start = Theme.gutter, end = 4.dp, top = 6.dp, bottom = 2.dp)) {
                SText(title, TextRole.HEADLINE, color = Theme.colors.ink, align = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 96.dp).semanticsHeading())
                TextButton(onClick = handle.dismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                    SText(closeLabel, TextRole.BODY_BOLD, color = Theme.colors.ink)
                }
            }
            HorizontalDivider(color = Theme.colors.rule)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = Theme.gutter, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    content(handle)
                }
            }
        }
    }
}

/** Подтверждение действия (аналог confirmationDialog): заголовок, пояснение, главное действие и отмена. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    cancelText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    val c = Theme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.paper,
        titleContentColor = c.ink,
        textContentColor = c.ink,
        title = { SText(title, TextRole.HEADLINE, color = c.ink) },
        text = { SText(message, TextRole.CALLOUT, color = c.ink) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { SText(confirmText, TextRole.BUTTON, color = if (destructive) c.negative else c.ink) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { SText(cancelText, TextRole.BUTTON, color = c.inkSoft) }
        },
    )
}

/** Выбор из нескольких вариантов (аналог action sheet). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(title: String, message: String?, options: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit, cancelText: String = "Отмена") {
    val c = Theme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.paper, contentColor = c.ink,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Theme.gutter).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SText(title, TextRole.HEADLINE, color = c.ink, modifier = Modifier.semanticsHeading())
            if (message != null) SText(message, TextRole.CALLOUT, color = c.inkSoft)
            Gap(4.dp)
            options.forEachIndexed { index, (label, action) ->
                SmenaButton(label, onClick = {
                    onDismiss()
                    action()
                }, kind = if (index == 0) ButtonKind.INK else ButtonKind.OUTLINE, modifier = Modifier.fillMaxWidth())
            }
            SmenaButton(cancelText, onClick = onDismiss, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Оценка от 1 до 5 после смены: исполнитель оценивает компанию, компания — исполнителя. */
@Composable
fun RateSheet(title: String, subtitle: String, onRate: suspend (Int) -> Unit, onDismiss: () -> Unit) {
    var score by remember { mutableIntStateOf(5) }
    SmenaSheet(title, onDismiss) { handle ->
        SText(subtitle, TextRole.BODY, color = Theme.colors.ink)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            RatingPicker(score, onChange = { score = it })
        }
        AsyncButton("Оценить на $score из 5", action = {
            onRate(score)
            handle.dismiss()
        }, modifier = Modifier.fillMaxWidth())
    }
}

/** Признак показа листа или диалога, переживающий перекомпоновку. */
@Composable
fun rememberFlag(initial: Boolean = false) = remember { mutableStateOf(initial) }
