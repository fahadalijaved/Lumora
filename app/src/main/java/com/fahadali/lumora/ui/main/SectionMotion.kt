package com.fahadali.lumora.ui.main

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A tab switch's settle (W4-MOTION, made cheap in W5-MOTION): the page that is shown comes in from
 * the side it lies on ([forward]: from the end, else from the start) over [DISTANCE_DP] on Material 3
 * Expressive's default SPATIAL spring (damping 0.8, stiffness 380: a hair of overshoot).
 *
 * W5-MOTION (the owner: "animations are quite choppy"):
 * - Translation is the whole motion: a RenderNode property, nothing re-recorded or re-rasterised
 *   per frame. No scale any more (every glyph of the page was re-rasterised on each frame of
 *   0.98 -> 1), and no alpha: alpha under 1 on the fragment's root (a ComposeView, overlapping
 *   rendering) is a full-screen offscreen layer (saveLayerAlpha), and it fell on the switch's most
 *   expensive frames (the page's first draw after GONE -> VISIBLE). The page is opaque on every frame
 *   of a settle. The app's own switches keep a short fade (MainActivity's quick rise: [FROM_ALPHA]
 *   -> 1 on [EFFECTS] over [ALPHA_MS]), not the user's tab taps.
 * - It starts on the page's first drawn frame ([whenDrawn]): the caller runs the transaction at once,
 *   and the spring's clock starts once the page has been laid out and drawn at its start position,
 *   not on a vsync while it was still GONE.
 *
 * One ValueAnimator per switch, nothing allocated per frame, nothing left running once it lands.
 * The section transactions keep their `page_none` custom animations (CLAUDE.md "Fragments"): this is
 * the page's own View transform, not a fragment animation. A hidden page must never keep a
 * translationX: [cancel] (and every end, cancelled or not) puts the page at rest. Animations off or
 * power saver ([animates]): the page is simply there.
 */
object SectionMotion {
    /** How far the page travels in (dp). */
    const val DISTANCE_DP = 24f

    /** The expressive scheme's default spatial spring (MotionScheme.expressive()). */
    const val SPATIAL_DAMPING = 0.8f
    const val SPATIAL_STIFFNESS = 380f

    /** The expressive scheme's FAST spatial spring, for small things that snap back (a picture after a pinch), and its time to rest. */
    const val FAST_DURATION_MS = 420L
    val FAST_SPATIAL: Interpolator = SpringInterpolator(0.6f, 800f, FAST_DURATION_MS)

    /** The expressive scheme's FAST effects spring (critically damped): the quick rise's curve. */
    const val FAST_EFFECTS_STIFFNESS = 3800f

    /** Long enough for the spatial spring to come within 0.1% of rest. */
    const val DURATION_MS = 460L

    /**
     * How long the quick rise's fade runs (ms; MainActivity, the app's own switches only): its
     * full-screen alpha layer is gone after a few frames. The fast effects spring is within 1.5% of 1
     * by then. The settle has no alpha at all.
     */
    const val ALPHA_MS = 100L

    /** Where the quick rise's alpha starts: never the bare page (40%). */
    const val FROM_ALPHA = 0.4f

    private val running = WeakHashMap<View, ValueAnimator>()

    /** The spatial spring, 0 -> 1 over [DURATION_MS] (the last frame lands on 1 exactly). */
    val SPATIAL: Interpolator = SpringInterpolator(SPATIAL_DAMPING, SPATIAL_STIFFNESS, DURATION_MS)

    /** The fast effects spring over [ALPHA_MS] (MainActivity's quick rise; never the settle). */
    val EFFECTS: Interpolator = SpringInterpolator(1f, FAST_EFFECTS_STIFFNESS, ALPHA_MS)

