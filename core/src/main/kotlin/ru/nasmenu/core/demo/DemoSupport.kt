package ru.nasmenu.core.demo

import ru.nasmenu.core.model.AdminSupportList
import ru.nasmenu.core.model.AdminSupportTicket
import ru.nasmenu.core.model.SupportAuthor
import ru.nasmenu.core.model.SupportMessage
import ru.nasmenu.core.model.SupportMeta
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket
import ru.nasmenu.core.model.SupportTickets
import ru.nasmenu.core.model.SupportUser
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.FieldError
import java.time.Duration
import java.time.Instant

/**
 * Поддержка демо-режима: обращения в памяти, как на сервере — не больше 5 открытых, ответ поддержки
 * помечает обращение непрочитанным, сообщение пользователя открывает закрытое обращение снова.
 * Демо-пользователь — администратор, поэтому сам может ответить на своё обращение из админки.
 */
internal class DemoSupport(private val meta: SupportMeta, private val clock: () -> Instant) {
    companion object {
        const val MAX_OPEN = 5
        private val STATUS_TITLES = mapOf(
            SupportStatus.OPEN to "Ждёт ответа", SupportStatus.ANSWERED to "Есть ответ", SupportStatus.CLOSED to "Закрыто",
        )
        private fun error(status: Int, code: String, message: String, details: List<FieldError> = emptyList()) =
            ApiError.Server(status, code, message, details)
    }

    private data class Stored(val ticket: SupportTicket, val messages: MutableList<SupportMessage>)

    private val tickets = linkedMapOf<Int, Stored>()
    private var nextTicket = 0
    private var nextMessage = 0

    /** Обращение с ответом поддержки и закрытое — чтобы раздел не был пустым. */
    fun seed(now: Instant) {
        val asked = now.minus(Duration.ofHours(26))
        val first = add("payment", "Когда придут деньги за смену?", asked,
            "Здравствуйте! Отработала смену в субботу, работодатель подтвердил. Когда придут деньги на карту?")
        message(first, SupportAuthor.SUPPORT, asked.plus(Duration.ofMinutes(40)),
            "Здравствуйте! Выплата ушла сегодня утром по СБП — банк зачисляет её до 3 рабочих дней. Если не придёт — напишите сюда.")
        update(first) { it.copy(status = SupportStatus.ANSWERED, unread = true) }
        val old = now.minus(Duration.ofDays(9))
        val second = add("account", "Как сменить номер телефона", old, "Сменил номер телефона — как обновить его в анкете?")
        message(second, SupportAuthor.SUPPORT, old.plus(Duration.ofHours(2)), "Профиль → «Изменить» → новый номер. Подтвердите его кодом из SMS.")
        update(second) { it.copy(status = SupportStatus.CLOSED) }
    }

    fun forget() {
        tickets.clear()
    }

    fun unread(): Int = tickets.values.count { it.ticket.unread }

    fun list(offset: Int, limit: Int): SupportTickets {
        val all = sorted().map { view(it, full = false) }
        return SupportTickets(all.drop(offset).take(limit), all.size > offset + limit, unread())
    }

    fun get(id: Int, markRead: Boolean = true): SupportTicket {
        val stored = find(id)
        if (markRead && stored.ticket.unread) update(id) { it.copy(unread = false) }
        return view(find(id), full = true)
    }

    fun create(topic: String, message: String, subject: String, bookingId: Int?): SupportTicket {
        val body = body(message, meta.messageMin)
        if (tickets.values.count { it.ticket.status != SupportStatus.CLOSED } >= MAX_OPEN) {
            throw error(409, "conflict", "Уже открыто 5 обращений — дождитесь ответа или закройте решённые.")
        }
        val code = topic.takeIf { t -> meta.topics.any { it.code == t } } ?: "other"
        val title = subject.trim().take(120).ifEmpty { body.replace(Regex("\\s+"), " ").let { if (it.length <= 60) it else it.take(59).trimEnd() + "…" } }
        val id = add(code, title, clock(), body, bookingId)
        return view(find(id), full = true)
    }

    fun reply(id: Int, text: String): SupportTicket {
        find(id)
        message(id, SupportAuthor.USER, clock(), body(text, 2))
        update(id) { it.copy(status = SupportStatus.OPEN) }
        return view(find(id), full = true)
    }

    fun close(id: Int): SupportTicket {
        find(id)
        update(id) { it.copy(status = SupportStatus.CLOSED, unread = false) }
        return view(find(id), full = true)
    }

    // Администратор

    fun adminList(status: SupportStatus?, user: SupportUser): AdminSupportList {
        val items = sorted().filter { status == null || it.ticket.status == status }.map { AdminSupportTicket(view(it, full = false), user) }
        return AdminSupportList(items, tickets.values.count { it.ticket.status == SupportStatus.OPEN })
    }

    fun adminGet(id: Int, user: SupportUser) = AdminSupportTicket(get(id, markRead = false), user)

    fun adminReply(id: Int, text: String, user: SupportUser): AdminSupportTicket {
        find(id)
        message(id, SupportAuthor.SUPPORT, clock(), body(text, 2))
        update(id) { it.copy(status = SupportStatus.ANSWERED, unread = true) }
        return adminGet(id, user)
    }

    fun adminClose(id: Int, user: SupportUser): AdminSupportTicket {
        find(id)
        update(id) { it.copy(status = SupportStatus.CLOSED) }
        return adminGet(id, user)
    }

    private fun sorted(): List<Stored> = tickets.values.sortedWith(compareByDescending<Stored> { it.ticket.updatedAt }.thenByDescending { it.ticket.id })

    private fun find(id: Int): Stored = tickets[id] ?: throw error(404, "not_found", "Обращение не найдено.")

    private fun body(text: String, minimum: Int): String {
        val body = text.trim()
        if (body.length < minimum) {
            throw error(422, "validation_failed", "Проверьте сообщение.",
                listOf(FieldError("message", "Опишите вопрос подробнее — от $minimum символов.")))
        }
        if (body.length > meta.messageMax) {
            throw error(422, "validation_failed", "Проверьте сообщение.",
                listOf(FieldError("message", "Не длиннее ${meta.messageMax} символов.")))
        }
        return body
    }

    private fun add(topic: String, subject: String, at: Instant, body: String, bookingId: Int? = null): Int {
        val id = ++nextTicket
        val title = meta.topics.firstOrNull { it.code == topic }?.title ?: "Другое"
        tickets[id] = Stored(
            SupportTicket(id = id, topic = topic, topicTitle = title, subject = subject, status = SupportStatus.OPEN,
                statusTitle = STATUS_TITLES.getValue(SupportStatus.OPEN), bookingId = bookingId, createdAt = at, updatedAt = at),
            mutableListOf(),
        )
        message(id, SupportAuthor.USER, at, body)
        return id
    }

    private fun message(id: Int, author: SupportAuthor, at: Instant, body: String) {
        val stored = find(id)
        stored.messages += SupportMessage(++nextMessage, author, body, at)
        update(id) { it.copy(updatedAt = at) }
    }

    private fun update(id: Int, change: (SupportTicket) -> SupportTicket) {
        val stored = find(id)
        val next = change(stored.ticket)
        tickets[id] = stored.copy(ticket = next.copy(statusTitle = STATUS_TITLES.getValue(next.status)))
    }

    private fun view(stored: Stored, full: Boolean): SupportTicket = stored.ticket.copy(
        lastMessage = stored.messages.lastOrNull(),
        messages = if (full) stored.messages.toList() else emptyList(),
    )
}
