package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import com.fahadali.lumora.tv.TvMapRules.Spot

/**
 * A key of the remote, drawn: an arrow, or OK. Drawn and not written (2026-12-23, the owner: "the arrow buttons ... dont seem centered to
 * the circle"): a letter ▲ sits where its font puts it, off the middle, and elsewhere in another font.
 */
internal class TvKeycap(context: Context, private val spot: Spot) : View(context) {
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path()
    private val box = Rect()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        ink.pathEffect = CornerPathEffect(dp(2).toFloat())
        TvLight.follow(this) { invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        back.color = TvLight.accent
        canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, back)
        ink.color = TvLight.onAccent
        if (spot == Spot.MIDDLE) {
            ink.typeface = TV_TITLE
            ink.textSize = h * 0.5f
            ink.getTextBounds("OK", 0, 2, box)
            canvas.drawText("OK", w / 2f - box.exactCenterX(), h / 2f - box.exactCenterY(), ink)
            return
        }
        // Pointing up, turned to its side. A triangle looks centred between the middle of its box and its centre of weight.
        val half = h * 0.21f
        val tall = h * 0.34f
        val off = tall / 12f
        arrow.rewind()
        arrow.moveTo(0f, -tall / 2f - off)
        arrow.lineTo(half, tall / 2f - off)
        arrow.lineTo(-half, tall / 2f - off)
        arrow.close()
        canvas.save()
        canvas.translate(w / 2f, h / 2f)
        canvas.rotate(when (spot) { Spot.RIGHT -> 90f; Spot.DOWN -> 180f; Spot.LEFT -> 270f; else -> 0f })
        canvas.drawPath(arrow, ink)
        canvas.restore()
    }
}
