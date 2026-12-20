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

    /**
     * From this window width (dp) the shell has the navigation rail instead of the bottom bar: the Fold's
     * open inner screen held upright (802dp) and anything wider. Medium windows under it (split screen,
     * small tablets) keep the Centered bar.
     */
    const val RAIL_DP = 800

    /**
     * From this window width (dp) a secondary page that has a list and a detail of its own shows them
     * side by side (Settings, Downloads): the Fold's open inner screen upright (802dp) and wider.
     * NOT the desk (gone for good, see above): a TITLE still always opens its own full page, never a
     * pane beside a list. Only a page's own two halves share the screen.
     */
    const val TWO_PANE_DP = RAIL_DP

    /** The old name of [UNFOLDED_DP], for callers that haven't moved yet. */
    const val MIN_DESK_DP = UNFOLDED_DP

    /** The width a page lays itself out in (dp): the window's. */
    fun widthDp(context: Context): Int = context.resources.configuration.screenWidthDp
}
