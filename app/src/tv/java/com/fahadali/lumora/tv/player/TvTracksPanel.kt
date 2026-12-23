package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.accent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.SubtitleItem
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvPill
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.accentColor
import java.util.Locale

/**
 * The TV player's one "Audio & subtitles" panel (R3-10, T45; Netflix TV's merged overlay). R3-11
 * opens it from the Audio & subtitles pill and the remote's MENU key; the video keeps playing.
 *
 * LOOK: an OPAQUE [TvColors.SURFACE] panel on the right, [PANEL_W_DP] dp wide (at most 82% of the
 * screen), full height, rounded on its inner side, no scrim, no shadow, no fading edges. It slides
 * in from the end edge by translation (220 ms, Motion.DECELERATE) and out the same way. "Audio &
 * subtitles" in 22sp, then two columns, AUDIO | SUBTITLES, each a list of 16sp rows (a 14sp TEXT2
 * detail line when there is one) with a tick on the current track; the focused row is white with
 * dark text. Subtitles: Off, the stream's and the attached tracks, then "From your addons": one row
 * per language ("English · 12", your subtitle language first, the addons in its detail line) that
 * opens in place on OK (its files indented under it), then "Subtitle style". With [setSync] given a
 * value, a strip at the panel's foot: "Sync subtitles" with its hint, −0.25 s, the value
 * ("+1.25 s"), +0.25 s and Reset. There is no Load file / Search online (dead ends on a TV).
 *
 * FOCUS: opens on the subtitles column's ticked row. Up / Down move within a column (held: paced),
 * Left / Right between the columns (each column remembers its row; the first time, its ticked
 * one); Down from a column's last row goes to the sync strip, Up from the strip back to the column
 * it came from, Left / Right along the strip. Nothing leaves the panel: it is trapped
 * ([RemoteFocus.trap]) and every arrow is handled here, so none reaches the player behind it.
 * OK on a track applies it at once and keeps focus (the tick moves; picking the ticked one does
 * nothing); OK on a language opens or closes it, focus staying on it; OK on a file ticks it and
 * calls onPick; held OK on −0.25 s / +0.25 s repeats (1 s whole-second steps once held for a
 * second, [TvPanelRules.nudge]). Subtitle style closes the panel first, then runs onStyle (it
 * opens the style sheet). Back closes it ([close]): focus goes back to what had it when it opened,
 * then onClose().
 *
 * LISTS: never focusable themselves; rows keyed (stable ids); every change (a pick, a language
 * opened, the addons answering, [open] again) is a diff that rebinds in place, so the focused row
 * keeps focus. Safe in any order: set* before or after [open], [open] while open (rows replaced in
 * place, focus kept), [close] twice. The optional parts (addons, style, sync) are forgotten on close.
 */
class TvTracksPanel(private val activity: ComponentActivity, private val host: FrameLayout) {

    /** One choice. [key] must be unique within its list (a track id, a file's url). */
    data class Item(val key: String, val label: CharSequence, val detail: CharSequence? = null, val selected: Boolean = false)

    /**
     * One language of addon subtitles. [label] is the language's name: the panel adds the count
     * ("English · 12"). [addonGroups] builds these from the addons' answer.
     */
    data class Group(val key: String, val label: CharSequence, val items: List<Item>)

    private val ctx = host.context
    private val accent = ctx.accent()
    private var opened = false
    val isOpen: Boolean get() = opened

    private var audioItems: List<Item> = emptyList()
    private var subtitleItems: List<Item> = emptyList()
    private var addonOffered = false
    private var addons: List<Group>? = null
    private val expanded = HashSet<String>()
    private var audioChoice: String? = null
    /** The ticked subtitles row's id ([OFF], "t:<key>" or an addon file's id). */
    private var subtitleChoice = OFF
    private var onAudio: ((Item) -> Unit)? = null
    private var onSubtitle: ((Item?) -> Unit)? = null
    private var onAddon: ((Item) -> Unit)? = null
    private var onClose: (() -> Unit)? = null
    private var onStyle: (() -> Unit)? = null
    private var syncMs: Long? = null
    private var onDelay: ((Long) -> Unit)? = null
    private var onReset: (() -> Unit)? = null
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null
    private val pace = TvPanelKit.Pace()
    private val press = TvPanelRules.SyncPress()
    private val back = TvPanelKit.BackKey(activity) { close() }
    /** The column focus was last in, and each column's last focused row (by id). */
    private var lastColumn = COL_SUBS
    private val lastRow = arrayOfNulls<String>(2)

