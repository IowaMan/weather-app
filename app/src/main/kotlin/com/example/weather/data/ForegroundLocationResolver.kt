package com.example.weather.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class LocationTimeoutException : Exception("Couldn’t get a location in time. Search for a city or ZIP code instead.")

/** One-shot location request. Call only after explicit user action while the app is foreground. */
class ForegroundLocationResolver(context: Context) {
    private val appContext = context.applicationContext
    private val manager = ContextCompat.getSystemService(appContext, LocationManager::class.java)

    suspend fun resolve(): GeoLocation {
        val result = withTimeoutOrNull(ForegroundLocationPolicy.MAX_LOCATION_WAIT_MILLIS) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val coarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (!fine && !coarse) {
                        continuation.resumeWith(Result.failure(SecurityException("Location permission was not granted.")))
                        return@suspendCancellableCoroutine
                    }
                    val locationManager = manager
                    if (locationManager == null) {
                        continuation.resumeWith(Result.failure(IllegalStateException("Location is unavailable. You can search for a city or ZIP code instead.")))
                        return@suspendCancellableCoroutine
                    }

                    // Registration and removal share this lock: cancellation from the timeout thread
                    // cannot remove a partial registration and then allow a later provider to leak.
                    val registrationLock = Any()
                    var cleaned = false
                    val listenerRef = arrayOfNulls<LocationListener>(1)
                    fun cleanup() = synchronized(registrationLock) {
                        if (!cleaned) {
                            cleaned = true
                            runCatching { listenerRef[0]?.let(locationManager::removeUpdates) }
                        }
                    }
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (!continuation.isActive) { cleanup(); return }
                            if (!location.hasAccuracy() || location.elapsedRealtimeNanos <= 0L) return
                            val ageNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
                            if (ageNanos < 0L) return // reject future/invalid monotonic timestamps
                            val ageMillis = ageNanos / 1_000_000L
                            if (!ForegroundLocationPolicy.isReasonable(location.latitude, location.longitude, location.accuracy, ageMillis)) return
                            cleanup()
                            if (continuation.isActive) continuation.resume(GeoLocation(location.latitude, location.longitude, "Current location"))
                        }
                        @Deprecated("Deprecated by Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                        override fun onProviderEnabled(provider: String) = Unit
                        override fun onProviderDisabled(provider: String) = Unit
                    }
                    listenerRef[0] = listener
                    continuation.invokeOnCancellation { cleanup() }

                    val providers = try {
                        locationManager.getProviders(true).filter {
                            it == LocationManager.NETWORK_PROVIDER || (fine && it == LocationManager.GPS_PROVIDER)
                        }
                    } catch (error: Exception) {
                        continuation.resumeWith(Result.failure(error))
                        return@suspendCancellableCoroutine
                    }
                    if (providers.isEmpty()) {
                        continuation.resumeWith(Result.failure(IllegalStateException("Location is unavailable. You can search for a city or ZIP code instead.")))
                        return@suspendCancellableCoroutine
                    }

                    try {
                        synchronized(registrationLock) {
                            if (!continuation.isActive) return@synchronized
                            providers.forEach { provider ->
                                locationManager.requestLocationUpdates(provider, 1000L, 0f, listener, android.os.Looper.getMainLooper())
                            }
                        }
                        // If cancellation raced registration, invokeOnCancellation runs immediately
                        // and removes every provider now that registration is complete.
                        if (!continuation.isActive) cleanup()
                    } catch (error: Exception) {
                        cleanup()
                        if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                    }
                }
            }
        }
        return result ?: throw LocationTimeoutException()
    }
}
