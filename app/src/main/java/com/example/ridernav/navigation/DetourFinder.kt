package com.example.ridernav.navigation

import com.example.ridernav.search.RiderAddress
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.route.NavigationRoute
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Finds ways around the paths the rider marked closed. */
class DetourFinder(private val planner: BikeRoutePlanner, private val closures: ClosedPaths) {
    fun blocked(route: NavigationRoute): Boolean = closures.blocks(routeLine(route))

    /**
     * Tries routes forced through points all around the closure (8 directions, near and far)
     * and returns up to three clear ones, best first: the best is ridden, the others are shown
     * faded so the rider can tap one. If every detour runs into another closure, a second round
     * also goes around that one.
     */
    suspend fun around(origin: Point, target: RiderAddress, through: NavigationRoute): List<NavigationRoute> {
        val firstRound = detoursAround(origin, target, through, keep = emptyList(),
            distances = listOf(80.0, 160.0, 300.0))
        val clear = bestClear(firstRound.map { it.first }, origin)
        if (clear.isNotEmpty()) return clear
        val secondRound = firstRound.sortedBy { detourCost(it.first, origin) }.take(3).flatMap { (route, vias) ->
            detoursAround(origin, target, route, keep = vias, distances = listOf(150.0))
        }
        return bestClear(secondRound.map { it.first }, origin)
    }

    /** Clear routes, cheapest first, without near-duplicates. */
    private fun bestClear(routes: List<NavigationRoute>, origin: Point): List<NavigationRoute> =
        routes.filter { !blocked(it) }
            .sortedBy { detourCost(it, origin) }
            .distinctBy { (it.directionsRoute.distance() / 25).toInt() to (it.directionsRoute.duration() / 15).toInt() }
            .take(3)

    /**
     * Riding time plus five minutes for every U-turn after the start, so a detour that doubles
     * back loses to one that flows. Turning around right where the rider stands is often the
     * real way out of a closure, so U-turns near the start are free.
     */
    private fun detourCost(route: NavigationRoute, origin: Point): Double =
        route.directionsRoute.duration() + uTurns(route, origin) * 300.0

    fun uTurns(route: NavigationRoute, origin: Point): Int =
        route.directionsRoute.legs().orEmpty().flatMap { it.steps().orEmpty() }.count { step ->
            val maneuver = step.maneuver()
            (maneuver.modifier() == "uturn" || maneuver.type() == "uturn") &&
                distanceBetween(maneuver.location(), origin) > 40.0
        }

    /** Routes via points beside the first closure on [through], plus any [keep] vias; each with its vias. */
    private suspend fun detoursAround(origin: Point, target: RiderAddress, through: NavigationRoute,
                                      keep: List<Point>, distances: List<Double>): List<Pair<NavigationRoute, List<Point>>> {
        val line = routeLine(through)
        val hit = closures.firstHit(line) ?: return emptyList()
        val heading = RouteGeometry.bearingNear(hit, line)
        // A ring of points around the closure, so short ways round (like the next street over)
        // are tried as well as wide loops.
        val options = distances.flatMap { meters ->
            (0 until 8).map { i -> RouteGeometry.offset(hit, heading + i * 45.0, meters) }
        }.map { via -> (keep + via).sortedBy { RouteGeometry.distanceMeters(origin, it) } }
        return coroutineScope {
            options.map { vias ->
                async {
                    runCatching { planner.routes(origin, target.point, target.streetAddress, vias) }
                        .getOrDefault(emptyList()).map { it to vias }
                }
            }.awaitAll()
        }.flatten()
    }
}
