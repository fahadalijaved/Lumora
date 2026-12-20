package com.fahadali.lumora.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import coil3.request.crossfade
import coil3.request.error
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Motion

/**
 * Shown in the player when a stream has sound but no picture (radio channels, audio-only VOD):
 * the artwork, the title and a little equaliser, instead of a black screen that looks broken.
 */
class AudioOnlyCard(context: Context) : LinearLayout(context) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { cornerRadius = 24 * d; setColor(0xFF2A2A2E.toInt()) }
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        elevation = 12 * d
    }
    private val title = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 20f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val eq = Equalizer(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isClickable = false
        visibility = GONE
        addView(art, LayoutParams(dp(150), dp(150)))
        addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(eq, LayoutParams(dp(18), dp(14)).apply { marginEnd = dp(8) })
            addView(TextView(context).apply {
                setText(R.string.audio_only)
                setTextColor(0xB3FFFFFF.toInt())
                textSize = 14f
            })
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    fun show(name: String, artwork: String?) {
        title.text = name
        art.load(artwork) { crossfade(true); error(R.drawable.tv_ic_audio) }
        if (artwork.isNullOrBlank()) art.setImageResource(R.drawable.tv_ic_audio)
        if (visibility != VISIBLE) {
            visibility = VISIBLE
            alpha = 0f; scaleX = 0.94f; scaleY = 0.94f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.MEDIUM).setInterpolator(Motion.DECELERATE).start()
        }
    }

    fun hide() {
        if (visibility != VISIBLE) return
        animate().cancel()
        visibility = GONE
    }

    /** Bars move while sound plays, rest when paused. */
    fun setPlaying(playing: Boolean) = eq.setPlaying(playing)

    private class Equalizer(context: Context) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt() }
        private val r = RectF()
        private var t = 0f
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
        }

        fun setPlaying(playing: Boolean) {
            if (playing && !anim.isStarted && isAttachedToWindow) anim.start()
            if (!playing) { anim.cancel(); t = 0f; invalidate() }
        }

        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val bars = 3
            val gap = width / (bars * 2f - 1)
            for (i in 0 until bars) {
                val phase = (t * 2 * Math.PI + i * 2.1).toFloat()
                val h = height * (0.35f + 0.65f * ((kotlin.math.sin(phase) + 1) / 2)).let { if (t == 0f) 0.35f else it }
                val x = i * gap * 2
                r.set(x, height - h, x + gap, height.toFloat())
                c.drawRoundRect(r, gap / 2, gap / 2, p)
            }
        }
    }
}
