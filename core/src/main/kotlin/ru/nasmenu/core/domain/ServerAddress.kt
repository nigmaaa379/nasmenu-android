package ru.nasmenu.core.domain

import java.net.URI

/**
 * Адрес сервера, который можно сменить в приложении: только HTTPS, HTTP — лишь для локального сервера.
 * Список хостов с HTTP совпадает с `network_security_config.xml`: в релизе — localhost, 127.0.0.1,
 * 10.0.2.2 (эмулятор) и `*.local`; в отладочной сборке ([allowPrivateNetwork]) ещё и частные сети
 * 10.*, 172.16–31.*, 192.168.*.
 */
object ServerAddress {
    private val generic = FieldIssue("server", "Введите адрес сервера, например https://api.example.ru")

    fun parse(raw: String, allowPrivateNetwork: Boolean = false): Checked<String> {
        var text = raw.trim()
        if (!text.contains("://")) text = "https://$text"
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return Checked.Bad(generic)
        }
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
            scheme == "http" && isLocal(host, allowPrivateNetwork) -> Checked.Ok(url)
            scheme == "http" -> Checked.Bad(FieldIssue("server", "Нужен HTTPS. HTTP разрешён только для локальной сети."))
            else -> Checked.Bad(FieldIssue("server", "Адрес должен начинаться с https://"))
        }
    }

    fun isLocal(host: String, allowPrivateNetwork: Boolean = false): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host == "127.0.0.1" || host == "10.0.2.2") return true
        if (!allowPrivateNetwork) return false
        val parts = host.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || host.split(".").size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }
}
