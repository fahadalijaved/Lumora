package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.accent
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.accentColor

/**
 * Live TV's info bar (R3-10, T49; TiviMate): what's on, shown on every zap and on Right / INFO
 * (R3-11 shows it).
 *
 * LOOK: an OPAQUE bar along the bottom (a solid near-black, 120dp tall or as tall as its lines need, 48dp in from both sides
 * and 32dp up from the bottom, 20dp corners; no gradient, no shadow): the channel's logo on
 * [TvColors.SURFACE_HI], its number and name in 22sp, the programme on now in 17sp, a 3dp progress
 * line with "until 21:30" beside it, "Next: 21:30 News" in 15sp TEXT2, and the clock at the
 * end in 26sp. No guide for the channel: "No programme information" (and the group name). It slides
 * up by translation (220 ms, decelerating), stays [show]'s forMs, then slides back down; showing it
 * again while it is up updates it in place and restarts the wait. The clock and the progress line
 * move on with the minute while it is up.
 *
 * FOCUS: never. It isn't focusable and blocks its children, so it never takes focus from the
 * player or a panel and never needs to hand it on; the keys stay with the player. Hide it when a
 * panel or the drawer opens ([hide]).
 */
class TvLiveInfoBar(private val host: FrameLayout) {
    private val ctx = host.context
    private val accent = ctx.accent()
    private var up = false
    private var current: ProgrammeEntity? = null

    /** The bar is up (or on its way up). */
    val isShown: Boolean get() = up

