package com.fahadali.lumora.tv

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.tv.player.TvProgressLine
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live TV's panel on the right: the channel in focus, what it shows now (time left, how far it is, what it is about) and
 * what comes next, from the playlist's own guide. Never focused itself.
 */
class LiveNow(private val act: TvMainActivity, private val playlistId: () -> Long?) {
    private val logo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val name = act.tvText(20f, bold = true, lines = 2).apply { typeface = TV_TITLE }
    private val remaining = act.tvText(13f, TvLight.accent, bold = true)
    private val title = act.tvText(18f, bold = true, lines = 2)
    private val line = TvProgressLine(act)
    private val times = act.tvText(13f, TvColors.TEXT2)
    private val about = act.tvText(14f, TvColors.TEXT2, lines = 4).apply { setLineSpacing(act.dp(3).toFloat(), 1f) }
    private val nextHead = act.tvText(13f, TvColors.TEXT3, bold = true).apply { setText(R.string.up_next) }
    private val next = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val clock = android.text.format.DateFormat.getTimeFormat(act)

    val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(20), act.dp(20), act.dp(20), act.dp(20))
        val r = act.dp(28).toFloat()
        background = TvLit(TvLight::sheet).apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        fun put(v: View, top: Int, h: Int = -2) = addView(v, LinearLayout.LayoutParams(-1, h).apply { topMargin = act.dp(top) })
        val plate = FrameLayout(act)
        plate.background = TvLit(TvLight::card).apply { cornerRadius = act.dp(18).toFloat() }
        plate.addView(logo, FrameLayout.LayoutParams(act.dp(140), act.dp(72), Gravity.CENTER))
        put(plate, 0, act.dp(92))
        put(name, 14)
        put(remaining, 12)
        put(title, 4)
        put(line, 10, act.dp(4))
        put(times, 8)
        put(about, 10)
        put(nextHead, 16)
        put(next, 4)
        // What comes next takes the room there is: a line that doesn't fit whole isn't shown.
        addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
            val foot = b - t - act.dp(12)
            for (i in 0 until next.childCount) next.getChildAt(i).let { it.alpha = if (next.top + it.bottom <= foot) 1f else 0f }
            nextHead.alpha = if (next.childCount > 0 && next.top + next.getChildAt(0).bottom <= foot) 1f else 0f
        }
    }

    private var job: Job? = null
    private var shown: String? = null

    init {
        TvLight.follow(view) {
            remaining.setTextColor(TvLight.accent)
            line.fillColor = TvLight.accent
        }
    }

    fun show(ch: ChannelEntity?) {
        if (ch?.url == shown && ch != null) return
        shown = ch?.url
        view.visibility = if (ch == null) View.INVISIBLE else View.VISIBLE
        job?.cancel()
        if (ch == null) return
        job = act.lifecycleScope.launch {
            // Only once the focus rests: flying down a list asks nothing.
            delay(REST_MS)
            name.text = ch.name
            logo.setImageDrawable(null)
            ch.logo?.takeIf { it.isNotBlank() }?.let { logo.load(it) { crossfade(true) } }
            val now = System.currentTimeMillis()
            val key = ch.tvgId?.takeIf { it.isNotBlank() }
            val id = playlistId()
            val list = if (key == null || id == null) emptyList() else try {
                act.app.epg.programmesFor(id, listOf(key), now, now + AHEAD_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }.sortedBy { it.startMs }
            fill(list, now)
        }
    }

    private fun fill(list: List<ProgrammeEntity>, now: Long) {
        val on = list.firstOrNull { it.startMs <= now && it.endMs > now }
        remaining.isVisible = on != null
        line.isVisible = on != null
        times.isVisible = on != null
        about.isVisible = !on?.description.isNullOrBlank()
        title.text = on?.title ?: act.getString(R.string.guide_no_information)
        title.setTextColor(if (on != null) TvColors.TEXT else TvColors.TEXT3)
        if (on != null) {
            val minutes = LiveTimes.minutesLeft(on.endMs, now)
            remaining.text = act.resources.getQuantityString(R.plurals.m3e_guide_on_now_left, minutes, minutes)
            line.fraction = LiveTimes.fraction(on.startMs, on.endMs, now)
            times.text = "${clock.format(Date(on.startMs))} – ${clock.format(Date(on.endMs))}"
            about.text = on.description.orEmpty().trim()
        }
        val later = list.filter { it.startMs > now }.take(NEXT)
        nextHead.isVisible = later.isNotEmpty()
        next.removeAllViews()
        later.forEach { p ->
            next.addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(act.tvText(14f, TvColors.TEXT3).apply { text = clock.format(Date(p.startMs)) }, LinearLayout.LayoutParams(act.dp(70), -2))
                addView(act.tvText(14f, TvColors.TEXT2).apply { text = p.title }, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(5) })
        }
    }

    private companion object {
        const val REST_MS = 140L
        const val AHEAD_MS = 8 * 60 * 60_000L
        const val NEXT = 3
    }
}

/** A programme's times, apart from the views. */
internal object LiveTimes {
    /** How much of it has gone by (0..1). */
    fun fraction(startMs: Long, endMs: Long, now: Long): Float =
        if (endMs <= startMs) 0f else ((now - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)

    /** Minutes left, a started one counted whole; never 0 while it is on. */
    fun minutesLeft(endMs: Long, now: Long): Int = ((endMs - now + 59_999) / 60_000).coerceAtLeast(1).toInt()
}
