package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.OtpChallenge
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant

/**
 * Вход или привязка по коду из письма или SMS: адрес → код → сессия (или новый способ входа аккаунта).
 * Повторная отправка — не раньше, чем разрешил сервер.
 */
class OtpModel(
    private val api: SmenaApi,
    val channel: OtpChannel,
    /** `true` — привязать адрес к текущему аккаунту, а не войти. */
    private val linking: Boolean = false,
    private val now: () -> Instant = Instant::now,
    initialDestination: String = "",
) {
    sealed interface Outcome {
        data object SignedIn : Outcome
        data class Linked(val identity: Identity) : Outcome
    }

    var destination by mutableStateOf(initialDestination)
    var code by mutableStateOf("")
    var challenge: OtpChallenge? by mutableStateOf(null)
        private set
    var resendAt: Instant? by mutableStateOf(null)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var isBusy by mutableStateOf(false)
        private set

    val codeLength: Int get() = challenge?.codeLength ?: 6
    val isPhone: Boolean get() = channel == OtpChannel.PHONE

    fun secondsUntilResend(at: Instant = now()): Long {
        val until = resendAt ?: return 0
        return maxOf(0, until.epochSecond - at.epochSecond + if (until.nano > at.nano) 1 else 0)
    }

    fun editDestination() {
        challenge = null
        code = ""
        error = null
    }

    fun updateCode(value: String) {
        code = value.filter { it in '0'..'9' }.take(codeLength)
        error = null
    }

    /** Отправить код. Возвращает `true`, если код ушёл. */
    suspend fun send(): Boolean {
        if (isBusy) return false
        error = null
        val issues = linkedMapOf<String, String>()
        val value = when (channel) {
            OtpChannel.PHONE -> Validation.phone(destination).collect(issues)
            OtpChannel.EMAIL -> Validation.email(destination).collect(issues)
        }
        if (value == null) {
            error = issues.values.firstOrNull() ?: "Проверьте адрес."
            return false
        }
        isBusy = true
        try {
            val sent = attempt({ if (linking) api.linkOtp(channel, value) else api.startOtp(channel, value) }) { failure ->
                error = (failure as? ApiError)?.fieldErrors?.values?.firstOrNull() ?: failure.userMessage
            } ?: return false
            challenge = sent
            code = ""
            resendAt = now().plusSeconds(sent.resendAfterS.toLong())
            return true
        } finally {
            isBusy = false
        }
    }

    suspend fun resend(): Boolean = if (secondsUntilResend() > 0) false else send()

    /** Проверить код. При успехе — итог входа или привязки, при ошибке — текст в [error]. */
    suspend fun verify(): Outcome? {
        val current = challenge ?: return null
        if (isBusy) return null
        if (code.length != current.codeLength) {
            error = "Введите код из ${current.codeLength} цифр."
            return null
        }
        isBusy = true
        try {
            return attempt({
                if (linking) Outcome.Linked(api.confirmLinkOtp(current.id, code))
                else api.verifyOtp(current.id, code).let { Outcome.SignedIn }
            }) { failure ->
                error = failure.userMessage
                // Код сгорел или попытки кончились — нужен новый; разрешаем запросить сразу.
                if ((failure as? ApiError)?.code in setOf("otp_expired", "not_found")) {
                    code = ""
                    resendAt = null
                }
            }
        } finally {
            isBusy = false
        }
    }
}
