package com.example.ridernav

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sinh
import kotlin.math.tan

/** A road or path from the map: [cycleway] for separate cycle tracks, [oneway] in drawing order. */
data class MapWay(val points: List<Point>, val cycleway: Boolean, val oneway: Boolean)

/**
 * A stretch where the route rides a road while a cycle track runs right beside it the same way.
 * [trackPoint] is a point on that track and [bearing] the direction to ride it. [atEnd] means the
 * road part runs on to the destination, so the ride should end on the track instead.
 */
data class TrackStretch(val startAlong: Double, val endAlong: Double, val trackPoint: Point,
                        val bearing: Double, val atEnd: Boolean)

object TrackPreference {
    private enum class Spot { TRACK, BESIDE, OTHER }

    /**
     * Where [line] rides a road (or footpath) with a cycle track within [reach] metres going the
     * same way, for at least [minLength] metres. A one-way track the other way doesn't count.
     */
    fun stretches(line: List<Point>, ways: List<MapWay>, step: Double = 10.0, reach: Double = 20.0,
                  minLength: Double = 40.0, endSlack: Double = 30.0): List<TrackStretch> {
        val (points, along) = RouteLoops.sample(line, step)
        if (points.size < 3 || ways.isEmpty()) return emptyList()
        val total = along.last()
        val projection = Flat(points.first())
        val grid = SegmentGrid(projection, ways, cell = reach + 5.0)

        // Per route point: on a track, beside one, or neither, plus the track spot to aim for.
        val spots = ArrayList<Spot>(points.size)
        val aims = ArrayList<Pair<Point, Double>?>(points.size)
        for (i in points.indices) {
            val heading = projection.bearing(points[maxOf(0, i - 1)], points[minOf(points.size - 1, i + 1)])
            val (x, y) = projection.xy(points[i])
            var onWay = Double.MAX_VALUE
            var anyTrack = Double.MAX_VALUE
            var bestTrack = Double.MAX_VALUE
            var aim: Pair<Point, Double>? = null
            for (segment in grid.near(x, y)) {
                val (d, cx, cy) = segment.closest(x, y)
                if (!segment.cycleway) {
                    onWay = minOf(onWay, d)
                    continue
                }
                anyTrack = minOf(anyTrack, d)
                val turn = angleBetween(segment.bearing, heading)
                val sameWay = turn <= 35.0
                val backwards = !segment.oneway && turn >= 145.0
                if ((sameWay || backwards) && d < bestTrack) {
                    bestTrack = d
                    aim = projection.point(cx, cy) to if (backwards) (segment.bearing + 180.0).mod(360.0) else segment.bearing
                }
            }
            spots += when {
                anyTrack <= 1.5 || anyTrack <= onWay -> Spot.TRACK
                onWay <= 3.0 && bestTrack in 2.0..reach && onWay + 1.0 < bestTrack -> Spot.BESIDE
                else -> Spot.OTHER
            }
            aims += aim
        }

        // Join beside-points into stretches, bridging gaps of up to two points (e.g. a junction).
        val result = mutableListOf<TrackStretch>()
        var i = 0
        while (i < spots.size) {
            if (spots[i] != Spot.BESIDE) { i++; continue }
            val members = mutableListOf(i)
            var j = i + 1
            var gap = 0
            while (j < spots.size && spots[j] != Spot.TRACK && gap <= 2) {
                if (spots[j] == Spot.BESIDE) { members += j; gap = 0 } else gap++
                j++
            }
            val first = members.first()
            val last = members.last()
            if (along[last] - along[first] >= minLength) {
                val atEnd = total - along[last] <= endSlack
                val pick = if (atEnd) last else members[members.size / 2]
                aims[pick]?.let { (point, bearing) ->
                    result += TrackStretch(along[first], along[last], point, bearing, atEnd)
                }
            }
            i = last + 1
        }
        return result
    }

