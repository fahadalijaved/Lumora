package com.fahadali.lumora.player

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog

/**
 * Picture shapes for the player. Fit / Crop / Stretch work on the whole screen; the fixed ratios
 * (16:9, 4:3) shape the picture to that ratio at the largest size the screen allows, so a 4:3
 * channel (or a 16:9 film on the Fold's near-square inner screen) can fill far more of it.
 */
enum class AspectMode(@StringRes val label: Int, val resize: Int, val ratio: Float?) {
    FIT(R.string.aspect_fit, AspectRatioFrameLayout.RESIZE_MODE_FIT, null),
    CROP(R.string.aspect_zoom, AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null),
    STRETCH(R.string.aspect_fill, AspectRatioFrameLayout.RESIZE_MODE_FILL, null),
    WIDE(R.string.aspect_16_9, AspectRatioFrameLayout.RESIZE_MODE_FILL, 16f / 9f),
    CLASSIC(R.string.aspect_4_3, AspectRatioFrameLayout.RESIZE_MODE_FILL, 4f / 3f);

    /** Size [view] for this mode inside its parent ([parentW] x [parentH]). */
    fun apply(view: PlayerView, parentW: Int, parentH: Int) {
        view.resizeMode = resize
        val r = ratio
        val (w, h) = if (r == null || parentW == 0 || parentH == 0) {
            ViewGroup.LayoutParams.MATCH_PARENT to ViewGroup.LayoutParams.MATCH_PARENT
        } else if (parentW.toFloat() / parentH > r) {
            (parentH * r).toInt() to parentH
        } else {
            parentW to (parentW / r).toInt()
        }
        val lp = view.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w || lp.height != h || lp.gravity != Gravity.CENTER) {
            lp.width = w
            lp.height = h
            lp.gravity = Gravity.CENTER
            view.layoutParams = lp
        }
        unstick(view)
    }

    /**
     * A layout asked for while the window is being laid out can leave a parent marked "already asked" for good: every
     * later request stops there and a new shape changes nothing until the player is made again (reported on X,
     * 2026-12-24: Crop did nothing, closing the app fixed it). Two frames on, a request still waiting is
     * passed on by hand.
     */
    private fun unstick(view: PlayerView) {
        view.postOnAnimation {
            view.postOnAnimation {
                val frame = view.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame) ?: view
                if (view.isAttachedToWindow && (frame.isLayoutRequested || view.isLayoutRequested)) {
                    PerfLog.log("shape $name: its layout was stuck, asked again")
                    var up: ViewParent? = view.parent
                    while (up != null) {
                        if (!up.isLayoutRequested) up.requestLayout()
                        up = up.parent
                    }
                }
            }
        }
    }

    companion object {
        fun from(index: Int) = entries.getOrElse(index) { FIT }

        /** Keeps [view] shaped by the current mode whenever its parent changes size (rotation, fold). */
        fun follow(view: PlayerView, mode: () -> AspectMode) {
            val parent = view.parent as View
            parent.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) view.post { mode().apply(view, r - l, b - t) }
            }
        }
    }
}
