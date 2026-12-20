package com.fahadali.lumora.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.abs

/**
 * The gesture bar's protection (W2-SHELL): the page's deep colour, solid over the gesture bar
 * ([solidPx]) and fading to clear above it. It shows only where there IS a gesture bar (EdgeToEdge
 * hides it with a 0 inset or the keyboard up: r4's black strip), and only matters while the bottom
 * bar has slid away (the bar covers it otherwise).
 *
 * No page capture, no RenderEffect, no blur (it used to record the page into a RenderNode every
 * frame of a scroll). One unit-height shader per colour, stretched by the canvas; nothing redraws
 * while the page scrolls. Purely visual: touches fall through.
 */
class FrostedEdgeView(context: Context) : View(context) {

    /** Distance from the screen edge that stays solid (the system bar itself). */
    var solidPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val plainPage: Int by lazy { PageColor.of(context) }
    private var lumenDeep = 0
    private val pageColor: Int get() = if (lumenDeep != 0) lumenDeep else plainPage

    private val solid = Paint()
    private val fade = Paint().apply { isDither = true }
    private var builtColor = 0

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // The title's deep page colour while Living art is on (followed in visible steps during the
        // host's 600 ms fade, and on its last frame).
        com.fahadali.lumora.ui.lumen.Lumen.follow(this) { f ->
            val c = f?.let { com.fahadali.lumora.ui.lumen.Lumen.pageOf(context, it).deep or OPAQUE } ?: 0
            if (c == lumenDeep) return@follow
            val last = f == null || f.t >= 1f || lumenDeep == 0 || c == 0
            if (!last && channelDelta(c, lumenDeep) < COLOR_STEP) return@follow
            lumenDeep = c
            invalidate()
        }
    }

    /** Kept for old callers: there is nothing to re-sample. */
    @Suppress("UNUSED_PARAMETER")
    fun kick(durationMs: Long = 0L) = Unit

    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val c = pageColor
        if (c != builtColor) {
            builtColor = c
            val rgb = c and 0x00FFFFFF
            // Clear at the top of the view, opaque where the gesture bar starts.
            fade.shader = LinearGradient(
                0f, 0f, 0f, 1f,
                intArrayOf(rgb, rgb or (0x99 shl 24), rgb or OPAQUE),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val w = width.toFloat()
        val h = height.toFloat()
        val solidTop = (h - solidPx).coerceAtLeast(0f)
        if (solidPx > 0) {
            solid.color = c or OPAQUE
            canvas.drawRect(0f, solidTop, w, h, solid)
        }
        if (solidTop > 0f) {
            val saved = canvas.save()
            canvas.scale(1f, solidTop)
            canvas.drawRect(0f, 0f, w, 1f, fade)
            canvas.restoreToCount(saved)
        }
    }

    private fun channelDelta(a: Int, b: Int): Int = maxOf(
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
        abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
        abs((a and 0xFF) - (b and 0xFF)),
    )

    private companion object {
        const val OPAQUE = -0x1000000 // 0xFF000000
        const val COLOR_STEP = 10
    }
}
