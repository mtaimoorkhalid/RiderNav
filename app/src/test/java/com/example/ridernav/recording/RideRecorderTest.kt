package com.example.ridernav.recording

import com.example.ridernav.navigation.RouteGeometry
import com.mapbox.geojson.Point
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RideRecorderTest {
    @get:Rule val folder = TemporaryFolder()

    private val door = Point.fromLngLat(18.0623, 59.3319)
    private fun away(m: Double) = RouteGeometry.offset(door, 200.0, m)

    @Test fun arrivesWhenRidingRightUpToTheDoor() {
        val arrival = ArrivalDetector(listOf(door))
        assertFalse(arrival.update(away(300.0), 6.0, 0))
        assertFalse(arrival.update(away(50.0), 6.0, 30_000))
        assertTrue(arrival.update(away(10.0), 4.0, 35_000))
    }

    @Test fun arrivesAfterStoppingAtTheKerbNearby() {
        val arrival = ArrivalDetector(listOf(door))
        assertFalse(arrival.update(away(300.0), 6.0, 0))
        assertFalse(arrival.update(away(30.0), 0.3, 60_000))
        assertFalse(arrival.update(away(30.0), 0.2, 70_000))
        assertTrue(arrival.update(away(28.0), 1.0, 76_000))
    }

    @Test fun ridingPastWithoutStoppingIsNotArriving() {
        val arrival = ArrivalDetector(listOf(door))
        assertFalse(arrival.update(away(300.0), 6.0, 0))
        assertFalse(arrival.update(away(35.0), 6.0, 50_000))
        assertFalse(arrival.update(away(30.0), 6.0, 70_000))
        assertFalse(arrival.update(away(35.0), 6.0, 90_000))
    }

    @Test fun legStartingAtTheDoorDoesNotArriveAtOnce() {
        val arrival = ArrivalDetector(listOf(door))
        assertFalse(arrival.update(away(5.0), 0.0, 0))
        assertFalse(arrival.update(away(5.0), 0.0, 60_000))
    }

    @Test fun waitingAtLightsInterruptsTheSlowTimer() {
        val arrival = ArrivalDetector(listOf(door))
        assertFalse(arrival.update(away(300.0), 6.0, 0))
        assertFalse(arrival.update(away(38.0), 0.0, 10_000))
        assertFalse(arrival.update(away(80.0), 6.0, 20_000))
        assertFalse(arrival.update(away(38.0), 0.0, 22_000))
    }

    @Test fun newAddressEndsTheOpenLegAsReplaced() {
        var now = 1_700_000_000_000L
        val log = RideLog(folder.root, clock = { now })
        log.startLeg(JSONObject().put("to", "A"))
        log.write("gps", JSONObject().put("lat", 59.0))
        now += 60_000
        log.startLeg(JSONObject().put("to", "B"))
        now += 60_000
        log.endLeg("arrived")
        log.write("gps", JSONObject().put("lat", 60.0))   // no leg open: not written
        log.close()
        val lines = folder.root.listFiles()!!.flatMap { RideLog.read(it) }
        assertEquals(listOf("session", "leg_start", "gps", "leg_end", "leg_start", "leg_end"), lines.map { it.getString("k") })
        assertEquals("replaced", lines[3].getString("reason"))
        assertEquals("arrived", lines[5].getString("reason"))
        assertEquals(lines[1].getString("leg"), lines[3].getString("leg"))
        assertTrue(lines[1].getString("leg") != lines[4].getString("leg"))
        assertNull(log.legId)
    }

    @Test fun cutOffLastLineAfterACrashIsSkipped() {
        val log = RideLog(folder.root)
        log.startLeg(JSONObject())
        log.write("gps", JSONObject().put("lat", 59.3))
        log.close()
        val file = folder.root.listFiles()!!.single()
        file.appendText("{\"t\":17000,\"k\":\"gps\",\"la")
        val lines = RideLog.read(file)
        assertEquals(listOf("session", "leg_start", "gps"), lines.map { it.getString("k") })
    }

    @Test fun packsFinishedDaysButNotToday() {
        val old = java.io.File(folder.root, "rides-2026-11-05.jsonl").apply {
            writeText((1..500).joinToString("\n") { "{\"t\":$it,\"k\":\"gps\",\"lat\":59.3}" } + "\n")
        }
        val today = java.io.File(folder.root, "rides-2026-11-06.jsonl").apply { writeText("{\"k\":\"session\"}\n") }
        val before = RideLog.read(old)
        assertEquals(1, RideLog.compressFinishedDays(folder.root, "2026-11-06"))
        val packed = java.io.File(folder.root, "rides-2026-11-05.jsonl.gz")
        assertFalse(old.exists())
        assertTrue(today.exists())
        assertTrue(packed.length() < 2_000)
        assertEquals(before.map { it.toString() }, RideLog.read(packed).map { it.toString() })
        assertEquals(0, RideLog.compressFinishedDays(folder.root, "2026-11-06"))
    }

    @Test fun appLogHasItsOwnFileAndIsPackedToo() {
        val now = 1_700_000_000_000L
        RideLog(folder.root, clock = { now }, prefix = "app-log").apply {
            write("route", JSONObject().put("ms", 812), always = true)
            close()
        }
        val file = folder.root.listFiles()!!.single()
        assertTrue(file.name.startsWith("app-log-"))
        assertEquals(listOf("session", "route"), RideLog.read(file).map { it.getString("k") })
        assertEquals(1, RideLog.compressFinishedDays(folder.root, "2099-01-01"))
        assertTrue(folder.root.listFiles()!!.single().name.endsWith(".jsonl.gz"))
    }

    @Test fun appendsToTheSameDayFileAcrossAppStarts() {
        val now = 1_700_000_000_000L
        RideLog(folder.root, clock = { now }).apply { startLeg(JSONObject()); endLeg("closed"); close() }
        RideLog(folder.root, clock = { now + 1000 }).apply { startLeg(JSONObject()); endLeg("arrived"); close() }
        val file = folder.root.listFiles()!!.single()
        assertEquals(2, RideLog.read(file).count { it.getString("k") == "leg_start" })
        assertEquals(2, RideLog.read(file).count { it.getString("k") == "session" })
    }
}
