package com.example.ridernav

import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Paths the rider marked as closed (construction). Routes that pass within [CLEARANCE_METERS]
 * of a closed spot are treated as blocked. Spots expire after [LIFETIME_MILLIS].
 */
class ClosedPaths(initial: List<ClosedSpot> = emptyList()) {
    data class ClosedSpot(val point: Point, val expiresAt: Long)

    private var spots: List<ClosedSpot> = initial

    fun active(now: Long = System.currentTimeMillis()): List<Point> =
        spots.filter { it.expiresAt > now }.map { it.point }

    val count: Int get() = active().size

    fun add(points: List<Point>, now: Long = System.currentTimeMillis()) {
        spots = (spots.filter { it.expiresAt > now } + points.map { ClosedSpot(it, now + LIFETIME_MILLIS) })
            .takeLast(MAX_SPOTS)
    }

    fun clear() {
        spots = emptyList()
    }

    /** The first closed spot this line passes, ignoring the start where the rider is standing. */
    fun firstHit(line: List<Point>): Point? {
        val closed = active()
        if (closed.isEmpty() || line.size < 2) return null
        val start = line.first()
        return closed.firstOrNull { spot ->
            RouteGeometry.distanceMeters(spot, start) > CLEARANCE_METERS &&
                RouteGeometry.distanceToLine(spot, line) < CLEARANCE_METERS
        }
    }

    fun blocks(line: List<Point>): Boolean = firstHit(line) != null

    fun toJson(): String = JSONArray().apply {
        spots.forEach { put(JSONObject().put("lon", it.point.longitude()).put("lat", it.point.latitude())
            .put("until", it.expiresAt)) }
    }.toString()

    companion object {
        const val CLEARANCE_METERS = 12.0
        const val LIFETIME_MILLIS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_SPOTS = 80

        fun fromJson(json: String?): ClosedPaths = ClosedPaths(runCatching {
            val array = JSONArray(json ?: return ClosedPaths())
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                ClosedSpot(Point.fromLngLat(item.getDouble("lon"), item.getDouble("lat")), item.getLong("until"))
            }
        }.getOrDefault(emptyList()))
    }
}

/** Small flat-earth geometry, accurate to well under a metre over the distances used here. */
object RouteGeometry {
    private const val EARTH = 6_371_000.0

    fun distanceMeters(a: Point, b: Point): Double {
        val (x, y) = local(a, b)
        return hypot(x, y)
    }

    /** Shortest distance from [p] to the polyline [line], measured to its segments. */
    fun distanceToLine(p: Point, line: List<Point>): Double {
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            val (ax, ay) = local(p, line[i])
            val (bx, by) = local(p, line[i + 1])
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val t = if (lengthSquared == 0.0) 0.0 else (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
            best = minOf(best, hypot(ax + t * dx, ay + t * dy))
        }
        return best
    }

    /** Points every [step] metres along [line] between [from] and [to] metres ahead of [startIndex]. */
    fun pointsAhead(line: List<Point>, startIndex: Int, here: Point, from: Double, to: Double, step: Double): List<Point> {
        val result = mutableListOf<Point>()
        var travelled = 0.0
        var next = from
        var previous = here
        for (i in (startIndex + 1).coerceAtLeast(1) until line.size) {
            val point = line[i]
            val length = distanceMeters(previous, point)
            while (length > 0 && next <= travelled + length && next <= to) {
                val f = (next - travelled) / length
                result += Point.fromLngLat(previous.longitude() + (point.longitude() - previous.longitude()) * f,
                    previous.latitude() + (point.latitude() - previous.latitude()) * f)
                next += step
            }
            travelled += length
            previous = point
            if (next > to) break
        }
        return result
    }

    /** Compass bearing of [line] at the vertex nearest to [p]. */
    fun bearingNear(p: Point, line: List<Point>): Double {
        val i = line.indices.minByOrNull { distanceMeters(p, line[it]) } ?: return 0.0
        val a = line[(i - 1).coerceAtLeast(0)]
        val b = line[(i + 1).coerceAtMost(line.size - 1)]
        val (x, y) = local(a, b)
        return Math.toDegrees(atan2(x, y)).mod(360.0)
    }

    /** The point [meters] away from [p] in compass direction [bearing]. */
    fun offset(p: Point, bearing: Double, meters: Double): Point {
        val rad = Math.toRadians(bearing)
        val dLat = meters * cos(rad) / EARTH
        val dLon = meters * sin(rad) / (EARTH * cos(Math.toRadians(p.latitude())))
        return Point.fromLngLat(p.longitude() + Math.toDegrees(dLon), p.latitude() + Math.toDegrees(dLat))
    }

    /** [b] in metres east (x) and north (y) of [a]. */
    private fun local(a: Point, b: Point): Pair<Double, Double> {
        val x = Math.toRadians(b.longitude() - a.longitude()) * EARTH * cos(Math.toRadians((a.latitude() + b.latitude()) / 2))
        val y = Math.toRadians(b.latitude() - a.latitude()) * EARTH
        return x to y
    }
}
