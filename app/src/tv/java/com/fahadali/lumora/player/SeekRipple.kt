package com.fahadali.lumora.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import com.fahadali.lumora.ui.common.Motion

/**
 * Double-tap seek feedback (YouTube / iOS style): a soft arc on the tapped side with chevrons and
 * the running total ("+30s"), plus a ripple from the tap. Draws nothing until [show].
 */
class SeekRipple(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 16 * d
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(6 * d, 0f, 0f, 0x66000000)
    }
    private val chevron = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    private var forward = true
    private var label = ""
    private var shown = 0f
    private var waveR = 0f
    private var waveA = 0f
    private var tapX = 0f
    private var tapY = 0f
    private var fade: ValueAnimator? = null
    private var waveAnim: ValueAnimator? = null
    /** 0..1 travel of the chevron "march", restarted on each tap. */
    private var march = 1f
    private var marchAnim: ValueAnimator? = null

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val hide = Runnable {
        fade?.cancel()
        fade = ValueAnimator.ofFloat(shown, 0f).apply {
            duration = 260
            interpolator = Motion.ACCELERATE
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** One more step on [forward] side; [x], [y] = where the finger landed (view coordinates). */
    fun show(forward: Boolean, label: String, x: Float, y: Float) {
        this.forward = forward
        this.label = label
        tapX = x; tapY = y
        removeCallbacks(hide)
        if (shown < 1f) {
            fade?.cancel()
            fade = ValueAnimator.ofFloat(shown, 1f).apply {
                duration = 160
                interpolator = Motion.DECELERATE
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        waveAnim?.cancel()
        waveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = Motion.DECELERATE
            addUpdateListener {
                val f = it.animatedValue as Float
                waveR = (40 + 140 * f) * d
                waveA = 1f - f
                invalidate()
            }
            start()
        }
        marchAnim?.cancel()
        marchAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 480
            addUpdateListener { march = it.animatedValue as Float; invalidate() }
            start()
        }
        postDelayed(hide, 650)
    }

    override fun onDraw(c: Canvas) {
        if (shown <= 0f || width == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val a = shown
        // The arc: a big circle centred beyond the screen edge, covering ~40% of the width.
        val r = h * 0.95f
        val cx = if (forward) w + r - w * 0.40f else -r + w * 0.40f
        c.save()
        c.clipRect(if (forward) w * 0.55f else 0f, 0f, if (forward) w else w * 0.45f, h)
        arc.alpha = (0x2E * a).toInt()
        c.drawCircle(cx, h / 2, r, arc)
        if (waveA > 0f) {
            wave.alpha = (0x40 * waveA * a).toInt()
            c.drawCircle(tapX, tapY, waveR, wave)
        }
        c.restore()

        // Chevrons + label in the middle of the arc.
        val mx = if (forward) w * 0.80f else w * 0.20f
        val my = h / 2
        val s = 7 * d
        for (i in 0 until 3) {
            // Each chevron lights up in turn (the "marching" arrows).
            val phase = ((march * 3) - i).coerceIn(0f, 1f)
            val lit = if (phase in 0f..1f) 0.35f + 0.65f * (1f - kotlin.math.abs(phase - 0.5f) * 2) else 0.35f
            chevron.alpha = (255 * a * lit).toInt()
            val ox = (i - 1) * (s * 1.6f) * (if (forward) 1 else -1)
            path.reset()
            if (forward) {
                path.moveTo(mx + ox - s / 2, my - s - 14 * d); path.lineTo(mx + ox + s / 2, my - 14 * d); path.lineTo(mx + ox - s / 2, my + s - 14 * d)
            } else {
                path.moveTo(mx + ox + s / 2, my - s - 14 * d); path.lineTo(mx + ox - s / 2, my - 14 * d); path.lineTo(mx + ox + s / 2, my + s - 14 * d)
            }
            c.drawPath(path, chevron)
        }
        text.alpha = (255 * a).toInt()
        c.drawText(label, mx, my + 22 * d, text)
    }
}
