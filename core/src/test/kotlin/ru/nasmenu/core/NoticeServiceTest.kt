package ru.nasmenu.core

import ru.nasmenu.core.model.Notice
import ru.nasmenu.core.model.NoticeKind
import kotlin.test.Test
import kotlin.test.assertEquals

class NoticeServiceTest {
    private val env = TestEnv()
    private val notices = env.app.notices

    @Test
    fun `уведомления копятся, читаются и доходят до слушателя`() {
        val w = env.worker()
        val received = mutableListOf<Notice>()
        notices.addListener { received += it }
        notices.addListener { error("слушатель упал") } // не мешает ни записи, ни остальным
        notices.send(w.id, NoticeKind.REMINDER, "Первое", "Текст")
        notices.send(w.id, NoticeKind.PAID, "Второе", "Текст", shiftId = null, bookingId = null)
        assertEquals(listOf("Второе", "Первое"), notices.forUser(w.id).map { it.title })
        assertEquals(2, notices.unreadCount(w.id))
        assertEquals(2, received.size)
        notices.markAllRead(w.id)
        assertEquals(0, notices.unreadCount(w.id))
        assertEquals(true, notices.forUser(w.id).all { it.read })
    }

    @Test
    fun `версия базы растёт после записи — экраны обновляются`() {
        val before = env.store.version.value
        val w = env.worker()
        val afterRegister = env.store.version.value
        kotlin.test.assertTrue(afterRegister > before)
        env.app.users.get(w.id) // чтение не меняет версию
        assertEquals(afterRegister, env.store.version.value)
    }
}
