package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.accent
import com.fahadali.lumora.player.*

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.ui.common.accentColor

/**
 * The player's menus: a compact dark floating card (#252525, rounded all round) near the bottom,
 * the TV's accent blue for the current choice, inset dividers.
 * Single-choice lists get a check mark; one panel is shown at a time (picking a submenu
 * replaces the panel's content in place). Back / tapping outside closes it.
 *
 * R3-10 (T48) adds a second mode, [live]: a list that opens AT ONCE and fills in while it is open
 * (the player's Sources, as the addons answer). See [live] for its look, focus and Back.
 */
class TvPlayerSheet(
    private val host: FrameLayout,
    private val onOpened: () -> Unit = {},
    private val onClosed: () -> Unit = {},
) {
    private val ctx = host.context
    private val d = ctx.resources.displayMetrics.density
    private var closing = false
    private var maxHeight = Int.MAX_VALUE

    private val scrim = View(ctx).apply {
        setBackgroundColor(0x55000000)
        isVisible = false
        alpha = 0f
        setOnClickListener { close() }
    }

    private val title = TextView(ctx).apply {
        setTextColor(Color.WHITE)
        textSize = 20f
        typeface = com.fahadali.lumora.tv.TV_BOLD
        setPadding(dp(28), dp(24), dp(28), dp(10))
    }

    /** The live list's progress line under the title ("Sources · 2 of 5 addons"). */
    private val status = TextView(ctx).apply {
        setTextColor(TvColors.TEXT2)
        textSize = 15f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(24), 0, dp(24), dp(10))
        isVisible = false
    }

    /** Optional filter chips under the title (e.g. one per addon in Sources). */
    private val chipRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(20), dp(2), dp(20), dp(8))
    }
    private val chips = android.widget.HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = false
        isVisible = false
        addView(chipRow)
    }

    private val rows = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(10))
    }

    private val scroll = object : ScrollView(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val cap = (maxHeight - title.measuredHeight.coerceAtLeast(dp(60))).coerceAtLeast(dp(120))
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        addView(rows)
    }

    private val liveAdapter = LiveAdapter()
    private val liveRv = TvPanelKit.list(ctx, liveAdapter).apply {
        isVisible = false
        setPadding(dp(12), dp(4), dp(4), dp(24))
    }

    private val panel = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = liveKey(event) || super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        isVisible = false
        // No shadow on TV (each one costs a full layer on its GPU).
        addView(title)
        addView(status)
        addView(chips)
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(liveRv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    init {
        host.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        host.addView(panel, FrameLayout.LayoutParams(0, 0))
    }

    val isOpen get() = panel.isVisible && !closing

    /** Remote: the row to focus when the panel opens, the view to give focus back to, and the trap. */
    private var focusRow = 0
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null

    /** A list; [checked] >= 0 marks the current choice. Picking runs [onPick] and closes the panel. */
    fun list(
        titleText: CharSequence,
        items: List<CharSequence>,
        checked: Int = -1,
        filters: List<String>? = null,
        filter: Int = 0,
        onFilter: ((Int) -> Unit)? = null,
        onPick: (Int) -> Unit,
    ) {
        title.text = titleText
        chipRow.removeAllViews()
        chips.isVisible = filters != null && filters.size > 1
        filters?.forEachIndexed { i, label ->
            val on = i == filter
            chipRow.addView(TextView(ctx).apply {
                text = label
                textSize = 13f
                setTextColor(if (on) Color.WHITE else 0xCCFFFFFF.toInt())
                typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(if (on) CHIP_CHOSEN else 0x26FFFFFF)
                }
                setOnClickListener { onFilter?.invoke(i) }
                if (true) com.fahadali.lumora.tv.RemoteFocus.button(this)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        rows.removeAllViews()
        items.forEachIndexed { i, label -> rows.addView(row(label, i == checked) { close(notify = false); onPick(i) }) }
        focusRow = checked.coerceAtLeast(0)
        open()
    }

    /** Plain text (stream info, help). */
    fun message(titleText: CharSequence, text: CharSequence) {
        title.text = titleText
        chips.isVisible = false
        rows.removeAllViews()
        rows.addView(TextView(ctx).apply {
            this.text = text
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 15f
            setLineSpacing(0f, 1.25f)
            setPadding(dp(24), dp(4), dp(24), dp(12))
            setTextIsSelectable(true)
            // TV app: the text itself takes remote focus (so Back / OK still work on it).
            if (true) { setTextIsSelectable(false); isFocusable = true }
        })
        focusRow = 0
        open()
    }

    private fun row(label: CharSequence, checked: Boolean, onClick: () -> Unit): View {
        val text = TextView(ctx).apply {
            this.text = label
            setTextColor(if (checked) ACCENT else Color.WHITE)
            textSize = 17f
            if (checked) typeface = com.fahadali.lumora.tv.TV_BOLD
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.1f)
        }
        val check = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_check)
            imageTintList = ColorStateList.valueOf(ACCENT)
            isVisible = checked
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(30), dp(12), dp(28), dp(12))
            addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(check, LinearLayout.LayoutParams(dp(22), dp(22)))
            isClickable = true
            val tv = android.util.TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            foreground = ContextCompat.getDrawable(ctx, tv.resourceId)
            setOnClickListener { onClick() }
            // Remote: the focused row turns white (it was unreachable: clickable but not focusable).
            if (true) {
                com.fahadali.lumora.tv.RemoteFocus.row(this, 999f, dp(14), insetVerticalPx = dp(4))
            }
        }
    }

    private fun open() {
        // A live list was up: it ends here (its owner hears onClose), the panel becomes a menu again.
        if (liveMode) leaveLive()
        panel.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        panel.background = GradientDrawable().apply {
            setColor(PANEL)
            cornerRadius = 26 * d
        }
        panel.clipToOutline = true
        panel.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        // Floating card near the bottom (thumb reach), compact.
        val avail = (host.width.takeIf { it > 0 } ?: Int.MAX_VALUE) - dp(24)
        val w = minOf(avail, dp(420))
        panel.layoutParams = FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(12) + bottomInset()
        }
        panel.setPadding(0, 0, 0, dp(6))
        maxHeight = (host.height * 0.6f).toInt()
        if (true) {
            // TV: on the right, centred, inside the safe area (the TV crops its outer edge), and
            // no hairlines (the focused row is a white pill).
            panel.layoutParams = FrameLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(56)
            }
            panel.setPadding(0, dp(6), 0, dp(10))
            maxHeight = (host.height * 0.8f).toInt()
        } else {
            // Inset hairlines between rows.
            for (i in 0 until rows.childCount) {
                val v = rows.getChildAt(i)
                if (v is LinearLayout && i < rows.childCount - 1) v.background = divider
            }
        }
        // Reusing an open (or still closing) panel for a submenu: cancel the exit so it isn't hidden afterwards.
        val reuse = panel.isVisible
        panel.animate().cancel(); scrim.animate().cancel()
        closing = false
        scrim.isVisible = true
        panel.isVisible = true
        for (i in 0 until rows.childCount) rows.getChildAt(i).apply {
            alpha = 0f
            translationY = 14 * d
            animate().alpha(1f).translationY(0f).setStartDelay(60L + minOf(i, 10) * 28L).setDuration(260).start()
        }
        // TV app only (the phone app is unchanged): focus starts on the current choice, stays in the panel.
        if (true) {
            if (releaseTrap == null) {
                opener = host.findFocus()
                releaseTrap = com.fahadali.lumora.tv.RemoteFocus.trap(host, panel)
            }
            panel.post { (rows.getChildAt(focusRow) ?: rows.getChildAt(0))?.requestFocus() }
        }
        if (reuse) {
            panel.animate().translationY(0f).setDuration(160).start()
            scrim.animate().alpha(1f).setDuration(120).start()
            return
        }
        onOpened()
        panel.post {
            panel.translationY = offscreen()
            panel.animate().translationY(0f).setDuration(280)
                .setInterpolator(com.fahadali.lumora.ui.common.Motion.DECELERATE).start()
            scrim.animate().alpha(1f).setDuration(200).start()
        }
    }

    private fun offscreen(): Float = (panel.height + ((panel.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0)).toFloat()

    private fun bottomInset(): Int =
        androidx.core.view.ViewCompat.getRootWindowInsets(host)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: 0

    fun close(notify: Boolean = true) {
        if (!panel.isVisible || closing) return
        closing = true
        if (liveMode) {
            closeLive()
            return
        }
        panel.animate().translationY(offscreen())
            .setDuration(200).setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction { panel.isVisible = false; panel.translationY = 0f; closing = false }.start()
        scrim.animate().alpha(0f).setDuration(180).withEndAction { scrim.isVisible = false }.start()
        releaseTrap?.invoke()
        releaseTrap = null
        opener?.let { o -> host.post { if (!isOpen && o.isShown) o.requestFocus() } }
        opener = null
        // Always tell the host (even after a pick): it brings the controls back unless another
        // panel opened straight away.
        onClosed()
    }

    private fun dp(v: Int) = (v * d).toInt()

    /** An inset divider under a row. */
    private val divider: android.graphics.drawable.Drawable
        get() = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply { setColor(0x1FFFFFFF); setSize(1, maxOf(1, (0.5f * d).toInt())) },
        )).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerInset(0, dp(24), 0, dp(24), 0)
        }

    // ── The live list (R3-10, T48) ──

    /**
     * A row of a [live] list. [key] is unique and stable (the source's url or info hash and file;
     * "failed:<addon>" for a note), [tag] a small pill at the row's end ("Playing"), [note] a row
     * that isn't a choice (an addon that didn't answer: "Torrentio didn't answer · OK to try again"):
     * still focusable, OK hands its key to onPick without closing the list.
     */
    data class LiveRow(val key: String, val label: CharSequence, val tag: CharSequence? = null, val note: Boolean = false)

    /** The handle of one [live] list. Once it has closed (or another list replaced it), every call is ignored. */
    inner class LiveList internal constructor(internal val onPick: (String) -> Unit, internal val onClose: () -> Unit) {
        internal val opened = PerfLog.now()
        internal var firstRows = true

        val isOpen: Boolean get() = live === this && liveMode && this@TvPlayerSheet.isOpen

        /** The line under the title ("Sources · 2 of 5 addons"); null hides it. */
        fun setStatus(text: CharSequence?) {
            if (live !== this) return
            status.text = text
            status.isVisible = !text.isNullOrBlank()
        }

        /**
         * The rows as they should read now (best first). The focused row stays where it is: rows
         * shown above it keep their order, everything else follows in the order given
         * ([TvPanelRules.liveOrder]). Rebinds in place (keyed, stable ids).
         */
        fun submit(rows: List<LiveRow>) {
            if (live !== this) return
            submitLive(this, rows)
        }

        /** New filter chips (the addons that have answered so far), [selected] lit. */
        fun setFilters(filters: List<CharSequence>, selected: Int = 0, onFilter: ((Int) -> Unit)? = liveOnFilter) {
            if (live !== this) return
            buildLiveChips(filters, selected, onFilter)
        }

        fun close() {
            if (isOpen) this@TvPlayerSheet.close()
        }
    }

    private var liveMode = false
    private var live: LiveList? = null
    private var liveOnFilter: ((Int) -> Unit)? = null
    private var liveFilter = 0
    private val liveChips = ArrayList<GradientDrawable>()
    private val livePace = TvPanelKit.Pace()
    private val liveBack = (ctx as? ComponentActivity)?.let { a -> TvPanelKit.BackKey(a) { close() } }
    private val accent = ctx.accent()

    /**
     * Opens a list AT ONCE ("Finding sources…" under [title] until [LiveList.setStatus] says
     * otherwise) that the caller fills with [LiveList.submit] as answers come in.
     *
     * LOOK: an OPAQUE [TvColors.SURFACE] panel on the right, full height, [LIVE_W_DP] dp wide (at
     * most 62% of the screen), rounded on its inner side, no scrim, no shadow, no fading edges; in
     * by translation (220 ms, decelerating). [filters] (more than one) are chips under the status
     * line, the chosen one in the accent; [onFilter] gets the chip's index (submit the filtered rows
     * then). Rows are cards on [TvColors.SURFACE_HI], 17sp (the caller's spans kept; colour spans
     * dropped while a row is focused, so a grey stats line stays readable on white), a [LiveRow.tag]
     * pill at the end (a view: never the row's background), a note row with a retry glyph.
     *
     * FOCUS: parked on the panel until the first rows come; then on the tagged ("Playing") row of
     * that first batch, else the first row; never moved by later rows. Up / Down move a row (held:
     * paced), Up from the first row goes to the chips, Down from the chips back to the list, Left /
     * Right along the chips (eaten in the list). Trapped while open; every arrow is handled here.
     * OK on a row: the list closes, then onPick(key). OK on a note: onPick(key), the list stays
     * (submit the retried addon's answer). Back closes it ([close]): focus goes back to what had it
     * when it opened, then onClose() (also after a pick), then the sheet's own onClosed. Never
     * hide the player's video to show it (the SurfaceView would drop its surface).
     */
    fun live(
        title: CharSequence,
        filters: List<CharSequence> = emptyList(),
        onFilter: ((Int) -> Unit)? = null,
        onPick: (key: String) -> Unit,
        onClose: () -> Unit = {},
    ): LiveList {
        // Another live list (or a menu) was up: it ends; this one takes the panel.
        val old = live
        live = null
        old?.onClose?.invoke()
        val list = LiveList(onPick, onClose)
        live = list
        this.title.text = title
        status.text = ctx.getString(R.string.tv_r3pnl_finding_sources)
        status.isVisible = true
        buildLiveChips(filters, 0, onFilter)
        liveAdapter.clear()
        openLive()
        return list
    }

    private fun openLive() {
        val reuse = panel.isVisible
        panel.animate().cancel()
        scrim.animate().cancel()
        closing = false
        liveMode = true
        scroll.isVisible = false
        liveRv.isVisible = true
        // No scrim over the video (a full-screen fade is a whole layer a frame on a TV's GPU).
        if (scrim.isVisible) scrim.animate().alpha(0f).setDuration(120).withEndAction { scrim.isVisible = false }.start()
        val r = dp(24).toFloat()
        panel.background = GradientDrawable().apply {
            setColor(TvColors.SURFACE)
            cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        panel.clipToOutline = false
        val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val w = minOf(dp(LIVE_W_DP), (screen * 0.62f).toInt())
        panel.layoutParams = FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
        // The TV crops its outer edge: the far side keeps 48dp.
        panel.setPadding(dp(8), dp(30), dp(44), 0)
        title.textSize = 22f
        title.typeface = TV_BOLD
        title.setTextColor(TvColors.TEXT)
        // A home for focus before any row is there (Back and the arrows keep working).
        panel.isFocusable = true
        panel.defaultFocusHighlightEnabled = false
        panel.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        panel.isVisible = true
        if (releaseTrap == null) {
            opener = host.findFocus()?.takeIf { !TvPanelKit.inside(it, panel) }
            releaseTrap = com.fahadali.lumora.tv.RemoteFocus.trap(host, panel)
        }
        liveBack?.arm()
        if (reuse) {
            panel.translationY = 0f
            panel.translationX = 0f
        } else {
            onOpened()
            TvPanelKit.slideIn(panel, fromStart = false, fallbackWidth = w)
        }
        panel.post { if (liveMode && !closing && !hasLiveFocus()) panel.requestFocus() }
    }

    /** Focus is on one of the live list's rows or chips (not parked on the panel, not outside). */
    private fun hasLiveFocus(): Boolean {
        val f = panel.findFocus() ?: return false
        return f !== panel && TvPanelKit.inside(f, panel)
    }

    private fun closeLive() {
        liveBack?.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        val had = panel.findFocus() != null
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        panel.isFocusable = false
        // Focus goes home before the panel slides away (a focused view that hides drops focus anywhere).
        if (had && !(o != null && o.isShown && o.requestFocus())) panel.findFocus()?.clearFocus()
        TvPanelKit.slideOut(panel, toStart = false, stillWanted = { !closing }) { closing = false }
        val s = live
        live = null
        s?.onClose?.invoke()
        onClosed()
    }

    /** From live to a menu in the same panel (a menu opened over it). */
    private fun leaveLive() {
        liveMode = false
        liveBack?.disarm()
        val s = live
        live = null
        s?.onClose?.invoke()
        panel.isFocusable = false
        panel.translationX = 0f
        scroll.isVisible = true
        liveRv.isVisible = false
        status.isVisible = false
        title.textSize = 17f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(Color.WHITE)
        liveAdapter.clear()
    }

    private fun buildLiveChips(filters: List<CharSequence>, selected: Int, onFilter: ((Int) -> Unit)?) {
        liveOnFilter = onFilter
        liveFilter = selected.coerceIn(0, (filters.size - 1).coerceAtLeast(0))
        val focusedChip = (0 until chipRow.childCount).indexOfFirst { chipRow.getChildAt(it).isFocused }
        chipRow.removeAllViews()
        liveChips.clear()
        chips.isVisible = filters.size > 1
        if (filters.size <= 1) return
        filters.forEachIndexed { i, label ->
            val bg = GradientDrawable().apply { cornerRadius = dp(18).toFloat() }
            liveChips += bg
            chipRow.addView(TextView(ctx).apply {
                text = label
                textSize = 15f
                setTextColor(TvColors.TEXT)
                includeFontPadding = false
                setPadding(dp(16), dp(9), dp(16), dp(9))
                background = bg
                setOnClickListener {
                    liveFilter = i
                    paintLiveChips()
                    liveOnFilter?.invoke(i)
                }
                com.fahadali.lumora.tv.RemoteFocus.button(this, scale = 1.06f)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        }
        paintLiveChips()
        // Rebuilt under the remote: focus stays on the chip at the same place.
        if (focusedChip >= 0) chipRow.getChildAt(focusedChip.coerceAtMost(chipRow.childCount - 1))?.requestFocus()
    }

    /** The chosen chip in the accent, the others a light chip; their drawables change, not swap (focus restores them). */
    private fun paintLiveChips() {
        liveChips.forEachIndexed { i, bg -> bg.setColor(if (i == liveFilter) CHIP_CHOSEN else TvColors.CHIP) }
        for (i in 0 until chipRow.childCount) (chipRow.getChildAt(i) as? TextView)?.typeface = if (i == liveFilter) TV_BOLD else Typeface.DEFAULT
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
            // Nothing left to stand on (a filter with nothing): focus goes back to the chips or the panel.
            if (focusedKey != null) panel.post { if (liveMode && !closing && !hasLiveFocus()) focusChipOrPanel() }
            return
        }
        // The first real rows (not only "X didn't answer" notes): a note that came first took the
        // focus, and the list then kept it on top with every source below it.
        if (list.firstRows && next.any { !it.note }) {
            list.firstRows = false
            PerfLog.log("tv live list: first ${next.size} rows +${PerfLog.now() - list.opened}ms")
            if (!hasLiveFocus() || panel.findFocus()?.let { f -> TvPanelKit.inside(f, liveRv) } == true) {
                val at = next.indexOfFirst { it.tag != null && !it.note }.takeIf { it >= 0 }
                    ?: next.indexOfFirst { !it.note }.coerceAtLeast(0)
                (liveRv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, dp(56))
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
        if (chips.isVisible) chipRow.getChildAt(liveFilter)?.requestFocus() else panel.requestFocus()
    }

    private var lastLiveKey: String? = null

    private fun focusLiveRows() {
        val n = liveAdapter.itemCount
        if (n == 0) return
        val at = liveAdapter.rows.indexOfFirst { it.key == lastLiveKey }.takeIf { it >= 0 } ?: 0
        TvPanelKit.focusAt(liveRv, at)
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
                        chips.isVisible -> chipRow.getChildAt(liveFilter)?.requestFocus()
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (pos != RecyclerView.NO_POSITION && pos < liveAdapter.itemCount - 1) TvPanelKit.focusAt(liveRv, pos + 1)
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
            // Parked on the panel (no rows yet) or lost: onto the rows when there are some.
            else -> when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> focusLiveRows()
                KeyEvent.KEYCODE_DPAD_UP -> if (chips.isVisible) chipRow.getChildAt(liveFilter)?.requestFocus() else focusLiveRows()
                else -> if (f == null) panel.requestFocus()
            }
        }
        return true
    }

    private class LiveHolder(
        val root: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        val tag: TextView,
        val rest: GradientDrawable,
        val lit: InsetDrawable,
    ) : RecyclerView.ViewHolder(root) {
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
                override fun areContentsTheSame(o: Int, n: Int): Boolean {
                    val a = old[o]; val b = next[n]
                    return a.note == b.note && a.label.toString() == b.label.toString() && a.tag?.toString() == b.tag?.toString()
                }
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
            val icon = ImageView(ctx).apply { setImageResource(R.drawable.tv_ic_refresh) }
            val label = TextView(ctx).apply {
                textSize = 17f
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.1f)
                includeFontPadding = false
            }
            val tag = TextView(ctx).apply {
                textSize = 14f
                typeface = TV_BOLD
                setTextColor(TvColors.TEXT)
                includeFontPadding = false
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(accent) }
            }
            val rest = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(TvColors.SURFACE_HI) }
            val lit = InsetDrawable(GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(TvColors.TEXT) }, 0)
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(18), dp(12), dp(16), dp(12))
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                addView(tag, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
                isFocusable = true
                isClickable = true
                defaultFocusHighlightEnabled = false
            }
            val h = LiveHolder(root, icon, label, tag, rest, lit)
            root.setOnFocusChangeListener { _, has ->
                paint(h, has)
                // State only: focus is never moved from here.
                if (has) lastLiveKey = h.row?.key
            }
            root.setOnClickListener {
                val row = h.row ?: return@setOnClickListener
                val s = live ?: return@setOnClickListener
                if (row.note) {
                    s.onPick(row.key)
                } else {
                    close()
                    s.onPick(row.key)
                }
            }
            return h
        }

        override fun onBindViewHolder(holder: LiveHolder, position: Int) {
            val row = rows[position]
            holder.row = row
            holder.icon.isVisible = row.note
            holder.tag.text = row.tag
            holder.tag.isVisible = !row.tag.isNullOrBlank()
            holder.root.contentDescription = listOfNotNull(row.label, row.tag).joinToString(", ")
            paint(holder, holder.root.isFocused)
        }
    }

    /** Focused: white with dark text (the caller's colour spans dropped); at rest: a card, notes in TEXT2. */
    private fun paint(h: LiveHolder, focused: Boolean) {
        val row = h.row ?: return
        TvPanelKit.setBackgroundKeepPadding(h.root, when {
            focused -> h.lit
            row.note -> null
            else -> h.rest
        })
        h.label.text = if (focused) TvPanelKit.withoutColours(row.label) else row.label
        h.label.setTextColor(if (focused) TvPanelKit.DARK else if (row.note) TvColors.TEXT2 else TvColors.TEXT)
        h.icon.imageTintList = ColorStateList.valueOf(if (focused) TvPanelKit.DARK else TvColors.TEXT2)
    }

    private companion object {
        /** The card's dark background, a touch translucent over the video. */
        const val PANEL = 0xF5252525.toInt()
        /** The current choice: the TV's one accent (white), no One UI blue. */
        val ACCENT: Int get() = TvColors.ACCENT
        /** A chosen chip at rest: a light chip under white text (focus turns it white). */
        const val CHIP_CHOSEN = 0x59FFFFFF
        /** The live list's width (at most 62% of the screen). */
        const val LIVE_W_DP = 600
        val LIVE_PAYLOAD = Any()
    }
}
