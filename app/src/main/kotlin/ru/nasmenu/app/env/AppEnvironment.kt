package ru.nasmenu.app.env

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.ServerAddress
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.SmenaClient
import ru.nasmenu.core.net.TokenStore
import java.net.URI

/** Окружение приложения: адрес сервера (можно сменить в настройках), клиент API, демо-режим, версия. */
class AppEnvironment(
    private val context: Context,
    private val tokenStoreFor: (host: String) -> TokenStore = { host -> SecureTokenStore(context, host) },
) {
    companion object {
        const val SERVER_KEY = "smena.serverURL"
        const val DEMO_LATENCY_MS = 350L
        val defaultServer: String = BuildConfig.API_BASE_URL
    }

    private val prefs = context.getSharedPreferences("smena", Context.MODE_PRIVATE)

    /** Адрес API. Сохранённое значение проверяется заново — испорченное возвращает адрес по умолчанию. */
    var serverUrl: String
        get() {
            val saved = prefs.getString(SERVER_KEY, null) ?: return defaultServer
            return (ServerAddress.parse(saved, allowPrivateNetwork = BuildConfig.DEBUG) as? Checked.Ok)?.value ?: defaultServer
        }
        set(value) {
            if (value == defaultServer) prefs.edit().remove(SERVER_KEY).apply() else prefs.edit().putString(SERVER_KEY, value).apply()
        }

    val hasCustomServer: Boolean get() = serverUrl != defaultServer

    fun resetServer() {
        prefs.edit().remove(SERVER_KEY).apply()
    }

    val serverHost: String get() = runCatching { URI(serverUrl).host }.getOrNull() ?: serverUrl

    /** Клиент API для адреса: у каждого сервера своё зашифрованное хранилище токена. */
    /** Вызывается, когда сервер ответил 401 на запрос с токеном (сессия истекла или отозвана). */
    var onUnauthorized: suspend () -> Unit = {}

    fun makeClient(url: String = serverUrl): SmenaApi {
        val host = runCatching { URI(url).let { it.host + (if (it.port >= 0) ":${it.port}" else "") } }.getOrNull() ?: url
        return SmenaClient(baseUrl = url, tokens = tokenStoreFor(host), onUnauthorized = { onUnauthorized() })
    }

    fun makeDemo(role: Role?): SmenaApi = DemoApi(registeredAs = role, latencyMs = DEMO_LATENCY_MS)

    val appVersion: String
        get() = try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            "${info.versionName} ($code)"
        } catch (e: Exception) {
            BuildConfig.VERSION_NAME
        }
}
