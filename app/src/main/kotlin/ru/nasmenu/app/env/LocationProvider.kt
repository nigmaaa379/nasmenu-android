package ru.nasmenu.app.env

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.coroutines.resume

/** Ошибка геопозиции с текстом для пользователя. */
class LocationException(message: String) : Exception(message)

/**
 * Одна точная отметка геопозиции: при необходимости спрашивает разрешение, берёт свежую последнюю точку
 * или запрашивает новую (до 15 секунд). Тексты ошибок — как в iOS.
 */
class LocationProvider(
    private val context: Context,
    private val requestPermission: suspend () -> Boolean,
) {
    companion object {
        const val DENIED = "Нет доступа к геопозиции. Разрешите его в Настройках или отметьтесь кодом от работодателя."
        const val FAILED = "Не удалось определить геопозицию. Выйдите на открытое место или введите код."
        const val MOCKED = "Включены фиктивные геоданные. Отключите их в настройках разработчика или отметьтесь кодом от работодателя."
        const val INACCURATE = "Геопозиция определена слишком неточно. Выйдите на открытое место или введите код."
        private val FRESH = Duration.ofMinutes(2)
        /** Точка с погрешностью больше этой не годится для отметки у объекта. */
        const val MAX_ACCURACY_M = 200f

        /** Точка из приложения подмены геопозиции (настройки разработчика). */
        fun isMock(location: Location): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION") location.isFromMockProvider
        }
    }

    private fun granted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Текущая точка (широта, долгота). Бросает [LocationException].
     * [verified] — для отметки прихода: подменённые и слишком неточные точки отклоняются.
     * Для адреса смены (работодатель ставит точку сам) достаточно `false`.
     */
    suspend fun current(verified: Boolean = true): Pair<Double, Double> {
        if (!granted() && !requestPermission()) throw LocationException(DENIED)
        val location = withTimeoutOrNull(15_000) { fix() } ?: throw LocationException(FAILED)
        // Окончательная проверка — на сервере (расстояние до объекта); здесь отсекаем очевидную подмену.
        if (verified && isMock(location)) throw LocationException(MOCKED)
        if (verified && (!location.hasAccuracy() || location.accuracy > MAX_ACCURACY_M)) throw LocationException(INACCURATE)
        return location.latitude to location.longitude
    }

    @SuppressLint("MissingPermission")
    private suspend fun fix(): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return null
        val recent = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < FRESH.toMillis() && !isMock(it) && it.hasAccuracy() && it.accuracy <= MAX_ACCURACY_M }
            .minByOrNull { it.accuracy }
        if (recent != null) return recent
        val provider = if (LocationManager.NETWORK_PROVIDER in providers) LocationManager.NETWORK_PROVIDER else providers.first()
        return suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
            } else {
                @Suppress("DEPRECATION")
                val listener = object : android.location.LocationListener {
                    override fun onLocationChanged(location: Location) {
                        manager.removeUpdates(this)
                        if (cont.isActive) cont.resume(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                cont.invokeOnCancellation { manager.removeUpdates(listener) }
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, listener, android.os.Looper.getMainLooper())
            }
        }
    }
}

/** [LocationProvider], который спрашивает разрешение системным диалогом. */
@Composable
fun rememberLocationProvider(): LocationProvider {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<CompletableDeferred<Boolean>>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        pending[0]?.complete(result.values.any { it })
        pending[0] = null
    }
    return remember(context) {
        LocationProvider(context) {
            // Повторный запрос, пока системный диалог открыт, ждёт тот же ответ, а не теряет первый.
            val deferred = pending[0] ?: CompletableDeferred<Boolean>().also {
                pending[0] = it
                launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            deferred.await()
        }
    }
}
