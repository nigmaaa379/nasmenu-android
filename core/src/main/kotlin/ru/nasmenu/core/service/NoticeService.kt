package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Store
import ru.nasmenu.core.model.Notice
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.util.toDb
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Входящие уведомления пользователей — аналог сообщений бота. Хранятся в базе,
 * а приложение подписывается через [addListener] и показывает системные уведомления.
 */
class NoticeService(private val store: Store, private val clock: Clock) {
    private val listeners = CopyOnWriteArrayList<(Notice) -> Unit>()
    private val q get() = store.db.noticesQueries

    fun addListener(listener: (Notice) -> Unit) { listeners += listener }

    fun removeListener(listener: (Notice) -> Unit) { listeners -= listener }

    fun send(userId: Long, kind: NoticeKind, title: String, body: String, shiftId: Long? = null, bookingId: Long? = null): Notice {
        val notice = store.write {
            q.insert(userId, kind.name, title, body, shiftId, bookingId, clock.now().toDb())
            q.byId(store.lastId()).executeAsOne().toModel()
        }
        // Слушатели вызываются после записи: ошибка показа уведомления не откатывает действие.
        listeners.forEach { runCatching { it(notice) } }
        return notice
    }

    fun forUser(userId: Long): List<Notice> = store.read { q.forUser(userId).executeAsList().map { it.toModel() } }

    fun unreadCount(userId: Long): Int = store.read { q.unreadCount(userId).executeAsOne().toInt() }

    fun markAllRead(userId: Long) = store.write { q.markAllRead(userId) }
}
