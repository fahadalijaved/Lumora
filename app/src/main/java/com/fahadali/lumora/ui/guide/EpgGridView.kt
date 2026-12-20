package com.fahadali.lumora.ui.guide

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.KeyEvent
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.customview.widget.ExploreByTouchHelper
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.ui.common.ChannelLogo
import com.fahadali.lumora.ui.common.LogoTone
import com.fahadali.lumora.work.Reminders
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hand-drawn TV guide grid. Rows = channels, x = time. Sticky channel column and time
 * ruler, a "now" line, titles that stay visible while a long show scrolls off the left
 * edge, 2-axis drag + fling. Only visible rows are drawn, so 10k channels are fine;
 * programmes are pulled lazily through [Source].
 *
 * It lives in the M3E guide page as an AndroidView (GuideScreen): its colours are the page's
 * LumoraTheme scheme, passed in with [setColors] (the programme on now in the accent container, the
 * now line in the accent). Idle, it draws nothing on its own but one frame a minute (the now line
 * moving on); a fling or an animated jump asks for frames only while it runs.
 */
class EpgGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Source {
        /** Programmes for row [index] if loaded, else null (and request a load). */
        fun programmes(index: Int): List<ProgrammeEntity>?
        fun logo(index: Int): Bitmap?
        /** Called while scrolling with the visible row range, so data can be prefetched. */
        fun onVisibleRows(first: Int, last: Int)
    }

    interface Listener {
        fun onChannelClick(index: Int)
        fun onProgrammeClick(index: Int, programme: ProgrammeEntity)
        fun onProgrammeLongClick(index: Int, programme: ProgrammeEntity)
        fun programmeAction(index: Int, programme: ProgrammeEntity): Int = R.string.action_details
        fun onTimeScrolled(centerMs: Long) {}
    }

    var source: Source? = null
    var listener: Listener? = null

    var channels: List<ChannelEntity> = emptyList()
        private set

    /**
     * [keepScroll]: the same list again (the guide refreshed, or the user came back from the
     * player) - stay on the channel they were looking at. Only a different category or playlist
     * starts from the top: the old setter always reset to channel 1.
     */
    fun setChannels(list: List<ChannelEntity>, keepScroll: Boolean = false) {
        channels = list
        // A held cell's row means nothing in another list.
        pressedRow = -1
        pressedStartMs = Long.MIN_VALUE
        if (!keepScroll) scrollYpx = 0f
        clampScroll()
        reportRowsEnd()
        invalidate()
    }

    /**
     * Where the rows end (px from the grid's top) when the whole list fits above the floating tab
     * bar, else -1: the page puts a footer in the room under a short list (GuideScreen). Told when
     * the list, the size or the padding changes; never per frame.
     */
    var onRowsEnd: ((Int) -> Unit)? = null
        set(value) {
            field = value
            reportedRowsEnd = Int.MIN_VALUE
            reportRowsEnd()
        }

    private var reportedRowsEnd = Int.MIN_VALUE

    private fun reportRowsEnd() {
        val l = onRowsEnd ?: return
        if (width == 0 || height == 0) return
        val end = headerHeight + contentHeight
        val px = if (channels.isEmpty() || end >= contentBottom) -1 else end.roundToInt()
        if (px == reportedRowsEnd) return
        reportedRowsEnd = px
        l(px)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // The padding (the tab bar's room) can change without a new size.
        reportRowsEnd()
    }

    /** Time window the grid can scroll across. */
    var windowStart = System.currentTimeMillis() - 6 * HOUR
        private set
    var windowEnd = System.currentTimeMillis() + 24 * HOUR
        private set

    fun setWindow(start: Long, end: Long) {
        windowStart = (start / HALF_HOUR) * HALF_HOUR
        windowEnd = max(end, windowStart + 2 * HOUR)
        clampScroll()
        invalidate()
    }

    // ── Metrics ──
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val rowHeight = dp(68f)
    private val headerHeight = dp(40f)
    /**
     * The timeline's scale. Compact (the cover screen) is tighter, so about 85 minutes show beside
     * the 64dp logo column (round 2 critics: ~70 minutes beside an 80dp column left most cells as
     * "Late Ni..." stubs); titles wrap to a second line instead. Set from the width in [onSizeChanged].
     */
    private var pxPerMinute = dp(PX_PER_MINUTE_DP)
    private val gap = dp(2f)
    private val radius = dp(12f)
    private val pad = dp(10f)
    private val channelColWidth get() = when {
        width > dp(700f) -> dp(200f)
        compact -> dp(COMPACT_COL_DP)
        else -> dp(136f)
    }

    /** Narrow (a half-open or mid-size window): a smaller logo and the channel's name on two lines. */
    private val narrow get() = width <= dp(700f)

    /**
     * Compact (the 384dp cover screen): the column is the logo with a short name under it, so the
     * programmes get the width (a 136dp column left them "Mornin..." and one time label).
     */
    private val compact get() = width <= dp(COMPACT_MAX_DP)

    /** Where the grid's content ends: above the floating tab bar (the bottom padding is its room). */
    private val contentBottom get() = (height - paddingBottom).toFloat()

    /**
     * The grid's colours, from the page's Material 3 scheme (LumoraTheme: the title is the theme).
     * The page passes them in ([setColors]); nothing here reads a View theme attribute.
     */
    data class Colors(
        /** Titles, channel names. */
        val ink: Int,
        /** Times, the ruler, the day. */
        val inkSecondary: Int,
        /** Behind the sticky ruler and channel column (the grid's card). */
        val background: Int,
        /** An upcoming programme. */
        val cell: Int,
        /** A programme that has ended. */
        val cellPast: Int,
        /**
         * The programme on now: a quiet tonal fill (a touch of the accent over the highest
         * container), so a column of shows on now never reads as a wall of colour. Its progress
         * bar carries the accent.
         */
        val cellNow: Int,
        /** Text on [cellNow]. */
        val inkNow: Int,
        /** Row and column lines. */
        val divider: Int,
        /** The "now" line and its dot on the ruler: the scheme's accent. */
        val nowLine: Int,
        /**
         * Lumora light: the page's glow (the title palette's `art.glow`, else the accent). The show
         * on now carries it as its progress bar and its light (the plates are never lit at rest).
         */
        val glow: Int = nowLine,
        /** A MIXED logo's plate (Live TV's tonal plate colour); light and dark logos take ChannelLogo's plates. */
        val plate: Int = 0xFF48484C.toInt(),
        /** The progress bar's track on the show on now. */
        val track: Int = 0x33FFFFFF,
        /**
         * The selected programme (pressed, or the one whose sheet is open): the strong fill (the
         * accent container) with Lumora's halo. Only this cell is lit.
         */
        val cellSelected: Int = cellNow,
        /** Text on [cellSelected]. */
        val inkSelected: Int = inkNow,
        /**
         * An upcoming programme with a reminder: a tonal container (the page's secondaryContainer)
         * with its bell, no stroke (round 1 critics: the accent rim was the app's only outlined box).
         */
        val cellReminder: Int = cell,
        /** Text and the bell on [cellReminder]. */
        val inkReminder: Int = ink,
    )

    // Until the page passes its scheme: Lumora's monochrome ink on the card (always dark).
    private var colors = Colors(
        ink = Color.WHITE,
        inkSecondary = 0xB3FFFFFF.toInt(),
        background = Color.TRANSPARENT,
        cell = 0x1FFFFFFF,
        cellPast = 0x0FFFFFFF,
        cellNow = 0x33FFFFFF,
        inkNow = Color.WHITE,
        divider = 0x1AFFFFFF,
        nowLine = Color.WHITE,
    )

    /** The page's scheme changed (a palette arrived): repaint once with it. */
    fun setColors(c: Colors) {
        if (c == colors) return
        colors = c
        applyColors()
        invalidate()
    }

    /** The programme whose sheet is open (channel id, start), lit until it closes; null: none. */
    private var selectedChannelId = Long.MIN_VALUE
    private var selectedStartMs = Long.MIN_VALUE

    /** The page's open programme (its sheet): that cell takes the strong fill and the halo. */
    fun setSelected(channelId: Long?, startMs: Long?) {
        val c = channelId ?: Long.MIN_VALUE
        val s = startMs ?: Long.MIN_VALUE
        if (c == selectedChannelId && s == selectedStartMs) return
        selectedChannelId = c
        selectedStartMs = s
        invalidate()
    }

    /** The cell under the finger (row, start), lit while it is held; MIN_VALUE: none. */
    private var pressedRow = -1
    private var pressedStartMs = Long.MIN_VALUE

    private fun setPressed(row: Int, startMs: Long) {
        if (row == pressedRow && startMs == pressedStartMs) return
        pressedRow = row
        pressedStartMs = startMs
        invalidate()
    }

    private fun isSelected(row: Int, p: ProgrammeEntity): Boolean =
        (row == pressedRow && p.startMs == pressedStartMs) ||
            (p.startMs == selectedStartMs && channels.getOrNull(row)?.id == selectedChannelId)

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint()
    /** The ruler's half-hour ticks: short rounded marks, no hairline grid (round 4). */
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
    }
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp(2f) }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(14f) }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12f) }
    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(13f) }
    private val channelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(13f) }
    /** The compact column's name under the logo. */
    private val smallNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(10.5f) }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val initialsPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /**
     * The narrow column's two-line channel names, made once per (name, width): a StaticLayout per row
     * per frame would allocate on every scroll frame.
     */
    private val nameLayouts = android.util.LruCache<String, android.text.StaticLayout>(64)

    /** The compact column's centred two-line names, made once per (name, width): nothing allocated per frame. */
    private val compactNames = android.util.LruCache<String, android.text.StaticLayout>(64)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val timeFormat = DateFormat.getTimeFormat(context)

    init {
        // Lumora's face (Roboto Flex), never the system's or Samsung's.
        LumoraFonts.init(context)
        titlePaint.typeface = LumoraFonts.typeface(600)
        timePaint.typeface = LumoraFonts.typeface(400)
        headerPaint.typeface = LumoraFonts.typeface(500)
        channelPaint.typeface = LumoraFonts.typeface(500)
        smallNamePaint.typeface = LumoraFonts.typeface(500)
        initialsPaint.typeface = LumoraFonts.typeface(700)
        applyColors()
        // The card clips itself to its rounded shape on every side (round 4: the page's Compose clip
        // left its right corners square in some captures, and a cell's run-on edge bled off).
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cardRadius)
            }
        }
        clipToOutline = true
    }

    private fun applyColors() {
        bgPaint.color = colors.background
        dividerPaint.color = colors.divider
        nowPaint.color = colors.nowLine
        nameLayouts.evictAll()
        compactNames.evictAll()
        titlePaint.color = colors.ink
        timePaint.color = colors.inkSecondary
        headerPaint.color = colors.inkSecondary
        channelPaint.color = colors.ink
        smallNamePaint.color = colors.inkSecondary
    }

    // ── Scrolling ──
    private var scrollXpx = 0f
    private var scrollYpx = 0f
    private val scroller = OverScroller(context)

    private val contentWidth get() = (windowEnd - windowStart) / MINUTE * pxPerMinute
    private val contentHeight get() = channels.size * rowHeight
    private val maxScrollX get() = max(0f, contentWidth - (width - channelColWidth))
    private val maxScrollY get() = max(0f, contentHeight - (height - headerHeight - paddingBottom))

    private fun clampScroll() {
        scrollXpx = scrollXpx.coerceIn(0f, maxScrollX)
        scrollYpx = scrollYpx.coerceIn(0f, maxScrollY)
        reportTime()
        accessibility.invalidateRoot()
    }

    /** The time at the middle of the visible timeline. */
    val centerTime: Long
        get() = windowStart + ((scrollXpx + (width - channelColWidth) / 2f) / pxPerMinute * MINUTE).toLong()

    private var reportedX = Float.NaN

    private fun reportTime() {
        if (scrollXpx == reportedX || width == 0) return
        reportedX = scrollXpx
        listener?.onTimeScrolled(centerTime)
    }

    /**
     * Scroll so the half hour at or before [time] is the timeline's left edge (a day's evening, a
     * programme just reminded): the shows starting on it begin whole at the edge, and the ones before
     * end there, rather than leaving a sliver of each at the edge (round 1 critics: [time] a sixth of
     * the way in opened Tomorrow at about 5:47, every row starting with a 13-minute stub).
     */
    fun scrollToTime(time: Long, animate: Boolean = true) {
        alignNow = false
        val edge = (time / HALF_HOUR) * HALF_HOUR
        scrollToX(((edge - windowStart) / MINUTE * pxPerMinute).coerceIn(0f, maxScrollX), animate)
    }

    /** The scroll that puts [time] about a sixth of the way into the timeline. */
    private fun sixthTarget(time: Long): Float =
        ((time - windowStart) / MINUTE * pxPerMinute - (width - channelColWidth) / 6f).coerceIn(0f, maxScrollX)

    private fun scrollToX(target: Float, animate: Boolean) {
        if (animate && width > 0) {
            scroller.forceFinished(true)
            scroller.startScroll(scrollXpx.roundToInt(), scrollYpx.roundToInt(), (target - scrollXpx).roundToInt(), 0, 450)
            postInvalidateOnAnimation()
        } else {
            scrollXpx = target
            accessibility.invalidateRoot()
            reportTime()
            invalidate()
        }
    }

    /**
     * "Now": the shows on now in the rows on screen start at the timeline's left edge, whole (title,
     * range, progress), with now no further in than [NOW_MAX_IN] of the timeline. A sixth of the way
     * in (round 3) left every show already running as a sliver at the edge on the cover screen.
     * Until the rows on screen have their programmes, the grid sits at a sixth and lines up once,
     * on the first frame they are all there ([alignNow]); a touch or another jump cancels it.
     */
    fun scrollToNow(animate: Boolean = true) {
        val now = System.currentTimeMillis()
        val target = nowTarget(now)
        if (target == null) {
            scrollToX(sixthTarget(now), animate)
            alignNow = true
            return
        }
        alignNow = false
        scrollToX(target, animate)
    }

    /** A "now" waiting for the rows on screen to load ([scrollToNow]). */
    private var alignNow = false

    /**
     * The scroll that puts the earliest start of the shows on now (rows on screen) at the timeline's
     * left edge, kept between "now a sixth of the way in" and [NOW_MAX_IN]; null while a row on
     * screen is still loading.
     */
    private fun nowTarget(now: Long): Float? {
        if (width == 0 || channels.isEmpty()) return null
        val src = source ?: return null
        val timeline = width - channelColWidth
        val first = max(0, (scrollYpx / rowHeight).toInt())
        val last = min(channels.lastIndex, ((scrollYpx + contentBottom - headerHeight) / rowHeight).toInt())
        var earliest = now
        for (row in first..last) {
            val list = src.programmes(row) ?: return null
            for (p in list) if (now in p.startMs until p.endMs && p.startMs < earliest) earliest = p.startMs
        }
        val nowPx = (now - windowStart) / MINUTE * pxPerMinute
        val latest = nowPx - timeline / 6f
        val soonest = nowPx - timeline * NOW_MAX_IN
        val startPx = (earliest - windowStart) / MINUTE * pxPerMinute
        return startPx.coerceIn(soonest, latest).coerceIn(0f, maxScrollX)
    }

    /**
     * Brings the programme at [startMs] on [channelId] into view (a reminder just set from its sheet:
     * its bell and reminder fill show where the user can see them, round 3 critics). Its row only moves
     * when it is not whole on screen; the timeline goes to its start's half hour ([scrollToTime]) when
     * that is outside the visible window.
     */
    fun reveal(channelId: Long, startMs: Long) {
        val row = channels.indexOfFirst { it.id == channelId }
        if (row < 0 || width == 0) return
        val rowTop = row * rowHeight
        val visible = contentBottom - headerHeight
        if (rowTop < scrollYpx || rowTop + rowHeight > scrollYpx + visible) {
            scrollYpx = (rowTop - (visible - rowHeight) / 2f).coerceIn(0f, maxScrollY)
            invalidate()
        }
        val x = (startMs - windowStart) / MINUTE * pxPerMinute
        val timeline = width - channelColWidth
        if (x < scrollXpx || x > scrollXpx + timeline * 0.8f) scrollToTime(startMs)
    }

    fun scrollToRow(index: Int) {
        scrollYpx = (index * rowHeight).coerceIn(0f, maxScrollY)
        invalidate()
    }

    /**
     * The "now" line is placed in onDraw, so it only moved when something else made the grid
     * redraw: left alone, it sat still for hours. Redraw at the top of every minute while shown.
     */
    private val minuteTick = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, untilNextMinute())
        }
    }

    private fun untilNextMinute(): Long =
        (MINUTE.toLong() - System.currentTimeMillis() % MINUTE.toLong()) + 50L

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        removeCallbacks(minuteTick)
        if (isVisible) postDelayed(minuteTick, untilNextMinute())
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(minuteTick)
        reminderPrefs.unregisterOnSharedPreferenceChangeListener(reminderListener)
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        reminderPrefs.registerOnSharedPreferenceChangeListener(reminderListener)
        readReminders()
    }

    // ── Reminders ──
    // A programme with a reminder carries a bell on a tonal fill ([Colors.cellReminder], no stroke),
    // so the guide shows what is set after the notice is gone (round 3). Reminders keeps its set in the default prefs: a change
    // (set, cancel, an Undo, a reminder that has run) repaints the grid once. Nothing is read while
    // no reminder is set, and nothing runs while idle.
    private val reminderPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)

    /** Held here: SharedPreferences keeps its listeners weakly. */
    private val reminderListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == REMINDERS_PREFS_KEY) {
            readReminders()
            invalidate()
        }
    }

    private var anyReminder = false

    private fun readReminders() {
        anyReminder = !reminderPrefs.getStringSet(REMINDERS_PREFS_KEY, null).isNullOrEmpty()
    }

    private fun reminded(row: Int, p: ProgrammeEntity): Boolean =
        anyReminder && row in channels.indices && Reminders.isSet(context, channels[row], p)

    private val bell: android.graphics.drawable.Drawable? =
        androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_notify_reminder)?.mutate()
    private var bellTint = 0
    private val bellSize = dp(16f)

    /** The bell at ([left], [top]) in [color]. */
    private fun drawBell(canvas: Canvas, left: Float, top: Float, color: Int) {
        val b = bell ?: return
        if (bellTint != color) {
            bellTint = color
            b.setTint(color)
        }
        b.setBounds(left.roundToInt(), top.roundToInt(), (left + bellSize).roundToInt(), (top + bellSize).roundToInt())
        b.draw(canvas)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val firstLayout = oldw == 0
        val scale = dp(if (w <= dp(COMPACT_MAX_DP)) COMPACT_PX_PER_MINUTE_DP else PX_PER_MINUTE_DP)
        if (scale != pxPerMinute) {
            // The time at the timeline's left edge stays where it was (a fold, a resize).
            scrollXpx = scrollXpx / pxPerMinute * scale
            pxPerMinute = scale
        }
        clampScroll()
        reportRowsEnd()
        if (firstLayout) scrollToNow(animate = false)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollXpx = scroller.currX.toFloat()
            scrollYpx = scroller.currY.toFloat()
            clampScroll()
            postInvalidateOnAnimation()
        }
    }

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            alignNow = false
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        // The cell under a finger that stays: lit (strong fill + halo) until it lifts or drags.
        override fun onShowPress(e: MotionEvent) {
            val p = programmeAt(e.x, e.y) ?: return
            setPressed(rowAt(e.y), p.startMs)
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            setPressed(-1, Long.MIN_VALUE)
            scrollXpx += dx
            scrollYpx += dy
            clampScroll()
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            scroller.fling(
                scrollXpx.roundToInt(), scrollYpx.roundToInt(), -vx.roundToInt(), -vy.roundToInt(),
                0, maxScrollX.roundToInt(), 0, maxScrollY.roundToInt(),
            )
            postInvalidateOnAnimation()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            setPressed(-1, Long.MIN_VALUE)
            hit(e.x, e.y, long = false)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            setPressed(-1, Long.MIN_VALUE)
            hit(e.x, e.y, long = true)
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) setPressed(-1, Long.MIN_VALUE)
        return detector.onTouchEvent(event) || super.onTouchEvent(event)
    }

    /** The programme under ([x], [y]), if any (the press highlight). */
    private fun programmeAt(x: Float, y: Float): ProgrammeEntity? {
        if (y < headerHeight || x < channelColWidth) return null
        val row = rowAt(y)
        if (row !in channels.indices) return null
        val t = timeAt(x)
        return source?.programmes(row)?.firstOrNull { t in it.startMs until it.endMs }
    }

    private fun rowAt(y: Float): Int = ((y - headerHeight + scrollYpx) / rowHeight).toInt()
    private fun timeAt(x: Float): Long = windowStart + ((x - channelColWidth + scrollXpx) / pxPerMinute * MINUTE).toLong()

    private fun hit(x: Float, y: Float, long: Boolean) {
        if (y < headerHeight || y >= contentBottom) return
        val row = rowAt(y)
        if (row !in channels.indices) return
        if (x < channelColWidth) {
            listener?.onChannelClick(row)
            return
        }
        val t = timeAt(x)
        val p = source?.programmes(row)?.firstOrNull { t in it.startMs until it.endMs }
        if (p == null) return
        if (long) listener?.onProgrammeLongClick(row, p) else listener?.onProgrammeClick(row, p)
    }

    fun programmesChanged() {
        accessibility.invalidateRoot()
        invalidate()
    }

    // Only expose visible cells. Never reuse a departed id for a different broadcast.
    private data class Cell(val channel: Long, val start: Long?)
    private data class Target(val row: Int, val programme: ProgrammeEntity?, val bounds: Rect)
    private var nextId = 1
    private val ids = mutableMapOf<Cell, Int>()

    private fun visibleTargets(): Map<Int, Target> {
        val targets = linkedMapOf<Int, Target>()
        val first = max(0, (scrollYpx / rowHeight).toInt())
        val last = min(channels.lastIndex, ((scrollYpx + contentBottom - headerHeight) / rowHeight).toInt())
        fun x(time: Long) = channelColWidth + (time - windowStart) / MINUTE * pxPerMinute - scrollXpx
        for (row in first..last) {
            val top = headerHeight + row * rowHeight - scrollYpx
            fun add(p: ProgrammeEntity?, left: Float, right: Float) {
                val bounds = Rect(left.roundToInt(), max(top, headerHeight).roundToInt(),
                    right.roundToInt(), min(top + rowHeight, contentBottom).roundToInt())
                if (bounds.isEmpty) return
                val id = ids.getOrPut(Cell(channels[row].id, p?.startMs)) { nextId++ }
                targets[id] = Target(row, p, bounds)
            }
            add(null, 0f, channelColWidth)
            for (p in source?.programmes(row).orEmpty()) {
                add(p, max(channelColWidth, x(p.startMs)), min(width.toFloat(), x(p.endMs)))
            }
        }
        ids.values.retainAll(targets.keys)
        return targets
    }

    private val accessibility = object : ExploreByTouchHelper(this) {
        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids.addAll(visibleTargets().keys)
        }

        override fun getVirtualViewAt(x: Float, y: Float) =
            visibleTargets().entries.firstOrNull { it.value.bounds.contains(x.toInt(), y.toInt()) }?.key ?: INVALID_ID

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val target = visibleTargets()[id]
            node.setBoundsInParent(target?.bounds ?: Rect())
            if (target == null) {
                node.contentDescription = ""
                node.isEnabled = false
                return
            }
            val (row, p) = target
            val name = channels[row].name
            node.className = "android.widget.Button"
            node.isClickable = true
            node.contentDescription = if (p == null) name else listOfNotNull(
                name, p.title, timeFormat.format(p.startMs) + " – " + timeFormat.format(p.endMs),
                context.getString(R.string.now).takeIf { System.currentTimeMillis() in p.startMs until p.endMs },
            ).joinToString(", ")
            val label = if (p == null) R.string.play else listener?.programmeAction(row, p) ?: R.string.action_details
            node.addAction(AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, context.getString(label)))
            if (p != null) {
                node.isSelected = isSelected(row, p)
                node.isLongClickable = true
                node.addAction(AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, context.getString(R.string.action_details)))
            }
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, args: Bundle?): Boolean {
            val (row, p) = visibleTargets()[id] ?: return false
            val sink = listener ?: return false
            when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK ->
                    if (p == null) sink.onChannelClick(row) else sink.onProgrammeClick(row, p)
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> sink.onProgrammeLongClick(row, p ?: return false)
                else -> return false
            }
            return true
        }

        override fun onPopulateNodeForHost(node: AccessibilityNodeInfoCompat) {
            super.onPopulateNodeForHost(node)
            node.isScrollable = maxScrollY > 0 || maxScrollX > 0
            if (scrollYpx > 0) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
            if (scrollYpx < maxScrollY) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
            if (scrollXpx > 0) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_LEFT)
            if (scrollXpx < maxScrollX) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_RIGHT)
        }
    }

    init { ViewCompat.setAccessibilityDelegate(this, accessibility) }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val page = max(rowHeight, contentBottom - headerHeight - rowHeight)
        when (action) {
            AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> scrollYpx += page
            AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> scrollYpx -= page
            AccessibilityActionCompat.ACTION_SCROLL_LEFT.id -> scrollXpx -= width - channelColWidth
            AccessibilityActionCompat.ACTION_SCROLL_RIGHT.id -> scrollXpx += width - channelColWidth
            else -> return super.performAccessibilityAction(action, arguments)
        }
        alignNow = false
        scroller.forceFinished(true)
        clampScroll()
        invalidate()
        return true
    }

    override fun dispatchHoverEvent(event: MotionEvent) = accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)
    override fun dispatchKeyEvent(event: KeyEvent) = accessibility.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        accessibility.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    // ── Drawing ──
    override fun onDraw(canvas: Canvas) {
        // Nothing to show (a message is over it): nothing drawn, the page shows through.
        if (channels.isEmpty()) return
        // The card ends under the last row (3 channels: no ~650dp of empty card with a lone now line);
        // a list longer than the page runs on under the floating tab bar as before.
        val rowsEnd = headerHeight + contentHeight - scrollYpx
        val cardEnd = if (rowsEnd >= contentBottom) height.toFloat() else rowsEnd
        rect.set(0f, 0f, width.toFloat(), cardEnd)
        canvas.drawRoundRect(rect, cardRadius, cardRadius, bgPaint)
        // Everything stays inside the card's rounded shape: a cell running on past the card's
        // right edge or into its bottom corner is cut by the curve, never left square outside it
        // (the outline clip is not honoured on every canvas). The path is remade only when the
        // card's size changes.
        canvas.save()
        canvas.clipPath(cardPath(cardEnd))
        // A "now" waiting for its rows: lined up once, on the first frame they are all loaded.
        if (alignNow && scroller.isFinished) {
            nowTarget(System.currentTimeMillis())?.let {
                alignNow = false
                scrollXpx = it
                reportTime()
            }
        }
        val colW = channelColWidth
        val first = max(0, (scrollYpx / rowHeight).toInt())
        val last = min(channels.lastIndex, ((scrollYpx + height - headerHeight) / rowHeight).toInt())
        source?.onVisibleRows(first, last)

        val visibleStart = timeAt(colW)
        val visibleEnd = timeAt(width.toFloat())
        val now = System.currentTimeMillis()

        val bottom = min(contentBottom, rowsEnd)
        val nowX = colW + (now - windowStart) / MINUTE * pxPerMinute - scrollXpx
        val nowShown = now in visibleStart..visibleEnd
        // The now line leaves out the loading rows and the text it would cross (bands noted below).
        lineX = if (nowShown) nowX else Float.NaN
        skipCount = 0

        // Programme cells
        canvas.save()
        canvas.clipRect(colW, headerHeight, width.toFloat(), height.toFloat())
        // Skeleton rows pulse only while they are loading, and for at most LOADING_PULSE_MS.
        var loadingShown = false
        val pulse = loadingPulse()
        // Three passes: the fills, then the light around the show on now (over its neighbours'
        // edges, under no text), then the text. One pass drew a halo the next row painted over.
        for (row in first..last) {
            val top = headerHeight + row * rowHeight - scrollYpx
            val list = source?.programmes(row)
            if (list == null) {
                // Still loading (the source fetches it): M3E skeleton cells across the row, softly
                // pulsing, never a blank timeline (round 3) nor a grey "Loading" label (round 4).
                drawSkeleton(canvas, row, top, visibleStart, visibleEnd, pulse)
                loadingShown = true
                // No now line over placeholder bars: the row's band is left out.
                skipLine(top, top + rowHeight)
                continue
            }
            drawGaps(canvas, list, top, visibleStart, visibleEnd)
            for (p in list) {
                if (!cellRect(p, top, visibleStart, visibleEnd)) continue
                // Every programme keeps its fill, a sliver too narrow for any text too (only its text
                // is left out, [isBlankSliver]): round 1 critics, rows showed bare card where a show
                // is on, as if the guide had nothing there.
                cellPaint.color = when {
                    isSelected(row, p) -> colors.cellSelected
                    now in p.startMs until p.endMs -> colors.cellNow
                    p.endMs <= now -> colors.cellPast
                    reminded(row, p) -> colors.cellReminder
                    else -> colors.cell
                }
                drawCell(canvas, cellPaint)
            }
        }
        // Lumora light only on the selected programme (pressed, or its sheet open): a soft halo in
        // the page's glow out of its strong fill (no outline). The shows on now stay tonal, so a
        // column of them never turns into a lit wall (round 1). Where the halo has no room (by the
        // channel column, under the ruler, at the card's edges) it blooms inward instead
        // ([drawSelectedLight]), never cut off in a straight line.
        if (pressedRow >= 0 || selectedStartMs != Long.MIN_VALUE) {
            val lightBottom = min(height.toFloat(), cardEnd)
            for (row in first..last) {
                val list = source?.programmes(row) ?: continue
                val top = headerHeight + row * rowHeight - scrollYpx
                for (p in list) {
                    if (!isSelected(row, p)) continue
                    if (cellRect(p, top, visibleStart, visibleEnd)) {
                        drawSelectedLight(canvas, colW, headerHeight, width.toFloat(), lightBottom)
                    }
                }
            }
        }
        for (row in first..last) {
            val list = source?.programmes(row) ?: continue
            val top = headerHeight + row * rowHeight - scrollYpx
            drawGaps(canvas, list, top, visibleStart, visibleEnd, label = true)
            for (p in list) {
                if (!cellRect(p, top, visibleStart, visibleEnd)) continue
                if (isBlankSliver(p, now, row)) continue
                drawCellText(canvas, p, top, now, p.endMs > now && reminded(row, p), isSelected(row, p))
            }
        }
        // The now line, after the text: it is broken only where it would cross a title, a time, a
        // bell or a label (the text pass notes those bands through [skipTextBand]), and over the
        // loading rows, so it never strikes through "EastEnders" or "3:10 PM" (round 1 critics:
        // a text drawn over a continuous line still read as crossed out). It runs over the fills
        // and the progress bars (each show on now's progress ends on it, [drawOnNow]), and stops
        // above the floating tab bar.
        if (nowShown) drawNowLine(canvas, nowX, headerHeight, bottom)
        lineX = Float.NaN
        canvas.restore()
        updateLoadingPulse(loadingShown)

        // Time ruler (sticky top)
        canvas.drawRect(colW, 0f, width.toFloat(), headerHeight, bgPaint)
        // Every half hour's label is centred on its own tick (round 2 critics: a "sticky" first label
        // at the edge named a tick that was off screen, and the labels sat ~5dp right of their ticks,
        // so the last one on the cover screen never fitted). Near either edge a label slides inward
        // only as long as its tick stays under it; one that can't, or that would touch the label
        // before it, is left out. Nothing is allocated but the formatted time.
        var t = (visibleStart / HALF_HOUR) * HALF_HOUR
        var lastLabelRight = colW - dp(4f)
        val labelBase = headerHeight - dp(14f)
        while (t < visibleEnd + HALF_HOUR) {
            val x = colW + (t - windowStart) / MINUTE * pxPerMinute - scrollXpx
            // A pixel's slack: a day or a reveal lands a half hour on the left edge ([scrollToTime]),
            // and the animated scroll ends on whole pixels.
            if (x >= colW - 1f && x <= width.toFloat()) {
                canvas.drawLine(x, headerHeight - dp(9f), x, headerHeight - dp(4f), dividerPaint)
                val label = timeFormat.format(t)
                val w = headerPaint.measureText(label)
                val left = (x - w / 2f)
                    .coerceAtLeast(colW + dp(4f))
                    .coerceAtMost(width - dp(8f) - w)
                // A tick on the left edge keeps its label, starting just after it (the edge's inset).
                if (x >= left - dp(5f) && x <= left + w && left >= lastLabelRight + dp(8f)) {
                    canvas.drawText(label, left, labelBase, headerPaint)
                    lastLabelRight = left + w
                }
            }
            t += HALF_HOUR
        }
        if (nowShown) {
            canvas.drawLine(nowX, headerHeight - dp(3f), nowX, headerHeight, nowPaint)
            canvas.drawCircle(nowX, headerHeight - dp(3f), dp(4f), nowPaint)
        }
        // No ruler hairline (round 4): the ruler sits on the card's tonal fill above the cells.

        // Channel column (sticky left)
        canvas.save()
        canvas.clipRect(0f, headerHeight, colW, cardEnd)
        val plateSize = if (compact) dp(28f) else if (narrow) dp(40f) else dp(48f)
        for (row in first..last) {
            val top = headerHeight + row * rowHeight - scrollYpx
            val ch = channels[row]
            val logo = source?.logo(row)
            if (compact) {
                // The logo centred with the name under it on up to two lines ("Sky Sports" /
                // "Premier League"), so two channels of one family can be told apart (round 3: one
                // line cut both to "Sky Sports...").
                val nameGap = dp(3f)
                val layout = compactNameLayout(ch.name, (colW - dp(6f)).toInt())
                val blockTop = top + max(dp(3f), (rowHeight - plateSize - nameGap - layout.height) / 2f)
                drawPlate(canvas, ch, logo, (colW - plateSize) / 2f, blockTop, plateSize)
                canvas.save()
                canvas.translate(dp(3f), blockTop + plateSize + nameGap)
                layout.draw(canvas)
                canvas.restore()
                continue
            }
            val logoLeft = pad
            val logoTop = top + (rowHeight - plateSize) / 2f
            drawPlate(canvas, ch, logo, logoLeft, logoTop, plateSize)
            val textLeft = logoLeft + plateSize + dp(10f)
            val avail = colW - textLeft - dp(6f)
            if (avail > dp(20f)) {
                if (narrow) {
                    // The cover screen's column is narrow: the name on two lines ("Sky Sports" /
                    // "Main Event"), so two channels of one family can be told apart.
                    val layout = nameLayout(ch.name, avail.toInt())
                    canvas.save()
                    canvas.translate(textLeft, top + (rowHeight - layout.height) / 2f)
                    layout.draw(canvas)
                    canvas.restore()
                } else {
                    val name = TextUtils.ellipsize(ch.name, channelPaint, avail, TextUtils.TruncateAt.END)
                    canvas.drawText(name, 0, name.length, textLeft, top + rowHeight / 2f + sp(5f), channelPaint)
                }
            }
        }
        canvas.restore()
        // No column or row hairlines (round 4): the plates and the tonal cells carry the grid.
        // Corner: day label (on the card's own fill; its top-left corner is the page's clip).

        val day = android.text.format.DateUtils.formatDateTime(
            context, visibleStart + (visibleEnd - visibleStart) / 2,
            android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_ALL or
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_NO_YEAR,
        )
        // The date is the only thing saying which day the grid shows: never cut ("Sat, Oct..." on
        // the cover screen, round 2). Where the column is too narrow for the full form, the short
        // one ("Nov 1" / "1 Nov": round 4, the weekday-and-day skeleton came out "1 Sun", backwards
        // and cryptic); only a column too narrow even for that is cut (never on a phone).
        val dayRoom = colW - pad - dp(10f)
        val dayShown: CharSequence = if (headerPaint.measureText(day) <= dayRoom) {
            day
        } else {
            val short = shortDayFormat.format(java.util.Date(visibleStart + (visibleEnd - visibleStart) / 2))
            if (headerPaint.measureText(short) <= dayRoom) short else TextUtils.ellipsize(short, headerPaint, dayRoom, TextUtils.TruncateAt.END)
        }
        canvas.drawText(dayShown, 0, dayShown.length, pad, headerHeight - dp(14f), headerPaint)
        canvas.restore()
    }

    // ── The card's clip ──
    private val cardClip = android.graphics.Path()
    private var cardClipW = -1
    private var cardClipEnd = -1f

    private fun cardPath(end: Float): android.graphics.Path {
        if (cardClipW != width || cardClipEnd != end) {
            cardClipW = width
            cardClipEnd = end
            cardClip.rewind()
            cardClip.addRoundRect(0f, 0f, width.toFloat(), end, cardRadius, cardRadius, android.graphics.Path.Direction.CW)
        }
        return cardClip
    }

    // ── The now line, around text ──
    /** The now line's x this frame (NaN: not on screen). */
    private var lineX = Float.NaN
    private var skipTops = FloatArray(32)
    private var skipBottoms = FloatArray(32)
    private var skipCount = 0

    private fun skipLine(top: Float, bottom: Float) {
        if (lineX.isNaN()) return
        if (skipCount == skipTops.size) {
            skipTops = skipTops.copyOf(skipCount * 2)
            skipBottoms = skipBottoms.copyOf(skipCount * 2)
        }
        skipTops[skipCount] = top
        skipBottoms[skipCount] = bottom
        skipCount++
    }

    /**
     * A run of text from [left] to [right], between [top] and [bottom]: when the now line crosses
     * it (with a little air either side), its band is left out of the line.
     */
    private fun skipTextBand(left: Float, right: Float, top: Float, bottom: Float) {
        val x = lineX
        if (x.isNaN()) return
        val air = dp(3f)
        if (x < left - air || x > right + air) return
        skipLine(top - air, bottom + air)
    }

    /** The line from [from] to [to] at [x], leaving out the noted bands (sorted and merged here; no allocation). */
    private fun drawNowLine(canvas: Canvas, x: Float, from: Float, to: Float) {
        val n = skipCount
        // Insertion sort by top: a handful of bands a frame.
        for (i in 1 until n) {
            val t = skipTops[i]; val b = skipBottoms[i]
            var j = i - 1
            while (j >= 0 && skipTops[j] > t) {
                skipTops[j + 1] = skipTops[j]; skipBottoms[j + 1] = skipBottoms[j]; j--
            }
            skipTops[j + 1] = t; skipBottoms[j + 1] = b
        }
        val minRun = dp(8f)
        var y = from
        for (i in 0 until n) {
            val t = skipTops[i]
            if (t - y >= minRun) canvas.drawLine(x, y, x, min(t, to), nowPaint)
            y = max(y, skipBottoms[i])
            if (y >= to) return
        }
        if (to - y >= 1f) canvas.drawLine(x, y, x, to, nowPaint)
    }

    /**
     * The stretches of a row with nothing in the guide (a channel without a guide, before the
     * first or after the last programme, holes between them): a quiet "No information" cell, so a
     * row never reads as a black void (round 1 critics). [list] is sorted by start (the DAO's
     * ORDER BY startMs). Holes shorter than [MIN_GAP_MS] are left as the gap between two cells.
     */
    private fun drawGaps(canvas: Canvas, list: List<ProgrammeEntity>, top: Float, visibleStart: Long, visibleEnd: Long, label: Boolean = false) {
        // The holes are measured on the guide's own times (from the window's start), then cut to
        // what is on screen (round 2 critics: a long hole that only showed its last few minutes at
        // the left edge was measured from the edge, judged too short and left as bare card).
        var cursor = windowStart
        for (p in list) {
            if (p.endMs <= cursor) continue
            if (p.startMs - cursor >= MIN_GAP_MS && p.startMs > visibleStart && cursor < visibleEnd) {
                drawGap(canvas, cursor, p.startMs, top, noInformation, label)
            }
            if (p.startMs >= visibleEnd) return
            cursor = max(cursor, p.endMs)
            if (cursor >= visibleEnd) return
        }
        val end = max(windowEnd, visibleEnd)
        if (end - cursor >= MIN_GAP_MS) drawGap(canvas, cursor, end, top, noInformation, label)
    }

    /** [label]: the text pass (the label over the now line); else the fill pass (the cell). */
    private fun drawGap(canvas: Canvas, fromMs: Long, toMs: Long, top: Float, text: String, label: Boolean) {
        val colW = channelColWidth
        val left = colW + (fromMs - windowStart) / MINUTE * pxPerMinute - scrollXpx
        val right = colW + (toMs - windowStart) / MINUTE * pxPerMinute - scrollXpx
        // A gap running on past either visible edge ends there with small corners, as a cell does.
        cellCut = left + gap < colW
        cellRunsOn = right - gap > width
        rect.set(if (cellCut) colW + gap else left + gap, top + gap, if (cellRunsOn) width - gap else right - gap, top + rowHeight - gap)
        if (rect.right - rect.left < dp(MIN_GAP_CELL_DP)) return
        val textLeft = rect.left + pad
        val avail = min(rect.right, width.toFloat()) - textLeft - pad
        // Every hole is a quiet filler cell (round 2 critics: rows that were just bare card before
        // their first show read as broken or half loaded); it says "No information" when that fits
        // whole ("No i..." says no more).
        if (!label) {
            cellPaint.color = colors.cellPast
            drawCell(canvas, cellPaint)
            return
        }
        if (avail <= dp(24f) || timePaint.measureText(text) > avail) return
        timePaint.color = colors.inkSecondary
        val baseline = top + rowHeight / 2f + sp(5f)
        canvas.drawText(text, 0, text.length, textLeft, baseline, timePaint)
        skipTextBand(textLeft, textLeft + timePaint.measureText(text), baseline + timePaint.ascent(), baseline + timePaint.descent())
    }

    private val noInformation: String = context.getString(R.string.guide_no_information)

    // ── Loading: M3E skeleton cells ──

    /** When the skeleton started pulsing (uptime ms; 0: no row on screen is loading). */
    private var loadingSince = 0L

    /** The skeleton's strength now (0..1): a slow breath while rows load, then still. */
    private fun loadingPulse(): Float {
        val since = loadingSince
        if (since == 0L) return 0.5f
        val t = android.os.SystemClock.uptimeMillis() - since
        if (t >= LOADING_PULSE_MS) return 0.5f
        return 0.5f - 0.5f * kotlin.math.cos(t / LOADING_PERIOD_MS * 2.0 * Math.PI).toFloat()
    }

    /**
     * After a frame: rows still loading keep the pulse going (~30 fps, at most [LOADING_PULSE_MS];
     * a row that never loads is left still). None loading: nothing more is asked for.
     */
    private fun updateLoadingPulse(loading: Boolean) {
        if (!loading) {
            loadingSince = 0L
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (loadingSince == 0L) loadingSince = now
        if (now - loadingSince < LOADING_PULSE_MS) postInvalidateDelayed(LOADING_FRAME_MS)
    }

    /**
     * A loading row: tonal placeholder cells (lengths in a fixed per-row rhythm, tied to the timeline
     * so they scroll with it), each with two rounded bars where its title and time will be. No text,
     * no allocation.
     */
    private fun drawSkeleton(canvas: Canvas, row: Int, top: Float, visibleStart: Long, visibleEnd: Long, pulse: Float) {
        val colW = channelColWidth
        val fillAlpha = 0.55f + 0.45f * pulse
        val barAlpha = 0.35f + 0.35f * pulse
        var t = windowStart
        var i = row % SKELETON_MINUTES.size
        while (t < visibleEnd) {
            val end = t + SKELETON_MINUTES[i] * 60_000L
            i = (i + 1) % SKELETON_MINUTES.size
            if (end > visibleStart) {
                val left = colW + (t - windowStart) / MINUTE * pxPerMinute - scrollXpx
                val right = colW + (end - windowStart) / MINUTE * pxPerMinute - scrollXpx
                cellCut = left + gap < colW
                cellRunsOn = right - gap > width
                rect.set(if (cellCut) colW + gap else left + gap, top + gap, if (cellRunsOn) width - gap else right - gap, top + rowHeight - gap)
                if (rect.right - rect.left >= 1f) {
                    cellPaint.color = colors.cellPast
                    cellPaint.alpha = ((colors.cellPast ushr 24) * fillAlpha).roundToInt().coerceIn(0, 255)
                    drawCell(canvas, cellPaint)
                    val l = rect.left + pad
                    val avail = min(rect.right, width.toFloat()) - l - pad
                    if (avail > dp(24f)) {
                        val h = dp(8f)
                        cellPaint.color = colors.inkSecondary
                        cellPaint.alpha = ((colors.inkSecondary ushr 24) * barAlpha * 0.35f).roundToInt().coerceIn(0, 255)
                        val y1 = top + rowHeight / 2f - dp(10f)
                        canvas.drawRoundRect(l, y1, l + avail * 0.62f, y1 + h, h / 2f, h / 2f, cellPaint)
                        val y2 = top + rowHeight / 2f + dp(6f)
                        canvas.drawRoundRect(l, y2, l + avail * 0.36f, y2 + h, h / 2f, h / 2f, cellPaint)
                    }
                }
            }
            t = end
        }
    }

    /**
     * Places [rect] on [p]'s cell in the row at [top]; false when it is off screen. A show that began
     * before the visible window ([cellCut]) starts at the channel column with small left corners (it
     * runs on from there), never as a square-clipped stub half under the column.
     */
    private fun cellRect(p: ProgrammeEntity, top: Float, visibleStart: Long, visibleEnd: Long): Boolean {
        if (p.endMs <= visibleStart || p.startMs >= visibleEnd) return false
        val colW = channelColWidth
        val left = colW + (p.startMs - windowStart) / MINUTE * pxPerMinute - scrollXpx
        val right = colW + (p.endMs - windowStart) / MINUTE * pxPerMinute - scrollXpx
        cellCut = left + gap < colW
        // Running on past the right edge: it ends at the edge with small corners (it goes on from
        // there), never cut square by the card's edge (round 1).
        cellRunsOn = right - gap > width
        rect.set(if (cellCut) colW + gap else left + gap, top + gap, if (cellRunsOn) width - gap else right - gap, top + rowHeight - gap)
        return rect.right - rect.left >= 1f
    }

    /**
     * The cell placed by [cellRect] is the sliver of a show that ran on from earlier and is too
     * narrow to say anything (not even "Ends 6:00"): its text is left out, its fill stays (round 1
     * critics: a sliver left out entirely showed bare card where a show is on). Day switches and
     * reveals land on a half hour ([scrollToTime]), so such slivers are rare (round 3: Tomorrow opened
     * with a column of them before the 6:00 PM shows). The show on now, the selected one and a
     * reminded one keep their mark (a dot or a bell), and a tap on the spot still opens the show.
     */
    private fun isBlankSliver(p: ProgrammeEntity, now: Long, row: Int): Boolean {
        if (!cellCut && !cellRunsOn) return false
        if (now in p.startMs until p.endMs || isSelected(row, p)) return false
        if (!cellCut) {
            // A show just starting at the right edge, too narrow even for its start time: an empty
            // sliver box at the edge said nothing (round 1 critics). Scrolling brings it in whole.
            val room = min(rect.right, width.toFloat()) - rect.left - 2 * dp(6f)
            if (p.endMs > now && reminded(row, p) && room >= bellSize) return false
            // Kept while its title (cut) or, failing that, its start fits.
            if (titleLines(p.title, room, twoLines = false) != null) return false
            return timePaint.measureText(shortTimeFormat.format(p.startMs)) > room
        }
        val avail = min(rect.right, width.toFloat()) - rect.left - 2 * dp(6f)
        if (avail >= dp(SLIVER_MAX_DP)) return false
        if (p.endMs > now && reminded(row, p) && avail >= bellSize) return false
        return timePaint.measureText(endsLabel(shortTimeFormat.format(p.endMs))) > avail
    }

    /** The cell placed by [cellRect] was cut by the window's start. */
    private var cellCut = false

    /** The cell placed by [cellRect] runs on past the timeline's right edge. */
    private var cellRunsOn = false
    private val cellPath = android.graphics.Path()
    private val cellRadii = FloatArray(8)

    /**
     * The cell at [rect] in [paint]: rounded, its left corners small when it runs on from earlier,
     * its right ones small when it runs on past the edge.
     */
    private fun drawCell(canvas: Canvas, paint: Paint) {
        if (!cellCut && !cellRunsOn) {
            canvas.drawRoundRect(rect, radius, radius, paint)
            return
        }
        canvas.drawPath(cellShape(), paint)
    }

    /**
     * The selected programme's light (the channel guide's lumoraGlow, selected) around the cell at
     * [rect]: a halo out of the outline at [GLOW_PEAK] of the glow, falling off over [lightReach],
     * drawn as nine slices of one alpha mask made once. No rim, blur, shader or allocation per frame.
     *
     * Where the cell has no room for the halo inside the programme area ([clipLeft]..[clipBottom]: the
     * channel column, the ruler, the card's edges), the light blooms INWARD from its outline instead,
     * as the kit's `lumoraGlow(inner = true)` on a clipped host (round 1 critics: a halo cut square on
     * the left at the column and flat under the ruler). A side cut by the window ([cellCut],
     * [cellRunsOn]) runs on past the edge, so no light lies along it.
     */
    private fun drawSelectedLight(canvas: Canvas, clipLeft: Float, clipTop: Float, clipRight: Float, clipBottom: Float) {
        val kl = rect.left; val kt = rect.top; val kr = rect.right; val kb = rect.bottom
        val ri = lightRadius
        val si = lightReach
        val outward = !cellCut && !cellRunsOn &&
            kl - clipLeft >= si && kt - clipTop >= si && clipRight - kr >= si && clipBottom - kb >= si
        // A cut side lies past the edge: the light's outline is carried on beyond it.
        val l = if (cellCut) kl - ri - si else kl
        val r = if (cellRunsOn) kr + ri + si else kr
        if (r - l < 2 * ri + 1f || kb - kt < 2 * ri + 1f) return
        val m = lightMask(inner = !outward) ?: return
        val glow = colors.glow
        lightPaint.reset()
        lightPaint.isFilterBitmap = true
        lightPaint.color = glow
        lightPaint.alpha = ((glow ushr 24) * (if (outward) GLOW_PEAK else GLOW_INNER_PEAK)).roundToInt().coerceIn(0, 255)
        val out = if (outward) si else 0
        val cm = ri + out
        val cuts = lightCuts
        cuts[0] = 0; cuts[1] = cm; cuts[2] = cm + 1; cuts[3] = 2 * cm + 1
        val xs = lightXs
        xs[0] = l - out; xs[1] = l + ri; xs[2] = r - ri; xs[3] = r + out
        val ys = lightYs
        ys[0] = kt - out; ys[1] = kt + ri; ys[2] = kb - ri; ys[3] = kb + out
        if (!outward) {
            // Inward light stays inside the cell's own shape (its small corners on a cut side too).
            canvas.save()
            canvas.clipPath(cellShape())
        }
        for (row in 0..2) for (col in 0..2) {
            if (row == 1 && col == 1) continue
            if (xs[col + 1] - xs[col] <= 0f || ys[row + 1] - ys[row] <= 0f) continue
            srcRect.set(cuts[col], cuts[row], cuts[col + 1], cuts[row + 1])
            rect.set(xs[col], ys[row], xs[col + 1], ys[row + 1])
            canvas.drawBitmap(m, srcRect, rect, lightPaint)
        }
        if (!outward) canvas.restore()
        rect.set(kl, kt, kr, kb)
        // No rim (round 2): an outline read as an old outlined box; the selected show is its strong
        // tonal fill and this soft light.
    }

    /** The cell at [rect] as a path (as [drawCell] draws it), in [cellPath]. */
    private fun cellShape(): android.graphics.Path {
        val r = min(radius, (rect.right - rect.left) / 2f)
        val c = min(cutRadius, r)
        val l = if (cellCut) c else r
        val rr = if (cellRunsOn) c else r
        cellRadii[0] = l; cellRadii[1] = l
        cellRadii[2] = rr; cellRadii[3] = rr
        cellRadii[4] = rr; cellRadii[5] = rr
        cellRadii[6] = l; cellRadii[7] = l
        cellPath.rewind()
        cellPath.addRoundRect(rect, cellRadii, android.graphics.Path.Direction.CW)
        return cellPath
    }

    private val lightPaint = Paint()
    private val srcRect = android.graphics.Rect()
    private val lightCuts = IntArray(4)
    private val lightXs = FloatArray(4)
    private val lightYs = FloatArray(4)
    private val cutRadius = dp(4f)

    /** The light's corner and reach in whole pixels, so its mask maps 1:1 and its edge lies on the cell's. */
    private val lightRadius = radius.roundToInt()
    private val lightReach = dp(10f).roundToInt().coerceAtLeast(2)
    private var outerMask: Bitmap? = null
    private var outerTried = false
    private var innerMask: Bitmap? = null
    private var innerTried = false

    private fun lightMask(inner: Boolean): Bitmap? {
        if (inner) {
            if (!innerTried) { innerTried = true; innerMask = buildLightMask(inner = true) }
            return innerMask
        }
        if (!outerTried) { outerTried = true; outerMask = buildLightMask(inner = false) }
        return outerMask
    }

    /**
     * The light's mask: a rounded square of the cells' corner ([lightRadius]) whose straight edges are
     * one pixel. Outward: falling off outside the outline over [lightReach], and solid for a pixel and
     * a half inside it, so the halo overlaps the fill's anti-aliased edge (round 1 critics: a thin dark
     * seam showed between the fill and the halo); empty further in. Inner: falling off inward from the
     * outline over [lightReach], empty outside it. Made once each.
     */
    private fun buildLightMask(inner: Boolean): Bitmap? = try {
        val r = lightRadius
        val s = lightReach.toFloat()
        val cm = r + if (inner) 0 else lightReach
        val n = 2 * cm + 1
        val half = r + 0.5f
        val c0 = n / 2f
        val fall = 3.2f
        val ef = kotlin.math.exp(-fall)
        val hollow = 1.5f
        fun falloff(t: Float): Float = ((kotlin.math.exp(-fall * t) - ef) / (1f - ef)).coerceIn(0f, 1f)
        val pixels = ByteArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val x = i + 0.5f - c0
            val y = j + 0.5f - c0
            val qx = kotlin.math.abs(x) - (half - r)
            val qy = kotlin.math.abs(y) - (half - r)
            val ox = max(qx, 0f)
            val oy = max(qy, 0f)
            val d = kotlin.math.sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - r
            val a = if (inner) {
                if (d >= 0f || -d >= s) 0f else falloff(-d / s)
            } else when {
                d >= s -> 0f
                d >= 0f -> falloff(d / s)
                d > -hollow -> 1f
                else -> 0f
            }
            pixels[j * n + i] = (a * 255f + 0.5f).toInt().toByte()
        }
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8)
        val row = b.rowBytes
        val bytes = if (row == n) pixels else ByteArray(row * n).also { out ->
            for (j in 0 until n) System.arraycopy(pixels, j * n, out, j * row, n)
        }
        b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(bytes))
        b
    } catch (_: Throwable) {
        null
    }

    /**
     * A cell's title and time, inside the cell at [rect]. A show that runs on from before the window
     * says when it ends ("Ends 4:50 AM": its start is off to the left and says nothing). A cut title
     * takes the smaller face when that shows more of it; a cell too narrow for any title keeps its
     * end time (or, on now, a live dot), so no cell on screen is empty or holds only a mark.
     */
    private fun drawCellText(canvas: Canvas, p: ProgrammeEntity, top: Float, now: Long, reminder: Boolean, selected: Boolean) {
        val onNow = now in p.startMs until p.endMs
        val past = p.endMs <= now && !selected
        // A reminder's cell is the tonal reminder container (the fill pass), never stroked.
        val reminderFill = reminder && !onNow && !selected
        val cut = cellCut
        if (onNow) drawOnNow(canvas, p, now)
        // The text ends inside the screen: a show running on past the right edge has its title
        // ellipsized before the edge ("Six O'Clo" was cut hard by the edge), with the cell's inset.
        val textRight = min(rect.right, width.toFloat())
        // A narrow cell keeps a tighter inset, so its time or the start of its title still fits.
        val inset = if (textRight - rect.left < dp(NARROW_CELL_DP)) dp(6f) else pad
        val textLeft = rect.left + inset
        val cellAvail = textRight - textLeft - inset
        // A reminder's bell at the cell's end, beside the title (the title gives it its room).
        val bellRoom = bellSize + dp(4f)
        val withBell = reminder && cellAvail >= bellRoom + dp(24f)
        val avail = if (withBell) cellAvail - bellRoom else cellAvail
        // Selected: the accent container's own ink. On now: its tonal fill's. A reminder: its
        // container's (the bell too, as an icon on a tonal container). Ended: dimmed.
        val ink = when {
            selected -> colors.inkSelected
            onNow -> colors.inkNow
            reminderFill -> colors.inkReminder
            else -> colors.ink
        }
        val tonal = onNow || selected || reminderFill
        val bellColor = if (tonal) ink else colors.nowLine
        titlePaint.color = ink
        timePaint.color = if (tonal) ink else colors.inkSecondary
        if (past) {
            // Ended: a step back, still easy to read (round 4: 60% grey on a near-black cell was too faint).
            titlePaint.alpha = titlePaint.alpha * PAST_TITLE_ALPHA / 0xFF
            timePaint.alpha = timePaint.alpha * PAST_TIME_ALPHA / 0xFF
        } else if (onNow || reminderFill) {
            timePaint.alpha = timePaint.alpha * 0xCC / 0xFF
        }
        // One rule in every cell (round 3 critics: within a row one cell had a range, the next a
        // start, a third with a wrapped title nothing at all): the title, on two lines when its words
        // wrap there ("Escape to the" / "Country"), and ALWAYS one time line under it in the same
        // form: when it starts, or "Ends ..." for a show that ran on from before the window (its start
        // is off to the left). Compact (the cover screen) every time is the short form ("12:30"), so
        // neighbours never mix "12:30 PM" and "12:35". A title cut to a stub ("H...", fewer than
        // [MIN_TITLE_LETTERS] letters) is cut shorter rather than left out (round 4 critics: a cell
        // with only "4:40" in it read as broken; the title, even "Ne...", says what it is): only a
        // cell too narrow for [MIN_STUB_LETTERS] letters shows its time alone, centred.
        val one = titleLines(p.title, avail, twoLines = false)
            ?: titleLines(p.title, avail, twoLines = false, minLetters = MIN_STUB_LETTERS)
        val whole = one != null && one[0].length == p.title.length
        val two = if (one != null && !whole) titleLines(p.title, avail, twoLines = true)?.takeIf { it.size == 2 } else null
        val title: CharSequence? = one?.get(0)
        val paint: TextPaint = titlePaint
        val time: String? = run {
            val ms = if (cut) p.endMs else p.startMs
            val short = shortTimeFormat.format(ms).let { if (cut) endsLabel(it) else it }
            val full = if (compact) null else timeFormat.format(ms).let { if (cut) endsLabel(it) else it }
            when {
                full != null && timePaint.measureText(full) <= avail -> full
                timePaint.measureText(short) <= avail -> short
                else -> null
            }
        }
        if (withBell) {
            val bellLeft = textRight - inset - bellSize
            val bellTop = top + rowHeight / 2f - dp(2f) - bellSize + dp(2f)
            drawBell(canvas, bellLeft, bellTop, bellColor)
            skipTextBand(bellLeft, bellLeft + bellSize, bellTop, bellTop + bellSize)
        }
        if (title == null) {
            when {
                // Too narrow for a title: its time, centred in the row ("Ends 6:00" for a sliver
                // from earlier, the start for a short show), never an empty box. Also on now: "Ends
                // 11:40" says more than a dot (round 3).
                time != null -> {
                    val baseline = top + rowHeight / 2f + sp(5f)
                    canvas.drawText(time, textLeft, baseline, timePaint)
                    skipTextBand(textLeft, textLeft + timePaint.measureText(time), baseline + timePaint.ascent(), baseline + timePaint.descent())
                }
                // On now and too narrow for any time (under ~40dp): the live dot.
                onNow -> drawLiveDot(canvas, top)
                // Too narrow for any time: its reminder's bell, else just the tonal fill (a tap still
                // opens it). A bare "•••" read as a stray glyph in the row (round 2).
                reminder && cellAvail >= bellSize -> {
                    val bellLeft = rect.left + (textRight - rect.left - bellSize) / 2f
                    val bellTop = top + (rowHeight - bellSize) / 2f
                    drawBell(canvas, bellLeft, bellTop, bellColor)
                    skipTextBand(bellLeft, bellLeft + bellSize, bellTop, bellTop + bellSize)
                }
            }
            return
        }
        // The text block (one or two title lines, then the time), centred in the room above the
        // on-now progress bar. Two title lines and the time that don't fit the room (a large font
        // scale) fall back to the one ellipsized line.
        val fs = paint.fontSpacing
        val ts = timePaint.fontSpacing
        val roomTop = rect.top + dp(4f)
        val roomBottom = if (onNow) rect.bottom - dp(11f) else rect.bottom - dp(4f)
        val room = roomBottom - roomTop
        val timeH = if (time != null) ts else 0f
        val lines: Array<CharSequence> = if (two != null && 2 * fs + timeH <= room) two else arrayOf(title)
        val blockH = lines.size * fs + timeH
        val blockTop = roomTop + max(0f, (room - blockH) / 2f)
        var base = blockTop - paint.ascent()
        var w = 0f
        for (line in lines) {
            canvas.drawText(line, 0, line.length, textLeft, base, paint)
            w = max(w, paint.measureText(line, 0, line.length))
            base += fs
        }
        var bandBottom = base - fs + paint.descent()
        if (time != null) {
            val timeBase = blockTop + lines.size * fs - timePaint.ascent()
            canvas.drawText(time, textLeft, timeBase, timePaint)
            w = max(w, timePaint.measureText(time))
            bandBottom = timeBase + timePaint.descent()
        }
        // The title and its time as one band: the now line breaks once across both.
        skipTextBand(textLeft, textLeft + w, blockTop, bandBottom)
    }

    /**
     * [title] in [avail] px: one line (whole, or ellipsized with at least one letter shown), or with
     * [twoLines] the words that fit on the first line and the rest (ellipsized) on a second; null when
     * not even one letter fits. Made once per (title, width in 4dp steps): nothing is measured again
     * while the grid sits still, and a scroll only remakes the cells cut by the edges.
     */
    private fun titleLines(title: String, avail: Float, twoLines: Boolean, minLetters: Int = MIN_TITLE_LETTERS): Array<CharSequence>? {
        if (title.isEmpty()) return null
        val step = dp(4f)
        val q = kotlin.math.floor(avail / step) * step
        if (q < dp(10f)) return null
        val key = "${q.roundToInt()}|${if (twoLines) 2 else 1}|$minLetters|$title"
        titleCache.get(key)?.let { return if (it.isEmpty()) null else it }
        val out = computeTitleLines(title, q, twoLines, minLetters)
        titleCache.put(key, out ?: emptyArray())
        return out
    }

    private fun computeTitleLines(title: String, q: Float, twoLines: Boolean, minLetters: Int): Array<CharSequence>? {
        if (titlePaint.measureText(title) <= q) return arrayOf(title)
        // Cut: at least [MIN_TITLE_LETTERS] letters before the ellipsis ("H..." said nothing, round 3).
        val single: Array<CharSequence>? = TextUtils.ellipsize(title, titlePaint, q, TextUtils.TruncateAt.END)
            .takeIf { it.length >= 2 && it.length - 1 >= min(minLetters, title.length - 1) }?.let { arrayOf(it) }
        if (!twoLines) return single
        // The words that fit whole on the first line; a word is never split across the two.
        var cut = -1
        var i = title.indexOf(' ')
        while (i > 0) {
            if (titlePaint.measureText(title, 0, i) > q) break
            cut = i
            i = title.indexOf(' ', i + 1)
        }
        if (cut <= 0) return single
        val rest = title.substring(cut + 1).trimStart()
        if (rest.isEmpty()) return single
        val second = TextUtils.ellipsize(rest, titlePaint, q, TextUtils.TruncateAt.END)
        if (second.length < rest.length && second.length - 1 < min(MIN_TITLE_LETTERS, rest.length - 1)) return single
        return arrayOf(title.substring(0, cut), second)
    }

    /** [titleLines]' results (an empty array: nothing fits). */
    private val titleCache = android.util.LruCache<String, Array<CharSequence>>(256)

    /** The corner's short day ("Nov 1", "1 Nov"): the narrow channel column's form of the date, month and day in the locale's order. */
    private val shortDayFormat: java.text.DateFormat = run {
        val locale = resources.configuration.locales[0]
        java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
    }

    /** The start time without AM / PM ("5:45", or "17:45"): a narrow cell's last try at a time. */
    private val shortTimeFormat: java.text.DateFormat = run {
        val locale = resources.configuration.locales[0]
        val skeleton = if (DateFormat.is24HourFormat(context)) "Hmm" else "hmm"
        val pattern = DateFormat.getBestDateTimePattern(locale, skeleton).replace("a", "").replace("B", "").trim()
        java.text.SimpleDateFormat(pattern, locale)
    }

    private val endsFormat: String = context.getString(R.string.r2p_ends_at)

    private fun endsLabel(end: String): String = String.format(endsFormat, end)

    /**
     * The show on now: a tonal card (the accent container, [cellNow]) with its progress as an M3
     * linear indicator along the bottom inside the text inset (the visible cell's, also for a show
     * cut by the window's start): the track in [Colors.track], the part already shown in the page's
     * glow (Lumora light). No blur, shader or allocation.
     */
    private fun drawOnNow(canvas: Canvas, p: ProgrammeEntity, now: Long) {
        val h = dp(4f)
        val left = rect.left + pad
        val right = rect.right - pad
        if (right - left < dp(16f)) return
        val bottom = rect.bottom - dp(7f)
        val top = bottom - h
        progressPaint.color = colors.track
        canvas.drawRoundRect(left, top, right, bottom, h / 2f, h / 2f, progressPaint)
        // The part already shown ends on the now line itself (round 1 critics: a fraction of the
        // visible, clipped width ended ~10dp off the line), within the bar.
        val nowAt = channelColWidth + (now - windowStart) / MINUTE * pxPerMinute - scrollXpx
        val end = nowAt.coerceIn(left, right)
        if (end - left >= h) {
            // Selected or not, the part already shown is in the page's glow (Lumora light): the
            // selected fill is a dark tonal one, so the glow reads on it (round 3: ink-black on red).
            progressPaint.color = colors.glow
            canvas.drawRoundRect(left, top, end, bottom, h / 2f, h / 2f, progressPaint)
        }
    }

    /** The show on now too narrow for its title: a live dot in the page's glow. */
    private fun drawLiveDot(canvas: Canvas, top: Float) {
        val w = rect.right - rect.left
        if (w < dp(14f)) return
        markerPaint.style = Paint.Style.FILL
        markerPaint.color = colors.glow
        canvas.drawCircle(rect.left + min(pad + dp(4f), w / 2f), top + rowHeight / 2f - dp(4f), dp(4f), markerPaint)
    }

    /**
     * A channel's logo on its rounded plate, as Live TV's tiles (LumoraLogoPlate): a light logo on
     * the dark plate, a dark one on the light plate, a mixed one on the tonal plate; no logo, its
     * initials on the tonal plate. Never lit at rest (round 5: glow is state only; the grid's light
     * is the show on now's).
     */
    private fun drawPlate(canvas: Canvas, ch: ChannelEntity, logo: Bitmap?, left: Float, top: Float, size: Float) {
        val url = ch.logo
        val tone = if (logo != null && url != null) LogoTone.of(url, logo) else null
        platePaint.color = when (tone) {
            LogoTone.Tone.LIGHT -> ChannelLogo.DARK_PLATE
            LogoTone.Tone.DARK -> ChannelLogo.LIGHT_PLATE
            else -> colors.plate
        }
        canvas.drawRoundRect(left, top, left + size, top + size, plateRadius, plateRadius, platePaint)
        if (logo != null) {
            val inner = size * 0.72f
            val scale = min(inner / logo.width, inner / logo.height)
            val w = logo.width * scale
            val h = logo.height * scale
            rect.set(left + (size - w) / 2f, top + (size - h) / 2f, left + (size + w) / 2f, top + (size + h) / 2f)
            canvas.drawBitmap(logo, null, rect, bitmapPaint)
        } else {
            val initials = ChannelLogo.initials(ch.name).ifEmpty { "#" }
            initialsPaint.color = colors.ink
            initialsPaint.textSize = size * (if (initials.length > 2) 0.30f else 0.36f)
            val y = top + size / 2f - (initialsPaint.descent() + initialsPaint.ascent()) / 2f
            canvas.drawText(initials, left + size / 2f, y, initialsPaint)
        }
    }

    private val plateRadius = dp(10f)
    private val cardRadius = dp(24f)


    private fun compactNameLayout(name: String, width: Int): android.text.StaticLayout {
        val key = "$width\u0000$name"
        compactNames.get(key)?.let { return it }
        val layout = android.text.StaticLayout.Builder.obtain(name, 0, name.length, smallNamePaint, width)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .setLineSpacing(0f, 0.92f)
            .build()
        compactNames.put(key, layout)
        return layout
    }

    private fun nameLayout(name: String, width: Int): android.text.StaticLayout {
        val key = "$width\u0000$name"
        nameLayouts.get(key)?.let { return it }
        val layout = android.text.StaticLayout.Builder.obtain(name, 0, name.length, channelPaint, width)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        nameLayouts.put(key, layout)
        return layout
    }

    private companion object {
        /** The selected programme's halo (LumoraGlowDefaults.PEAK, selected). */
        const val GLOW_PEAK = 0.5f

        /** Its light blooming inward where the halo has no room (LumoraGlowDefaults.PEAK_INNER). */
        const val GLOW_INNER_PEAK = 0.42f

        /** The compact column (logo + short name) and the widest grid that uses it (the cover screen's). */
        const val COMPACT_COL_DP = 64f
        const val COMPACT_MAX_DP = 480f

        /** The timeline's scale (dp per minute), and the compact grid's tighter one. */
        const val PX_PER_MINUTE_DP = 5.2f
        const val COMPACT_PX_PER_MINUTE_DP = 3.4f

        /** Reminders' prefs key (Reminders.PREFS_KEY): a change repaints the bells. */
        const val REMINDERS_PREFS_KEY = "programme_reminders"

        /** Narrower than this, a cell's text takes a tighter inset. */
        const val NARROW_CELL_DP = 72f

        /** A cut title shows at least this many letters before its ellipsis, else only the cell's time. */
        const val MIN_TITLE_LETTERS = 4
        /** A narrow cell's last try at its title before its time alone ("Ne..."). */
        const val MIN_STUB_LETTERS = 2

        /** A show cut by the window's start narrower than this shows only when it ends, no title. */
        const val CUT_TITLE_MIN_DP = 48f

        /** "Now" ([scrollToNow]) sits at most this far into the timeline. */
        const val NOW_MAX_IN = 0.6f

        /** An ended programme's title and time strength (out of 255): dimmer than upcoming, still readable. */
        const val PAST_TITLE_ALPHA = 0xCC
        const val PAST_TIME_ALPHA = 0xD9

        /** Loading rows: the skeleton's breath, how long it may run, and its frame spacing. */
        const val LOADING_PERIOD_MS = 1400.0
        const val LOADING_PULSE_MS = 6000L
        const val LOADING_FRAME_MS = 33L

        /** The skeleton cells' lengths (minutes), cycled per row so rows don't line up. */
        val SKELETON_MINUTES = intArrayOf(60, 30, 45, 90, 30, 60, 45)

        const val MINUTE = 60_000f
        const val HALF_HOUR = 30 * 60_000L
        /** A hole in a row shorter than this is just the gap between two cells (no "No information"). */
        const val MIN_GAP_MS = 10 * 60_000L

        /** A filler cell narrower than this is left as card (a sliver at an edge says nothing). */
        const val MIN_GAP_CELL_DP = 8f

        /** Text room under which a cut cell can show no title (only its end time): it may be a blank sliver ([isBlankSliver]). */
        const val SLIVER_MAX_DP = CUT_TITLE_MIN_DP
        const val HOUR = 60 * 60_000L
    }
}