    /**
     * Settles [page] in: translationX from ±[DISTANCE_DP] (mirrored right-to-left) to 0, and nothing
     * else (the page stays opaque: alpha 1 from the first frame, so no offscreen layer). A switch while
     * one runs starts again from the new tab's side. Call it from [whenDrawn], so the first value is
     * on the page's first drawn frame.
     */
    fun enter(page: View, forward: Boolean) {
        cancel(page)
        if (!animates(page)) return
        val rtl = page.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val sign = (if (forward) 1f else -1f) * (if (rtl) -1f else 1f)
        val from = sign * DISTANCE_DP * page.resources.displayMetrics.density
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = DURATION_MS
        a.interpolator = LinearInterpolator()
        a.addUpdateListener { va -> apply(page, from, va.animatedFraction) }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (running[page] === animation) running.remove(page)
                rest(page)
            }
        })
        running[page] = a
        apply(page, from, 0f)
        a.start()
    }

    /**
     * Runs [start] on [page]'s next drawn frame (its pre-draw: laid out, about to draw), when
     * [still] holds then and the page is shown; otherwise nothing (a newer switch, the page hidden
     * again before it was drawn). Values set in [start] are on that very frame; an animator started
     * there takes its first time from the next one. The returned listener can be dropped
     * ([OneShotPreDrawListener.removeListener]) by a newer switch.
     */
    fun whenDrawn(page: View, still: () -> Boolean, start: (View) -> Unit): OneShotPreDrawListener =
        page.doOnPreDraw { v -> if (still() && v.isShown) start(v) }

    /** Stops [page]'s settle and puts it at rest (no translation, alpha 1). */
    fun cancel(page: View) {
        running.remove(page)?.cancel()
        rest(page)
    }

    /** Whether a settle is running on [page]. */
    fun isRunning(page: View): Boolean = running[page]?.isRunning == true

    /** Whether a page switch animates at all: animators on (developer options) and power saver off. */
    fun animates(page: View): Boolean =
        ValueAnimator.areAnimatorsEnabled() && !PowerSaver.on(page.context)

    /** The offset at [t] (0..1 of the animator's time) for a settle that starts at [from] px. */
    internal fun translationAt(from: Float, t: Float): Float = from * (1f - SPATIAL.getInterpolation(t))

    /**
     * The page at [t] (0..1 of the animator's time): its translation, nothing else. The alpha is left
     * at the 1 [cancel] put there when the settle began.
     */
    internal fun apply(page: View, from: Float, t: Float) {
        page.translationX = translationAt(from, t)
    }

    private fun rest(page: View) {
        page.translationX = 0f
        // Never animated here any more; an alpha / scale left by anything else (a quick rise cut
        // short) is still cleared, as before. View ignores unchanged values: at rest this writes nothing.
        page.alpha = 1f
        page.scaleX = 1f
        page.scaleY = 1f
    }

    /**
     * Power saver, followed app-wide by one receiver (registered on the first switch), so a switch
     * makes no binder call. If the receiver can't be registered, read again (at most every 2 s, as
     * GlowPower does).
     */
    private object PowerSaver {
        private var watching = false
        private var on = false
        private var readAt = 0L

        fun on(c: Context): Boolean {
            if (watching) return on
            val app = c.applicationContext ?: c
            val now = android.os.SystemClock.uptimeMillis()
            if (readAt != 0L && now - readAt <= 2_000L) return on
            readAt = now
            on = read(app)
            watching = try {
                ContextCompat.registerReceiver(
                    app,
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            on = read(context)
                        }
                    },
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                true
            } catch (_: RuntimeException) {
                false
            }
            return on
        }

        private fun read(c: Context): Boolean = c.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }
}

/**
 * A damped spring (from 0 to 1, starting at rest) as a time interpolator: the spring's position
 * [durationMs] x the fraction into it. The last fraction is exactly 1 (the spring has settled to
 * within a fraction of a pixel by then). Pure arithmetic: nothing allocated per frame.
 */
class SpringInterpolator(private val damping: Float, stiffness: Float, private val durationMs: Long) : Interpolator {
    private val w0 = sqrt(stiffness.toDouble())

    override fun getInterpolation(input: Float): Float {
        if (input >= 1f) return 1f
        if (input <= 0f) return 0f
        val t = input * durationMs / 1000.0
        val z = damping.toDouble()
        val x = if (z < 1.0) {
            val wd = w0 * sqrt(1.0 - z * z)
            1.0 - exp(-z * w0 * t) * (cos(wd * t) + (z * w0 / wd) * sin(wd * t))
        } else {
            // Critically damped.
            1.0 - exp(-w0 * t) * (1.0 + w0 * t)
        }
        return x.toFloat()
    }
}
