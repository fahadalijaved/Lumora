package com.fahadali.lumora.ui.library

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.data.ListState
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.DownloadText
import com.fahadali.lumora.data.download.Downloads
import com.fahadali.lumora.data.download.EXTRA_ITEM_ID
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadText
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadTicks
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.FeedState
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.FilmYears
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.ensureNotificationPermission
import com.fahadali.lumora.ui.common.followWatchedTicks
import com.fahadali.lumora.ui.common.padForFloatingBar
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.work.EpisodeReminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/**
 * Library tab (R2-10, P39; Lumora Cinematic D-06, docs 5.5), in Material 3 Expressive Compose
 * (docs/M3E_MIGRATION.md 5): everything that is "yours", as pictures. [LibraryScreen] draws it; this
 * fragment keeps the page's rules and data:
 *
 *  - the Continue card first: the most recent Continue-watching entry as one wide card (its
 *    picture, a chip "Continue · 1h 51m left" / "Up next · S2 E9" / "New episode · S2 E9", the logo,
 *    "S2 E8 · The Winter Line", a play disc and the progress bar), in its own title's colours;
 *  - then sections under headers (the header itself the See all target): Stremio's More to continue
 *    (the rest of Continue watching), New episodes (P3), My List (a poster grid, Movies | Series, a
 *    sort menu), Coming up (P4), Watched (P41) and favourite TV channels; IPTV's More to continue,
 *    favourite channels (P71), My List, recent channels, Watched and the Guide / Multi-view card.
 *  - W6-DLVISIBLE: Downloads FIRST, always: up to four of this profile's downloads live (running
 *    ones' percent and speed or why they wait, a failed one's reason with Retry, a finished one's
 *    art and Play), the line with the failed and paused counts first, See all; with none, one
 *    compact "Downloads · nothing yet" line. Its numbers move at most ~2 a second and only while
 *    the tab is shown (a hidden tab collects nothing); they never rebuild the rest of the page.
 *
 * A section shows only when it has something; loading shows the shapes of what comes (the card's
 * shape first); a library with nothing at all says so with one action (an IPTV one keeps its tools
 * card under the message). Sections update in place (keys by url), rows keep their scroll place
 * across a refresh, a fold and process death, and the sections on screen rise in on the first fill.
 *
 * The page is preloaded hidden behind Home at start: its Compose view is GONE until it is first
 * shown, so nothing is composed or loaded (no picture asked for) and it never takes connections
 * from Home's first screen. The episode feed is asked once the page is up, never on a loading-curtain
 * path.
 *
 * Lumora (docs/DESIGN_IDENTITY.md "As built" C, E, M.7, O.5): a STILL field in the last title palette
 * the app showed sits behind the page, the page's M3 scheme follows that palette (LumoraTheme reads
 * the activity's LumenHost), the Continue card wears its own title's. Long-press menus are the app's one M3E menu (LumoraOverlay.menuAt, ItemActions' look) at a still copy of the item's spot; notices are the page's own M3
 * snackbar (R1-10's "N titles were removed from My List on another device", Undo for reminders and
 * Mark seen).
 *
 * The page draws its own title ([OwnHeaderPage]): LibraryScreen reports where "Library" sits and how
 * far the page has scrolled (MainActivity.onOwnTitle), so the shell's resting top fade ends above
 * the title instead of veiling it, and the band comes in behind the strip as the page goes under it.
 */
class LibraryFragment : Fragment(), MainActivity.Section, OwnHeaderPage {

    private data class Profile(val id: Long, val stremio: Boolean)

    /** What the time-dependent and settings-dependent labels depend on (read again on resume). */
    private data class Look(val hideSpoilers: Boolean, val day: Long)

    /** One emission of everything the page is built from. */
    private data class Snapshot(
        val profile: Profile,
        val resume: List<WatchProgressEntity>,
        val movies: List<ChannelEntity>,
        val series: List<ChannelEntity>,
        val live: List<ChannelEntity>,
        val recent: List<ChannelEntity>,
        val history: List<HistoryEntry>,
        val feed: FeedState?,
        /** The profile has at least one download (the Downloads section then counts as content). */
        val hasDownloads: Boolean = false,
    )

    private sealed interface State {
        /** No playlist and no Stremio profile at all. */
        data object NoPlaylist : State
        /** Nothing chosen yet (the playlist table hasn't answered). */
        data object Waiting : State
        /** [profile]'s data is on its way. */
        data class Loading(val profile: Profile) : State
        /**
         * [sections] to show; [hasContent] false: the library is empty (downloads count: a profile
         * with only downloads has content). [kept]: the sections that stay with an empty library's
         * message ([LibraryRules.keptWhenEmpty]: Downloads' "nothing yet" line, IPTV's tools card).
         */
        data class Ready(
            val profile: Profile,
            val sections: List<LibrarySection>,
            val hasContent: Boolean,
            val kept: List<LibrarySection> = emptyList(),
        ) : State
    }

    private enum class Shown { NOTHING, SKELETON, CONTENT, MESSAGE }

    private val shell get() = requireActivity() as MainActivity
    private val ui = LibraryUi()

    /** My List's kind (Movies / Series); null: films first. Kept across a fold. */
    private val myListKind = MutableStateFlow<String?>(null)
    /** My List's order (Library's sort menu), kept in the settings. */
    private val myListSort = MutableStateFlow(MyListSort.RECENT)
    /** The one state of it shown (null: all). Kept across a fold. */
    private val myListState = MutableStateFlow<ListState?>(null)

    private class ListPick(val kind: String?, val sort: MyListSort, val state: ListState?, val states: Map<String, ListState>)
    private val look = MutableStateFlow(Look(hideSpoilers = false, day = 0L))

    /**
     * Films' release years for the Continue card's line ("Movie · 2026"), by url, read from the
     * profile's saved metas (memory or disk, never the network). Shared with Home's Continue card.
     */
    private val filmYears = FilmYears()

    private var shown = Shown.NOTHING
    /**
     * No title on the page: a whole-page message, or the empty library's sections (its empty state
     * in the list, with Downloads / the tools around it). It wears the art-less look ([showLastArt]).
     */
    private var artless = false
    /** The profile whose sections (or loading shapes) are on the page. */
    private var shownProfile: Profile? = null
    private var messageKey: String? = null
    /** The episode feed was asked since the page last came into view. */
    private var feedAsked = false
    private var feedJob: Job? = null
    /** The first fill came while the page was hidden: its entrance plays when it is first shown. */
    private var entranceOnShow = false

    /** Lumora: the last title palette the activity's LumenHost showed (not the system one). */
    private var lastArt: ArtPalette? = null

    /** The bold pass ("As built" O.5): a STILL field (a calm page: no drift) in the last title palette. */
    private var field: BreathingField? = null

    /** The tab is on screen (not hidden behind another tab): the Downloads section only follows its downloads then. */
    private val shownNow = MutableStateFlow(false)

