package ru.nasmenu.app.platform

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
import ru.nasmenu.app.MainActivity
import ru.nasmenu.app.R
import ru.nasmenu.core.model.Notice
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.User

/** Системные уведомления для входящих сообщений сервиса. Демо-аккаунты в шторку не пишут. */
class Notifier(private val context: Context) {
    companion object {
        const val CHANNEL_SHIFTS = "shifts"
        const val CHANNEL_MONEY = "money"
        const val CHANNEL_NEWS = "news"
        const val EXTRA_USER_ID = "ru.nasmenu.extra.USER_ID"
        const val EXTRA_SHIFT_ID = "ru.nasmenu.extra.SHIFT_ID"
    }

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_SHIFTS, context.getString(R.string.channel_shifts), NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = context.getString(R.string.channel_shifts_desc) },
                NotificationChannel(CHANNEL_MONEY, context.getString(R.string.channel_money), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = context.getString(R.string.channel_money_desc) },
                NotificationChannel(CHANNEL_NEWS, context.getString(R.string.channel_news), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = context.getString(R.string.channel_news_desc) },
            ),
        )
    }

    fun canPost(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun channelFor(kind: NoticeKind) = when (kind) {
        NoticeKind.PAID, NoticeKind.CONFIRMED, NoticeKind.AUTO_CONFIRMED -> CHANNEL_MONEY
        NoticeKind.NEW_SHIFT -> CHANNEL_NEWS
        else -> CHANNEL_SHIFTS
    }

    /** Показывает уведомление. [recipient] — владелец уведомления, [activeUserId] — открытый аккаунт. */
    fun post(notice: Notice, recipient: User?, activeUserId: Long?) {
        if (recipient == null || recipient.demo || recipient.deleted || !canPost()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_USER_ID, notice.userId)
            notice.shiftId?.let { putExtra(EXTRA_SHIFT_ID, it) }
        }
        val pending = PendingIntent.getActivity(
            context, notice.id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Если открыт другой аккаунт этого телефона — подписываем, кому адресовано.
        val title = if (activeUserId != null && activeUserId != recipient.id) "${recipient.displayName}: ${notice.title}" else notice.title
        val notification = NotificationCompat.Builder(context, channelFor(notice.kind))
            .setSmallIcon(R.drawable.ic_stat_nasmenu)
            .setColor(0xFF2443E3.toInt())
            .setContentTitle(title)
            .setContentText(notice.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(if (notice.kind == NoticeKind.REMINDER) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_MESSAGE)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notice.id.toInt(), notification)
        } catch (e: SecurityException) {
            // Разрешение отозвали между проверкой и показом — уведомление останется во «Входящих».
        }
    }
}
