package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Test

/** The desk is gone (W2-SWEEP): a page is as wide as its window; only the unfolded edge is a number. */
class DeskMetricsTest {

    @Test
    fun theUnfoldedEdgeIs600dp() {
        assertEquals(600, DeskMetrics.UNFOLDED_DP)
        // The old name answers the same until its last caller moves.
        assertEquals(DeskMetrics.UNFOLDED_DP, DeskMetrics.MIN_DESK_DP)
    }
}
