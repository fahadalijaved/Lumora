package com.fahadali.lumora.tv.player

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.TvHaloRow
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvLit
import com.fahadali.lumora.tv.TvSourceRow
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * The player's menus and its Sources, in the look of the audio & subtitles dock ([TvTracksPanel], 2026-12-23): a sheet in the
 * title's colour that floats off the edges, rows that fill with the light and glow. One at a time.
 *
 *  - [menu]: a few choices at the foot of the screen, each with its icon and what it is set to now, or one of them ticked. A
 *    menu opened from another one goes back to it ([menu]'s back): Back never throws you out two steps at once.
 *  - [message]: words only (stream info).
 *  - [live]: a list that opens AT ONCE and fills in while it is open (the player's Sources, as the addons answer).
 */
class TvPlayerSheet(
    private val host: FrameLayout,
    private val onOpened: () -> Unit = {},
    private val onClosed: () -> Unit = {},
) {
    private val ctx = host.context
    private var closing = false

    /** One choice of a [menu]: what it is, and what it is set to now. */
    class Choice(val label: CharSequence, val value: CharSequence? = null, val icon: Int? = null)

    private val title = ctx.tvText(21f).apply { typeface = TV_TITLE }

    /** The live list's progress beside the title ("2 of 5 addons"). */
    private val status = ctx.tvText(14f, TvColors.TEXT2).apply { gravity = Gravity.END }

    /** A chip per addon in Sources. */
    private val chipRow = TvHaloRow(ctx)
    private val chips = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
        clipToPadding = false
        clipChildren = false
        // The glow's room.
        setPadding(ctx.dp(20), ctx.dp(16), ctx.dp(20), ctx.dp(12))
        isVisible = false
        addView(chipRow)
    }

    private val rows = TvHaloRow(ctx).apply {
        orientation = LinearLayout.VERTICAL
        // The glow's room, over and under (the scroller cuts at its edge).
        setPadding(ctx.dp(14), ctx.dp(18), ctx.dp(14), ctx.dp(18))
    }

    private var maxHeight = Int.MAX_VALUE
    private val scroll = object : ScrollView(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))

        // Room around the row in focus, so the next one always peeks.
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
            val room = ctx.dp(ROW_H_DP)
            return super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left, rect.top - room, rect.right, rect.bottom + room))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        isFocusable = false
        addView(rows)
    }

    private val liveAdapter = LiveAdapter()
    private val liveRv = TvPanelKit.list(ctx, liveAdapter).apply {
        isVisible = false
        setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(24))
    }

    private val panel: LinearLayout = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = liveKey(event) || super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        isVisible = false
        background = TvLit(TvLight::sheet).apply { cornerRadius = ctx.dp(RADIUS_DP).toFloat() }
        // The lists run off its foot: its round corners are theirs too. No shadow (a full layer on a TV's GPU).
        clipToOutline = true
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(28), ctx.dp(22), ctx.dp(28), ctx.dp(6))
            addView(title, LinearLayout.LayoutParams(-2, -2))
            addView(status, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(16) })
        })
        addView(chips)
        addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -ctx.dp(12); bottomMargin = -ctx.dp(4) })
        addView(liveRv, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    init {
        host.addView(panel, FrameLayout.LayoutParams(0, 0))
    }

    val isOpen get() = panel.isVisible && !closing

    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null

    /** The menu this one was opened from. */
    private var goBack: (() -> Unit)? = null
    private val backKey = (ctx as? ComponentActivity)?.let { a -> TvPanelKit.BackKey(a) { back() } }

    /** Back: to the menu this one came from, else out. */
    fun back() {
        val to = goBack
        if (to != null && !liveMode) to() else close()
    }

    // ── A menu ──

    /**
     * [checked] >= 0 ticks the current choice; focus starts there, or on [start]. Picking runs [onPick] and closes the sheet,
     * unless that opened another one in it. [back]: the menu Back goes to.
     */
    fun menu(titleText: CharSequence, items: List<Choice>, checked: Int = -1, start: Int = 0, back: (() -> Unit)? = null, onPick: (Int) -> Unit) {
        rows.removeAllViews()
        items.forEachIndexed { i, c ->
            rows.addView(row(c, i == checked) { close(); onPick(i) }, LinearLayout.LayoutParams(-1, ctx.dp(ROW_H_DP)).apply { if (i > 0) topMargin = ctx.dp(4) })
        }
        open(titleText, if (checked >= 0) checked else start, back)
    }

    fun list(titleText: CharSequence, items: List<CharSequence>, checked: Int = -1, back: (() -> Unit)? = null, onPick: (Int) -> Unit) =
        menu(titleText, items.map { Choice(it) }, checked, back = back, onPick = onPick)

    /** Words only: they take the focus themselves (Back and OK keep working on them). */
    fun message(titleText: CharSequence, text: CharSequence, back: (() -> Unit)? = null) {
        rows.removeAllViews()
        rows.addView(ctx.tvText(16f, TvColors.TEXT2, lines = 30).apply {
            this.text = text
            setLineSpacing(ctx.dp(6).toFloat(), 1f)
            setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(14), ctx.dp(10))
            isFocusable = true
            defaultFocusHighlightEnabled = false
            setOnClickListener { this@TvPlayerSheet.back() }
        })
        open(titleText, 0, back)
    }

    private fun row(c: Choice, ticked: Boolean, onClick: () -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.dp(14), 0, ctx.dp(16), 0)
        c.icon?.let { icon ->
            addView(ImageView(ctx).apply { setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2) }, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginEnd = ctx.dp(14) })
        }
        addView(ctx.tvText(17f, TvColors.TEXT, bold = ticked).apply { text = c.label }, LinearLayout.LayoutParams(0, -2, 1f))
        if (!c.value.isNullOrBlank()) addView(ctx.tvText(15f, TvColors.TEXT2).apply { text = c.value; maxWidth = ctx.dp(250) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(12) })
        if (ticked) addView(ImageView(ctx).apply { setImageResource(R.drawable.tv_ic_check); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT) }, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(12) })
        TvFocus.row(this, 18f, { if (ticked) picked() else 0 })
        if (ticked) androidx.core.view.ViewCompat.setStateDescription(this, ctx.getString(R.string.tv_on))
        setOnClickListener { onClick() }
    }

    private fun open(titleText: CharSequence, start: Int, back: (() -> Unit)?) {
        // A live list was up: it ends here (its owner hears onClose), the sheet becomes a menu again.
        if (liveMode) leaveLive()
        title.text = titleText
        status.isVisible = false
        chips.isVisible = false
        goBack = back
        maxHeight = (host.height.takeIf { it > 0 } ?: ctx.resources.displayMetrics.heightPixels) - ctx.dp(2 * EDGE_DP + 64)
        panel.layoutParams = FrameLayout.LayoutParams(ctx.dp(MENU_W_DP), -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, ctx.dp(EDGE_DP), ctx.dp(EDGE_DP)) }
        panel.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        // Another menu in the open (or still closing) sheet: its rows are swapped, the sheet stays.
        val reuse = panel.isVisible
        panel.animate().cancel()
        closing = false
        panel.isVisible = true
        panel.translationX = 0f
        hold()
        scroll.scrollTo(0, 0)
        panel.post { (rows.getChildAt(start) ?: rows.getChildAt(0))?.requestFocus() }
        if (reuse) {
            panel.animate().translationY(0f).setDuration(160).start()
            return
        }
        onOpened()
        panel.translationY = ctx.dp(MENU_RISE_DP).toFloat()
        panel.post {
            if (closing || liveMode) return@post
            panel.translationY = offscreen()
            panel.animate().translationY(0f).setDuration(280).setInterpolator(Motion.EMPHASIZED).start()
        }
    }

    /** Focus stays in the sheet, and Back is the sheet's. */
    private fun hold() {
        if (releaseTrap == null) {
            opener = host.findFocus()?.takeIf { !TvPanelKit.inside(it, panel) }
            releaseTrap = RemoteFocus.trap(host, panel)
        }
        backKey?.arm()
    }

    private fun offscreen(): Float = (panel.height + ctx.dp(EDGE_DP)).toFloat()

    fun close() {
        if (!panel.isVisible || closing) return
        closing = true
        goBack = null
        backKey?.disarm()
        if (liveMode) {
            closeLive()
            return
        }
        panel.animate().translationY(offscreen()).setDuration(200).setInterpolator(Motion.ACCELERATE)
            .withEndAction { panel.isVisible = false; panel.translationY = 0f; closing = false }.start()
        releaseTrap?.invoke()
        releaseTrap = null
        opener?.let { o -> host.post { if (!isOpen && o.isShown) o.requestFocus() } }
        opener = null
        // Always tell the host (even after a pick): it brings the controls back unless another panel opened straight away.
        onClosed()
    }

    // ── The live list (R3-10, T48) ──

    /**
     * A row of a [live] list. [key] is unique and stable (the source's url or info hash and file; "failed:<addon>" for a
     * note). [source] with its [info]: a source, [playing] when it is the one on. Without one it is a note ("Torrentio didn't
     * answer · OK to try again"): still focusable, OK hands its key to onPick without closing the list.
     */
    data class LiveRow(val key: String, val label: String, val source: StreamItem? = null, val info: StreamInfo? = null, val playing: Boolean = false) {
        val note: Boolean get() = source == null
    }

    /** The handle of one [live] list. Once it has closed (or another list replaced it), every call is ignored. */
    inner class LiveList internal constructor(internal val onPick: (String) -> Unit, internal val onClose: () -> Unit) {
        internal val opened = PerfLog.now()
        internal var firstRows = true

        val isOpen: Boolean get() = live === this && liveMode && this@TvPlayerSheet.isOpen

        /** What is said beside the title ("2 of 5 addons"); null: nothing. */
        fun setStatus(text: CharSequence?) {
            if (live !== this) return
            status.text = text
            status.isVisible = !text.isNullOrBlank()
        }

        /**
         * The rows as they should read now (best first). The focused row stays where it is: rows shown above it keep their
         * order, everything else follows in the order given ([TvPanelRules.liveOrder]). Rebinds in place (keyed, stable ids).
         */
        fun submit(rows: List<LiveRow>) {
            if (live !== this) return
            submitLive(this, rows)
        }

        /** The chips (the addons that have answered so far), [selected] lit. */
        fun setFilters(filters: List<CharSequence>, selected: Int, onFilter: (Int) -> Unit) {
            if (live !== this) return
            buildChips(filters, selected, onFilter)
        }

        fun close() {
            if (isOpen) this@TvPlayerSheet.close()
        }
    }

    private var liveMode = false
    private var live: LiveList? = null
    private var chosenChip = 0
    private val livePace = TvPanelKit.Pace()

    /**
     * Opens a list AT ONCE ("Finding sources…" until [LiveList.setStatus] says otherwise) that the caller fills with
     * [LiveList.submit] as answers come in.
     *
     * FOCUS: parked on the sheet until the first rows come; then on the one playing in that first batch, else the first row;
     * never moved by later rows. Up / Down move a row (held: paced), Up from the first row goes to the chips, Down from the
     * chips back to the list, Left / Right along the chips. Trapped while open; every arrow is handled here. OK on a source:
     * the list closes, then onPick(key). OK on a note: onPick(key), the list stays. Back closes it: focus goes back to what
     * had it when it opened, then onClose() (also after a pick), then the sheet's own onClosed. Never hide the player's video
     * to show it (the SurfaceView would drop its surface).
     */
    fun live(title: CharSequence, onPick: (key: String) -> Unit, onClose: () -> Unit = {}): LiveList {
        // Another live list (or a menu) was up: it ends; this one takes the sheet.
        val old = live
        live = null
        old?.onClose?.invoke()
        val list = LiveList(onPick, onClose)
        live = list
        this.title.text = title
        status.text = ctx.getString(R.string.tv_r3pnl_finding_sources)
        status.isVisible = true
        chips.isVisible = false
        chipRow.removeAllViews()
        liveAdapter.clear()
        openLive()
        return list
    }

    private fun openLive() {
        val reuse = panel.isVisible
        panel.animate().cancel()
        closing = false
        liveMode = true
        goBack = null
        scroll.isVisible = false
        liveRv.isVisible = true
        panel.layoutParams = FrameLayout.LayoutParams(ctx.dp(LIVE_W_DP), -1, Gravity.END).apply { setMargins(0, ctx.dp(EDGE_DP), ctx.dp(EDGE_DP), ctx.dp(EDGE_DP)) }
        // A home for focus before any row is there (Back and the arrows keep working).
        panel.isFocusable = true
        panel.defaultFocusHighlightEnabled = false
        panel.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        panel.translationY = 0f
        hold()
        if (reuse) {
            panel.isVisible = true
            panel.translationX = 0f
        } else {
            onOpened()
            TvPanelKit.slideIn(panel, fromStart = false, fallbackWidth = ctx.dp(LIVE_W_DP))
        }
        panel.post { if (liveMode && !closing && !hasLiveFocus()) panel.requestFocus() }
    }

    /** Focus is on one of the live list's rows or chips (not parked on the sheet, not outside). */
    private fun hasLiveFocus(): Boolean {
        val f = panel.findFocus() ?: return false
        return f !== panel && TvPanelKit.inside(f, panel)
    }

    private fun closeLive() {
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        val had = panel.findFocus() != null
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        panel.isFocusable = false
        // Focus goes home before the sheet slides away (a focused view that hides drops focus anywhere).
        if (had && !(o != null && o.isShown && o.requestFocus())) panel.findFocus()?.clearFocus()
        TvPanelKit.slideOut(panel, toStart = false, stillWanted = { !closing }) {
            closing = false
        }
        val s = live
        live = null
        s?.onClose?.invoke()
        onClosed()
    }

    /** From live to a menu in the same sheet (a menu opened over it). */
    private fun leaveLive() {
        liveMode = false
        val s = live
        live = null
        s?.onClose?.invoke()
        panel.isFocusable = false
        scroll.isVisible = true
        liveRv.isVisible = false
        liveAdapter.clear()
    }

    private fun picked() = ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.26f)

    private fun buildChips(filters: List<CharSequence>, selected: Int, onFilter: (Int) -> Unit) {
        chosenChip = selected.coerceIn(0, (filters.size - 1).coerceAtLeast(0))
        val focused = (0 until chipRow.childCount).indexOfFirst { chipRow.getChildAt(it).isFocused }
        chips.isVisible = filters.size > 1
        // The same chips (a count moved on): told in place, the focus stays where it is.
        if (filters.size > 1 && chipRow.childCount == filters.size) {
            filters.forEachIndexed { i, label -> dress(chipRow.getChildAt(i) as TextView, i, label, onFilter) }
            return
        }
        chipRow.removeAllViews()
        if (filters.size <= 1) return
        filters.forEachIndexed { i, label ->
            val chip = ctx.tvText(15f).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
                TvFocus.row(this, 20f, { if (chipRow.indexOfChild(this) == chosenChip) picked() else TvLight.card })
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(-2, ctx.dp(40)).apply { if (i > 0) marginStart = ctx.dp(8) })
            dress(chip, i, label, onFilter)
        }
        // Rebuilt under the remote: focus stays on the chip at the same place.
        if (focused >= 0) chipRow.getChildAt(focused.coerceAtMost(chipRow.childCount - 1))?.requestFocus()
    }

    private fun dress(chip: TextView, i: Int, label: CharSequence, onFilter: (Int) -> Unit) {
        chip.text = label
        chip.typeface = if (i == chosenChip) TV_BOLD else android.graphics.Typeface.DEFAULT
        chip.setOnClickListener { onFilter(i) }
        if (!chip.isFocused) (chip.background as? GradientDrawable)?.setColor(if (i == chosenChip) picked() else TvLight.card)
    }

    private fun submitLive(list: LiveList, incoming: List<LiveRow>) {
        val focusedPos = panel.findFocus()?.takeIf { it !== liveRv && TvPanelKit.inside(it, liveRv) }
            ?.let { liveRv.findContainingViewHolder(it)?.bindingAdapterPosition }?.takeIf { it != RecyclerView.NO_POSITION }
        val focusedKey = focusedPos?.let { liveAdapter.rows.getOrNull(it)?.key }
        val order = TvPanelRules.liveOrder(liveAdapter.rows.map { it.key }, focusedKey, incoming.map { it.key })
        val byKey = HashMap<String, LiveRow>(incoming.size * 2)
        incoming.forEach { byKey.putIfAbsent(it.key, it) }
        val next = order.mapNotNull { byKey[it] }
        liveAdapter.submit(next)
        if (next.isEmpty()) {
            // Nothing left to stand on (a filter with nothing): focus goes back to the chips or the sheet.
            if (focusedKey != null) panel.post { if (liveMode && !closing && !hasLiveFocus()) focusChipOrPanel() }
            return
        }
        // The first real rows (not only "X didn't answer" notes): a note that came first took the
        // focus, and the list then kept it on top with every source below it.
        if (list.firstRows && next.any { !it.note }) {
            list.firstRows = false
            PerfLog.log("tv live list: first ${next.size} rows +${PerfLog.now() - list.opened}ms")
            if (!hasLiveFocus() || panel.findFocus()?.let { f -> TvPanelKit.inside(f, liveRv) } == true) {
                val at = next.indexOfFirst { it.playing }.takeIf { it >= 0 } ?: next.indexOfFirst { !it.note }.coerceAtLeast(0)
                (liveRv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, ctx.dp(56))
                TvPanelKit.focusAt(liveRv, at)
            }
            return
        }
        // The focused row went (a filter): the row now at its place takes focus.
        if (focusedPos != null && focusedKey != null && focusedKey !in byKey) {
            val at = focusedPos.coerceAtMost(next.size - 1)
            panel.post { if (liveMode && !closing && !hasLiveFocus()) TvPanelKit.focusAt(liveRv, at) }
        }
    }

    private fun focusChipOrPanel() {
        if (chips.isVisible) chipRow.getChildAt(chosenChip)?.requestFocus() else panel.requestFocus()
    }

    private var lastLiveKey: String? = null

    private fun focusLiveRows() {
        if (liveAdapter.itemCount == 0) return
        TvPanelKit.focusAt(liveRv, liveAdapter.rows.indexOfFirst { it.key == lastLiveKey }.coerceAtLeast(0))
    }

    private fun liveKey(e: KeyEvent): Boolean {
        if (!liveMode || closing || !panel.isVisible) return false
        val code = e.keyCode
        if (!TvPanelKit.isArrow(code)) return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (livePace.tooSoon(e)) return true
        val f = panel.findFocus()
        when {
            f != null && f !== liveRv && TvPanelKit.inside(f, liveRv) -> {
                val pos = liveRv.findContainingViewHolder(f)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> when {
                        pos > 0 -> TvPanelKit.focusAt(liveRv, pos - 1)
                        chips.isVisible -> chipRow.getChildAt(chosenChip)?.requestFocus()
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (pos != RecyclerView.NO_POSITION && pos < liveAdapter.itemCount - 1) TvPanelKit.focusAt(liveRv, pos + 1)
                    // Left / Right: the addon before / after, right from the list (as on the Sources page).
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (chips.isVisible) chipRow.getChildAt(chosenChip - 1)?.also(com.fahadali.lumora.tv.TvSound::press)?.performClick()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (chips.isVisible) chipRow.getChildAt(chosenChip + 1)?.also(com.fahadali.lumora.tv.TvSound::press)?.performClick()
                }
            }
            f != null && TvPanelKit.inside(f, chipRow) -> {
                val i = (0 until chipRow.childCount).indexOfFirst { TvPanelKit.inside(f, chipRow.getChildAt(it)) }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> chipRow.getChildAt(i - 1)?.requestFocus()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> chipRow.getChildAt(i + 1)?.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> focusLiveRows()
                }
            }
            // Parked on the sheet (no rows yet) or lost: onto the rows when there are some.
            else -> when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> focusLiveRows()
                KeyEvent.KEYCODE_DPAD_UP -> if (chips.isVisible) chipRow.getChildAt(chosenChip)?.requestFocus() else focusLiveRows()
                else -> if (f == null) panel.requestFocus()
            }
        }
        return true
    }

    private class LiveHolder(val root: TvSourceRow) : RecyclerView.ViewHolder(root) {
        var row: LiveRow? = null
    }

    private inner class LiveAdapter : RecyclerView.Adapter<LiveHolder>() {
        var rows: List<LiveRow> = emptyList()
            private set
        private val ids = HashMap<String, Long>()

        init { setHasStableIds(true) }

        fun submit(next: List<LiveRow>) {
            val old = rows
            rows = next
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(o: Int, n: Int) = old[o].key == next[n].key
                override fun areContentsTheSame(o: Int, n: Int) = old[o].let { a -> next[n].let { b -> a.note == b.note && a.label == b.label && a.playing == b.playing } }
                override fun getChangePayload(o: Int, n: Int): Any = LIVE_PAYLOAD
            }).dispatchUpdatesTo(this)
        }

        /** A new list starts empty (never under focus: a new list has none yet). */
        fun clear() {
            val n = rows.size
            rows = emptyList()
            lastLiveKey = null
            if (n > 0) notifyItemRangeRemoved(0, n)
        }

        override fun getItemCount() = rows.size
        override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].key) { ids.size + 1L }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LiveHolder {
            val h = LiveHolder(TvSourceRow(ctx))
            // State only: focus is never moved from here.
            TvFocus.row(h.root, TvSourceRow.RADIUS_DP) { has -> if (has) lastLiveKey = h.row?.key }
            h.root.setOnClickListener {
                val row = h.row ?: return@setOnClickListener
                val s = live ?: return@setOnClickListener
                if (!row.note) close()
                s.onPick(row.key)
            }
            return h
        }

        override fun onBindViewHolder(holder: LiveHolder, position: Int) {
            val row = rows[position]
            holder.row = row
            val s = row.source
            val info = row.info
            if (s == null || info == null) holder.root.note(row.label)
            else holder.root.source(s, info, if (row.playing) listOf(TvSourceRow.Mark(ctx.getString(R.string.tv_r3pnl_playing), lit = true)) else emptyList(), from = s.addonName)
        }
    }

    private companion object {
        const val MENU_W_DP = 440
        /** The live list's width. */
        const val LIVE_W_DP = 600
        const val EDGE_DP = 16
        const val RADIUS_DP = 32
        const val ROW_H_DP = 52
        const val MENU_RISE_DP = 420
        val LIVE_PAYLOAD = Any()
    }
}
