package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.Rules
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/** Корневое состояние: какой экран показывать, текущий пользователь, справочники, демо-режим. */
class AppModel(
    api: SmenaApi,
    val now: () -> Instant = Instant::now,
    private val makeDemoApi: (Role?) -> SmenaApi,
) {
    sealed interface Phase {
        data object Launching : Phase
        data object SignedOut : Phase
        data object Registration : Phase
        data object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Launching)
        private set
    var api: SmenaApi by mutableStateOf(api)
        private set
    var meta: Meta? by mutableStateOf(null)
        private set
    var me: Me? by mutableStateOf(null)
        private set
    var isDemo by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)

    private var liveApi: SmenaApi = api

    val profile: Profile? get() = me?.profile
    val role: Role? get() = profile?.role
    val rules: Rules get() = meta?.rules ?: Rules()

    /** Запуск: справочники, затем проверка сохранённой сессии. */
    suspend fun start() {
        phase = Phase.Launching
        if (!loadMeta()) return
        if (api.hasSession()) loadMe() else phase = Phase.SignedOut
    }

    private suspend fun loadMeta(): Boolean {
        if (meta != null) return true
        val loaded = attempt({ api.meta() }) { phase = Phase.Failed(it.userMessage) }
        meta = loaded
        return loaded != null
    }

    suspend fun loadMe() {
        try {
            val current = api.me()
            me = current
            phase = if (current.registered) Phase.Ready else Phase.Registration
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            if (e.isUnauthorized) {
                me = null
                phase = Phase.SignedOut
            } else {
                phase = Phase.Failed(e.userMessage)
            }
        } catch (e: Throwable) {
            phase = Phase.Failed(e.userMessage)
        }
    }

    /** Вход подтверждён в боте. */
    suspend fun didSignIn() = loadMe()

    fun didRegister(me: Me) {
        this.me = me
        phase = if (me.registered) Phase.Ready else Phase.Registration
        notice = Notice(
            if (me.profile?.isEmployer == true && me.profile?.verified == false) {
                "Заявка отправлена. После проверки компании можно публиковать смены."
            } else {
                "Готово! Добро пожаловать."
            },
        )
    }

    fun update(me: Me) {
        this.me = me
    }

    /** Тихо обновить профиль (штрафы, рейтинг, блокировка) — без смены экрана при ошибке сети. */
    suspend fun refreshMe() {
        if (phase != Phase.Ready) return
        val current = runCatching { api.me() }.getOrNull() ?: return
        me = current
    }

    /** Обновить настройки профиля; ошибку показать уведомлением. */
    suspend fun updateProfile(update: ProfileUpdate): Boolean {
        val updated = attempt({ api.updateProfile(update) }) { notice = Notice.error(it) }
        if (updated != null) me = updated
        return updated != null
    }

    suspend fun signOut() {
        api.logout()
        me = null
        if (isDemo) {
            api = liveApi
            isDemo = false
            meta = null
            start()
        } else {
            phase = Phase.SignedOut
        }
    }

    suspend fun deleteAccount(): Boolean {
        attempt({ api.deleteAccount() }) { notice = Notice.error(it) } ?: return false
        signOut()
        notice = Notice("Аккаунт и персональные данные удалены.", Notice.Style.INFO)
        return true
    }

    /** Демо-режим: приложение работает на данных в памяти, без Telegram и сервера. */
    suspend fun enterDemo(role: Role? = null) {
        api = makeDemoApi(role)
        isDemo = true
        meta = null
        phase = Phase.Launching
        runCatching { api.pollLogin("demo", "demo") }
        if (!loadMeta()) return
        loadMe()
    }

    /** Подключение к другому серверу API (свой сервер бота). */
    suspend fun switchServer(api: SmenaApi) {
        this.api.logout()
        liveApi = api
        this.api = api
        isDemo = false
        me = null
        meta = null
        start()
    }

    suspend fun retry() {
        if (meta == null) start() else loadMe()
    }

    /** Клиент API сообщил, что сессия истекла. */
    fun sessionExpired() {
        if (isDemo || !(phase == Phase.Ready || phase == Phase.Registration)) return
        me = null
        phase = Phase.SignedOut
        notice = Notice("Сессия истекла — войдите снова.", Notice.Style.INFO)
    }
}
