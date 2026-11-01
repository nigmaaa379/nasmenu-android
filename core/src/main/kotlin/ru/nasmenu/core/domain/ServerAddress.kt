package ru.nasmenu.core.domain

import java.net.URI

/** Адрес сервера, который можно сменить в приложении: только HTTPS, HTTP — лишь для локальной сети. */
object ServerAddress {
    private val generic = FieldIssue("server", "Введите адрес сервера, например https://api.example.ru")

    fun parse(raw: String): Checked<String> {
        var text = raw.trim()
        if (!text.contains("://")) text = "https://$text"
        val uri = runCatching { URI(text) }.getOrNull() ?: return Checked.Bad(generic)
        val scheme = uri.scheme?.lowercase() ?: return Checked.Bad(generic)
        val host = uri.host?.lowercase() ?: return Checked.Bad(generic)
        if (!(host.contains(".") || host == "localhost") || uri.rawQuery != null || uri.rawFragment != null ||
            uri.rawUserInfo != null
        ) return Checked.Bad(generic)
        val path = (uri.rawPath ?: "").trimEnd('/')
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        val url = "$scheme://$host$port$path"
        return when {
            scheme == "https" -> Checked.Ok(url)
            scheme == "http" && isLocal(host) -> Checked.Ok(url)
            scheme == "http" -> Checked.Bad(FieldIssue("server", "Нужен HTTPS. HTTP разрешён только для локальной сети."))
            else -> Checked.Bad(FieldIssue("server", "Адрес должен начинаться с https://"))
        }
    }

    fun isLocal(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host == "127.0.0.1") return true
        val parts = host.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || host.split(".").size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }
}
