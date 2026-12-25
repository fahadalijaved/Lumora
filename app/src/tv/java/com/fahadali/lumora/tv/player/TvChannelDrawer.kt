package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.accent
import com.fahadali.lumora.player.*

import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.common.accentColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * In-player channel list (TiviMate-style, the most asked-for IPTV feature): slides in from the
 * right over the video, shows every channel of the current list with what's on now, highlights
 * the one playing and switches on tap without leaving the player. Tap outside / Back closes it.
 *
 * R3-10 (T49) adds [openWithGroups]: the two-pane list (groups | channels) with now / next on
 * every row. See there for its look, focus and Back. [open] (one pane) works as before.
 */
class TvChannelDrawer(
    private val host: FrameLayout,
    private val nowPlaying: NowPlaying,
    private val onPick: (Int) -> Unit,
) {
    private val ctx = host.context
    private val d = ctx.resources.displayMetrics.density
    private var channels: List<ChannelEntity> = emptyList()
    private var selected = -1

    private val scrim = View(ctx).apply {
        setBackgroundColor(0x66000000)
        alpha = 0f
        isVisible = false
        setOnClickListener { close() }
    }

    private val list = RecyclerView(ctx).apply {
        layoutManager = LinearLayoutManager(ctx)
        adapter = Adapter()
        clipToPadding = false
        setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
    }

    private val panel = FrameLayout(ctx).apply {
        background = GradientDrawable().apply {
            setColor(0xE6141416.toInt())
            cornerRadii = floatArrayOf(24 * d, 24 * d, 0f, 0f, 0f, 0f, 24 * d, 24 * d)
        }
        // No shadow on TV (each one costs a full layer on its GPU).
        isVisible = false
        isClickable = true // swallow taps so they don't reach the video
        addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    init {
        host.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val width = minOf((380 * d).toInt(), (host.resources.displayMetrics.widthPixels * 0.8f).toInt())
        host.addView(panel, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
    }

    /** Either list is up (the one-pane [open] or the two-pane [openWithGroups]). */
    val isOpen get() = panel.isVisible || twoOpen

    fun open(items: List<ChannelEntity>, current: Int) {
        if (twoOpen) closeTwo()
        channels = items
        selected = current
        list.adapter?.notifyDataSetChanged()
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(current.coerceAtLeast(0), (120 * d).toInt())
        scrim.isVisible = true
        panel.isVisible = true
        if (true) {
            releaseTrap?.invoke()
            releaseTrap = com.fahadali.lumora.tv.RemoteFocus.trap(host, panel)
            list.post { (list.findViewHolderForAdapterPosition(current.coerceAtLeast(0))?.itemView ?: list.getChildAt(0))?.requestFocus() }
        }
        panel.post {
            panel.translationX = panel.width.toFloat()
            panel.animate().translationX(0f).setDuration(280).setInterpolator(PathInterpolator(0f, 0f, 0.2f, 1f)).start()
            scrim.animate().alpha(1f).setDuration(200).start()
        }
    }

    private var releaseTrap: (() -> Unit)? = null

    fun close() {
        if (twoOpen) closeTwo()
        if (!panel.isVisible) return
        releaseTrap?.invoke()
        releaseTrap = null
        panel.animate().translationX(panel.width.toFloat()).setDuration(220)
            .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction { panel.isVisible = false }.start()
        scrim.animate().alpha(0f).setDuration(200).withEndAction { scrim.isVisible = false }.start()
    }

    fun refresh() {
        list.adapter?.notifyItemRangeChanged(0, channels.size)
        if (twoOpen) channelAdapter.notifyItemRangeChanged(0, channelAdapter.itemCount, PAYLOAD)
    }

    private inner class Holder(root: LinearLayout, val logo: ImageView, val title: TextView, val now: TextView) :
        RecyclerView.ViewHolder(root)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = channels.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val logo = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = GradientDrawable().apply { setColor(0x1AFFFFFF); cornerRadius = 10 * d }
                val p = (6 * d).toInt()
                setPadding(p, p, p, p)
            }
            val title = TextView(ctx).apply {
                setTextColor(Color.WHITE)
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val now = TextView(ctx).apply {
                setTextColor(0xB3FFFFFF.toInt())
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(now)
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val h = (16 * d).toInt()
                setPadding(h, (10 * d).toInt(), h, (10 * d).toInt())
                addView(logo, LinearLayout.LayoutParams((56 * d).toInt(), (40 * d).toInt()))
                addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (14 * d).toInt()
                })
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                isClickable = true
                val tv = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                foreground = ctx.getDrawable(tv.resourceId)
                if (true) com.fahadali.lumora.tv.RemoteFocus.row(this, 16 * d, (8 * d).toInt(), insetVerticalPx = (2 * d).toInt())
            }
            return Holder(row, logo, title, now)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ch = channels[position]
            holder.title.text = ch.name
            holder.logo.load(ch.logo) { crossfade(true) }
            val p = nowPlaying.get(ch.tvgId)
            holder.now.isVisible = p != null
            holder.now.text = p?.let {
                val left = ((it.endMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)
                "${it.title}  ·  ${left}m left"
            }
            holder.itemView.background = if (position == selected) GradientDrawable().apply {
                setColor(0x2EFFFFFF); cornerRadius = 14 * d
            } else null
            holder.itemView.setOnClickListener {
                val old = selected
                selected = position
                notifyItemChanged(old)
                notifyItemChanged(position)
                onPick(position)
                close()
            }
        }
    }

    // ── The two-pane list (R3-10, T49) ────────────────────────────────────────────

    /**
     * A channel picked in the two-pane list: [list] is the group it was picked from (the player's
     * new zapping list), [index] its place there, [group] / [favoritesOnly] that group (null and
     * false: All channels). Not set: a pick in the group the list opened on goes to the
     * constructor's onPick (index), as the one-pane list does.
     */
    var onPickFrom: ((list: List<ChannelEntity>, index: Int, group: String?, favoritesOnly: Boolean) -> Unit)? = null

    /**
     * Held OK on a channel. The list has already flipped its heart: [isFavourite] says the new
     * state (store it: repo.setFavorite(playlistId, ch.url, drawer.isFavourite(ch))). Not set: the
     * drawer stores it itself.
     */
    var onToggleFavorite: ((ChannelEntity) -> Unit)? = null

    /** The heart as the two-pane list shows it (after a hold on OK, the new state). */
    fun isFavourite(ch: ChannelEntity): Boolean = ch.url in favs

    private val activity = ctx as? ComponentActivity
    private val accent = ctx.accent()

    /** A group of the left pane; [key] is unique ("\u0000fav" / "\u0000all" / the group's name). */
    private data class G(val name: String?, val label: String, val count: Int, val favorites: Boolean) {
        val key: String get() = keyOf(name, favorites)
    }

    private var twoOpen = false
    private var playlistId = -1L
    private var groups: List<G> = emptyList()
    private var shownKey = ALL_KEY
    private var shownName: String? = null
    private var shownFav = false
    private var openedKey = ALL_KEY
    /** The channels of the group shown on the right. */
    private var two: List<ChannelEntity> = emptyList()
    private var playingUrl: String? = null
    private val favs = HashSet<String>()
    private var lastChannelId: Long? = null
    private var groupsJob: Job? = null
    private var channelsJob: Job? = null
    private var favsJob: Job? = null
    private var twoOpener: View? = null
    private var twoTrap: (() -> Unit)? = null
    private val twoBack = activity?.let { a -> TvPanelKit.BackKey(a) { close() } }
    private val twoPace = TvPanelKit.Pace()
    private val guide = Guide()
    private var pendingGroup: G? = null
    private val showPending = Runnable {
        val g = pendingGroup ?: return@Runnable
        pendingGroup = null
        // Still resting on the groups: their channels come up (focus stays where it is).
        val f = twoPanel.findFocus()
        if (twoOpen && f != null && TvPanelKit.inside(f, groupList)) selectGroup(g, focusChannels = false)
    }

    private val groupAdapter = GroupAdapter()
    private val channelAdapter = ChannelAdapter()
    private val groupList = TvPanelKit.list(ctx, groupAdapter)
    private val channelList = TvPanelKit.list(ctx, channelAdapter)

    private val groupsTitle = ctx.tvText(22f, TvColors.TEXT, bold = true).apply { text = ctx.getString(R.string.channels); typeface = com.fahadali.lumora.tv.TV_TITLE }

    /** What a pick is for, when it isn't to watch it (null: "Channels"). */
    fun heading(text: CharSequence?) {
        groupsTitle.maxLines = 2
        groupsTitle.text = text ?: ctx.getString(R.string.channels)
    }
    private val channelsTitle = ctx.tvText(20f, TvColors.TEXT, bold = true).apply { typeface = com.fahadali.lumora.tv.TV_TITLE }
    private val channelsCount = ctx.tvText(15f, TvColors.TEXT2)
    private val emptyNote = ctx.tvText(16f, TvColors.TEXT2, lines = 2).apply {
        text = ctx.getString(R.string.tv_no_channels)
        visibility = View.GONE
    }
    private val holdHint = ctx.tvText(14f, TvColors.TEXT2).apply { text = ctx.getString(R.string.tv_r3pnl_hold_ok) }

    private val groupsPane = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(14), ctx.dp(24), ctx.dp(10), 0)
        addView(groupsTitle, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(14) })
        addView(groupList, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ctx.dp(16) })
    }

    private val channelsPane = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet)
        setPadding(ctx.dp(10), ctx.dp(26), ctx.dp(10), ctx.dp(18))
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(channelsTitle, LinearLayout.LayoutParams(0, -2, 1f))
            addView(channelsCount, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(12) })
        }
        addView(head, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(16); marginEnd = ctx.dp(8) })
        val body = FrameLayout(ctx).apply {
            addView(channelList, FrameLayout.LayoutParams(-1, -1))
            addView(emptyNote, FrameLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(24); marginStart = ctx.dp(16) })
        }
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ctx.dp(14) })
        addView(holdHint, LinearLayout.LayoutParams(-1, -2).apply { marginStart = ctx.dp(16); topMargin = ctx.dp(10) })
    }

    private val twoPanel = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = twoKey(event) || super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        // One sheet off the edges, like the player's other panels; the groups stand on its darker part.
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::deep).apply { cornerRadius = ctx.dp(32).toFloat() }
        clipToOutline = true
        isClickable = true
        isFocusable = false
        visibility = View.GONE
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(groupsPane, LinearLayout.LayoutParams(ctx.dp(GROUPS_W_DP), -1))
        addView(channelsPane, LinearLayout.LayoutParams(ctx.dp(CHANNELS_W_DP), -1))
    }

    init {
        host.addView(twoPanel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START).apply { setMargins(ctx.dp(16), ctx.dp(16), 0, ctx.dp(16)) })
    }

    /**
     * The two-pane channel list (TiviMate; R3-11 opens it with OK or Left while live TV plays, with
     * the controls hidden). [items] / [current] are the player's zapping list and its playing
     * channel; [group] / [favoritesOnly] the group that list is (null and false: All channels).
     *
     * LOOK: on the LEFT, over the video, which keeps playing on the right; OPAQUE, no scrim, no
     * shadow, no fading edges; in from the left edge by translation (220 ms, decelerating), out the
     * same way. Left pane on [TvColors.BG]: "Channels", then Favourites (when there are any), All
     * channels and the groups in the user's order (pinned first, hidden ones left out), each with its
     * count; the group shown on the right is marked (a [TvColors.SURFACE_HI] pill, white text).
     * Right pane on [TvColors.SURFACE]: the group's name and count, then rows of a fixed 78dp: the
     * number (its place in the list), a 64x40 logo on SURFACE_HI, the name in 16sp, what's on now
     * (14sp) with a 2dp progress line, "Next 21:30 · News" (from the guide, read in batches for the
     * rows on screen), a heart on favourites, and the playing channel marked by a 4dp accent bar at
     * its start (a view of its own: the focused row is white). "Hold OK to add or remove a
     * favourite" at the foot.
     *
     * FOCUS: opens on the playing channel. Up / Down move a row (held: paced); Left goes to the
     * groups (onto the one shown); resting 260 ms on a group shows its channels (focus stays on the
     * group: never moved from a focus callback); OK or Right on a group shows it and moves onto its
     * channels (the playing one when it is there, else the first). Right on a channel does nothing.
     * Trapped while open, every arrow handled here. OK on a channel closes the list (focus back to
     * what had it when it opened), then onPickFrom (else the constructor's onPick in the group it
     * opened on). Held OK toggles the favourite (heart, a short notice, onToggleFavorite). Back
     * closes it ([close]).
     *
     * LISTS: never focusable themselves; groups keyed by name, channels by id (stable ids); the guide,
     * the hearts and the playing bar rebind in place (payloads). A new group replaces the right pane
     * only while focus is on the left.
     */
    fun openWithGroups(playlistId: Long, group: String?, favoritesOnly: Boolean, items: List<ChannelEntity>, current: Int) {
        val t = PerfLog.now()
        // The one-pane list: put away at once.
        if (panel.isVisible) {
            releaseTrap?.invoke()
            releaseTrap = null
            panel.animate().cancel()
            scrim.animate().cancel()
            panel.isVisible = false
            scrim.isVisible = false
        }
        if (playlistId != this.playlistId) favs.clear()
        this.playlistId = playlistId
        guide.reset(playlistId)
        shownName = group.takeIf { !favoritesOnly }
        shownFav = favoritesOnly
        shownKey = keyOf(shownName, shownFav)
        openedKey = shownKey
        playingUrl = items.getOrNull(current)?.url
        two = items
        lastChannelId = null
        channelAdapter.replace()
        channelsTitle.text = labelOf(shownName, shownFav)
        showCount()
        // Something on the left at once (the flows fill the rest in place).
        groups = provisionalGroups(items.size)
        groupAdapter.submit(groups)
        if (!twoOpen) {
            twoOpen = true
            twoOpener = host.findFocus()?.takeIf { !TvPanelKit.inside(it, twoPanel) }
            twoTrap?.invoke()
            twoTrap = com.fahadali.lumora.tv.RemoteFocus.trap(host, twoPanel)
            twoBack?.arm()
            val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
            val cap = (screen * 0.8f).toInt() - ctx.dp(GROUPS_W_DP)
            val lp = channelsPane.layoutParams as LinearLayout.LayoutParams
            val w = minOf(ctx.dp(CHANNELS_W_DP), cap.coerceAtLeast(ctx.dp(320)))
            if (lp.width != w) {
                lp.width = w
                channelsPane.layoutParams = lp
            }
            twoPanel.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            TvPanelKit.slideIn(twoPanel, fromStart = true, fallbackWidth = ctx.dp(GROUPS_W_DP) + w)
        }
        follow()
        val at = current.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        (channelList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, ctx.dp(ROW_DP * 2))
        if (items.isNotEmpty()) TvPanelKit.focusAt(channelList, at) else TvPanelKit.focusAt(groupList, 0)
        PerfLog.log("tv channel drawer: ${items.size} channels, +${PerfLog.now() - t}ms")
    }

    private fun provisionalGroups(count: Int): List<G> = buildList {
        if (shownFav) add(G(null, labelOf(null, true), count, true))
        add(G(null, labelOf(null, false), if (shownName == null && !shownFav) count else 0, false))
        shownName?.let { add(G(it, it, count, false)) }
    }

    private fun labelOf(name: String?, favorites: Boolean): String = when {
        favorites -> ctx.getString(R.string.tv_favourite_channels)
        name == null -> ctx.getString(R.string.tv_all_channels)
        else -> name
    }

    private fun showCount() {
        channelsCount.text = if (two.isEmpty()) "" else two.size.toString()
        emptyNote.isVisible = two.isEmpty()
    }

    /** While open: the groups (and Favourites' count) as they change, and which channels are favourites. */
    private fun follow() {
        val a = activity ?: return
        val app = ctx.app
        val pid = playlistId
        groupsJob?.cancel()
        groupsJob = a.lifecycleScope.launch {
            combine(
                app.repository.observeGroups(pid, Kind.LIVE, app.settings.hideAdult),
                app.repository.observeFavoriteCount(pid, Kind.LIVE),
            ) { gs, fav ->
                buildList {
                    if (fav > 0 || shownFav) add(G(null, labelOf(null, true), fav, true))
                    add(G(null, labelOf(null, false), gs.sumOf { it.count }, false))
                    gs.forEach { add(G(it.name, it.name, it.count, false)) }
                    // The group playing was hidden in Edit categories: still listed, so it has a home.
                    val name = shownName
                    if (!shownFav && name != null && gs.none { it.name == name }) add(G(name, name, two.size, false))
                }
            }.collect { list ->
                if (!twoOpen || pid != playlistId) return@collect
                groups = list
                groupAdapter.submit(list)
            }
        }
        favsJob?.cancel()
        favsJob = a.lifecycleScope.launch {
            val urls = try {
                app.repository.channelsForZapping(pid, Kind.LIVE, null, true).map { it.url }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (!twoOpen || pid != playlistId) return@launch
            favs.clear()
            favs += urls
            channelAdapter.notifyItemRangeChanged(0, channelAdapter.itemCount, PAYLOAD)
        }
    }

    /**
     * Shows [g]'s channels on the right. Only ever called with focus on the left (or by a key), so
     * replacing the right pane never pulls a row from under the remote.
     */
    private fun selectGroup(g: G, focusChannels: Boolean) {
        host.removeCallbacks(showPending)
        pendingGroup = null
        if (g.key == shownKey) {
            if (focusChannels) focusChannelRows()
            return
        }
        shownKey = g.key
        shownName = g.name
        shownFav = g.favorites
        groupAdapter.notifyItemRangeChanged(0, groupAdapter.itemCount, PAYLOAD)
        channelsTitle.text = g.label
        val a = activity ?: return
        val pid = playlistId
        channelsJob?.cancel()
        channelsJob = a.lifecycleScope.launch {
            val t = PerfLog.now()
            val list = try {
                ctx.app.repository.channelsForZapping(pid, Kind.LIVE, g.name, g.favorites)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (!twoOpen || shownKey != g.key || pid != playlistId) return@launch
            two = list
            lastChannelId = null
            channelAdapter.replace()
            showCount()
            val at = list.indexOfFirst { it.url == playingUrl }.coerceAtLeast(0)
            (channelList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, ctx.dp(ROW_DP * 2))
            if (focusChannels && list.isNotEmpty()) TvPanelKit.focusAt(channelList, at)
            PerfLog.log("tv channel drawer: group of ${list.size} +${PerfLog.now() - t}ms")
        }
    }

    /** Onto the right pane: the channel last on, else the playing one, else the first. */
    private fun focusChannelRows(): Boolean {
        if (two.isEmpty()) return false
        val at = two.indexOfFirst { it.id == lastChannelId }.takeIf { it >= 0 }
            ?: two.indexOfFirst { it.url == playingUrl }.takeIf { it >= 0 }
            ?: 0
        TvPanelKit.focusAt(channelList, at)
        return true
    }

    /** Onto the left pane: the group shown on the right. */
    private fun focusGroups() {
        val at = groups.indexOfFirst { it.key == shownKey }.coerceAtLeast(0)
        if (groups.isNotEmpty()) TvPanelKit.focusAt(groupList, at)
    }

    private fun closeTwo() {
        if (!twoOpen) return
        twoOpen = false
        twoBack?.disarm()
        host.removeCallbacks(showPending)
        pendingGroup = null
        twoTrap?.invoke()
        twoTrap = null
        val o = twoOpener
        twoOpener = null
        val had = twoPanel.findFocus() != null
        twoPanel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // Focus goes home before the list slides away (a focused view that hides drops focus anywhere).
        if (had && !(o != null && o.isShown && o.requestFocus())) twoPanel.findFocus()?.clearFocus()
        groupsJob?.cancel()
        channelsJob?.cancel()
        favsJob?.cancel()
        TvPanelKit.slideOut(twoPanel, toStart = true, stillWanted = { twoOpen })
    }

    private fun pick(position: Int) {
        val ch = two.getOrNull(position) ?: return
        val list = two
        val name = shownName
        val fav = shownFav
        val sameList = shownKey == openedKey
        close()
        val cb = onPickFrom
        when {
            cb != null -> cb(list, position, name, fav)
            sameList -> onPick(position)
            else -> Unit
        }
        PerfLog.log("tv channel drawer: picked ${ch.name}")
    }

    private fun toggleFavourite(position: Int) {
        val ch = two.getOrNull(position) ?: return
        val on = ch.url !in favs
        if (on) favs += ch.url else favs -= ch.url
        channelAdapter.notifyItemChanged(position, PAYLOAD)
        Hud.show(ctx, if (on) R.string.tv_r3pnl_added_favourite else R.string.tv_r3pnl_removed_favourite)
        val cb = onToggleFavorite
        if (cb != null) {
            cb(ch)
            return
        }
        val a = activity ?: return
        val pid = playlistId
        a.lifecycleScope.launch { ctx.app.repository.setFavorite(pid, ch.url, on) }
    }

    private fun twoKey(e: KeyEvent): Boolean {
        if (!twoOpen) return false
        val code = e.keyCode
        if (!TvPanelKit.isArrow(code)) return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (twoPace.tooSoon(e)) return true
        val f = twoPanel.findFocus()
        when {
            f != null && f !== channelList && TvPanelKit.inside(f, channelList) -> {
                val pos = channelList.findContainingViewHolder(f)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (pos > 0) TvPanelKit.focusAt(channelList, pos - 1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (pos != RecyclerView.NO_POSITION && pos < two.size - 1) TvPanelKit.focusAt(channelList, pos + 1)
                    KeyEvent.KEYCODE_DPAD_LEFT -> focusGroups()
                }
            }
            f != null && f !== groupList && TvPanelKit.inside(f, groupList) -> {
                val pos = groupList.findContainingViewHolder(f)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (pos > 0) TvPanelKit.focusAt(groupList, pos - 1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (pos != RecyclerView.NO_POSITION && pos < groups.size - 1) TvPanelKit.focusAt(groupList, pos + 1)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> groups.getOrNull(pos)?.let { selectGroup(it, focusChannels = true) }
                }
            }
            // Focus fell off its row: back onto the channels (or the groups when there are none).
            else -> if (!focusChannelRows()) focusGroups()
        }
        return true
    }

    // ── Groups (left) ──

    private class GroupHolder(val root: LinearLayout, val label: TextView, val count: TextView, val lit: InsetDrawable, val mark: GradientDrawable) :
        RecyclerView.ViewHolder(root) {
        var group: G? = null
    }

    private inner class GroupAdapter : RecyclerView.Adapter<GroupHolder>() {
        private var rows: List<G> = emptyList()
        private val ids = HashMap<String, Long>()

        init { setHasStableIds(true) }

        fun submit(next: List<G>) {
            val old = rows
            rows = next
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(o: Int, n: Int) = old[o].key == next[n].key
                override fun areContentsTheSame(o: Int, n: Int) = old[o] == next[n]
                override fun getChangePayload(o: Int, n: Int): Any = PAYLOAD
            }).dispatchUpdatesTo(this)
        }

        override fun getItemCount() = rows.size
        override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].key) { ids.size + 1L }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupHolder {
            val label = ctx.tvText(16f, TvColors.TEXT2)
            val count = ctx.tvText(14f, TvColors.TEXT2)
            val lit = TvPanelKit.litRow(ctx, 24, 0)
            // The group shown, marked in the light as on the Live TV page.
            val mark = com.fahadali.lumora.tv.TvLit { androidx.core.graphics.ColorUtils.blendARGB(com.fahadali.lumora.tv.TvLight.deep, com.fahadali.lumora.tv.TvLight.accent, 0.32f) }.apply { cornerRadius = ctx.dp(24).toFloat() }
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(14), 0, ctx.dp(14), 0)
                layoutParams = RecyclerView.LayoutParams(-1, ctx.dp(48)).apply { bottomMargin = ctx.dp(4); marginStart = ctx.dp(6); marginEnd = ctx.dp(6) }
                com.fahadali.lumora.tv.TvHalo.attach(this, ctx.dp(24).toFloat(), ctx.dp(20).toFloat())
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                addView(count, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(10) })
                isFocusable = true
                isClickable = true
                defaultFocusHighlightEnabled = false
            }
            val h = GroupHolder(root, label, count, lit, mark)
            root.setOnFocusChangeListener { _, has ->
                paintGroup(h, has)
                com.fahadali.lumora.tv.TvFocus.glow(root, has)
                if (!has) return@setOnFocusChangeListener
                // Resting here shows its channels after 260 ms (posted: focus never moves from here).
                val g = h.group ?: return@setOnFocusChangeListener
                host.removeCallbacks(showPending)
                pendingGroup = null
                if (g.key != shownKey) {
                    pendingGroup = g
                    host.postDelayed(showPending, GROUP_REST_MS)
                }
            }
            root.setOnClickListener { h.group?.let { selectGroup(it, focusChannels = true) } }
            return h
        }

        override fun onBindViewHolder(holder: GroupHolder, position: Int) {
            val g = rows[position]
            holder.group = g
            holder.label.text = g.label
            holder.count.text = if (g.count > 0) g.count.toString() else ""
            holder.root.contentDescription = g.label
            paintGroup(holder, holder.root.isFocused)
        }
    }

    private fun paintGroup(h: GroupHolder, focused: Boolean) {
        val g = h.group ?: return
        val shown = g.key == shownKey
        TvPanelKit.setBackgroundKeepPadding(h.root, when {
            focused -> h.lit
            shown -> h.mark
            else -> null
        })
        h.label.setTextColor(if (focused) TvPanelKit.DARK else if (shown) TvColors.TEXT else TvColors.TEXT2)
        h.label.typeface = if (shown) TV_BOLD else android.graphics.Typeface.DEFAULT
        h.count.setTextColor(if (focused) TvPanelKit.DARK_2 else TvColors.TEXT2)
    }

    // ── Channels (right) ──

    private class ChannelHolder(
        val root: LinearLayout,
        val bar: View,
        val number: TextView,
        val logo: ImageView,
        val name: TextView,
        val now: TextView,
        val progress: TvProgressLine,
        val next: TextView,
        val heart: ImageView,
        val lit: InsetDrawable,
    ) : RecyclerView.ViewHolder(root) {
        var channel: ChannelEntity? = null
        var logoUrl: String? = null
    }

    private inner class ChannelAdapter : RecyclerView.Adapter<ChannelHolder>() {
        init { setHasStableIds(true) }

        /** A whole new list (another group): only while focus is on the left or the list is closed. */
        @Suppress("NotifyDataSetChanged")
        fun replace() = notifyDataSetChanged()

        override fun getItemCount() = two.size
        override fun getItemId(position: Int): Long = two[position].id

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelHolder {
            val bar = View(ctx).apply {
                background = GradientDrawable().apply { cornerRadius = ctx.dp(2).toFloat(); setColor(accent) }
            }
            val number = ctx.tvText(14f, TvColors.TEXT2, bold = true).apply {
                gravity = Gravity.END
                fontFeatureSettings = "tnum"
            }
            val logo = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(10).toFloat() }
                setPadding(ctx.dp(4), ctx.dp(3), ctx.dp(4), ctx.dp(3))
            }
            val name = ctx.tvText(16f, TvColors.TEXT, bold = true)
            val now = ctx.tvText(14f, TvColors.TEXT2)
            val progress = TvProgressLine(ctx)
            val next = ctx.tvText(14f, TvColors.TEXT2)
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(name)
                addView(now, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(3) })
                addView(progress, LinearLayout.LayoutParams(-1, ctx.dp(2)).apply { topMargin = ctx.dp(4); marginEnd = ctx.dp(8) })
                addView(next, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(4) })
            }
            val heart = ImageView(ctx).apply {
                setImageResource(R.drawable.tv_ic_favourite)
                contentDescription = ctx.getString(R.string.tv_r3pnl_favourite)
            }
            val lit = TvPanelKit.litRow(ctx, 20, 0)
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(6), 0, ctx.dp(14), 0)
                // As tall as its lines when they need more: Hindi or Urdu in the guide, larger text on the TV.
                minimumHeight = ctx.dp(ROW_DP)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(4); marginStart = ctx.dp(8); marginEnd = ctx.dp(8) }
                com.fahadali.lumora.tv.TvHalo.attach(this, ctx.dp(20).toFloat(), ctx.dp(20).toFloat())
                addView(bar, LinearLayout.LayoutParams(ctx.dp(4), ctx.dp(44)))
                addView(number, LinearLayout.LayoutParams(ctx.dp(44), -2).apply { marginStart = ctx.dp(6) })
                addView(logo, LinearLayout.LayoutParams(ctx.dp(64), ctx.dp(40)).apply { marginStart = ctx.dp(12) })
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(14) })
                addView(heart, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginStart = ctx.dp(8) })
                isFocusable = true
                isClickable = true
                isLongClickable = true
                defaultFocusHighlightEnabled = false
            }
            val h = ChannelHolder(root, bar, number, logo, name, now, progress, next, heart, lit)
            root.setOnFocusChangeListener { _, has ->
                paintChannel(h, has)
                com.fahadali.lumora.tv.TvFocus.glow(root, has)
                // State only: focus is never moved from here.
                if (has) lastChannelId = h.channel?.id
            }
            root.setOnClickListener { pick(h.bindingAdapterPosition) }
            root.setOnLongClickListener {
                toggleFavourite(h.bindingAdapterPosition)
                true
            }
            return h
        }

        override fun onBindViewHolder(holder: ChannelHolder, position: Int) = bind(holder, position)

        override fun onBindViewHolder(holder: ChannelHolder, position: Int, payloads: MutableList<Any>) = bind(holder, position)
    }

    private fun bind(h: ChannelHolder, position: Int) {
        val ch = two[position]
        h.channel = ch
        h.number.text = (position + 1).toString()
        h.name.text = ch.name
        val logo = ch.logo?.takeIf { it.isNotBlank() }
        if (logo != h.logoUrl) {
            h.logoUrl = logo
            if (logo == null) {
                h.logo.dispose()
                h.logo.setImageDrawable(null)
            } else {
                h.logo.setImageDrawable(null)
                h.logo.load(logo) { crossfade(false) }
            }
        }
        val nowMs = System.currentTimeMillis()
        val (on, after) = guide.get(ch.tvgId, nowMs) ?: (null to null)
        h.now.text = on?.title
        h.now.isVisible = on != null
        h.progress.isVisible = on != null
        if (on != null) h.progress.fraction = TvPanelRules.progress(on, nowMs)
        h.next.text = after?.let { ctx.getString(R.string.tv_r3pnl_next_row, TvPanelKit.clock(ctx, it.startMs), it.title) }
        h.next.isVisible = after != null
        h.heart.isVisible = ch.url in favs
        h.bar.visibility = if (ch.url == playingUrl) View.VISIBLE else View.INVISIBLE
        h.root.contentDescription = listOfNotNull(
            ch.name, on?.title,
            ctx.getString(R.string.tv_r3pnl_playing).takeIf { ch.url == playingUrl },
            ctx.getString(R.string.tv_r3pnl_favourite).takeIf { ch.url in favs },
        ).joinToString(", ")
        paintChannel(h, h.root.isFocused)
    }

    private fun paintChannel(h: ChannelHolder, focused: Boolean) {
        TvPanelKit.setBackgroundKeepPadding(h.root, if (focused) h.lit else null)
        h.number.setTextColor(if (focused) TvPanelKit.DARK_2 else TvColors.TEXT2)
        h.name.setTextColor(if (focused) TvPanelKit.DARK else TvColors.TEXT)
        h.now.setTextColor(if (focused) TvPanelKit.DARK else TvColors.TEXT2)
        h.next.setTextColor(if (focused) TvPanelKit.DARK_2 else TvColors.TEXT2)
        h.progress.trackColor = if (focused) 0x26111114 else 0x33FFFFFF
        h.progress.fillColor = if (focused) TvPanelKit.DARK else accent
        h.heart.imageTintList = ColorStateList.valueOf(if (focused) TvPanelKit.DARK else accent)
    }

    /**
     * Now / next for the rows on screen: rows ask while binding, misses go in ONE guide query a
     * frame later (epg.programmesFor over the next 6 hours, like NowPlaying's batches), and the rows
     * rebind in place when it answers. Kept for 30 minutes; a failed query isn't kept.
     */
    private inner class Guide {
        private val cache = HashMap<String, List<ProgrammeEntity>>()
        private val fetched = HashMap<String, Long>()
        private val pending = LinkedHashSet<String>()
        private var scheduled = false
        private var forPlaylist = Long.MIN_VALUE

        fun reset(pid: Long) {
            if (pid == forPlaylist) return
            cache.clear()
            fetched.clear()
            pending.clear()
            forPlaylist = pid
        }

        fun get(key: String?, nowMs: Long): Pair<ProgrammeEntity?, ProgrammeEntity?>? {
            if (key.isNullOrBlank()) return null
            val list = cache[key]
            val at = fetched[key]
            if (list == null || at == null || nowMs - at >= GUIDE_KEEP_MS) {
                pending += key
                schedule()
            }
            return list?.let { TvPanelRules.nowNext(it, nowMs) }
        }

        private fun schedule() {
            if (scheduled) return
            val a = activity ?: return
            scheduled = true
            a.lifecycleScope.launch {
                delay(GUIDE_BATCH_MS)
                val keys = pending.toList()
                pending.clear()
                scheduled = false
                val pid = forPlaylist
                if (keys.isEmpty() || pid < 0) return@launch
                val nowMs = System.currentTimeMillis()
                val t = PerfLog.now()
                val found = try {
                    ctx.app.epg.programmesFor(pid, keys, nowMs, nowMs + GUIDE_WINDOW_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@launch
                }
                if (pid != forPlaylist) return@launch
                val byKey = found.groupBy { it.channelKey }
                keys.forEach {
                    cache[it] = byKey[it].orEmpty()
                    fetched[it] = nowMs
                }
                PerfLog.log("tv channel drawer guide: ${keys.size} channels, ${found.size} programmes +${PerfLog.now() - t}ms")
                if (found.isNotEmpty() && twoOpen) channelAdapter.notifyItemRangeChanged(0, channelAdapter.itemCount, PAYLOAD)
            }
        }
    }

    private companion object {
        const val GROUPS_W_DP = 270
        const val CHANNELS_W_DP = 500
        /** Channel rows are one fixed height: the guide arriving never moves the list. */
        const val ROW_DP = 78
        /** Resting on a group this long shows its channels (the Live page's pace). */
        const val GROUP_REST_MS = 260L
        const val GUIDE_BATCH_MS = 32L
        const val GUIDE_WINDOW_MS = 6 * 60 * 60 * 1000L
        const val GUIDE_KEEP_MS = 30 * 60 * 1000L
        const val FAV_KEY = "\u0000fav"
        const val ALL_KEY = "\u0000all"
        val PAYLOAD = Any()

        fun keyOf(name: String?, favorites: Boolean) = if (favorites) FAV_KEY else name ?: ALL_KEY
    }
}
