package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket
import ru.nasmenu.core.model.SupportUser
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/**
 * Поддержка: обращения пользователя и переписка. Тот же класс в админке ([admin]) показывает обращения всех
 * пользователей и отвечает от имени поддержки — ответ придёт пользователю пушем и в Telegram.
 *
 * @param onChanged после открытия ответа — обновить профиль (счётчик непрочитанных ответов).
 */
class SupportModel(
    private val api: SmenaApi,
    val admin: Boolean = false,
    private val onChanged: suspend () -> Unit = {},
) {
    val tickets = mutableStateListOf<SupportTicket>()
    /** Авторы обращений — только в админке. */
    val users = mutableStateMapOf<Int, SupportUser>()
    /** Админка: открытые или все обращения. */
    var filter: SupportStatus? by mutableStateOf(if (admin) SupportStatus.OPEN else null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    /** Пользователь: обращения с непрочитанным ответом; админка — сколько ждут ответа. */
    var counter by mutableIntStateOf(0)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)

    /** Открытое обращение с перепиской. */
    var opened: SupportTicket? by mutableStateOf(null)
        private set
    var openError: String? by mutableStateOf(null)
        private set
    /** Текст ответа в переписке. */
    var draft by mutableStateOf("")

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            if (admin) {
                val list = attempt({ api.adminSupport(filter) }) { errorMessage = it.userMessage } ?: return
                tickets.clear()
                tickets.addAll(list.items.map { it.ticket })
                list.items.forEach { users[it.ticket.id] = it.user }
                hasMore = false
                counter = list.open
            } else {
                val page = attempt({ api.supportTickets(0, PAGE) }) { errorMessage = it.userMessage } ?: return
                tickets.clear()
                tickets.addAll(page.items)
                hasMore = page.hasMore
                counter = page.unread
            }
            loaded = true
        } finally {
            isLoading = false
        }
    }

    suspend fun select(status: SupportStatus?) {
        if (status == filter && loaded) return
        filter = status
        load()
    }

    suspend fun loadMore() {
        if (!hasMore || admin) return
        val page = attempt({ api.supportTickets(tickets.size, PAGE) }) { notice = Notice.error(it) } ?: return
        val known = tickets.map { it.id }.toSet()
        tickets.addAll(page.items.filter { it.id !in known })
        hasMore = page.hasMore
        counter = page.unread
    }

    /** Открыть обращение: переписка с сервера; ответ поддержки становится прочитанным. */
    suspend fun open(id: Int) {
        if (opened?.id != id) {
            opened = null
            draft = ""
        }
        openError = null
        val wasUnread = tickets.firstOrNull { it.id == id }?.unread == true
        val ticket = attempt({
            if (admin) api.adminSupportTicket(id).also { users[id] = it.user }.ticket else api.supportTicket(id)
        }) { openError = it.userMessage } ?: return
        opened = ticket
        replace(ticket)
        if (!admin && wasUnread) {
            counter = (counter - 1).coerceAtLeast(0)
            onChanged()
        }
    }

    /** Новое обращение. Возвращает его, чтобы экран открыл переписку; `null` — ошибка показана уведомлением. */
    suspend fun create(topic: String, message: String, subject: String = ""): SupportTicket? {
        val ticket = attempt({ api.createSupportTicket(topic, message.trim(), subject.trim()) }) { notice = Notice(fieldMessage(it), Notice.Style.ERROR) }
            ?: return null
        tickets.add(0, ticket)
        opened = ticket
        draft = ""
        notice = Notice("Обращение № ${ticket.id} отправлено — ответ придёт уведомлением.")
        return ticket
    }

    /** Отправить [draft] в открытое обращение. */
    suspend fun send(): Boolean {
        val ticket = opened ?: return false
        val text = draft.trim()
        if (text.length < 2) return false
        val updated = attempt({
            if (admin) api.adminReplySupport(ticket.id, text).ticket else api.replySupport(ticket.id, text)
        }) { notice = Notice(fieldMessage(it), Notice.Style.ERROR) } ?: return false
        opened = updated
        draft = ""
        moveToTop(updated)
        if (admin && filter == SupportStatus.OPEN) {
            tickets.removeAll { it.id == updated.id }
            counter = (counter - 1).coerceAtLeast(0)
        }
        return true
    }

    /** Закрыть обращение: вопрос решён. */
    suspend fun close(): Boolean {
        val ticket = opened ?: return false
        val updated = attempt({
            if (admin) api.adminCloseSupport(ticket.id).ticket else api.closeSupportTicket(ticket.id)
        }) { notice = Notice.error(it) } ?: return false
        opened = updated
        replace(updated)
        if (admin && filter == SupportStatus.OPEN) tickets.removeAll { it.id == updated.id }
        notice = Notice("Обращение № ${updated.id} закрыто.", Notice.Style.INFO)
        return true
    }

    fun user(ticketId: Int): SupportUser? = users[ticketId]

    private fun replace(ticket: SupportTicket) {
        val index = tickets.indexOfFirst { it.id == ticket.id }
        if (index >= 0) tickets[index] = ticket.copy(messages = emptyList())
    }

    private fun moveToTop(ticket: SupportTicket) {
        tickets.removeAll { it.id == ticket.id }
        tickets.add(0, ticket.copy(messages = emptyList()))
    }

    /** Ошибка поля сообщения понятнее общего «Проверьте сообщение». */
    private fun fieldMessage(error: Exception): String =
        (error as? ApiError.Server)?.details?.firstOrNull()?.message ?: error.userMessage

    companion object {
        const val PAGE = 50
    }
}