    private val logoView = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(10).toFloat() }
        setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), ctx.dp(6))
    }
    private val numberText = ctx.tvText(22f, TvColors.TEXT2, bold = true).apply { fontFeatureSettings = "tnum" }
    private val nameText = ctx.tvText(22f, TvColors.TEXT, bold = true)
    private val nowText = ctx.tvText(17f, TvColors.TEXT)
    private val untilText = ctx.tvText(15f, TvColors.TEXT2)
    private val progress = TvProgressLine(ctx).apply {
        trackColor = 0x33FFFFFF
        fillColor = accent
    }
    private val nextText = ctx.tvText(15f, TvColors.TEXT2)
    private val clockText = ctx.tvText(26f, TvColors.TEXT, bold = true).apply { fontFeatureSettings = "tnum" }

    private val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply { cornerRadius = ctx.dp(24).toFloat() }
        setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(28), ctx.dp(12))
        visibility = View.GONE
        isFocusable = false
        isClickable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        // Four lines don't fit in 120dp ("Next" was cut in half), and Hindi or Urdu letters stand taller still.
        minimumHeight = ctx.dp(BAR_H_DP)
        val title = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(numberText, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(12) })
            addView(nameText, LinearLayout.LayoutParams(0, -2, 1f))
        }
        // The progress line with "until 21:30" beside it.
        val progressRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(progress, LinearLayout.LayoutParams(ctx.dp(360), ctx.dp(3)))
            addView(untilText, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(12) })
        }
        val middle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(-1, -2))
            addView(nowText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(5) })
            addView(progressRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(5) })
            addView(nextText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(5) })
        }
        addView(logoView, LinearLayout.LayoutParams(ctx.dp(128), ctx.dp(80)))
        addView(middle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(20) })
        addView(clockText, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(20) })
    }

    private val hideLater = Runnable { hide() }
    private val tick = object : Runnable {
        override fun run() {
            if (!up) return
            showTime()
            host.postDelayed(this, untilNextMinute())
        }
    }

    init {
        host.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = ctx.dp(48)
            rightMargin = ctx.dp(48)
            bottomMargin = ctx.dp(BOTTOM_DP)
        })
    }

    /**
     * Up for [forMs] (0 or less: until [hide]) with [ch], its [number] in the list (null: none
     * shown), what's on [now] and [next] (from the guide; null: not known) and [logo] (else the
     * channel's own).
     */
    fun show(ch: ChannelEntity, number: Int?, now: ProgrammeEntity?, next: ProgrammeEntity?, logo: String?, forMs: Long = 5_000) {
        current = now
        numberText.text = number?.toString()
        numberText.isVisible = number != null
        nameText.text = ch.name
        val art = (logo ?: ch.logo)?.takeIf { it.isNotBlank() }
        if (art != logoView.tag) {
            logoView.tag = art
            logoView.setImageDrawable(null)
            if (art == null) logoView.dispose() else logoView.load(art) { crossfade(false) }
        }
        logoView.isVisible = art != null
        if (now != null) {
            nowText.text = now.title
            nowText.setTextColor(TvColors.TEXT)
            untilText.text = ctx.getString(R.string.tv_r3pnl_until, TvPanelKit.clock(ctx, now.endMs))
        } else {
            nowText.text = ctx.getString(R.string.tv_r3pnl_no_guide)
            nowText.setTextColor(TvColors.TEXT2)
        }
        (progress.parent as? View)?.isVisible = now != null
        val nextLine = next?.let { ctx.getString(R.string.tv_r3pnl_next_bar, TvPanelKit.clock(ctx, it.startMs), it.title) }
            ?: ch.groupTitle.takeIf { now == null && it.isNotBlank() }
        nextText.text = nextLine
        nextText.isVisible = nextLine != null
        bar.contentDescription = listOfNotNull(number?.toString(), ch.name, now?.title, nextLine).joinToString(", ")
        showTime()
        host.removeCallbacks(hideLater)
        host.removeCallbacks(tick)
        if (!up) {
            up = true
            bar.animate().cancel()
            val wasShown = bar.visibility == View.VISIBLE
            bar.visibility = View.VISIBLE
            if (!wasShown) bar.translationY = offscreen()
            bar.animate().translationY(0f).setDuration(TvPanelKit.SLIDE_IN_MS).setInterpolator(Motion.DECELERATE).start()
        }
        host.postDelayed(tick, untilNextMinute())
        if (forMs > 0) host.postDelayed(hideLater, forMs)
    }

    fun hide() {
        host.removeCallbacks(hideLater)
        host.removeCallbacks(tick)
        if (!up) return
        up = false
        bar.animate().cancel()
        bar.animate().translationY(offscreen()).setDuration(TvPanelKit.SLIDE_OUT_MS).setInterpolator(Motion.ACCELERATE)
            .withEndAction {
                if (up) return@withEndAction
                bar.visibility = View.GONE
                bar.translationY = 0f
            }.start()
    }

    private fun offscreen(): Float = ((bar.height.takeIf { it > 0 } ?: ctx.dp(BAR_H_DP * 3 / 2)) + ctx.dp(BOTTOM_DP)).toFloat()

    private fun showTime() {
        val nowMs = System.currentTimeMillis()
        clockText.text = TvPanelKit.clock(ctx, nowMs)
        current?.let { progress.fraction = TvPanelRules.progress(it, nowMs) }
    }

    private fun untilNextMinute(): Long = 60_000L - System.currentTimeMillis() % 60_000L + 50L

    private companion object {
        const val BAR_H_DP = 120
        const val BOTTOM_DP = 32
    }
}

/**
 * A thin progress line (the programme on now): a track and a fill with round ends, redrawn by
 * invalidate() only. The Paint is reset in every draw (CLAUDE.md: custom drawables).
 */
internal class TvProgressLine(context: Context) : View(context) {
    var fraction = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (c == field) return
            field = c
            invalidate()
        }
    var trackColor = 0x33FFFFFF
        set(v) {
            if (v == field) return
            field = v
            invalidate()
        }
    var fillColor = TvColors.TEXT
        set(v) {
            if (v == field) return
            field = v
            invalidate()
        }
    private val brush = Paint()
    private val box = RectF()

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f
        brush.reset()
        brush.isAntiAlias = true
        brush.style = Paint.Style.FILL
        brush.color = trackColor
        box.set(0f, 0f, w, h)
        canvas.drawRoundRect(box, r, r, brush)
        if (fraction <= 0f) return
        brush.color = fillColor
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val fill = (w * fraction).coerceAtLeast(h)
        if (rtl) box.set(w - fill, 0f, w, h) else box.set(0f, 0f, fill, h)
        canvas.drawRoundRect(box, r, r, brush)
    }
}
