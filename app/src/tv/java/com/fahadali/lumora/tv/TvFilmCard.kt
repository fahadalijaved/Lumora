package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A film on its way (2026-12-23, the owner: "i really really hate this loading screen doesnt go with rest of the app at
 * all"): the page's colour field with the title as a card in the middle, Home's hero card in its own light. Its EDGE is how
 * far it is: light runs round it as the source is found and the film buffers, and the glow grows with it. When the film is
 * there the card opens into it ([open]).
 *
 * Looking for the best source ([TvSources.play]) and the player's loading cover are this same card in the same place, so
 * from Play to the film nothing jumps.
 */
class TvFilmCard(context: Context) : FrameLayout(context) {
    /** Pure black: nothing behind the card but its own glow. */
    private val field = BreathingField(context).apply { still = true; isVisible = !com.fahadali.lumora.data.ThemePrefs.pureBlack }
    private val art = FrameLayout(context)
    private val backdrop by lazy { TvBackdrop(art, card = true) }
    private val logo = ImageView(context).apply {
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_START
        maxWidth = context.dp(290)
        maxHeight = context.dp(96)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isVisible = false
    }
    private val name = context.tvText(30f, lines = 2).apply { typeface = TV_TITLE }
    private val line = context.tvText(17f, TvColors.TEXT, bold = true).apply { isVisible = false }
    private val card = FrameLayout(context).apply {
        background = TvLit(TvLight::card).apply { cornerRadius = context.dp(RADIUS_DP).toFloat() }
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        addView(art, LayoutParams(-1, -1))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(logo, LinearLayout.LayoutParams(-2, -2))
            addView(name, LinearLayout.LayoutParams(-2, -2))
            addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(10) })
        }, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(context.dp(30), 0, context.dp(30), context.dp(26)) })
    }
    private val edge = Edge(context)
    private var picture: String? = null
    private var logoUrl: String? = null

    val title: String get() = name.text.toString()
    val sub: String? get() = line.text?.toString()?.takeIf { line.isVisible && it.isNotBlank() }

    init {
        clipChildren = false
        // Opaque from the first frame: what played before stays on the video surface under it.
        background = TvLit(TvLight::deep)
        addView(field, LayoutParams(-1, -1))
        addView(edge, LayoutParams(context.dp(CARD_W_DP + 2 * REACH_DP), context.dp(CARD_H_DP + 2 * REACH_DP), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = context.dp(TOP_DP - REACH_DP) })
        addView(card, LayoutParams(context.dp(CARD_W_DP), context.dp(CARD_H_DP), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = context.dp(TOP_DP) })
        TvLight.follow(this) {
            field.show(TvLight.now, picture.takeIf { TvLight.own }, null)
            edge.invalidate()
        }
    }

    /** Another title: nothing of the last one is left. */
    fun clear() {
        picture = null
        logoUrl = null
        backdrop.show(null)
        logo.animate().cancel()
        logo.setImageDrawable(null)
        logo.isVisible = false
        name.isVisible = true
        edge.set(0f, animate = false)
    }

    fun words(title: String, sub: String?) {
        name.text = title
        name.isVisible = !logo.isVisible
        logo.contentDescription = title
        line.text = sub.orEmpty()
        line.isVisible = !sub.isNullOrBlank()
    }

    /** Its picture: the backdrop; [poster] only when that can't be had. The first good one stays. */
    fun picture(url: String?, poster: String? = null) {
        val u = url?.takeIf { it.isNotBlank() } ?: poster?.takeIf { it.isNotBlank() } ?: return
        if (picture != null) return
        picture = u
        backdrop.show(u) { ok -> if (!ok && poster != null && poster != u && picture == u && isAttachedToWindow) backdrop.show(poster) }
        field.show(TvLight.now, u.takeIf { TvLight.own }, null)
    }

    fun logo(url: String?) {
        if (url.isNullOrBlank() || logoUrl != null) return
        logoUrl = url
        val there = ArtPrefetch.memoryBitmap(context, url)
        if (there != null) {
            logo.setImageBitmap(there)
            showLogo(fade = false)
            return
        }
        logo.load(url) {
            crossfade(false)
            size(1280, 480)
            scale(Scale.FIT)
            precision(Precision.INEXACT)
            listener(onSuccess = { _, _ -> if (logoUrl == url) showLogo(fade = true) })
        }
    }

    private fun showLogo(fade: Boolean) {
        logo.isVisible = true
        name.isVisible = false
        logo.alpha = if (fade) 0f else 1f
        if (fade) logo.animate().alpha(1f).setDuration(200).start()
        val b = (logo.drawable as? BitmapDrawable)?.bitmap ?: return
        val url = logoUrl
        (context as? LifecycleOwner)?.lifecycleScope?.launch {
            val cut = withContext(Dispatchers.Default) { TvArt.ink(b) } ?: return@launch
            if (logoUrl == url) logo.setImageBitmap(cut)
        }
    }

    /** 0..1 round the edge. */
    fun progress(p: Float, animate: Boolean = true) = edge.set(p, animate)

    /** The light breathes while it waits. */
    fun waiting(on: Boolean) = edge.breathe(on)

    /** The film is there: the card grows into the screen and fades off it. */
    fun open(then: () -> Unit) {
        edge.breathe(false)
        edge.animate().alpha(0f).setDuration(90).start()
        val k = maxOf(width / card.width.coerceAtLeast(1).toFloat(), height / card.height.coerceAtLeast(1).toFloat())
        card.animate().scaleX(k).scaleY(k).translationY(height / 2f - (card.top + card.height / 2f)).setDuration(OPEN_MS).setInterpolator(Motion.EMPHASIZED).start()
        animate().alpha(0f).setStartDelay(OPEN_MS / 3).setDuration(OPEN_MS * 2 / 3).setInterpolator(Motion.STANDARD).withEndAction {
            rest()
            then()
        }.start()
    }

    /** As it was before [open]. */
    fun rest() {
        animate().cancel()
        card.animate().cancel()
        edge.animate().cancel()
        alpha = 1f
        edge.alpha = 1f
        card.scaleX = 1f
        card.scaleY = 1f
        card.translationY = 0f
        edge.breathe(false)
    }

    /** Lets the big picture go (the same title's next cover bakes it back). */
    fun release() {
        backdrop.show(null)
        picture = null
    }

    /**
     * The card's edge and its glow: a faint line all the way round, the light on it from the top clockwise as far as it
     * is, and the halo behind, brighter as it fills. Its own view under the card, so only it is drawn again.
     */
    private class Edge(context: Context) : View(context) {
        private val reach = context.dp(REACH_DP).toFloat()
        private val radius = context.dp(RADIUS_DP).toFloat()
        private val thick = context.dp(5).toFloat()
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = thick; strokeCap = Paint.Cap.ROUND }
        private val halo = Paint()
        private val dst = RectF()
        private val whole = Path()
        private val part = Path()
        private val measure = PathMeasure()
        private var filled = 0f
        private var anim: ValueAnimator? = null
        private var breath = 0f
        private var since = 0L
        private val step = object : Runnable {
            override fun run() {
                // 15 times a second is enough for a slow glow, and leaves the decoder the rest.
                val t = (android.os.SystemClock.uptimeMillis() - since) / BREATH_MS
                breath = (0.5 - 0.5 * kotlin.math.cos(t * 2 * Math.PI)).toFloat()
                invalidate()
                postDelayed(this, STEP_MS)
            }
        }

        fun set(p: Float, animate: Boolean) {
            val to = p.coerceIn(0f, 1f)
            anim?.cancel()
            if (!animate || !isShown) {
                filled = to
                invalidate()
                return
            }
            anim = ValueAnimator.ofFloat(filled, to).apply {
                duration = 420
                interpolator = Motion.DECELERATE
                addUpdateListener { filled = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun breathe(on: Boolean) {
            removeCallbacks(step)
            breath = 0f
            if (on && ValueAnimator.areAnimatorsEnabled()) {
                since = android.os.SystemClock.uptimeMillis()
                post(step)
            } else invalidate()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            removeCallbacks(step)
            anim?.cancel()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            // Round the card, half the line outside it; from the middle of the top, clockwise.
            val o = reach - thick / 2f + 1f
            val r = radius + thick / 2f
            val l = o; val t = o; val e = w - o; val b = h - o
            whole.reset()
            whole.moveTo(w / 2f, t)
            whole.lineTo(e - r, t)
            whole.arcTo(e - 2 * r, t, e, t + 2 * r, -90f, 90f, false)
            whole.lineTo(e, b - r)
            whole.arcTo(e - 2 * r, b - 2 * r, e, b, 0f, 90f, false)
            whole.lineTo(l + r, b)
            whole.arcTo(l, b - 2 * r, l + 2 * r, b, 90f, 90f, false)
            whole.lineTo(l, t + r)
            whole.arcTo(l, t, l + 2 * r, t + 2 * r, 180f, 90f, false)
            whole.close()
            measure.setPath(whole, false)
        }

        override fun onDraw(canvas: Canvas) {
            if (LumoraPrefs.glow(context)) {
                val level = (0.30f + 0.50f * filled + 0.20f * breath).coerceAtMost(1f)
                canvas.save()
                canvas.translate(reach, reach)
                drawLumoraHalo(canvas, width - 2 * reach, height - 2 * reach, radius, reach, TvLight.glow, level, halo, dst)
                canvas.restore()
            }
            line.color = 0x2EFFFFFF
            canvas.drawPath(whole, line)
            if (filled <= 0f) return
            part.rewind()
            measure.getSegment(0f, measure.length * filled, part, true)
            line.color = TvLight.accent
            canvas.drawPath(part, line)
        }
    }

    companion object {
        /** Where the words and buttons under the card start. */
        const val FOOT_DP = 414
        private const val TOP_DP = 40
        private const val CARD_W_DP = 624
        private const val CARD_H_DP = 351
        private const val RADIUS_DP = 32
        private const val REACH_DP = 34
        private const val OPEN_MS = 360L
        private const val BREATH_MS = 2_600.0
        private const val STEP_MS = 66L
    }
}
