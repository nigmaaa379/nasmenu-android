package ru.nasmenu.core.net

import kotlinx.serialization.Serializable

/** Ошибка конкретного поля формы — показывается рядом с полем. */
@Serializable
data class FieldError(val field: String, val message: String)

sealed class ApiError(message: String) : Exception(message) {
    /** Ответ сервера с кодом ошибки из конверта `{"error": ...}`. */
    class Server(val httpStatus: Int, val errorCode: String, val serverMessage: String, val details: List<FieldError> = emptyList()) :
        ApiError(serverMessage) {
        override fun equals(other: Any?) = other is Server && other.httpStatus == httpStatus && other.errorCode == errorCode &&
            other.serverMessage == serverMessage && other.details == details
        override fun hashCode() = listOf(httpStatus, errorCode, serverMessage, details).hashCode()
    }

    /** Нет сети, таймаут, TLS и т. п. */
    class Transport(val reason: String) : ApiError(reason)

    /** Ответ не соответствует ожидаемому формату. */
    class Decoding(val reason: String) : ApiError(reason)

    val status: Int? get() = (this as? Server)?.httpStatus
    val code: String? get() = (this as? Server)?.errorCode

    val fieldErrors: Map<String, String>
        get() = (this as? Server)?.details?.groupBy { it.field }?.mapValues { it.value.first().message } ?: emptyMap()

    /** Сессия недействительна — нужно войти заново. */
    val isUnauthorized: Boolean get() = status == 401
    val needsRegistration: Boolean get() = code == "registration_required"

    /** Текст для пользователя. Серверные сообщения уже безопасны и на русском. */
    val userMessage: String
        get() = when (this) {
            is Server -> serverMessage
            is Transport -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
            is Decoding -> "Сервер ответил непонятно. Обновите приложение или попробуйте позже."
        }
}

/** Сообщение для показа пользователю из любой ошибки. */
val Throwable.userMessage: String
    get() = (this as? ApiError)?.userMessage ?: "Что-то пошло не так. Попробуйте ещё раз."
