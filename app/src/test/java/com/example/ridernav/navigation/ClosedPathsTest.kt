package com.example.ridernav.navigation

import com.example.ridernav.recording.toJson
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
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), "Götgatan")
        assertTrue(closed.blocks(line))
    }

    @Test fun parallelStreetFarEnoughAwayIsNotBlocked() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), "Götgatan")
        // About 57 m to the east.
        val other = listOf(Point.fromLngLat(18.0740, 59.3100), Point.fromLngLat(18.0740, 59.3130))
        assertFalse(closed.blocks(other))
    }

    @Test fun closureAtTheStartIsIgnored() {
        // The rider is standing at the barrier: a route leaving from here is not "through" it.
        val closed = ClosedPaths()
        closed.add(listOf(start), "Götgatan")
        assertFalse(closed.blocks(line))
    }

    @Test fun closuresLastUntilMidnight() {
        val noon = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 14, 12, 0, 0)
        }.timeInMillis
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), "Götgatan", now = noon)
        assertEquals(1, closed.active(now = noon + 11 * 60 * 60 * 1000L).size)   // 23:00 the same day
        assertEquals(0, closed.active(now = noon + 12 * 60 * 60 * 1000L + 1).size) // just after midnight
    }

    @Test fun savedAndRestored() {
        val closed = ClosedPaths()
        closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), "Götgatan")
        val restored = ClosedPaths.fromJson(closed.toJson())
        assertNotNull(restored.firstHit(line))
    }

    @Test fun reopeningOneClosureKeepsTheOthers() {
        val closed = ClosedPaths()
        val first = closed.add(listOf(Point.fromLngLat(18.0730, 59.3115)), "Götgatan")
        closed.add(listOf(Point.fromLngLat(18.0800, 59.3200)), "Ringvägen")
        closed.remove(first.id)
        assertEquals(listOf("Ringvägen"), closed.list().map { it.label })
        assertFalse(closed.blocks(line))
    }

    @Test fun ridingThroughAClosureReopensIt() {
        val closed = ClosedPaths()
        val stretch = RouteGeometry.pointsAhead(line, 0, start, from = 20.0, to = 80.0, step = 10.0)
        closed.add(stretch, "Götgatan")
        // Riding along the line, sampling the position every 5 m.
        val reopened = RouteGeometry.pointsAhead(line, 0, start, from = 0.0, to = 100.0, step = 5.0)
            .flatMap { closed.noteRiderAt(it) }
        assertEquals(1, reopened.size)
        assertEquals(0, closed.count)
    }

    @Test fun ridingPastAtADistanceKeepsItClosed() {
        val closed = ClosedPaths()
        closed.add(RouteGeometry.pointsAhead(line, 0, start, from = 20.0, to = 80.0, step = 10.0), "Götgatan")
        val parallel = listOf(Point.fromLngLat(18.0740, 59.3100), Point.fromLngLat(18.0740, 59.3130))
        RouteGeometry.pointsAhead(parallel, 0, parallel.first(), from = 0.0, to = 100.0, step = 5.0)
            .forEach { closed.noteRiderAt(it) }
        assertEquals(1, closed.count)
    }

    @Test fun offsetMovesSideways() {
        val east = RouteGeometry.offset(start, 90.0, 100.0)
        assertEquals(100.0, RouteGeometry.distanceMeters(start, east), 0.5)
        assertEquals(0.0, RouteGeometry.bearingNear(start, line), 0.5)
    }
}
