package com.fahadali.lumora.tv

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.activity.ComponentActivity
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
import com.fahadali.lumora.data.epg.CatchUp
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The TV guide (2026-12-23): every channel of a group against the hours, the way a TV guide has always looked. Left / Right go
 * from programme to programme, Up / Down to what the next channel shows at the same hour; the top says what the one in focus is
 * about. The page moves under the cursor, so the cursor never runs off it. OK: on now, its channel; over, the provider's recording of
 * it (as far back as the channel keeps one: to the left of now); still to come, a reminder. Hold OK: all there is for it.
 * Over a running channel it leaves the picture in sight (the owner, 2026-12-26: as TiviMate does).
 *
 * One view that draws itself: only the rows on screen are drawn and only their programmes are asked for (in batches, kept),
 * so a list of thousands of channels opens at once.
 */
internal object TvGuide {
    /** The channel that plays under the guide, and how another one, or a recording, is put in its place. */
    class Over(val url: String?, val watch: (ChannelEntity, List<ChannelEntity>) -> Unit, val play: (android.content.Intent) -> Unit, val closed: () -> Unit)

    fun open(act: ComponentActivity, p: PlaylistEntity, group: String?, favorites: Boolean, title: String, over: Over? = null) {
        val root = FrameLayout(act).apply { alpha = 0f; isClickable = true }
        if (over == null) root.setBackgroundColor(TvLight.deep)
        else root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33000000, ColorUtils.setAlphaComponent(TvLight.deep, 0xD9), ColorUtils.setAlphaComponent(TvLight.deep, 0xF2), ColorUtils.setAlphaComponent(TvLight.deep, 0xF7)))
        val name = act.tvText(26f).apply { typeface = TV_TITLE }
        val time = act.tvText(15f, TvColors.TEXT2)
        val about = act.tvText(15f, TvColors.TEXT2, lines = if (over == null) 2 else 1).apply { setLineSpacing(act.dp(3).toFloat(), 1f) }
        val empty = act.tvText(18f, TvColors.TEXT2).apply { setText(R.string.loading) }
        val grid = Grid(act, p) { channel, programme ->
            name.text = programme?.title ?: channel.name
            time.text = listOfNotNull(channel.name.takeIf { programme != null }, programme?.let { hours(act, channel, it) }).joinToString("  ·  ")
            about.text = programme?.description?.takeIf { it.isNotBlank() } ?: if (programme == null) act.getString(R.string.tv_guide_nothing) else ""
        }
        val headTop = if (over == null) 28 else OVER_TOP_DP
        root.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(act.tvText(14f, TvColors.TEXT3, bold = true).apply { text = act.getString(R.string.tv_guide_of, title) })
            addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
            addView(time, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(6) })
            addView(about, LinearLayout.LayoutParams(act.dp(760), -2).apply { topMargin = act.dp(8) })
        }, FrameLayout.LayoutParams(-1, act.dp(HEAD_DP)).apply { marginStart = act.dp(48); marginEnd = act.dp(48); topMargin = act.dp(headTop) })
        root.addView(grid, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(headTop + HEAD_DP - (if (over == null) 0 else ONE_LINE_DP) + 6) })
        root.addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val overlay = TvOverlay(act, root)
        fun close(then: () -> Unit = {}) = overlay.close { done -> grid.stop(); root.animate().alpha(0f).setDuration(160).withEndAction { done(); over?.closed?.invoke(); then() }.start() }
        fun watch(ch: ChannelEntity) {
            if (over == null) TvNav.open(act, ch, group = group, favoritesOnly = favorites)
            else close { if (ch.url != over.url) over.watch(ch, grid.channels) }
        }
        fun play(recording: android.content.Intent) = if (over == null) act.startActivity(recording) else close { over.play(recording) }
        grid.onOk = { ch, e -> TvProgramme.ok(act, p, ch, e, { watch(ch) }, ::play, grid::changed) }
        grid.onHold = { ch, e -> TvProgramme.menu(act, p, ch, e, { watch(ch) }, ::play, grid::changed) }
        overlay.onBack = { if (!grid.toNow()) close() }
        overlay.open()
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen && over == null) overlay.hideBehind() }.start()
        grid.requestFocus()
        suspend fun load() = act.app.repository.channelsForZapping(p.id, Kind.LIVE, group, favorites).also { channels ->
            empty.isVisible = channels.isEmpty()
            if (channels.isEmpty()) empty.setText(R.string.tv_no_channels)
        }
        act.lifecycleScope.launch {
            val channels = load()
            if (channels.isNotEmpty()) grid.show(channels, channels.indexOfFirst { it.url == over?.url }.coerceAtLeast(0))
        }
        // A channel hidden or renamed here: the rows follow, the cursor stays.
        grid.onChanged = {
            act.lifecycleScope.launch {
                delay(TABLE_MS)
                grid.follow(load())
            }
        }
    }

    private fun hours(act: ComponentActivity, ch: ChannelEntity, p: ProgrammeEntity): String {
        val f = android.text.format.DateFormat.getTimeFormat(act)
        val now = System.currentTimeMillis()
        val day = if (android.text.format.DateUtils.isToday(p.startMs)) null
        else android.text.format.DateUtils.formatDateTime(act, p.startMs, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY)
        val left = when {
            now in p.startMs until p.endMs -> act.getString(R.string.tv_r3pp_min_left, ceil((p.endMs - now) / 60_000.0).toInt())
            p.startMs > now -> act.getString(if (TvReminders.isSet(act, ch, p)) R.string.m3e_guide_reminder_on else R.string.tv_r3pp_upcoming)
            else -> act.getString(if (CatchUp.possible(ch, p.startMs, now)) R.string.tv_iptv_aired_kept else R.string.tv_iptv_aired)
        }
        return listOfNotNull(day, "${f.format(java.util.Date(p.startMs))} – ${f.format(java.util.Date(p.endMs))}", left).joinToString("  ·  ")
    }

    @SuppressLint("ViewConstructor")
    private class Grid(private val act: ComponentActivity, private val p: PlaylistEntity, private val told: (ChannelEntity, ProgrammeEntity?) -> Unit) : View(act) {
        var onOk: (ChannelEntity, ProgrammeEntity?) -> Unit = { _, _ -> }
        var onHold: (ChannelEntity, ProgrammeEntity?) -> Unit = { _, _ -> }

        var channels: List<ChannelEntity> = emptyList()
            private set
        private val guide = HashMap<String, List<ProgrammeEntity>>()
        /** What was asked for: a channel's guide, half a day at a time (a week of them all would be tens of thousands). */
        private val asked = HashSet<Pair<String, Long>>()
        /** Read once, and again when one was set here: never while drawing. */
        private var reminded = TvReminders.keys(act)

        var onChanged: () -> Unit = {}

        fun changed() {
            reminded = TvReminders.keys(act)
            onChanged()
            tell()
            invalidate()
        }
        private var job: Job? = null
        private var clock: Job? = null

        /** Where it opens: the half hour before now. */
        private val home = Calendar.getInstance().apply { set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); set(Calendar.MINUTE, if (get(Calendar.MINUTE) < 30) 0 else 30) }.timeInMillis
        /** As far back as any channel keeps what it sent. */
        private val start = home - BACK_MS
        private val end = home + SPAN_MS
        /** OK went down here (not on what opened the guide), and wasn't held yet. */
        private var pressed = false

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
        private val play = android.graphics.Path()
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

        fun follow(list: List<ChannelEntity>) {
            channels = list
            row = row.coerceIn(0, list.lastIndex.coerceAtLeast(0))
            ask()
            tell()
            follow()
        }

        fun show(list: List<ChannelEntity>, at: Int) {
            channels = list
            row = at
            x.rest(px(home))
            y.rest(rowsFrom() * rowH)
            ask()
            tell()
            invalidate()
        }

        /** Back from the past or from far ahead: to now. False: it is there already. */
        fun toNow(): Boolean {
            val now = System.currentTimeMillis()
            if (abs(x.to - px(home)) < 1f) return false
            hour = now
            ask()
            tell()
            x.to = px(home)
            frameAt = android.os.SystemClock.uptimeMillis()
            invalidate()
            return true
        }

        private fun rowsFrom(): Int {
            val shown = ((height - top) / rowH).toInt().coerceAtLeast(1)
            return (row - if (shown > 6) 2 else 1).coerceIn(0, (channels.size - shown + 1).coerceAtLeast(0))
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
                    val now = System.currentTimeMillis()
                    // To the left of now: as far as this channel keeps its programmes. Coming from there, back to where it was.
                    val since = channels.getOrNull(row)?.let { CatchUp.since(it, now) } ?: now
                    hour = TvGuideRules.step(of(row), hour, on, minOf(since, hour).coerceAtLeast(start), end)
                }
                // The remote's own menu key: as OK held.
                KeyEvent.KEYCODE_MENU -> {
                    if (event.repeatCount == 0) channels.getOrNull(row)?.let { onHold(it, TvGuideRules.at(of(row), hour)) }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) pressed = true
                    else if (pressed && event.isLongPress) {
                        pressed = false
                        channels.getOrNull(row)?.let { onHold(it, TvGuideRules.at(of(row), hour)) }
                    }
                    return true
                }
                else -> return super.onKeyDown(code, event)
            }
            ask()
            tell()
            follow()
            return true
        }

        override fun onKeyUp(code: Int, event: KeyEvent): Boolean {
            if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER) return super.onKeyUp(code, event)
            if (pressed) channels.getOrNull(row)?.let { onOk(it, TvGuideRules.at(of(row), hour)) }
            pressed = false
            return true
        }

        /** The page goes under the cursor: its row in the third place, its programme's start in view. */
        private fun follow() {
            y.to = rowsFrom() * rowH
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
            // The half days in sight, where the cursor is and where the page goes.
            val from = minOf(hour, start + (x.to / dp(MINUTE_DP) * 60_000f).toLong()) - HALF_MS
            for (part in from / PART_MS..(from + LOOK_MS) / PART_MS) {
                val keys = near.mapNotNull { channels[it].tvgId?.takeIf { k -> k.isNotBlank() && (k to part) !in asked } }.distinct()
                if (keys.isEmpty()) continue
                asked += keys.map { it to part }
                act.lifecycleScope.launch {
                    val found = try {
                        act.app.epg.programmesFor(p.id, keys, part * PART_MS, (part + 1) * PART_MS)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        asked -= keys.map { it to part }.toSet()
                        return@launch
                    }
                    // One across midnight is in both halves.
                    for ((k, more) in found.groupBy { it.channelKey }) {
                        guide[k] = (guide[k].orEmpty() + more.filter { it.endMs > it.startMs }).distinctBy { it.startMs }.sortedBy { it.startMs }
                    }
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
            // Now: between the rows and under them, never through somebody's words.
            val at = left + px(clockMs) - x.at
            if (at > left) {
                fill.color = TvLight.accent
                canvas.drawRect(at - dp(1), top, at + dp(1), height.toFloat(), fill)
            }
            for (r in first..last) if (r != row) programmes(canvas, r, clockMs)
            if (row in first..last) programmes(canvas, row, clockMs)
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
            val ch = channels[r]
            val cursor = if (r == row) TvGuideRules.at(list, hour) else null
            var drawn = false
            for (e in list) {
                val l = left + px(e.startMs.coerceAtLeast(start)) - x.at
                val rr = left + px(e.endMs) - x.at - dp(GAP_DP)
                if (rr < left || l > width) continue
                drawn = true
                cell(canvas, l, t, rr, b, e.title, here = e === cursor, on = clockMs in e.startMs until e.endMs, past = e.endMs <= clockMs, kept = e.endMs <= clockMs && CatchUp.possible(ch, e.startMs, clockMs), bell = reminded.isNotEmpty() && e.startMs > clockMs && TvReminderRules.key(ch.playlistId, ch.url, e.startMs) in reminded)
            }
            if (cursor == null && r == row || !drawn) cell(canvas, left, t, width.toFloat() - dp(24), b, act.getString(R.string.tv_guide_nothing), here = r == row && cursor == null, on = false, past = true)
        }

        private fun cell(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, text: String, here: Boolean, on: Boolean, past: Boolean, kept: Boolean = false, bell: Boolean = false) {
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
            var room = r - from - dp(10)
            if (room < dp(18)) return
            if ((kept || bell) && room > dp(44)) {
                // A small play: it can still be seen. A dot: you will be reminded.
                val cy = (t + b) / 2f
                val cx = r - dp(20)
                fill.color = if (here) TvColors.ON_FOCUS else TvLight.accent
                if (bell) canvas.drawCircle(cx, cy, dp(5).toFloat(), fill)
                else {
                    play.rewind()
                    play.moveTo(cx - dp(4), cy - dp(6))
                    play.lineTo(cx - dp(4), cy + dp(6))
                    play.lineTo(cx + dp(6), cy)
                    play.close()
                    canvas.drawPath(play, fill)
                }
                room -= dp(24)
            }
            ink.textSize = dp(15).toFloat()
            ink.typeface = if (here || on) TV_BOLD else android.graphics.Typeface.DEFAULT
            ink.color = if (here) TvColors.ON_FOCUS else if (past && !kept) TvColors.TEXT3 else if (past) TvColors.TEXT2 else TvColors.TEXT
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
            var said = false
            while (left + px(t) - x.at < width && t < end) {
                val hourText = clockFormat.format(java.util.Date(t))
                // Another day than today says which, once.
                val day = if (said || android.text.format.DateUtils.isToday(t) || left + px(t) - x.at < left) "" else android.text.format.DateUtils.formatDateTime(act, t, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY) + "  "
                if (day.isNotEmpty()) said = true
                canvas.drawText(day + hourText, left + px(t) - x.at + dp(4), top - dp(12), ink)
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
    private const val BACK_MS = com.fahadali.lumora.data.epg.EpgRepository.KEEP_PAST_MS
    private const val PART_MS = 12 * 60 * 60_000L
    private const val LOOK_MS = 5 * 60 * 60_000L
    /** Over a picture: how much of it stays free above the guide. */
    private const val OVER_TOP_DP = 104
    private const val ONE_LINE_DP = 22
    /** What is hidden is written for the queries a moment after it is chosen. */
    private const val TABLE_MS = 300L
}

/** The guide's cursor, free of views (TvGuideRulesTest). Programmes are in order of their start. */
internal object TvGuideRules {
    /** What is on at [t]; null: the guide has nothing there. */
    fun at(list: List<ProgrammeEntity>, t: Long): ProgrammeEntity? = list.lastOrNull { it.startMs <= t && t < it.endMs }

    /**
     * Where the cursor goes from [t]: into the programme after (or before) the one it is in, a minute past its start so a
     * neighbour that overlaps by a moment isn't hit. Over a hole: half an hour, or to the programme that begins before that.
     * Never before [from] (what the channel no longer keeps) nor past [to].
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
