package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.AuthRedirect
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.AuthMethod
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.LoginPoll
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.OAuthStart
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.PushProvider
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.Rules
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/** Токен пушей и через кого он выдан: FCM (сервисы Google) или RuStore Push (телефоны без Google). */
data class PushToken(val value: String, val provider: String = PushProvider.FCM)

/** Токен пушей устройства от предпочтительного провайдера; `null` — пуши не настроены или недоступны. */
fun interface PushTokens {
    suspend fun token(): PushToken?
}

/** Корневое состояние: какой экран показывать, текущий пользователь, справочники, демо-режим. */
class AppModel(
    api: SmenaApi,
    val now: () -> Instant = Instant::now,
    private val makeDemoApi: (Role?) -> SmenaApi,
    /** Отладочная сборка: страница входа провайдера может быть на тестовом сервере. */
    private val allowAnyOAuthHost: Boolean = false,
    private val push: PushTokens? = null,
    private val appVersion: String = "",
) {
    /** Вход через браузер (Яндекс ID, VK ID), который ждёт возврата `nasmenu://auth`. */
    data class PendingOAuth(val method: AuthMethod, val start: OAuthStart, val linking: Boolean)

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

    var pendingOAuth: PendingOAuth? by mutableStateOf(null)
        private set
    /** Идёт обмен кода после возврата из браузера. */
    var isFinishingOAuth by mutableStateOf(false)
        private set

    val profile: Profile? get() = me?.profile
    val role: Role? get() = profile?.role
    val rules: Rules get() = meta?.rules ?: Rules()

    /** Способы входа, которые сервер включил и которые есть в Android-приложении (Apple — только iOS). */
    val authMethods: List<AuthMethod>
        get() = (meta?.auth?.available ?: listOf(AuthMethod.TELEGRAM))
            .filter { it != AuthMethod.APPLE && (it != AuthMethod.TELEGRAM || !meta?.botUsername.isNullOrEmpty()) }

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
        } catch (e: Exception) {
            phase = Phase.Failed(e.userMessage)
        }
    }

    /** Вход подтверждён (бот, код, Яндекс ID, VK ID). */
    suspend fun didSignIn() = loadMe()

    /**
     * Начать вход или привязку через Яндекс ID / VK ID. Возвращает адрес страницы провайдера,
     * которую нужно открыть в браузере; `null` — ошибка уже показана уведомлением.
     */
    suspend fun beginOAuth(method: AuthMethod, linking: Boolean = false): String? {
        if (!method.isOAuth) return null
        val start = attempt({ if (linking) api.linkOAuth(method.wire) else api.startOAuth(method.wire) }) {
            notice = Notice.error(it)
        } ?: return null
        if (!SafeLinks.isOAuthUrl(start.authorizeUrl, allowAnyHost = allowAnyOAuthHost)) {
            notice = Notice("Сервер вернул некорректную ссылку для входа. Проверьте адрес сервера.", Notice.Style.ERROR)
            return null
        }
        pendingOAuth = PendingOAuth(method, start, linking)
        return start.authorizeUrl
    }

    fun cancelOAuth() {
        pendingOAuth = null
    }

    /** Возврат из браузера: `nasmenu://auth?login=…&code=…`. Чужие и устаревшие возвраты игнорируются. */
    suspend fun handleAuthRedirect(raw: String?) {
        val redirect = AuthRedirect.parse(raw) ?: return
        val pending = pendingOAuth
        if (pending == null || pending.start.id != redirect.loginId) {
            notice = Notice("Вход устарел — начните заново.", Notice.Style.INFO)
            return
        }
        pendingOAuth = null
        val title = pending.method.title
        if (redirect.code == null) {
            notice = when (redirect.error) {
                "cancelled" -> Notice("Вход через $title отменён.", Notice.Style.INFO)
                "expired" -> Notice("Время на вход вышло — попробуйте ещё раз.", Notice.Style.INFO)
                else -> Notice("Не удалось войти через $title. Попробуйте ещё раз или выберите другой способ.", Notice.Style.ERROR)
            }
            return
        }
        isFinishingOAuth = true
        try {
            when (val result = attempt({ api.pollLogin(pending.start.id, pending.start.secret, redirect.code) }) {
                notice = Notice.error(it)
            }) {
                is LoginPoll.Approved -> didSignIn()
                is LoginPoll.Linked -> didLink(result.identity)
                LoginPoll.Pending -> notice = Notice("Вход не завершён — попробуйте ещё раз.", Notice.Style.INFO)
                null -> Unit
            }
        } finally {
            isFinishingOAuth = false
        }
    }

    /** Новый способ входа привязан: обновить профиль и сообщить. */
    suspend fun didLink(identity: Identity) {
        quietly { api.me() }?.let { me = it }
        val title = identity.title.ifEmpty { AuthMethod.of(identity.provider)?.title ?: identity.provider }
        notice = Notice("$title привязан — теперь можно входить и так.")
    }

    /** Отвязать способ входа. */
    suspend fun unlink(identity: Identity): Boolean {
        attempt({ api.unlinkIdentity(identity.id) }) { notice = Notice.error(it) } ?: return false
        quietly { api.me() }?.let { me = it }
        notice = Notice("${identity.title.ifEmpty { identity.provider }} отвязан.", Notice.Style.INFO)
        return true
    }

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

    /** Пользователь отложил оферту: лист не показывается сам до следующего запуска. */
    var offerPostponed by mutableStateOf(false)

    /** Показать лист принятия оферты: сервер требует её, а пользователь ещё не принял и не отложил. */
    val offerPrompt: Boolean get() = me?.offer?.needsAcceptance == true && !offerPostponed

    /** Принять текущую редакцию оферты. `true` — принята. */
    suspend fun acceptOffer(): Boolean {
        val offer = me?.offer ?: return false
        val result = attempt({ api.acceptOffer(offer.version) }) { notice = Notice.error(it) } ?: return false
        me = me?.copy(offer = result.offer)
        notice = Notice("Оферта принята — документ в разделе «Документы».")
        return true
    }

    /** Тихо обновить профиль (штрафы, рейтинг, блокировка) — без смены экрана при ошибке сети. */
    suspend fun refreshMe() {
        if (phase != Phase.Ready) return
        val current = quietly { api.me() } ?: return
        me = current
    }

    /** Обновить настройки профиля; ошибку показать уведомлением. */
    suspend fun updateProfile(update: ProfileUpdate): Boolean {
        val updated = attempt({ api.updateProfile(update) }) { notice = Notice.error(it) }
        if (updated != null) me = updated
        return updated != null
    }

    /** Проверить статус самозанятого снова; [inn] — исправленный ИНН. Ошибку — уведомлением. */
    suspend fun checkTax(inn: String? = null): Boolean {
        val updated = attempt({ api.checkTaxStatus(inn) }) { notice = Notice.error(it) } ?: return false
        me = updated
        val tax = updated.profile?.tax
        notice = when {
            tax == null -> null
            tax.canBook -> Notice("Статус подтверждён — можно брать смены.")
            tax.isChecking -> Notice("ФНС пока не ответила — проверим ещё раз автоматически.", Notice.Style.INFO)
            else -> Notice("По данным ФНС статус не найден.", Notice.Style.INFO)
        }
        return true
    }

    /** Токен, на который сервер шлёт пуши этого аккаунта. */
    var pushToken: PushToken? by mutableStateOf(null)
        private set

    /**
     * Сообщить серверу токен пушей: после входа, при каждом запуске и когда FCM или RuStore выдали новый токен ([token]).
     * Пуши идут через одного провайдера: если на телефоне есть и Google, и RuStore, токен второго не регистрируется.
     * Ошибки не показываются — без пушей приложение работает как обычно.
     */
    suspend fun registerPush(token: PushToken? = null) {
        if (phase != Phase.Ready && phase != Phase.Registration) return
        val current = pushToken
        val value = when {
            token != null && current != null -> if (token.provider == current.provider) token else return
            else -> quietly { push?.token() }?.let { preferred ->
                if (token != null && token.provider == preferred.provider) token else preferred
            }
        } ?: return
        val device = quietly { api.registerDevice(value.value, "production", appVersion, value.provider) } ?: return
        pushToken = value.takeIf { device.platform.isNotEmpty() }
    }

    /** Пришёл пуш, пока приложение открыто: обновить счётчики (ответ поддержки, акты на подпись). */
    suspend fun pushReceived() = refreshMe()

    suspend fun signOut() {
        // Пуши этого аккаунта на устройство больше не нужны (сервер забудет токен и при отзыве сессии).
        pushToken?.let { token -> quietly { api.unregisterDevice(token.value) } }
        pushToken = null
        api.logout()
        me = null
        pendingOAuth = null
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
        pushToken = null // сервер уже удалил устройства вместе с аккаунтом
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
        quietly { api.pollLogin("demo", "demo") }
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
        pendingOAuth = null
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
