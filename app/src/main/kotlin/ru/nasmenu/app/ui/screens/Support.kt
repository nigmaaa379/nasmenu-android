package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.SupportModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.bleed
import ru.nasmenu.app.ui.design.cardClickable
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.SupportText
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.SupportAuthor
import ru.nasmenu.core.model.SupportMeta
import ru.nasmenu.core.model.SupportMessage
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket

/** Поддержка: список обращений, новое обращение. В админке — обращения всех пользователей. */
@Composable
fun SupportScreen(state: MainTabsState, admin: Boolean) {
    val model = if (admin) state.adminSupport else state.support
    val meta = state.app.meta?.support ?: SupportMeta()
    val scope = LocalAppScope.current
    val uri = LocalUriHandler.current
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.load() }
    GroundScreen(
        title = if (admin) "Обращения" else "Поддержка",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 12.dp,
    ) {
        if (admin) {
            item(key = "filters") {
                LazyRow(
                    Modifier.bleed(Theme.gutter).semantics { contentDescription = "Какие обращения" },
                    contentPadding = PaddingValues(horizontal = Theme.gutter, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(listOf(SupportStatus.OPEN to "Ждут ответа", null to "Все"), key = { it.first?.wire ?: "all" }) { (status, title) ->
                        val selected = model.filter == status
                        ChipButton(selected, onClick = { scope.launch { model.select(status) } },
                            modifier = Modifier.semantics { this.selected = selected }) { ChipLabel(title) }
                    }
                }
            }
        } else {
            item(key = "intro") {
                PaperCard {
                    SText("Напишите нам", TextRole.HEADLINE, color = Theme.colors.ink)
                    SText(SupportText.INTRO, TextRole.CAPTION, color = Theme.colors.inkSoft)
                    SmenaButton("Новое обращение", onClick = { creating = true }, kind = ButtonKind.PINK, icon = SIcons.plus,
                        modifier = Modifier.fillMaxWidth())
                    SupportText.contactUrl(meta.contact)?.let { url ->
                        SmenaButton(meta.contact, onClick = { runCatching { uri.openUri(url) } }, kind = ButtonKind.GHOST, compact = true,
                            icon = if (url.startsWith("mailto:")) SIcons.mail else SIcons.telegram)
                    }
                }
            }
        }
        val error = model.errorMessage
        when {
            !model.loaded && error != null -> item(key = "error") { ErrorState(error) { model.load() } }
            !model.loaded -> item(key = "loading") { LoadingState() }
            model.tickets.isEmpty() -> item(key = "empty") {
                InfoNote(if (admin) "Обращений, которые ждут ответа, нет." else SupportText.EMPTY)
            }
            else -> {
                items(model.tickets, key = { "t-${it.id}" }) { ticket ->
                    TicketRow(ticket, meta, userName = model.user(ticket.id)?.name) { state.push(Route.SupportTicket(ticket.id, admin)) }
                }
                if (model.hasMore) {
                    item(key = "more") {
                        AsyncButton("Показать ещё", action = { model.loadMore() }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    if (creating) {
        NewTicketSheet(model, meta, onCreated = { state.push(Route.SupportTicket(it.id, admin = false)) }) { creating = false }
    }
}

@Composable
private fun TicketRow(ticket: SupportTicket, meta: SupportMeta, userName: String?, onClick: () -> Unit) {
    val c = Theme.colors
    PaperCard(Modifier.cardClickable("Обращение № ${ticket.id}: ${ticket.subject}", onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(SIcons.support, contentDescription = null, tint = if (ticket.unread) c.markerInk else c.inkSoft)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(ticket.subject.ifEmpty { "Обращение № ${ticket.id}" }, TextRole.HEADLINE, color = c.ink)
                userName?.let { SText(it, TextRole.CALLOUT, color = c.ink) }
                SText(SupportText.preview(ticket), TextRole.CALLOUT, color = c.inkSoft)
                SText("№ ${ticket.id} · ${SupportText.topic(ticket, meta)} · ${Format.dateTime(ticket.updatedAt)}", TextRole.CAPTION,
                    color = c.inkSoft)
            }
            StatusBadge(if (ticket.unread) "Новый ответ" else SupportText.status(ticket), if (ticket.unread) StatusTone.ACCENT else ticket.status.tone)
        }
    }
}

/** Новое обращение: тема, коротко о чём (необязательно), сообщение от 10 символов. */
@Composable
private fun NewTicketSheet(model: SupportModel, meta: SupportMeta, onCreated: (SupportTicket) -> Unit, onDismiss: () -> Unit) {
    var topic by remember { mutableStateOf(meta.topics.firstOrNull()?.code ?: "other") }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val error = SupportText.messageError(message, meta)
    SmenaSheet("Новое обращение", onDismiss, closeLabel = "Отмена",
        confirmDismiss = { message.isBlank() }) { handle ->
        SText("Тема", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f)
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            meta.topics.forEach { option ->
                val selected = option.code == topic
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = { topic = option.code }),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                        tint = if (selected) Theme.colors.ink else Theme.colors.inkSoft, modifier = Modifier.size(20.dp))
                    SText(option.title, if (selected) TextRole.BODY_BOLD else TextRole.BODY, color = Theme.colors.ink)
                }
            }
        }
        FormField("Коротко", hint = "Необязательно — например, «Не пришла выплата»") {
            SmenaTextField(subject, { subject = it.take(120) }, placeholder = "О чём вопрос",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        }
        FormField("Сообщение", error = error, hint = if (error == null) "От ${meta.messageMin} символов: что случилось, какая смена, когда" else null) {
            SmenaTextField(message, { message = it.take(meta.messageMax) }, placeholder = "Опишите вопрос",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                singleLine = false, minLines = 4, maxLines = 10)
        }
        AsyncButton("Отправить", action = {
            val ticket = model.create(topic, message, subject)
            if (ticket != null) {
                handle.dismiss()
                onCreated(ticket)
            }
        }, enabled = SupportText.canSend(message, meta), kind = ButtonKind.PINK, icon = SIcons.telegram, modifier = Modifier.fillMaxWidth())
    }
}

/** Переписка по обращению: сообщения, ответ, «Вопрос решён». */
@Composable
fun SupportTicketScreen(route: Route.SupportTicket, state: MainTabsState) {
    val model = if (route.admin) state.adminSupport else state.support
    val meta = state.app.meta?.support ?: SupportMeta()
    LaunchedEffect(route.id) { model.open(route.id) }
    val ticket = model.opened?.takeIf { it.id == route.id }
    GroundScreen(
        title = "Обращение № ${route.id}",
        onBack = { state.pop() },
        onRefresh = { model.open(route.id) },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 10.dp,
    ) {
        val error = model.openError
        when {
            ticket == null && error != null -> item(key = "error") { ErrorState(error) { model.open(route.id) } }
            ticket == null -> item(key = "loading") { LoadingState() }
            else -> {
                item(key = "head") { TicketHeader(ticket, meta, model, route.admin) }
                val userName = model.user(ticket.id)?.name.orEmpty()
                items(ticket.messages, key = { "m-${it.id}" }) { message ->
                    MessageBubble(message, if (route.admin) SupportText.adminAuthor(message.author, userName) else SupportText.author(message.author),
                        mine = (message.author == SupportAuthor.SUPPORT) == route.admin)
                }
                item(key = "composer") { Composer(ticket, model, meta, route.admin) }
            }
        }
    }
}

@Composable
private fun TicketHeader(ticket: SupportTicket, meta: SupportMeta, model: SupportModel, admin: Boolean) {
    PaperCard {
        SText(ticket.subject.ifEmpty { "Обращение № ${ticket.id}" }, TextRole.HEADLINE, color = Theme.colors.ink)
        LeaderRow("Тема", SupportText.topic(ticket, meta))
        LeaderRow("Статус") { StatusBadge(SupportText.status(ticket), ticket.status.tone) }
        LeaderRow("Создано", Format.dateTime(ticket.createdAt))
        if (admin) {
            model.user(ticket.id)?.let { user ->
                LeaderRow("Кто", user.name.ifEmpty { "Пользователь ${user.id}" }, icon = SIcons.person)
                user.phone?.takeIf { it.isNotBlank() }?.let { LeaderRow("Телефон", Format.phone(it), icon = SIcons.phone) }
            }
        }
        ticket.bookingId?.let { LeaderRow("Запись", "№ $it", icon = SIcons.number) }
    }
}

@Composable
private fun MessageBubble(message: SupportMessage, author: String, mine: Boolean) {
    val c = Theme.colors
    val background = if (mine) c.pinkSoft else c.paper
    val ink = if (mine) Color(0xFF17181C) else c.ink
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 320.dp)
                .background(background, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SText("$author · ${Format.dateTime(message.createdAt)}", TextRole.CAPTION_BOLD, color = ink.copy(alpha = 0.7f))
            SText(message.body, TextRole.BODY, color = ink)
        }
    }
}

@Composable
private fun Composer(ticket: SupportTicket, model: SupportModel, meta: SupportMeta, admin: Boolean) {
    PaperCard {
        if (ticket.isClosed && !admin) InfoNote(SupportText.CLOSED_HINT)
        val error = SupportText.messageError(model.draft, meta, minimum = 2)
        FormField(if (admin) "Ответ поддержки" else "Сообщение", error = error,
            hint = if (admin) "Придёт пользователю пушем и в Telegram" else null) {
            SmenaTextField(model.draft, { model.draft = it.take(meta.messageMax) },
                placeholder = if (admin) "Ответ пользователю" else "Напишите сообщение",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                singleLine = false, minLines = 2, maxLines = 8)
        }
        AsyncButton("Отправить", action = { model.send() }, enabled = SupportText.canSend(model.draft, meta, minimum = 2),
            kind = ButtonKind.INK, icon = SIcons.telegram, modifier = Modifier.fillMaxWidth())
        if (!ticket.isClosed) {
            AsyncButton(if (admin) "Закрыть обращение" else "Вопрос решён — закрыть", action = { model.close() },
                kind = ButtonKind.OUTLINE, icon = SIcons.checkOutline, modifier = Modifier.fillMaxWidth())
        }
    }
}
