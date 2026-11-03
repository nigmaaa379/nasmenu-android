package ru.nasmenu.app.push

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import ru.nasmenu.app.feature.PushToken
import ru.nasmenu.core.model.PushProvider
import ru.rustore.sdk.core.feature.model.FeatureAvailabilityResult
import ru.rustore.sdk.pushclient.RuStorePushClient
import ru.rustore.sdk.pushclient.messaging.exception.RuStorePushClientException
import ru.rustore.sdk.pushclient.messaging.model.RemoteMessage
import ru.rustore.sdk.pushclient.messaging.service.RuStoreMessagingService
import kotlin.coroutines.resume

/**
 * RuStore Push для телефонов без сервисов Google. SDK инициализируется сам по `ru.rustore.sdk.pushclient.project_id`
 * из манифеста (ID проекта из консоли RuStore, `-Pnasmenu.rustoreProjectId`). Пуши работают, если установлен RuStore.
 */
object RuStorePush {
    const val enabled = true

    /** Токен устройства; `null` — RuStore не установлен, нет входа в RuStore или пуши недоступны. */
    suspend fun token(): String? = withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
        val available = suspendCancellableCoroutine<Boolean> { cont ->
            try {
                RuStorePushClient.checkPushAvailability()
                    .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result is FeatureAvailabilityResult.Available) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(false) }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(false)
            }
        }
        if (!available) return@withTimeoutOrNull null
        suspendCancellableCoroutine<String?> { cont ->
            try {
                RuStorePushClient.getToken()
                    .addOnSuccessListener { token -> if (cont.isActive) cont.resume(token.takeIf { it.isNotBlank() }) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}

/** Сервис RuStore Push: новый токен — на сервер, уведомление в открытом приложении — в шторку (в фоне показывает SDK). */
class RuStorePushService : RuStoreMessagingService() {
    override fun onNewToken(token: String) {
        PushEvents.newToken(PushToken(token, PushProvider.RUSTORE))
    }

    override fun onMessageReceived(message: RemoteMessage) {
        Notifications.deliver(this, message.notification?.title, message.notification?.body, message.data)
    }

    override fun onDeletedMessages() {
        // Сервер не копит очередь: актуальное приложение подтянет при открытии.
    }

    override fun onError(errors: List<RuStorePushClientException>) {
        // Ошибки SDK (нет RuStore, нет входа) не мешают работе: пуши просто не придут.
    }
}
