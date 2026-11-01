package ru.nasmenu.app.platform

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Текущий аккаунт на устройстве и доступ администратора.
 * PIN администратора хранится только как PBKDF2-хеш с солью; после 5 ошибок — пауза 30 секунд.
 */
class Session(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private val _activeUserId = MutableStateFlow(prefs.getLong(KEY_ACTIVE, NONE).takeIf { it != NONE })
    val activeUserId: StateFlow<Long?> = _activeUserId.asStateFlow()

    private val _adminUnlocked = MutableStateFlow(false)

    /** Режим администратора открыт до выхода из него или перезапуска приложения. */
    val adminUnlocked: StateFlow<Boolean> = _adminUnlocked.asStateFlow()

    fun switchTo(userId: Long?) {
        prefs.edit().apply { if (userId == null) remove(KEY_ACTIVE) else putLong(KEY_ACTIVE, userId) }.apply()
        _activeUserId.value = userId
    }

    val hasAdminPin: Boolean get() = prefs.contains(KEY_PIN_HASH)

    var notificationsAsked: Boolean
        get() = prefs.getBoolean(KEY_NOTIF_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIF_ASKED, value).apply()

    sealed interface PinResult {
        data object Ok : PinResult
        data class Wrong(val attemptsLeft: Int) : PinResult
        data class Locked(val seconds: Int) : PinResult
        data object Invalid : PinResult
    }

    /** Первый вход: задать PIN из 4–8 цифр. */
    fun setAdminPin(pin: String): PinResult {
        if (!isValidPin(pin)) return PinResult.Invalid
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(KEY_PIN_SALT, salt.toHex())
            .putString(KEY_PIN_HASH, hash(pin, salt).toHex())
            .putInt(KEY_PIN_FAILS, 0)
            .apply()
        _adminUnlocked.value = true
        return PinResult.Ok
    }

    fun unlockAdmin(pin: String): PinResult {
        val lockedUntil = prefs.getLong(KEY_PIN_LOCKED_UNTIL, 0)
        if (now() < lockedUntil) return PinResult.Locked(((lockedUntil - now()) / 1000 + 1).toInt())
        val salt = prefs.getString(KEY_PIN_SALT, null)?.fromHex() ?: return PinResult.Invalid
        val expected = prefs.getString(KEY_PIN_HASH, null)?.fromHex() ?: return PinResult.Invalid
        if (isValidPin(pin) && MessageDigest.isEqual(hash(pin, salt), expected)) {
            prefs.edit().putInt(KEY_PIN_FAILS, 0).remove(KEY_PIN_LOCKED_UNTIL).apply()
            _adminUnlocked.value = true
            return PinResult.Ok
        }
        val fails = prefs.getInt(KEY_PIN_FAILS, 0) + 1
        return if (fails >= MAX_FAILS) {
            prefs.edit().putInt(KEY_PIN_FAILS, 0).putLong(KEY_PIN_LOCKED_UNTIL, now() + LOCK_MS).apply()
            PinResult.Locked((LOCK_MS / 1000).toInt())
        } else {
            prefs.edit().putInt(KEY_PIN_FAILS, fails).apply()
            PinResult.Wrong(MAX_FAILS - fails)
        }
    }

    fun lockAdmin() { _adminUnlocked.value = false }

    private fun isValidPin(pin: String) = pin.length in 4..8 && pin.all { it in '0'..'9' }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).encoded

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    companion object {
        const val PREFS = "nasmenu.session"
        private const val NONE = -1L
        private const val KEY_ACTIVE = "active_user"
        private const val KEY_PIN_HASH = "admin_pin_hash"
        private const val KEY_PIN_SALT = "admin_pin_salt"
        private const val KEY_PIN_FAILS = "admin_pin_fails"
        private const val KEY_PIN_LOCKED_UNTIL = "admin_pin_locked_until"
        private const val KEY_NOTIF_ASKED = "notifications_asked"
        private const val MAX_FAILS = 5
        private const val LOCK_MS = 30_000L
    }
}
