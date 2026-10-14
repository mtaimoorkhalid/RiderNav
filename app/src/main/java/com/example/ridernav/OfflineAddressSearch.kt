package com.example.ridernav

import com.mapbox.common.TileStore
import com.mapbox.geojson.Point
import com.mapbox.search.offline.OfflineResponseInfo
import com.mapbox.search.offline.OfflineReverseGeoOptions
import com.mapbox.search.offline.OfflineSearchCallback
import com.mapbox.search.offline.OfflineSearchEngine
import com.mapbox.search.offline.OfflineSearchEngineSettings
import com.mapbox.search.offline.OfflineSearchOptions
import com.mapbox.search.offline.OfflineSearchResult
import com.mapbox.search.offline.OfflineSearchResultType
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Address search on the phone, using the search data saved with the offline Stockholm map. */
class OfflineAddressSearch {
    private val engine by lazy { OfflineSearchEngine.create(OfflineSearchEngineSettings(TileStore.create())) }
    @Volatile private var ready = false

    suspend fun search(query: String, near: Point?): List<RiderAddress> {
        awaitReady()
        val options = OfflineSearchOptions.Builder().limit(8).apply { near?.let { proximity(it) } }.build()
        val results = run { callback -> engine.search(query, options, callback) }
        // Prefer exact addresses; fall back to whole streets when no house number matched.
        val addresses = results.filter { it.type == OfflineSearchResultType.ADDRESS }
        return (addresses.ifEmpty { results.filter { it.type == OfflineSearchResultType.STREET } })
            .mapNotNull { it.toAddress() }.distinctBy { it.fullAddress }.take(6)
    }

    suspend fun reverse(point: Point): RiderAddress? {
        awaitReady()
        return run { callback -> engine.reverseGeocoding(OfflineReverseGeoOptions(point), callback) }
            .firstOrNull { it.type == OfflineSearchResultType.ADDRESS }?.toAddress()
    }

    private suspend fun awaitReady() {
        if (ready) return
        withTimeoutOrNull(5000) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val callback = object : OfflineSearchEngine.EngineReadyCallback {
                    override fun onEngineReady() {
                        ready = true
                        engine.removeEngineReadyCallback(this)
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                engine.addEngineReadyCallback(callback)
                continuation.invokeOnCancellation { engine.removeEngineReadyCallback(callback) }
            }
        } ?: throw IllegalStateException("Offline search isn't ready. Download the offline map with internet first.")
    }

    private suspend fun run(start: (OfflineSearchCallback) -> com.mapbox.search.common.AsyncOperationTask) =
        suspendCancellableCoroutine<List<OfflineSearchResult>> { continuation ->
            val task = start(object : OfflineSearchCallback {
                override fun onResults(results: List<OfflineSearchResult>, responseInfo: OfflineResponseInfo) {
                    if (continuation.isActive) continuation.resume(results)
                }
                override fun onError(e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            })
            continuation.invokeOnCancellation { task.cancel() }
        }

    private fun OfflineSearchResult.toAddress(): RiderAddress? {
        val street = address?.street?.takeIf { it.isNotBlank() }
        val number = address?.houseNumber?.takeIf { it.isNotBlank() }
        val streetAddress = when {
            street != null && number != null -> "$street $number"
            street != null -> street
            else -> name.takeIf { it.isNotBlank() } ?: return null
        }
        val locality = listOfNotNull(address?.postcode, address?.place ?: address?.locality)
            .filter { it.isNotBlank() }.joinToString(" ")
        val full = listOf(streetAddress, locality).filter { it.isNotBlank() }.joinToString(", ")
        val entrance = routablePoints?.firstOrNull()?.point ?: coordinate
        return RiderAddress(streetAddress, locality, full, entrance, coordinate)
    }
}
