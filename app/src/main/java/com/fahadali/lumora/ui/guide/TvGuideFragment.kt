package com.fahadali.lumora.ui.guide

import android.graphics.Bitmap
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.channels.categoryChoices
import com.fahadali.lumora.ui.common.padForFloatingBar
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Full TV guide grid for one category of live channels: a sub page of the shell (nav_guide), in
 * Material 3 Expressive ([GuideScreen], W1-GUIDE). This fragment keeps the page's data and rules:
 * the category (saved, Favorites first), the grid's window (a day back at most), the day tabs that
 * follow the grid, the programmes and logos it pulls lazily (bounded caches), the reload rules (the
 * same list keeps the user's place) and what a tap does:
 *
 *  - a channel, or a cell with no guide under it: the channel plays (in its category's zapping list);
 *  - the show on now: the channel plays; an aired show with the provider's archive: catch-up;
 *  - anything else, and a long press: the programme sheet (Watch live / Catch up / Watch + Remind me).
 *
 * The page draws its own title ([OwnHeaderPage]: the shell hides the SESL header; the chip row's
 * back chip is its back) on a plain page (no breathing field). GuideScreen reports where that title
 * sits (MainActivity.onOwnTitle), so the shell's resting top fade ends above it instead of veiling it.
 */
class TvGuideFragment : Fragment(), MainActivity.Section, OwnHeaderPage, EpgGridView.Source, EpgGridView.Listener {

    private val shell get() = requireActivity() as MainActivity
    private val repo get() = requireContext().app.repository
    private val epg get() = requireContext().app.epg
    private val prefs get() = requireContext().app.settings.prefs

    private val ui = GuideUi()

    /** The grid of this page view (made in onCreateView, hosted by the Compose page). */
    private var grid: EpgGridView? = null

    private var playlist: PlaylistEntity? = null
    private var channels: List<ChannelEntity> = emptyList()
    /** null = all channels, FAVORITES = favorites, else a group-title. */
    private var group: String? = FAVORITES

    /**
     * Bounded. Every row ever scrolled past used to stay in memory; a big line is thousands of
     * channels with a day or two of programmes each. An evicted row is simply asked for again by
     * onVisibleRows when it comes back on screen.
     */
    private val programmes = android.util.LruCache<String, List<ProgrammeEntity>>(PROGRAMME_ROWS)
    private val pendingKeys = HashSet<String>()
    private var loadJob: Job? = null
    /**
     * Bounded by bytes. It kept EVERY logo bitmap ever loaded: each is ~202 px square (36dp drawn,
     * fetched at 2x) = ~163 KB, so flinging through a 5,000-channel line could hold ~800 MB.
     */
    private val logos = object : android.util.LruCache<Long, Bitmap>(LOGO_CACHE_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount

        // Fell out of memory: allowed to be fetched again when its row comes back.
        override fun entryRemoved(evicted: Boolean, key: Long, oldValue: Bitmap, newValue: Bitmap?) {
            if (evicted) logoRequested.remove(key)
        }
    }
    private val logoRequested = HashSet<Long>()

    private val host = object : GuideHost {
        override val grid: EpgGridView get() = this@TvGuideFragment.grid!!

        override fun now() {
            this@TvGuideFragment.grid?.scrollToNow()
        }

        override fun pickDay(index: Int) {
            val day = dayList.getOrNull(index) ?: return
            ui.dayIndex = index
            // Today: now. Another day: its evening, when most of what people look for is on.
            val today = java.time.LocalDate.now(zone)
            val g = this@TvGuideFragment.grid ?: return
            // Today: the shows on now lined up at the timeline's start (EpgGridView.scrollToNow).
            if (day == today) g.scrollToNow()
            else g.scrollToTime(day.atTime(PRIME_TIME_HOUR, 0).atZone(zone).toInstant().toEpochMilli())
        }

        override suspend fun categories(): GuideCategories? = categoriesOf()

        override fun pickCategory(value: String?) {
            val p = playlist ?: return
            group = value
            prefs.edit { putString(PREF_GROUP, group ?: ALL) }
            viewLifecycleOwner.lifecycleScope.launch { reload(p) }
        }

        override fun messageAction(what: Int) = onMessageAction(what)

        override suspend fun programme(key: ProgrammeKey): ProgrammeInfo? = programmeOf(key)

        override fun watchLive(info: ProgrammeInfo) = play(info.ch)

        override fun catchUp(info: ProgrammeInfo) {
            val pl = playlist?.takeIf { it.id == info.ch.playlistId } ?: return
            playCatchUp(pl, info.ch, info.p)
        }

        override fun toggleReminder(info: ProgrammeInfo, wasSet: Boolean) {
            ProgrammeDialog.toggleReminder(requireActivity(), info.ch, info.p, wasSet)
        }

        // Nothing goes under the strip on this page (the grid scrolls in its card): never scrolled.
        override fun ownTitle(topPx: Int) {
            (activity as? MainActivity)?.onOwnTitle(this@TvGuideFragment, topPx, 0)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        grid = EpgGridView(ctx).also {
            it.source = this
            it.listener = this
        }
        // A plain root. (It used to stop "bring into view" requests, blamed for the shell sliding
        // up in the "No guide data" render. That shift was the screen renders' fake insets: a
        // capture made right after fakeBars, before a layout pass, or after Robolectric re-sent its
        // own zero insets. The app bar is GONE on this page, nothing can collapse it.)
        val root = FrameLayout(ctx)
        root.addView(ComposeView(ctx).apply {
            // An id of its own: the page's saved state (the open sheets) comes back after a fold.
            id = R.id.m3e_guide_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { LumoraTheme { GuideScreen(ui, host) } }
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The floating tab bar's room under the grid: a probe that padForFloatingBar keeps padded
        // (the rule every list of the shell uses), read into the page.
        val probe = View(ctx)
        root.addView(probe, FrameLayout.LayoutParams(0, 0))
        probe.padForFloatingBar(shell.floatingBar)
        probe.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (ui.bottomPadPx != v.paddingBottom) ui.bottomPadPx = v.paddingBottom }
        root.viewTreeObserver.addOnGlobalLayoutListener { if (ui.bottomPadPx != probe.paddingBottom) ui.bottomPadPx = probe.paddingBottom }
        // Edge to edge: the title sits under the status bar (the insets go on to the page untouched;
        // the listener is the plain root's, never the ComposeView's).
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            // None in what reached the page (a page added after the window's insets went out):
            // the shell's own status bar height, which its top strip already sits under.
            ui.topInsetPx = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top.takeIf { it > 0 } ?: shellTopInset()
            insets
        }
        // A section added after the window's insets went out (the guide opened from the shell)
        // gets none until someone asks: ask on attach, and until an inset arrives take the
        // window's own, so the title and its back button never sit under the status bar.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ViewCompat.requestApplyInsets(v)
                adoptRootInset(v)
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        root.viewTreeObserver.addOnGlobalLayoutListener { adoptRootInset(root) }
        return root
    }

    /** No inset dispatched to the page yet: the window's own status bar height. */
    private fun adoptRootInset(v: View) {
        if (ui.topInsetPx != 0 || !v.isAttachedToWindow) return
        val status = ViewCompat.getRootWindowInsets(v)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        val top = if (status > 0) status else shellTopInset()
        if (top > 0) ui.topInsetPx = top
    }

    /** The status bar height the shell's edge to edge has seen (0 before any). */
    private fun shellTopInset(): Int = (activity as? MainActivity)?.let { runCatching { it.edge.topInset }.getOrNull() } ?: 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // isHidden, not isVisible: a section restored after the app was killed has no view yet and
        // isn't "visible" while it may well be the one on screen.
        ui.shown = !isHidden
        group = prefs.getString(PREF_GROUP, FAVORITES).let { if (it == ALL) null else it }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // The loading indicator, and a reload when a guide refresh has just FINISHED. Not
                    // on every emission: this restarts each time the user comes back from the player,
                    // its first value is "not busy", and that reloaded the grid and jumped to the start.
                    var wasBusy = false
                    RefreshScheduler.observeGuideState(requireContext()).collect { st ->
                        val busy = st != RefreshScheduler.RefreshState.Idle
                        // Waiting for a connection is not "loading": it said so with a spinner for ever.
                        val offline = st is RefreshScheduler.RefreshState.Waiting && st.noNetwork
                        ui.offline = offline
                        ui.busy = busy && !offline
                        if (wasBusy && !busy) playlist?.let { reload(it, force = true) }
                        wasBusy = busy
                    }
                }
                shell.activePlaylist
                    .distinctUntilChanged { a, b -> a?.id == b?.id && a?.epgUpdatedAt == b?.epgUpdatedAt }
                    .collect { p ->
                        playlist = p
                        ui.playlistId = p?.id
                        if (p != null) reload(p) else noPlaylist()
                    }
            }
        }
    }

    private fun noPlaylist() {
        loadedKey = null
        channels = emptyList()
        grid?.setChannels(emptyList())
        ui.days = emptyList()
        ui.view = GuideView.Message(GuideView.NO_PLAYLIST, getString(R.string.no_playlists), getString(R.string.no_playlists_hint), getString(R.string.add_playlist))
    }

    /**
     * What the grid is showing: (playlist, when its guide was last updated, category). Coming back
     * from the player re-runs both collectors above, and each called reload(): the programmes were
     * thrown away and the grid jumped back to channel 1 and "now". Same key: nothing to do.
     */
    private var loadedKey: Triple<Long, Long?, String?>? = null

    private suspend fun reload(p: PlaylistEntity, force: Boolean = false) {
        val g = grid ?: return
        val key = Triple(p.id, p.epgUpdatedAt, group)
        if (!force && key == loadedKey) return
        // The same channel list, newer programmes: keep the user's place in it.
        val sameList = loadedKey?.let { it.first == p.id && it.third == group } == true
        loadedKey = key
        // A load still running is for the old list or window: its rows must not land in the new one.
        loadJob?.cancel()
        programmes.evictAll()
        pendingKeys.clear()
        val favCount = repo.observeFavoriteCount(p.id, Kind.LIVE).first()
        if (group == FAVORITES && favCount == 0) group = null
        channels = repo.channelsForZapping(p.id, Kind.LIVE, group.takeIf { it != FAVORITES }, group == FAVORITES)
        ui.category = categoryLabel()
        val range = epg.range(p.id)
        val now = System.currentTimeMillis()
        if (range == null) {
            g.setChannels(emptyList())
            ui.days = emptyList()
            val source = epg.epgUrl(p) != null
            ui.view = GuideView.Message(
                GuideView.NO_EPG,
                getString(R.string.no_epg),
                if (source) getString(R.string.guide_not_loaded) else getString(R.string.no_epg_source_add),
                // No guide address at all: the action opens the field where one goes (Edit playlist).
                action = if (source || !p.isStremio) getString(if (source) R.string.load_guide else R.string.guide_add) else null,
            )
            return
        }
        if (range.second < now) {
            // Nothing from now on: an old guide, not "no programmes".
            g.setChannels(emptyList())
            ui.days = emptyList()
            ui.view = GuideView.Message(
                GuideView.OUT_OF_DATE,
                getString(R.string.guide_out_of_date),
                getString(R.string.guide_out_of_date_hint),
                action = if (epg.epgUrl(p) != null) getString(R.string.load_guide) else null,
            )
            return
        }
        // Don't make people scroll through a week of history: start 1 day back at most. Always a
        // day back, also while the guide only has today on (the first download): the day tabs
        // stay Yesterday | Today | ... from the first frame, instead of growing a tab and moving
        // the selected one under the finger when the full guide lands (round 1). Hours with
        // nothing in the guide read "No information".
        g.setWindow(now - DateUtils.DAY_IN_MILLIS, range.second)
        buildDays(g.windowStart, g.windowEnd)
        g.setChannels(channels, keepScroll = sameList)
        // "Now" only for a new list; a refreshed one stays at the time the user scrolled to.
        if (!sameList) g.scrollToNow(animate = false)
        ui.view = if (channels.isEmpty()) {
            GuideView.Message(GuideView.NO_CHANNELS, getString(R.string.no_channels), getString(R.string.r3_lists_guide_no_channels_hint), null)
        } else {
            GuideView.Grid
        }
    }

    private val zone = java.time.ZoneId.systemDefault()
    /** The days the grid covers, in tab order. */
    private var dayList: List<java.time.LocalDate> = emptyList()

    private fun buildDays(start: Long, end: Long) {
        val first = java.time.Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        // The last show ending at midnight is not a day of its own (an empty tab).
        val last = java.time.Instant.ofEpochMilli(maxOf(start, end - 1)).atZone(zone).toLocalDate()
        dayList = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        ui.days = dayList.map(::dayLabel)
        grid?.let { onTimeScrolled(it.centerTime) }
    }

    private fun dayLabel(d: java.time.LocalDate): String {
        val today = java.time.LocalDate.now(zone)
        return when (d) {
            today -> getString(R.string.today)
            today.minusDays(1) -> getString(R.string.yesterday)
            today.plusDays(1) -> getString(R.string.tomorrow)
            else -> DateUtils.formatDateTime(
                requireContext(), d.atStartOfDay(zone).toInstant().toEpochMilli(),
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY,
            )
        }
    }

    /** The day under the middle of the timeline is the day lit up (without scrolling it again). */
    override fun onTimeScrolled(centerMs: Long) {
        val day = java.time.Instant.ofEpochMilli(centerMs).atZone(zone).toLocalDate()
        val i = dayList.indexOf(day)
        if (i >= 0 && ui.dayIndex != i) ui.dayIndex = i
    }

    /**
     * The category button's label: a category in its one-line words ("Entertainment · UK", as Live
     * TV's Pinned rows and Edit categories name it), never the provider's raw "UK | Entertainment".
     */
    private fun categoryLabel(): String = when (val g = group) {
        FAVORITES -> getString(R.string.favorites)
        null -> getString(R.string.all_channels)
        else -> com.fahadali.lumora.ui.common.categoryLabel(g)
    }

    /**
     * The category sheet, THE category sheet of Live TV's lists (categoryChoices, as the channel list's):
     * Favourites and All channels with their counts, Pinned, then the line's categories grouped by
     * their provider prefix (with their counts).
     */
    private suspend fun categoriesOf(): GuideCategories? {
        // After a fold the sheet opens again before the playlist has come back: wait for it a moment.
        val p = playlist ?: withTimeoutOrNull(PLAYLIST_WAIT_MS) { shell.activePlaylist.filterNotNull().first() } ?: return null
        val ctx = context ?: return null
        val hide = ctx.app.settings.hideAdult
        val groups = repo.observeGroups(p.id, Kind.LIVE, hide).first()
        // All channels counts everything live, hidden categories too (Live TV's All row, the channel list's).
        val total = repo.observeAllGroups(p.id, Kind.LIVE, hide).first().sumOf { it.count }
        val favourites = repo.observeFavoriteCount(p.id, Kind.LIVE).first()
        val choices = categoryChoices(
            lead = listOf(
                FAVORITES to ChoiceItem(getString(R.string.favorites), icon = LumoraIcons.favouriteFilled, trailing = favourites.toString()),
                null to ChoiceItem(getString(R.string.all_channels), icon = LumoraIcons.live, trailing = total.toString()),
            ),
            categories = groups,
            pinned = ctx.app.categoryPrefs.pinned(p.id, Kind.LIVE).toSet(),
            pinnedTitle = getString(R.string.categories_pinned),
            otherTitle = getString(R.string.live_group_other),
        )
        return GuideCategories(choices.groups, choices.keys, choices.indexOf(group))
    }

    private fun onMessageAction(what: Int) {
        if (what == GuideView.NO_PLAYLIST) {
            shell.dialogs.showAddChooser()
            return
        }
        val p = playlist ?: return
        // No guide address at all: the action opens the field where one goes (Edit playlist).
        if (epg.epgUrl(p) == null && !p.isStremio) shell.dialogs.showEdit(p) else RefreshScheduler.refreshGuide(requireContext(), p.id)
    }

    // ── EpgGridView.Source ──

    override fun programmes(index: Int): List<ProgrammeEntity>? {
        val key = channels.getOrNull(index)?.tvgId ?: return emptyList()
        return programmes.get(key)
    }

    override fun onVisibleRows(first: Int, last: Int) {
        val p = playlist ?: return
        val g = grid ?: return
        val from = (first - PREFETCH).coerceAtLeast(0)
        val to = (last + PREFETCH).coerceAtMost(channels.lastIndex)
        if (from > to) return
        val keys = (from..to).mapNotNull { channels[it].tvgId }
            .filter { programmes.get(it) == null && it !in pendingKeys }
            .distinct()
        if (keys.isEmpty() || loadJob?.isActive == true) return
        pendingKeys += keys
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = epg.programmesFor(p.id, keys, g.windowStart, g.windowEnd)
                .groupBy { it.channelKey }
            keys.forEach { programmes.put(it, loaded[it].orEmpty()) }
            pendingKeys -= keys.toSet()
            grid?.programmesChanged()
        }
    }

    override fun logo(index: Int): Bitmap? {
        val ch = channels.getOrNull(index) ?: return null
        logos.get(ch.id)?.let { return it }
        val url = ch.logo ?: return null
        if (logoRequested.add(ch.id)) {
            // Called from onDraw: the fragment may already be detached (requireContext would throw).
            val ctx = context ?: return null
            val size = (36 * resources.displayMetrics.density).toInt() * 2
            val request = ImageRequest.Builder(ctx)
                .data(url)
                .size(size)
                .allowHardware(false) // drawn on a software canvas
                .target(onSuccess = { image ->
                    logos.put(ch.id, image.toBitmap())
                    grid?.invalidate()
                })
                .build()
            ctx.imageLoader.enqueue(request)
        }
        return null
    }

    // ── EpgGridView.Listener ──

    override fun onChannelClick(index: Int) {
        channels.getOrNull(index)?.let(::play)
    }

    override fun programmeAction(index: Int, programme: ProgrammeEntity): Int {
        val ch = channels.getOrNull(index) ?: return R.string.action_details
        val now = System.currentTimeMillis()
        val pl = playlist
        return when {
            now in programme.startMs until programme.endMs -> R.string.play
            programme.endMs <= now && pl != null && canCatchUp(pl, ch, programme) -> R.string.catch_up
            else -> R.string.action_details
        }
    }

    override fun onProgrammeClick(index: Int, programme: ProgrammeEntity) {
        val ch = channels.getOrNull(index) ?: return
        when (programmeAction(index, programme)) {
            R.string.play -> play(ch)
            R.string.catch_up -> playlist?.let { playCatchUp(it, ch, programme) }
            else -> showDetails(index, programme)
        }
    }

    override fun onProgrammeLongClick(index: Int, programme: ProgrammeEntity) = showDetails(index, programme)

    /** The channel plays in its category's zapping list (Favorites, a group or all). */
    private fun play(ch: ChannelEntity) {
        startActivity(
            PlayerActivity.intent(
                requireContext(), ch.playlistId, ch.id, Kind.LIVE,
                group.takeIf { it != FAVORITES }, group == FAVORITES,
            )
        )
    }

    private fun canCatchUp(pl: PlaylistEntity, ch: ChannelEntity, p: ProgrammeEntity): Boolean {
        val days = ch.catchupDays ?: 0
        return pl.isXtream && ch.streamId != null && days > 0 &&
            System.currentTimeMillis() - p.startMs < days * DateUtils.DAY_IN_MILLIS
    }

    private fun playCatchUp(pl: PlaylistEntity, ch: ChannelEntity, p: ProgrammeEntity) {
        val client = repo.xtreamClient(pl) ?: return
        val id = ch.streamId ?: return
        val url = client.timeshiftUrl(id, p.startMs, p.endMs, pl.serverTimezone)
        startActivity(
            PlayerActivity.queueIntent(
                requireContext(), ch.playlistId,
                listOf(PlayerActivity.QueueItem(p.title, "${ch.name} · ${ProgrammeDialog.timeRange(requireContext(), p)}", url, ch.logo, null)), 0,
            )
        )
    }

    /** The programme sheet, the page's own (it comes back after a fold). */
    private fun showDetails(index: Int, p: ProgrammeEntity) {
        val ch = channels.getOrNull(index) ?: return
        val open = ui.openProgramme
        if (open != null) {
            open(ProgrammeKey(ch.id, p.startMs))
        } else {
            // The page isn't composed (it never is while its view exists; a safety net): the overlay.
            val pl = playlist ?: return
            ProgrammeDialog.show(
                requireActivity(), ch, p, canCatchUp(pl, ch, p),
                onWatchLive = { play(ch) },
                onCatchUp = { playCatchUp(pl, ch, p) },
            )
        }
    }

    /** The programme behind an open sheet: from the grid's rows, else the guide on the phone. */
    private suspend fun programmeOf(key: ProgrammeKey): ProgrammeInfo? {
        val ch = channels.firstOrNull { it.id == key.channelId } ?: repo.getChannel(key.channelId) ?: return null
        val pl = playlist?.takeIf { it.id == ch.playlistId } ?: repo.getPlaylist(ch.playlistId) ?: return null
        val tvg = ch.tvgId ?: return null
        val p = programmes.get(tvg)?.firstOrNull { it.startMs == key.startMs }
            ?: epg.programmesFor(pl.id, listOf(tvg), key.startMs, key.startMs + 1).firstOrNull { it.startMs == key.startMs }
            ?: return null
        return ProgrammeInfo(ch, p, canCatchUp(pl, ch, p))
    }

    override fun scrollToTop() {
        grid?.scrollToRow(0)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        ui.shown = !hidden
    }

    override fun onDestroyView() {
        super.onDestroyView()
        loadJob?.cancel()
        pendingKeys.clear()
        grid?.source = null
        grid?.listener = null
        grid = null
        loadedKey = null
        ui.view = GuideView.Waiting
    }

    private companion object {
        /** Channel rows whose programmes are kept in memory. */
        private const val PROGRAMME_ROWS = 300
        /** Channel logos kept decoded: ~50 of them, more than a screenful. */
        private const val LOGO_CACHE_BYTES = 8 * 1024 * 1024
        const val FAVORITES = "\u0000favorites"
        const val ALL = "\u0000all"
        const val PREF_GROUP = "guide_group"
        const val PREFETCH = 25
        /** Picking another day shows its evening. */
        const val PRIME_TIME_HOUR = 18
        /** How long a reopened category sheet waits for the playlist. */
        const val PLAYLIST_WAIT_MS = 5_000L
    }
}
