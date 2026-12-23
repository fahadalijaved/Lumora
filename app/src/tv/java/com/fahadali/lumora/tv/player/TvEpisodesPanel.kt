package com.fahadali.lumora.tv.player

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvAlignedLayoutManager
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvHaloRow
import com.fahadali.lumora.tv.TvHaloList
import com.fahadali.lumora.tv.TvHalo
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.accentColor

/**
 * The in-player Episodes panel (R3-09, T43; Netflix / NuvioTV): a drawer on the right over the
 * video, which keeps playing.
 *
 * LOOK: a sheet in the title's colour, [PANEL_W_DP] dp wide, floating [EDGE_DP] off the edges like the
 * player's other panels (2026-12-23), rows that fill with the light and glow, no scrim, no shadow; it slides in from the end edge by translation (220 ms) and out the same way. At the top
 * "Episodes" in 22sp, then one pill per season that has episodes (Specials last; the season's
 * name instead of pills when there is only one). Rows: a 160 x 90 still (8dp corners; "E3" on
 * [TvColors.SURFACE_HI] when there is none), "E3 · Title" in 16sp, a line in 14sp TEXT2 (the air
 * date; "Upcoming · Fri 14 Nov" in the accent; "23 min left" when started), a 3dp progress line
 * along the still's foot, a tick when watched, and a small accent "Playing" tag (a view of its own:
 * the focused row is white, never the playing one's background). Focused row: white, dark text.
 *
 * FOCUS: it lands on the playing episode; Up from the first row goes to the season pills, Down from
 * a pill back to the list; Left / Right on the pills change the season (the list changes after the
 * key, never from a focus callback); held Up / Down is paced; nothing leaves the panel (trapped,
 * and arrows that would leave it are eaten). OK on an episode closes the panel and calls onPick;
 * on the playing one it only closes; on an upcoming one it says "Not out yet". Back closes it
 * ([close]): focus goes back to what had it when it opened, then onClose.
 *
 * LIST: never focusable itself; rows keyed by url (stable ids); [update] rebinds in place (a diff
 * with payloads: the focused row keeps focus); stills are disposed on every rebind and recycle,
 * and the rows are let go when the panel closes.
 *
 * BACK reaches it through the activity's OnBackPressedDispatcher (it adds its own callback while
 * open, newest first): the player must not eat KEYCODE_BACK in onKeyDown while [isOpen].
 *
 * Its view goes into [host] when constructed (on top of what is there). Safe in any order: open
 * before layout, open while open (new rows and callbacks), close twice, update while closed.
 */
class TvEpisodesPanel(private val activity: ComponentActivity, private val host: FrameLayout) {

    /**
     * One episode. [progress]: how far it was watched (0..1, null: never started); [airDay]: the
     * air date as it should read ("Fri 14 Nov"); [leftMs]: time left of a started one ("23 min left").
     */
    data class Row(
        val url: String,
        val season: Int,
        val number: Int,
        val title: String,
        val still: String?,
        val watched: Boolean,
        val progress: Float?,
        val upcoming: Boolean,
        val airDay: String?,
        val leftMs: Long? = null,
    )

    private val ctx = host.context
    private var open = false
    private var all: List<Row> = emptyList()
    private var seasons: List<Int> = emptyList()
    private var season = Int.MIN_VALUE
    private var playingUrl = ""
    private var onPick: ((String) -> Unit)? = null
    private var onClose: (() -> Unit)? = null
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null
    private val pace = TvParts.Pace()
    private val back = TvParts.BackKey(activity) { close() }

    val isOpen: Boolean get() = open

