package ru.nasmenu.core.domain

import java.net.URI

/**
 * Проверка ссылок, которые приходят с сервера и открываются во внешних приложениях.
 * Подменённый или скомпрометированный сервер не должен открыть произвольную схему (intent:, file:, javascript:)
 * или фишинговую страницу «оплаты».
 */
object SafeLinks {
    /** Хосты платёжного партнёра (ЮKassa): страница оплаты открывается только на них. */
    val paymentHosts: Set<String> = setOf("yoomoney.ru", "yookassa.ru")

    private val telegramHosts = setOf("t.me", "telegram.me")
    private val botName = Regex("^[A-Za-z0-9_]{3,64}$")

    /** Ссылка на бота для входа: `tg://resolve?domain=…` или `https://t.me/<бот>…`. */
    fun isTelegramLink(raw: String?): Boolean {
        val uri = parse(raw) ?: return false
        return when (uri.scheme.lowercase()) {
            "tg" -> uri.rawSchemeSpecificPart.startsWith("//resolve?") &&
                query(uri.rawSchemeSpecificPart.substringAfter('?'))["domain"]?.matches(botName) == true
            "https" -> uri.host?.lowercase() in telegramHosts && uri.port == -1 && uri.rawUserInfo == null &&
                (uri.rawPath ?: "").trim('/').substringBefore('/').matches(botName)
            else -> false
        }
    }

    /**
     * Страница оплаты: только HTTPS на хостах [paymentHosts] (и их поддоменах).
     * [allowAnyHttpsHost] — для отладочных сборок с тестовым платёжным провайдером.
     */
    fun isPaymentUrl(raw: String?, allowAnyHttpsHost: Boolean = false): Boolean {
        val uri = parse(raw) ?: return false
        if (uri.scheme.lowercase() != "https" || uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (allowAnyHttpsHost) return host.isNotEmpty()
        return paymentHosts.any { host == it || host.endsWith(".$it") }
    }

    /** Страницы входа Яндекс ID и VK ID. */
    val oauthHosts: Set<String> = setOf("oauth.yandex.ru", "id.vk.com")

    /**
     * Страница входа провайдера: только HTTPS на [oauthHosts]. [allowAnyHost] — для отладочных сборок,
     * где тестовый сервер сам изображает провайдера (в том числе по HTTP в локальной сети).
     */
    fun isOAuthUrl(raw: String?, allowAnyHost: Boolean = false): Boolean {
        val uri = parse(raw) ?: return false
        val scheme = uri.scheme.lowercase()
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (allowAnyHost) return (scheme == "https" || scheme == "http") && host.isNotEmpty()
        return scheme == "https" && uri.port == -1 && host in oauthHosts
    }

    /** Путь страницы ввода карты для выплат на сервере API. */
    const val CARD_FORM_PATH = "/api/v1/wallet/card-form/"
    private val cardNonce = Regex("^[A-Za-z0-9_-]{16,128}$")

    /**
     * Страница ввода карты для выплат: тот же хост и порт, что у API ([apiBase]), путь [CARD_FORM_PATH].
     * HTTP допускается, только если сам API по HTTP ([allowHttp] — отладочные сборки с сервером в локальной сети).
     */
    fun isCardFormUrl(raw: String?, apiBase: String, allowHttp: Boolean = false): Boolean {
        val uri = parse(raw) ?: return false
        val api = parse(apiBase) ?: return false
        val scheme = uri.scheme.lowercase()
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return false
        if (scheme != "https" && !(allowHttp && scheme == "http" && api.scheme.lowercase() == "http")) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (host != api.host?.lowercase()?.trimEnd('.') || uri.port != api.port) return false
        val path = uri.rawPath ?: return false
        val nonce = path.removePrefix(CARD_FORM_PATH)
        return path.startsWith(CARD_FORM_PATH) && nonce.matches(cardNonce)
    }

    /** Путь PDF документа и страницы оферты на сервере API. */
    private val documentPdfPath = Regex("^/api/v1/documents/[0-9]{1,12}/pdf$")
    const val OFFER_PATH = "/api/v1/legal/offer"
    private val linkQuery = Regex("^exp=[0-9]{1,12}&sig=[0-9a-f]{16,128}$")

    /**
     * Ссылка на PDF документа или текст оферты: тот же хост и порт, что у API ([apiBase]).
     * Путь без хоста (`/api/v1/...`) достраивается от [apiBase]. Возвращает адрес для браузера или `null`.
     */
    fun documentUrl(raw: String?, apiBase: String, allowHttp: Boolean = false): String? {
        val text = raw?.trim() ?: return null
        val api = parse(apiBase) ?: return null
        val absolute = if (text.startsWith("/") && !text.startsWith("//")) apiBase.trimEnd('/') + text else text
        val uri = parse(absolute) ?: return null
        val scheme = uri.scheme.lowercase()
        if (uri.rawUserInfo != null || uri.rawFragment != null) return null
        if (scheme != "https" && !(allowHttp && scheme == "http" && api.scheme.lowercase() == "http")) return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        if (host != api.host?.lowercase()?.trimEnd('.') || uri.port != api.port) return null
        val path = uri.rawPath ?: return null
        val ok = when {
            path == OFFER_PATH -> uri.rawQuery == null
            documentPdfPath.matches(path) -> uri.rawQuery?.matches(linkQuery) == true
            else -> false
        }
        return if (ok) absolute else null
    }

    private fun parse(raw: String?): URI? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) } ?: return null
        return try {
            URI(text).takeIf { it.scheme != null }
        } catch (e: Exception) {
            null
        }
    }

    private fun query(raw: String): Map<String, String> = raw.split('&').mapNotNull {
        val parts = it.split('=', limit = 2)
        if (parts.size == 2) parts[0] to parts[1] else null
    }.toMap()
}
