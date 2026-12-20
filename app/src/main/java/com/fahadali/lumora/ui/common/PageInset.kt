package com.fahadali.lumora.ui.common

import android.content.Context
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.lumen.DeskMetrics

/**
 * The page's side inset (Lumora Cinematic, docs/DESIGN_CINEMATIC.md 2): 16dp under 600dp (the
 * Fold's cover screen), 24dp from 600dp (unfolded), 32dp from 840dp (tablets), the same number as
 * [CineSizes.insetDp]. One value for the hero's text column and every row's title and cards, so
 * their start edges line up (unfolded they didn't: the hero used 32 / 40, the rows 24).
 *
 * The width is the page's own, [DeskMetrics.widthDp]: the window's (the desk is gone).
 */
object PageInset {
    fun dp(context: Context): Int = CineSizes.insetDp(DeskMetrics.widthDp(context))
    fun px(context: Context): Int = (dp(context) * context.resources.displayMetrics.density).toInt()
}