    private val header = ctx.tvText(22f, TvColors.TEXT, bold = true).apply { text = ctx.getString(R.string.tv_r3pp_episodes); typeface = com.fahadali.lumora.tv.TV_TITLE }
    /** One season only: its name instead of a single pill. */
    private val seasonName = ctx.tvText(16f, TvColors.TEXT2)
    private val pillRow = TvHaloRow(ctx).apply {
        // The glow's room: the row above and the list below give theirs up for it.
        setPadding(ctx.dp(PAD_DP), ctx.dp(16), ctx.dp(PAD_DP), ctx.dp(16))
    }
    private val pills = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        addView(pillRow)
    }

    private val adapter = Adapter()
    private val list = TvHaloList(ctx).apply {
        layoutManager = TvAlignedLayoutManager(ctx, RecyclerView.VERTICAL)
        adapter = this@TvEpisodesPanel.adapter
        itemAnimator = null
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalFadingEdgeEnabled = false
        isVerticalScrollBarEnabled = false
        // A list never takes focus itself (focus parked on a bare list and stayed there).
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        clipToPadding = false
        setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(28))
    }

    private val panel = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = com.fahadali.lumora.tv.TvLit(TvLight::sheet).apply { cornerRadius = ctx.dp(RADIUS_DP).toFloat() }
        // The list runs off its foot: its round corners are the list's too.
        clipToOutline = true
        isClickable = true
        visibility = View.GONE
        setPadding(0, ctx.dp(22), 0, 0)
        addView(header, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(PAD_DP); marginEnd = ctx.dp(PAD_DP) })
        addView(seasonName, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(PAD_DP); topMargin = ctx.dp(6) })
        addView(pills, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(2) })
        addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    init {
        host.addView(panel, FrameLayout.LayoutParams(ctx.dp(PANEL_W_DP), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END).apply { setMargins(0, ctx.dp(EDGE_DP), ctx.dp(EDGE_DP), ctx.dp(EDGE_DP)) })
    }

    /**
     * Opens on [rows] (every season's episodes, in any order), focused on [playingUrl]'s row. OK on
     * an episode -> [onPick] with its url (the panel has closed by then); Back -> [onClose]. No rows:
     * nothing opens.
     */
    fun open(rows: List<Row>, playingUrl: String, onPick: (String) -> Unit, onClose: () -> Unit) {
        val t = PerfLog.now()
        // One row per url (they are the rows' stable ids).
        val episodes = rows.distinctBy { it.url }
        if (episodes.isEmpty()) return
        this.onPick = onPick
        this.onClose = onClose
        this.playingUrl = playingUrl
        all = episodes
        val playing = episodes.firstOrNull { it.url == playingUrl }
        setSeasons(TvPlayerRules.seasonOrder(episodes.map { it.season }))
        season = playing?.season ?: seasons.first()
        restylePills()
        adapter.submit(rowsOf(season))
        if (!open) {
            open = true
            opener = host.findFocus()?.takeIf { !TvParts.inside(it, panel) }
            releaseTrap?.invoke()
            releaseTrap = RemoteFocus.trap(host, panel)
            back.arm()
            val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
            val w = minOf(ctx.dp(PANEL_W_DP), (screen * 0.62f).toInt())
            val lp = panel.layoutParams as FrameLayout.LayoutParams
            if (lp.width != w) {
                lp.width = w
                panel.layoutParams = lp
            }
            panel.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            TvPanelKit.slideIn(panel, fromStart = false, fallbackWidth = w)
        }
        val at = adapter.indexOf(playingUrl).coerceAtLeast(0)
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, 0)
        focusRow(at)
        PerfLog.log("tv episodes panel: ${episodes.size} episodes in ${seasons.size} seasons, +${PerfLog.now() - t}ms")
    }

    /** New rows (ticks, progress, a season that came in) while open: rebound in place. Ignored while closed. */
    fun update(rows: List<Row>) {
        val episodes = rows.distinctBy { it.url }
        if (!open || episodes.isEmpty()) return
        val hadFocus = panel.findFocus()
        val pillFocused = hadFocus != null && TvParts.inside(hadFocus, pillRow)
        all = episodes
        val order = TvPlayerRules.seasonOrder(episodes.map { it.season })
        if (order != seasons) setSeasons(order)
        if (season !in seasons) season = episodes.firstOrNull { it.url == playingUrl }?.season ?: seasons.first()
        restylePills()
        adapter.submit(rowsOf(season))
        // The focused row went (or the pills were rebuilt): focus stays in the panel.
        if (panel.findFocus() == null) list.post {
            if (!open || panel.findFocus() != null) return@post
            if (pillFocused) focusPill() else focusRow(adapter.indexOf(playingUrl).coerceAtLeast(0))
        }
    }

    /** The playing episode changed while the panel is open (autoplay rolled on): its tag moves. */
    fun setPlaying(url: String) {
        if (url == playingUrl) return
        val old = playingUrl
        playingUrl = url
        adapter.changed(old)
        adapter.changed(url)
    }

    /** Back. Focus goes back to where it was, then onClose. Safe when closed. */
    fun close() {
        if (!open) return
        open = false
        back.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        // Out of reach first (it is still on screen while it slides away), then focus goes back to
        // where it was, or anywhere but here (a cleared focus is handed to the first focusable).
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (o != null && o.isShown) o.requestFocus() else panel.findFocus()?.clearFocus()
        TvPanelKit.slideOut(panel, toStart = false, stillWanted = { open }) {
            // Closed: the rows (and their stills) are let go.
            if (!open) adapter.submit(emptyList())
        }
        onClose?.invoke()
    }

    // ── Seasons ──

    private fun setSeasons(order: List<Int>) {
        seasons = order
        pillRow.removeAllViews()
        val many = order.size > 1
        pills.isVisible = many
        seasonName.isVisible = !many
        seasonName.text = order.firstOrNull()?.let(::seasonLabel).orEmpty()
        if (!many) return
        order.forEachIndexed { i, n ->
            pillRow.addView(pill(n, i), LinearLayout.LayoutParams(-2, ctx.dp(40)).apply { if (i > 0) marginStart = ctx.dp(10) })
        }
    }

    private fun seasonLabel(n: Int): String =
        if (n <= 0) ctx.getString(R.string.tv_r3pp_specials) else ctx.getString(R.string.tv_r3pp_season, n)

    private fun pill(n: Int, i: Int): TextView = TextView(ctx).apply {
        text = seasonLabel(n)
        textSize = 15f
        typeface = TV_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
        isFocusable = true
        tag = n
        background = GradientDrawable().apply { cornerRadius = ctx.dp(20).toFloat() }
        TvHalo.attach(this, ctx.dp(20).toFloat(), ctx.dp(20).toFloat())
        setOnFocusChangeListener { v, has ->
            style(v as TextView, has)
            TvFocus.glow(v, has)
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f)
                .setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
        }
        setOnClickListener { pickSeason(i, focus = false) }
        setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!pace.tooSoon(e)) pickSeason(i + if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, focus = true)
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    focusRow(adapter.indexOf(playingUrl).coerceAtLeast(0))
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> true
                else -> false
            }
        }
        style(this, false)
    }

    /** Selected: marked in the light; focused: filled with it; others: a card. */
    private fun style(pill: TextView, focused: Boolean) {
        val selected = pill.tag == season
        (pill.background as? GradientDrawable)?.setColor(when {
            focused -> TvColors.FOCUS_FILL
            selected -> marked()
            else -> TvLight.card
        })
        pill.setTextColor(when {
            focused -> TvColors.ON_FOCUS
            selected -> TvColors.TEXT
            else -> TvColors.TEXT2
        })
    }

    private fun marked() = androidx.core.graphics.ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.26f)

    private fun restylePills() {
        for (i in 0 until pillRow.childCount) (pillRow.getChildAt(i) as? TextView)?.let { style(it, it.isFocused) }
    }

    /** Left / Right on the pills: the next season's pill takes focus, and its episodes come after the key. */
    private fun pickSeason(i: Int, focus: Boolean) {
        val n = seasons.getOrNull(i) ?: return
        if (focus) pillRow.getChildAt(i)?.requestFocus()
        if (n == season) return
        season = n
        restylePills()
        list.post {
            if (!open || season != n) return@post
            adapter.submit(rowsOf(n))
            val at = adapter.indexOf(playingUrl).coerceAtLeast(0)
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, 0)
        }
    }

    private fun focusPill() {
        val i = seasons.indexOf(season).coerceAtLeast(0)
        pillRow.getChildAt(i)?.requestFocus()
    }

    /** Focus on row [at] once it is laid out (a few frames at most). */
    private fun focusRow(at: Int, tries: Int = 4) {
        if (!open) return
        val lm = list.layoutManager as LinearLayoutManager
        val v = lm.findViewByPosition(at)
        if (v != null && v.isFocusable) {
            v.requestFocus()
            return
        }
        if (tries == 0) {
            list.getChildAt(0)?.requestFocus()
            return
        }
        if (v == null) lm.scrollToPositionWithOffset(at, 0)
        list.post { focusRow(at, tries - 1) }
    }

    private fun rowsOf(n: Int): List<Row> = all.filter { it.season == n }.sortedBy { it.number }

    private fun picked(row: Row) {
        when {
            row.upcoming -> Hud.show(activity, row.airDay?.let { ctx.getString(R.string.tv_r3pp_not_out_yet_on, it) }
                ?: ctx.getString(R.string.tv_r3pp_not_out_yet))
            row.url == playingUrl -> close()
            else -> {
                val pick = onPick
                close()
                pick?.invoke(row.url)
            }
        }
    }

    // ── Rows ──

    private inner class Holder(
        root: LinearLayout,
        val still: ImageView,
        val standIn: TextView,
        val track: View,
        val fill: View,
        val title: TextView,
        val tag: TextView,
        val line: TextView,
        val tick: ImageView,
    ) : RecyclerView.ViewHolder(root) {
        var row: Row? = null
        val lit = com.fahadali.lumora.tv.TvLit(TvColors::FOCUS_FILL).apply { cornerRadius = root.dp(ROW_RADIUS_DP).toFloat() }
        /** The one playing, marked in the light as what is on is in the other panels. */
        val mark = com.fahadali.lumora.tv.TvLit(::marked).apply { cornerRadius = root.dp(ROW_RADIUS_DP).toFloat() }

        /** Rest or focused colours for what is bound now (the focused row is white with dark ink). */
        fun look(focused: Boolean) {
            val r = row
            TvPanelKit.setBackgroundKeepPadding(itemView, if (focused) lit else if (r?.url == playingUrl) mark else null)
            fill.setBackgroundColor(TvLight.accent)
            title.setTextColor(if (focused) TvColors.ON_FOCUS else if (r?.upcoming == true) TvColors.TEXT2 else TvColors.TEXT)
            line.setTextColor(if (focused) TvColors.ON_FOCUS else if (r?.upcoming == true) TvLight.accent else TvColors.TEXT2)
            tick.imageTintList = ColorStateList.valueOf(if (focused) TvColors.ON_FOCUS else TvColors.TEXT2)
            // The light on the light vanished (it pushed the time line right, unseen): the tag flips with the row.
            (tag.background as? GradientDrawable)?.setColor(if (focused) TvColors.ON_FOCUS else TvLight.accent)
            tag.setTextColor(if (focused) TvColors.FOCUS_FILL else TvLight.onAccent)
        }
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        private var rows: List<Row> = emptyList()
        private val ids = HashMap<String, Long>()

        init {
            setHasStableIds(true)
        }

        fun indexOf(url: String): Int = rows.indexOfFirst { it.url == url }

        fun changed(url: String) {
            val i = indexOf(url)
            if (i >= 0) notifyItemChanged(i, PAYLOAD)
        }

        /** New rows: a diff by url, changes as payloads (in place; a focused row keeps focus). */
        fun submit(next: List<Row>) {
            val before = rows
            rows = next
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = before.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(o: Int, n: Int) = before[o].url == next[n].url
                override fun areContentsTheSame(o: Int, n: Int) = before[o] == next[n]
                override fun getChangePayload(o: Int, n: Int): Any = PAYLOAD
            }, false).dispatchUpdatesTo(this)
        }

        override fun getItemCount() = rows.size

        override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].url) { ids.size.toLong() }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val still = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val standIn = ctx.tvText(22f, TvColors.TEXT2, bold = true).apply { gravity = Gravity.CENTER }
            val track = View(ctx).apply { setBackgroundColor(0x4DFFFFFF) }
            val fill = View(ctx)
            val frame = FrameLayout(ctx).apply {
                background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(12).toFloat() }
                clipToOutline = true
                addView(standIn, FrameLayout.LayoutParams(-1, -1))
                addView(still, FrameLayout.LayoutParams(-1, -1))
                addView(track, FrameLayout.LayoutParams(-1, ctx.dp(3), Gravity.BOTTOM))
                addView(fill, FrameLayout.LayoutParams(0, ctx.dp(3), Gravity.BOTTOM or Gravity.START))
            }
            val title = ctx.tvText(16f, TvColors.TEXT, bold = true, lines = 2)
            val tag = ctx.tvText(13f, TvColors.ON_FOCUS, bold = true).apply {
                text = ctx.getString(R.string.tv_r3pp_playing)
                setPadding(ctx.dp(8), ctx.dp(4), ctx.dp(8), ctx.dp(4))
                background = GradientDrawable().apply { cornerRadius = ctx.dp(6).toFloat(); setColor(TvColors.TEXT) }
            }
            val line = ctx.tvText(14f, TvColors.TEXT2)
            val tick = ImageView(ctx).apply {
                setImageResource(R.drawable.tv_ic_check)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val meta = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(tag, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8) })
                addView(line, LinearLayout.LayoutParams(0, -2, 1f))
            }
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(title, LinearLayout.LayoutParams(-1, -2))
                addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(6) })
            }
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(16), ctx.dp(10))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ctx.dp(4) }
                TvHalo.attach(this, ctx.dp(ROW_RADIUS_DP).toFloat(), ctx.dp(22).toFloat())
                isFocusable = true
                isClickable = true
                addView(frame, LinearLayout.LayoutParams(ctx.dp(STILL_W_DP), ctx.dp(STILL_H_DP)))
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(16) })
                addView(tick, LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(12) })
            }
            val h = Holder(root, still, standIn, track, fill, title, tag, line, tick)
            root.setOnFocusChangeListener { _, has ->
                h.look(has)
                TvFocus.glow(root, has)
            }
            root.setOnClickListener { h.row?.let(::picked) }
            root.setOnKeyListener { _, code, e -> rowKey(h, code, e) }
            return h
        }

        override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) = bind(holder, rows[position])

        override fun onBindViewHolder(holder: Holder, position: Int) = bind(holder, rows[position])

        override fun onViewRecycled(holder: Holder) {
            holder.still.dispose()
            holder.still.setImageDrawable(null)
            holder.row = null
        }

        private fun bind(h: Holder, row: Row) {
            val same = h.row?.url == row.url && h.row?.still == row.still
            h.row = row
            val code = ctx.getString(R.string.tv_r3pp_episode_e, row.number)
            h.standIn.text = code
            h.title.text = if (row.title.isBlank()) code else ctx.getString(R.string.tv_r3pp_episode_row, row.number, row.title)
            h.tag.isVisible = row.url == playingUrl
            val line = lineFor(row)
            h.line.text = line
            h.line.isVisible = !line.isNullOrBlank()
            val p = row.progress
            val started = p != null && p > 0f && p < 1f && !row.watched
            h.track.isVisible = started
            h.fill.isVisible = started
            if (started) {
                val lp = h.fill.layoutParams
                lp.width = (ctx.dp(STILL_W_DP) * p).toInt().coerceAtLeast(ctx.dp(4))
                h.fill.layoutParams = lp
            }
            h.tick.isVisible = row.watched
            h.itemView.contentDescription = listOfNotNull(
                h.title.text, line, if (h.tag.isVisible) h.tag.text else null,
                if (row.watched) ctx.getString(R.string.tv_r3pp_watched) else null,
            ).joinToString(", ")
            h.look(h.itemView.isFocused)
            // The same picture again (a tick or progress came in): left as it is, no reload flash.
            if (same && h.still.drawable != null) return
            // A still on its way for this holder's last episode must not land on this one.
            h.still.dispose()
            h.still.setImageDrawable(null)
            h.standIn.isVisible = true
            val url = row.still
            if (!url.isNullOrBlank()) h.still.load(url) {
                size(STILL_W_PX, STILL_H_PX)
                scale(Scale.FILL)
                precision(Precision.INEXACT)
                crossfade(false)
                listener(
                    onSuccess = { _, _ -> if (h.row?.url == row.url) h.standIn.isVisible = false },
                    onError = { _, _ -> h.still.setImageDrawable(null) },
                )
            }
        }
    }

    /** "Upcoming · Fri 14 Nov", "23 min left", or the air date. */
    private fun lineFor(row: Row): String? {
        if (row.upcoming) return row.airDay?.let { ctx.getString(R.string.tv_r3pp_upcoming_on, it) }
            ?: ctx.getString(R.string.tv_r3pp_upcoming)
        val p = row.progress
        val left = row.leftMs
        if (!row.watched && p != null && p > 0f && p < 1f && left != null && left > 0) {
            val m = TvPlayerRules.minutesLeft(left)
            return if (m >= 60) ctx.getString(R.string.tv_r3pp_h_min_left, m / 60, m % 60)
            else ctx.getString(R.string.tv_r3pp_min_left, m)
        }
        return row.airDay
    }

    /** A row's keys: Up from the first row to the pills, held Up / Down paced, nothing out sideways. */
    private fun rowKey(h: Holder, code: Int, e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return false
        val at = h.bindingAdapterPosition
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> when {
                pace.tooSoon(e) -> true
                at == 0 -> {
                    if (pills.isVisible) focusPill()
                    true
                }
                else -> false
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> pace.tooSoon(e) || at == adapter.itemCount - 1
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
    }

    private companion object {
        const val PANEL_W_DP = 560
        const val PAD_DP = 28
        const val EDGE_DP = 16
        const val RADIUS_DP = 32
        const val ROW_RADIUS_DP = 22
        const val STILL_W_DP = 160
        const val STILL_H_DP = 90
        const val STILL_W_PX = 320
        const val STILL_H_PX = 180
        val PAYLOAD = Any()
    }
}
