package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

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
