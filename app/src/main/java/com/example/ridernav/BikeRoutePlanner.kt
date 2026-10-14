package com.example.ridernav

import com.mapbox.api.directions.v5.DirectionsCriteria
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.core.MapboxNavigation

class BikeRoutePlanner(private val navigation: MapboxNavigation) {
    fun requestRoutes(
        origin: Point,
        destination: Point,
        originName: String,
        destinationName: String,
        onReady: (List<NavigationRoute>) -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit = {}
    ): Long {
        val options = RouteOptions.builder()
            .applyDefaultNavigationOptions(DirectionsCriteria.PROFILE_CYCLING)
            .profile(DirectionsCriteria.PROFILE_CYCLING)
            .coordinatesList(listOf(origin, destination))
            .waypointNamesList(listOf(originName.take(150), destinationName.take(150)))
            .alternatives(true)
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
}
