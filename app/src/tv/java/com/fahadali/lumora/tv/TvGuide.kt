package com.fahadali.lumora.tv

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.ceil

/**
 * The TV guide (2026-12-23): every channel of a group against the hours, the way a TV guide has always looked. Left / Right go
 * from programme to programme, Up / Down to what the next channel shows at the same hour; the top says what the one in focus is
 * about. OK plays its channel. The page moves under the cursor, so the cursor never runs off it.
 *
 * One view that draws itself: only the rows on screen are drawn and only their programmes are asked for (in batches, kept),
 * so a list of thousands of channels opens at once.
 */
internal object TvGuide {
    fun open(act: TvMainActivity, p: PlaylistEntity, group: String?, favorites: Boolean, title: String) {
        val root = FrameLayout(act).apply { setBackgroundColor(TvLight.deep); alpha = 0f; isClickable = true }
        val name = act.tvText(26f).apply { typeface = TV_TITLE }
        val time = act.tvText(15f, TvColors.TEXT2)
        val about = act.tvText(15f, TvColors.TEXT2, lines = 2).apply { setLineSpacing(act.dp(3).toFloat(), 1f) }
        val empty = act.tvText(18f, TvColors.TEXT2).apply { setText(R.string.loading) }
        val grid = Grid(act, p) { channel, programme ->
            name.text = programme?.title ?: channel.name
            time.text = listOfNotNull(channel.name.takeIf { programme != null }, programme?.let { hours(act, it) }).joinToString("  ·  ")
            about.text = programme?.description?.takeIf { it.isNotBlank() } ?: if (programme == null) act.getString(R.string.tv_guide_nothing) else ""
        }
        root.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(act.tvText(14f, TvColors.TEXT3, bold = true).apply { text = act.getString(R.string.tv_guide_of, title) })
            addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
            addView(time, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(6) })
            addView(about, LinearLayout.LayoutParams(act.dp(760), -2).apply { topMargin = act.dp(8) })
        }, FrameLayout.LayoutParams(-1, act.dp(HEAD_DP)).apply { marginStart = act.dp(48); marginEnd = act.dp(48); topMargin = act.dp(28) })
        root.addView(grid, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(HEAD_DP + 34) })
        root.addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val overlay = TvOverlay(act, root)
        fun close(then: () -> Unit = {}) = overlay.close { done -> grid.stop(); root.animate().alpha(0f).setDuration(160).withEndAction { done(); then() }.start() }
        grid.onOk = { ch -> TvNav.open(act, ch, group = group, favoritesOnly = favorites) }
        overlay.onBack = { close() }
        overlay.open()
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        grid.requestFocus()
        act.lifecycleScope.launch {
            val channels = act.repo.channelsForZapping(p.id, Kind.LIVE, group, favorites)
            empty.isVisible = channels.isEmpty()
            if (channels.isEmpty()) empty.setText(R.string.tv_no_channels) else grid.show(channels)
        }
    }

    private fun hours(act: TvMainActivity, p: ProgrammeEntity): String {
        val f = android.text.format.DateFormat.getTimeFormat(act)
        val now = System.currentTimeMillis()
        val day = if (android.text.format.DateUtils.isToday(p.startMs)) null
        else android.text.format.DateUtils.formatDateTime(act, p.startMs, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY)
        val left = when {
            now in p.startMs until p.endMs -> act.getString(R.string.tv_r3pp_min_left, ceil((p.endMs - now) / 60_000.0).toInt())
            // OK still plays the channel: what it shows now.
            p.startMs > now -> act.getString(R.string.tv_r3pp_upcoming)
            else -> null
        }
        return listOfNotNull(day, "${f.format(java.util.Date(p.startMs))} – ${f.format(java.util.Date(p.endMs))}", left).joinToString("  ·  ")
    }

    @SuppressLint("ViewConstructor")
    private class Grid(private val act: TvMainActivity, private val p: PlaylistEntity, private val told: (ChannelEntity, ProgrammeEntity?) -> Unit) : View(act) {
        var onOk: (ChannelEntity) -> Unit = {}

        private var channels: List<ChannelEntity> = emptyList()
        private val guide = HashMap<String, List<ProgrammeEntity>>()
        private val asked = HashSet<String>()
        private var job: Job? = null
        private var clock: Job? = null

        /** What is shown starts at the half hour before now; nothing older. */
        private val start = Calendar.getInstance().apply { set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); set(Calendar.MINUTE, if (get(Calendar.MINUTE) < 30) 0 else 30) }.timeInMillis
        private val end = start + SPAN_MS

        private var row = 0
        /** The time the cursor stands at: kept while going up and down. */
        private var hour = System.currentTimeMillis()

        // Where the page is, and where it goes.
        private val x = TvSpring(260f, 1f)
        private val y = TvSpring(260f, 1f)
        private var frameAt = 0L

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val halo = Paint()
        private val dst = RectF()
        private val rect = RectF()
        private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
        private val logos = LruCache<String, Bitmap>(120)
        private val wanted = HashSet<String>()
        private val clockFormat = android.text.format.DateFormat.getTimeFormat(act)
        private val level get() = if (isFocused) 1f else 0f

        private val rowH get() = dp(ROW_DP).toFloat()
        private val left get() = dp(CHANNEL_DP).toFloat()
        private val top get() = dp(TICKS_DP).toFloat()
        private fun px(t: Long): Float = (t - start) / 60_000f * dp(MINUTE_DP)

        init {
            isFocusable = true
            defaultFocusHighlightEnabled = false
            clock = act.lifecycleScope.launch { while (true) { delay(30_000); invalidate() } }
        }

        fun stop() {
            job?.cancel()
            clock?.cancel()
        }

        fun show(list: List<ChannelEntity>) {
            channels = list
            row = 0
            ask()
            tell()
            invalidate()
        }

        private fun of(r: Int): List<ProgrammeEntity> = channels.getOrNull(r)?.tvgId?.let { guide[it] }.orEmpty()

        private fun tell() {
            val ch = channels.getOrNull(row) ?: return
            told(ch, TvGuideRules.at(of(row), hour))
        }

        // ── Keys ──

        override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
            if (channels.isEmpty()) return super.onKeyDown(code, event)
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> row = (row - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> row = (row + 1).coerceAtMost(channels.lastIndex)
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> row = (row - PAGE).coerceAtLeast(0)
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> row = (row + PAGE).coerceAtMost(channels.lastIndex)
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // Time runs left to right in every language, as on a film's timeline.
                    val on = code == KeyEvent.KEYCODE_DPAD_RIGHT
                    hour = TvGuideRules.step(of(row), hour, on, System.currentTimeMillis().coerceAtLeast(start), end)
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) channels.getOrNull(row)?.let(onOk)
                    return true
                }
                else -> return super.onKeyDown(code, event)
            }
            ask()
            tell()
            follow()
            return true
        }

        /** The page goes under the cursor: its row in the third place, its programme's start in view. */
        private fun follow() {
            val shown = ((height - top) / rowH).toInt().coerceAtLeast(1)
            y.to = ((row - 2).coerceIn(0, (channels.size - shown + 1).coerceAtLeast(0))) * rowH
            val from = TvGuideRules.at(of(row), hour)?.startMs?.coerceAtLeast(start) ?: hour
            val room = width - left
            val at = px(from)
            if (at - x.to < 0f || at - x.to > room * 0.55f) x.to = (at - room * 0.12f).coerceIn(0f, (px(end) - room).coerceAtLeast(0f))
            frameAt = android.os.SystemClock.uptimeMillis()
            invalidate()
        }

        // ── What is on ──

        /** The programmes of the rows on screen and a few around them, and their logos. */
        private fun ask() {
            val near = (row - 6).coerceAtLeast(0)..(row + 12).coerceAtMost(channels.lastIndex)
            val keys = near.mapNotNull { channels[it].tvgId?.takeIf { k -> k.isNotBlank() && k !in asked } }.distinct()
            if (keys.isNotEmpty()) {
                asked += keys
                act.lifecycleScope.launch {
                    val found = try {
                        act.app.epg.programmesFor(p.id, keys, start, end)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        asked -= keys.toSet()
                        return@launch
                    }
                    val by = found.groupBy { it.channelKey }
                    keys.forEach { k -> guide[k] = by[k].orEmpty().filter { it.endMs > it.startMs }.sortedBy { it.startMs } }
                    tell()
                    invalidate()
                }
            }
            for (r in near) channels[r].logo?.takeIf { it.isNotBlank() && wanted.add(it) }?.let { url ->
                act.lifecycleScope.launch {
                    val got = coil3.SingletonImageLoader.get(act).execute(ImageRequest.Builder(act).data(url).size(dp(LOGO_DP), dp(LOGO_DP)).allowHardware(false).build()) as? SuccessResult ?: return@launch
                    logos.put(url, got.image.toBitmap())
                    invalidate()
                }
            }
        }

        // ── Drawing ──

        override fun onDraw(canvas: Canvas) {
            val now = android.os.SystemClock.uptimeMillis()
            val dt = now - frameAt
            frameAt = now
            val moving = x.step(dt) or y.step(dt)
            if (channels.isEmpty()) return
            val clockMs = System.currentTimeMillis()
            val first = (y.at / rowH).toInt().coerceAtLeast(0)
            val last = ((y.at + height - top) / rowH).toInt().coerceAtMost(channels.lastIndex)

            canvas.save()
            canvas.clipRect(left - dp(4), top, width.toFloat(), height.toFloat())
            for (r in first..last) if (r != row) programmes(canvas, r, clockMs)
            if (row in first..last) programmes(canvas, row, clockMs)
            // Now.
            val at = left + px(clockMs) - x.at
            if (at > left) {
                fill.color = TvLight.accent
                canvas.drawRect(at - dp(1), top, at + dp(1), height.toFloat(), fill)
            }
            canvas.restore()

            canvas.save()
            canvas.clipRect(0f, top, left - dp(4), height.toFloat())
            for (r in first..last) channel(canvas, r)
            canvas.restore()
            ticks(canvas)
            if (moving) postInvalidateOnAnimation()
        }

        private fun programmes(canvas: Canvas, r: Int, clockMs: Long) {
            val t = top + r * rowH - y.at + dp(GAP_DP) / 2f
            val b = t + rowH - dp(GAP_DP)
            val list = of(r)
            val cursor = if (r == row) TvGuideRules.at(list, hour) else null
            var drawn = false
            for (e in list) {
                val l = left + px(e.startMs.coerceAtLeast(start)) - x.at
                val rr = left + px(e.endMs) - x.at - dp(GAP_DP)
                if (rr < left || l > width) continue
                drawn = true
                cell(canvas, l, t, rr, b, e.title, here = e === cursor, on = clockMs in e.startMs until e.endMs, past = e.endMs <= clockMs)
            }
            if (cursor == null && r == row || !drawn) cell(canvas, left, t, width.toFloat() - dp(24), b, act.getString(R.string.tv_guide_nothing), here = r == row && cursor == null, on = false, past = true)
        }

        private fun cell(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, text: String, here: Boolean, on: Boolean, past: Boolean) {
            val radius = dp(12).toFloat()
            rect.set(l, t, r, b)
            if (here && level > 0f && LumoraPrefs.glow(act)) {
                canvas.save()
                canvas.translate(l, t)
                drawLumoraHalo(canvas, r - l, b - t, radius, dp(20).toFloat(), TvLight.glow, 1f, halo, dst)
                canvas.restore()
            }
            fill.color = when {
                here -> TvColors.FOCUS_FILL
                on -> ColorUtils.blendARGB(TvLight.deep, TvLight.accent, 0.24f)
                else -> TvLight.card
            }
            canvas.drawRoundRect(rect, radius, radius, fill)
            // Its name stays in sight while its start is off the page.
            val from = maxOf(l, left) + dp(14)
            val room = r - from - dp(10)
            if (room < dp(18)) return
            ink.textSize = dp(15).toFloat()
            ink.typeface = if (here || on) TV_BOLD else android.graphics.Typeface.DEFAULT
            ink.color = if (here) TvColors.ON_FOCUS else if (past) TvColors.TEXT3 else TvColors.TEXT
            val said = TextUtils.ellipsize(text, ink, room, TextUtils.TruncateAt.END)
            canvas.drawText(said, 0, said.length, from, (t + b) / 2f - (ink.ascent() + ink.descent()) / 2f, ink)
        }

        private fun channel(canvas: Canvas, r: Int) {
            val ch = channels[r]
            val t = top + r * rowH - y.at
            val mid = t + rowH / 2f
            val s = dp(LOGO_DP).toFloat()
            val l = dp(48).toFloat()
            val logo = ch.logo?.let { logos.get(it) }
            rect.set(l, mid - s / 2f, l + s * 1.4f, mid + s / 2f)
            fill.color = TvLight.bone
            canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), fill)
            if (logo != null) {
                val k = minOf((rect.width() - dp(8)) / logo.width, (rect.height() - dp(6)) / logo.height)
                val w = logo.width * k
                val h = logo.height * k
                dst.set(rect.centerX() - w / 2f, mid - h / 2f, rect.centerX() + w / 2f, mid + h / 2f)
                canvas.drawBitmap(logo, null, dst, pic)
            }
            ink.textSize = dp(14).toFloat()
            ink.typeface = if (r == row) TV_BOLD else android.graphics.Typeface.DEFAULT
            ink.color = if (r == row) TvColors.TEXT else TvColors.TEXT2
            val from = rect.right + dp(12)
            val said = TextUtils.ellipsize(ch.name, ink, left - from - dp(12), TextUtils.TruncateAt.END)
            canvas.drawText(said, 0, said.length, from, mid - (ink.ascent() + ink.descent()) / 2f, ink)
        }

        private fun ticks(canvas: Canvas) {
            ink.textSize = dp(13).toFloat()
            ink.typeface = TV_BOLD
            ink.color = TvColors.TEXT2
            canvas.save()
            canvas.clipRect(left, 0f, width.toFloat(), top)
            var t = start + ((x.at / dp(MINUTE_DP)).toLong() / 30) * HALF_MS
            while (left + px(t) - x.at < width && t < end) {
                canvas.drawText(clockFormat.format(java.util.Date(t)), left + px(t) - x.at + dp(4), top - dp(12), ink)
                t += HALF_MS
            }
            canvas.restore()
        }
    }

    private const val HEAD_DP = 142
    private const val ROW_DP = 56
    private const val CHANNEL_DP = 256
    private const val LOGO_DP = 38
    private const val TICKS_DP = 34
    private const val GAP_DP = 6
    private const val MINUTE_DP = 5
    private const val PAGE = 6
    private const val HALF_MS = 30 * 60_000L
    private const val SPAN_MS = 36 * 60 * 60_000L
}

