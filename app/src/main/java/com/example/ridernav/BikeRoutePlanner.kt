package com.example.ridernav

import com.mapbox.api.directions.v5.DirectionsCriteria
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.core.MapboxNavigation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
        vias: List<Point> = emptyList()
    ): Long {
        val options = RouteOptions.builder()
            .applyDefaultNavigationOptions(DirectionsCriteria.PROFILE_CYCLING)
            .profile(DirectionsCriteria.PROFILE_CYCLING)
            .coordinatesList(listOf(origin) + vias + destination)
            .apply {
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

        return navigation.requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: String) {
                val usable = routes.filter { !it.directionsRoute.geometry().isNullOrBlank() }
                if (usable.isEmpty()) onError("No cycling route found.") else onReady(usable)
            }
            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                onError(reasons.joinToString("\n") { it.message }.ifBlank { "Could not calculate a cycling route." })
            }
            override fun onCanceled(routeOptions: RouteOptions, routerOrigin: String) {
                onCancelled()
            }
        })
    }

    /** The same request as a suspend call, for trying several detours at once. */
    suspend fun routes(origin: Point, destination: Point, destinationName: String,
                       vias: List<Point> = emptyList()): List<NavigationRoute> =
        suspendCancellableCoroutine { continuation ->
            val id = requestRoutes(origin, destination, "Current location", destinationName,
                onReady = { if (continuation.isActive) continuation.resume(it) },
                onError = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
                onCancelled = { if (continuation.isActive) continuation.resume(emptyList()) },
                vias = vias)
            continuation.invokeOnCancellation { navigation.cancelRouteRequest(id) }
        }
}
