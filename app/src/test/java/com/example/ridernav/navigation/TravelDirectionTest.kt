package com.example.ridernav.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class TravelDirectionTest {
    @Test fun followsTheRouteWhenRidingAlongIt() {
        val direction = TravelDirection()
        assertEquals(90.0, direction.choose(90.0, 100.0, 6.0, 0)!!, 0.0)
        assertEquals(90.0, direction.choose(90.0, 60.0, 6.0, 5_000)!!, 0.0)   // a turn, not turning round
    }

    @Test fun turnsRoundAfterTwoSecondsTheOtherWay() {
        val direction = TravelDirection()
        assertEquals(90.0, direction.choose(90.0, 270.0, 5.0, 0)!!, 0.0)
        assertEquals(90.0, direction.choose(90.0, 268.0, 5.0, 1_000)!!, 0.0)
        assertEquals(268.0, direction.choose(90.0, 268.0, 5.0, 2_000)!!, 0.0)
    }

    @Test fun standingStillOrSlowKeepsTheRoute() {
        val direction = TravelDirection()
        assertEquals(90.0, direction.choose(90.0, 270.0, 0.5, 0)!!, 0.0)
        assertEquals(90.0, direction.choose(90.0, 270.0, 0.5, 5_000)!!, 0.0)
    }

    @Test fun aMomentaryGlitchDoesNotFlipIt() {
        val direction = TravelDirection()
        direction.choose(90.0, 270.0, 5.0, 0)
        direction.choose(90.0, 95.0, 5.0, 1_000)        // back on course resets the timer
        assertEquals(90.0, direction.choose(90.0, 270.0, 5.0, 2_500)!!, 0.0)
    }

    @Test fun checkedEveryFrameItStillWaitsTwoSeconds() {
        // The map asks about 60 times a second; it must only turn after 2 s the other way.
        val direction = TravelDirection()
        var t = 0L
        while (t < 1_983) {
            assertEquals(90.0, direction.choose(90.0, 270.0, 5.0, t)!!, 0.0)
            t += 16
        }
        assertEquals(270.0, direction.choose(90.0, 270.0, 5.0, 2_000)!!, 0.0)
    }

    @Test fun offTheRouteUsesTheCourse() {
        assertEquals(200.0, TravelDirection().choose(null, 200.0, 5.0, 0)!!, 0.0)
    }
}
