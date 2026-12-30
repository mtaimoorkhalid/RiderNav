package com.example.ridernav.navigation

import kotlin.math.abs

/**
 * Which way the position arrow points. Normally along the route a little way ahead, so
 * quick right-then-left turns don't flip it; but when the rider is clearly moving the other way
 * (GPS course more than [minTurn]° off for [holdMillis] above [minSpeed] m/s), along the GPS course.
 */
class TravelDirection(private val minSpeed: Double = 2.0, private val minTurn: Double = 120.0,
                      private val holdMillis: Long = 2_000) {
    private var differentSince: Long? = null

    fun choose(routeBearing: Double?, course: Double?, speedMps: Double?, nowMillis: Long): Double? {
        if (routeBearing == null) return course
        if (course == null || speedMps == null || speedMps < minSpeed ||
            abs(((course - routeBearing + 540.0) % 360.0) - 180.0) < minTurn) {
            differentSince = null
            return routeBearing
        }
        val since = differentSince ?: nowMillis.also { differentSince = it }
        return if (nowMillis - since >= holdMillis) course else routeBearing
    }
}
