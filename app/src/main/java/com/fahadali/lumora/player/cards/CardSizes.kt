package com.fahadali.lumora.player.cards

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * [h] as a whole, even number of pixels (40dp is 112.5 px on the Fold: 113 laid out). A fully round
 * button's halo (lumoraGlow) is nine slices meeting at its middle; at an odd height its top and
 * bottom slices overlap by a pixel, and that row, drawn twice, showed as a bright seam running out
 * of the button's sides.
 */
@Composable
internal fun haloSafeHeight(h: Dp): Dp {
    val d = LocalDensity.current
    return with(d) { (h.roundToPx() and 1.inv()).toDp() }
}

/** [w] floored to whole pixels: six of them and their gaps never add up past the row they share. */
@Composable
internal fun floorWidth(w: Dp): Dp {
    val d = LocalDensity.current
    return with(d) { w.toPx().toInt().toDp() }
}
