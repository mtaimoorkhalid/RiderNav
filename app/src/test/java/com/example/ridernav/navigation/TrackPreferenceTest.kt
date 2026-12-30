package com.example.ridernav.navigation

import com.mapbox.geojson.Point
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackPreferenceTest {
    private val start = Point.fromLngLat(18.0600, 59.3310)
    private fun east(p: Point, m: Double) = RouteGeometry.offset(p, 90.0, m)
    private fun north(p: Point, m: Double) = RouteGeometry.offset(p, 0.0, m)
    private val roadEnd = east(start, 400.0)
    private val road = MapWay(listOf(start, roadEnd), cycleway = false, oneway = false)
    private val trackEast = listOf(north(start, 6.0), north(roadEnd, 6.0))

    @Test fun roadBesideATrackToTheDestinationEndsOnTheTrack() {
        val found = TrackPreference.stretches(listOf(start, roadEnd), listOf(road, MapWay(trackEast, true, true)))
        assertEquals(1, found.size)
        val stretch = found.first()
        assertTrue(stretch.atEnd)
        assertEquals(90.0, stretch.bearing, 2.0)
        assertEquals(6.0, RouteGeometry.distanceToLine(stretch.trackPoint, listOf(start, roadEnd)), 0.5)
        assertTrue(RouteGeometry.distanceMeters(stretch.trackPoint, north(roadEnd, 6.0)) < 15.0)
    }

    @Test fun oneWayTrackTheOtherWayDoesNotCount() {
        val westOnly = MapWay(trackEast.reversed(), cycleway = true, oneway = true)
        assertTrue(TrackPreference.stretches(listOf(start, roadEnd), listOf(road, westOnly)).isEmpty())
    }

    @Test fun twoWayTrackCountsInEitherDirection() {
        val twoWay = MapWay(trackEast.reversed(), cycleway = true, oneway = false)
        val found = TrackPreference.stretches(listOf(start, roadEnd), listOf(road, twoWay))
        assertEquals(1, found.size)
        assertEquals(90.0, found.first().bearing, 2.0)
    }

    @Test fun routeAlreadyOnTheTrackIsLeftAlone() {
        val track = MapWay(trackEast, cycleway = true, oneway = true)
        assertTrue(TrackPreference.stretches(trackEast, listOf(road, track)).isEmpty())
    }

    @Test fun trackFarAwayIsNotBeside() {
        val far = MapWay(listOf(north(start, 40.0), north(roadEnd, 40.0)), cycleway = true, oneway = false)
        assertTrue(TrackPreference.stretches(listOf(start, roadEnd), listOf(road, far)).isEmpty())
    }

    @Test fun trackAlongTheMiddleGivesAForcedPointThere() {
        val longEnd = east(start, 600.0)
        val longRoad = MapWay(listOf(start, longEnd), cycleway = false, oneway = false)
        val middle = MapWay(listOf(north(east(start, 200.0), 6.0), north(east(start, 400.0), 6.0)), true, true)
        val found = TrackPreference.stretches(listOf(start, longEnd), listOf(longRoad, middle))
        assertEquals(1, found.size)
        val stretch = found.first()
        assertFalse(stretch.atEnd)
        assertEquals(300.0, RouteGeometry.distanceMeters(start, stretch.trackPoint), 40.0)
    }

    @Test fun recognisesRoutesHeldOnlyByCycleTrackPoints() {
        val track = listOf(east(start, 100.0), east(start, 300.0))
        assertTrue(TrackPreference.onlyTrackPoints(listOf(east(start, 100.5)), track))
        assertTrue(TrackPreference.onlyTrackPoints(track, track))
        // A closed-path detour point is not RiderNav's track point: keep it.
        assertFalse(TrackPreference.onlyTrackPoints(listOf(east(start, 100.0), north(start, 80.0)), track))
        assertFalse(TrackPreference.onlyTrackPoints(emptyList(), track))
    }

    @Test fun readsLinesAndTagsFromAVectorTile() {
        val z = 15
        val (x, y) = VectorTiles.tileOf(start, z)
        val tile = message(3, layer("road", listOf("class", "type", "oneway"), listOf("path", "cycleway", "true"),
            tags = intArrayOf(0, 0, 1, 1, 2, 2), geometry = intArrayOf(9, zig(100), zig(200), 10, zig(300), zig(0))))
        val ways = VectorTiles.roadWays(tile + message(3, layer("water", listOf(), listOf(), intArrayOf(), intArrayOf(9, 0, 0))), z, x, y)
        assertEquals(1, ways.size)
        val way = ways.first()
        assertTrue(way.cycleway)
        assertTrue(way.oneway)
        assertEquals(2, way.points.size)
        val n = (1 shl z).toDouble()
        fun lon(gx: Int) = (x + gx / 4096.0) / n * 360.0 - 180.0
        fun lat(gy: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2 * (y + gy / 4096.0) / n))))
        assertEquals(lon(100), way.points[0].longitude(), 1e-9)
        assertEquals(lat(200), way.points[0].latitude(), 1e-9)
        assertEquals(lon(400), way.points[1].longitude(), 1e-9)
        assertEquals(lat(200), way.points[1].latitude(), 1e-9)
    }

    // ---- a tiny protobuf writer for the tile test
    private fun zig(v: Int) = (v shl 1) xor (v shr 31)
    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (true) {
            if (v and 0x7fL.inv() == 0L) { out.write(v.toInt()); return out.toByteArray() }
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
    }
    private fun message(field: Int, body: ByteArray) = varint(((field shl 3) or 2).toLong()) + varint(body.size.toLong()) + body
    private fun number(field: Int, value: Int) = varint((field shl 3).toLong()) + varint(value.toLong())
    private fun packed(field: Int, values: IntArray) = message(field, values.fold(ByteArray(0)) { acc, v -> acc + varint(v.toLong()) })
    private fun layer(name: String, keys: List<String>, values: List<String>, tags: IntArray, geometry: IntArray): ByteArray {
        val feature = packed(2, tags) + number(3, 2) + packed(4, geometry)
        return number(15, 2) + message(1, name.toByteArray()) + message(2, feature) +
            keys.fold(ByteArray(0)) { acc, k -> acc + message(3, k.toByteArray()) } +
            values.fold(ByteArray(0)) { acc, v -> acc + message(4, message(1, v.toByteArray())) } +
            number(5, 4096)
    }
}
