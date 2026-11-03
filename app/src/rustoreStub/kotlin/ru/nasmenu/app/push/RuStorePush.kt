package ru.nasmenu.app.push

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Сборка без RuStore SDK (по умолчанию): пуши только через FCM. Включение — `-Pnasmenu.rustorePush=true`, docs/PUSH.md. */
object RuStorePush {
    const val enabled = false

    @Suppress("RedundantSuspendModifier")
    suspend fun token(): String? = null
}

/** Заглушка: сервис объявлен в манифесте выключенным (`android:enabled="false"`), чтобы манифест был общий. */
class RuStorePushService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
