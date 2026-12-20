package com.fahadali.lumora.ui.lumen

import android.content.Context

/**
 * The page's width. The two-pane desk is gone for good (the owner, 2026-10-29; W2-SHELL, W2-SWEEP):
 * there is no stage and no left pane, so a page is always as wide as its window. The name stays
 * because every page sizes itself through [widthDp] (PageInset, CineSizes callers, the grids).
 */
object DeskMetrics {

    /** From this window width (dp) a screen counts as unfolded / wide (the Fold's inner screen is 802dp). */
    const val UNFOLDED_DP = 600

    /** The old name of [UNFOLDED_DP], for callers that haven't moved yet. */
    const val MIN_DESK_DP = UNFOLDED_DP

    /** The width a page lays itself out in (dp): the window's. */
    fun widthDp(context: Context): Int = context.resources.configuration.screenWidthDp
}
