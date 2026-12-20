package com.fahadali.lumora.ui.main

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * One straight flight: the chosen avatar lifts off "Who's watching?" and glides (shrinking) into
 * the profile avatar in the top strip (ShellTopStrip), fading into it, while Home zooms out into view underneath.
 * Called only once Home is fully loaded, so nothing waits mid-air.
 *
 * The picker is Compose: it hands over a [Start] (where its avatar is, in window coordinates, and
 * what it looks like as a circle), and [Start.onLift] hides its own copy the moment the flying one
 * takes its place.
 */
class ProfileFlight(private val activity: MainActivity) {
    private val content: FrameLayout = activity.findViewById(android.R.id.content)
    private val d = activity.resources.displayMetrics.density
    private val ease = PathInterpolator(0.4f, 0f, 0.2f, 1f)

    /** The avatar as it is on the picker: its [bounds] in the window, its picture, and the hand-over. */
    class Start(
        val bounds: Rect,
        val drawable: Drawable,
        /** A photo (cropped to fill), not a drawn character (drawn to the bounds). */
        val photo: Boolean,
        val onLift: () -> Unit,
    )

    /**
     * Flies [from] into [landing] (the top strip's avatar, window coordinates; null: it fades out
     * where it is). [hideLanding] hides the strip's own avatar while the flying one is in the air
     * (true) and shows it again on landing (false: it settles in with its own small spring).
     */
    fun fly(from: Start, landing: Rect?, hideLanding: (Boolean) -> Unit = {}, then: () -> Unit = {}) {
        val r = from.bounds
        val origin = IntArray(2).also { content.getLocationInWindow(it) }
        val size = r.width().coerceAtLeast(1)
        val v = ImageView(activity).apply {
            setImageDrawable(from.drawable)
            scaleType = if (from.photo) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            elevation = 400 * d
            x = (r.left - origin[0]).toFloat()
            y = (r.top - origin[1]).toFloat()
        }
        content.addView(v, FrameLayout.LayoutParams(size, size))
        from.onLift()
        val done = { (v.parent as? ViewGroup)?.removeView(v); then() }
        if (landing == null || landing.isEmpty) {
            hideLanding(false)
            v.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(320).withEndAction(done).start()
            return
        }
        // Land at the button's real size (the folded avatar is 52dp): it used to arrive small and
        // the button then popped in bigger.
        val s = (minOf(landing.width(), landing.height()).takeIf { it > 0 } ?: (26 * d).toInt()).toFloat() / size
        // The button is empty while the avatar is in the air: it *becomes* the button on landing.
        hideLanding(true)
        v.animate()
            .x(landing.centerX() - origin[0] - size / 2f)
            .y(landing.centerY() - origin[1] - size / 2f)
            .scaleX(s).scaleY(s)
            .setDuration(480).setInterpolator(ease)
            .withEndAction {
                hideLanding(false)
                done()
            }.start()
    }
}
