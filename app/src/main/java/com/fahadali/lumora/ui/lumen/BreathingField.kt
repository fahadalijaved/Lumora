package com.fahadali.lumora.ui.lumen

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.PowerManager
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import androidx.core.content.ContextCompat
import com.fahadali.lumora.ui.common.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The breathing field (docs/DESIGN_IDENTITY.md "As built" D): a slow, heavily blurred light of the
 * title's own picture behind a page. One tiny pre-blurred bitmap ([FieldBitmap]) drawn scaled up
 * with bitmap filtering: no per-frame blur, no shader, no RenderEffect.
 *
 * - [show] builds the bitmap off the main thread from art already in Coil's cache (24 x 14 for a
 *   backdrop, 16 x 24 for a poster) and cross-fades to it over 600 ms (STANDARD). A third request
 *   mid-fade drops the oldest bitmap. Before any art it is a flat page(dark).deep (dark) or the
 *   light wash (light). At most two bitmaps are alive.
 * - Its SIZE is the host's job: 112% of the host, centred (6% overscan on each side), so the drift
 *   never shows an edge. A field that must not move sets [still].
 * - Drift (D.4): x = 0.04 W sin(2πt/19 s), y = 0.04 H sin(2πt/26 s + 1.3), scale
 *   1 + 0.02 sin(2πt/17 s) (W, H: the host's), applied as translation and scale on itself, at most
 *   every 50 ms (20 fps) from Choreographer callbacks. Nothing is re-recorded.
 * - It holds still (easing out and back over 600 ms) when [still], not attached or not shown,
 *   power saver is on, animations are off, Breathing backdrop is off, or 60 s have passed since the
 *   host last called [touched] (hosts call it from their touch dispatch).
 * - Dark mode adds a 64 x 64 noise tile at 2.5% against banding.
 * - The bitmaps are freed on detach (and rebuilt, without a fade, on the next attach).
 */
class BreathingField @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /** Holds the field still (the player's loading cover, a static page). */
    var still: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            updateMotion()
        }

    /** [top]: the colour behind the top bar ([FieldBitmap.topMean]; a flat layer's own colour). */
    private class Layer(val bitmap: Bitmap?, val color: Int, val start: Long, val top: Int = color)

    private class Request(val palette: ArtPalette?, val backdrop: String?, val poster: String?)

    private val dark: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val dst = RectF()
    private var noiseShader: BitmapShader? = null

    /** Oldest first; at most two. */
    private val layers = ArrayList<Layer>(3)

    /** What shows under the bottom layer while it fades in (a dropped layer's mean colour, or the flat base). */
    private var floor = 0
    private var hasFloor = false

    private var request: Request? = null
    private var builtW = 0
    private var builtH = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var build: Job? = null

    // ---- Motion ----
    private var lastTouch = SystemClock.uptimeMillis()
    private var attached = false
    private var shown = false
    private var powerSave = false
    private var driftMs = 0.0
    private var speed = 0f
    private var lastTick = 0L
    private var ticking = false

    private val ticker = Choreographer.FrameCallback { tick() }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            powerSave = c.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            updateMotion()
        }
    }

    /**
     * Shows [p]'s field (null: the system palette): the flat base at once when nothing is shown,
     * then the art ([backdrop] first, else [poster]) from Coil's cache, cross-faded in. [animate]
     * false: no cross-fade (the first frame, a restore).
     */
    fun show(p: ArtPalette?, backdrop: String?, poster: String?, animate: Boolean = true) {
        // A fixed App colour: its own light, never a picture's.
        val fixed = AppColour.palette
        val req = if (fixed != null) Request(fixed, null, null)
        else Request(p, backdrop?.takeIf { it.isNotBlank() }, poster?.takeIf { it.isNotBlank() })
        val last = request
        if (last != null && last.palette === req.palette && last.backdrop == req.backdrop && last.poster == req.poster && layers.isNotEmpty()) return
        request = req
        startBuild(req, animate)
    }

    /** The host saw a touch: the drift wakes up (it rests after 60 s without one). */
    fun touched() {
        lastTouch = SystemClock.uptimeMillis()
        updateMotion()
    }

    private fun palette(req: Request): ArtPalette = req.palette ?: ArtPalette.system(context)

    private fun baseColor(req: Request): Int = palette(req).page(dark).deep

    private fun startBuild(req: Request, animate: Boolean) {
        build?.cancel()
        val base = baseColor(req)
        if (layers.isEmpty()) push(Layer(null, base, 0L), animate = false)
        if (req.backdrop == null && req.poster == null) {
            if (layers.last().bitmap != null || layers.last().color != base) push(Layer(null, base, 0L), animate)
            return
        }
        val hostW = if (width > 0) width else resources.displayMetrics.widthPixels
        val hostH = if (height > 0) height else resources.displayMetrics.heightPixels
        val isDark = dark
        val pal = palette(req)
        // Neutral art has no hue to tint with: its field takes the page's own (the colour the top and
        // bottom protections, the bar and the rail wear), or the page shows as two colours.
        val page = Oklch.toLab(pal.page(isDark).deep)
        val accentHue = Oklch.hue(page)
        val neutralC = Oklch.chroma(page)
        // The bold pass: the palette's own hue is mixed into every pixel (its page mid, the hue of
        // the title's dominant colour), so the field reads as this title's colour at a glance.
        val tint = pal.page(isDark).mid
        val app = context.applicationContext
        build = scope.launch {
            val field = try {
                val px = ArtPixels.cached(app, req.backdrop, 24, 14) ?: ArtPixels.cached(app, req.poster, 16, 24)
                if (px == null) null else withContext(Dispatchers.Default) {
                    FieldBitmap.build(
                        px.argb, px.width, px.height, hostW, hostH, isDark, pal.neutral, accentHue, tint, neutralC,
                        pureBlack = com.fahadali.lumora.data.ThemePrefs.pureBlack,
                    )?.let { f ->
                        Triple(
                            Bitmap.createBitmap(f.argb, f.width, f.height, Bitmap.Config.ARGB_8888),
                            FieldBitmap.mean(f.argb),
                            FieldBitmap.topMean(f.argb, f.width, f.height),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (request !== req) return@launch
            builtW = hostW
            builtH = hostH
            if (field == null) {
                val top = layers.lastOrNull()
                if (top == null || top.bitmap != null || top.color != base) push(Layer(null, base, 0L), animate)
            } else {
                push(Layer(field.first, field.second, 0L, field.third), animate)
            }
        }
    }

    private fun push(layer: Layer, animate: Boolean) {
        val canAnimate = animate && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled() && layers.isNotEmpty()
        if (!canAnimate) {
            layers.clear()
            layers += Layer(layer.bitmap, layer.color, 0L, layer.top)
            hasFloor = false
            invalidate()
            tellTop()
            return
        }
        if (layers.size >= 2) {
            // A third request mid-fade: drop the oldest; its colour stays under for the moment.
            val dropped = layers.removeAt(0)
            floor = dropped.color
            hasFloor = true
        }
        layers += Layer(layer.bitmap, layer.color, SystemClock.uptimeMillis(), layer.top)
        postInvalidateOnAnimation()
        tellTop()
    }

    /**
     * The shell's top band takes this field's colour while the field is on screen (the owner,
     * 2026-12-21: the band "should be reflecting the glow behind the hero", not the page colour the
     * bottom bar wears; with Pure black that was a black slab over a warm field).
     */
    private fun tellTop() {
        val top = com.fahadali.lumora.ui.common.TopProtectionView.forContext(context) ?: return
        val l = layers.lastOrNull()
        if (attached && shown && l != null) top.setFieldTop(this, l.top) else top.clearFieldTop(this)
    }

    private fun alphaOf(l: Layer, now: Long): Float {
        if (l.start == 0L) return 1f
        val t = ((now - l.start).toFloat() / LumenHost.FADE_MS).coerceIn(0f, 1f)
        return Motion.STANDARD.getInterpolation(t)
    }

    override fun onDraw(canvas: Canvas) {
        if (layers.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        // A top layer fully in covers everything under it: let the rest go.
        val top = layers.last()
        if (layers.size > 1 && alphaOf(top, now) >= 1f) {
            layers.clear()
            layers += Layer(top.bitmap, top.color, 0L, top.top)
            hasFloor = false
        }
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        var fading = false
        if (hasFloor && alphaOf(layers.first(), now) < 1f) canvas.drawColor(floor)
        for (l in layers) {
            val a = alphaOf(l, now)
            if (a < 1f) fading = true
            if (a <= 0f) continue
            paint.reset()
            paint.flags = Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG or Paint.ANTI_ALIAS_FLAG
            paint.style = Paint.Style.FILL
            paint.alpha = (a * 255f).toInt().coerceIn(0, 255)
            val b = l.bitmap
            if (b != null && !b.isRecycled) {
                canvas.drawBitmap(b, null, dst, paint)
            } else {
                paint.color = l.color
                paint.alpha = (a * 255f).toInt().coerceIn(0, 255)
                canvas.drawRect(dst, paint)
            }
        }
        val shader = noiseShader
        if (dark && shader != null) {
            paint.reset()
            paint.style = Paint.Style.FILL
            paint.shader = shader
            paint.alpha = NOISE_ALPHA
            canvas.drawRect(dst, paint)
        }
        if (fading) postInvalidateOnAnimation()
    }

    private fun noise(): BitmapShader {
        val n = FieldBitmap.NOISE_SIZE
        val bmp = Bitmap.createBitmap(FieldBitmap.noiseTile(n), n, n, Bitmap.Config.ARGB_8888)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyDrift()
        // A fold: rebuild at the new aspect, without a cross-fade.
        val req = request ?: return
        if (w <= 0 || h <= 0 || builtW <= 0 || builtH <= 0) return
        val was = builtW.toFloat() / builtH
        val now = w.toFloat() / h
        if (abs(was - now) / was > 0.1f && layers.any { it.bitmap != null }) startBuild(req, animate = false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        ContextCompat.registerReceiver(
            context, powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lastTouch = SystemClock.uptimeMillis()
        if (dark && noiseShader == null) noiseShader = noise()
        // Freed on detach: build again (no fade) for what was shown.
        val req = request
        if (req != null && layers.none { it.bitmap != null } && (req.backdrop != null || req.poster != null)) startBuild(req, animate = false)
        updateMotion()
    }

    override fun onDetachedFromWindow() {
        attached = false
        try {
            context.unregisterReceiver(powerReceiver)
        } catch (_: IllegalArgumentException) {
        }
        stopTicking()
        scope.coroutineContext.cancelChildren()
        build = null
        // Free the bitmaps (dropped, not recycled: a display list may still hold the last frame).
        val base = request?.let { baseColor(it) }
        layers.clear()
        if (base != null) layers += Layer(null, base, 0L)
        hasFloor = false
        com.fahadali.lumora.ui.common.TopProtectionView.forContext(context)?.clearFieldTop(this)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        updateMotion()
        tellTop()
    }

    // ---- Drift ----

    private fun wantsMotion(now: Long): Boolean =
        !still && attached && shown && !powerSave && ValueAnimator.areAnimatorsEnabled() &&
            LumoraPrefs.breathing(context) && now - lastTouch < IDLE_MS

    private fun updateMotion() {
        if (!attached) return
        val now = SystemClock.uptimeMillis()
        if ((wantsMotion(now) || speed > 0f) && !ticking) {
            ticking = true
            lastTick = now
            Choreographer.getInstance().postFrameCallback(ticker)
        }
    }

    private fun stopTicking() {
        if (ticking) Choreographer.getInstance().removeFrameCallback(ticker)
        ticking = false
    }

    private fun tick() {
        ticking = false
        if (!attached) return
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastTick).coerceIn(0L, 250L)
        lastTick = now
        val target = if (wantsMotion(now)) 1f else 0f
        val step = dt.toFloat() / LumenHost.FADE_MS
        speed = if (target > speed) (speed + step).coerceAtMost(1f) else (speed - step).coerceAtLeast(0f)
        // Eased speed: the drift slows to a stop and wakes up softly.
        val eased = speed * speed * (3f - 2f * speed)
        driftMs += dt * eased
        applyDrift()
        if (target > 0f || speed > 0f) {
            ticking = true
            Choreographer.getInstance().postFrameCallbackDelayed(ticker, FRAME_MS)
        }
    }

    private fun applyDrift() {
        val host = parent as? View
        val w = (host?.width ?: 0).takeIf { it > 0 } ?: width
        val h = (host?.height ?: 0).takeIf { it > 0 } ?: height
        val t = driftMs / 1000.0
        // The drift's reach grows in over its first 2 s, so a field that never moved sits exactly
        // in place (y's phase alone would start it 3% off).
        val amp = (driftMs / RAMP_MS).coerceIn(0.0, 1.0)
        translationX = (amp * DRIFT * w * sin(2 * PI * t / PERIOD_X_S)).toFloat()
        translationY = (amp * DRIFT * h * sin(2 * PI * t / PERIOD_Y_S + 1.3)).toFloat()
        val s = (1.0 + amp * 0.02 * sin(2 * PI * t / 17.0)).toFloat()
        scaleX = s
        scaleY = s
    }

    private companion object {
        /** The bold pass: 4% of the host (was 3.5%) on 19 s / 26 s (was 23 / 31): it visibly breathes, and with the 2% scale it stays inside the 6% overscan. */
        const val DRIFT = 0.04
        const val PERIOD_X_S = 19.0
        const val PERIOD_Y_S = 26.0
        const val FRAME_MS = 50L
        const val IDLE_MS = 60_000L
        const val RAMP_MS = 2_000.0

        /** 2.5% of 255. */
        const val NOISE_ALPHA = 6
    }
}
