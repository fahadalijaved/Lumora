package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView

/**
 * A title's logo, standing on the lines under it: as big as its box lets it be, at the start and at the FOOT of it. (Fitted from the top, a
 * wide logo left a hole between itself and the year.)
 */
internal class TvLogoView(context: Context) : ImageView(context) {
    private val m = Matrix()

    init {
        scaleType = ScaleType.MATRIX
    }

    private fun stand() {
        val d = drawable ?: return
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0 || width == 0 || height == 0) return
        val k = minOf(width / w.toFloat(), height / h.toFloat())
        m.setScale(k, k)
        m.postTranslate(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) width - w * k else 0f, height - h * k)
        imageMatrix = m
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        stand()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        stand()
    }
}
