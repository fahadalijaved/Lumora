package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTimesTest {
    private val min = 60_000L

    @Test
    fun howFarAProgrammeIs() {
        assertEquals(0.25f, LiveTimes.fraction(0, 60 * min, 15 * min), 0.001f)
        assertEquals(1f, LiveTimes.fraction(0, 60 * min, 90 * min), 0f)
        assertEquals("a guide with a broken entry", 0f, LiveTimes.fraction(60 * min, 60 * min, 60 * min), 0f)
    }

    @Test
    fun aStartedMinuteCounts() {
        assertEquals(10, LiveTimes.minutesLeft(10 * min, 0))
        assertEquals(10, LiveTimes.minutesLeft(10 * min, 30_000))
        assertEquals(1, LiveTimes.minutesLeft(10 * min, 10 * min - 1))
        assertEquals(1, LiveTimes.minutesLeft(10 * min, 11 * min))
    }
}
