package com.example.ridernav.navigation

import android.location.Location
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.navigation.base.route.NavigationRoute
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The route as points; empty if it has no usable geometry. */
fun routeLine(route: NavigationRoute): List<Point> = route.directionsRoute.geometry()?.let {
    runCatching { LineString.fromPolyline(it, 6).coordinates() }.getOrNull()
}.orEmpty()

fun formatDistance(meters: Double): String {
    if (!meters.isFinite()) return "—"
    val value = meters.coerceAtLeast(0.0)
    return if (value < 1000) "${value.roundToInt()} m" else String.format(Locale.UK, "%.1f km", value / 1000)
}

fun minutes(seconds: Double): Int = if (seconds.isFinite()) ceil(seconds.coerceAtLeast(0.0) / 60).toInt().coerceAtLeast(1) else 0

fun routeSummary(route: NavigationRoute): String = "${formatDistance(route.directionsRoute.distance())} · ${minutes(route.directionsRoute.duration())} min"

fun distanceBetween(a: Point, b: Point): Double {
    val distance = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), distance)
    return distance[0].toDouble()
}
