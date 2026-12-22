package com.fahadali.lumora.tv

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/**
 * Remote focus for the TV player and its panels, Nuvio-style (TvFocus): the focused row or button
 * turns white with dark text / icons. Touch never sees it (focus only exists with a remote).
 */
object RemoteFocus {
    private val DARK: Int get() = TvColors.ON_FOCUS
    private const val ROUND = 10_000f

    /** A list row: white rounded highlight (inset from the edges), dark text and icons. */
    fun row(v: View, radiusPx: Float, insetPx: Int = 0, onFocus: ((Boolean) -> Unit)? = null, insetVerticalPx: Int = 0) {
        v.isFocusable = true
        var rest: Drawable? = null
        val lit = InsetDrawable(GradientDrawable().apply { cornerRadius = radiusPx; setColor(TvColors.FOCUS_FILL) }, insetPx, insetVerticalPx, insetPx, insetVerticalPx)
        // The row's own focus / ripple foreground would draw a grey bar behind the pill.
        v.foreground = null
        v.setOnFocusChangeListener { _, has ->
            // Swapping backgrounds also swaps the drawable's padding in: keep the row's own.
            val l = v.paddingLeft; val t = v.paddingTop; val r = v.paddingRight; val b = v.paddingBottom
            if (has) { rest = v.background; v.background = lit } else if (v.background === lit) v.background = rest
            v.setPadding(l, t, r, b)
            tint(v, if (has) DARK else null)
            onFocus?.invoke(has)
        }
    }

    /** A round / pill button: white when focused (dark icon on it), a little bigger. */
    fun button(v: View, scale: Float = 1.1f, onFocus: ((Boolean) -> Unit)? = null) {
        v.isFocusable = true
        var rest: Drawable? = null
        var restTint: ColorStateList? = null
        v.setOnFocusChangeListener { _, has ->
            if (has) {
                rest = v.background
                restTint = v.backgroundTintList
                v.backgroundTintList = null
                // A radius far past half the side: always a circle / pill (the view's own size could still be 0
                // when focus arrives before layout, which drew a SQUARE white fill).
                v.background = GradientDrawable().apply { cornerRadius = ROUND; setColor(TvColors.FOCUS_FILL) }
            } else {
                v.background = rest
                v.backgroundTintList = restTint
            }
            tint(v, if (has) DARK else null)
            if (scale != 1f) v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f).setDuration(150).start()
            onFocus?.invoke(has)
        }
    }

    /** Dark text / icons on a focused button's fill; each view's own colours come back after. */
    private fun tint(v: View, color: Int?) {
        when (v) {
            is TextView -> {
                @Suppress("UNCHECKED_CAST")
                val saved = (v.getTag(com.fahadali.lumora.R.id.focus_ring_saved) as? Pair<ColorStateList, ColorStateList?>)
                    ?: (v.textColors to v.compoundDrawableTintList).also { v.setTag(com.fahadali.lumora.R.id.focus_ring_saved, it) }
                if (color != null) {
                    v.setTextColor(color)
                    v.compoundDrawableTintList = ColorStateList.valueOf(color)
                    v.compoundDrawablesRelative.forEach { it?.setTint(color) }
                } else {
                    v.setTextColor(saved.first)
                    v.compoundDrawableTintList = saved.second
                    if (saved.second == null) v.compoundDrawablesRelative.forEach { it?.setTint(Color.WHITE) }
                    v.setTag(com.fahadali.lumora.R.id.focus_ring_saved, null)
                }
            }
            is ImageView -> {
                val saved = v.getTag(com.fahadali.lumora.R.id.focus_ring_saved) as? ColorStateList
                    ?: (v.imageTintList ?: ColorStateList.valueOf(Color.WHITE)).also { v.setTag(com.fahadali.lumora.R.id.focus_ring_saved, it) }
                if (color != null) v.imageTintList = ColorStateList.valueOf(color)
                else { v.imageTintList = saved; v.setTag(com.fahadali.lumora.R.id.focus_ring_saved, null) }
            }
            is ViewGroup -> for (i in 0 until v.childCount) tint(v.getChildAt(i), color)
        }
    }

    /**
     * Keeps remote focus inside [keep] (a panel over the player): every other child of [host] stops
     * taking focus until the returned function is called.
     */
    fun trap(host: ViewGroup, vararg keep: View): () -> Unit {
        val saved = ArrayList<Pair<ViewGroup, Int>>()
        for (i in 0 until host.childCount) {
            val c = host.getChildAt(i) as? ViewGroup ?: continue
            if (keep.any { it === c }) continue
            saved += c to c.descendantFocusability
            c.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        return { saved.forEach { (c, f) -> c.descendantFocusability = f } }
    }
}
