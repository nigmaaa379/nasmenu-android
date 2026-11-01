package ru.nasmenu.app.feature

import ru.nasmenu.core.net.userMessage
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** Короткое сообщение-подтверждение или ошибка поверх экрана. */
data class Notice(val text: String, val style: Style = Style.SUCCESS, val id: String = UUID.randomUUID().toString()) {
    enum class Style { SUCCESS, INFO, ERROR }

    companion object {
        fun error(error: Throwable) = Notice(error.userMessage, Style.ERROR)
    }
}

/** Выполняет запрос и превращает ошибку в текст. Отмену (уход с экрана) молча игнорирует. */
internal suspend fun <T> attempt(operation: suspend () -> T, onError: (Throwable) -> Unit): T? = try {
    operation()
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    onError(e)
    null
}
