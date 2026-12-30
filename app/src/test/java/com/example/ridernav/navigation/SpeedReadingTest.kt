package com.example.ridernav.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedReadingTest {
    private fun mps(kmh: Double) = kmh / 3.6

    @Test fun showsWholeKmhAndSmoothsTheJumps() {
        val speed = SpeedReading()
        speed.update(mps(20.0), 4.0, 0)
        assertEquals(20, speed.kmh(0))
        speed.update(mps(24.0), 4.0, 1000)
        assertEquals(22, speed.kmh(1000))          // half-way: no flicker
        speed.update(mps(24.0), 4.0, 2000)
        assertEquals(23, speed.kmh(2000))
    }

    @Test fun standingStillShowsZero() {
        val speed = SpeedReading()
        speed.update(mps(2.0), 4.0, 0)
        assertEquals(0, speed.kmh(0))
    }

    @Test fun noFixForThreeSecondsShowsDash() {
        val speed = SpeedReading()
        speed.update(mps(18.0), 4.0, 0)
        assertEquals(18, speed.kmh(3000))
        assertNull(speed.kmh(3001))
    }

    @Test fun poorAccuracyIsIgnored() {
        val speed = SpeedReading()
        assertNull(speed.kmh(0))
        speed.update(mps(40.0), 60.0, 0)
        assertNull(speed.kmh(0))
        speed.update(mps(15.0), 5.0, 100)
        assertEquals(15, speed.kmh(100))
    }

    @Test fun orangeFrom26() {
        assertFalse(SpeedReading.tooFast(null))
        assertFalse(SpeedReading.tooFast(25))
        assertTrue(SpeedReading.tooFast(26))
    }
}
