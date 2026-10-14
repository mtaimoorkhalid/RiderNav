package com.example.ridernav

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosedPathsTest {
    // A straight path going north along Götgatan, about 330 m long.
    private val start = Point.fromLngLat(18.0730, 59.3100)
    private val end = Point.fromLngLat(18.0730, 59.3130)
    private val line = listOf(start, end)

    @Test fun distanceAlongLatitude() =
        assertEquals(333.6, RouteGeometry.distanceMeters(start, end), 1.0)

    @Test fun pointsAheadAreEvenlySpaced() {
        val points = RouteGeometry.pointsAhead(line, 0, start, from = 20.0, to = 80.0, step = 10.0)
        assertEquals(7, points.size)
        assertEquals(20.0, RouteGeometry.distanceMeters(start, points.first()), 0.5)
        assertEquals(80.0, RouteGeometry.distanceMeters(start, points.last()), 0.5)
    }

    @Test fun routeThroughClosureIsBlocked() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)))
        assertTrue(closed.blocks(line))
    }

    @Test fun parallelStreetFarEnoughAwayIsNotBlocked() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)))
        // About 57 m to the east.
        val other = listOf(Point.fromLngLat(18.0740, 59.3100), Point.fromLngLat(18.0740, 59.3130))
        assertFalse(closed.blocks(other))
    }

    @Test fun closureAtTheStartIsIgnored() {
        // The rider is standing at the barrier: a route leaving from here is not "through" it.
        val closed = ClosedPaths()
        closed.add(listOf(start))
        assertFalse(closed.blocks(line))
    }

    @Test fun closuresExpire() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), now = 0L)
        assertEquals(0, closed.active(now = ClosedPaths.LIFETIME_MILLIS + 1).size)
    }

    @Test fun savedAndRestored() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)))
        val restored = ClosedPaths.fromJson(closed.toJson())
        assertNotNull(restored.firstHit(line))
    }

    @Test fun offsetMovesSideways() {
        val east = RouteGeometry.offset(start, 90.0, 100.0)
        assertEquals(100.0, RouteGeometry.distanceMeters(start, east), 0.5)
        assertEquals(0.0, RouteGeometry.bearingNear(start, line), 0.5)
    }
}