    /**
     * True when every forced point of a route is one RiderNav added for a cycle track. After the
     * rider leaves such a route, those points would pull every reroute back to them.
     */
    fun onlyTrackPoints(vias: List<Point>, trackPoints: Collection<Point>, within: Double = 3.0): Boolean =
        vias.isNotEmpty() && vias.all { via -> trackPoints.any { RouteGeometry.distanceMeters(via, it) <= within } }

    private fun angleBetween(a: Double, b: Double): Double = kotlin.math.abs(((a - b) + 540.0).mod(360.0) - 180.0)

    /** Flat metres around [origin]; plenty accurate over a city. */
    private class Flat(origin: Point) {
        private val lat0 = origin.latitude()
        private val lon0 = origin.longitude()
        private val kx = 111_320.0 * cos(Math.toRadians(lat0))
        private val ky = 110_540.0
        fun xy(p: Point): Pair<Double, Double> = (p.longitude() - lon0) * kx to (p.latitude() - lat0) * ky
        fun point(x: Double, y: Double): Point = Point.fromLngLat(lon0 + x / kx, lat0 + y / ky)
        fun bearing(a: Point, b: Point): Double {
            val (ax, ay) = xy(a)
            val (bx, by) = xy(b)
            return Math.toDegrees(atan2(bx - ax, by - ay)).mod(360.0)
        }
    }

    private class Segment(val ax: Double, val ay: Double, val bx: Double, val by: Double,
                          val cycleway: Boolean, val oneway: Boolean) {
        val bearing = Math.toDegrees(atan2(bx - ax, by - ay)).mod(360.0)
        fun closest(x: Double, y: Double): Triple<Double, Double, Double> {
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val t = if (lengthSquared == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / lengthSquared).coerceIn(0.0, 1.0)
            val cx = ax + t * dx
            val cy = ay + t * dy
            return Triple(hypot(x - cx, y - cy), cx, cy)
        }
    }

    /** Segments bucketed by grid cell, so each route point only checks the ones nearby. */
    private class SegmentGrid(projection: Flat, ways: List<MapWay>, private val cell: Double) {
        private val cells = HashMap<Long, MutableList<Segment>>()
        init {
            for (way in ways) for (k in 1 until way.points.size) {
                val (ax, ay) = projection.xy(way.points[k - 1])
                val (bx, by) = projection.xy(way.points[k])
                val segment = Segment(ax, ay, bx, by, way.cycleway, way.oneway)
                for (cx in index(minOf(ax, bx))..index(maxOf(ax, bx)))
                    for (cy in index(minOf(ay, by))..index(maxOf(ay, by)))
                        cells.getOrPut(key(cx, cy)) { mutableListOf() } += segment
            }
        }
        private fun index(v: Double) = floor(v / cell).toInt()
        private fun key(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)
        fun near(x: Double, y: Double): Set<Segment> {
            val found = LinkedHashSet<Segment>()
            val cx = index(x)
            val cy = index(y)
            for (dx in -1..1) for (dy in -1..1) cells[key(cx + dx, cy + dy)]?.let { found += it }
            return found
        }
    }
}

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

/** Just enough of the Mapbox Vector Tile format to read the lines in a tile's "road" layer. */
object VectorTiles {
    private val skipped = setOf("major_rail", "minor_rail", "service_rail", "aerialway", "ferry", "golf")

    fun tileOf(p: Point, z: Int): Pair<Int, Int> {
        val n = 1 shl z
        val x = floor((p.longitude() + 180.0) / 360.0 * n).toInt()
        val y = floor((1.0 - asinh(tan(Math.toRadians(p.latitude()))) / PI) / 2.0 * n).toInt()
        return x to y
    }

    fun roadWays(data: ByteArray, z: Int, x: Int, y: Int): List<MapWay> {
        val ways = mutableListOf<MapWay>()
        val tile = Pbf(data, 0, data.size)
        while (tile.next()) {
            if (tile.field == 3 && tile.wire == 2) readLayer(tile.message(), z, x, y, ways) else tile.skip()
        }
        return ways
    }

