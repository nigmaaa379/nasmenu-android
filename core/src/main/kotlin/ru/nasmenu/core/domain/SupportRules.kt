package ru.nasmenu.core.domain

import ru.nasmenu.core.model.SupportAuthor
import ru.nasmenu.core.model.SupportMeta
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket

val SupportStatus.tone: StatusTone
    get() = when (this) {
        SupportStatus.ANSWERED -> StatusTone.ACCENT
        SupportStatus.OPEN -> StatusTone.NEUTRAL
        SupportStatus.CLOSED -> StatusTone.NEUTRAL
    }

val SupportStatus.fallbackTitle: String
    get() = when (this) {
        SupportStatus.OPEN -> "Ждёт ответа"
        SupportStatus.ANSWERED -> "Есть ответ"
        SupportStatus.CLOSED -> "Закрыто"
    }

/** Тексты и проверки раздела «Поддержка». */
object SupportText {
    const val INTRO = "Напишите, что случилось: ответ придёт сюда, пушем и в Telegram, если он привязан. " +
        "Обычно отвечаем в течение рабочего дня."
    const val EMPTY = "Обращений пока нет. Если что-то не получается с оплатой, сменой или документами — напишите нам."
    const val CLOSED_HINT = "Обращение закрыто. Напишите сообщение, если вопрос не решён, — оно откроется снова."

    fun status(ticket: SupportTicket): String = ticket.statusTitle.ifEmpty { ticket.status.fallbackTitle }

    fun topic(ticket: SupportTicket, meta: SupportMeta): String =
        ticket.topicTitle.ifEmpty { meta.topics.firstOrNull { it.code == ticket.topic }?.title ?: "Другое" }

    fun author(author: SupportAuthor): String = when (author) {
        SupportAuthor.USER -> "Вы"
        SupportAuthor.SUPPORT -> "Поддержка"
    }

    /** Подпись автора для администратора: пользователь — по имени. */
    fun adminAuthor(author: SupportAuthor, userName: String): String = when (author) {
        SupportAuthor.USER -> userName.ifBlank { "Пользователь" }
        SupportAuthor.SUPPORT -> "Поддержка"
    }

    /** Строка под заголовком в списке: тема, номер, последнее сообщение. */
    fun preview(ticket: SupportTicket): String {
        val last = ticket.lastMessage ?: return "№ ${ticket.id}"
        val who = if (last.author == SupportAuthor.SUPPORT) "Поддержка: " else ""
        val text = last.body.replace(Regex("\\s+"), " ").trim()
        return who + if (text.length <= 90) text else text.take(89).trimEnd() + "…"
    }

    /** Ошибка нового обращения или ответа; `null` — можно отправлять. [minimum] — для ответа в переписке 2 символа. */
    fun messageError(text: String, meta: SupportMeta, minimum: Int = meta.messageMin): String? {
        val length = text.trim().length
        return when {
            length == 0 -> null
            length < minimum -> "Опишите вопрос подробнее — от $minimum символов."
            length > meta.messageMax -> "Не длиннее ${meta.messageMax} символов."
            else -> null
        }
    }

    fun canSend(text: String, meta: SupportMeta, minimum: Int = meta.messageMin): Boolean {
        val length = text.trim().length
        return length >= minimum && length <= meta.messageMax
    }

    /** Ссылка на внешний контакт поддержки: e-mail → `mailto:`, `@username` → Telegram, адрес → как есть. */
    fun contactUrl(contact: String): String? {
        val value = contact.trim()
        return when {
            value.isEmpty() -> null
            value.startsWith("@") && value.length > 1 && value.drop(1).all { it.isLetterOrDigit() || it == '_' } ->
                "https://t.me/${value.drop(1)}"
            Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(value) -> "mailto:$value"
            value.startsWith("https://") -> value
            else -> null
        }
    }
}
