package com.fahadali.lumora.tv.player

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.fahadali.lumora.R
import com.fahadali.lumora.data.SkipSegments
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * "Skip intro" / "Skip recap" / "Skip credits" on TV (R3-09, T51; Netflix TV style). The segment
 * comes from SkipSegments (IntroDB / AniSkip, the phone's source) through
 * [TvPlayerRules.skipSegmentAt]; [labelFor] gives the words for its type.
 *
 * LOOK (check on the emulator; R3-11 wires it): an OPAQUE pill at the bottom end, 48dp in
 * ([TvColors.SURFACE_HI], 52dp tall, 26dp corners, no shadow): the label in 16sp TEXT with the
 * skip icon after it, and "Press OK" under the label in 13sp TEXT2 while the controls are hidden
 * ([setControlsShown] false). With the controls up it loses the hint and is lifted over the bottom
 * row by what R3-11 passes. It slides in from the end edge by translation (220 ms).
 *
 * KEYS: it never takes focus. R3-11 gives it the key first while the controls are hidden
 * ([onKey], ACTION_DOWN): OK skips (hides the pill, then onSkip); nothing else is its own.
 *
 * Its view goes into [host] when constructed (on top of what is there). Safe in any order.
 */
class TvSkipPill(private val host: FrameLayout) {
    private val ctx = host.context
    private var up = false
    private var onSkip: (() -> Unit)? = null
    private var lift: android.animation.ValueAnimator? = null

    /** Up (or coming up) and taking OK. */
    val isShown: Boolean get() = up

    private val label = ctx.tvText(16f, TvColors.TEXT, bold = true)
    private val hint = ctx.tvText(13f, TvColors.TEXT2).apply { text = ctx.getString(R.string.tv_r3pp_press_ok) }
    private val icon = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_skip_next)
        imageTintList = ColorStateList.valueOf(TvColors.TEXT)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val pill = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(52)
        setPadding(ctx.dp(24), ctx.dp(7), ctx.dp(20), ctx.dp(7))
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(26).toFloat() }
        isFocusable = false
        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            // Its own width said: a column takes the default (as wide as the column) from its other line, and "Skip intro"
            // was cut to the width of "Press OK".
            addView(label, LinearLayout.LayoutParams(-2, -2))
            addView(hint, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(3) })
        }, LinearLayout.LayoutParams(-2, -2))
        addView(icon, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(12) })
    }

    init {
        host.addView(pill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = ctx.dp(48)
            bottomMargin = ctx.dp(48)
        })
    }

    /** Offers a skip labelled [label]; OK calls [onSkip]. Again while shown: new words and callback, no new slide. */
    fun show(label: CharSequence, onSkip: () -> Unit) {
        this.onSkip = onSkip
        if (!android.text.TextUtils.equals(this.label.text, label)) this.label.text = label
        pill.contentDescription = label
        if (up) return
        up = true
        TvParts.slideIn(pill, ctx.dp(200))
    }

    /** Safe when not shown. */
    fun hide() {
        if (!up) return
        up = false
        TvParts.slideOut(pill, stillWanted = { up })
    }

    /** The controls came up ([shown]: no "Press OK", lifted by [liftPx]) or went. */
    fun setControlsShown(shown: Boolean, liftPx: Int = 0) {
        hint.isVisible = !shown
        lift = TvParts.lift(pill, lift, if (shown) -liftPx.toFloat() else 0f)
    }

    /** The remote while the controls are hidden: OK skips. True: used up. */
    fun onKey(event: KeyEvent): Boolean {
        if (!up || !TvParts.isOk(event.keyCode)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            Motion.confirm(pill)
            val skip = onSkip
            hide()
            skip?.invoke()
        }
        return true
    }

    companion object {
        /** "Skip intro" / "Skip recap" / "Skip credits" for a segment's type (a scene after the credits: none). */
        fun labelFor(context: Context, type: SkipSegments.Type): CharSequence? = when (type) {
            SkipSegments.Type.INTRO -> context.getString(R.string.tv_r3pp_skip_intro)
            SkipSegments.Type.RECAP -> context.getString(R.string.tv_r3pp_skip_recap)
            SkipSegments.Type.CREDITS -> context.getString(R.string.tv_r3pp_skip_credits)
            SkipSegments.Type.POST_CREDITS -> null
        }
    }
}