    private fun readLayer(layer: Pbf, z: Int, x: Int, y: Int, out: MutableList<MapWay>) {
        var name = ""
        var extent = 4096
        val keys = mutableListOf<String>()
        val values = mutableListOf<String?>()
        val features = mutableListOf<Pbf>()
        while (layer.next()) {
            when {
                layer.field == 1 && layer.wire == 2 -> name = layer.string()
                layer.field == 2 && layer.wire == 2 -> features += layer.message()
                layer.field == 3 && layer.wire == 2 -> keys += layer.string()
                layer.field == 4 && layer.wire == 2 -> {
                    val value = layer.message()
                    var text: String? = null
                    while (value.next()) if (value.field == 1 && value.wire == 2) text = value.string() else value.skip()
                    values += text
                }
                layer.field == 5 && layer.wire == 0 -> extent = layer.varint().toInt()
                else -> layer.skip()
            }
        }
        if (name != "road") return
        val n = (1 shl z).toDouble()
        for (feature in features) {
            var tags = IntArray(0)
            var type = 0
            var geometry = IntArray(0)
            while (feature.next()) {
                when {
                    feature.field == 2 && feature.wire == 2 -> tags = feature.packed()
                    feature.field == 3 && feature.wire == 0 -> type = feature.varint().toInt()
                    feature.field == 4 && feature.wire == 2 -> geometry = feature.packed()
                    else -> feature.skip()
                }
            }
            if (type != 2) continue
            val props = HashMap<String, String?>()
            for (t in 0 until tags.size - 1 step 2) {
                val key = keys.getOrNull(tags[t]) ?: continue
                props[key] = values.getOrNull(tags[t + 1])
            }
            if (props["class"] in skipped) continue
            val cycleway = props["type"] == "cycleway"
            val oneway = props["oneway"] == "true"
            // Commands: MoveTo starts a line, LineTo extends it; coordinates are zigzag deltas.
            var i = 0
            var cx = 0
            var cy = 0
            var current: MutableList<Point>? = null
            while (i < geometry.size) {
                val command = geometry[i] and 7
                val count = geometry[i] ushr 3
                i++
                if (command != 1 && command != 2) continue
                repeat(count) {
                    if (i + 1 >= geometry.size) return@repeat
                    cx += zigzag(geometry[i])
                    cy += zigzag(geometry[i + 1])
                    i += 2
                    val px = (x + cx.toDouble() / extent) / n
                    val py = (y + cy.toDouble() / extent) / n
                    val point = Point.fromLngLat(px * 360.0 - 180.0, Math.toDegrees(atan(sinh(PI * (1 - 2 * py)))))
                    if (command == 1) {
                        current?.takeIf { it.size > 1 }?.let { out += MapWay(it, cycleway, oneway) }
                        current = mutableListOf(point)
                    } else current?.add(point)
                }
            }
            current?.takeIf { it.size > 1 }?.let { out += MapWay(it, cycleway, oneway) }
        }
    }

    private fun zigzag(v: Int): Int = (v ushr 1) xor -(v and 1)

    /** A minimal protobuf reader over part of a byte array. */
    private class Pbf(private val buf: ByteArray, private var pos: Int, private val end: Int) {
        var field = 0
            private set
        var wire = 0
            private set

        fun next(): Boolean {
            if (pos >= end) return false
            val key = varint()
            field = (key ushr 3).toInt()
            wire = (key and 7).toInt()
            return true
        }

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = buf[pos++].toInt() and 0xff
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b < 0x80) return result
                shift += 7
            }
        }

        fun message(): Pbf {
            val length = varint().toInt()
            val sub = Pbf(buf, pos, pos + length)
            pos += length
            return sub
        }

        fun string(): String {
            val length = varint().toInt()
            val text = String(buf, pos, length, Charsets.UTF_8)
            pos += length
            return text
        }

        fun packed(): IntArray {
            val length = varint().toInt()
            val stop = pos + length
            val out = ArrayList<Int>()
            while (pos < stop) out += varint().toInt()
            return out.toIntArray()
        }

        fun skip() {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> pos += varint().toInt()
                5 -> pos += 4
                else -> throw IllegalStateException("Unsupported protobuf wire type $wire")
            }
        }
    }
}
