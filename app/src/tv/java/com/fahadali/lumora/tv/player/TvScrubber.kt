package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.accent
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.accentColor
import kotlin.math.abs

/**
 * D-pad scrubbing for films and episodes (R3-09, T40; Netflix TV style): Left / Right move a
 * TARGET, not the player, and ONE seek happens [TvPlayerRules.SCRUB_SETTLE_MS] after the last key
 * (or at once on OK, [commit]). Back drops the target ([cancel]): no seek. Where the file allows it the
 * picture follows the target meanwhile (the player's LiveScrub, by [onChange]); else the video plays on.
 *
 * The first key starts the target at the playing position; each key ([nudge]) moves it by
 * [TvPlayerRules.scrubStep] (the user's seek step, faster as the key is held), clamped to the file
 * ([TvPlayerRules.scrubTarget]: 0 .. length - 2 s). A target that comes back to where it started
 * seeks nothing. Live, or no length known yet: [nudge] does nothing.
 *
 * LOOK (check on the emulator; R3-11 wires it): with [showsStrip] (the controls hidden), an OPAQUE
 * band along the bottom, [BAND_DP] tall, solid [TvColors.BG] (no gradient, no shadow): the timeline
 * inside the TV safe area (48dp sides) with the track in white 18%, the buffered part in white 35%
 * and the played part in the accent; a small white tick where it is playing; a 16dp white knob at
 * the target with a white time bubble over it ("1:02:13", tabular figures, dark text) and the jump
 * beside the bubble ("+2:30" / "−0:40", TEXT2); the length at the end of the track (TEXT2). It
 * slides up 200 ms when the first key comes, redraws by invalidate() only (one custom view, Paint
 * reset in every draw, 4 times a second while up for the moving tick), and fades out 300 ms after
 * the seek. With the controls up, R3-11 sets [showsStrip] false and draws [targetMs] on the visible
 * seek bar instead ([onChange] says when it moved). It never takes focus.
 *
 * Its view goes into [host] when constructed (on top of what is there: construct it before the
 * panels that must cover it). Safe in any order: keys before layout, cancel / commit when idle,
 * [release] twice. A scrub under way is dropped in onStop, and the scrubber releases itself in
 * onDestroy (R3-11 may still call [release]).
 */
