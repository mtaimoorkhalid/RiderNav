package com.example.ridernav.navigation

import com.example.ridernav.recording.json
import com.mapbox.geojson.Point
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/**
 * Paths the rider marked as closed (construction). Each tap on "Path closed ahead" is one
 * [Closure]: a short stretch of points. Routes passing within [CLEARANCE_METERS] of a closed
 * point are treated as blocked. Closures expire at the end of the day, can be reopened by
 * hand, and reopen themselves when the rider actually rides through them.
 * Construction changes daily, so a closure only lasts until midnight of the day it was marked.
 */
class ClosedPaths(initial: List<Closure> = emptyList()) {
    data class Closure(
        val id: Long,
        val points: List<Point>,
        val label: String,
        val createdAt: Long,
        val expiresAt: Long
    )

    private var closures: List<Closure> = initial
    /** Points of each closure the rider has passed on this run of the app. */
    private val passed = mutableMapOf<Long, MutableSet<Int>>()

    fun list(now: Long = System.currentTimeMillis()): List<Closure> = closures.filter { it.expiresAt > now }

    fun active(now: Long = System.currentTimeMillis()): List<Point> = list(now).flatMap { it.points }

    val count: Int get() = list().size

    fun add(points: List<Point>, label: String, now: Long = System.currentTimeMillis()): Closure {
        val id = maxOf(now, (closures.maxOfOrNull { it.id } ?: 0L) + 1)
        val closure = Closure(id, points, label, now, endOfDay(now))
        closures = (list(now) + closure).takeLast(MAX_CLOSURES)
        return closure
    }

    fun remove(id: Long) {
        closures = closures.filter { it.id != id }
        passed.remove(id)
    }

    fun clear() {
        closures = emptyList()
        passed.clear()
    }

    /**
     * Records the rider's position. A closure whose points the rider has mostly passed close by
     * is evidently open again, so it is removed and returned.
     */
    fun noteRiderAt(here: Point, now: Long = System.currentTimeMillis()): List<Closure> {
        val reopened = list(now).filter { closure ->
            val seen = passed.getOrPut(closure.id) { mutableSetOf() }
            closure.points.forEachIndexed { i, point ->
                if (RouteGeometry.distanceMeters(here, point) < RIDDEN_METERS) seen += i
            }
            seen.size >= closure.points.size * 0.7
        }
        reopened.forEach { remove(it.id) }
        return reopened
    }

    /** The first closed spot this line passes, ignoring spots right where the rider is standing. */
    fun firstHit(line: List<Point>): Point? {
        val closed = active()
        if (closed.isEmpty() || line.size < 2) return null
        val start = line.first()
        return closed.firstOrNull { spot ->
            RouteGeometry.distanceMeters(spot, start) > START_IGNORE_METERS &&
                RouteGeometry.distanceToLine(spot, line) < CLEARANCE_METERS
        }
    }

    fun blocks(line: List<Point>): Boolean = firstHit(line) != null

    fun toJson(): String = JSONArray().apply {
        closures.forEach { closure ->
            put(JSONObject()
                .put("id", closure.id)
                .put("label", closure.label)
                .put("created", closure.createdAt)
                .put("until", closure.expiresAt)
                .put("points", JSONArray().apply {
                    closure.points.forEach { put(JSONArray().put(it.longitude()).put(it.latitude())) }
                }))
        }
    }.toString()

    companion object {
        const val CLEARANCE_METERS = 12.0
        /** Closed spots this close to where the rider is don't count: riding away from them is fine. */
        const val START_IGNORE_METERS = 25.0
        const val RIDDEN_METERS = 8.0
        private const val MAX_CLOSURES = 30

        /** Midnight at the end of the day [now] falls on, in the phone's time zone. */
        fun endOfDay(now: Long): Long = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis

        fun fromJson(json: String?): ClosedPaths = ClosedPaths(runCatching {
            val array = JSONArray(json ?: return ClosedPaths())
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val until = item.getLong("until")
                val pointList = item.optJSONArray("points")
                if (pointList == null) {
                    // Older format: one point per entry.
                    Closure(until + i, listOf(Point.fromLngLat(item.getDouble("lon"), item.getDouble("lat"))),
                        "Closed path", until, until)
                } else {
                    val points = (0 until pointList.length()).map { p ->
                        val xy = pointList.getJSONArray(p)
                        Point.fromLngLat(xy.getDouble(0), xy.getDouble(1))
                    }
                    val created = item.optLong("created", until)
                    // Closures saved when they lasted a week are cut back to their own day.
                    Closure(item.getLong("id"), points, item.optString("label", "Closed path"),
                        created, minOf(until, endOfDay(created)))
                }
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

    /** Whether [p] lies inside the closed ring [ring] (ray casting). */
    fun contains(ring: List<Point>, p: Point): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if ((a.latitude() > p.latitude()) != (b.latitude() > p.latitude()) &&
                p.longitude() < (b.longitude() - a.longitude()) * (p.latitude() - a.latitude()) /
                (b.latitude() - a.latitude()) + a.longitude()) inside = !inside
            j = i
        }
        return inside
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
