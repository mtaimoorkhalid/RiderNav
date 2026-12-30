package com.example.ridernav.navigation

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.ridernav.recording.AppLog
import com.example.ridernav.recording.json
import com.mapbox.geojson.Point
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Roads and cycle tracks from Mapbox's street map tiles (the same data the map draws), kept on
 * disk for two weeks so most rides need no download and it works offline in familiar areas.
 */
class CycleTrackMap(private val token: String, context: Context) {
    private val dir = File(context.cacheDir, "road-tiles").apply { mkdirs() }
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val memory = object : LinkedHashMap<String, List<MapWay>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MapWay>>?) = size > 60
    }
    private val downloads = Semaphore(6)
    /** Told about every tile file used, e.g. to archive it with the ride data. */
    var onTileUsed: ((name: String, file: File) -> Unit)? = null

    private fun online(): Boolean = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    /** Every road and path near [line], or null if the tiles aren't available (or it's too long). */
    suspend fun waysAlong(line: List<Point>): List<MapWay>? = withContext(Dispatchers.IO) {
        val (points, _) = RouteLoops.sample(line, 50.0)
        val tiles = points.map { VectorTiles.tileOf(it, ZOOM) }.toSet()
        if (tiles.isEmpty() || tiles.size > MAX_TILES) return@withContext null
        val online = online()
        val loaded = coroutineScope {
            tiles.map { (x, y) -> async { downloads.withPermit { tile(x, y, online) } } }.awaitAll()
        }
        if (loaded.any { it == null }) null else loaded.flatMap { it!! }
    }

    private fun tile(x: Int, y: Int, online: Boolean): List<MapWay>? {
        val name = "${ZOOM}_${x}_$y"
        val file = File(dir, "$name.pbf")
        synchronized(memory) { memory[name] }?.let { onTileUsed?.invoke(name, file); return it }
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < MAX_AGE_MILLIS
        val bytes = (if (fresh) null else if (online) runCatching { download(x, y) }.getOrNull() else null)
            ?.also { runCatching { file.writeBytes(it) } }
            ?: runCatching { file.readBytes() }.getOrNull()
            ?: return null
        val ways = runCatching { VectorTiles.roadWays(bytes, ZOOM, x, y) }.getOrNull() ?: return null
        synchronized(memory) { memory[name] = ways }
        onTileUsed?.invoke(name, file)
        return ways
    }

    private fun download(x: Int, y: Int): ByteArray {
        val connection = URL("https://api.mapbox.com/v4/mapbox.mapbox-streets-v8/$ZOOM/$x/$y.vector.pbf" +
            "?access_token=$token").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 8000
            if (connection.responseCode !in 200..299) {
                AppLog.error("tile_failed", org.json.JSONObject().put("tile", "$ZOOM/$x/$y").put("code", connection.responseCode),
                    withSystemLog = false)
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val raw = connection.inputStream.use { it.readBytes() }
            // Tiles may arrive still gzipped; unpack them so the cached copy is plain.
            return if (raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte())
                GZIPInputStream(raw.inputStream()).use { it.readBytes() } else raw
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val ZOOM = 15
        const val MAX_TILES = 40
        const val MAX_AGE_MILLIS = 14L * 24 * 60 * 60 * 1000
    }
}