class TvScrubber(
    private val host: FrameLayout,
    private val probe: TvPlaybackProbe,
    private val onSeek: (Long) -> Unit,
) {
    /** The film's chapters: where its track is cut (fractions), and the name of the one at a spot. */
    var cuts: List<Float> = emptyList()
    var chapterAt: (Long) -> String? = { null }

    private val ctx = host.context
    private val d = ctx.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())

    private var target: Long? = null
    /** Where this scrub started (the jump is measured from here) and the item it is for. */
    private var anchorMs = 0L
    private var forUrl: String? = null
    private var keys = 0
    /** After the seek: where the knob stays while the band fades. */
    private var lingerMs: Long? = null
    private var released = false

    /** A scrub is under way (a target is set): Back cancels it and OK commits it. */
    val isActive: Boolean get() = target != null

    /** The target while [isActive] (R3-11 draws it on the visible seek bar), else null. */
    val targetMs: Long? get() = target

    /** Called with the new target on every move, and with null when the scrub ends (seek, cancel). */
    var onChange: ((Long?) -> Unit)? = null

    /** Called when a scrub ends without a seek (Back, a panel, another item, back where it began). */
    var onDrop: (() -> Unit)? = null

    /**
     * False while the controls are up: no band (it would sit over the pills); the visible seek bar
     * shows [targetMs]. Turning it off hides the band at once.
     */
    var showsStrip: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) hideStrip(animate = false) else if (target != null) showStrip()
        }

    private val strip = Strip(ctx).apply { visibility = View.GONE }

    init {
        host.addView(strip, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (BAND_DP * d).toInt(), Gravity.BOTTOM))
        // Home pressed mid-scrub: the target goes (no seek behind a stopped player); gone with the player.
        TvParts.watchLifecycle(ctx, onStop = { cancel() }, onDestroy = { release() })
    }

    /**
     * Left ([forward] false) / Right, a press or a repeat ([repeatCount] from the KeyEvent): moves
     * the target by [TvPlayerRules.scrubStep] of [stepMs] (the user's seek step).
     */
    fun nudge(forward: Boolean, repeatCount: Int, stepMs: Long) {
        if (released) return
        val dur = probe.durationMs
        if (probe.isLive || dur <= 0) return
        val url = probe.currentUrl
        if (target != null && url != forUrl) drop()
        val from = target ?: probe.positionMs.coerceAtLeast(0L).also {
            anchorMs = it
            forUrl = url
            keys = 0
        }
        val step = TvPlayerRules.scrubStep(repeatCount, stepMs, dur)
        val to = TvPlayerRules.scrubTarget(from, if (forward) step else -step, dur)
        target = to
        keys++
        lingerMs = null
        handler.removeCallbacks(settle)
        handler.removeCallbacks(fadeOut)
        handler.postDelayed(settle, TvPlayerRules.SCRUB_SETTLE_MS)
        if (showsStrip) showStrip()
        strip.invalidate()
        onChange?.invoke(to)
    }

    /** OK: seek to the target now. True when a scrub was under way (the key is used up). */
    fun commit(): Boolean {
        val t = target ?: return false
        seek(t)
        return true
    }

    /** Back: drop the target, no seek. True when a scrub was under way (the key is used up). */
    fun cancel(): Boolean {
        if (target == null) return false
        drop()
        hideStrip(animate = true)
        return true
    }

    /** The player is going: no seek, no view, no callbacks. Safe to call twice. */
    fun release() {
        if (released) return
        released = true
        handler.removeCallbacksAndMessages(null)
        target = null
        forUrl = null
        onDrop?.invoke()
        onDrop = null
        onChange = null
        strip.animate().cancel()
        host.removeView(strip)
    }

    private fun drop() {
        handler.removeCallbacks(settle)
        target = null
        forUrl = null
        lingerMs = null
        onDrop?.invoke()
        onChange?.invoke(null)
    }

    private val settle = Runnable { target?.let(::seek) }

    private fun seek(t: Long) {
        handler.removeCallbacks(settle)
        val url = forUrl
        val moved = abs(t - anchorMs) >= SAME_SPOT_MS
        target = null
        forUrl = null
        onChange?.invoke(null)
        // Another item came on meanwhile, or the keys came back to where they started: nothing to seek.
        if (url == probe.currentUrl && moved) {
            PerfLog.log("tv scrub: one seek to ${TvPlayerRules.clock(t)} after $keys keys (${TvPlayerRules.delta(t - anchorMs)})")
            onSeek(t)
        } else onDrop?.invoke()
        lingerMs = t
        strip.invalidate()
        handler.postDelayed(fadeOut, FADE_AFTER_MS)
    }

    private val fadeOut = Runnable { hideStrip(animate = true) }

    /** While the band is up: the playing tick moves; a panel opening or another item drops the scrub. */
    private val ticker = object : Runnable {
        override fun run() {
            if (released || strip.visibility != View.VISIBLE) return
            if (target != null && (probe.overlayOpen || probe.currentUrl != forUrl)) {
                cancel()
                return
            }
            strip.invalidate()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun showStrip() {
        if (released) return
        strip.animate().cancel()
        strip.alpha = 1f
        if (strip.visibility != View.VISIBLE) {
            strip.visibility = View.VISIBLE
            strip.translationY = BAND_DP * d
            strip.animate().translationY(0f).setDuration(SLIDE_MS).setInterpolator(Motion.DECELERATE).start()
            handler.removeCallbacks(ticker)
            handler.postDelayed(ticker, TICK_MS)
        } else {
            strip.translationY = 0f
        }
    }

    private fun hideStrip(animate: Boolean) {
        handler.removeCallbacks(fadeOut)
        handler.removeCallbacks(ticker)
        if (strip.visibility != View.VISIBLE) return
        strip.animate().cancel()
        if (!animate) {
            strip.visibility = View.GONE
            strip.alpha = 1f
            strip.translationY = 0f
            lingerMs = null
            return
        }
        // A 96dp band, not the screen: one small layer for the fade.
        strip.animate().alpha(0f).setDuration(FADE_MS).withLayer().withEndAction {
            strip.visibility = View.GONE
            strip.alpha = 1f
            lingerMs = null
        }.start()
    }

    /** The band itself: one view, drawn by hand (no layout, no child views). */
    private inner class Strip(context: Context) : View(context) {
        private val paint = Paint()
        private val text = Paint()
        private val rect = RectF()
        private val accent = context.accent()

        init {
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            setWillNotDraw(false)
        }

        private fun fill(color: Int) {
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.FILL
            paint.color = color
        }

        private fun font(sizeSp: Float, color: Int, bold: Boolean) {
            text.reset()
            text.isAntiAlias = true
            text.isSubpixelText = true
            text.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp, resources.displayMetrics)
            text.color = color
            text.typeface = if (bold) TV_BOLD else android.graphics.Typeface.DEFAULT
            text.fontFeatureSettings = "tnum"
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            // The band: solid, opaque.
            fill(TvColors.BG)
            canvas.drawRect(0f, 0f, w, h, paint)

            val dur = probe.durationMs
            if (dur <= 0) return
            val pos = probe.positionMs.coerceIn(0L, dur)
            val buffered = probe.bufferedMs.coerceIn(0L, dur)
            val knobAt = (target ?: lingerMs ?: pos).coerceIn(0L, dur)

            // The length at the end of the track.
            font(15f, TvColors.TEXT2, bold = false)
            val total = TvPlayerRules.clock(dur)
            val totalW = text.measureText(total)
            val side = SIDE_DP * d
            val trackY = TRACK_Y_DP * d
            val x0 = side
            val x1 = (w - side - totalW - 16 * d).coerceAtLeast(x0 + 1f)
            canvas.drawText(total, w - side - totalW, trackY - (text.ascent() + text.descent()) / 2f, text)

            fun xOf(ms: Long) = x0 + (x1 - x0) * (ms.toFloat() / dur)
            val r = TRACK_DP * d / 2f
            // Track, buffered, played (to where it is playing).
            fill(0x2EFFFFFF)
            rect.set(x0, trackY - r, x1, trackY + r)
            canvas.drawRoundRect(rect, r, r, paint)
            if (buffered > 0) {
                fill(0x59FFFFFF)
                rect.set(x0, trackY - r, xOf(buffered).coerceAtLeast(x0 + 2 * r), trackY + r)
                canvas.drawRoundRect(rect, r, r, paint)
            }
            if (pos > 0) {
                fill(accent)
                rect.set(x0, trackY - r, xOf(pos).coerceAtLeast(x0 + 2 * r), trackY + r)
                canvas.drawRoundRect(rect, r, r, paint)
            }
            fill(TvColors.BG)
            for (x in TvChapters.places(cuts, x1 - x0, 2 * d)) canvas.drawRect(x0 + x, trackY - r, x0 + x + 2 * d, trackY + r, paint)
            // Where it is playing: a small tick.
            fill(TvColors.TEXT)
            val tx = xOf(pos)
            val tickH = TICK_H_DP * d / 2f
            rect.set(tx - d, trackY - tickH, tx + d, trackY + tickH)
            canvas.drawRoundRect(rect, d, d, paint)
            // The knob at the target.
            val kx = xOf(knobAt)
            canvas.drawCircle(kx, trackY, KNOB_DP * d / 2f, paint)

            // The time bubble over the knob, kept inside the safe area.
            font(17f, TvColors.BG, bold = true)
            val time = TvPlayerRules.clock(knobAt)
            val tw = text.measureText(time)
            val padH = 12 * d
            val bh = BUBBLE_H_DP * d
            val bw = tw + 2 * padH
            val bl = (kx - bw / 2f).coerceIn(side, (w - side - bw).coerceAtLeast(side))
            val bt = BUBBLE_TOP_DP * d
            fill(TvColors.TEXT)
            rect.set(bl, bt, bl + bw, bt + bh)
            canvas.drawRoundRect(rect, bh / 2f, bh / 2f, paint)
            font(17f, TvColors.BG, bold = true)
            val baseline = bt + bh / 2f - (text.ascent() + text.descent()) / 2f
            canvas.drawText(time, bl + padH, baseline, text)

            // The jump beside it (right of the bubble, or left when there's no room).
            // The chapter's name stays as long as the bar does: with the jump alone it was gone before it was read.
            val beside = listOfNotNull(target?.let { TvPlayerRules.delta(it - anchorMs) }, chapterAt(knobAt))
            if (beside.isEmpty()) return
            font(15f, TvColors.TEXT2, bold = true)
            val jump = beside.joinToString("  ·  ")
            val jw = text.measureText(jump)
            val gap = 10 * d
            val jx = if (bl + bw + gap + jw <= w - side) bl + bw + gap else (bl - gap - jw).coerceAtLeast(side)
            canvas.drawText(jump, jx, bt + bh / 2f - (text.ascent() + text.descent()) / 2f, text)
        }
    }

    private companion object {
        const val BAND_DP = 96f
        const val SIDE_DP = 48f
        const val TRACK_Y_DP = 60f
        const val TRACK_DP = 4f
        const val TICK_H_DP = 14f
        const val KNOB_DP = 16f
        const val BUBBLE_TOP_DP = 10f
        const val BUBBLE_H_DP = 32f
        const val SLIDE_MS = 200L
        const val FADE_MS = 200L
        /** The band stays this long after the seek (the knob where it landed). */
        const val FADE_AFTER_MS = 300L
        const val TICK_MS = 250L
        /** A target this close to the start of the scrub is "back where it was": no seek. */
        const val SAME_SPOT_MS = 500L
    }
}
