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
        val raw = runCatching { prefs().getString(key, null) }.getOrNull() ?: return@withContext null
        runCatching { SmenaJson.json.decodeFromString(SessionToken.serializer(), raw) }.getOrNull()
    }

    override suspend fun save(token: SessionToken) = withContext(Dispatchers.IO) {
        prefs().edit().putString(key, SmenaJson.json.encodeToString(SessionToken.serializer(), token)).commit()
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { prefs().edit().remove(key).commit() }
        Unit
    }
}
