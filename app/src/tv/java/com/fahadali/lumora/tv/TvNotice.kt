package com.fahadali.lumora.tv

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Motion

/** A word at the screen's foot, in the page's light: the system's own toasts were white boxes on a TV. One at a time. */
internal object TvNotice {
    fun show(act: Activity, text: Int, long: Boolean = false) = show(act, act.getString(text), long)

    fun show(act: Activity, text: CharSequence, long: Boolean = false) {
        val host = act.window.decorView as? ViewGroup ?: return
        gone(act)
        val pill: TextView = act.tvText(16f, lines = 3).apply {
            id = R.id.tv_notice
            typeface = TV_TITLE
            this.text = text
            gravity = Gravity.CENTER
            setPadding(act.dp(26), act.dp(15), act.dp(26), act.dp(15))
            maxWidth = act.dp(760)
            background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(26).toFloat(); setStroke(act.dp(1), ColorUtils.setAlphaComponent(TvLight.accent, 0x66)) }
            alpha = 0f
            translationY = act.dp(20).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        host.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = act.dp(34) })
        pill.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(Motion.EMPHASIZED).withEndAction {
            pill.animate().alpha(0f).setStartDelay(if (long) LONG_MS else SHORT_MS).setDuration(260).withEndAction { host.removeView(pill) }.start()
        }.start()
    }

    fun gone(act: Activity) {
        val host = act.window.decorView as? ViewGroup ?: return
        host.findViewById<View>(R.id.tv_notice)?.let { it.animate().cancel(); host.removeView(it) }
    }

    private const val SHORT_MS = 2_600L
    private const val LONG_MS = 4_800L
}
