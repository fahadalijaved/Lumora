package com.fahadali.lumora.tv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.R
import com.fahadali.lumora.player.PlayerCountdown
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * The next episode, offered in the credits (R3-09, T41; Netflix TV style).
 *
 * LOOK: a flat [CARD_W_DP] dp card in the title's colour (no shadow) at the bottom end: the next one's still in 16:9 at its
 * start (Coil, disposed on hide; a stand-in with the skip icon when there is none), beside it the label ("Next episode" /
 * "Next season", [labelFor]), the title ("S1 E4 · The Winter Line", [titleFor]) on two lines at most, and a "Play now" pill
 * whose fill sweeps from the start to the end over the
 * countdown, drawn inside the pill (dark text over the white, white text over the rest). It slides
 * in from the end edge by translation (220 ms) and out the same way.
 *
 * KEYS: it never takes focus. R3-11 gives it the key first ([onKey], ACTION_DOWN, before its own
 * rules): OK plays now ([show]'s onPlay), Back calls onDismiss and hides it; anything else is not
 * its own (false). Keys are eaten only while [isShown].
 *
 * COUNTDOWN: timed by the clock (PlayerCountdown), never by an animator (with animations off those
 * end at once). At 0 it hides and calls onPlay. A countdown of 0 or less: no countdown, the pill is
 * solid white and only OK plays. [setPaused] (true while a panel is open) hides the card and holds
 * the countdown; false brings both back. [setCountdownHeld] (the video is paused) holds only the
 * countdown. It also waits while the player is stopped (onStop to onStart) and ends with it
 * (onDestroy): no timer of its own fires behind the player.
 *
 * Its view goes into [host] when constructed (on top of what is there). Safe in any order: show
 * before layout, hide twice, setPaused before show.
 */
class TvNextCard(private val host: FrameLayout) {

    /** What comes next: [title] "S1 E4 · The Winter Line", [label] "Next episode", [still] its 16:9 picture. */
    data class Next(val title: CharSequence, val label: CharSequence, val still: String?)

    private val ctx = host.context
    private val handler = Handler(Looper.getMainLooper())

    private var next: Next? = null
    private var offered = false
    private var paused = false
    private var countdown: PlayerCountdown? = null
    private var onPlay: (() -> Unit)? = null
    private var onDismiss: (() -> Unit)? = null

    /** On screen and taking OK / Back (offered and not paused). */
    val isShown: Boolean get() = offered && !paused

    /** Offered: shown, or only held back by [setPaused]. */
    val isOffered: Boolean get() = offered

    private val still = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val standIn = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_skip_next)
        imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2)
        scaleType = ImageView.ScaleType.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val stillFrame = FrameLayout(ctx).apply {
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(18).toFloat() }
        clipToOutline = true
        addView(standIn, FrameLayout.LayoutParams(ctx.dp(44), ctx.dp(44), Gravity.CENTER))
        addView(still, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }
    private val label = ctx.tvText(13f, TvColors.TEXT2)
    private val title = ctx.tvText(16f, TvColors.TEXT, bold = true, lines = 2)
    private val pill = SweepPill(ctx)

    /** The height it takes of the picture's foot (px; 0: it is away), so the subtitles can stand over it. */
    var onRoom: ((Int) -> Unit)? = null

    /** Lying flat (2026-12-23): standing up it was 345 dp tall, over the subtitles and, with the controls up, the clock. */
    private val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.dp(12), ctx.dp(12), ctx.dp(20), ctx.dp(12))
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply { cornerRadius = ctx.dp(28).toFloat() }
        clipToOutline = true
        isFocusable = false
        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        visibility = View.GONE
        // TalkBack reads what comes when it turns up.
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(stillFrame, LinearLayout.LayoutParams(ctx.dp(STILL_W_DP), ctx.dp(STILL_W_DP) * 9 / 16))
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(3) })
            addView(pill, LinearLayout.LayoutParams(-2, ctx.dp(38)).apply { topMargin = ctx.dp(10) })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(18) })
    }

    /** The player is stopped (in the background): the countdown waits, so nothing plays behind it. */
    private var stopped = false
    /** The video is paused ([setCountdownHeld]): the countdown waits, the card stays. */
    private var held = false
    /** The lift's own animator (the slides use the view's animate(), which a lift must not cancel). */
    private var lift: android.animation.ValueAnimator? = null

    init {
        host.addView(card, FrameLayout.LayoutParams(ctx.dp(CARD_W_DP), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = ctx.dp(EDGE_DP)
            bottomMargin = ctx.dp(EDGE_DP)
        })
        TvParts.watchLifecycle(ctx,
            onStop = { stopped = true; syncCountdown() },
            onStart = { stopped = false; syncCountdown() },
            onDestroy = { countdown?.cancel(); handler.removeCallbacksAndMessages(null) },
        )
    }

    /**
     * Offers [next]: OK or the end of [countdownMs] calls [onPlay], Back calls [onDismiss] (each
     * hides the card first). The same [next] again while offered only takes the new callbacks (its
     * countdown and pause carry on).
     */
    fun show(next: Next, countdownMs: Long, onPlay: () -> Unit, onDismiss: () -> Unit) {
        this.onPlay = onPlay
        this.onDismiss = onDismiss
        if (offered && this.next == next) return
        this.next = next
        bind(next)
        countdown?.cancel()
        countdown = if (countdownMs > 0) PlayerCountdown(handler, countdownMs) { finish(play = true) } else null
        offered = true
        if (!paused) appear()
    }

    /** Takes the offer away (no callback). Safe when not shown. */
    fun hide() {
        if (!offered && !card.isVisible) return
        offered = false
        next = null
        countdown?.cancel()
        countdown = null
        disappear()
    }

    /** True while a panel (or anything over the player) is open: the card steps away and its countdown waits. */
    fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        if (!offered) return
        if (paused) disappear() else appear()
        syncCountdown()
    }

    /**
     * The countdown waits while [held] (the video was paused) and the card stays up; false lets it
     * run on from where it was.
     */
    fun setCountdownHeld(held: Boolean) {
        if (this.held == held) return
        this.held = held
        syncCountdown()
    }

    /** The countdown runs only while the card is offered, on screen, not held and the player not stopped. */
    private fun syncCountdown() {
        val c = countdown ?: return
        if (offered && !paused && !stopped && !held) c.run() else c.pause()
        pill.invalidate()
    }

    /**
     * The controls came up ([shown]) or went: lifted by [liftPx] over the bottom row while they are up,
     * back down after.
     */
    fun setControlsShown(shown: Boolean, liftPx: Int = 0) {
        lift = TvParts.lift(card, lift, if (shown) -liftPx.toFloat() else 0f)
    }

    /** The remote, before the player's own rules: OK plays now, Back dismisses. True: used up. */
    fun onKey(event: KeyEvent): Boolean {
        if (!isShown) return false
        val code = event.keyCode
        return when {
            TvParts.isOk(code) -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    Motion.confirm(card)
                    finish(play = true)
                }
                true
            }
            TvParts.isBack(code) -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) finish(play = false)
                true
            }
            else -> false
        }
    }

    private fun finish(play: Boolean) {
        val callback = if (play) onPlay else onDismiss
        hide()
        callback?.invoke()
    }

    private fun bind(next: Next) {
        label.text = next.label
        title.text = next.title
        card.contentDescription = "${next.label}. ${next.title}"
        still.dispose()
        still.setImageDrawable(null)
        standIn.isVisible = true
        val url = next.still
        if (!url.isNullOrBlank()) still.load(url) {
            size(STILL_W_PX, STILL_H_PX)
            scale(Scale.FILL)
            precision(Precision.INEXACT)
            crossfade(false)
            listener(
                onSuccess = { _, _ -> standIn.isVisible = false },
                onError = { _, _ -> still.setImageDrawable(null) },
            )
        }
    }

    private fun appear() {
        // Width from the screen (host may not be laid out yet).
        val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val w = minOf(ctx.dp(CARD_W_DP), screen - 2 * ctx.dp(EDGE_DP)).coerceAtLeast(ctx.dp(200))
        val lp = card.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w) {
            lp.width = w
            card.layoutParams = lp
        }
        TvParts.slideIn(card, w)
        card.post { if (isShown) onRoom?.invoke(card.height + ctx.dp(8)) }
        syncCountdown()
    }

    private fun disappear() {
        onRoom?.invoke(0)
        TvParts.slideOut(card, stillWanted = { isShown }) {
            if (!offered) {
                still.dispose()
                still.setImageDrawable(null)
            }
        }
    }

    /**
     * "Play now": a pill that is also the clock. A dim white at rest; the countdown's share
     * of it in the title's light from the start, with the play mark and the words dark over the white
     * part and white over the rest (each drawn clipped to its side). Redrawn ~30 times a second
     * while the countdown runs, nothing otherwise.
     */
    private inner class SweepPill(context: Context) : View(context) {
        private val paint = Paint()
        private val text = Paint()
        private val rect = RectF()
        private val clip = Path()
        private val mark = Path()
        private val words = context.getString(R.string.tv_r3pp_play_now)

        init {
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        private fun font() {
            text.reset()
            text.isAntiAlias = true
            text.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
            text.typeface = TV_BOLD
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            font()
            val d = resources.displayMetrics.density
            val w = (PAD_START_DP * d + MARK_DP * d + GAP_DP * d + text.measureText(words) + PAD_END_DP * d).toInt()
            setMeasuredDimension(resolveSize(maxOf(w, (MIN_W_DP * d).toInt()), widthMeasureSpec), resolveSize((44 * d).toInt(), heightMeasureSpec))
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val d = resources.displayMetrics.density
            val c = countdown
            val f = if (c == null) 1f else TvPlayerRules.sweep(c.left(), c.totalMs)
            val r = h / 2f
            rect.set(0f, 0f, w, h)
            clip.reset()
            clip.addRoundRect(rect, r, r, Path.Direction.CW)
            val split = w * f

            // The rest (dim white), then the run part (the light).
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.FILL
            paint.color = DIM
            canvas.drawPath(clip, paint)
            if (split > 0f) {
                canvas.save()
                canvas.clipRect(0f, 0f, split, h)
                paint.color = com.fahadali.lumora.tv.TvLight.accent
                canvas.drawPath(clip, paint)
                canvas.restore()
            }

            // The play mark and the words: dark over the white, white over the rest.
            font()
            val markW = MARK_DP * d
            val left = (w - (markW + GAP_DP * d + text.measureText(words))) / 2f
            mark.reset()
            val mh = markW * 1.1f
            mark.moveTo(left, h / 2f - mh / 2f)
            mark.lineTo(left + markW, h / 2f)
            mark.lineTo(left, h / 2f + mh / 2f)
            mark.close()
            val baseline = h / 2f - (text.ascent() + text.descent()) / 2f
            val tx = left + markW + GAP_DP * d
            for (dark in booleanArrayOf(true, false)) {
                canvas.save()
                if (dark) canvas.clipRect(0f, 0f, split, h) else canvas.clipRect(split, 0f, w, h)
                val ink = if (dark) com.fahadali.lumora.tv.TvLight.onAccent else TvColors.TEXT
                paint.reset()
                paint.isAntiAlias = true
                paint.style = Paint.Style.FILL
                paint.color = ink
                canvas.drawPath(mark, paint)
                text.color = ink
                canvas.drawText(words, tx, baseline, text)
                canvas.restore()
            }
            if (c?.running == true) postInvalidateDelayed(FRAME_MS)
        }
    }

    companion object {
        /** "Next episode", or "Next season" when the next one opens a later season. */
        fun labelFor(context: Context, nextSeason: Boolean): CharSequence =
            context.getString(if (nextSeason) R.string.tv_r3pp_next_season else R.string.tv_r3pp_next_episode)

        /** "S1 E4 · The Winter Line" ("S1 E4" alone when the episode has no name of its own). */
        fun titleFor(context: Context, season: Int, episode: Int, name: String?): CharSequence {
            val code = context.getString(R.string.tv_r3pp_episode_code, season, episode)
            return if (name.isNullOrBlank()) code else context.getString(R.string.tv_r3pp_dot_join, code, name)
        }

        private const val CARD_W_DP = 440
        private const val EDGE_DP = 48
        private const val STILL_W_DP = 176
        private const val STILL_W_PX = 640
        private const val STILL_H_PX = 360
        private const val DIM = 0x4DFFFFFF
        private const val PAD_START_DP = 22f
        private const val PAD_END_DP = 26f
        private const val MARK_DP = 12f
        private const val GAP_DP = 10f
        private const val MIN_W_DP = 150f
        /** ~30 redraws a second while the countdown runs (a small view; enough for a smooth sweep). */
        private const val FRAME_MS = 33L
    }
}
