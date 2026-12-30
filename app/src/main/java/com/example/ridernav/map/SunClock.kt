package com.example.ridernav.map

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Works out whether the sun is down, so the map can switch to its night style. */
object SunClock {
    /** Sun height above the horizon in degrees, for a place and a moment (UTC millis). */
    fun elevation(latitude: Double, longitude: Double, millis: Long): Double {
        val days = millis / 86_400_000.0 + 2440587.5 - 2451545.0
        val meanAnomaly = Math.toRadians(357.529 + 0.98560028 * days)
        val meanLongitude = 280.459 + 0.98564736 * days
        val eclipticLongitude = Math.toRadians(meanLongitude + 1.915 * sin(meanAnomaly) + 0.020 * sin(2 * meanAnomaly))
        val obliquity = Math.toRadians(23.439 - 0.00000036 * days)
        val rightAscension = atan2(cos(obliquity) * sin(eclipticLongitude), cos(eclipticLongitude))
        val declination = asin(sin(obliquity) * sin(eclipticLongitude))
        val siderealHours = (18.697374558 + 24.06570982441908 * days).mod(24.0)
        val hourAngle = Math.toRadians((siderealHours + longitude / 15.0) * 15.0) - rightAscension
        val lat = Math.toRadians(latitude)
        return Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
    }

    /** Night once the sun has fully set (allowing for refraction), until sunrise. */
    fun isNight(latitude: Double, longitude: Double, millis: Long): Boolean =
        elevation(latitude, longitude, millis) < -0.833
}
