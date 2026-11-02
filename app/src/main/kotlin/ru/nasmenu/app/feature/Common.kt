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

/**
 * Выполняет запрос и превращает ошибку в текст. Отмена (уход с экрана) пробрасывается дальше,
 * а не считается ошибкой; `Error` (OutOfMemoryError и т. п.) не перехватывается.
 */
internal suspend fun <T> attempt(operation: suspend () -> T, onError: (Exception) -> Unit): T? = try {
    operation()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    onError(e)
    null
}

/**
 * Тихая попытка: ошибка → `null`. В отличие от `runCatching`, не глотает [CancellationException] —
 * иначе отменённая корутина продолжила бы работу как будто запрос просто не удался.
 */
internal inline fun <T> quietly(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
