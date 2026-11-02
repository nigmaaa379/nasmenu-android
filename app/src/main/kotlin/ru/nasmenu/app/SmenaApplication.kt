package ru.nasmenu.app

import android.app.Application
import ru.nasmenu.app.push.Notifications
import ru.nasmenu.app.push.PushSetup

/** Firebase поднимается до сервиса FCM: пуш может разбудить приложение, когда экран ещё не создан. */
class SmenaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (PushSetup.initialize(this)) Notifications.ensureChannel(this)
    }
}
