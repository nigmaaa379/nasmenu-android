package ru.nasmenu.app.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.DisputeDraft
import ru.nasmenu.core.domain.EscrowText
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.summary
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.BookingEscrow
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeReason
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.EscrowRules

/** Метка «Оплата гарантирована»: работодатель внёс оплату смены заранее. */
@Composable
fun GuaranteedBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SIcons.shield, contentDescription = null, tint = Theme.colors.positive, modifier = Modifier.size(16.dp))
        SText(EscrowText.GUARANTEED, TextRole.CAPTION_BOLD, color = Theme.colors.positive, uppercase = true, tracking = 0.4f)
    }
}

/** Деньги по записи: статус и пояснение. */
@Composable
fun EscrowRow(escrow: BookingEscrow, hint: String?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LeaderRow("Оплата", icon = SIcons.shield) { StatusBadge(escrow.status.title, escrow.status.tone) }
        if (hint != null) SText(hint, TextRole.CAPTION, color = Theme.colors.inkSoft)
    }
}

/** Спор по записи: причина, комментарий, решение. */
@Composable
fun DisputeNote(dispute: Dispute, pay: Int? = null) {
    val open = dispute.status == DisputeStatus.OPEN
    val text = buildString {
        append(dispute.summary(pay))
        append('.')
        if (open) append(" Поддержка свяжется с обеими сторонами и примет решение.")
        dispute.resolutionComment?.takeIf { it.isNotBlank() }?.let { append(" Комментарий поддержки: «").append(it).append("»") }
    }
    InfoNote(text, icon = SIcons.dispute, tone = if (open) StatusTone.ACCENT else StatusTone.NEUTRAL)
}

/**
 * Лист открытия спора: причина из списка и описание ситуации.
 * [onSubmit] возвращает `true`, если спор открыт — тогда лист закрывается.
 */
@Composable
fun DisputeSheet(
    subtitle: String,
    reasons: List<DisputeReason>,
    rules: EscrowRules,
    onSubmit: suspend (reason: String, comment: String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf<String?>(null) }
    var comment by remember { mutableStateOf("") }
    var showIssue by remember { mutableStateOf(false) }
    val issue = DisputeDraft(reason, comment).issue(rules)
    SmenaSheet("Открыть спор", onDismiss, closeLabel = "Отмена", confirmDismiss = { comment.isBlank() }) { handle ->
        SText(subtitle, TextRole.CALLOUT, color = Theme.colors.ink)
        InfoNote("Пока спор открыт, оплата заморожена у платёжного партнёра. Поддержка изучит отметки прихода и ухода, " +
            "свяжется с обеими сторонами и решит, сколько получит исполнитель.", icon = SIcons.shield)
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CardSectionTitle("Причина")
            reasons.forEach { option ->
                val selected = option.code == reason
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { reason = option.code }),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                        tint = if (selected) Theme.colors.ink else Theme.colors.inkSoft, modifier = Modifier.size(20.dp))
                    SText(option.title, if (selected) TextRole.BODY_BOLD else TextRole.BODY, color = Theme.colors.ink)
                }
            }
        }
        FormField(
            "Что произошло",
            hint = "${comment.trim().length} из ${rules.commentMax} · минимум ${rules.commentMin}",
            error = if (showIssue && reason != null) issue else null,
        ) {
            SmenaTextField(comment, { comment = it.take(rules.commentMax) }, placeholder = "Опишите ситуацию: время, что не так",
                singleLine = false, minLines = 4, maxLines = 10,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        }
        if (showIssue && reason == null) FieldError("Выберите причину.")
        AsyncButton("Открыть спор", action = {
            showIssue = true
            val current = reason
            if (issue == null && current != null && onSubmit(current, comment.trim())) handle.dismiss()
        }, kind = ButtonKind.DANGER, icon = SIcons.dispute, modifier = Modifier.fillMaxWidth())
    }
}
