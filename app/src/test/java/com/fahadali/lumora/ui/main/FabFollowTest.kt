package com.fahadali.lumora.ui.main

import com.fahadali.lumora.ui.common.NavMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The profile button at the bottom does what the bar does (the owner, 2026-12-22), and its menu's rows come in order. */
class FabFollowTest {

    /** The button's foot over the bar's foot, from its place over the full bar. */
    private fun foot(fold: Float, collapse: Boolean) = NavMetrics.BAR_DP + FabFollow.GAP - FabFollow.down(fold, collapse)

    @Test fun overTheFullBarItSitsAsItDid() {
        for (collapse in listOf(false, true)) {
            assertEquals(0f, FabFollow.down(0f, collapse), 0f)
            assertEquals(1f, FabFollow.scale(0f, collapse), 0f)
        }
    }

    @Test fun itShrinksAndSinksWithAShrinkingBar() {
        assertEquals("a small FAB", FabFollow.SMALL, FabFollow.FACE * FabFollow.scale(1f, false), 0.01f)
        assertEquals("its gap over the shrunk bar", NavMetrics.COMPACT_DP + FabFollow.SMALL_GAP, foot(1f, false), 0.01f)
        // Never onto the bar on the way: its foot stays over the bar's top at every step of the fold.
        for (i in 0..20) {
            val k = i / 20f
            val top = NavMetrics.BAR_DP - k * (NavMetrics.BAR_DP - NavMetrics.COMPACT_DP)
            assertTrue("over the bar at $k", foot(k, false) >= top + FabFollow.SMALL_GAP - 0.01f)
        }
    }

    @Test fun itStandsBesideTheCollapsedPill() {
        assertEquals("its foot on the pill's", 0f, foot(1f, true), 0.01f)
        assertEquals("as tall as the pill", NavMetrics.PILL_DP, FabFollow.FACE * FabFollow.scale(1f, true), 0.01f)
    }

    @Test fun theMenusRowsComeNearestFirstAndAllArrive() {
        for (n in 1..8) {
            for (j in 0 until n) {
                assertEquals("row $j of $n starts at nothing", 0f, FabFollow.row(0f, j, n), 0.001f)
                assertEquals("row $j of $n arrives", 1f, FabFollow.row(1f, j, n), 0.001f)
                assertTrue("a spring's overshoot stays its own", FabFollow.row(1.03f, j, n) <= 1.031f)
            }
            for (j in 1 until n) for (i in 1..19) {
                assertTrue("the nearer row is never behind", FabFollow.row(i / 20f, j - 1, n) >= FabFollow.row(i / 20f, j, n))
            }
        }
    }
}