    private val host = object : LibraryHost {
        override fun openLocal() = startActivity(com.fahadali.lumora.ui.local.LocalVideosActivity.intent(requireContext()))

        override fun openHub(tab: HubTab) {
            val pid = shownProfile?.id ?: return
            startActivity(HistoryActivity.intent(requireContext(), pid, tab))
        }

        override fun openTile(tile: LibraryTile) = onTileTap(tile)
        override fun longPressTile(tile: LibraryTile, anchor: String) = onTileLongPress(tile, anchor)
        override fun seeAll(key: String) = openSeeAll(key)
        override fun pickMyList(kind: String) {
            myListKind.value = kind
        }
        override fun sortMyList(sort: MyListSort) {
            myListSort.value = sort
            requireContext().app.settings.prefs.edit().putString(KEY_MY_LIST_SORT, sort.name).apply()
        }
        override fun pickListState(state: ListState?) {
            myListState.value = state
        }
        override fun openDownloads() {
            startActivity(DownloadsActivity.intent(requireContext()))
        }
        override fun downloadTap(id: String) = onDownloadTap(id)
        override fun downloadAction(id: String) = onDownloadAction(id)
        override fun openTool(tool: Int) {
            when (tool) {
                LibraryHost.TOOL_GUIDE -> shell.select(R.id.nav_guide)
                else -> shell.openMultiView()
            }
        }
        override fun isTicked(ch: ChannelEntity): Boolean =
            requireContext().app.watchedFor(ch.playlistId).isWatched(ch.url)
        override fun messageAction(key: String) = onMessageAction(key)
        override fun warm(tile: LibraryTile) = warmTile(tile)
        override fun downloadsOnScreen(onScreen: Boolean) {
            // Only while this tab is the page on screen (the pill checks the section itself).
            (activity as? MainActivity)?.setPageShowsDownloads(R.id.nav_library, onScreen)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        myListKind.value = savedInstanceState?.getString(STATE_MY_LIST)
        myListState.value = savedInstanceState?.getString(STATE_MY_LIST_STATE)?.let { n -> ListState.entries.firstOrNull { it.name == n } }
        myListSort.value = MyListSort.of(requireContext().app.settings.prefs.getString(KEY_MY_LIST_SORT, null))
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = FrameLayout(ctx)
        field = BreathingField(ctx).also { f ->
            f.still = true
            f.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            f.isVisible = LumoraPrefs.livingArt(ctx)
            root.addView(f, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        root.addView(ComposeView(ctx).apply {
            // An id of its own: the list's scroll and each row's come back after a fold.
            id = R.id.m3l_library_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { LumoraTheme { LibraryScreen(ui, host) } }
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The floating tab bar's room under the list: a probe that padForFloatingBar keeps padded
        // (the same rule every View list of the shell uses), read into the page.
        val probe = View(ctx)
        root.addView(probe, FrameLayout.LayoutParams(0, 0))
        probe.padForFloatingBar(shell.floatingBar)
        probe.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (ui.bottomPadPx != v.paddingBottom) ui.bottomPadPx = v.paddingBottom }
        root.viewTreeObserver.addOnGlobalLayoutListener { if (ui.bottomPadPx != probe.paddingBottom) ui.bottomPadPx = probe.paddingBottom }
        // Edge to edge: the title sits under the status bar (the insets go on to the page untouched).
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            ui.topInsetPx = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            insets
        }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        ui.livingArt = LumoraPrefs.livingArt(ctx)
        look.value = currentLook()
        viewLifecycleOwner.followWatchedTicks(ctx.app.watchedStores) { ui.ticks++ }
        // Shown on screen at once (a fold, a restore): the last palette, without a fade.
        if (!isHidden) showLastArt(animate = false)
        shownNow.value = !isHidden
        // The Downloads section as things stand now (no frame of it empty while the first sample comes).
        if (shell.listsReady) shell.activePlaylist.value?.id?.let { id ->
            val dl = ctx.app.downloads
            ui.downloads = libraryDownloads(dl.items.value.filter { Downloads.isFor(it, id) }, dl.speeds.value)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The title's line: whose library it is, once there is more than one to tell apart ("Me" under every title
                // of the only profile said nothing).
                launch {
                    combine(shell.activePlaylist, requireContext().app.repository.observePlaylists()) { p, all -> p?.name?.takeIf { all.size > 1 } }
                        .distinctUntilChanged()
                        .collect { ui.subtitle = it }
                }
                launch {
                    @OptIn(ExperimentalCoroutinesApi::class)
                    shell.activePlaylist.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
                        if (id == null) flowOf(emptyMap()) else HubTab.counts(requireContext().app.repository, id)
                    }.collect { ui.hub = it }
                }
                launch {
                    // R1-10 (B13): a refresh's Library pull may have taken titles out of My List
                    // (removed on another device): said once, when the refresh is through.
                    combine(shell.activePlaylist, shell.refreshing) { p, busy -> p?.id to (p != null && p.id in busy) }
                        .distinctUntilChanged()
                        .collect { (_, busy) -> if (!busy) announceRemovals() }
                }
                launch {
                    // The last title palette shown anywhere in the activity (a StateFlow: its
                    // current value on every start, compared, never dropped).
                    LumenHost.of(requireActivity()).palette.collect { p ->
                        if (p.source != ArtPalette.Source.SYSTEM && p !== lastArt) {
                            lastArt = p
                            if (!isHidden) showLastArt(animate = true)
                        }
                    }
                }
                // This profile's downloads, live, at most ~2 a second, and ONLY while the tab is
                // shown: a hidden tab collects nothing (W6-DLVISIBLE). A change of state shows at once.
                launch {
                    combine(shownNow, shell.activePlaylist.map { it?.id }) { shown, id -> if (shown) id else null }
                        .distinctUntilChanged()
                        .flatMapLatest { id -> if (id == null) emptyFlow() else liveDownloads(id) }
                        .collect { ui.downloads = it }
                }
                states().collect { render(it) }
            }
        }
    }

    /** [profileId]'s downloads as the section shows them, sampled ([LumoraDownloadTicks]). */
    private fun liveDownloads(profileId: Long): Flow<LibraryDownloads> {
        val dl = requireContext().app.downloads
        val mine = combine(dl.items, dl.speeds, dl.metered, dl.wifiOnly) { items, speeds, metered, wifiOnly ->
            Triple(items.filter { Downloads.isFor(it, profileId) }, speeds, metered && wifiOnly)
        }
        return LumoraDownloadTicks.sampled(mine) { (items, _, hold) -> items.map { listOf(it.id, it.state, it.errorKind, it.wifiOverride) } to hold }
            .map { (items, speeds, _) -> libraryDownloads(items, speeds) }
            .distinctUntilChanged()
    }

    /**
     * The Downloads section from this profile's [items] ([speeds]: bytes a second, live): the line
     * (failed and paused first), up to [LibraryRules.DOWNLOAD_ROWS] rows in words.
     */
    private fun libraryDownloads(items: List<DownloadItem>, speeds: Map<String, Long>): LibraryDownloads {
        val ctx = requireContext()
        val dl = ctx.app.downloads
        val summary = LibraryRules.downloads(items) { dl.waitsForWifi(it) }?.let { downloadsText(it) }
        val rows = LibraryRules.downloadRows(items).map { d -> downloadRow(d, speeds[d.id]) }
        return LibraryDownloads(items.size, summary, rows)
    }

    /** One Downloads row: its title in the phone's copy, what it is doing in a few words, its picture. */
    private fun downloadRow(d: DownloadItem, speed: Long?): LibraryDownloadRow {
        val ctx = requireContext()
        val dl = ctx.app.downloads
        val ep = Downloads.episodeOf(d)
        val show = d.showTitle?.trim()?.takeIf { it.isNotBlank() } ?: d.title.substringBefore(" · ").trim().takeIf { ep != null && it.isNotBlank() }
        val title = if (ep != null && show != null) getString(R.string.r3_home_episode_line, show, CineCopy.episode(ctx, ep.second, ep.third)) else d.title
        val waiting = dl.waitsForWifi(d)
        fun size(v: Long) = android.text.format.Formatter.formatShortFileSize(ctx, v.coerceAtLeast(0))
        val line = when (d.state) {
            DownloadItem.State.RUNNING -> LumoraDownloadText.progressLine(ctx, d, speed, sizes = false)
            DownloadItem.State.QUEUED -> DownloadText.waiting(ctx, dl, d) ?: getString(R.string.download_queued)
            DownloadItem.State.PAUSED -> getString(
                R.string.download_paused,
                if (d.total > 0) getString(R.string.download_of, size(d.done), size(d.total)) else size(d.done),
            )
            DownloadItem.State.FAILED -> LumoraDownloadText.shortReason(ctx, d)
            // The real size (what arrived), never the addon's claim.
            DownloadItem.State.DONE -> listOfNotNull(
                getString(R.string.downloaded),
                d.total.takeIf { it > 0 }?.let { size(it) },
            ).joinToString(LumoraDownloadText.SEP)
        }
        val poster = d.poster?.takeIf { it.isNotBlank() }
        val still = d.still?.takeIf { it.isNotBlank() }
        return LibraryDownloadRow(
            id = d.id,
            title = title,
            line = line,
            art = poster ?: still,
            wide = poster == null && still != null,
            glowKey = PaletteStore.keyFor(d.key),
            poster = poster,
            state = d.state,
            progress = if (d.total > 0) d.progress else null,
            moving = d.state == DownloadItem.State.RUNNING,
            waiting = waiting,
            chooseSource = d.needsNewSource,
            description = getString(R.string.dlv_lib_row_desc, title, line),
        )
    }

    /**
     * A Downloads row tapped: a finished one plays as the title (its file gone: says so); any other
     * opens Downloads at it (a failed one that needs another source: Choose another source is there).
     * On the download as it is NOW, not the sampled row.
     */
    private fun onDownloadTap(id: String) {
        val d = requireContext().app.downloads.get(id) ?: return
        if (d.state == DownloadItem.State.DONE) playDownload(d) else openDownloadsAt(id)
    }

    /**
     * A Downloads row's button: pause a running one, resume a paused one, Download now (on mobile
     * data: the button says it), Retry a failed one ([DownloadItem.canRetry]) or open Downloads at it
     * to choose another source ([DownloadItem.needsNewSource]); a finished one plays.
     */
    private fun onDownloadAction(id: String) {
        val dl = requireContext().app.downloads
        val d = dl.get(id) ?: return
        when {
            d.state == DownloadItem.State.DONE -> playDownload(d)
            d.state == DownloadItem.State.FAILED -> if (d.needsNewSource) openDownloadsAt(id) else dl.resume(id)
            dl.waitsForWifi(d) -> {
                dl.downloadNow(id)
                snack(getString(R.string.r2dl_downloading_mobile))
            }
            d.state == DownloadItem.State.PAUSED -> dl.resume(id)
            else -> dl.pause(id)
        }
    }

    private fun playDownload(d: DownloadItem) {
        if (!com.fahadali.lumora.ui.downloads.DownloadPlayback.play(requireActivity(), d)) {
            snack(getString(R.string.dlv_missing), getString(R.string.download_view)) { openDownloadsAt(d.id) }
        }
    }

    /** Downloads, at download [id] (scrolled to it, lit up). */
    private fun openDownloadsAt(id: String) {
        startActivity(DownloadsActivity.intent(requireContext()).putExtra(EXTRA_ITEM_ID, id))
    }

    /**
     * R1-10 (B13): when the last Library pull took titles out of My List because another device
     * removed them there ([com.fahadali.lumora.data.PlaylistRepository.lastLibraryRemovals]), one
     * notice says so ("2 titles were removed from My List on another device"), once per pull: what
     * was said is kept as (count, the playlist's updatedAt, which every refresh moves on). Only on
     * the Library page on show, never while the refresh (and its pull) is still running, and only
     * for a profile signed in to Stremio (no pull runs otherwise: an old count isn't news).
     */
    private fun announceRemovals() {
        if (view == null || isHidden || !isResumed) return
        val p = shell.activePlaylist.value?.takeIf { it.isStremio } ?: return
        if (p.id in shell.refreshing.value) return
        val app = requireContext().app
        if (app.stremioFor(p.id).accountEmail == null) return
        val count = app.repository.lastLibraryRemovals(p.id)
        if (count <= 0) return
        val prefs = app.settings.prefs
        val key = KEY_REMOVALS_SAID + p.id
        val stamp = "$count:${p.updatedAt}"
        if (prefs.getString(key, null) == stamp) return
        prefs.edit().putString(key, stamp).apply()
        snack(resources.getQuantityString(R.plurals.r1_data_library_removed, count, count))
    }

    /** A notice at the foot of the page (its M3 snackbar). */
    private fun snack(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        if (view == null) return
        ui.snack(viewLifecycleOwner.lifecycleScope, text, action, onAction)
    }

    override fun onResume() {
        super.onResume()
        // Settings › Hide spoilers may have changed, or a day gone by ("Today", "Out yesterday").
        look.value = currentLook()
        ui.livingArt = LumoraPrefs.livingArt(requireContext())
        view?.post { announceRemovals() }
    }

    override fun onStop() {
        super.onStop()
        feedAsked = false
    }

    /** Glide: seen beside another page. Its entrance would play a second time on landing. */
    override fun onPeek() {
        entranceOnShow = false
        view?.let { v -> ViewCompat.getRootWindowInsets(v)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top }
            ?.takeIf { it > 0 }?.let { ui.topInsetPx = it }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        shownNow.value = !hidden && view != null
        if (hidden) {
            feedAsked = false
            ui.menu = null
            // The long-press menu is an overlay at the tile's spot: it goes with the page.
            (activity as? androidx.activity.ComponentActivity)?.let { LumoraOverlay.dismiss(it, LumoraOverlay.MENU_TAG) }
            // A hidden page clears its owner (B.8).
            lumenHost()?.clear(this)
            return
        }
        showLastArt(animate = true)
        look.value = currentLook()
        // The status bar's height as the window has it now (the title never starts under it, in
        // any state of the page): the listener only hears a dispatch, and none may come on a show.
        view?.let { v -> ViewCompat.getRootWindowInsets(v)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top }
            ?.takeIf { it > 0 }?.let { ui.topInsetPx = it }
        if (entranceOnShow) {
            entranceOnShow = false
            ui.entrance = SystemClock.uptimeMillis()
        }
        askFeedOnce()
        view?.post { announceRemovals() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        myListKind.value?.let { outState.putString(STATE_MY_LIST, it) }
        myListState.value?.let { outState.putString(STATE_MY_LIST_STATE, it.name) }
    }

    override fun scrollToTop() {
        ui.scrollTop++
    }

    override fun onDestroyView() {
        // No section of this page on screen any more: the pill may show over the next one.
        (activity as? MainActivity)?.setPageShowsDownloads(R.id.nav_library, false)
        field = null
        shown = Shown.NOTHING
        artless = false
        shownProfile = null
        messageKey = null
        resumeMemo = null
        ui.view = LibraryView.Nothing
        ui.menu = null
        super.onDestroyView()
    }

    // ── Lumora ──

    /** The activity's LumenHost while the activity lives (never made again for one going away). */
    private fun lumenHost(): LumenHost? {
        val act = activity ?: return null
        if (!act.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return null
        return LumenHost.of(act)
    }

    /**
     * The page keeps the last title palette the app showed (decision 7: no drift here, but the page
     * keeps the title's colours). Nothing known yet: the owner is cleared.
     */
    private fun showLastArt(animate: Boolean) {
        val lumen = lumenHost() ?: return
        // A page with no title on it (the empty library, no playlist) wears Lumora's graphite, the
        // no-art seed every art-less page takes (round 3 critics: the empty page in the last hero's
        // navy and sky blue read as One UI blue next to Search). The colours come back with titles.
        // The empty library drawn as sections (kept Downloads / tools around its empty state) is
        // art-less too (round 1 critics: it kept the last title's purple chrome over its field).
        val p = lastArt.takeIf { !artless }
        if (p == null) lumen.clear(this) else lumen.show(p, owner = this, animate = animate)
        val f = field ?: return
        val living = LumoraPrefs.livingArt(f.context)
        ui.livingArt = living
        if (f.isVisible != living) f.isVisible = living
        if (living) {
            val backdrop = p?.let { backdropKeyUrl(it.key, it.source) }?.let { TitleArt.backdrop(it) }
            f.show(p, backdrop, null, animate)
        }
    }

    /** The Stremio key of a palette's title (a film's or a show's), to find its backdrop; null for a mood or the system. */
    private fun backdropKeyUrl(key: String, source: ArtPalette.Source): String? {
        if (source == ArtPalette.Source.MOOD || source == ArtPalette.Source.SYSTEM) return null
        val type = key.substringBefore(':', "")
        val id = key.substringAfter(':', "")
        if (id.isEmpty() || (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES)) return null
        return Stremio.key(type, id)
    }

    private fun currentLook() = Look(
        hideSpoilers = requireContext().app.settings.hideSpoilers,
        day = EpisodePages.localDay(System.currentTimeMillis()),
    )

    // ── Data ──

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun states(): Flow<State> {
        val ctx = requireContext()
        val profiles = combine(
            shell.activePlaylist.map { p -> p?.let { Profile(it.id, it.isStremio) } },
            shell.hasNoPlaylists,
        ) { p, none -> p to none }.distinctUntilChanged()
        return profiles.flatMapLatest { (p, none) ->
            if (p == null) {
                flowOf(if (none) State.NoPlaylist else State.Waiting)
            } else {
                // The bells of Coming up follow reminders set or cancelled anywhere (the title page,
                // the calendar, one that fired).
                val reminders = if (p.stremio) EpisodeReminders.changes(ctx) else flowOf(Unit)
                val states = ctx.app.repository.observeListStates(p.id).onStart { emit(emptyMap()) }
                val myListPick = combine(myListKind, myListSort, myListState, states) { kind, sort, state, all -> ListPick(kind, sort, state, all) }
                val ready: Flow<State> = combine(snapshots(p), myListPick, look, reminders, filmYears.years) { s, pick, l, _, y -> build(s, pick, l, y) }
                ready.onStart { emit(State.Loading(p)) }
            }
        }
    }

    /**
     * Everything for [p], in one emission. The history file and the feed's stored copy are read off
     * the main thread: the first emission waits a moment for each (so their rows don't pop in a
     * frame after the rest), never longer than [FIRST_WAIT_MS].
     */
    private fun snapshots(p: Profile): Flow<Snapshot> {
        val app = requireContext().app
        val repo = app.repository
        val history = repo.history(p.id)
        val historyFlow: Flow<List<HistoryEntry>> = flow {
            withTimeoutOrNull(FIRST_WAIT_MS) { history.ready.first { it } }
            emitAll(history.entries)
        }
        val feedFlow: Flow<FeedState?> = if (!p.stremio) flowOf(null) else {
            val feed = EpisodeFeeds.of(app, p.id)
            flow {
                withTimeoutOrNull(FIRST_WAIT_MS) { feed.state.first { it != null } }
                emitAll(feed.state)
            }
        }
        // (W6-DLVISIBLE: the Downloads section follows its downloads on its own, liveDownloads, not
        // through these snapshots: a percent never rebuilds the page.) Only whether the profile has
        // any download comes through here: a library of downloads alone is not an empty library.
        val dl = app.downloads
        val hasDownloads: Flow<Boolean> = dl.items.map { all -> all.any { Downloads.isFor(it, p.id) } }.distinctUntilChanged()
        val historyAndDownloads = combine(historyFlow, hasDownloads) { h, d -> h to d }
        val favorites = combine(
            repo.observeMyList(p.id, Kind.MOVIE),
            repo.observeMyList(p.id, Kind.SERIES),
            repo.observeFavoriteRow(p.id, Kind.LIVE),
        ) { movies, series, live -> Triple(movies, series, live) }
        // Stremio has no recent channels (its TV channels aren't zapped like a playlist's).
        val recent: Flow<List<ChannelEntity>> = if (p.stremio) flowOf(emptyList()) else repo.observeRecentChannels(p.id)
        return combine(
            repo.observeContinueWatchingAll(p.id),
            favorites,
            recent,
            historyAndDownloads,
            feedFlow,
        ) { resume, (movies, series, live), rec, (hist, downloads), f ->
            Snapshot(p, resume, movies, series, live, rec, hist, f, downloads)
        }.distinctUntilChanged()
    }

    /** The sections, in LibraryRules' order, each only when it has something. */
    private fun build(s: Snapshot, pick: ListPick, look: Look, years: Map<String, String>): State.Ready {
        val now = System.currentTimeMillis()
        val today = startOfToday()
        val feed = s.feed?.takeIf { it.available }
        val newByShow = feed?.newByShow.orEmpty()
        val resume = resumeTiles(s.resume, newByShow, look.hideSpoilers)
        val sections = ArrayList<LibrarySection>()
        val present = HashSet<LibraryRules.Section>()
        val kept = ArrayList<LibrarySection>()
        for (kind in LibraryRules.order(s.profile.stremio)) {
            val section: LibrarySection? = when (kind) {
                // The most recent Continue-watching entry, as the page's one big card.
                LibraryRules.Section.CARD -> resume.firstOrNull()?.let { tile ->
                    LibrarySection.ContinueCard(continueCard(s.profile, tile, newByShow, look, years))
                }
                // The rest of Continue watching, a row of wide cards under it (gone when empty).
                LibraryRules.Section.CONTINUE -> {
                    val more = resume.drop(1)
                    if (more.isEmpty()) null else LibrarySection.Row(
                        LibrarySection.KEY_CONTINUE, getString(R.string.cine_lib_more_to_continue),
                        more, seeAll = false,
                    )
                }
                LibraryRules.Section.NEW -> {
                    val cards = LibraryRules.newEpisodeCards(newByShow)
                    if (cards.isEmpty()) null else LibrarySection.Row(
                        LibrarySection.KEY_NEW, getString(R.string.r2e_new_title),
                        cards.map { (ep, count) -> newTile(ep, count, look, now) }, seeAll = true,
                        subtitle = newSubtitle(newByShow, today),
                    )
                }
                LibraryRules.Section.MY_LIST -> myList(s, pick, newByShow)
                LibraryRules.Section.COMING_UP -> feed?.let { f ->
                    val exclude = newByShow.values.flatten().mapTo(HashSet()) { it.episodeKey }
                    val eps = LibraryRules.comingUp(f.upcoming, today, exclude)
                    if (eps.isEmpty()) null else LibrarySection.Row(
                        LibrarySection.KEY_COMING_UP, getString(R.string.r2e_calendar_title),
                        eps.map { upcomingTile(s.profile.id, it, look, now) }, seeAll = true,
                        subtitle = getString(
                            if (LibraryRules.comingUpWithinWeek(eps, today)) R.string.cine_lib_next_7_days
                            else R.string.cine_lib_next_weeks
                        ),
                    )
                }
                LibraryRules.Section.WATCHED -> {
                    val watched = LibraryRules.watched(s.history)
                    if (watched.isEmpty()) null else LibrarySection.Row(
                        LibrarySection.KEY_WATCHED, getString(R.string.r2l_watched),
                        watched.map { LibraryTile.Watched(it) }, seeAll = true,
                        subtitle = getString(R.string.cine_lib_recently_finished),
                    )
                }
                LibraryRules.Section.FAV_CHANNELS -> if (s.live.isEmpty()) null else LibrarySection.Row(
                    LibrarySection.KEY_FAV_CHANNELS, getString(R.string.home_fav_channels),
                    s.live.map { LibraryTile.Channel(it, favorite = true) }, seeAll = true,
                    subtitle = getString(R.string.cine_lib_live_tv),
                )
                LibraryRules.Section.RECENT -> {
                    val recent = s.recent.filter { it.kind == Kind.LIVE }.take(LibraryRules.RECENT_MAX)
                    if (recent.isEmpty()) null else LibrarySection.Row(
                        LibrarySection.KEY_RECENT, getString(R.string.home_recent_channels),
                        recent.map { LibraryTile.Channel(it) }, seeAll = false,
                        subtitle = getString(R.string.cine_lib_live_tv),
                    )
                }
                // Always there, under the Continue card (its rows follow the downloads live: LibraryUi.downloads).
                LibraryRules.Section.DOWNLOADS -> LibrarySection.Downloads
                LibraryRules.Section.TOOLS -> LibrarySection.Tools(getString(R.string.tools))
            }
            if (section != null) {
                sections += section
                present += kind
                if (LibraryRules.keptWhenEmpty(kind)) kept += section
            }
        }
        return State.Ready(s.profile, sections, LibraryRules.hasContent(present, s.hasDownloads), kept)
    }

    /** The last Continue-watching tiles and what they were made from (by identity). */
    private var resumeMemo: ResumeMemo? = null

    private class ResumeMemo(
        val resume: List<WatchProgressEntity>,
        val newByShow: Map<String, List<FeedEpisode>>,
        val hideSpoilers: Boolean,
        val tiles: List<LibraryTile.Resume>,
    )

    /**
     * Continue watching, all of it, as Home's cards (ResumeLabels: the show's name, "S1 E3  ·  23m
     * left" in the phone's one copy, the picture), NEW EPISODE on a show that has one. With Hide spoilers on, an
     * Up next card shows its show's picture, never the episode's still (as on Home). The first is
     * the Continue card, the rest the More to continue row. Made again only when the resume
     * points, the new episodes or Hide spoilers changed, not on every download percent.
     */
    private fun resumeTiles(
        resume: List<WatchProgressEntity>,
        newByShow: Map<String, List<FeedEpisode>>,
        hideSpoilers: Boolean,
    ): List<LibraryTile.Resume> {
        resumeMemo?.let { m ->
            if (m.resume === resume && m.newByShow === newByShow && m.hideSpoilers == hideSpoilers) return m.tiles
        }
        val ctx = requireContext()
        // The phone's one copy on the line under each card: "S2 E8  ·  23m left" (the TV keeps
        // ResumeLabels' own "S2 · E8  ·  23 min left").
        val code = { season: Int, episode: Int -> CineCopy.episode(ctx, season, episode) }
        val left = { ms: Long -> CineCopy.timeLeft(ctx, ms) }
        val tiles = resume.mapIndexed { i, p ->
            val show = EpisodeFeed.showKeyOf(p.url)
            LibraryTile.Resume(
                p, i, ResumeLabels.of(ctx, p, newEpisode = false, hideSpoilers = hideSpoilers, episodeCode = code, timeLeft = left),
                newEpisode = show != null && !newByShow[show].isNullOrEmpty(),
            )
        }
        resumeMemo = ResumeMemo(resume, newByShow, hideSpoilers, tiles)
        return tiles
    }

    /**
     * My List: the kind asked for (or the one that has titles), Movies | Series only when both have
     * some, in the order picked ([MyListSort]); the grid shows the first of them, See all the rest.
     */
    private fun myList(s: Snapshot, pick: ListPick, newByShow: Map<String, List<FeedEpisode>>): LibrarySection.MyList? {
        val sort = pick.sort
        val kind = LibraryRules.myListKind(pick.kind, s.movies.isNotEmpty(), s.series.isNotEmpty()) ?: return null
        val both = s.movies.isNotEmpty() && s.series.isNotEmpty()
        val all = sort.order(if (kind == Kind.SERIES) s.series else s.movies)
        val states = all.mapNotNullTo(java.util.TreeSet<ListState>()) { pick.states[it.url] }.toList()
        // The last one of a state moved on: all of them again.
        val state = pick.state?.takeIf { it in states && states.size > 1 }
        val titles = if (state == null) all else all.filter { pick.states[it.url] == state }
        return LibrarySection.MyList(
            title = getString(R.string.my_list),
            // How many titles of the kind shown ("12 titles"), what See all opens.
            subtitle = resources.getQuantityString(R.plurals.cine_lib_titles, titles.size, titles.size),
            kind = kind,
            both = both,
            sort = sort,
            tiles = titles.map { ch ->
                val show = if (ch.kind == Kind.SERIES) EpisodeFeed.showKeyOf(ch.url) else null
                LibraryTile.Poster(ch, newEpisode = show != null && !newByShow[show].isNullOrEmpty())
            },
            total = titles.size,
            states = states.takeIf { it.size > 1 }.orEmpty(),
            state = state,
        )
    }

    /**
     * The Continue card's words for [tile] (docs 5.5): the chip ("Continue · 1h 51m left", "Up
     * next · S2 E9" or the accent "New episode · S2 E9"), the name (where there is no logo), the line
     * ("S2 E8 · The Winter Line", "Movie · 2026") and what is read out. An Up next / New episode
     * card's line is the episode's title, never under Hide spoilers (the chip names the episode).
     */
    private fun continueCard(
        profile: Profile,
        tile: LibraryTile.Resume,
        newByShow: Map<String, List<FeedEpisode>>,
        look: Look,
        years: Map<String, String>,
    ): LibraryCard {
        val p = tile.p
        val ctx = requireContext()
        val ep = ResumeLabels.episode(p)
        val code = ep?.let { (season, number) -> CineCopy.episode(ctx, season, number) }
        val lead = LibraryRules.cardLead(p, EpisodeFeed.showKeyOf(p.url)?.let { newByShow[it] })
        val left = LibraryRules.leftMs(p)
        val chip = when (lead) {
            LibraryRules.CardLead.CONTINUE -> left?.let { getString(R.string.cine_lib_chip_continue, CineCopy.timeLeft(ctx, it)) }
                ?: getString(R.string.cine_lib_chip_continue_plain)
            LibraryRules.CardLead.UP_NEXT -> code?.let { getString(R.string.cine_lib_chip_up_next, it) } ?: getString(R.string.up_next)
            LibraryRules.CardLead.NEW_EPISODE -> code?.let { getString(R.string.cine_lib_chip_new, it) } ?: getString(R.string.r2h_new_episode)
        }
        val episodeTitle = LibraryRules.episodeTitle(p)
        val line: String? = when {
            ep == null -> {
                val movie = getString(R.string.cine_lib_movie)
                val year = Titles.year(p.title.orEmpty()) ?: years[p.url] ?: run {
                    askYear(profile, p)
                    null
                }
                if (year != null) getString(R.string.cine_lib_line, movie, year) else movie
            }
            lead == LibraryRules.CardLead.CONTINUE ->
                if (code != null && episodeTitle != null) getString(R.string.cine_lib_line, code, episodeTitle) else code ?: episodeTitle
            else -> episodeTitle?.takeIf { !look.hideSpoilers }
        }
        val name = Titles.clean(tile.look.title).ifBlank { tile.look.title }
        // The time is read out in words, as on Home's card ("23m" read as letters): the chip as said.
        val saidChip = if (lead == LibraryRules.CardLead.CONTINUE) {
            left?.let { getString(R.string.cine_lib_chip_continue_spoken, CineCopy.timeLeftSpoken(ctx, it)) } ?: chip
        } else chip
        // "The Bear, S2 E8 · Forks, Continue, 23 minutes left, resume".
        val shown = listOfNotNull(name.takeIf { it.isNotBlank() }, line, saidChip)
            .reduce { a, b -> getString(R.string.r2l_card_desc, a, b) }
        val description = getString(
            if (lead == LibraryRules.CardLead.CONTINUE) R.string.cine_lib_card_desc_resume else R.string.cine_lib_card_desc_play,
            shown,
        )
        return LibraryCard(
            tile = tile, name = name, logo = TitleArt.logo(p.url), chip = chip,
            accent = lead == LibraryRules.CardLead.NEW_EPISODE, line = line, description = description,
        )
    }

    /**
     * A Stremio film's release year for the card's line ([FilmYears]: the profile's saved meta,
     * never the network). It arrives through [FilmYears.years], so the line goes from "Movie" to
     * "Movie · 2026" in place (a payload rebind; nothing moves).
     */
    private fun askYear(profile: Profile, p: WatchProgressEntity) {
        if (!profile.stremio) return
        filmYears.ask(lifecycleScope, requireContext().app, profile.id, p.url)
    }

    /** "3 new this week" when every new episode is from the last 7 days, else "5 new episodes". */
    private fun newSubtitle(newByShow: Map<String, List<FeedEpisode>>, today: Long): String? {
        val count = LibraryRules.newCount(newByShow, today - (LibraryRules.WEEK_DAYS - 1) * LibraryRules.DAY_MS)
        if (count.total <= 0) return null
        val plural = if (count.allThisWeek) R.plurals.cine_lib_new_this_week else R.plurals.cine_lib_new_episodes
        return resources.getQuantityString(plural, count.total, count.total)
    }

    /**
     * A New episodes card: the episode's still (the show's backdrop under Hide spoilers: a still
     * can give it away), the show's logo on it, "S2 E8 · Out yesterday" (or "· 3 new episodes").
     */
    private fun newTile(ep: FeedEpisode, count: Int, look: Look, now: Long): LibraryTile.Episode {
        val what = CineCopy.episode(requireContext(), ep.season, ep.episode)
        val extra = if (count > 1) resources.getQuantityString(R.plurals.r2e_new_count, count, count) else EpisodePages.outText(requireContext(), ep.releasedMs, now)
        val line = "$what · $extra"
        return LibraryTile.Episode(
            ep = ep, upcoming = false, count = count,
            art = episodeArt(ep, look),
            poster = ep.poster?.takeIf { it.isNotBlank() },
            logo = ep.logo?.takeIf { it.isNotBlank() } ?: TitleArt.logo(ep.showKey),
            line = line, pill = "", accent = true, reminder = false, out = true,
            description = getString(R.string.r2l_new_card_desc, ep.showName, getString(R.string.r2k_badge_new_episode), line),
        )
    }

    /** A Coming up card: the date pill ("Today" / "Out now" in the accent), "S5 · E1 · title", the bell. */
    private fun upcomingTile(profileId: Long, ep: FeedEpisode, look: Look, now: Long): LibraryTile.Episode {
        val today = EpisodePages.localDay(now)
        val day = EpisodePages.localDay(ep.releasedMs)
        val out = ep.releasedMs <= now
        val (pill, accent) = when {
            out -> getString(R.string.r2e_out_now) to true
            day == today -> getString(R.string.r2e_today) to true
            day == today + 1 -> getString(R.string.r2e_tomorrow) to false
            else -> EpisodePages.dayText(requireContext(), ep.releasedMs) to false
        }
        val reminder = !out && EpisodeReminders.isSet(requireContext(), profileId, ep.videoId)
        val line = episodeLine(ep, look.hideSpoilers)
        val description = getString(R.string.r2l_new_card_desc, ep.showName, pill, line).let {
            if (reminder) getString(R.string.r2l_card_desc, it, getString(R.string.r2l_reminder_set_desc)) else it
        }
        return LibraryTile.Episode(
            ep = ep, upcoming = true, count = 1,
            art = episodeArt(ep, look),
            poster = ep.poster?.takeIf { it.isNotBlank() },
            logo = ep.logo?.takeIf { it.isNotBlank() } ?: TitleArt.logo(ep.showKey),
            line = line, pill = pill, accent = accent, reminder = reminder, out = out,
            description = description,
        )
    }

    /**
     * A Coming up card's line in the phone's one copy: "S5 E1 · Pilot", or "S5 E1" alone under Hide
     * spoilers or without a title (EpisodePages.episodeLine's rule, CineCopy's code).
     */
    private fun episodeLine(ep: FeedEpisode, hideSpoilers: Boolean): String {
        val code = CineCopy.episode(requireContext(), ep.season, ep.episode)
        return if (!hideSpoilers && ep.title.isNotBlank()) getString(R.string.r3_home_episode_line, code, ep.title) else code
    }

    /** The still first (not under Hide spoilers), then the show's backdrop; the poster is the adapter's last try. */
    private fun episodeArt(ep: FeedEpisode, look: Look): List<String> = listOfNotNull(
        ep.still?.takeIf { !look.hideSpoilers && it.isNotBlank() },
        TitleArt.backdrop(ep.showKey)?.takeIf { it.isNotBlank() },
    ).distinct()

    /**
     * "1 failed · 1 paused · 2 downloading (45%)", "1 downloading (40%) · 2 waiting for Wi-Fi",
     * "3 downloaded · 1 waiting for Wi-Fi", "3 downloaded", or "2 downloads"
     * ([LibraryRules.downloadsParts]: the failed and paused counts first, at most three parts,
     * W6-DLVISIBLE). Count first in every part, as the shell's pill ("2 downloading · 41%"); the
     * percent in brackets belongs to the running ones, not a part of its own.
     */
    private fun downloadsText(d: LibraryRules.DownloadsSummary): String =
        LibraryRules.downloadsParts(d).map { part ->
            when (part) {
                LibraryRules.DownloadsPart.FAILED -> resources.getQuantityString(R.plurals.dlv_lib_failed, d.failed, d.failed)
                LibraryRules.DownloadsPart.PAUSED -> resources.getQuantityString(R.plurals.dlv_lib_paused, d.paused, d.paused)
                LibraryRules.DownloadsPart.ACTIVE -> resources.getQuantityString(R.plurals.dlr1_lib_downloading, d.active, d.active, d.percent)
                LibraryRules.DownloadsPart.WAITING -> resources.getQuantityString(R.plurals.r3_home_downloads_waiting_wifi, d.waiting, d.waiting)
                LibraryRules.DownloadsPart.DONE -> resources.getQuantityString(R.plurals.r2l_downloads_done, d.done, d.done)
                LibraryRules.DownloadsPart.SAVED -> resources.getQuantityString(R.plurals.r2l_downloads_saved, d.total, d.total)
            }
        }.reduce { a, b -> getString(R.string.r3_home_downloads_pair, a, b) }

    private fun startOfToday(): Long {
        val zone = ZoneId.systemDefault()
        return LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    // ── Showing it ──

    /**
     * The newest [s] on the page. A page warming up hidden behind Home asks for nothing: its Compose
     * view is GONE (nothing is composed or loaded until it is shown).
     */
    private fun render(s: State) {
        if (view == null) return
        when (s) {
            State.NoPlaylist -> showMessage(
                MESSAGE_NO_PLAYLIST, getString(R.string.no_playlists), getString(R.string.no_playlists_hint),
                getString(R.string.add_playlist), playlist = true,
            )
            State.Waiting -> if (shown == Shown.NOTHING) showSkeleton(stremio = true, profileId = null)
            is State.Loading -> {
                // Back from the background, the same profile: what is shown (the sections, or the
                // empty library) stays until the data is in; no loading shapes flash.
                val same = shownProfile == s.profile && shown != Shown.NOTHING && messageKey != MESSAGE_NO_PLAYLIST
                if (!same) {
                    switchProfile(s.profile)
                    showSkeleton(s.profile.stremio, s.profile.id)
                }
            }
            is State.Ready -> {
                switchProfile(s.profile)
                when {
                    s.hasContent -> showContent(s.profile, s.sections)
                    // An empty IPTV library still has its Guide / Multi-view card: the message goes
                    // in the list, the card under it (R2-10's follow-up), not over the whole page.
                    s.kept.isNotEmpty() -> showContent(s.profile, emptySections(s))
                    else -> showEmptyLibrary(s.profile)
                }
            }
        }
    }

    /** Another profile: the page starts at its top, nothing remembered of the old one's place. */
    private fun switchProfile(p: Profile) {
        val old = shownProfile
        shownProfile = p
        if (old == null || old == p) return
        shown = Shown.NOTHING
        feedAsked = false
        ui.menu = null
        ui.jumpTop++
    }

    private fun showSkeleton(stremio: Boolean, profileId: Long?) {
        messageKey = null
        ui.view = LibraryView.Sections(profileId, stremio, skeleton(stremio, profileId))
        shown = Shown.SKELETON
        setArtless(false)
    }

    /** Whether the page has a title on it changed: the palette follows (the last title's, or none). */
    private fun setArtless(now: Boolean) {
        if (artless == now) return
        artless = now
        if (!isHidden) showLastArt(animate = true)
    }

    /**
     * The empty library's sections: the empty state as the list's first section (the same words and
     * action as the page's own empty message, [showEmptyLibrary]), then what stays when it is empty
     * ([State.Ready.kept]: IPTV's Guide / Multi-view card).
     */
    private fun emptySections(s: State.Ready): List<LibrarySection> {
        val action = getString(if (s.profile.stremio) R.string.r1_lib_browse_movies else R.string.r2l_browse_channels)
        // Downloads stays first (W6-DLVISIBLE), then the message, then the tools.
        val (first, rest) = s.kept.partition { it is LibrarySection.Downloads }
        return first + LibrarySection.Empty(getString(R.string.r2l_empty_title), getString(R.string.r2l_empty_hint), action) + rest
    }

    private fun showContent(profile: Profile, sections: List<LibrarySection>) {
        val first = shown != Shown.SKELETON && shown != Shown.CONTENT
        messageKey = null
        ui.view = LibraryView.Sections(profile.id, profile.stremio, sections)
        shown = Shown.CONTENT
        // The empty library's sections (its empty state in the list) have no title on them.
        setArtless(sections.any { it is LibrarySection.Empty })
        // The first fill of an empty page rises in (the loading shapes turn into the sections in place).
        if (first) startEntrance()
        rememberMyListChips(profile, sections)
        askFeedOnce()
    }

    /** The first fill's entrance: now when the page is on screen, else when it is first shown. */
    private fun startEntrance() {
        if (isHidden) entranceOnShow = true
        else ui.entrance = SystemClock.uptimeMillis()
    }

    /**
     * Each time the page comes into view (started, shown again) with a Stremio profile's sections
     * or its empty library on it: the episode feed asked once, after this frame (the page is up
     * before anything goes to the network; never on a loading curtain).
     */
    private fun askFeedOnce() {
        val p = shownProfile ?: return
        if (!p.stremio || feedAsked || isHidden || view == null) return
        if (shown != Shown.CONTENT && !(shown == Shown.MESSAGE && messageKey == MESSAGE_EMPTY)) return
        feedAsked = true
        requireView().post { refreshFeed(p.id) }
    }

    /**
     * Whether the profile's My List showed Movies | Series (both kinds had titles), kept for its next
     * loading shapes ([skeleton]): they hold the group's line only when the real one is likely to
     * have it, so nothing moves by its height either way. Written only when it changed.
     */
    private fun rememberMyListChips(profile: Profile, sections: List<LibrarySection>) {
        val my = sections.firstOrNull { it.key == LibrarySection.KEY_MY_LIST } as? LibrarySection.MyList ?: return
        if (my.skeleton) return
        val prefs = requireContext().app.settings.prefs
        val key = KEY_MY_LIST_CHIPS + profile.id
        if (!prefs.contains(key) || prefs.getBoolean(key, true) != my.both) prefs.edit().putBoolean(key, my.both).apply()
    }

    /**
     * Loading shapes of the sections most libraries have, after the Continue card's: the page most
     * often starts with it, and the real card takes its place in place (the same key). My List holds
     * its Movies | Series line when it had it last time ([rememberMyListChips]; a profile never seen
     * yet: it holds it, most libraries have both kinds).
     */
    private fun skeleton(stremio: Boolean, profileId: Long?): List<LibrarySection> {
        // The page's own width (the window's).
        val column = LibraryRules.columnDp(DeskMetrics.widthDp(requireContext()))
        fun row(key: String, shape: LibraryRules.Shape, subtitle: Boolean = false): LibrarySection.Row =
            LibrarySection.Row(
                key, "", List(placeholderCount(shape, column)) { LibraryTile.Placeholder(it, shape, subtitle) },
                seeAll = false, skeleton = true,
            )
        val chips = profileId == null || requireContext().app.settings.prefs.getBoolean(KEY_MY_LIST_CHIPS + profileId, true)
        val myList = LibrarySection.MyList(
            title = "", subtitle = null, kind = Kind.MOVIE, both = chips, sort = myListSort.value,
            tiles = List(MY_LIST_PLACEHOLDERS) { LibraryTile.Placeholder(it, LibraryRules.Shape.POSTER) },
            total = 0, skeleton = true,
        )
        val card = LibrarySection.ContinueCard(null)
        // The page's own order in the loading shapes too: Continue, then Downloads (its rows are
        // known at once, LibraryUi.downloads).
        return if (stremio) listOf(
            card,
            LibrarySection.Downloads,
            myList,
            // Watched's tiles have "S2 E8" under the name: the same height while loading.
            row(LibrarySection.KEY_WATCHED, LibraryRules.Shape.POSTER, subtitle = true),
        ) else listOf(
            card,
            LibrarySection.Downloads,
            row(LibrarySection.KEY_FAV_CHANNELS, LibraryRules.Shape.LOGO),
            myList,
        )
    }

    /**
     * Nothing in any section: one line of what this page is for and one way to fill it. A Stremio
     * profile's feed is still asked (a show followed only through its ticks can bring New episodes).
     */
    private fun showEmptyLibrary(p: Profile) {
        showMessage(
            MESSAGE_EMPTY, getString(R.string.r2l_empty_title), getString(R.string.r2l_empty_hint),
            getString(if (p.stremio) R.string.r1_lib_browse_movies else R.string.r2l_browse_channels), playlist = false,
        )
        askFeedOnce()
    }

    private fun showMessage(key: String, title: String, hint: String, action: String?, playlist: Boolean) {
        val again = shown == Shown.MESSAGE && messageKey == key
        shown = Shown.MESSAGE
        messageKey = key
        ui.view = LibraryView.Message(key, title, hint, action, playlist)
        setArtless(true)
        if (!again) startEntrance()
    }

    /** A message's one action (and the empty section's): add a playlist, or something to watch. */
    private fun onMessageAction(key: String) {
        when (key) {
            MESSAGE_NO_PLAYLIST -> shell.dialogs.showAddChooser()
            else -> shell.select(if (shownProfile?.stremio == true) R.id.nav_movies else R.id.nav_live)
        }
    }

    /** The feed asked again (it answers from its last copy when that is under 6 h old). */
    private fun refreshFeed(profileId: Long) {
        if (feedJob?.isActive == true || !isAdded) return
        val app = requireContext().app
        feedJob = app.appScope.launch {
            try {
                EpisodeFeeds.of(app, profileId).refresh(force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The sections keep what they had; the New episodes page has its own Try again.
                android.util.Log.w(TAG, "episode feed refresh failed", e)
            }
        }
    }

    // ── Taps ──

    /**
     * A tile came on screen: likely played next, the logo into memory and the backdrop to disk for
     * the player's loading cover (the first Continue-watching cards); further along, the logo is
     * enough (never bulk backdrops).
     */
    private fun warmTile(tile: LibraryTile) {
        if (isHidden || !isAdded) return
        val ctx = requireContext()
        when (tile) {
            is LibraryTile.Resume -> if (tile.index < LibraryRules.WARM_CARDS) ArtPrefetch.forItem(ctx, tile.p.url) else ArtPrefetch.card(ctx, tile.p.url)
            is LibraryTile.Episode -> ArtPrefetch.card(ctx, tile.ep.showKey)
            is LibraryTile.Poster -> ArtPrefetch.card(ctx, tile.ch.url)
            else -> Unit
        }
    }

    private fun onTileTap(tile: LibraryTile) {
        val ctx = requireContext()
        val activity = requireActivity() as AppCompatActivity
        val pid = shownProfile?.id ?: return
        ui.menu = null
        when (tile) {
            is LibraryTile.Resume -> Navigator.resume(ctx, tile.p)
            // The show's page on that episode's season.
            is LibraryTile.Episode -> EpisodePages.openShow(activity, pid, tile.ep, tile.ep.season)
            is LibraryTile.Poster -> Navigator.open(ctx, tile.ch)
            is LibraryTile.Watched -> HistoryActions.open(activity, viewLifecycleOwner.lifecycleScope, pid, tile.e, notice)
            is LibraryTile.Channel -> Navigator.open(ctx, tile.ch, favoritesOnly = tile.favorite)
            is LibraryTile.Placeholder -> Unit
        }
    }

    /** This page's notices for shared actions (HistoryActions): its M3 snackbar. */
    private val notice: Notice = { text, action, onAction -> snack(text, action, onAction) }

    /**
     * A long-press: the tile's menu as the app's M3E long-press menu at a still copy of the tile's spot ([anchor]): Home's for a Continue
     * card (Resume, Mark as watched, Start over, Download, Go to show, Remove), the poster / channel
     * menu (Play, Watched, Details, My List / Favourites), Remind me / Mark seen / Go to show for the
     * episode cards, Watch again / Remove from history for Watched.
     */
    private fun onTileLongPress(tile: LibraryTile, anchor: String) {
        val ctx = requireContext()
        val activity = requireActivity() as AppCompatActivity
        val pid = shownProfile?.id ?: return
        val scope = viewLifecycleOwner.lifecycleScope
        fun open(items: List<Pair<String, () -> Unit>>) {
            if (items.isNotEmpty() && view != null) ui.menu = LibraryMenu(anchor, items)
        }
        when (tile) {
            is LibraryTile.Resume -> scope.launch { open(ItemActions.resumeActions(ctx, scope, tile.p)) }
            is LibraryTile.Episode -> if (tile.upcoming) {
                val ep = tile.ep
                val set = EpisodeReminders.isSet(ctx, pid, ep.videoId)
                open(listOfNotNull(
                    if (tile.out) null else getString(if (set) R.string.r2e_cancel_reminder else R.string.r2e_remind_me) to { toggleReminder(activity, pid, ep) },
                    getString(R.string.r2e_go_to_show) to { EpisodePages.openShow(activity, pid, ep, null) },
                ))
            } else {
                open(listOf(
                    getString(R.string.r2e_mark_seen) to { markSeen(pid, tile.ep.showKey) },
                    getString(R.string.r2e_go_to_show) to { EpisodePages.openShow(activity, pid, tile.ep, null) },
                ))
            }
            is LibraryTile.Poster -> scope.launch { open(ItemActions.channelActions(ctx, scope, tile.ch)) }
            is LibraryTile.Channel -> scope.launch { open(ItemActions.channelActions(ctx, scope, tile.ch)) }
            is LibraryTile.Watched -> open(HistoryActions.actions(activity, scope, pid, ctx.app.repository.history(pid), tile.e, notice))
            is LibraryTile.Placeholder -> Unit
        }
    }

    private fun openSeeAll(key: String) {
        val ctx = requireContext()
        val pid = shownProfile?.id ?: return
        when (key) {
            LibrarySection.KEY_NEW -> startActivity(NewEpisodesActivity.intent(ctx, pid))
            LibrarySection.KEY_COMING_UP -> startActivity(CalendarActivity.intent(ctx, pid))
            LibrarySection.KEY_WATCHED -> startActivity(HistoryActivity.intent(ctx, pid))
            LibrarySection.KEY_MY_LIST -> {
                // My List's grid, newest first, of the kind on screen (as before: favoritesOnly).
                val my = (ui.view as? LibraryView.Sections)?.sections?.firstOrNull { it.key == LibrarySection.KEY_MY_LIST } as? LibrarySection.MyList
                val kind = my?.kind ?: Kind.MOVIE
                val title = getString(
                    R.string.r1_lib_my_list_kind,
                    getString(if (kind == Kind.SERIES) R.string.tab_series else R.string.tab_movies),
                )
                startActivity(ChannelsActivity.intent(ctx, pid, kind, title, favoritesOnly = true))
            }
            LibrarySection.KEY_FAV_CHANNELS -> startActivity(
                ChannelsActivity.intent(ctx, pid, Kind.LIVE, getString(R.string.home_fav_channels), favoritesOnly = true)
            )
        }
    }

    /** As on the New episodes page: the show's new episodes stop being new, with Undo. */
    private fun markSeen(profileId: Long, showKey: String) {
        val feed = EpisodeFeeds.of(requireContext().app, profileId)
        val keys = feed.newEpisodeKeys(showKey)
        if (keys.isEmpty()) return
        feed.markSeen(showKey)
        snack(getString(R.string.r2e_marked_seen), getString(R.string.undo)) { feed.unmarkSeen(keys) }
    }

    /** As on Coming up: a reminder when it comes out ("We'll remind you on Fri 31 Oct"), with Undo. */
    private fun toggleReminder(activity: AppCompatActivity, profileId: Long, ep: FeedEpisode) {
        if (EpisodeReminders.isSet(activity, profileId, ep.videoId)) {
            EpisodeReminders.cancel(activity, profileId, ep.videoId)
            snack(getString(R.string.reminder_cancelled), getString(R.string.undo)) {
                EpisodeReminders.set(activity, profileId, ep)
            }
        } else {
            activity.ensureNotificationPermission()
            EpisodeReminders.set(activity, profileId, ep)
            snack(getString(R.string.r2e_reminder_set_on, EpisodePages.dayText(activity, ep.releasedMs)), getString(R.string.undo)) {
                EpisodeReminders.cancel(activity, profileId, ep.videoId)
            }
        }
    }

    private companion object {
        const val TAG = "Lumora-Library"
        /** What the removals notice last said, per profile: "count:updatedAt" (once per pull). */
        const val KEY_REMOVALS_SAID = "r3_lib_removals_said_"
        /** Whether My List last showed Movies | Series, per profile (the loading shapes' line). */
        const val KEY_MY_LIST_CHIPS = "r3_lib_my_list_chips_"
        /** My List's order (Library's sort menu). */
        const val KEY_MY_LIST_SORT = "m3l_my_list_sort"
        const val STATE_MY_LIST_STATE = "my_list_state"
        const val STATE_MY_LIST = "library_my_list"
        const val MESSAGE_NO_PLAYLIST = "no_playlist"
        const val MESSAGE_EMPTY = "empty"
        /** The history file and the feed's stored copy, at most this long before the first fill. */
        const val FIRST_WAIT_MS = 400L
        /** My List's loading grid: two rows of the cover screen's three. */
        const val MY_LIST_PLACEHOLDERS = 6
    }
}