    private val title = ctx.tvText(22f, TvColors.TEXT, bold = true).apply { text = ctx.getString(R.string.tv_r3pnl_audio_subs); typeface = com.fahadali.lumora.tv.TV_TITLE }
    private val audioAdapter = RowsAdapter(COL_AUDIO)
    private val subsAdapter = RowsAdapter(COL_SUBS)
    private val audioList = TvPanelKit.list(ctx, audioAdapter)
    private val subsList = TvPanelKit.list(ctx, subsAdapter)

    private val minus = ctx.tvPill(ctx.getString(R.string.tv_r3pnl_sync_minus))
    private val plus = ctx.tvPill(ctx.getString(R.string.tv_r3pnl_sync_plus))
    private val reset = ctx.tvPill(ctx.getString(R.string.tv_r3pnl_sync_reset)).apply {
        setOnClickListener {
            if (syncMs == null) return@setOnClickListener
            syncMs = 0L
            showSync()
            onReset?.invoke()
        }
    }
    private val syncValue = ctx.tvText(20f, TvColors.TEXT, bold = true).apply {
        gravity = Gravity.CENTER
        minWidth = ctx.dp(104)
        // Tabular figures: the value doesn't jiggle as it changes.
        fontFeatureSettings = "tnum"
    }
    private val syncStrip = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(16).toFloat() }
        setPadding(ctx.dp(18), ctx.dp(12), ctx.dp(14), ctx.dp(12))
        clipChildren = false
        clipToPadding = false
        val label = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(ctx.tvText(16f, TvColors.TEXT, bold = true).apply { text = ctx.getString(R.string.subs_sync) })
            addView(ctx.tvText(14f, TvColors.TEXT2).apply { text = ctx.getString(R.string.subs_sync_hint) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(4) })
        }
        addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        addView(minus, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { marginStart = ctx.dp(10) })
        addView(syncValue, LinearLayout.LayoutParams(-2, -2))
        addView(plus, LinearLayout.LayoutParams(-2, ctx.dp(52)))
        addView(reset, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { marginStart = ctx.dp(14) })
    }

    private val columns = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        addView(column(R.string.tv_r3pnl_audio, audioList), LinearLayout.LayoutParams(0, -1, 0.42f))
        addView(column(R.string.tv_r3pnl_subtitles, subsList), LinearLayout.LayoutParams(0, -1, 0.58f).apply { marginStart = ctx.dp(18) })
    }

    private val panel = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = handleKey(event) || super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.VERTICAL
        val r = ctx.dp(24).toFloat()
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply {
            cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        // Swallows touches (they would reach the video), never a focus stop of its own.
        isClickable = true
        isFocusable = false
        visibility = View.GONE
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // The TV crops its outer edge: the far side keeps 48dp.
        setPadding(ctx.dp(30), ctx.dp(36), ctx.dp(48), ctx.dp(28))
        addView(title, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(16) })
        addView(columns, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ctx.dp(20) })
        addView(syncStrip, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(14) })
    }

    init {
        host.addView(panel, FrameLayout.LayoutParams(ctx.dp(PANEL_W_DP), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END))
    }

    private fun column(titleRes: Int, list: RecyclerView): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(ctx.tvText(15f, TvColors.TEXT2, bold = true).apply { text = ctx.getString(titleRes) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(16); bottomMargin = ctx.dp(8) })
        addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /**
     * Opens with [audio] and [subtitles] (the stream's and the attached tracks; the panel adds Off
     * itself: [onSubtitle] gets null for it). Already open: the rows are replaced in place (call it
     * again from onTracksChanged), focus stays where it is.
     */
    fun open(audio: List<Item>, subtitles: List<Item>, onAudio: (Item) -> Unit, onSubtitle: (Item?) -> Unit, onClose: () -> Unit) {
        val t = PerfLog.now()
        this.onAudio = onAudio
        this.onSubtitle = onSubtitle
        this.onClose = onClose
        audioItems = audio.distinctBy { it.key }
        subtitleItems = subtitles.distinctBy { it.key }
        audioChoice = audioItems.firstOrNull { it.selected }?.key
        val track = subtitleItems.firstOrNull { it.selected }?.let { TRACK + it.key }
        // A file just picked from the addons stays ticked while it is being attached.
        subtitleChoice = track ?: subtitleChoice.takeIf { opened && it.startsWith(ADDON) } ?: selectedAddon() ?: OFF
        audioAdapter.submit(audioRows())
        subsAdapter.submit(subtitleRows())
        if (opened) return
        opened = true
        opener = host.findFocus()?.takeIf { !TvPanelKit.inside(it, panel) }
        releaseTrap?.invoke()
        releaseTrap = RemoteFocus.trap(host, panel)
        back.arm()
        val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val w = minOf(ctx.dp(PANEL_W_DP), (screen * 0.82f).toInt())
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w) {
            lp.width = w
            panel.layoutParams = lp
        }
        panel.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        TvPanelKit.slideIn(panel, fromStart = false, fallbackWidth = w)
        lastColumn = COL_SUBS
        lastRow.fill(null)
        val at = subsAdapter.indexOf(subtitleChoice).takeIf { it >= 0 } ?: subsAdapter.firstFocusable()
        (subsList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at.coerceAtLeast(0), ctx.dp(64))
        TvPanelKit.focusAt(subsList, at)
        PerfLog.log("tv tracks panel: ${audioItems.size} audio, ${subtitleItems.size} subtitles, +${PerfLog.now() - t}ms")
    }

    /**
     * The addons' subtitles: null shows "Searching your addons…" (a plain line, no animation),
     * an empty list "None from your addons"; groups replace it in place. [onPick] gets the file
     * picked (attach it: TvSubtitleController.attach). Never called: no addon section.
     */
    fun setAddonSubtitles(groups: List<Group>?, onPick: (Item) -> Unit) {
        addonOffered = true
        addons = groups?.filter { it.items.isNotEmpty() }?.distinctBy { it.key }
        onAddon = onPick
        if (subtitleChoice == OFF && subtitleItems.none { it.selected }) selectedAddon()?.let { subtitleChoice = it }
        subsAdapter.submit(subtitleRows())
    }

    /**
     * The sync strip at the panel's foot: [delayMs] is the attached file's offset now (null hides
     * the strip: embedded tracks can't move). [onDelay] gets every new value at once (the
     * controller applies it 400 ms after the last one), [onReset] the Reset pill.
     */
    fun setSync(delayMs: Long?, onDelay: (Long) -> Unit, onReset: () -> Unit) {
        val hadFocus = panel.findFocus()?.let { TvPanelKit.inside(it, syncStrip) } == true
        syncMs = delayMs
        this.onDelay = onDelay
        this.onReset = onReset
        showSync()
        if (hadFocus && delayMs == null && opened) focusColumn(lastColumn)
    }

    /** Adds "Subtitle style" at the end of the subtitles column ([onStyle] runs after the panel closed). */
    fun setStyle(onStyle: () -> Unit) {
        this.onStyle = onStyle
        subsAdapter.submit(subtitleRows())
    }

    fun close() {
        if (!opened) return
        opened = false
        back.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        val had = panel.findFocus() != null
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // Focus goes home before the panel slides away (a focused view that hides drops focus anywhere).
        if (had && !(o != null && o.isShown && o.requestFocus())) panel.findFocus()?.clearFocus()
        TvPanelKit.slideOut(panel, toStart = false, stillWanted = { opened })
        addonOffered = false
        addons = null
        expanded.clear()
        onStyle = null
        syncMs = null
        syncStrip.isVisible = false
        val done = onClose
        onClose = null
        onAudio = null
        onSubtitle = null
        onAddon = null
        onDelay = null
        onReset = null
        done?.invoke()
    }

    // ── Rows ──

    private fun selectedAddon(): String? =
        addons?.firstNotNullOfOrNull { g -> g.items.firstOrNull { it.selected }?.let { addonId(g, it) } }

    private fun addonId(g: Group, item: Item) = ADDON + g.key + "\u0000" + item.key

    private fun audioRows(): List<Row> =
        if (audioItems.isEmpty()) listOf(Row("n:audio", NOTE, ctx.getString(R.string.tv_r3pnl_no_audio)))
        else audioItems.map { Row(TRACK + it.key, PICK, it.label, it.detail, ticked = it.key == audioChoice, item = it) }

    private fun subtitleRows(): List<Row> = buildList {
        add(Row(OFF, PICK, ctx.getString(R.string.off), ticked = subtitleChoice == OFF))
        subtitleItems.forEach { add(Row(TRACK + it.key, PICK, it.label, it.detail, ticked = subtitleChoice == TRACK + it.key, item = it)) }
        if (addonOffered) {
            add(Row("h:addons", HEADER, ctx.getString(R.string.tv_r3pnl_from_addons)))
            val groups = addons
            when {
                groups == null -> add(Row("n:addons", NOTE, ctx.getString(R.string.tv_r3pnl_searching_addons)))
                groups.isEmpty() -> add(Row("n:addons", NOTE, ctx.getString(R.string.tv_r3pnl_none_from_addons)))
                else -> groups.forEach { g ->
                    val open = g.key in expanded
                    val inside = g.items.any { subtitleChoice == addonId(g, it) }
                    add(Row(GROUP_ID + g.key, GROUP, groupLabel(g), sourcesOf(g), ticked = inside && !open, open = open, group = g.key))
                    if (open) g.items.forEach { item ->
                        val id = addonId(g, item)
                        add(Row(id, PICK, item.label, item.detail, ticked = subtitleChoice == id, indent = true, item = item, group = g.key))
                    }
                }
            }
        }
        if (onStyle != null) add(Row(STYLE, ACTION, ctx.getString(R.string.subs_style)))
    }

    private fun groupLabel(g: Group): CharSequence {
        val n = g.items.size
        return if (g.label.toString().endsWith(" $n")) g.label else ctx.getString(R.string.tv_r3pnl_group, g.label, n)
    }

    /** The addons a language's files came from ("OpenSubtitles v3 · SubDL", "+2" after two). */
    private fun sourcesOf(g: Group): CharSequence? {
        val names = g.items.mapNotNull { it.detail?.toString()?.takeIf(String::isNotBlank) }.distinct()
        if (names.isEmpty()) return null
        return if (names.size <= 2) names.joinToString(" · ") else names.take(2).joinToString(" · ") + " · +${names.size - 2}"
    }

    private fun onRow(column: Int, row: Row) {
        when (row.type) {
            PICK -> {
                if (row.ticked) return
                if (column == COL_AUDIO) {
                    val item = row.item ?: return
                    audioChoice = item.key
                    audioAdapter.submit(audioRows())
                    onAudio?.invoke(item)
                    return
                }
                subtitleChoice = row.id
                subsAdapter.submit(subtitleRows())
                when {
                    row.id == OFF -> onSubtitle?.invoke(null)
                    row.group != null -> row.item?.let { onAddon?.invoke(it) }
                    else -> onSubtitle?.invoke(row.item)
                }
            }
            GROUP -> {
                val key = row.group ?: return
                if (!expanded.remove(key)) expanded += key
                subsAdapter.submit(subtitleRows())
            }
            ACTION -> if (row.id == STYLE) {
                val style = onStyle
                close()
                style?.invoke()
            }
        }
    }

    private fun showSync() {
        val v = syncMs
        syncStrip.isVisible = v != null
        if (v != null) syncValue.text = TvPanelRules.delayLabel(v)
    }

    private fun nudge(direction: Int, heldMs: Long) {
        val v = syncMs ?: return
        val next = TvPanelRules.nudge(v, direction, heldMs)
        if (next == v) return
        syncMs = next
        showSync()
        onDelay?.invoke(next)
    }

    // ── Keys ──

    private fun handleKey(e: KeyEvent): Boolean {
        if (!opened) return false
        val code = e.keyCode
        val f = panel.findFocus()
        // −0.25 s / +0.25 s: OK nudges, held OK repeats (whole seconds after a second).
        if (TvPanelKit.isOk(code) && (f === minus || f === plus)) {
            if (e.action == KeyEvent.ACTION_DOWN) {
                press.accept(e.downTime, e.eventTime, e.repeatCount)?.let { held -> nudge(if (f === plus) 1 else -1, held) }
            }
            return true
        }
        if (!TvPanelKit.isArrow(code)) return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (pace.tooSoon(e)) return true
        move(code, f)
        return true
    }

    private fun move(code: Int, f: View?) {
        val zone = when {
            f == null -> -1
            TvPanelKit.inside(f, audioList) -> COL_AUDIO
            TvPanelKit.inside(f, subsList) -> COL_SUBS
            TvPanelKit.inside(f, syncStrip) -> SYNC
            else -> -1
        }
        when (zone) {
            COL_AUDIO, COL_SUBS -> {
                val list = listFor(zone)
                val a = adapterOf(zone)
                val pos = list.findContainingViewHolder(f!!)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                if (pos == RecyclerView.NO_POSITION) { focusColumn(zone); return }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> a.nextFocusable(pos, -1).takeIf { it >= 0 }?.let { TvPanelKit.focusAt(list, it) }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val next = a.nextFocusable(pos, 1)
                        if (next >= 0) TvPanelKit.focusAt(list, next)
                        else if (syncStrip.isVisible) { lastColumn = zone; minus.requestFocus() }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (zone == COL_SUBS) focusColumn(COL_AUDIO)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (zone == COL_AUDIO) focusColumn(COL_SUBS)
                }
            }
            SYNC -> {
                val pills = listOf(minus, plus, reset)
                val i = pills.indexOfFirst { TvPanelKit.inside(f, it) }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> pills.getOrNull(i - 1)?.requestFocus()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> pills.getOrNull(i + 1)?.requestFocus()
                    KeyEvent.KEYCODE_DPAD_UP -> focusColumn(lastColumn)
                }
            }
            // Focus fell off its row (rows changed under it): back onto the subtitles column.
            else -> focusColumn(COL_SUBS)
        }
    }

    private fun listFor(column: Int) = if (column == COL_AUDIO) audioList else subsList
    private fun adapterOf(column: Int) = if (column == COL_AUDIO) audioAdapter else subsAdapter

    /** The column's last focused row, else its ticked one, else its first; a column with none stays put. */
    private fun focusColumn(column: Int) {
        val a = adapterOf(column)
        val at = a.indexOf(lastRow[column]).takeIf { it >= 0 && a.focusableAt(it) }
            ?: a.tickedIndex().takeIf { it >= 0 }
            ?: a.firstFocusable()
        if (at < 0) return
        TvPanelKit.focusAt(listFor(column), at)
    }

    // ── Adapter ──

    private data class Row(
        val id: String,
        val type: Int,
        val label: CharSequence,
        val detail: CharSequence? = null,
        val ticked: Boolean = false,
        val indent: Boolean = false,
        val open: Boolean = false,
        val item: Item? = null,
        val group: String? = null,
    ) {
        val focusable: Boolean get() = type == PICK || type == GROUP || type == ACTION
        fun sameContent(o: Row) = type == o.type && ticked == o.ticked && open == o.open && indent == o.indent &&
            label.toString() == o.label.toString() && detail?.toString() == o.detail?.toString()
    }

    private inner class Holder(
        val root: LinearLayout,
        val label: TextView,
        val detail: TextView,
        val tick: ImageView,
        val chevron: ImageView,
    ) : RecyclerView.ViewHolder(root) {
        var row: Row? = null
        /** Its own white highlight (a drawable shared by views loses its callback to the last one). */
        val lit = TvPanelKit.litRow(ctx, 18, ctx.dp(1))
    }

    private inner class RowsAdapter(private val column: Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Row> = emptyList()
            private set
        private val ids = HashMap<String, Long>()

        init { setHasStableIds(true) }

        fun submit(next: List<Row>) {
            val old = rows
            rows = next
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(o: Int, n: Int) = old[o].id == next[n].id
                override fun areContentsTheSame(o: Int, n: Int) = old[o].sameContent(next[n])
                override fun getChangePayload(o: Int, n: Int): Any = PAYLOAD
            }).dispatchUpdatesTo(this)
        }

        fun indexOf(id: String?): Int = if (id == null) -1 else rows.indexOfFirst { it.id == id }
        fun focusableAt(i: Int) = rows.getOrNull(i)?.focusable == true
        fun firstFocusable() = rows.indexOfFirst { it.focusable }
        fun tickedIndex() = rows.indexOfFirst { it.ticked && it.focusable }
        fun nextFocusable(from: Int, step: Int): Int {
            var i = from + step
            while (i in rows.indices) {
                if (rows[i].focusable) return i
                i += step
            }
            return -1
        }

        override fun getItemCount() = rows.size
        override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].id) { ids.size + 1L }
        override fun getItemViewType(position: Int) = rows[position].type.let { if (it == HEADER || it == NOTE) it else PICK }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == HEADER || viewType == NOTE) {
                val text = if (viewType == HEADER) ctx.tvText(14f, TvColors.TEXT2, bold = true) else ctx.tvText(15f, TvColors.TEXT3, lines = 2)
                text.setPadding(ctx.dp(16), ctx.dp(if (viewType == HEADER) 18 else 12), ctx.dp(16), ctx.dp(if (viewType == HEADER) 6 else 12))
                text.layoutParams = RecyclerView.LayoutParams(-1, -2)
                text.isFocusable = false
                return object : RecyclerView.ViewHolder(text) {}
            }
            val label = ctx.tvText(16f, TvColors.TEXT, lines = 2)
            val detail = ctx.tvText(14f, TvColors.TEXT2)
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(label)
                addView(detail, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(3) })
            }
            val tick = ImageView(ctx).apply { setImageResource(R.drawable.ic_check) }
            val chevron = ImageView(ctx)
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(56)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(2) }
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                addView(tick, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(10) })
                addView(chevron, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(6) })
                isFocusable = true
                isClickable = true
                defaultFocusHighlightEnabled = false
            }
            val h = Holder(root, label, detail, tick, chevron)
            root.setOnFocusChangeListener { _, has ->
                paint(h, has)
                // State only: focus is never moved from here.
                if (has) h.row?.let { lastColumn = column; lastRow[column] = it.id }
            }
            root.setOnClickListener { h.row?.let { onRow(column, it) } }
            return h
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            if (holder !is Holder) {
                (holder.itemView as TextView).text = row.label
                return
            }
            holder.row = row
            holder.label.text = row.label
            holder.detail.text = row.detail
            holder.detail.isVisible = !row.detail.isNullOrBlank()
            holder.tick.isVisible = row.ticked
            holder.chevron.isVisible = row.type == GROUP || row.type == ACTION
            holder.chevron.setImageResource(
                when {
                    row.type == ACTION -> R.drawable.tv_ic_open
                    row.open -> R.drawable.tv_ic_collapse
                    else -> R.drawable.tv_ic_expand
                }
            )
            val start = ctx.dp(if (row.indent) 36 else 16)
            holder.root.setPadding(start, ctx.dp(10), ctx.dp(14), ctx.dp(10))
            holder.root.contentDescription = listOfNotNull(row.label, row.detail).joinToString(", ")
            paint(holder, holder.root.isFocused)
        }
    }

    /** The row's colours for [focused] (white with dark text) or at rest; set on every change. */
    private fun paint(h: Holder, focused: Boolean) {
        val row = h.row ?: return
        TvPanelKit.setBackgroundKeepPadding(h.root, if (focused) h.lit else null)
        h.label.setTextColor(if (focused) TvPanelKit.DARK else TvColors.TEXT)
        h.label.typeface = if (row.ticked || row.type == GROUP) TV_BOLD else Typeface.DEFAULT
        h.detail.setTextColor(if (focused) TvPanelKit.DARK_2 else TvColors.TEXT2)
        h.tick.imageTintList = ColorStateList.valueOf(if (focused) TvPanelKit.DARK else accent)
        h.chevron.imageTintList = ColorStateList.valueOf(if (focused) TvPanelKit.DARK else TvColors.TEXT2)
    }

    companion object {
        const val PANEL_W_DP = 760

        private const val COL_AUDIO = 0
        private const val COL_SUBS = 1
        private const val SYNC = 2

        private const val PICK = 0
        private const val GROUP = 1
        private const val HEADER = 2
        private const val NOTE = 3
        private const val ACTION = 4

        private const val OFF = "off"
        private const val STYLE = "x:style"
        private const val TRACK = "t:"
        private const val ADDON = "a:"
        private const val GROUP_ID = "g:"
        private val PAYLOAD = Any()

        /**
         * The addons' subtitles as [setAddonSubtitles] takes them: one group per language, [want]
         * (the user's subtitle language) first, then by name ([TvPanelRules.byLanguage]); a file
         * per item, keyed by its url, "English 2" when a language has several, its addon in the
         * detail line. Duplicate urls are dropped.
         */
        fun addonGroups(context: Context, subs: List<SubtitleItem>, want: String?): List<Group> =
            TvPanelRules.byLanguage(subs.distinctBy { it.url }, want, { it.lang }, { languageName(it) }).map { g ->
                val name = if (g.language.isEmpty()) context.getString(R.string.tv_r3pnl_other_language) else languageName(g.language)
                Group(
                    key = g.language.ifEmpty { "und" },
                    label = name,
                    items = g.items.mapIndexed { i, s ->
                        Item(
                            key = s.url,
                            label = if (g.items.size > 1) context.getString(R.string.tv_r3pnl_numbered, name, i + 1) else name,
                            detail = s.source,
                        )
                    },
                )
            }

        /** "English", "Portuguese (Brazil)" (OpenSubtitles says "pob"), else the code in capitals. */
        fun languageName(code: String): String {
            val tag = when (code.lowercase(Locale.ROOT)) {
                "pob", "pb", "pt-br" -> "pt-BR"
                else -> code
            }
            return runCatching { Locale.forLanguageTag(tag).displayName }.getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals(tag, ignoreCase = true) }
                ?: code.uppercase(Locale.ROOT)
        }
    }
}
