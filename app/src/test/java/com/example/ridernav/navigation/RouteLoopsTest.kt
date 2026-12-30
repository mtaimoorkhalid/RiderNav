package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RouteLoopsTest {
    private val start = Point.fromLngLat(18.0600, 59.3310)
    private fun east(p: Point, m: Double) = RouteGeometry.offset(p, 90.0, m)
    private fun north(p: Point, m: Double) = RouteGeometry.offset(p, 0.0, m)
    private fun west(p: Point, m: Double) = RouteGeometry.offset(p, 270.0, m)

    @Test fun findsTheLoopAcrossTheRoad() {
        // Ride 500 m east, cross 50 m to the other side, ride 500 m back west: like Klarabergsgatan.
        val corner = east(start, 500.0)
        val across = north(corner, 50.0)
        val back = west(across, 500.0)
        val pass = RouteLoops.findSelfPass(listOf(start, corner, across, back))
        assertNotNull(pass)
        assertEquals(50.0, pass!!.gapMeters, 3.0)
        assertEquals(1050.0, pass.skippedMeters, 10.0)
        assertEquals(0.0, pass.fromAlong, 5.0)
    }

    @Test fun crossingLinksBothSidesOfTheLoop() {
        // Out 500 m east, 30 m across at the end, 500 m back west on the other side.
        val corner = east(start, 500.0)
        val across = north(corner, 30.0)
        val line = listOf(start, corner, across, west(across, 500.0))
        // A zebra in the middle of the road 100 m along; another crossing only touches the near side.
        val zebra = north(east(start, 100.0), 15.0)
        val oneSided = RouteGeometry.offset(east(start, 300.0), 180.0, 10.0)
        val links = RouteLoops.crossingLinks(line, listOf(zebra, oneSided), signals = listOf(zebra))
        assertEquals(1, links.size)
        val link = links.first()
        assertEquals(30.0, link.walkMeters, 3.0)
        assertEquals(830.0, link.skippedMeters, 10.0)
        assertEquals(true, link.hasLights)
    }

    @Test fun straightRouteHasNoLoop() {
        assertNull(RouteLoops.findSelfPass(listOf(start, east(start, 2000.0))))
    }

    @Test fun shortLoopIsIgnored() {
        // Only 100 m out and back: not worth getting off the moped.
        val corner = east(start, 40.0)
        val across = north(corner, 30.0)
        assertNull(RouteLoops.findSelfPass(listOf(start, corner, across, west(across, 40.0))))
    }

    @Test fun loopBehindTheRiderIsIgnored() {
        val corner = east(start, 500.0)
        val across = north(corner, 50.0)
        val line = listOf(start, corner, across, west(across, 500.0))
        assertNull(RouteLoops.findSelfPass(line, startAlong = 900.0))
    }
}
