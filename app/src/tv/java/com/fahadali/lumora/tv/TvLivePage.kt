package com.fahadali.lumora.tv

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.tv.player.TvProgressLine
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.NowPlaying
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Live TV: groups on the left, the group's channels in the middle with what is on now and how far it is, and beside them
 * what the channel in focus shows: the programme, its time left, what it is about and what comes next ([LiveNow]).
 * Moving across groups previews their channels; OK plays (zapping stays in the group).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvLivePage(private val act: TvMainActivity) : TvPage {
    private val root = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        setPaddingRelative(act.dp(TvMainActivity.CONTENT_START - 16), act.dp(34), act.dp(40), 0)
        clipChildren = false
        clipToPadding = false
    }
    override val view: View get() = root

    private data class Group(val name: String?, val label: String, val count: Int, val favorites: Boolean = false, /** Not a group: the way to the guide. */ val guide: Boolean = false) {
        /** The same group, whatever its count (removing a favourite changed it, and jumped to All channels). */
        fun sameAs(o: Group?) = o != null && o.name == name && o.favorites == favorites && o.guide == guide
        val id: Long get() = (if (guide) "\u0000guide" else if (favorites) "\u0000fav" else name ?: "\u0000all").hashCode().toLong()
    }

    private var groups: List<Group> = emptyList()
    private var selected: Group? = null
    private var channelsJob: Job? = null
    private var lastChannel: View? = null

    private val groupList = TvHaloList(act).apply {
        layoutManager = LinearLayoutManager(act)
        itemAnimator = null
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        setPaddingRelative(act.dp(16), act.dp(10), act.dp(12), act.dp(40))
        clipRows()
    }
    private val channelList = TvHaloList(act).apply {
        layoutManager = LinearLayoutManager(act)
        itemAnimator = null
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        setPadding(act.dp(16), act.dp(10), act.dp(16), act.dp(40))
        clipRows()
    }

    /** A row scrolled up ends at its list's top, under the heading (it ran through it). */
    private fun RecyclerView.clipRows() = addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ -> v.clipBounds = android.graphics.Rect(0, -act.dp(8), r - l, b - t) }

    private val groupName = act.tvText(22f, bold = true).apply { typeface = TV_TITLE }
    private val groupCount = act.tvText(14f, TvColors.TEXT3, bold = true)
    private val onNow = LiveNow(act) { act.active.value?.id }
    private val emptyNote = act.tvText(17f, TvColors.TEXT2).apply { text = act.getString(R.string.tv_no_channels); isVisible = false }
    private val now: NowPlaying = NowPlaying(act.lifecycleScope, act.app.epg, { act.active.value?.id ?: -1 }) {
        channels.notifyItemRangeChanged(0, channels.itemCount)
    }

    private val groupAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        // Stable ids: a new list keeps focus on the same group (it went back to the first one).
        init { setHasStableIds(true) }
        override fun getItemId(position: Int) = groups[position].id
        override fun getItemCount() = groups.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(act.dp(18), 0, act.dp(16), 0)
                layoutParams = RecyclerView.LayoutParams(-1, act.dp(48)).apply { bottomMargin = act.dp(6) }
                addView(act.tvText(16f, TvColors.TEXT2, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(act.tvText(13f, TvColors.TEXT3))
            }
            val h = object : RecyclerView.ViewHolder(row) {}
            TvFocus.row(row, 24f, { restOf(groups.getOrNull(h.bindingAdapterPosition)) }) { has ->
                if (has) {
                    val g = groups.getOrNull(h.bindingAdapterPosition) ?: return@row
                    if (!g.guide && !g.sameAs(selected)) {
                        wantFirst = false
                        row.removeCallbacks(pending)
                        pendingGroup = g
                        row.postDelayed(pending, 260)
                    }
                }
            }
            row.setOnClickListener {
                enterChannels()
            }
            row.setOnLongClickListener {
                val p = act.active.value
                val name = groups.getOrNull(h.bindingAdapterPosition)?.name
                if (p != null) if (name != null) TvGroups.menu(act, p, Kind.LIVE, name) { TvGroups.open(act, p) } else TvGroups.open(act, p)
                true
            }
            return h
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val g = groups[position]
            val row = holder.itemView as LinearLayout
            val label = row.getChildAt(0) as TextView
            label.text = g.label
            if (!row.isFocused) (row.background as? GradientDrawable)?.setColor(restOf(g))
            // Rebound while focused: it keeps its focused look (the colours come back on blur).
            val color = if (g.sameAs(selected)) TvColors.TEXT else TvColors.TEXT2
            label.setTag(R.id.tv_saved_color, color)
            if (!row.isFocused) label.setTextColor(color)
            (row.getChildAt(1) as TextView).apply {
                text = if (g.count > 0) g.count.toString() else ""
                if (!row.isFocused) setTextColor(TvColors.TEXT3)
                setTag(R.id.tv_saved_color, TvColors.TEXT3)
            }
        }
    }

    /** The group whose channels are shown stays marked in the light when the focus is among them. */
    private fun restOf(g: Group?): Int = if (g != null && g.sameAs(selected)) ColorUtils.setAlphaComponent(TvLight.accent, 0x52) else 0

    private var pendingGroup: Group? = null
    private val pending = Runnable { pendingGroup?.let(::select) }

    private val channels = object : PagingDataAdapter<ChannelRow, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<ChannelRow>() {
        override fun areItemsTheSame(a: ChannelRow, b: ChannelRow) = a.channel.id == b.channel.id
        override fun areContentsTheSame(a: ChannelRow, b: ChannelRow) = a == b
    }) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val logo = ImageView(act).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(act.dp(8), act.dp(6), act.dp(8), act.dp(6))
                // Its own plate, also on a lit row: an orange logo would be gone on an orange one.
                background = TvLit(TvLight::bone).apply { cornerRadius = act.dp(12).toFloat() }
                setTag(R.id.tv_no_tint, true)
            }
            val number = act.tvText(14f, TvColors.TEXT3, bold = true).apply { gravity = Gravity.END }
            val name = act.tvText(17f, TvColors.TEXT, bold = true)
            val programme = act.tvText(13f, TvColors.TEXT2)
            val line = TvProgressLine(act)
            val texts = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(name)
                addView(programme, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(4) })
                addView(line, LinearLayout.LayoutParams(act.dp(132), act.dp(3)).apply { topMargin = act.dp(7) })
            }
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(act.dp(8), 0, act.dp(18), 0)
                addView(number, LinearLayout.LayoutParams(act.dp(32), -2).apply { marginEnd = act.dp(12) })
                addView(logo, LinearLayout.LayoutParams(act.dp(84), act.dp(50)))
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = act.dp(16) })
                minimumHeight = act.dp(74)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) }
            }
            val h = object : RecyclerView.ViewHolder(row) {}
            TvFocus.row(row, 20f) { has ->
                line.inks(has)
                if (has) {
                    lastChannel = row
                    onNow.show(getItem(h.bindingAdapterPosition)?.channel)
                }
            }
            row.setOnClickListener {
                val item = getItem(h.bindingAdapterPosition)?.channel ?: return@setOnClickListener
                val g = selected
                TvNav.open(act, item, group = g?.name, favoritesOnly = g?.favorites == true)
            }
            row.setOnLongClickListener {
                getItem(h.bindingAdapterPosition)?.channel?.let { TvNav.menu(act, TvCard.Live(it)) }
                true
            }
            return h
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = holder.itemView as LinearLayout
            val item = getItem(position)?.channel
            val number = row.getChildAt(0) as TextView
            val logo = row.getChildAt(1) as ImageView
            val texts = row.getChildAt(2) as LinearLayout
            val name = texts.getChildAt(0) as TextView
            val programme = texts.getChildAt(1) as TextView
            number.text = (position + 1).toString()
            name.text = item?.name.orEmpty()
            val on = now.get(item?.tvgId)
            programme.text = on?.title.orEmpty()
            programme.isVisible = on != null
            (texts.getChildAt(2) as TvProgressLine).apply {
                isVisible = on != null
                inks(row.isFocused)
                if (on != null) fraction = LiveTimes.fraction(on.startMs, on.endMs, System.currentTimeMillis())
            }
            if (!row.isFocused) {
                name.setTextColor(TvColors.TEXT); programme.setTextColor(TvColors.TEXT2); number.setTextColor(TvColors.TEXT3)
            }
            listOf(number, name, programme).forEach { it.setTag(R.id.tv_saved_color, when (it) { name -> TvColors.TEXT; programme -> TvColors.TEXT2; else -> TvColors.TEXT3 }) }
            logo.setImageDrawable(null)
            item?.logo?.takeIf { it.isNotBlank() }?.let { logo.load(it) { crossfade(true) } }
        }
    }

    init {
        val left = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(act.tvText(30f, bold = true).apply { text = act.getString(R.string.tv_live_title); typeface = TV_TITLE; setPaddingRelative(act.dp(20), 0, 0, 0) },
                LinearLayout.LayoutParams(-1, act.dp(HEAD_DP)))
            addView(groupList, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(left, LinearLayout.LayoutParams(act.dp(226), -1))
        val right = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
        right.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(act.dp(20), 0, act.dp(20), act.dp(12))
            addView(groupName)
            addView(groupCount, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(10); bottomMargin = act.dp(2) })
        }, FrameLayout.LayoutParams(-1, act.dp(HEAD_DP)))
        right.addView(channelList, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(HEAD_DP) })
        right.addView(emptyNote, FrameLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(64); marginStart = act.dp(24) })
        root.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(onNow.view, LinearLayout.LayoutParams(act.dp(INFO_DP), -1).apply { marginStart = act.dp(8); topMargin = act.dp(10) })
        groupList.adapter = groupAdapter
        channelList.adapter = channels
        channels.addLoadStateListener { emptyNote.isVisible = channels.itemCount == 0 && it.refresh is androidx.paging.LoadState.NotLoading }
        // Among the groups: the panel says what the first channel shows, so it is never empty.
        channels.addOnPagesUpdatedListener {
            if (!wantFirst || channels.itemCount == 0) return@addOnPagesUpdatedListener
            wantFirst = false
            channelList.post { channelList.layoutManager?.findViewByPosition(0)?.requestFocus() }
        }
        channels.addOnPagesUpdatedListener { if (!channelList.hasFocus()) onNow.show(if (channels.itemCount > 0) channels.peek(0)?.channel else null) }

        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().flatMapLatest { p ->
                    combine(
                        act.app.repository.observeGroups(p.id, Kind.LIVE, act.app.settings.hideAdult).inTurn(),
                        act.app.repository.observeFavoriteCount(p.id, Kind.LIVE),
                        // The guide comes in after its channels: its row does too.
                        act.playlistsFlow.map { list -> list.firstOrNull { it.id == p.id }?.epgUpdatedAt }.distinctUntilChanged(),
                    ) { gs, fav, _ ->
                        buildList {
                            if (act.app.epg.range(p.id) != null) add(Group(null, act.getString(R.string.tv_guide), 0, guide = true))
                            if (fav > 0) add(Group(null, act.getString(R.string.tv_favourite_channels), fav, favorites = true))
                            add(Group(null, act.getString(R.string.tv_all_channels), gs.sumOf { it.count }))
                            gs.forEach { add(Group(it.name, it.name, it.count)) }
                        }
                    }
                }.collect { list ->
                    groups = list
                    @Suppress("NotifyDataSetChanged") groupAdapter.notifyDataSetChanged()
                    if (takeWanted()) return@collect
                    // The same group (a new count) stays chosen; only a gone one falls back.
                    val still = list.firstOrNull { it.sameAs(selected) }
                    if (still != null) {
                        selected = still
                        groupCount.text = if (still.count > 0) still.count.toString() else ""
                    }
                    else list.firstOrNull { !it.favorites && !it.guide }?.let(::select)
                }
            }
        }
    }

    private fun select(g: Group) {
        if (g.sameAs(selected)) return
        selected = g
        // In place (a full reset lost the focused row and focus went to group 0, which then
        // previewed itself).
        groupAdapter.notifyItemRangeChanged(0, groupAdapter.itemCount)
        groupName.text = g.label
        groupCount.text = if (g.count > 0) g.count.toString() else ""
        val p = act.active.value ?: return
        channelsJob?.cancel()
        lastChannel = null
        channelsJob = act.lifecycleScope.launch {
            act.app.repository.pageChannels(p.id, Kind.LIVE, g.name, g.favorites, "").collectLatest { channels.submitData(it) }
        }
        channelList.scrollToPosition(0)
        channelList.alpha = 0f
        channelList.translationX = act.toEnd(24)
        channelList.animate().alpha(1f).translationX(0f).setDuration(260).setInterpolator(Motion.DECELERATE).start()
    }

    /** The first channel takes the focus as soon as its group is in (its list was still another one's). */
    private var wantFirst = false

    /** A group asked for from the map: its channels, the first in focus. Its name, or [ALL]. */
    fun openGroup(name: String) {
        wanted = name
        takeWanted()
    }

    private var wanted: String? = null

    /** The group asked for, once the groups are here. */
    private fun takeWanted(): Boolean {
        val name = wanted ?: return false
        val g = groups.firstOrNull { !it.favorites && !it.guide && it.name == name.takeIf { n -> n != ALL } } ?: return false
        wanted = null
        lastChannel = null
        if (g.sameAs(selected)) {
            channelList.scrollToPosition(0)
            channelList.post { channelList.layoutManager?.findViewByPosition(0)?.requestFocus() ?: focusGroup() }
        } else {
            select(g)
            focusGroup()
            wantFirst = true
        }
        return true
    }

    /** Into the channels of the group in focus: where you were in them, else the first. */
    private fun enterChannels() {
        val row = groupList.focusedChild
        val g = row?.let { groups.getOrNull(groupList.getChildAdapterPosition(it)) }
        if (g?.guide == true) {
            val p = act.active.value ?: return
            val s = selected
            TvGuide.open(act, p, s?.name, s?.favorites == true, s?.label ?: act.getString(R.string.tv_all_channels))
            return
        }
        if (g != null && !g.sameAs(selected)) {
            row.removeCallbacks(pending)
            select(g)
            wantFirst = true
            return
        }
        if (lastChannel?.takeIf { it.isAttachedToWindow }?.requestFocus() == true) return
        channelList.getChildAt(0)?.requestFocus()
    }

    /**
     * Between the two lists by what they are, not by what is beside what: Left of a channel is ITS group (the nearest one
     * on the screen was another, and it took over the list), Right of a group its channels. Right of a channel is nothing.
     */
    override fun onArrow(arrow: TvShellKeys.Arrow): Boolean {
        val rtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val back = arrow == if (rtl) TvShellKeys.Arrow.RIGHT else TvShellKeys.Arrow.LEFT
        val on = arrow == if (rtl) TvShellKeys.Arrow.LEFT else TvShellKeys.Arrow.RIGHT
        if (arrow == TvShellKeys.Arrow.UP || arrow == TvShellKeys.Arrow.DOWN) {
            val list = listOf<RecyclerView>(channelList, groupList).firstOrNull { it.hasFocus() } ?: return false
            step(list, if (arrow == TvShellKeys.Arrow.DOWN) 1 else -1)
            return true
        }
        return when {
            channelList.hasFocus() -> {
                if (back) focusGroup()
                back || on
            }
            groupList.hasFocus() -> {
                if (on) enterChannels()
                back || on
            }
            else -> false
        }
    }

    /**
     * To the next row of [list], whatever is laid out: by what is nearest on the screen, Down from the last channel that
     * showed went over to the groups, and picked another one. The row after it is always in sight; at the end it stays put.
     */
    private fun step(list: RecyclerView, by: Int) {
        val f = list.focusedChild ?: return
        val at = list.getChildAdapterPosition(f)
        if (at == RecyclerView.NO_POSITION) return
        val to = at + by
        if (to < 0) return act.openRail()
        if (to >= (list.adapter?.itemCount ?: 0)) return
        val row = f.height + act.dp(8)
        fun land(): Boolean {
            val v = list.findViewHolderForAdapterPosition(to)?.itemView ?: return false
            if (!v.requestFocus()) return false
            val over = if (by > 0) v.bottom + row - list.height else v.top - row
            if (by > 0 && over > 0 || by < 0 && over < 0) list.smoothScrollBy(0, over)
            return true
        }
        if (land()) return
        list.scrollBy(0, by * row)
        if (land()) return
        list.scrollToPosition(to)
        list.doOnNextLayout { list.post { land() } }
    }

    override fun focusDefault(): Boolean = lastChannel?.takeIf { it.isAttachedToWindow }?.requestFocus() == true || focusGroup()

    /** The group whose channels are shown. */
    private fun focusGroup(): Boolean {
        if (groups.isEmpty()) return false
        val i = groups.indexOfFirst { it.sameAs(selected) }.coerceAtLeast(0)
        groupList.findViewHolderForAdapterPosition(i)?.itemView?.let { return it.requestFocus() }
        // Scrolled away: once it is back. Never another one meanwhile (a group in focus shows its channels).
        groupList.scrollToPosition(i)
        groupList.doOnNextLayout { groupList.post { groupList.findViewHolderForAdapterPosition(i)?.itemView?.requestFocus() } }
        return !act.overlayOpen
    }

    override fun onShown() {
        act.backdrop.show(null)
        act.light(null, null, null)
        now.clear()
    }

    /** Back from the channels goes to the groups first. */
    fun backToGroups(): Boolean {
        if (channelList.findFocus() == null) return false
        return focusGroup()
    }

    override fun onBack(): Boolean = backToGroups()

    /** OK on Live's rail item: the first group, chosen and focused. */
    override fun onReselect(): Boolean {
        val at = groups.indexOfFirst { !it.guide }.takeIf { it >= 0 } ?: return false
        val g = groups[at]
        lastChannel = null
        select(g)
        groupList.scrollToPosition(0)
        groupList.post { (groupList.findViewHolderForAdapterPosition(at)?.itemView ?: groupList.getChildAt(0))?.requestFocus() }
        return true
    }

    companion object {
        /** [openGroup]: every channel. */
        const val ALL = "\u0000all"
        private const val HEAD_DP = 56
        private const val INFO_DP = 286
    }
}

/** The line's colours on a row at rest, and on one filled with the light. */
private fun TvProgressLine.inks(lit: Boolean) {
    fillColor = if (lit) TvColors.ON_FOCUS else TvLight.accent
    trackColor = if (lit) 0x33000000 else 0x24FFFFFF
}
