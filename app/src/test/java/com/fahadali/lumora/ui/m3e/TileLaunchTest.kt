package com.fahadali.lumora.ui.m3e

import com.fahadali.lumora.ui.m3e.components.TileLaunch
import com.fahadali.lumora.ui.main.SectionMotion
import com.fahadali.lumora.ui.main.SpringInterpolator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Card → title page (W4-MOTION), on the plain JVM: [TileLaunch]'s freshness and same-activity checks,
 * the expressive spring SectionMotion settles on (translation only since W5-MOTION) and the fast
 * effects spring of MainActivity's quick rise (the app's own switches: a short fade, never the user's
 * tab taps). The checks that need a real activity / View (take-once, the fallbacks, Navigator's View
 * path, the settle opaque on every frame, SectionMotion's cancel at rest) are
 * screens/TileLaunchScreenTest: Robolectric on JDK 25 needs the -Pscreens JVM flags.
 */
class TileLaunchTest {

    @After fun clear() = TileLaunch.clear()

    @Test fun freshness() {
        val a = Any()
        assertTrue(TileLaunch.usable(1_000, a, a, 1_000))
        assertTrue(TileLaunch.usable(1_000, a, a, 1_000 + TileLaunch.FRESH_MS))
        assertFalse("stale", TileLaunch.usable(1_000, a, a, 1_001 + TileLaunch.FRESH_MS))
        assertFalse("from the future", TileLaunch.usable(1_000, a, a, 999))
    }

    @Test fun sameActivityOnly() {
        val a = Any()
        val b = Any()
        assertFalse(TileLaunch.usable(1_000, a, b, 1_100))
        assertFalse(TileLaunch.usable(1_000, null, null, 1_100))
        assertFalse(TileLaunch.usable(1_000, a, null, 1_100))
    }

    @Test fun springLandsOnOneWithASmallOvershoot() {
        val s = SpringInterpolator(SectionMotion.SPATIAL_DAMPING, SectionMotion.SPATIAL_STIFFNESS, SectionMotion.DURATION_MS)
        assertEquals(0f, s.getInterpolation(0f), 0f)
        assertEquals(1f, s.getInterpolation(1f), 0f)
        val peak = (0..100).maxOf { s.getInterpolation(it / 100f) }
        assertTrue("a hair past 1: $peak", peak in 1.001f..1.03f)
        assertTrue("near rest before the end", kotlin.math.abs(s.getInterpolation(0.98f) - 1f) < 0.003f)
    }

    @Test fun theQuickRiseIsShortAndLandsOnOne() {
        // Only the app's own switches fade (MainActivity.riseIn): a few frames of alpha layer.
        assertTrue("about 100-120 ms: ${SectionMotion.ALPHA_MS}", SectionMotion.ALPHA_MS in 80L..120L)
        assertTrue("never the bare page: ${SectionMotion.FROM_ALPHA}", SectionMotion.FROM_ALPHA in 0.3f..0.6f)
        val e = SectionMotion.EFFECTS
        assertEquals(0f, e.getInterpolation(0f), 0f)
        assertEquals("lands on exactly 1", 1f, e.getInterpolation(1f), 0f)
        var last = 0f
        for (i in 0..100) {
            val v = e.getInterpolation(i / 100f)
            assertTrue("critically damped: no overshoot ($v)", v <= 1f)
            assertTrue("never goes back: $v after $last", v >= last)
            last = v
        }
        // The last frames' snap to 1 is invisible: the fast effects spring is almost there by then.
        assertTrue(1f - e.getInterpolation(0.92f) < 0.03f)
    }

    @Test fun theTranslationStartsAtItsSideAndLands() {
        assertEquals(48f, SectionMotion.translationAt(48f, 0f), 0f)
        assertEquals(-48f, SectionMotion.translationAt(-48f, 0f), 0f)
        assertEquals(0f, SectionMotion.translationAt(48f, 1f), 0f)
        assertEquals(0f, SectionMotion.translationAt(-48f, 1f), 0f)
        assertTrue("most of the way within 200 ms", kotlin.math.abs(SectionMotion.translationAt(48f, 200f / SectionMotion.DURATION_MS)) < 2f)
    }

    @Test fun noActivityUnderNothing() {
        assertNull(TileLaunch.activityOf(null))
        assertNull("nothing recorded", TileLaunch.peekForTest())
    }
}
