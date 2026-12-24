package com.fahadali.lumora.ui.m3e.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeAwayRulesTest {
    @Test fun aRowOnlyGoesTowardsTheStart() {
        assertEquals(0f, SwipeAwayRules.pulled(0f, 40f, 350f))
        assertEquals(-40f, SwipeAwayRules.pulled(0f, -40f, 350f))
        assertEquals(-10f, SwipeAwayRules.pulled(-40f, 30f, 350f))
        assertEquals(-350f, SwipeAwayRules.pulled(-340f, -80f, 350f))
    }

    @Test fun lettingGoEarlyDoesNothing() {
        assertFalse(SwipeAwayRules.armed(0f, 128f, 350f))
        assertFalse(SwipeAwayRules.armed(-127f, 128f, 350f))
        assertTrue(SwipeAwayRules.armed(-128f, 128f, 350f))
        assertTrue("half of a narrow row", SwipeAwayRules.armed(-100f, 128f, 200f))
        assertFalse("not measured yet", SwipeAwayRules.armed(0f, 128f, 0f))
    }

    @Test fun theCapsuleFillsWhatTheRowLeft() {
        assertEquals(0f, SwipeAwayRules.capsule(0f, 6f))
        assertEquals(0f, SwipeAwayRules.capsule(-4f, 6f))
        assertEquals(122f, SwipeAwayRules.capsule(-128f, 6f))
    }
}
