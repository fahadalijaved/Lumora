package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import androidx.core.graphics.ColorUtils
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.ArtPalette

/**
 * A page lit by one thing on it (a profile's picture): the deep of its colour, its light from above it, and a low one in the far corner.
 * [wear] glides from one to the next. Pure black: black, and the halos alone. Nothing runs while it stands still.
 */
internal class TvGlowPage(context: Context) : View(context) {
    private class Light(val deep: Int, val low: Int, val x: Float)

    private var from: Light? = null
    private var to: Light? = null
    private var t = 1f
    private var anim: ValueAnimator? = null
    private val unit = RadialGradient(0f, 0f, 1f, intArrayOf(0x66FFFFFF, 0x30FFFFFF, 0x0DFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.36f, 0.7f, 1f), Shader.TileMode.CLAMP)
    private val place = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = unit }

    /** [x]: where it stands, in this page's pixels. */
    fun wear(p: ArtPalette, x: Float) {
        val roles = p.page(true)
        val next = Light(roles.deep, roles.mid, x)
        val now = to
        if (now != null && now.deep == next.deep && now.low == next.low && now.x == x) return
        anim?.cancel()
        from = at()
        to = next
        if (from == null || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
            t = 1f
            return invalidate()
        }
        t = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MS
            interpolator = Motion.EMPHASIZED
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** What is on screen this moment (a glide cut short goes on from there). */
    private fun at(): Light? {
        val b = to ?: return null
        val a = from?.takeIf { t < 1f } ?: return b
        fun mix(p: Int, q: Int) = ColorUtils.blendARGB(p, q, t.coerceIn(0f, 1f))
        return Light(mix(a.deep, b.deep), mix(a.low, b.low), a.x + (b.x - a.x) * t)
    }

    override fun onDraw(canvas: Canvas) {
        if (ThemePrefs.pureBlack) return canvas.drawColor(Color.BLACK)
        val l = at() ?: return canvas.drawColor(TvLight.deep)
        canvas.drawColor(l.deep)
        // From above and from a far corner, as Home's page is lit; never a patch behind the picture: the light there is its ring's.
        pool(canvas, l.low, l.x, -height * 0.25f, width * 0.62f, 255)
        pool(canvas, l.low, width * 0.98f, height * 1.06f, width * 0.5f, 170)
    }

    private fun pool(canvas: Canvas, c: Int, x: Float, y: Float, r: Float, alpha: Int) {
        place.setScale(r, r)
        place.postTranslate(x, y)
        unit.setLocalMatrix(place)
        paint.colorFilter = PorterDuffColorFilter(c or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
        paint.alpha = alpha
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        t = 1f
        super.onDetachedFromWindow()
    }

    private companion object {
        const val GLIDE_MS = 520L
    }
}
