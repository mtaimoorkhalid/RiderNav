package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Compass direction from [a] to [b], in degrees. */
fun bearingBetween(a: Point, b: Point): Double {
    val lat1 = Math.toRadians(a.latitude())
    val lat2 = Math.toRadians(b.latitude())
    val dLon = Math.toRadians(b.longitude() - a.longitude())
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return Math.toDegrees(atan2(y, x)).mod(360.0)
}

/** The shortest turn from [from] to [to], between -180 and 180 degrees. */
fun angleBetween(from: Double, to: Double): Double = ((to - from + 540.0).mod(360.0)) - 180.0
