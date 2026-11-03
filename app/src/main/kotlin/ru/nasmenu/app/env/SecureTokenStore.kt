package ru.nasmenu.app.env

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.net.SmenaJson
import ru.nasmenu.core.net.TokenStore

/**
 * Токен сессии в EncryptedSharedPreferences (ключ — в Android Keystore), отдельно для каждого сервера,
 * как запись Keychain в iOS. Если хранилище повреждено (например, после восстановления из резервной копии),
 * оно очищается и пользователь просто входит заново.
 */
class SecureTokenStore(private val context: Context, private val host: String) : TokenStore {
    private val key = "token.$host"

    @Volatile private var cached: SharedPreferences? = null

    /** Последний сохранённый токен — на случай, если запись в хранилище не удалась. */
    @Volatile private var memory: SessionToken? = null

    private fun prefs(): SharedPreferences = cached ?: synchronized(this) {
        cached ?: open().also { cached = it }
    }

    private fun open(): SharedPreferences {
        val name = "smena.secure"
        return try {
            create(name)
        } catch (e: Exception) {
            context.deleteSharedPreferences(name)
            create(name)
        }
    }

    private fun create(name: String): SharedPreferences {
        val master = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        return EncryptedSharedPreferences.create(
            name, master, context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override suspend fun load(): SessionToken? = withContext(Dispatchers.IO) {
        val raw = try {
            prefs().getString(key, null)
        } catch (e: Exception) {
            null
        } ?: return@withContext memory
        try {
            SmenaJson.json.decodeFromString(SessionToken.serializer(), raw)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Сохранить токен. Если Keystore/хранилище недоступно, вход всё равно завершается — токен живёт
     * до перезапуска приложения в памяти, а не роняет экран входа исключением.
     */
    override suspend fun save(token: SessionToken) = withContext(Dispatchers.IO) {
        memory = token
        try {
            prefs().edit().putString(key, SmenaJson.json.encodeToString(SessionToken.serializer(), token)).commit()
        } catch (e: Exception) {
            android.util.Log.w("SecureTokenStore", "Не удалось сохранить токен в зашифрованное хранилище", e)
        }
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        memory = null
        try {
            prefs().edit().remove(key).commit()
        } catch (e: Exception) {
            android.util.Log.w("SecureTokenStore", "Не удалось удалить токен из хранилища", e)
        }
        Unit
    }
}
