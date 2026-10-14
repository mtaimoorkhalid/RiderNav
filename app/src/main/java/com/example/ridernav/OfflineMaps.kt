package com.example.ridernav

import android.os.Handler
import android.os.Looper
import com.mapbox.common.Cancelable
import com.mapbox.common.NetworkRestriction
import com.mapbox.common.TileRegionLoadOptions
import com.mapbox.common.TileStore
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.GlyphsRasterizationMode
import com.mapbox.maps.OfflineManager
import com.mapbox.maps.Style
import com.mapbox.maps.StylePackLoadOptions
import com.mapbox.maps.TilesetDescriptorOptions
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.ui.maps.NavigationStyles
import com.mapbox.search.offline.OfflineSearchEngine
import com.mapbox.bindgen.Value

sealed interface OfflineState {
    data object Checking : OfflineState
    data object NotDownloaded : OfflineState
    data class Downloading(val percent: Int) : OfflineState
    data class Ready(val megabytes: Long, val complete: Boolean, val searchIncluded: Boolean) : OfflineState
    data class Failed(val message: String) : OfflineState
}

/**
 * Keeps greater Stockholm on the phone: both map styles, the extra street details RiderNav
 * draws, and the routing data, so maps and rerouting keep working without signal.
 * Address search still needs the internet.
 */
class OfflineMaps(private val navigation: MapboxNavigation, private val onState: (OfflineState) -> Unit) {
    private val tileStore = TileStore.create()
    private val offlineManager = OfflineManager()
    private val handler = Handler(Looper.getMainLooper())
    private var task: Cancelable? = null

    private fun post(state: OfflineState) = handler.post { onState(state) }

    fun refresh() {
        if (task != null) return
        tileStore.getAllTileRegions { expected ->
            val region = expected.value?.firstOrNull { it.id == REGION_ID }
            if (region == null) {
                post(OfflineState.NotDownloaded)
                return@getAllTileRegions
            }
            // Downloads made before offline search existed have no search marker.
            tileStore.getTileRegionMetadata(REGION_ID) { metadata ->
                val withSearch = metadata.value?.contents?.toString()?.contains(SEARCH_MARKER) == true
                post(OfflineState.Ready(region.completedResourceSize / 1_000_000,
                    region.completedResourceCount >= region.requiredResourceCount, withSearch))
            }
        }
    }

    fun download() {
        if (task != null) return
        post(OfflineState.Downloading(0))
        val styleOptions = StylePackLoadOptions.Builder()
            .glyphsRasterizationMode(GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY)
            .acceptExpired(false)
            .build()
        STYLES.forEach { style -> offlineManager.loadStylePack(style, styleOptions) { } }
        val descriptors = STYLES.map { style ->
            offlineManager.createTilesetDescriptor(TilesetDescriptorOptions.Builder()
                .styleURI(style)
                .minZoom(0.toByte())
                .maxZoom(16.toByte())
                .tilesets(listOf(STREET_DETAILS))
                .build())
        } + navigation.tilesetDescriptorFactory.getLatest() + OfflineSearchEngine.createTilesetDescriptor()
        val options = TileRegionLoadOptions.Builder()
            .geometry(AREA)
            .descriptors(descriptors)
            .acceptExpired(true)
            .metadata(Value.valueOf(SEARCH_MARKER))
            // Large download: wait for Wi-Fi rather than using mobile data.
            .networkRestriction(NetworkRestriction.DISALLOW_EXPENSIVE)
            .build()
        task = tileStore.loadTileRegion(REGION_ID, options, { progress ->
            val required = progress.requiredResourceCount.coerceAtLeast(1)
            post(OfflineState.Downloading((progress.completedResourceCount * 100 / required).toInt()))
        }) { expected ->
            handler.post {
                task = null
                val region = expected.value
                if (region != null) onState(OfflineState.Ready(region.completedResourceSize / 1_000_000, true, true))
                else onState(OfflineState.Failed(expected.error?.message ?: "Download failed."))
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
        tileStore.removeTileRegion(REGION_ID)
        STYLES.forEach { offlineManager.removeStylePack(it) }
        post(OfflineState.NotDownloaded)
    }

    companion object {
        private const val REGION_ID = "stockholm"
        private const val SEARCH_MARKER = "with-search"
        const val STREET_DETAILS = "mapbox://mapbox.mapbox-streets-v8"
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
