package com.example.ridernav.navigation

import com.example.ridernav.recording.AppLog
import com.mapbox.api.directions.v5.DirectionsCriteria
import com.mapbox.api.directions.v5.models.Bearing
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.core.MapboxNavigation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject

class BikeRoutePlanner(private val navigation: MapboxNavigation) {
    /** Winter setting: keep off gravel and other unpaved paths. */
    var avoidUnpaved = false

    /**
     * Requests cycling routes. [vias] make the route pass those points without stopping,
     * which is how detours around closed paths are found.
     */
    fun requestRoutes(
        origin: Point,
        destination: Point,
        originName: String,
        destinationName: String,
        onReady: (List<NavigationRoute>) -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit = {},
        vias: List<Point> = emptyList(),
        originBearing: Double? = null,
        purpose: String = "plan"
    ): Long {
        val options = RouteOptions.builder()
            .applyDefaultNavigationOptions(DirectionsCriteria.PROFILE_CYCLING)
            .profile(DirectionsCriteria.PROFILE_CYCLING)
            .coordinatesList(listOf(origin) + vias + destination)
            .apply {
                // Moving riders start the way they're heading, not back the other way.
                if (originBearing != null) bearingsList(listOf(Bearing.builder().angle(originBearing).degrees(45.0).build()) +
                    vias.map { null } + listOf(null))
                if (vias.isNotEmpty()) {
                    waypointIndicesList(listOf(0, vias.size + 1))
                    // Cycling routes may turn back at a forced point by default, which made detours
                    // ride up to the point and U-turn. Keep going the same way instead.
                    continueStraight(true)
                }
            }
            .waypointNamesList(listOf(originName.take(150), destinationName.take(150)))
            .alternatives(vias.isEmpty())
            // Never route onto a ferry; in winter mode, not onto gravel either.
            .excludeList(listOfNotNull(DirectionsCriteria.EXCLUDE_FERRY,
                DirectionsCriteria.EXCLUDE_UNPAVED.takeIf { avoidUnpaved }))
            .geometries(DirectionsCriteria.GEOMETRY_POLYLINE6)
            .overview(DirectionsCriteria.OVERVIEW_FULL)
            .steps(true)
            .language("en")
            .voiceInstructions(true)
            .bannerInstructions(true)
            .voiceUnits(DirectionsCriteria.METRIC)
            .build()
        return request(options, onReady, onError, onCancelled, purpose)
    }

    /** Every request is timed and written to the app log, with Mapbox's reason when it fails. */
    private fun request(options: RouteOptions, onReady: (List<NavigationRoute>) -> Unit,
                        onError: (String) -> Unit, onCancelled: () -> Unit, purpose: String): Long {
        val started = System.currentTimeMillis()
        fun info() = JSONObject().put("purpose", purpose).put("ms", System.currentTimeMillis() - started)
            .put("points", options.coordinatesList().size)
        return navigation.requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: String) {
                val usable = routes.filter { !it.directionsRoute.geometry().isNullOrBlank() }
                AppLog.event("route", info().put("router", routerOrigin).put("routes", usable.size)
                    .put("meters", usable.firstOrNull()?.directionsRoute?.distance())
                    .put("seconds", usable.firstOrNull()?.directionsRoute?.duration()))
                if (usable.isEmpty()) onError("No cycling route found.") else onReady(usable)
            }
            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                AppLog.error("route_failed", info().put("reasons", JSONArray(reasons.map { it.message })),
                    withSystemLog = reasons.none { it.message.contains("NoSegment", ignoreCase = true) })
                onError(reasons.joinToString("\n") { it.message }.ifBlank { "Could not calculate a cycling route." })
            }
            override fun onCanceled(routeOptions: RouteOptions, routerOrigin: String) {
                AppLog.event("route_cancelled", info())
                onCancelled()
            }
        })
    }

    private suspend fun request(options: RouteOptions, purpose: String): List<NavigationRoute> =
        suspendCancellableCoroutine { continuation ->
            val id = request(options,
                onReady = { if (continuation.isActive) continuation.resume(it) },
                onError = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
                onCancelled = { if (continuation.isActive) continuation.resume(emptyList()) }, purpose = purpose)
            continuation.invokeOnCancellation { navigation.cancelRouteRequest(id) }
        }

    /**
     * The same ride as [base] (same start, start direction and settings), but passing [vias] on
     * cycle tracks, each ridden in the given compass direction, and ending at [end] if given.
     * Each forced point must snap within a few metres, so it lands on the track, not the road.
     */
    suspend fun routesThrough(base: NavigationRoute, vias: List<Pair<Point, Double>>,
                              end: Pair<Point, Double>?): List<NavigationRoute> {
        val options = base.directionsRoute.routeOptions() ?: return emptyList()
        val coordinates = options.coordinatesList()
        if (coordinates.size != 2) return emptyList()
        fun bearing(angle: Double, range: Double) = Bearing.builder().angle(angle).degrees(range).build()
        val bearings = options.bearingsList()
        val radiuses = options.radiusesList()
        val forced = options.toBuilder()
            .coordinatesList(listOf(coordinates.first()) + vias.map { it.first } + (end?.first ?: coordinates.last()))
            .bearingsList(listOf(bearings?.firstOrNull()) + vias.map { bearing(it.second, 45.0) } +
                (end?.let { bearing(it.second, 30.0) } ?: bearings?.lastOrNull()))
            .radiusesList(listOf(radiuses?.firstOrNull()) + vias.map { TRACK_SNAP_METERS } +
                (if (end != null) TRACK_SNAP_METERS else radiuses?.lastOrNull()))
            .waypointIndicesList(listOf(0, vias.size + 1))
            .approachesList(null)
            .layersList(null)
            .snappingIncludeClosuresList(null)
            .snappingIncludeStaticClosuresList(null)
            .waypointTargetsList(null)
            .continueStraight(true)
            .alternatives(false)
            .build()
        return request(forced, "tracks")
    }

    private companion object {
        const val TRACK_SNAP_METERS = 8.0
    }

    /** The same request as a suspend call, for trying several detours at once. */
    suspend fun routes(origin: Point, destination: Point, destinationName: String,
                       vias: List<Point> = emptyList(), originBearing: Double? = null,
                       purpose: String = "detour"): List<NavigationRoute> =
        suspendCancellableCoroutine { continuation ->
            val id = requestRoutes(origin, destination, "Current location", destinationName,
                onReady = { if (continuation.isActive) continuation.resume(it) },
                onError = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
                onCancelled = { if (continuation.isActive) continuation.resume(emptyList()) },
                vias = vias, originBearing = originBearing, purpose = purpose)
            continuation.invokeOnCancellation { navigation.cancelRouteRequest(id) }
        }
}
