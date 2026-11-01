package ru.nasmenu.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class Fix(val lat: Double, val lon: Double, val accuracyM: Float, val isMock: Boolean)

sealed interface LocationResult {
    data class Success(val fix: Fix) : LocationResult
    data object NoPermission : LocationResult
    data object Disabled : LocationResult
    data object Timeout : LocationResult
}

/** Источник текущей геопозиции. Отдельный интерфейс — чтобы подменять в тестах. */
fun interface LocationSource {
    suspend fun current(): LocationResult
}

/**
 * Свежая геопозиция через системный LocationManager — без сервисов Google, поэтому работает
 * и на телефонах без них. Принимаем только фиксы не старше минуты.
 */
class AndroidLocationSource(private val context: Context) : LocationSource {
    private val manager get() = context.getSystemService(LocationManager::class.java)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // разрешение проверяется в hasPermission()
    override suspend fun current(): LocationResult {
        if (!hasPermission()) return LocationResult.NoPermission
        val lm = manager ?: return LocationResult.Disabled
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
            runCatching { lm.isProviderEnabled(it) }.getOrDefault(false)
        }
        if (providers.isEmpty()) return LocationResult.Disabled
        providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { ageMs(it) < 60_000 && it.accuracy <= 100f }
            .minByOrNull { it.accuracy }
            ?.let { return LocationResult.Success(it.toFix()) }
        val fix = withTimeoutOrNull(25_000) { request(lm, providers.first()) }
        return fix?.let { LocationResult.Success(it.toFix()) } ?: LocationResult.Timeout
    }

    @SuppressLint("MissingPermission")
    private suspend fun request(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                lm.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { cont.resume(it) }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        lm.removeUpdates(this)
                        if (cont.isActive) cont.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                cont.invokeOnCancellation { lm.removeUpdates(listener) }
                lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            }
        }

    private fun ageMs(location: Location) =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    private fun Location.toFix(): Fix {
        val mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider
        return Fix(latitude, longitude, accuracy, mock)
    }
}
