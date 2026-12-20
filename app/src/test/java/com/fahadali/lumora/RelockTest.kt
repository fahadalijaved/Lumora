package com.fahadali.lumora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Parental controls › "Ask for the PIN again" (R2-12, P40). */
class RelockTest {

    private val minute = 60_000L

    @Test fun onlyWhenLumoraStartsIsTheDefaultAndNeverAsksOnAReturn() {
        assertNull(Relock.limitMs(null))
        assertNull(Relock.limitMs(Relock.ON_START))
        assertNull(Relock.limitMs(""))
        assertNull(Relock.limitMs("0"))
        assertNull(Relock.limitMs("-5"))
        assertFalse(Relock.due(null, backgroundedAt = 1_000L, now = 1_000L + 24 * 60 * minute))
        assertFalse(Relock.due(Relock.ON_START, backgroundedAt = 1_000L, now = 1_000L + 24 * 60 * minute))
    }

    @Test fun theChoicesAreMinutesAway() {
        assertEquals(5 * minute, Relock.limitMs("5"))
        assertEquals(30 * minute, Relock.limitMs("30"))
    }

    @Test fun asksOnceAwayAtLeastTheLimit() {
        val left = 10_000L
        assertFalse(Relock.due("5", left, left + 4 * minute + 59_000L))
        assertTrue(Relock.due("5", left, left + 5 * minute))
        assertTrue(Relock.due("5", left, left + 6 * minute))
        assertFalse(Relock.due("30", left, left + 6 * minute))
        assertTrue(Relock.due("30", left, left + 31 * minute))
    }

    @Test fun aFoldIsNeverTimeAway() {
        // A fold recreates the screen: "away" for a few milliseconds.
        assertFalse(Relock.due("5", 50_000L, 50_040L))
    }

    @Test fun neverAwayMeansNoGate() {
        // backgroundedAt 0: the app never went to the background (a cold start asks by itself).
        assertFalse(Relock.due("5", 0L, 99 * minute))
    }

    @Test fun loosensIsAskingLessOften() {
        assertTrue(Relock.loosens("5", "30"))
        assertTrue(Relock.loosens("5", Relock.ON_START))
        assertTrue(Relock.loosens("30", Relock.ON_START))
        assertTrue(Relock.loosens("5", null))
        assertFalse(Relock.loosens("30", "5"))
        assertFalse(Relock.loosens(Relock.ON_START, "5"))
        assertFalse(Relock.loosens(null, "30"))
        assertFalse(Relock.loosens("5", "5"))
        assertFalse(Relock.loosens(Relock.ON_START, Relock.ON_START))
    }
}
