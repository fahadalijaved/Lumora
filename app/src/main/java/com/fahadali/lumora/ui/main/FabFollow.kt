package com.fahadali.lumora.ui.main

import com.fahadali.lumora.ui.common.NavMetrics

/**
 * How the profile button at the bottom goes with the bar (dp and fractions, pure: FabFollowTest). The owner,
 * 2026-12-22: "if bottom is supposed to minimize or hide or whatever pfp icon should too". Every number is a
 * function of the bar's OWN fold ([com.fahadali.lumora.ui.common.FloatingBarHider.fold]), never a second animation.
 *
 * - Shrink to icons: it becomes M3E's small FAB (40dp) and sinks with the bar's top, keeping its corner.
 * - Collapse to one: it comes down to the pill's line, at the other edge; both are 56dp tall, so they stand as one row.
 * - Hide: it leaves under the screen's edge in the bar's time, and comes back with it.
 */
internal object FabFollow {
    const val FACE = 56f
    const val SMALL = 40f

    /** Over the bar's top: at full size, and over the shrunk bar. */
    const val GAP = 16f
    const val SMALL_GAP = 12f

    /** How far down from its place over the full bar. */
    fun down(fold: Float, collapse: Boolean): Float =
        if (collapse) fold * (NavMetrics.BAR_DP + GAP)
        else fold.coerceIn(0f, 1f) * (NavMetrics.BAR_DP - NavMetrics.COMPACT_DP + GAP - SMALL_GAP)

    /** Its size, about its bottom end corner. */
    fun scale(fold: Float, collapse: Boolean): Float =
        if (collapse) 1f else 1f + (SMALL / FACE - 1f) * fold.coerceIn(0f, 1f)

    /** How far the compact bar's top sits under the full one's: what shares the row with the button rides on it. */
    fun barSunk(collapsed: Boolean): Float = NavMetrics.BAR_DP - if (collapsed) NavMetrics.PILL_DP else NavMetrics.COMPACT_DP

    /**
     * The menu's rows come out of the button one after the other: row [j] (0 = nearest the button) of [n] at [p], the
     * whole menu's 0..1. All are in place at 1, and a spring's little overshoot is each row's own.
     */
    fun row(p: Float, j: Int, n: Int): Float {
        if (n <= 1) return p.coerceAtLeast(0f)
        val step = minOf(ROW_STEP, ROWS_SPREAD / (n - 1))
        val most = 1f + (p - 1f).coerceAtLeast(0f)
        return ((p - j * step) / (1f - (n - 1) * step)).coerceIn(0f, most)
    }

    private const val ROW_STEP = 0.12f
    private const val ROWS_SPREAD = 0.55f
}
