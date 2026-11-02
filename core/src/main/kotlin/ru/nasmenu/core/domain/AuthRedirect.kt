package ru.nasmenu.core.domain

import java.net.URI
import java.net.URLDecoder

/**
 * Возврат из браузера после Яндекс ID или VK ID: `nasmenu://auth?login=<id>&code=<код>`
 * или `nasmenu://auth?login=<id>&error=cancelled|failed|expired`.
 * Код сам по себе бесполезен: обменять его можно только вместе с секретом, который хранит приложение.
 */
data class AuthRedirect(val loginId: String, val code: String?, val error: String?) {
    val isCancelled: Boolean get() = error == "cancelled"

    companion object {
        const val SCHEME = "nasmenu"
        private val token = Regex("^[A-Za-z0-9_\\-]{1,128}$")

        fun parse(raw: String?, scheme: String = SCHEME): AuthRedirect? {
            val uri = try {
                URI(raw?.trim() ?: return null)
            } catch (e: Exception) {
                return null
            }
            if (!uri.scheme.equals(scheme, ignoreCase = true) || uri.host?.lowercase() != "auth") return null
            val query = (uri.rawQuery ?: "").split('&').mapNotNull {
                val parts = it.split('=', limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val value = try {
                    URLDecoder.decode(parts[1], "UTF-8")
                } catch (e: Exception) {
                    return@mapNotNull null
                }
                parts[0] to value
            }.toMap()
            val login = query["login"]?.takeIf { it.matches(token) } ?: return null
            val code = query["code"]?.takeIf { it.matches(token) }
            val error = query["error"]?.takeIf { it.matches(token) }
            if (code == null && error == null) return null
            return AuthRedirect(login, code, error)
        }
    }
}
