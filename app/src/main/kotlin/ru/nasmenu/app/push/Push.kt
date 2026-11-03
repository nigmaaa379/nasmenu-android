package ru.nasmenu.app.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.MainActivity
import ru.nasmenu.app.R
import ru.nasmenu.app.feature.PushToken
import ru.nasmenu.app.feature.PushTokens
import ru.nasmenu.core.model.PushProvider
import kotlin.coroutines.resume

/**
 * Firebase для пушей подключается без плагина google-services: параметры проекта приходят в BuildConfig
 * из `-Pnasmenu.firebase*` или переменных окружения `NASMENU_FIREBASE_*` (см. docs/PUSH.md).
 * Без них приложение работает как раньше, только без пушей.
 */
object PushSetup {
    val configured: Boolean
        get() = listOf(BuildConfig.FIREBASE_APP_ID, BuildConfig.FIREBASE_API_KEY, BuildConfig.FIREBASE_PROJECT_ID,
            BuildConfig.FIREBASE_SENDER_ID).all { it.isNotBlank() }

    /** Инициализировать Firebase один раз на процесс. `false` — пуши не настроены или Firebase не поднялся. */
    @Synchronized
    fun initialize(context: Context): Boolean {
        if (!configured) return false
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                    .build()
                FirebaseApp.initializeApp(context.applicationContext, options)
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}

/** Токен FCM этого устройства; без сервисов Google (Huawei, часть телефонов для РФ) — `null`. */
class FcmTokens(private val context: Context) : PushTokens {
    override suspend fun token(): PushToken? {
        if (!PushSetup.initialize(context)) return null
        val value = withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
            suspendCancellableCoroutine<String?> { cont ->
                try {
                    FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                        if (cont.isActive) cont.resume(if (task.isSuccessful) task.result?.takeIf { it.isNotBlank() } else null)
                    }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
        return value?.let { PushToken(it, PushProvider.FCM) }
    }
}

/** Токен RuStore Push — для телефонов без сервисов Google (сборка с `-Pnasmenu.rustorePush=true`, docs/PUSH.md). */
class RuStoreTokens : PushTokens {
    override suspend fun token(): PushToken? =
        if (!RuStorePush.enabled) null else RuStorePush.token()?.let { PushToken(it, PushProvider.RUSTORE) }
}

/** Первый провайдер, выдавший токен: сначала FCM, без сервисов Google — RuStore. */
class PreferredPushTokens(private val sources: List<PushTokens>) : PushTokens {
    override suspend fun token(): PushToken? {
        for (source in sources) source.token()?.let { return it }
        return null
    }
}

internal const val TOKEN_TIMEOUT_MS = 15_000L

/** Пуши хоть через кого-то настроены в этой сборке. */
val pushConfigured: Boolean get() = PushSetup.configured || RuStorePush.enabled

/** События от сервисов FCM и RuStore для открытого приложения: новый токен, пришло уведомление. */
object PushEvents {
    private val tokenFlow = MutableSharedFlow<PushToken>(extraBufferCapacity = 4)
    private val messageFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val tokens: SharedFlow<PushToken> get() = tokenFlow
    val messages: SharedFlow<Unit> get() = messageFlow

    fun newToken(token: PushToken) {
        tokenFlow.tryEmit(token)
    }

    fun received() {
        messageFlow.tryEmit(Unit)
    }
}

/** Канал «События» и показ уведомлений, пока приложение открыто (в фоне их показывает система). */
object Notifications {
    const val CHANNEL = "events"
    private const val PREFS = "smena.push"
    private const val ASKED = "permissionAsked"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(CHANNEL, "События", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Запись на смену, оплата, документы, ответы поддержки"
        }
        manager.createNotificationChannel(channel)
    }

    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun enabled(context: Context): Boolean = permissionGranted(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Спросить разрешение один раз: пуши настроены, Android 13+, ещё не спрашивали. */
    fun shouldAsk(context: Context): Boolean {
        if (!pushConfigured || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || permissionGranted(context)) return false
        return !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ASKED, false)
    }

    fun markAsked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
    }

    /** Пуш пришёл в открытое приложение (FCM или RuStore): показать в шторке и обновить счётчики. */
    fun deliver(context: Context, title: String?, body: String?, data: Map<String, String>) {
        val text = body ?: data["body"] ?: return
        show(context, title ?: data["title"] ?: "НаСмену", text)
        PushEvents.received()
    }

    fun show(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (e: SecurityException) {
            // разрешение отозвали между проверкой и показом
        }
    }
}

/** Сервис FCM: новый токен — на сервер, уведомление в открытом приложении — в шторку и обновить профиль. */
class SmenaMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        PushEvents.newToken(PushToken(token, PushProvider.FCM))
    }

    override fun onMessageReceived(message: RemoteMessage) {
        Notifications.deliver(this, message.notification?.title, message.notification?.body, message.data)
    }
}
