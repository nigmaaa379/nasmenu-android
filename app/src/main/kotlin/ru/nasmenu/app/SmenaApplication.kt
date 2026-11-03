package ru.nasmenu.app

import android.app.Application
import ru.nasmenu.app.env.CrashReporter
import ru.nasmenu.app.push.Notifications
import ru.nasmenu.app.push.PushSetup
import ru.nasmenu.app.push.RuStorePush

/**
 * Отчёты о падениях включаются первыми — чтобы поймать сбой даже при старте.
 * Firebase поднимается до сервиса FCM: пуш может разбудить приложение, когда экран ещё не создан.
 */
class SmenaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        if (PushSetup.initialize(this) || RuStorePush.enabled) Notifications.ensureChannel(this)
    }
}
