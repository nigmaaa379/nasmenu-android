package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.LoginPoll
import ru.nasmenu.core.model.LoginStart
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/**
 * Вход через Telegram-бота: создаём вход, открываем бота, опрашиваем сервер до подтверждения.
 * Та же схема привязывает Telegram к уже открытому аккаунту: [begin] = `api::linkTelegram`, итог — [onLinked].
 */
class LoginModel(
    private val api: SmenaApi,
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long = 2_000,
    private val now: () -> Instant = Instant::now,
    private val begin: suspend () -> LoginStart = { api.startLogin() },
    private val onLinked: suspend (Identity) -> Unit = {},
    private val onApproved: suspend () -> Unit,
) {
    sealed interface State {
        data object Idle : State
        data object Starting : State
        data class Waiting(val login: LoginStart) : State
        data object Denied : State
        data object Expired : State
        data class Failed(val message: String) : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set
    private var pollJob: Job? = null

    val isWaiting: Boolean get() = state is State.Waiting

    /**
     * Создаёт вход и запускает опрос. Возвращает ссылки, которые нужно открыть (Telegram или t.me).
     * Повторное нажатие, пока вход создаётся, игнорируется — иначе запустились бы два опроса.
     */
    suspend fun start(): LoginStart? {
        if (state is State.Starting) return null
        cancel()
        state = State.Starting
        val login = try {
            attempt({ begin() }) { state = State.Failed(it.userMessage) } ?: return null
        } catch (e: CancellationException) {
            state = State.Idle
            throw e
        }
        if (!SafeLinks.isTelegramLink(login.appLink) && !SafeLinks.isTelegramLink(login.deepLink)) {
            state = State.Failed("Сервер вернул некорректную ссылку для входа. Проверьте адрес сервера.")
            return null
        }
        state = State.Waiting(login)
        pollJob?.cancel()
        pollJob = scope.launch { poll(login) }
        return login
    }

    fun cancel() {
        pollJob?.cancel()
        pollJob = null
        if (state is State.Waiting) state = State.Idle
    }

    suspend fun waitUntilFinished() {
        pollJob?.join()
    }

    private suspend fun CoroutineScope.poll(login: LoginStart) {
        var transportFailures = 0
        while (isActive) {
            if (now() >= login.expiresAt) {
                state = State.Expired
                return
            }
            try {
                when (val result = api.pollLogin(login.id, login.secret)) {
                    is LoginPoll.Approved -> {
                        state = State.Idle
                        pollJob = null
                        onApproved()
                        return
                    }
                    is LoginPoll.Linked -> {
                        state = State.Idle
                        pollJob = null
                        onLinked(result.identity)
                        return
                    }
                    LoginPoll.Pending -> transportFailures = 0
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                when {
                    e.code == "login_denied" -> {
                        state = State.Denied
                        return
                    }
                    e.code == "login_expired" || e.code == "not_found" -> {
                        state = State.Expired
                        return
                    }
                    e is ApiError.Transport -> {
                        // Временная потеря сети — продолжаем ждать, но не бесконечно.
                        transportFailures++
                        if (transportFailures >= 5) {
                            state = State.Failed(e.userMessage)
                            return
                        }
                    }
                    else -> {
                        state = State.Failed(e.userMessage)
                        return
                    }
                }
            } catch (e: Exception) {
                state = State.Failed(e.userMessage)
                return
            }
            delay(pollIntervalMs)
        }
    }
}
