package ru.nasmenu.app.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/** Внешние приложения: карты, «Поделиться» для реестра выплат, звонок. */
object Intents {
    /** Открывает точку в установленном приложении карт (Яндекс Карты, 2ГИС, Google), иначе в браузере. */
    fun openMap(context: Context, lat: Double, lon: Double, label: String) {
        val ll = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$ll?q=$ll(${Uri.encode(label)})"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(geo)
        } catch (e: ActivityNotFoundException) {
            val web = String.format(Locale.ROOT, "https://yandex.ru/maps/?pt=%.6f,%.6f&z=17&l=map", lon, lat)
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Поиск адреса в картах: найти точку и скопировать ссылку для формы смены. */
    fun searchMap(context: Context, query: String) {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(geo)
        } catch (e: ActivityNotFoundException) {
            val web = "https://yandex.ru/maps/?text=${Uri.encode(query)}"
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    fun dial(context: Context, phone: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Сохраняет CSV во временную папку и открывает «Поделиться» (почта, мессенджер, диск). */
    fun shareCsv(context: Context, fileName: String, content: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName).apply { writeText(content, Charsets.UTF_8) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Реестр выплат").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
