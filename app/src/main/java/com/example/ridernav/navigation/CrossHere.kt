package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import kotlin.math.floor

/**
 * A place where the route comes back close to itself after a long loop (e.g. ride to the next
 * junction, cross, ride back on the other side). Crossing on foot at [crossing], a marked
 * pedestrian crossing, from [from] to [to] skips [skippedMeters] of riding.
 */
data class CrossHere(
    val from: Point,
    val crossing: Point,
    val to: Point,
    /** The way to walk, from [from] over [crossing] to [to], along pavements where known. */
    val walk: List<Point>,
    /** How far along the route [from] is, in metres from the route's start. */
    val alongMeters: Double,
    val skippedMeters: Double,
    val savedSeconds: Double
)

/** A pedestrian crossing that links an earlier and a later part of the route. */
data class CrossingLink(
    val crossing: Point,
    val from: Point,
    val to: Point,
    val fromAlong: Double,
    val toAlong: Double,
    val walkMeters: Double,
    val hasLights: Boolean
) {
    val skippedMeters: Double get() = toAlong - fromAlong
}

/** The two route points of a [RouteLoops.findSelfPass] result. */
data class SelfPass(val from: Point, val to: Point, val fromAlong: Double, val toAlong: Double, val gapMeters: Double) {
    val skippedMeters: Double get() = toAlong - fromAlong
}

object RouteLoops {
    /**
     * Finds where [line] passes within [maxGap] metres of itself after at least [minSkip] metres
     * of riding, keeping the pair that saves the most. Points are sampled every [step] metres and
     * bucketed in a grid, so long routes stay quick.
     */
    fun findSelfPass(line: List<Point>, maxGap: Double = 60.0, minSkip: Double = 300.0, step: Double = 5.0,
                     startAlong: Double = 0.0): SelfPass? {
        if (line.size < 2) return null
        val points = mutableListOf<Point>()
        val along = mutableListOf<Double>()
        var travelled = 0.0
        for (i in 1 until line.size) {
            val a = line[i - 1]
            val b = line[i]
            val length = RouteGeometry.distanceMeters(a, b)
            val pieces = maxOf(1, (length / step).toInt())
            for (k in 0 until pieces) {
                val f = k.toDouble() / pieces
                points += Point.fromLngLat(a.longitude() + (b.longitude() - a.longitude()) * f,
                    a.latitude() + (b.latitude() - a.latitude()) * f)
                along += travelled + length * f
            }
            travelled += length
        }
        points += line.last()
        along += travelled

        // Grid of cells about maxGap wide; only neighbouring cells can hold close pairs.
        val cellLat = maxGap / 110_540.0
        val cellLng = maxGap / (111_320.0 * kotlin.math.cos(Math.toRadians(line.first().latitude())))
        fun cell(p: Point) = floor(p.latitude() / cellLat).toLong() to floor(p.longitude() / cellLng).toLong()
        val grid = HashMap<Pair<Long, Long>, MutableList<Int>>()
        points.forEachIndexed { i, p -> grid.getOrPut(cell(p)) { mutableListOf() } += i }

        var best: SelfPass? = null
        for (i in points.indices) {
            if (along[i] < startAlong) continue
            val (r, c) = cell(points[i])
            for (dr in -1..1) for (dc in -1..1) {
                for (j in grid[(r + dr) to (c + dc)] ?: continue) {
                    val skipped = along[j] - along[i]
                    if (skipped < minSkip) continue
                    val gap = RouteGeometry.distanceMeters(points[i], points[j])
                    if (gap > maxGap) continue
                    val gain = skipped - gap
                    if (best == null || gain > best.skippedMeters - best.gapMeters) {
                        best = SelfPass(points[i], points[j], along[i], along[j], gap)
                    }
                }
            }
        }
        return best
    }

    /**
     * Which [crossings] link the route to itself: within [reach] metres of the route both at an
     * earlier and at a later point, at least [minSkip] metres of riding apart. A crossing with a
     * traffic signal within 20 m counts as having lights.
     */
    fun crossingLinks(line: List<Point>, crossings: List<Point>, signals: List<Point>, reach: Double = 25.0,
                      minSkip: Double = 300.0, startAlong: Double = 0.0, step: Double = 5.0): List<CrossingLink> {
        val (points, along) = sample(line, step)
        return crossings.mapNotNull { crossing ->
            val near = points.indices.filter { along[it] >= startAlong && RouteGeometry.distanceMeters(points[it], crossing) <= reach }
            if (near.isEmpty()) return@mapNotNull null
            // The closest route point on the way out, and the closest on the way back.
            val earliest = along[near.minByOrNull { along[it] }!!]
            val latest = along[near.maxByOrNull { along[it] }!!]
            if (latest - earliest < minSkip) return@mapNotNull null
            val first = near.filter { along[it] < earliest + minSkip / 2 }
                .minByOrNull { RouteGeometry.distanceMeters(points[it], crossing) }!!
            val last = near.filter { along[it] > latest - minSkip / 2 }
                .minByOrNull { RouteGeometry.distanceMeters(points[it], crossing) }!!
            if (along[last] - along[first] < minSkip) return@mapNotNull null
            CrossingLink(crossing, points[first], points[last], along[first], along[last],
                RouteGeometry.distanceMeters(points[first], crossing) + RouteGeometry.distanceMeters(crossing, points[last]),
                signals.any { RouteGeometry.distanceMeters(it, crossing) <= 20.0 })
        }
    }

    /** [line] as points every [step] metres, with each point's distance along the line. */
    fun sample(line: List<Point>, step: Double = 5.0): Pair<List<Point>, List<Double>> {
        val points = mutableListOf<Point>()
        val along = mutableListOf<Double>()
        var travelled = 0.0
        for (i in 1 until line.size) {
            val a = line[i - 1]
            val b = line[i]
            val length = RouteGeometry.distanceMeters(a, b)
            val pieces = maxOf(1, (length / step).toInt())
            for (k in 0 until pieces) {
                val f = k.toDouble() / pieces
                points += Point.fromLngLat(a.longitude() + (b.longitude() - a.longitude()) * f,
                    a.latitude() + (b.latitude() - a.latitude()) * f)
                along += travelled + length * f
            }
            travelled += length
        }
        if (line.isNotEmpty()) {
            points += line.last()
            along += travelled
        }
        return points to along
    }

    /** Distance from [p] to the straight line between [a] and [b]. */
    fun distanceToSegment(p: Point, a: Point, b: Point): Double = RouteGeometry.distanceToLine(p, listOf(a, b))
}
