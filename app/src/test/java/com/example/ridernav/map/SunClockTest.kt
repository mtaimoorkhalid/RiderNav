package com.example.ridernav.map

import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SunClockTest {
    private val lat = 59.3293
    private val lon = 18.0686

    private fun stockholm(text: String) = ZonedDateTime.parse(text).toInstant().toEpochMilli()

    @Test fun summerNoonIsDay() = assertFalse(SunClock.isNight(lat, lon, stockholm("2026-06-21T13:00+02:00[Europe/Stockholm]")))

    @Test fun winterAfternoonIsNight() =
        // Sunset in Stockholm on 21 December is about 14:50.
        assertTrue(SunClock.isNight(lat, lon, stockholm("2026-12-21T15:30+01:00[Europe/Stockholm]")))

    @Test fun winterMorningIsNight() = assertTrue(SunClock.isNight(lat, lon, stockholm("2026-12-21T07:30+01:00[Europe/Stockholm]")))

    @Test fun winterMiddayIsDay() = assertFalse(SunClock.isNight(lat, lon, stockholm("2026-12-21T12:00+01:00[Europe/Stockholm]")))

    @Test fun octoberEveningSwitchesAroundSunset() {
        // Sunset in Stockholm on 14 October 2026 is about 18:00.
        assertFalse(SunClock.isNight(lat, lon, stockholm("2026-10-14T17:40+02:00[Europe/Stockholm]")))
        assertTrue(SunClock.isNight(lat, lon, stockholm("2026-10-14T18:20+02:00[Europe/Stockholm]")))
    }
}