/** The guide's cursor, free of views (TvGuideRulesTest). Programmes are in order of their start. */
internal object TvGuideRules {
    /** What is on at [t]; null: the guide has nothing there. */
    fun at(list: List<ProgrammeEntity>, t: Long): ProgrammeEntity? = list.lastOrNull { it.startMs <= t && t < it.endMs }

    /**
     * Where the cursor goes from [t]: into the programme after (or before) the one it is in, a minute past its start so a
     * neighbour that overlaps by a moment isn't hit. Over a hole: half an hour, or to the programme that begins before that.
     * Never before [from] (what is over can't be watched) nor past [to].
     */
    fun step(list: List<ProgrammeEntity>, t: Long, on: Boolean, from: Long, to: Long): Long {
        val here = at(list, t)
        val next = if (on) {
            val edge = here?.endMs ?: (t + HOLE_MS)
            list.firstOrNull { it.startMs > t && (here != null && it.startMs >= here.endMs - MINUTE_MS || here == null && it.startMs <= edge) }?.takeIf { here == null || it.startMs - here.endMs < HOLE_MS }?.let { it.startMs + MINUTE_MS } ?: (edge + if (here != null) MINUTE_MS else 0L)
        } else {
            val edge = here?.startMs ?: (t - HOLE_MS)
            list.lastOrNull { it.endMs <= (here?.startMs ?: t) + MINUTE_MS && it.startMs < t && it !== here }?.takeIf { (here?.startMs ?: t) - it.endMs < HOLE_MS }?.let { it.startMs + MINUTE_MS } ?: (edge - if (here != null) MINUTE_MS else 0L)
        }
        return next.coerceIn(from, to - MINUTE_MS)
    }

    private const val MINUTE_MS = 60_000L
    private const val HOLE_MS = 30 * MINUTE_MS
}
