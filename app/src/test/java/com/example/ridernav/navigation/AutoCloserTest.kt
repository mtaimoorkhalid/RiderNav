package com.example.ridernav.navigation

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCloserTest {
    @Test fun closesOnceAfterTheDelay() = runBlocking {
        var closed = 0
        val closer = AutoCloser(this, 100) { closed++ }
        closer.schedule()
        assertTrue(closer.pending)
        delay(50)
        assertEquals(0, closed)
        delay(120)
        assertEquals(1, closed)
        assertFalse(closer.pending)
    }

    @Test fun cancelBeforeTheDelayKeepsItOpen() = runBlocking {
        var closed = 0
        val closer = AutoCloser(this, 100) { closed++ }
        closer.schedule()
        delay(50)
        closer.cancel()
        delay(150)
        assertEquals(0, closed)
    }

    @Test fun schedulingAgainRestartsTheTimer() = runBlocking {
        var closed = 0
        val closer = AutoCloser(this, 100) { closed++ }
        closer.schedule()
        delay(70)
        closer.schedule()
        delay(70)
        assertEquals(0, closed)
        delay(60)
        assertEquals(1, closed)
    }
}
