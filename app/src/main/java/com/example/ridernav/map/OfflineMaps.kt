package com.example.ridernav.map

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mapbox.common.Cancelable
import com.mapbox.common.NetworkRestriction
import com.mapbox.common.TileRegionLoadOptions
import com.mapbox.common.TileStore
import com.mapbox.common.TilesetDescriptor
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.GlyphsRasterizationMode
import com.mapbox.maps.OfflineManager
import com.mapbox.maps.Style
import com.mapbox.maps.StylePackLoadOptions
import com.mapbox.maps.TilesetDescriptorOptions
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.ui.maps.NavigationStyles

/** The three parts of the offline download; each is its own region so one failing can't sink the rest. */
enum class OfflinePart(val label: String, val regionId: String) {
    MAP("Map", "stockholm-map"),
    ROUTING("Rerouting", "stockholm-routing")
}

sealed interface OfflineState {
    data object Checking : OfflineState
    data object NotDownloaded : OfflineState
    data class Downloading(val percent: Int, val part: OfflinePart) : OfflineState
    /** [saved] are the fully downloaded parts; [errors] explain the parts that failed this session. */
    data class Ready(val megabytes: Long, val saved: Set<OfflinePart>, val errors: Map<OfflinePart, String>) : OfflineState {
        val complete: Boolean get() = saved.size == OfflinePart.entries.size
    }
}

/**
 * Keeps greater Stockholm on the phone: both map styles and the routing data for rerouting,
 * so the map and rerouting keep working without signal. (Offline address search is a
 * Mapbox feature that must be enabled on the account, so it isn't downloaded.)
 */
class OfflineMaps(private val navigation: MapboxNavigation, private val onState: (OfflineState) -> Unit) {
    private val tileStore = TileStore.create()
    private val offlineManager = OfflineManager()
    private val handler = Handler(Looper.getMainLooper())
    private var task: Cancelable? = null
    private val errors = mutableMapOf<OfflinePart, String>()

    private fun post(state: OfflineState) = handler.post { onState(state) }

    fun refresh() {
        if (task != null) return
        tileStore.getAllTileRegions { expected ->
            val regions = expected.value.orEmpty()
            val parts = OfflinePart.entries.mapNotNull { part -> regions.firstOrNull { it.id == part.regionId }?.let { part to it } }
            if (parts.isEmpty() && regions.none { it.id == LEGACY_REGION }) {
                post(OfflineState.NotDownloaded)
                return@getAllTileRegions
            }
            val saved = parts.filter { (_, region) -> region.completedResourceCount >= region.requiredResourceCount }
                .map { it.first }.toSet()
            val bytes = regions.filter { region -> region.id == LEGACY_REGION || OfflinePart.entries.any { it.regionId == region.id } }
                .sumOf { it.completedResourceSize }
            post(OfflineState.Ready(bytes / 1_000_000, saved, errors.toMap()))
        }
    }

    /** Downloads the parts one after another, carrying on past a failed part. */
    fun download() {
        if (task != null) return
        errors.clear()
        tileStore.removeTileRegion(OLD_SEARCH_REGION)
        val styleOptions = StylePackLoadOptions.Builder()
            .glyphsRasterizationMode(GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY)
            .acceptExpired(false)
            .build()
        STYLES.forEach { style -> offlineManager.loadStylePack(style, styleOptions) { } }
        loadPart(0)
    }

    private fun descriptorsFor(part: OfflinePart): List<TilesetDescriptor> = when (part) {
        OfflinePart.MAP -> STYLES.map { style ->
            offlineManager.createTilesetDescriptor(TilesetDescriptorOptions.Builder()
                .styleURI(style)
                .minZoom(0.toByte())
                .maxZoom(16.toByte())
                .build())
        }
        OfflinePart.ROUTING -> listOf(navigation.tilesetDescriptorFactory.getLatest())
    }

    private fun loadPart(index: Int) {
        val part = OfflinePart.entries.getOrNull(index)
        if (part == null) {
            task = null
            // The old all-in-one download is replaced once the new map part is in place.
            if (OfflinePart.MAP !in errors) tileStore.removeTileRegion(LEGACY_REGION)
            refresh()
            return
        }
        post(OfflineState.Downloading(0, part))
        val options = TileRegionLoadOptions.Builder()
            .geometry(AREA)
            .descriptors(descriptorsFor(part))
            .acceptExpired(true)
            // Large download: wait for Wi-Fi rather than using mobile data.
            .networkRestriction(NetworkRestriction.DISALLOW_EXPENSIVE)
            .build()
        task = tileStore.loadTileRegion(part.regionId, options, { progress ->
            val required = progress.requiredResourceCount.coerceAtLeast(1)
            post(OfflineState.Downloading((progress.completedResourceCount * 100 / required).toInt(), part))
        }) { expected ->
            handler.post {
                expected.error?.let { error ->
                    // Keep Mapbox's own reason, so the screen can say exactly what went wrong.
                    errors[part] = "${error.type.name.lowercase().replace('_', ' ')}: ${error.message}"
                    Log.w(TAG, "${part.label} download failed: ${error.type} ${error.message}")
                }
                expected.value?.let { region ->
                    Log.i(TAG, "${part.label} done: ${region.completedResourceCount}/${region.requiredResourceCount} " +
                        "resources, ${region.completedResourceSize / 1_000_000} MB")
                }
                if (task != null) loadPart(index + 1)
            }
        }
    }

    fun cancel() {
        task?.cancel()
        task = null
        refresh()
    }

    fun remove() {
        cancel()
        (OfflinePart.entries.map { it.regionId } + LEGACY_REGION + OLD_SEARCH_REGION)
            .forEach { tileStore.removeTileRegion(it) }
        STYLES.forEach { offlineManager.removeStylePack(it) }
        errors.clear()
        post(OfflineState.NotDownloaded)
    }

    companion object {
        private const val TAG = "RiderNavOffline"
        /** The single download used before the parts were split. */
        private const val LEGACY_REGION = "stockholm"
        /** Search data could not be downloaded without Mapbox enabling it; any partial copy is removed. */
        private const val OLD_SEARCH_REGION = "stockholm-search"
        val STYLES = listOf(Style.MAPBOX_STREETS, NavigationStyles.NAVIGATION_NIGHT_STYLE)
        /** Greater Stockholm: Kista and Täby in the north to Huddinge and Nacka in the south-east. */
        private val AREA: Polygon = Polygon.fromLngLats(listOf(listOf(
            Point.fromLngLat(17.75, 59.22),
            Point.fromLngLat(18.25, 59.22),
            Point.fromLngLat(18.25, 59.45),
            Point.fromLngLat(17.75, 59.45),
            Point.fromLngLat(17.75, 59.22)
        )))
    }
}
