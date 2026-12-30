package com.example.ridernav.navigation

import com.example.ridernav.recording.AppLog
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.route.NavigationRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Moves routes from the road onto the cycle track beside it. */
class TrackRouter(private val planner: BikeRoutePlanner, private val trackMap: CycleTrackMap,
                  private val detours: DetourFinder) {
    /** Points RiderNav forced routes through to keep them on cycle tracks. */
    private val trackViaPoints = mutableListOf<Point>()

    /** True when [vias] are only points added here, not ones the rider chose. */
    fun addedAll(vias: List<Point>): Boolean = TrackPreference.onlyTrackPoints(vias, trackViaPoints)

    /**
     * Prefer cycle tracks: where the best of [found] rides a road with a cycle track right beside
     * it going the same way, try the same ride forced onto the track (ending on it when the road
     * part runs to the destination). Kept only if at most a minute slower, with no extra U-turns.
     */
    suspend fun prefer(origin: Point, found: List<NavigationRoute>): List<NavigationRoute> {
        val main = found.firstOrNull() ?: return found
        if (main.directionsRoute.routeOptions()?.coordinatesList()?.size != 2) return found
        val started = System.currentTimeMillis()
        var stretchCount = 0
        val result = withTimeoutOrNull(8_000) {
            val line = routeLine(main)
            val ways = runCatching { trackMap.waysAlong(line) }.getOrNull() ?: return@withTimeoutOrNull found
            val stretches = withContext(Dispatchers.Default) { TrackPreference.stretches(line, ways) }
                .take(MAX_TRACK_POINTS)
            stretchCount = stretches.size
            if (stretches.isEmpty()) return@withTimeoutOrNull found
            suspend fun attempt(picked: List<TrackStretch>): NavigationRoute? {
                val end = picked.lastOrNull { it.atEnd }
                val vias = picked.filter { !it.atEnd }.map { it.trackPoint to it.bearing }
                return runCatching { planner.routesThrough(main, vias, end?.let { it.trackPoint to it.bearing }) }
                    .getOrNull()?.firstOrNull()?.takeIf { goodTrackRoute(it, main, origin) }
            }
            // All at once first; if that fails, each alone, then the ones that worked together.
            val better = attempt(stretches) ?: if (stretches.size == 1) null else {
                val alone = coroutineScope { stretches.map { async { it to attempt(listOf(it)) } }.awaitAll() }
                    .filter { it.second != null }
                (if (alone.size > 1) attempt(alone.map { it.first }) else null)
                    ?: alone.minByOrNull { it.second!!.directionsRoute.duration() }?.second
            }
            if (better == null) found else {
                better.directionsRoute.routeOptions()?.coordinatesList()?.let { coordinates ->
                    trackViaPoints += coordinates.drop(1).dropLast(1)
                    while (trackViaPoints.size > 60) trackViaPoints.removeAt(0)
                }
                listOf(better) + found.drop(1)
            }
        }
        // Whether the cycle-track check helped, and what it cost (app log).
        AppLog.event("tracks", JSONObject().put("ms", System.currentTimeMillis() - started)
            .put("stretches", stretchCount)
            .put("outcome", when { result == null -> "timeout"; result.first() != main -> "kept"
                stretchCount == 0 -> "none"; else -> "rejected" })
            .put("baseSeconds", main.directionsRoute.duration())
            .put("newSeconds", result?.firstOrNull()?.takeIf { it != main }?.directionsRoute?.duration()))
        return result ?: found
    }

    private fun goodTrackRoute(candidate: NavigationRoute, base: NavigationRoute, origin: Point): Boolean =
        !detours.blocked(candidate) &&
            candidate.directionsRoute.duration() <= base.directionsRoute.duration() + 60.0 &&
            candidate.directionsRoute.distance() <= base.directionsRoute.distance() * 1.3 + 100.0 &&
            detours.uTurns(candidate, origin) <= detours.uTurns(base, origin)
}

/** At most this many cycle-track points are forced into one route. */
private const val MAX_TRACK_POINTS = 6
