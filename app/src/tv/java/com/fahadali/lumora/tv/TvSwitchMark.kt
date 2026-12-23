package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.ColorUtils

/** On or off at the end of a row, read from the sofa: the row itself is what is pressed. [lit]: the row has the focus. */
internal class TvSwitchMark(context: Context, private val on: Boolean) : View(context) {
    var lit = false
        set(v) {
            field = v
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(46), dp(26))

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2f
        val ink = if (lit) TvColors.ON_FOCUS else TvLight.accent
        paint.color = when {
            on -> ink
            lit -> ColorUtils.setAlphaComponent(TvColors.ON_FOCUS, 0x38)
            else -> 0x30FFFFFF
        }
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, paint)
        paint.color = when {
            on -> if (lit) TvLight.accent else TvLight.onAccent
            lit -> TvColors.ON_FOCUS
            else -> 0xB3FFFFFF.toInt()
        }
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        canvas.drawCircle(if (on != rtl) width - r else r, r, r - dp(if (on) 4 else 6), paint)
    }
}
