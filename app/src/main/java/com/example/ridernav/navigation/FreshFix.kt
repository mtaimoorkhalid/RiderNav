package com.example.ridernav.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A fresh position for planning a route. Between orders the app sits in the background
 * and its last known position can be where the previous drop-off was, kilometres away; so before
 * planning from GPS it asks the phone for a fix no older than a few seconds.
 */
class FreshFix(context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    /** A fix at most [maxAgeMillis] old with accuracy within [goodMeters]; waits up to [timeoutMillis]. */
    @SuppressLint("MissingPermission")
    suspend fun get(maxAgeMillis: Long = 5_000, timeoutMillis: Long = 5_000, goodMeters: Float = 30f): Location? {
        val manager = manager ?: return null
        val recent = runCatching {
            manager.allProviders.mapNotNull { manager.getLastKnownLocation(it) }
        }.getOrDefault(emptyList()).filter { ageMillis(it) <= maxAgeMillis && it.hasAccuracy() && it.accuracy <= goodMeters }
        recent.minByOrNull { it.accuracy }?.let { return it }
        var best: Location? = null
        var listener: LocationListener? = null
        val good = try {
            withTimeoutOrNull(timeoutMillis) {
                suspendCancellableCoroutine { continuation ->
                    val updates = LocationListener { fix ->
                        if (best == null || (fix.hasAccuracy() && fix.accuracy < (best?.accuracy ?: Float.MAX_VALUE))) best = fix
                        if (fix.hasAccuracy() && fix.accuracy <= goodMeters && continuation.isActive) continuation.resume(fix)
                    }
                    listener = updates
                    listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                        .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
                        .forEach { provider ->
                            runCatching { manager.requestLocationUpdates(provider, 500L, 0f, updates, Looper.getMainLooper()) }
                        }
                }
            }
        } finally {
            listener?.let { runCatching { manager.removeUpdates(it) } }
        }
        return good ?: best?.takeIf { it.hasAccuracy() && it.accuracy <= 100f }
    }

    private fun ageMillis(fix: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000
}
