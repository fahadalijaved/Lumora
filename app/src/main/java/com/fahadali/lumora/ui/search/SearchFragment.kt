package com.fahadali.lumora.ui.search

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.ProgrammeMatch
import com.fahadali.lumora.data.TitleGroup
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.moods.MoodEngine
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.SearchAnswer
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.player.LiveRescue
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.common.SearchPill
import com.fahadali.lumora.ui.common.TileMoments
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.lumen.moments.Moments
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.followWatchedTicks
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.details.PersonSheet
import com.fahadali.lumora.ui.guide.GuideActivity
import com.fahadali.lumora.ui.guide.ProgrammeDialog
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.stremio.InstallAddonDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Global search across the active playlist, Material 3 Expressive in Compose (docs/M3E_MIGRATION.md
 * 5, round 3). The field is the shell's M3E search bar ([SearchPill]); this fragment keeps every
 * rule of the page and writes [SearchUi], which [SearchScreen] draws.
 *
 * Before typing (R1-14, P29): recent searches, then something to browse (Popular right now and
 * genre / category chips for films and series, the channels watched last for Live TV), all from the
 * database, so there is no wait. The plain prompt only shows when every one of those is empty.
 *
 * Typing on a Stremio profile (P30, B7): the titles already on the phone (imported catalogs, My
 * List) show at once; each addon's answer is added after them as it arrives, never reshuffling
 * what is on screen. Until the new search has something, the previous grid stays (dimmed, a wavy
 * line under the chips) instead of going blank. Addons that didn't answer are said so: all of them
 * ("Couldn't reach your addons", Try again), or some (a notice with Retry, the results kept).
 *
 * Round 2 (R2-16):
 *  - IPTV films and series show one poster per title (P33, PlaylistRepository.searchGrouped):
 *    "2021 · 3 versions" under it, long-press › Versions lists each by its raw name, and the Type
 *    counts count titles. Too many matches for a short query: the paged rows, as before.
 *  - Live TV leads with "On now & next" (P34): programmes on now or soon whose title matches,
 *    "20 min left · on 3 channels"; a tap plays (several feeds: the feeds list), a later one opens
 *    its card with Remind me. They count on Live TV, and the channels wait for them a moment
 *    (capped), so the group never lands on top of a list already on screen.
 *  - A query of only punctuation ("--") is not a search: the plain hint (B15).
 *  - Stremio: a person card when two or more results list the query as a person (P18), with
 *    "Only their titles"; a tap opens their sheet.
 *  - Channel logos on the plate that suits them (P71, ChannelLogo), initials without one.
 *  - Stremio series tiles say NEW EPISODE, from the feed's stored copy.
 *
 * The idle header (D-09): "Find something." over the field, which sits lowered under it
 * (SearchPill.setLift). On the first character the title fades and the field rises to its usual
 * place, everything under it with it; empty again, the reverse. After a fold or restore the lift
 * follows the state at once. Type / Genre / Year filter chips under the field (M3E, dropdown menus):
 * Type carries the counts; idle, Genre and Year lead to Discover on a genre or a year (IPTV and Live
 * TV: Genre is the categories, Year is gone); with a Stremio search's films and series they filter
 * them (SearchFilters), and the Type counts count what the filters leave. Reset with the query and
 * the profile; kept over a fold.
 *
 * Round 3 (R3-05): a pasted link is not a search (P36, SearchLinks): no addon, guide or list is
 * asked, nothing is remembered as a recent search, and ONE card takes the results' place ("Play this
 * link", "Open title" for an IMDb link or id, "Install addon" for a manifest or stremio:// link, or
 * on IPTV "Switch to Stremio to open this"). Stremio results' bookmarks follow My List live (P37).
 * "On now & next" keeps time while the page is open (every minute; a finished programme: "Ended").
 *
 * Lumora (L-09): moods first, then type-ahead. The page sits on a breathing field: the last title
 * palette the app showed, or the picked mood's. Idle: MOODS with the mood chips under the field
 * (a Stremio profile). A mood picked: its titles in the idle column's place, the page, the field and
 * the bar in the mood's colours. The field's back arrow, Back or a second tap on the mood clears
 * it. Typing replaces the mood's titles with the results (the chips stay, dimmed); an empty field
 * brings them back. Kept over a fold and a restore; gone once Search closes. A long-press opens the
 * tile's menu (the app's one long-press menu, LumoraOverlay + LumoraAnchoredMenu at a still copy of
 * the tile's box: SearchScreen.TileMenuHost) and plays a trailer moment beside it where the policy
 * allows (TileMoments).
 *
 * The page draws its own title ([OwnHeaderPage]): SearchScreen reports where "Find something." sits
 * (MainActivity.onOwnTitle), so the shell's resting top fade ends above it instead of veiling it.
 */
class SearchFragment : Fragment(), MainActivity.Section, SearchHost, SearchCollapseHost, OwnHeaderPage {

    private val shell get() = requireActivity() as MainActivity
    private val kinds = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES)
    private val kind = MutableStateFlow(Kind.LIVE)
    private var rowsLoading = false
    private var postersLoading = false
    private val recents by lazy { RecentSearches(requireContext().app.settings.prefs) }
    /** The recent searches the idle column shows (null: read them again). */
    private var shownRecents: List<String>? = null

    // ── The page (one per view) ──

    private val rows = PagedRows()
    private val posters = PagedRows()
    private val moodPosters = PagedRows()
    private val ui = SearchUi(rows, posters, moodPosters)
    private var root: SearchPageFrame? = null
    private var field: BreathingField? = null
    /**
     * Any layout in the window: the tab bar's room, and where the field is (its top follows the
     * status bar's height, which can arrive after this page was laid out: the title and the stack
     * then move down with it instead of staying under the clock).
     */
    private val barPadListener = ViewTreeObserver.OnGlobalLayoutListener {
        updateBarPad()
        layoutUnderPill()
    }
    /**
     * The bar settled, or the room above it changed (the download pill coming or going,
     * FloatingBarHider.extraRoom): neither lays anything out by itself, so the bottom room is
     * worked out again here.
     */
    private val barSettledListener: () -> Unit = { updateBarPad() }
    /** A still copy of a long-pressed tile's spot: what a trailer moment grows out of. */
    private var ghost: View? = null

    // ── The idle header (D-09): "Find something." and the field lowered under it ──

    /** The look has been applied once since this view was made (the first one is never animated). */
    private var lookApplied = false
    /** The title's measured height (px; 0: not measured yet). */
    private var titlePx = 0
    /** After a fold or restore: the lift follows the state at once, never animated. */
    private var instantLift = false
    /**
     * The query typed before a fold, until MainActivity has put it back in the field (a moment
     * after this page is built): the page keeps the typing look meanwhile, so the title never
     * flashes up over a search that is still there.
     */
    private var restoredQuery: String? = null

    // ── Genre / Year (D-09) ──

    /** The Genre / Year filters on a Stremio search's films and series (they go with the query and the profile). */
    private val filters = MutableStateFlow(FilterState())
    /** Stremio key -> what its addon answers say about it (genres, release line), for the filters. */
    private val filterFacts =
        object : LinkedHashMap<String, SearchFilters.Facts>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchFilters.Facts>) = size > FACTS_MAX
        }
    /** Bumped whenever [filterFacts] learns something: the chips' options are worked out again. */
    private var factsVersion = 0
    private var optionsMemoKey: String? = null
    private var optionsMemo: Pair<List<SearchFilters.Option>, List<SearchFilters.Option>> = emptyList<SearchFilters.Option>() to emptyList()
    /** The query and profile last seen: the filters go when either does. */
    private var lastSeenQ: String? = null
    private var lastSeenPid: Long? = null
    /** The Type put back after a fold (instead of the one the page was opened from). */
    private var restoredKind: String? = null
    /** A result's facts for the filters: its addons' answer, else (only on the phone) a year in its name. */
    private val factsFor: (ChannelRow) -> SearchFilters.Facts? = { row -> factsOf(row) }

    // ── Typing ──

    /** The field after the pause in typing, trimmed: what the lists and addons are asked for. */
    private var query: StateFlow<String>? = null
    /** The field as last seen, and when it changed (a quick local answer may keep the page as it is). */
    private var lastTyped = ""
    private var typedAt = 0L
    private val recheck = Runnable { updateState() }

    /** A query that found something is remembered once the user pauses on it. */
    private val remember = Runnable {
        // Runs later: the page may be gone by then.
        val host = activity as? MainActivity ?: return@Runnable
        if (!isAdded || !host.listsReady) return@Runnable
        val q = host.searchQuery.value
        // A pasted link is never remembered (P36): a manifest link can carry an API key, and the
        // recents live in the backed-up prefs.
        if (q.trim().length >= 2 && SearchLinks.of(q) == null) recents.add(host.activePlaylist.value?.isStremio == true, q)
    }

    // ── A pasted link (P36) ──

    /** "Open title": the IMDb id asked about, for which profile, and what the addons said. */
    private var linkTitle: LinkTitle? = null
    private var linkJob: Job? = null

    // ── Stremio search (B7, P30) ──

    /** The search in progress or done for the debounced query (null: not a Stremio search). */
    private var session: StateFlow<StremioSearch?>? = null
    /** Bumped by Try again / Retry: the same query asked again. */
    private val retry = MutableStateFlow(0)

    /**
     * The addon titles of the last few COMPLETE searches (every catalog answered), in the order they
     * were shown, so Movies / Series, going back and retyping don't ask the addons again. A search
     * where something failed or that was cut short is never kept here.
     */
    private val addonCache =
        object : LinkedHashMap<String, List<MetaPreview>>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, List<MetaPreview>>,
            ) = size > 8
        }

    /** What a search that had failures did find: Retry starts from it instead of an empty grid. */
    private var lastPartial: Pair<String, List<MetaPreview>>? = null
    /** The search the partial-failure notice was shown for (once per search). */
    private var hudShownFor: String? = null

    /**
     * Stremio key -> the line under the poster ("2021 · Sci-Fi", P31), from the addons' search
     * answers. Search answers rarely carry genres, so it is often just the year.
     */
    private val facts =
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > FACTS_MAX
        }
    /** A line arrived for a tile that was already drawn: the tiles' second lines are read again. */
    private var factsDirty = false

    // ── The person card (P18 follow-up) ──

    /**
     * Stremio key -> the people its addon answer names (cast, directors, writers), which the rows
     * themselves (ChannelRow) can't hold: what tells a search for "Denis Villeneuve" is a person.
     */
    private val people =
        object : LinkedHashMap<String, SearchR2.Credits>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchR2.Credits>) = size > FACTS_MAX
        }
    /** Bumped whenever [people] learns something: the person found for a search is worked out again. */
    private var peopleVersion = 0
    /** The person last found, and for which search state ([personMemoKey]). */
    private var personMemo: SearchR2.Person? = null
    private var personMemoKey: String? = null
    /** "Only their titles" is on for this (profile, query, tab); null: off. */
    private val personFilter = MutableStateFlow<PersonFilterKey?>(null)
    /** A filter put back after a fold / restore, waiting for its query's search. */
    private var restoredFilter: PersonFilterKey? = null

    // ── One poster per film (P33) ──

    /** The grid's grouped titles by their primary's url (the line under it, Versions in its menu). */
    private var shownGroups: Map<String, TitleGroup> = emptyMap()
    /** Grouped IPTV searches in flight or just done, shared by the grid and the tab counts. */
    private val grouped = HashMap<GroupedKey, GroupedEntry>()

    // ── On now & next (P34) ──

    /** The guide's answer for the last query (null: none yet). */
    private var guide: GuideAnswer? = null
    /** Whether a profile has a guide at all, and when that was looked at. */
    private val hasGuide = HashMap<Long, Pair<Boolean, Long>>()

    // ── What the lists show (PagingData.from doesn't move loadStateFlow: tracked here) ──

    private var rowsPendingQ: String? = null
    private var rowsShownQ: String? = null
    private var postersPendingQ: String? = null
    private var postersPendingKind: String? = null
    private var postersShownQ: String? = null
    private var postersShownKind: String? = null

    // ── Before typing (P29) ──

    private var browse: Browse? = null

    // ── Moods (Lumora L-09) ──

    /** The mood picked (null: none). Kept over a fold; cleared when Search closes. */
    private val mood = MutableStateFlow<Mood?>(null)
    /** What the page shows now (idle, a mood's titles, typing, a link). */
    private var shownMode: SearchMoods.Mode? = null
    /** A mood's titles: the one asked (profile, mood, type) and how that went. */
    private val moodLoad = MutableStateFlow<MoodLoad?>(null)
    private var moodJob: Job? = null
    /** The (profile, mood, type) whose titles the mood grid shows, and the one about to. */
    private var moodShownKey: MoodKey? = null
    private var moodPendingKey: MoodKey? = null
    /** "2021 · Thriller" under a mood's tiles, from their addons' answers. */
    private val moodFacts = HashMap<String, String>()
    /** The last title palette the app showed (not the system's, not a mood's): Search's own light. */
    private var lastArt: ArtPalette? = null

    /** Back with a mood picked clears the mood (the field stays open); enabled only then. */
    private val moodBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (!clearMood()) {
                isEnabled = false
                activity?.onBackPressedDispatcher?.onBackPressed()
            }
        }
    }

    /** How many results each tab has, for the query in [countsFor] (null: not known yet). */
    private var counts: Map<String, Int>? = null
    private var countsFor: String? = null
    /** The user picked a Type (or a filter) this session: the smart switch below stays out of the way. */
    private var userPickedTab = false
    /** Moves to the first tab with results, once the counts have settled (see [maybeSwitchTab]). */
    private val switchTab = Runnable { maybeSwitchTab() }

    private val nowPlaying: NowPlaying by lazy {
        NowPlaying(lifecycleScope, requireContext().app.epg, { shell.activePlaylist.value?.id ?: -1 }) {
            ui.nowTick++
        }
    }

    // ── NEW EPISODE on series tiles (Stremio) ──

    /**
     * The searched profile's episode feed (Stremio only). Read from its stored copy as it is:
     * Search never asks the addon for it (Home and Library refresh it).
     */
    private var episodeFeed: EpisodeFeed? = null
    /** The shows with new episodes (and how many) the tiles last showed: a change draws the pills again. */
    private var shownNew: Map<String, Int>? = null

    private fun newEpisodeStatus(row: ChannelRow): Boolean {
        val feed = episodeFeed ?: return false
        val ch = row.channel
        if (ch.kind != Kind.SERIES || ch.playlistId != feed.profileId) return false
        return feed.newCount(ch.url) > 0
    }

    /** Follows the active Stremio profile's feed; only the pills are drawn again when it changes. */
    private suspend fun followNewEpisodes(app: LumoraApp) {
        shell.activePlaylist.map { p -> p?.takeIf { it.isStremio }?.id }.distinctUntilChanged().collectLatest { pid ->
            val feed = pid?.let { EpisodeFeeds.of(app, it) }
            if (feed !== episodeFeed) {
                episodeFeed = feed
                shownNew = null
                ui.statusTick++
            }
            // A StateFlow restarts on every start: compared with what the tiles show, never drop(1).
            feed?.state?.collect { st ->
                val now = st?.newByShow?.mapValues { it.value.size }.orEmpty()
                if (now != shownNew) {
                    shownNew = now
                    ui.statusTick++
                }
            }
        }
    }

    init {
        // Once per fragment, not per view.
        rows.addOnPagesUpdatedListener {
            if (rowsPendingQ != rowsShownQ) {
                rowsShownQ = rowsPendingQ
                // A new search starts at its first result (the old one may have been scrolled down).
                if (rowsShownQ != null) ui.list.requestScrollToItem(0)
            }
            // "Channels" over the matches only while there are some under "On now & next".
            setOnNowChannels(rows.count > 0)
            updateState()
        }
        posters.addOnPagesUpdatedListener {
            if (postersPendingQ != postersShownQ || postersPendingKind != postersShownKind) {
                postersShownQ = postersPendingQ
                postersShownKind = postersPendingKind
                if (postersShownQ != null) ui.grid.requestScrollToItem(0)
            }
            if (factsDirty) {
                factsDirty = false
                ui.factsTick++
            }
            updateState()
        }
        // A mood's titles are on the grid now (PagingData.from doesn't move loadStateFlow).
        moodPosters.addOnPagesUpdatedListener {
            val before = moodShownKey
            moodShownKey = moodPendingKey
            val now = moodShownKey
            if (now != null && now != before) {
                ui.moodGrid.requestScrollToItem(0)
                val n = moodPosters.count
                if (n > 0 && !isHidden && isAdded) root?.announceForAccessibility(
                    resources.getQuantityString(R.plurals.lumora_search_mood_count_a11y, n, getString(now.mood.label), n),
                )
            }
            updateState()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Folding recreates the page with the query typed: "Only their titles" comes back with it.
        (personFilter.value ?: restoredFilter)?.let { f ->
            outState.putLong(KEY_FILTER_PID, f.pid)
            outState.putString(KEY_FILTER_Q, f.q)
            outState.putString(KEY_FILTER_KIND, f.kind)
        }
        // And the Type, the Genre / Year filters with it (the query itself is MainActivity's; it
        // is only noted here so the page comes back in the right look).
        (activity as? MainActivity)?.let { outState.putString(KEY_QUERY, it.searchQuery.value) }
        outState.putString(KEY_KIND, kind.value)
        outState.putBoolean(KEY_USER_KIND, userPickedTab)
        filters.value.genre?.let { outState.putString(KEY_GENRE, it) }
        filters.value.decade?.let { outState.putString(KEY_DECADE, it) }
        // The mood picked comes back with its titles (Lumora).
        mood.value?.let { outState.putString(KEY_MOOD, it.key) }
    }

    /**
     * The page: the breathing field (112% of the page, centred, sized in [setupField]) behind the
     * Compose page. The root hears every touch first (the field rests after 60 s without one).
     */
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val frame = SearchPageFrame(ctx)
        val f = BreathingField(ctx).apply {
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(f, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        val compose = ComposeView(ctx).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Living art turned over in Settings: the theme reads it again.
                key(ui.livingArt) { LumoraTheme { SearchScreen(ui, this@SearchFragment) } }
            }
        }
        frame.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root = frame
        field = f
        return frame
    }

    override fun onStart() {
        super.onStart()
        // Back from Settings (Living art may have changed) or a title: the page's light as it is.
        if (root != null && !isHidden) applyLumen(animate = false)
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // After a fold or a restore the field's lift follows the state at once (MainActivity puts
        // the query back just after this page is built; two frames on it is in).
        instantLift = savedInstanceState != null
        if (instantLift) view.post {
            view.post {
                instantLift = false
                restoredQuery = null
                updateState()
            }
        }
        savedInstanceState?.let { st ->
            restoredQuery = st.getString(KEY_QUERY)?.trim()?.takeIf { it.isNotEmpty() }
            filters.value = FilterState(st.getString(KEY_GENRE), st.getString(KEY_DECADE))
            restoredKind = st.getString(KEY_KIND)?.takeIf { it in kinds }
            userPickedTab = st.getBoolean(KEY_USER_KIND, false)
            mood.value = Mood.of(st.getString(KEY_MOOD))
        }
        restoredKind?.let { kind.value = it }
        // Links were remembered as searches before P36: a Torrentio or debrid manifest keeps its
        // API key in its path, and these prefs are backed up. Gone (a few rows, read from memory).
        for (stremioSource in listOf(false, true)) {
            recents.list(stremioSource).filter { SearchLinks.of(it) != null }.forEach { recents.remove(stremioSource, it) }
        }
        // Results start right under the field (the page has no toolbar of its own).
        view.post { layoutUnderPill(); selectHintTab(); updateState() }
        restoredFilter = savedInstanceState?.let { s ->
            val pid = s.getLong(KEY_FILTER_PID, -1L)
            val q = s.getString(KEY_FILTER_Q)
            val k = s.getString(KEY_FILTER_KIND)
            if (pid >= 0 && q != null && k != null) PersonFilterKey(pid, q, k) else null
        } ?: restoredFilter
        ui.barHider = FloatingBarHider.of(shell.floatingBar)
        ui.onDrag = { pill?.rest() }
        view.viewTreeObserver.addOnGlobalLayoutListener(barPadListener)
        FloatingBarHider.of(shell.floatingBar).addSettledListener(barSettledListener)
        ui.moods.inset = CineSizes.insetDp(DeskMetrics.widthDp(requireContext())).dp
        ui.moods.selected = mood.value
        root?.let { r -> field?.let { f -> setupField(r, f) } }
        val app = requireContext().app
        val repo = app.repository
        val scope = viewLifecycleOwner.lifecycleScope
        // A tick changed, here or on a title's page before Back: the tiles show it.
        viewLifecycleOwner.followWatchedTicks(app.watchedStores) { ui.ticksTick++ }

        // ONE debounce for everything (lists, addons, counts), so they all ask about the same text.
        val typed: StateFlow<String> = shell.searchQuery.debounce(DEBOUNCE_MS).map { it.trim() }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, shell.searchQuery.value.trim())
        query = typed
        lastTyped = shell.searchQuery.value.trim()

        // Built ONCE, and cached in the VIEW's scope. All of this used to live inside
        // repeatOnLifecycle, so opening a title and coming back tore the flows down and searched
        // every addon again - "Searching...", then the same results, and the scroll position gone.
        // Independent of the tab: switching Movies / Series only filters it.
        val search: StateFlow<StremioSearch?> =
            combine(shell.activePlaylist, typed, retry) { p, q, r -> SessionKey(p?.id, p?.isStremio == true, q, r) }
                .distinctUntilChanged()
                .flatMapLatest { k ->
                    val pid = k.pid
                    // A query of only punctuation ("--") asks no addon (B15).
                    if (pid == null || !k.stremio || !SearchR2.isQuery(k.q)) flowOf(null)
                    else stremioSession(app, pid, k.q, k.gen)
                }
                .stateIn(scope, SharingStarted.Lazily, null)
        session = search

        // Live TV's "On now & next" (P34): the guide asked on the same pause in typing, the older
        // question dropped (mapLatest). Shared: the page shows it, and the channel list waits for it.
        val guideState: StateFlow<GuideAnswer?> = combine(shell.activePlaylist, typed) { p, q -> p?.id to q }
            .distinctUntilChanged()
            .mapLatest { (pid, q) ->
                GuideAnswer(pid, q, if (pid == null || !SearchR2.guideQuery(q)) emptyList() else guideMatches(app, pid, q))
            }
            .stateIn(scope, SharingStarted.Lazily, null)

        // Live TV: the playlist's channels (a Stremio profile's TV catalogs too), kept for every tab
        // so going back to Live TV is instant.
        val rowsFlow: Flow<PagingData<ChannelRow>> =
            combine(shell.activePlaylist, typed) { p, q -> p?.id to q }
                .distinctUntilChanged()
                .flatMapLatest { (pid, q) ->
                    if (pid == null || !SearchR2.isQuery(q)) flowOf(PagingData.empty<ChannelRow>()).onStart { rowsPendingQ = null }
                    else flow<PagingData<ChannelRow>> {
                        // "On now & next" goes in WITH the channels, not on top of them a moment later
                        // (it would push the list down under the user's thumb). The two queries run
                        // side by side, so this costs at most what the guide takes longer, capped.
                        if (SearchR2.guideQuery(q)) {
                            withTimeoutOrNull(GUIDE_WAIT_MS) { guideState.first { g -> g != null && g.pid == pid && g.q == q } }
                        }
                        emitAll(repo.pageChannels(pid, Kind.LIVE, null, false, q))
                    }.onStart { rowsPendingQ = q }
                }
                .cachedIn(scope)
        val postersFlow: Flow<PagingData<ChannelRow>> =
            combine(shell.activePlaylist, kind, typed) { p, k, q -> PostersKey(p?.id, p?.isStremio == true, k, q) }
                .distinctUntilChanged()
                .flatMapLatest { key -> postersFor(key, repo, search) }
                .cachedIn(scope)

        // The tabs' counts (IPTV: one counting query per pause in typing, films and series as the
        // titles the grid shows (P33); Stremio: its channels here, films and series from the search
        // as it fills in, see onSession).
        val countsFlow = combine(shell.activePlaylist, typed) { p, q -> p to q }
            .mapLatest { (p, q) ->
                when {
                    p == null || !SearchR2.isQuery(q) -> null
                    p.isStremio -> q to repo.searchCounts(p.id, q).filterKeys { it == Kind.LIVE }
                    else -> q to iptvCounts(repo, p.id, q)
                }
            }

        // Before typing: the blocks under Recent searches, each following the database.
        val blocks = combine(shell.activePlaylist, kind, app.settings.hideAdultFlow()) { p, k, hide ->
            BrowseKey(p?.id, p?.isStremio == true, k, hide)
        }
            .distinctUntilChanged()
            .flatMapLatest { k ->
                val pid = k.pid
                if (pid == null) flowOf(null) else browseFlow(app, pid, k.stremio, k.kind, k.hide)
            }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { rowsFlow.collectLatest { rows.submitData(it) } }
                launch { postersFlow.collectLatest { posters.submitData(it) } }
                launch { rows.loadStateFlow.collect { rowsLoading = it.refresh is LoadState.Loading; updateState() } }
                launch { posters.loadStateFlow.collect { postersLoading = it.refresh is LoadState.Loading; updateState() } }
                launch { kind.collect { updateState() } }
                launch { typed.collect { updateState() } }
                launch { search.collect { onSession(it) } }
                launch { countsFlow.collect { it?.let { (q, c) -> setCounts(q, c) } } }
                launch { guideState.filterNotNull().collect { onGuide(it) } }
                launch {
                    // "Only their titles" on or off: the tabs count what the grid shows.
                    personFilter.collect { onSession(session?.value) }
                }
                launch {
                    // A Genre / Year filter on or off: Type counts what it leaves.
                    filters.collect { onSession(session?.value) }
                }
                launch { blocks.collect { showBrowse(it) } }
                launch { followNewEpisodes(app) }
                // Lumora: a mood's titles with My List's bookmarks as they are now; and the last
                // title palette the app showed (a StateFlow: compared, never dropped).
                launch { followMoodTitles(repo) }
                launch { moodLoad.collect { updateState() } }
                launch {
                    LumenHost.of(requireActivity()).palette.collect { p ->
                        if (p.source != ArtPalette.Source.SYSTEM && p.source != ArtPalette.Source.MOOD && p !== lastArt) {
                            lastArt = p
                            if (!isHidden && mood.value == null) applyLumen(animate = true)
                        }
                    }
                }
                launch {
                    // A pasted addon link says "already installed" once it is (or no longer, once removed).
                    shell.activePlaylist.map { p -> p?.takeIf { it.isStremio }?.id }.distinctUntilChanged()
                        .flatMapLatest { pid -> if (pid == null) flowOf(null) else app.stremioFor(pid).addons }
                        .collect { if (SearchLinks.of(currentQuery()) is SearchLinks.Link.Addon) updateState() }
                }
                // R2-16: "20 min left" keeps time while the page stays open. Once now (the page may
                // have been stopped a while), then on every minute of the clock: the lines are
                // drawn again, nothing is asked of the guide again.
                launch {
                    refreshOnNowTimes()
                    while (true) {
                        delay(SearchR2.untilNextMinute(System.currentTimeMillis()))
                        refreshOnNowTimes()
                    }
                }
                launch {
                    shell.activePlaylist.flatMapLatest { p ->
                        if (p?.isStremio == true) repo.observeKinds(p.id).map { k -> k.any { it.kind == Kind.LIVE && it.count > 0 } } else flowOf(false)
                    }.collect { live ->
                        if (live != stremioLive) { stremioLive = live; applySourceTabs() }
                    }
                }
                launch {
                    shell.activePlaylist.collect { p ->
                        // Another profile: the filters were about the last one's results.
                        if (lastSeenPid != null && p?.id != lastSeenPid) resetFilters()
                        // Moods are over a Stremio profile's catalogs: an IPTV playlist has none.
                        if (p?.isStremio != true && mood.value != null) setMood(null, fromDial = false)
                        lastSeenPid = p?.id
                        applySourceTabs()
                        // The other source's recent searches must not stay on screen.
                        shownRecents = null
                        updateState()
                    }
                }
                shell.searchQuery.collect { text ->
                    val t = text.trim()
                    // The field emptied (cleared, or search closed): the filters go with the query.
                    if (t.isEmpty() && !lastSeenQ.isNullOrEmpty()) resetFilters()
                    lastSeenQ = t
                    if (t != lastTyped) {
                        lastTyped = t
                        typedAt = SystemClock.uptimeMillis()
                    }
                    updateState()
                }
            }
        }
    }

    /**
     * The poster grid's pages for one (profile, tab, query). Stremio: the search's titles of this
     * tab's kind, again each time the search fills in, narrowed by "Only their titles" and the
     * Genre / Year filters; IPTV: the database, paged.
     */
    private fun postersFor(
        key: PostersKey,
        repo: PlaylistRepository,
        search: StateFlow<StremioSearch?>,
    ): Flow<PagingData<ChannelRow>> {
        val pid = key.pid
        return when {
            pid == null || !SearchR2.isQuery(key.q) || key.kind == Kind.LIVE ->
                flowOf(PagingData.empty<ChannelRow>()).onStart {
                    ui.person = null
                    postersPendingQ = null
                    postersPendingKind = null
                }
            key.stremio -> combine(
                search.filterNotNull().filter { it.pid == pid && it.q == key.q },
                personFilter,
                filters,
                // My List as it is NOW (P37): the session no longer carries the flag, so adding a
                // result from its long-press or its page and coming back shows the bookmark at once.
                myListUrls(repo, pid),
            ) { s, f, fs, favs -> PostersInput(s, f, fs, favs) }
                .transform<PostersInput, PagingData<ChannelRow>> { (s, f, fs, favs) ->
                    // "Only their titles" (the person card): this tab's titles that list them.
                    val base = kindRows(s, key.kind, f)
                    // Nothing for the new query yet, nobody has answered, and it's barely started: the
                    // grid keeps the previous query's titles (dimmed) rather than going blank between
                    // letters. Never PagingData.empty() for a new query.
                    val keepOld = base.isEmpty() && s.asking && s.answered == 0 && !s.timedOut &&
                        postersShownQ != null && postersShownKind == key.kind && posters.count > 0
                    if (!keepOld) {
                        // Genre / Year (D-09): what the filters leave, in the order shown.
                        val mine = SearchFilters.apply(base, fs.genre, fs.decade, factsFor)
                        settleFilter(pid, s.q)
                        // The person card first: in place by the time these posters are drawn (and
                        // only while one of their titles is still among them).
                        ui.person = personCardFor(pid, s, key.kind, mine)
                        postersPendingQ = s.q
                        postersPendingKind = key.kind
                        // Each tile's bookmark from My List as it is now: the grid's diff is by id,
                        // so only a tile whose mark changed is bound again.
                        emit(PagingData.from(mine.map { r -> withFavorite(r, r.channel.url in favs) }.distinctBy { it.channel.id }))
                    }
                }
            else -> iptvPosters(repo, pid, key.kind, key.q)
                .onStart { ui.person = null; postersPendingQ = key.q; postersPendingKind = key.kind }
        }
    }

    // ── One poster per film (P33) ──

    /**
     * IPTV films / series for [q]: one poster per title, its versions behind it ([TitleGroup]),
     * following My List (the bookmark on a tile) without asking the database again. Too many
     * matches for one list (a short query): the plain paged list, as before.
     */
    private fun iptvPosters(repo: PlaylistRepository, pid: Long, kind: String, q: String): Flow<PagingData<ChannelRow>> = flow {
        val groups = groupedFor(repo, pid, kind, q)
        if (groups == null) {
            shownGroups = emptyMap()
            emitAll(repo.pageChannels(pid, kind, null, false, q))
            return@flow
        }
        var last = groups.map { it.primary }
        shownGroups = groups.associateBy { it.primary.channel.url }
        emit(PagingData.from(last))
        emitAll(
            repo.observeFavoriteTitles(pid, listOf(kind), Int.MAX_VALUE)
                .map { favs -> favs.mapTo(HashSet()) { it.url } }
                .distinctUntilChanged()
                .transform<HashSet<String>, PagingData<ChannelRow>> { favs ->
                    val now = groups.map { g ->
                        val r = g.primary
                        val fav = r.channel.url in favs
                        if (fav == r.isFavorite) r else r.copy(isFavorite = fav)
                    }
                    if (now != last) {
                        last = now
                        emit(PagingData.from(now))
                    }
                },
        )
    }

    /**
     * The grouped titles of one IPTV search ([PlaylistRepository.searchGrouped]), asked once for
     * the grid and the tab counts together: the second caller joins the first one's query. A
     * failure is never kept (the next caller asks again), and an answer only for a moment
     * ([GROUPED_TTL_MS]): a refresh can change the rows behind it.
     */
    private suspend fun groupedFor(repo: PlaylistRepository, pid: Long, kind: String, q: String): List<TitleGroup>? {
        val key = GroupedKey(pid, kind, q)
        val now = SystemClock.uptimeMillis()
        val have = grouped[key]?.takeIf { now - it.at < GROUPED_TTL_MS && !it.failed && !it.answer.isCancelled }
        val entry = have ?: GroupedEntry(now).also { e ->
            // Only this query's are worth keeping: the others were typed past. One still running
            // is stopped (its database query with it) as soon as nobody waits on it any more:
            // whoever still does is a flow about to move on to this query too.
            val older = grouped.entries.iterator()
            while (older.hasNext()) {
                val (k, old) = older.next()
                if (k.pid != pid || k.q != q) {
                    old.drop()
                    older.remove()
                }
            }
            grouped[key] = e
            e.answer = viewLifecycleOwner.lifecycleScope.async {
                try {
                    repo.searchGrouped(pid, kind, q)
                } catch (c: CancellationException) {
                    throw c
                } catch (ex: Exception) {
                    android.util.Log.w("Lumora", "grouped search failed", ex)
                    e.failed = true
                    null
                }
            }
        }
        entry.waiting++
        return try {
            entry.answer.await()
        } catch (c: CancellationException) {
            // Our own cancellation goes on up; the shared query's (the page went) is "no answer".
            currentCoroutineContext().ensureActive()
            null
        } finally {
            entry.waiting--
            entry.stopIfUnwanted()
        }
    }

    /** IPTV tab counts: films and series count titles, not rows, when the grid shows them so. */
    private suspend fun iptvCounts(repo: PlaylistRepository, pid: Long, q: String): Map<String, Int> {
        val c = repo.searchCounts(pid, q).toMutableMap()
        for (k in listOf(Kind.MOVIE, Kind.SERIES)) {
            val n = c[k] ?: 0
            if (n in 1..GROUPED_LIMIT) groupedFor(repo, pid, k, q)?.let { c[k] = it.size }
        }
        return c
    }

    /** The grouped title [row] heads in the grid, when it has other versions. */
    private fun groupOf(row: ChannelRow): TitleGroup? =
        shownGroups[row.channel.url]?.takeIf { it.versions.isNotEmpty() && it.primary.channel.playlistId == row.channel.playlistId }

    /** An IPTV tile's second line: the year in its name, and "3 versions" when it has others. */
    private fun iptvLine(row: ChannelRow): String? {
        val year = Titles.year(row.channel.name)
        val n = groupOf(row)?.let { it.versions.size + 1 } ?: 0
        val versions = if (n > 1) context?.resources?.getQuantityString(R.plurals.r2s_versions, n, n) else null
        return listOfNotNull(year, versions).joinToString(" · ").ifEmpty { null }
    }

    /**
     * Long-press › Versions: every version by its raw name ("EN| Dune 4K", "FHD| Dune"), the one a
     * tap opens first; picking one opens its page (or plays it: a plain M3U film has none). The
     * versions take the menu's place at the same tile.
     */
    private fun showVersions(key: String, g: TitleGroup) {
        val all = listOf(g.primary) + g.versions
        val labels = SearchR2.versionLabels(all.map { it.channel })
        val ctx = context ?: return
        ui.menu = TileMenu(key, all.mapIndexed { i, r -> labels[i] to { Navigator.open(ctx, r.channel) } })
    }

    // ── Stremio search ──

    /**
     * One Stremio search (B7, P30): the local matches at once, then every search catalog's answer as
     * it arrives. The first answers wait [GRACE_MS] for each other and go in addon order; later ones
     * are added after them. A complete search (nothing failed) is kept in [addonCache]; one with
     * failures only in [lastPartial], for Retry. Runs on the main thread (its own state is never
     * touched from two threads); the network and the database switch threads themselves.
     */
    private fun stremioSession(app: LumoraApp, pid: Long, q: String, gen: Int): Flow<StremioSearch> = channelFlow {
        val repo = app.repository
        // This profile's addons (B7: it used to be whichever Stremio profile was used last).
        val stremio = app.stremioFor(pid)
        val key = cacheKey(pid, q)
        // Every catalog that will be asked, in addon order (StremioRepository asks the same ones).
        val searchNames = stremio.addons.value.flatMap { a ->
            a.manifest.catalogs.filter { "search" in it.extras && it.type in StremioRepository.IMPORT_TYPES }
                .map { a.manifest.name }
        }
        val canSearch = stremio.canSearch()
        val failed = ArrayList<String>()
        var answered = 0
        var timedOut = false
        var merge: SearchMerge? = null
        fun snapshot(asking: Boolean) = StremioSearch(
            pid, q, gen, merge?.rows?.toList().orEmpty(), asking, searchNames.size, answered,
            failed.toList(), canSearch, timedOut,
        )
        try {
            val m = SearchMerge(pid)
            merge = m
            m.addLocal(repo.searchRows(pid, Kind.MOVIE, q) + repo.searchRows(pid, Kind.SERIES, q))
            addonCache[key]?.let { cached ->
                m.addAll(cached)
                answered = searchNames.size
                send(snapshot(asking = false))
                return@channelFlow
            }
            if (!canSearch) {
                // No addon can search: what's on the phone, and the page says how to get more.
                send(snapshot(asking = false))
                return@channelFlow
            }
            // Retry after a partial failure: what was found stays, the missing addon's titles join it.
            lastPartial?.takeIf { it.first == key }?.let { m.addAll(it.second) }
            send(snapshot(asking = true))

            val lock = Mutex()
            val stale = launch {
                delay(STALE_MS)
                lock.withLock {
                    if (answered == 0) {
                        timedOut = true
                        send(snapshot(asking = true))
                    }
                }
            }
            val batch = ArrayList<SearchAnswer>()
            var batching = true
            var grace: Job? = null
            fun flush() {
                batching = false
                val ordered = batch.sortedBy { a ->
                    searchNames.indexOf(nameOf(a)).let { if (it < 0) Int.MAX_VALUE else it }
                }
                batch.clear()
                answered += ordered.size
                ordered.forEach { if (it is SearchAnswer.Failed) failed += it.addonName }
                m.addBatch(ordered.flatMap { (it as? SearchAnswer.Ok)?.items.orEmpty() })
            }
            /** The grace is over: the first answers go on screen, in addon order. */
            suspend fun flushAndSend() {
                if (!batching) return
                flush()
                send(snapshot(asking = true))
            }
            /** One catalog's answer (under [lock]). */
            suspend fun onAnswer(a: SearchAnswer) {
                if (batching) {
                    batch += a
                    if (grace == null) {
                        grace = launch {
                            delay(GRACE_MS)
                            lock.withLock { flushAndSend() }
                        }
                    }
                    return
                }
                answered++
                when (a) {
                    is SearchAnswer.Failed -> failed += a.addonName
                    is SearchAnswer.Ok -> m.addAll(a.items)
                }
                send(snapshot(asking = true))
            }
            stremio.searchResults(q).collect { a -> lock.withLock { onAnswer(a) } }
            lock.withLock {
                // Holding the lock: neither timer is half way through a change.
                grace?.cancel()
                stale.cancel()
                if (batching) flush()
            }
            send(snapshot(asking = false))
            if (failed.isEmpty()) {
                addonCache[key] = m.metas.toList()
                if (lastPartial?.first == key) lastPartial = null
            } else if (m.metas.isNotEmpty()) {
                lastPartial = key to m.metas.toList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "search failed", e)
            // A search that broke is not "No results": whatever hadn't answered counts as failed.
            while (answered < searchNames.size) failed += searchNames[answered++]
            send(snapshot(asking = false))
        }
    }

    // ── On now & next (P34) ──

    /**
     * The guide's programmes on now or starting soon whose title matches [q], on [pid]'s live
     * channels ([PlaylistRepository.searchProgrammes]). Nothing without a guide (looked at once
     * per profile, again after [GUIDE_RECHECK_MS] when there was none: it may have loaded since).
     * A failure is "nothing" for this query only (never kept).
     */
    private suspend fun guideMatches(app: LumoraApp, pid: Long, q: String): List<ProgrammeMatch> = try {
        val now = SystemClock.uptimeMillis()
        val known = hasGuide[pid]?.takeIf { (has, at) -> has || now - at < GUIDE_RECHECK_MS }?.first
        val has = known ?: (app.epg.range(pid) != null).also { hasGuide[pid] = it to now }
        if (!has) emptyList() else app.repository.searchProgrammes(pid, q)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "guide search failed", e)
        emptyList()
    }

    private fun onGuide(a: GuideAnswer) {
        // The same answer again (the page was started again: a StateFlow repeats its value).
        if (a == guide) return
        guide = a
        val p = shell.activePlaylist.value
        // A Stremio profile without TV catalogs has no Live TV to show them on.
        val mine = p != null && a.pid == p.id && a.matches.isNotEmpty() && (!p.isStremio || stremioLive)
        ui.onNow = if (mine) OnNow(a.q, a.matches, rows.count > 0) else null
        // Programmes count on Live TV (it isn't "empty" when only a programme matched).
        showCounts()
        root?.let { r ->
            r.removeCallbacks(switchTab)
            r.postDelayed(switchTab, SWITCH_SETTLE_MS)
        }
        updateState()
    }

    /** Whether channel matches follow "On now & next" (its "Channels" subheader). */
    private fun setOnNowChannels(on: Boolean) {
        val now = ui.onNow ?: return
        if (now.channels != on) ui.onNow = now.copy(channels = on)
    }

    /** "On now & next" on screen (Live TV results, the page shown): its times drawn again for now. */
    private fun refreshOnNowTimes() {
        if (root == null || isHidden || kind.value != Kind.LIVE || !ui.listShown || ui.onNow == null) return
        ui.minuteTick++
    }

    /** The programmes "On now & next" shows (whatever query they are for: they stay until the next answer). */
    private fun onNowCount(): Int = ui.onNow?.matches?.size ?: 0

    /** How many programme matches the Live TV tab has for [q] (0: none, or not known yet). */
    private fun guideCount(q: String): Int {
        val pid = shell.activePlaylist.value?.id ?: return 0
        return guide?.takeIf { it.pid == pid && it.q == q }?.matches?.size ?: 0
    }

    /** The guide hasn't answered [q] yet (and will be asked). */
    private fun guidePending(q: String): Boolean {
        if (!SearchR2.guideQuery(q)) return false
        val pid = shell.activePlaylist.value?.id ?: return false
        return guide?.let { it.pid == pid && it.q == q } != true
    }

    /** A tab's count for [q]: the counting query's, plus the programme matches on Live TV. */
    private fun countOf(c: Map<String, Int>, k: String, q: String): Int =
        (c[k] ?: 0) + if (k == Kind.LIVE) guideCount(q) else 0

    /**
     * "20 min left · on 3 channels", "at 21:00 · on BBC One", "tomorrow at 01:30 · on 2 channels",
     * and "Ended · on BBC One" for one that finished while the page stayed open (the minutes are
     * drawn again every minute, R2-16; the list is only asked again for a new query).
     */
    private fun programmeLine(ctx: android.content.Context, m: ProgrammeMatch, now: Long): String {
        val time = if (m.endMs <= now) {
            ctx.getString(R.string.r3s_programme_ended)
        } else if (m.startMs <= now) {
            val (h, min) = SearchR2.leftParts(SearchR2.minutesLeft(m.endMs, now))
            when {
                h == 0 -> ctx.getString(R.string.r2s_minutes_left, min)
                min == 0 -> ctx.getString(R.string.r2s_hours_left, h)
                else -> ctx.getString(R.string.r2s_hours_minutes_left, h, min)
            }
        } else {
            val at = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(m.startMs))
            ctx.getString(
                if (SearchR2.laterDay(m.startMs, now, TimeZone.getDefault())) R.string.r2s_starts_tomorrow_at else R.string.r2s_starts_at,
                at,
            )
        }
        val n = m.channels.size
        val where = if (n == 1) ctx.getString(R.string.r2s_on_channel, m.channels[0].name)
        else ctx.resources.getQuantityString(R.plurals.r2s_on_channels, n, n)
        return ctx.getString(R.string.r2s_programme_line, time, where)
    }

    /**
     * On now: its channel plays (several: the feeds as the channel list, so zapping and the
     * failover move between them, like Events now). Later: the programme's card, with Watch and
     * Remind me (which asks for the notification permission itself).
     */
    private fun openProgramme(m: ProgrammeMatch) {
        val act = activity ?: return
        val first = m.channels.firstOrNull() ?: return
        if (m.startMs > System.currentTimeMillis()) {
            val p = ProgrammeEntity(
                playlistId = first.playlistId, channelKey = first.tvgId.orEmpty(),
                startMs = m.startMs, endMs = m.endMs, title = m.title,
            )
            ProgrammeDialog.show(act, first, p, canCatchUp = false, onWatchLive = { playFeeds(m.channels) }, onCatchUp = {})
        } else playFeeds(m.channels)
    }

    private fun playFeeds(feeds: List<ChannelEntity>) {
        val ctx = context ?: return
        val first = feeds.firstOrNull() ?: return
        if (feeds.size == 1) Navigator.open(ctx, first)
        else Navigator.start(ctx, PlayerActivity.feedsIntent(ctx, first.playlistId, feeds.map { it.id }.toLongArray(), first.id))
    }

    /**
     * My List's films and series (their urls), following the database: the bookmarks on a Stremio
     * search's tiles (P37). One query for the whole list, never one per result, and nothing new
     * in the DAO (iptvPosters follows the same flow for its kind).
     */
    private fun myListUrls(repo: PlaylistRepository, pid: Long): Flow<Set<String>> =
        repo.observeFavoriteTitles(pid, listOf(Kind.MOVIE, Kind.SERIES), Int.MAX_VALUE)
            .map { favs -> favs.mapTo(HashSet()) { it.url } }
            .distinctUntilChanged()

    /** [r] with the bookmark [fav] (itself when it already has it). */
    private fun withFavorite(r: ChannelRow, fav: Boolean): ChannelRow = if (r.isFavorite == fav) r else r.copy(isFavorite = fav)

    /**
     * One search's titles in the order they are shown: the local matches first, then each addon
     * answer's new titles after them. A title is never moved or shown twice: an addon's copy of one
     * already there (the same Stremio key, or the same IMDb id under another addon's id) only fills
     * in what that tile lacks.
     */
    private inner class SearchMerge(private val playlistId: Long) {
        val rows = ArrayList<ChannelRow>()
        /** The addon titles among [rows], in order: what a complete search keeps in [addonCache]. */
        val metas = ArrayList<MetaPreview>()
        /** Stremio key or "imdb:tt..." -> index in [rows]. */
        private val index = HashMap<String, Int>()

        fun addLocal(list: List<ChannelRow>) {
            for (r in list) {
                val ch = r.channel
                if (ch.kind != Kind.MOVIE && ch.kind != Kind.SERIES) continue
                if (ch.url in index) continue
                val i = rows.size
                rows += r
                index[ch.url] = i
                imdbKey(Stremio.parseKey(ch.url)?.second)?.let { index.putIfAbsent(it, i) }
            }
        }

        /**
         * The first answers, already in addon order. The same title from two addons becomes one,
         * under its IMDb-keyed entry when there is one (MetaHub's art and most stream addons use it).
         */
        fun addBatch(items: List<MetaPreview>) {
            val merged = LinkedHashMap<String, MetaPreview>()
            for (m in items) {
                val k = imdbKey(m.imdbId ?: m.id) ?: (m.type + ":" + m.id)
                val have = merged[k]
                merged[k] = when {
                    have == null -> m
                    !have.id.startsWith("tt") && m.id.startsWith("tt") -> m.fillFrom(have)
                    else -> have.fillFrom(m)
                }
            }
            addAll(merged.values.toList())
        }

        fun addAll(items: List<MetaPreview>) = items.forEach { add(it) }

        private fun add(m: MetaPreview) {
            if (m.type != Stremio.TYPE_MOVIE && m.type != Stremio.TYPE_SERIES) return
            val url = Stremio.key(m.type, m.id)
            val imdb = imdbKey(m.imdbId ?: m.id)
            val line = factsLine(m)
            val at = index[url] ?: imdb?.let { index[it] }
            if (at != null) {
                val have = rows[at]
                val ch = have.channel
                if (line != null && facts[ch.url] == null) {
                    facts[ch.url] = line
                    factsDirty = true
                }
                rememberFacts(ch.url, ch.name, m)
                // A copy of a title already shown (a local match, another addon's) may be the one
                // that names its people.
                if (people[ch.url] == null) rememberPeople(ch.url, m)
                index.putIfAbsent(url, at)
                imdb?.let { index.putIfAbsent(it, at) }
                val oldLogo = ch.logo?.takeIf { it.isNotBlank() }
                val oldRating = ch.rating?.takeIf { it.isNotBlank() }
                val logo = oldLogo ?: m.poster?.takeIf { it.isNotBlank() }
                val rating = oldRating ?: m.imdbRating?.takeIf { it.isNotBlank() }
                if (logo != oldLogo || rating != oldRating) rows[at] = have.copy(channel = ch.copy(logo = logo, rating = rating))
                return
            }
            if (line != null) facts[url] = line
            rememberFacts(url, m.name, m)
            rememberPeople(url, m)
            val i = rows.size
            // Stable ids from the key, never the list index: a tile keeps its id as answers arrive.
            // No bookmark here: the grid puts My List's on as it is shown (P37).
            rows += ChannelRow(m.toTransientRow(playlistId, i).copy(id = stableId(url)), false)
            metas += m
            index[url] = i
            imdb?.let { index[it] = i }
        }

        private fun rememberPeople(url: String, m: MetaPreview) {
            val credits = SearchR2.Credits.of(m) ?: return
            people[url] = credits
            peopleVersion++
        }

        /**
         * What the filters know of [url] (D-09): the first copy's genres and release line, each
         * filled in from a later copy (another addon's) that has it, the year in [name] last.
         */
        private fun rememberFacts(url: String, name: String, m: MetaPreview) {
            val have = filterFacts[url]
            val genres = have?.genres?.takeIf { it.isNotEmpty() } ?: m.genres.filter { it.isNotBlank() }
            val release = have?.releaseInfo ?: m.releaseInfo?.takeIf { it.isNotBlank() } ?: Titles.year(name)
            val next = SearchFilters.Facts(genres, release)
            if (next == have) return
            filterFacts[url] = next
            factsVersion++
        }
    }

    private fun onSession(s: StremioSearch?) {
        val p = shell.activePlaylist.value
        if (s != null && p != null && s.pid == p.id && s.q == currentQuery()) {
            // The tabs count what the merged search holds (it only grows). Not while there's
            // nothing yet: "Movies 0" over the previous grid read as "nothing found".
            if (s.rows.isNotEmpty() || !s.asking || s.answered > 0) {
                // "Only their titles" on a tab: that tab counts the person's titles it shows. And
                // the Genre / Year filters: every kind counts what they leave (D-09).
                val f = personFilter.value
                val fs = filters.value
                fun count(k: String) = SearchFilters.apply(kindRows(s, k, f), fs.genre, fs.decade, factsFor).size
                setCounts(s.q, mapOf(Kind.MOVIE to count(Kind.MOVIE), Kind.SERIES to count(Kind.SERIES)))
            }
            if (!s.asking) maybeShowFailures(s)
        }
        updateState()
    }

    // ── The person card (P18 follow-up) ──

    /**
     * The person [s]'s query names, when two or more of its titles list them (cast, director or
     * writer, the whole name: [People.same]); null otherwise. Worked out again only when the
     * search or what is known of its people changed.
     */
    private fun personOf(s: StremioSearch): SearchR2.Person? {
        val key = "${s.pid}|${s.gen}|${s.rows.size}|$peopleVersion|${s.q}"
        if (key == personMemoKey) return personMemo
        personMemoKey = key
        personMemo = SearchR2.findPerson(s.q, s.rows.map { it.channel.url }) { people[it] }
        return personMemo
    }

    /**
     * The card over [s]'s grid on tab [k]: the person, their role and how many of the results
     * [shown] (this tab's, as the filters leave them) list them, and the "Only their titles" chip;
     * null: no person, or none of theirs here. Decided with the grid's own list, just before it
     * goes to the grid: the card is in place when the posters arrive (never pushed in above them a
     * frame later), and it stays while answers stream in (the count and the role change in place).
     */
    private fun personCardFor(pid: Long, s: StremioSearch, k: String, shown: List<ChannelRow>): PersonCard? {
        if (k == Kind.LIVE) return null
        val person = personOf(s) ?: return null
        val inTab = shown.count { it.channel.url in person.urls }
        if (inTab == 0) return null
        return PersonCard(
            pid = pid, q = s.q, kind = k, name = person.name, role = person.role, count = inTab,
            only = personFilter.value == PersonFilterKey(pid, s.q, k),
        )
    }

    /**
     * The grid is about to show [q]'s titles: a filter put back after a fold comes on again for
     * its own query (and is forgotten for any other), and a filter of another query goes off.
     */
    private fun settleFilter(pid: Long, q: String) {
        restoredFilter?.let { r ->
            restoredFilter = null
            if (r.pid == pid && r.q == q) {
                if (personFilter.value != r) personFilter.value = r
                return
            }
        }
        val f = personFilter.value
        if (f != null && (f.pid != pid || f.q != q)) personFilter.value = null
    }

    private fun togglePersonFilter(c: PersonCard) {
        val key = PersonFilterKey(c.pid, c.q, c.kind)
        personFilter.value = if (personFilter.value == key) null else key
    }

    /**
     * [s]'s titles of kind [k] as the grid lists them before the Genre / Year filters: with "Only
     * their titles" ([f]) on for this (profile, query, kind), only the person's.
     */
    private fun kindRows(s: StremioSearch, k: String, f: PersonFilterKey?): List<ChannelRow> {
        val mine = s.rows.filter { it.channel.kind == k }
        if (f != PersonFilterKey(s.pid, s.q, k)) return mine
        val p = personOf(s) ?: return mine
        return mine.filter { it.channel.url in p.urls }
    }

    /** What the filters know of [row]: its addons' answers, else (a title only on the phone) the year in its name. */
    private fun factsOf(row: ChannelRow): SearchFilters.Facts? {
        val ch = row.channel
        filterFacts[ch.url]?.let { return it }
        return Titles.year(ch.name)?.let { SearchFilters.Facts(emptyList(), it) }
    }

    private fun openPerson(c: PersonCard) {
        val act = activity as? androidx.appcompat.app.AppCompatActivity ?: return
        PersonSheet.show(act, c.pid, c.name, c.role, null, null)
    }

    /** Some addons didn't answer but there is something to show: say so, with Retry (B7). */
    private fun maybeShowFailures(s: StremioSearch) {
        if (root == null) return
        if (s.failedNames.isEmpty()) return
        val id = "${s.pid}|${s.q}|${s.gen}"
        if (hudShownFor == id) return
        if (!isResumed || isHidden) return
        // Nothing on this tab: the page itself says it, with Try again.
        if (s.rows.none { it.channel.kind == kind.value }) return
        hudShownFor = id
        ui.snack(viewLifecycleOwner.lifecycleScope, failedText(s), getString(R.string.retry), long = true) { retrySearch() }
    }

    private fun failedText(s: StremioSearch): String {
        val names = s.failedNames.filter { it.isNotBlank() }.distinct()
        return if (names.size == 1) getString(R.string.search_addon_no_answer, names[0])
        else {
            val n = names.size.coerceAtLeast(1)
            resources.getQuantityString(R.plurals.search_addons_no_answer, n, n)
        }
    }

    /** Try again / Retry: the addons are asked again (the cache entry dropped). */
    private fun retrySearch() {
        val p = shell.activePlaylist.value ?: return
        val q = currentQuery()
        if (!SearchR2.isQuery(q)) return
        addonCache.remove(cacheKey(p.id, q))
        retry.value = retry.value + 1
    }

    private fun currentQuery() = shell.searchQuery.value.trim()

    private fun currentSession(q: String): StremioSearch? {
        val pid = shell.activePlaylist.value?.id ?: return null
        return session?.value?.takeIf { it.pid == pid && it.q == q }
    }

    // ── Before typing (P29) ──

    /**
     * The blocks under Recent searches for one tab. Live TV: the channels watched last (and its
     * categories, for the Genre chip). Films and series: Popular right now (Stremio: the profile's
     * first catalog, Cinemeta's Popular; IPTV: top rated, else recently added) and chips to browse
     * (Stremio: the genres its addon's catalog knows, to Discover; IPTV: pinned categories, then
     * the biggest), plus, for the Year chip, the years of the profile's year catalog (Stremio).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun browseFlow(app: LumoraApp, pid: Long, stremio: Boolean, k: String, hide: Boolean): Flow<Browse> {
        val repo = app.repository
        if (k == Kind.LIVE) {
            // The categories only feed the Genre chip (chipsTitle stays null: no block for them).
            return combine(repo.observeRecentChannels(pid), repo.observeGroups(pid, Kind.LIVE, hide)) { list, groups ->
                Browse(
                    pid, k, recent = list.filter { it.kind == Kind.LIVE }.take(RECENT_CHANNELS),
                    chips = categoryChips(app, pid, k, groups),
                )
            }
        }
        val movies = k == Kind.MOVIE
        val type = if (movies) Stremio.TYPE_MOVIE else Stremio.TYPE_SERIES
        val popular: Flow<Pair<String, List<ChannelEntity>>?> = if (stremio) {
            val title = getString(R.string.search_popular_now)
            repo.observeGroups(pid, k, hide)
                .map { groups -> firstCatalog(repo, groups) }
                .distinctUntilChanged()
                .flatMapLatest { g ->
                    if (g == null) flowOf(null) else repo.observeGroupPreview(pid, k, g).map { title to it }
                }
        } else {
            val top = getString(if (movies) R.string.home_top_movies else R.string.home_top_series)
            val newest = getString(if (movies) R.string.home_new_movies else R.string.home_new_series)
            val playlist = getString(R.string.search_from_playlist)
            combine(repo.observeTopRated(pid, k, hide), repo.observeRecentlyAdded(pid, k, hide)) { rated, added ->
                when {
                    rated.isNotEmpty() -> top to rated
                    // Without dates the "newest" are simply the playlist's first titles: said so.
                    added.isNotEmpty() -> (if (added.first().addedAt != null) newest else playlist) to added
                    else -> null
                }
            }
        }
        val chips: Flow<Pair<String, List<BrowseChip>>?> = if (stremio) {
            val title = getString(R.string.search_browse_genres)
            app.stremioFor(pid).addons.map { addons ->
                // Only genres the catalog lists: an unknown one answers its unfiltered Popular list.
                val src = GenreCatalogs.sources(addons, type).firstOrNull() ?: return@map null
                val list = src.options.filter { it.isNotBlank() && !(hide && looksAdult(it)) }.take(GENRE_CHIPS)
                    .map { g -> BrowseChip(g, k, genre = g, addonBase = src.addon.base, catalogId = src.catalog.id) }
                if (list.isEmpty()) null else title to list
            }.flowOn(Dispatchers.Default) // manifests are parsed (once each)
        } else {
            val title = getString(R.string.search_browse_categories)
            repo.observeGroups(pid, k, hide).map { groups ->
                categoryChips(app, pid, k, groups).takeIf { it.isNotEmpty() }?.let { title to it }
            }
        }
        // The Year chip's way in (Stremio): the first year catalog (Cinemeta's "New"), newest first.
        val years: Flow<YearSource?> = if (stremio) {
            app.stremioFor(pid).addons.map { addons ->
                val src = GenreCatalogs.yearSources(addons, type).firstOrNull() ?: return@map null
                val list = src.options.filter { it.isNotBlank() }.distinct().sortedDescending().take(YEAR_OPTIONS)
                if (list.isEmpty()) null else YearSource(src.addon.base, src.catalog.id, list)
            }.flowOn(Dispatchers.Default)
        } else flowOf(null)
        return combine(popular, chips, years) { pop, ch, yr ->
            Browse(
                pid, k,
                popularTitle = pop?.first, popular = pop?.second.orEmpty().take(POPULAR_ROWS),
                chipsTitle = ch?.first, chips = ch?.second.orEmpty(),
                years = yr,
            )
        }
    }

    /** The profile's first catalog row (not My List's own group, nor an imported "Popular in <genre>"). */
    private fun firstCatalog(repo: PlaylistRepository, groups: List<GroupCount>): String? {
        val own = groups.filter { it.count > 0 && it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }
        return (own.firstOrNull { !repo.isGenreGroup(it.name) } ?: own.firstOrNull())?.name
    }

    /** Pinned categories first (in the user's order), then the biggest of the visible ones. */
    private fun categoryChips(app: LumoraApp, pid: Long, k: String, groups: List<GroupCount>): List<BrowseChip> {
        val visible = groups.filter { it.count > 0 && it.name.isNotBlank() && it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }
        val pinned = app.categoryPrefs.pinned(pid, k).toSet()
        val ordered = visible.filter { it.name in pinned } + visible.filter { it.name !in pinned }.sortedByDescending { it.count }
        return ordered.take(CATEGORY_CHIPS).map { BrowseChip(it.name, k, group = it.name) }
    }

    /** New data for a block: the idle column follows (the recents are left alone). */
    private fun showBrowse(br: Browse?) {
        browse = br
        if (root == null) return
        updateState()
    }

    /**
     * The idle column for the page now: the recent searches (the newest [RECENTS_SHOWN]), then the
     * current tab's blocks (another tab's or profile's data never shows).
     */
    private fun idleModel(pid: Long?, stremio: Boolean): IdleModel {
        val br = browse?.takeIf { pid != null && it.pid == pid && it.kind == kind.value }
        val recent = shownRecents ?: recents.list(stremio).distinct().take(RECENTS_SHOWN).also { shownRecents = it }
        // Each title once (a playlist can list one twice): the column's rows are keyed by it.
        val popular = br?.takeIf { it.popularTitle != null }?.popular.orEmpty().distinctBy { it.url }
        val chips = br?.takeIf { it.chipsTitle != null }?.chips.orEmpty()
        return IdleModel(
            recents = recent,
            popularTitle = br?.popularTitle?.takeIf { popular.isNotEmpty() },
            popular = popular.map { PopularItem(it, popularLine(it)) },
            genresTitle = br?.chipsTitle?.takeIf { chips.isNotEmpty() },
            genres = chips,
            recentChannels = br?.recent.orEmpty().distinctBy { it.url },
        )
    }

    /**
     * "Series · 2021 · ★ 7.7": the kind, the year where it is already known, the rating (the model's
     * line; Popular right now shows Top 10 cards since round 1, with the rating on the poster and
     * no line, so no saved meta is read for a year any more).
     */
    private fun popularLine(ch: ChannelEntity): String {
        val kindLabel = getString(if (ch.kind == Kind.SERIES) R.string.cine_search_kind_series else R.string.cine_search_kind_movie)
        val year = filterFacts[ch.url]?.releaseInfo?.let { SearchFilters.yearOf(it)?.toString() } ?: Titles.year(ch.name)
        return listOfNotNull(kindLabel, year, ratingLabel(ch.rating)).joinToString(" · ")
    }

    /** Stremio: Discover on that genre; IPTV: the category's list. */
    private fun openChip(chip: BrowseChip) {
        val pid = browse?.pid ?: return
        val ctx = context ?: return
        val intent = if (chip.group != null) {
            ChannelsActivity.intent(ctx, pid, chip.kind, chip.group, group = chip.group)
        } else {
            DiscoverActivity.intent(ctx, pid, chip.kind, chip.addonBase, chip.catalogId, chip.genre)
        }
        Navigator.start(ctx, intent)
    }

    // ── A pasted link (P36) ──

    /**
     * A link in the field: its ONE card where the results would be (under a "Pasted link" header),
     * and nothing of a search on screen. The filter row goes too (a Type or a Genre means nothing
     * for a link); the query stays in the field, so a fold or a profile switch brings the same card back.
     */
    private fun showLink(link: SearchLinks.Link) {
        val r = root ?: return
        ui.filtersShown = false
        ui.listShown = false
        ui.gridShown = false
        ui.gridDim = false
        ui.progress = false
        r.removeCallbacks(remember)
        r.removeCallbacks(recheck)
        ui.idleShown = false
        shownRecents = null
        ui.empty = null
        ui.skeleton = false
        // The Stremio profile in use (null: IPTV, where titles and addons can't be opened).
        val pid = shell.activePlaylist.value?.takeIf { it.isStremio }?.id
        val ctx = requireContext()
        ui.link = when {
            link is SearchLinks.Link.Play -> {
                val n = link.entries.size
                linkCard(
                    sig = "play|" + link.entries.joinToString("\n") { it.url },
                    icon = LinkIcon.PLAY,
                    title = resources.getQuantityString(R.plurals.r3s_link_play, n, n),
                    line = SearchLinks.playDetail(link.entries),
                ) { Navigator.start(ctx, PlayerActivity.linksIntent(ctx, link.entries)) }
            }
            // IPTV: titles and addons are Stremio's. Said in one line, nothing to tap.
            pid == null -> linkCard("switch", LinkIcon.INFO, getString(R.string.r3s_link_switch_to_stremio), null, action = null)
            link is SearchLinks.Link.Addon -> {
                val installed = installedAddonName(pid, link.url)
                val line = if (installed != null) getString(R.string.r3s_link_installed_line, installed) else SearchLinks.host(link.url)
                // The dialog asks the parental PIN itself when one is set (R2-13): Search is no
                // way around it. It survives a fold, and installs into this profile.
                linkCard("addon|$pid|${link.url}|$installed", LinkIcon.ADDON, getString(R.string.r3s_link_install), line) {
                    activity?.let { InstallAddonDialog.show(it, link.url, pid) }
                }
            }
            link is SearchLinks.Link.Title -> titleLink(pid, link.imdbId)
            else -> null
        }
    }

    /** A link card; what tells another link from a new state of the same one is [sig] without its last part. */
    private fun linkCard(
        sig: String,
        icon: LinkIcon?,
        title: String,
        line: String?,
        loading: Boolean = false,
        poster: String? = null,
        trailing: LinkTrailing = LinkTrailing.CHEVRON,
        description: String? = null,
        action: (() -> Unit)?,
    ) = LinkCard(sig, sig.substringBeforeLast('|'), icon, title, line, loading, poster, trailing, description, action)

    /** No link in the field: the card goes and the filters come back. */
    private fun hideLink() {
        ui.filtersShown = true
        linkJob?.cancel()
        linkJob = null
        linkTitle = null
        ui.link = null
    }

    /**
     * "Open title" (Stremio): the IMDb id's type asked of the profile's addons ([lookUpTitle]), the
     * loading indicator and a quiet bar meanwhile; then the title's name, kind and year (a tap opens
     * its page), or "Not found · tap to try again".
     */
    private fun titleLink(pid: Long, imdbId: String): LinkCard {
        val t = linkTitle?.takeIf { it.pid == pid && it.imdbId == imdbId } ?: lookUpTitle(pid, imdbId)
        val title = getString(R.string.r3s_link_open_title)
        val m = t.preview
        val type = t.type
        return when {
            t.state == LinkTitle.LOOKING -> linkCard(
                "title|$pid|$imdbId|looking", null, title, null, loading = true,
                description = getString(R.string.r3s_link_looking_up, imdbId), action = null,
            )
            t.state == LinkTitle.FOUND && m != null && type != null -> {
                val kindLabel = getString(if (type == Stremio.TYPE_SERIES) R.string.cine_search_kind_series else R.string.cine_search_kind_movie)
                val line = listOfNotNull(m.name.trim(), kindLabel, SearchFilters.yearOf(m.releaseInfo)?.toString()).joinToString(" · ")
                linkCard(
                    "title|$pid|$imdbId|found|$type", null, title, line,
                    poster = m.poster?.takeIf { it.isNotBlank() } ?: LinkCard.NO_POSTER,
                ) {
                    // A transient row (not in the database: a negative id), as search results are.
                    val url = Stremio.key(type, imdbId)
                    val row = m.copy(id = imdbId, type = type).toTransientRow(pid, 0).copy(id = stableId(url))
                    context?.let { Navigator.open(it, row) }
                }
            }
            else -> linkCard(
                "title|$pid|$imdbId|missing", null, title, getString(R.string.r3s_link_not_found),
                poster = LinkCard.NO_POSTER, trailing = LinkTrailing.REFRESH,
            ) {
                lookUpTitle(pid, imdbId, again = true)
                updateState()
            }
        }
    }

    /** The name of [link]'s addon when this profile has it already (null: it hasn't). */
    private fun installedAddonName(pid: Long, link: String): String? {
        val want = Stremio.normalizeManifestUrl(link) ?: return null
        return requireContext().app.stremioFor(pid).addons.value
            .firstOrNull { Stremio.normalizeManifestUrl(it.manifestUrl) == want }?.manifest?.name?.takeIf { it.isNotBlank() }
    }

    /**
     * Asks [pid]'s addons what [imdbId] is, a film and a series side by side (a saved copy does:
     * only the name and poster are needed). The first answer with a name gets the other a moment
     * longer (an addon rarely answers both); both answers go to [SearchLinks.titleType]. The
     * answer is kept for this page only (never saved), and the card is bound again after it in a
     * posted block (the lookup may finish before this returns). Returns the state now.
     */
    private fun lookUpTitle(pid: Long, imdbId: String, again: Boolean = false): LinkTitle {
        linkTitle?.takeIf { !again && it.pid == pid && it.imdbId == imdbId }?.let { return it }
        linkJob?.cancel()
        val asking = LinkTitle(pid, imdbId, LinkTitle.LOOKING)
        linkTitle = asking
        val repo = requireContext().app.stremioFor(pid)
        linkJob = viewLifecycleOwner.lifecycleScope.launch {
            val found = resolveTitle(repo, imdbId)
            if (linkTitle !== asking) return@launch
            linkTitle = if (found == null) LinkTitle(pid, imdbId, LinkTitle.MISSING)
            else LinkTitle(pid, imdbId, LinkTitle.FOUND, found.first, found.second)
            root?.post { updateState() }
        }
        return linkTitle ?: asking
    }

    /** (type, preview) of [imdbId] from [repo]'s addons; null: neither as a film nor as a series. */
    private suspend fun resolveTitle(repo: StremioRepository, imdbId: String): Pair<String, MetaPreview>? = coroutineScope {
        val movie = async { askMeta(repo, Stremio.TYPE_MOVIE, imdbId) }
        val series = async { askMeta(repo, Stremio.TYPE_SERIES, imdbId) }
        select<Unit> {
            movie.onAwait { }
            series.onAwait { }
        }
        val first = if (movie.isCompleted) movie else series
        val other = if (first === movie) series else movie
        if (first.await()?.preview?.name.isNullOrBlank()) {
            other.await()
        } else if (withTimeoutOrNull(OTHER_TYPE_WAIT_MS) { other.await() } == null) {
            // Not in time (or nothing): the first answer decides; the other isn't waited for.
            other.cancel()
        }
        // askMeta never throws but for its own cancellation: a finished one that wasn't cancelled has its answer.
        val mv = if (movie.isCompleted && !movie.isCancelled) movie.await() else null
        val sr = if (series.isCompleted && !series.isCancelled) series.await() else null
        when (SearchLinks.titleType(mv?.preview?.name, sr?.preview?.name, sr?.videos?.size ?: 0)) {
            Stremio.TYPE_MOVIE -> mv?.let { Stremio.TYPE_MOVIE to it.preview }
            Stremio.TYPE_SERIES -> sr?.let { Stremio.TYPE_SERIES to it.preview }
            else -> null
        }
    }

    /**
     * One meta from [repo] (a saved copy will do), or null: no addon has it, or asking failed (a
     * failure is only "not found" for this card, never kept). Our own cancellation goes on up; the
     * shared fetch's (the repository's, not ours) is just no answer.
     */
    private suspend fun askMeta(repo: StremioRepository, type: String, id: String): Meta? = try {
        repo.meta(type, id, saved = true)
    } catch (c: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "link lookup failed", e)
        null
    }

    // ── Page state ──

    /** The field MainActivity floats over this page (null only before it has made one). */
    private val pill: SearchPill? get() = activity?.let { SearchPill.of(it) }

    /**
     * Where the field is: the title sits 4dp under its usual top, the stack 16dp under its bottom
     * edge. The field's top is under the status bar (SearchPill.topEdge); with no field yet, the
     * status bar's height plus the field's gap, never 0 (the title was drawn behind the clock).
     */
    private fun layoutUnderPill() {
        val r = root ?: return
        val p = pill
        val top: Int
        val bottom: Int
        if (p != null && p.topEdge > 0) {
            top = p.topEdge
            bottom = p.bottomEdge
        } else {
            val d = resources.displayMetrics.density
            val status = ViewCompat.getRootWindowInsets(r)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            top = status + (PILL_GAP_DP * d).roundToInt()
            bottom = top + (PILL_HEIGHT_DP * d).roundToInt()
        }
        if (ui.fieldTopPx != top) ui.fieldTopPx = top
        if (ui.fieldBottomPx != bottom) ui.fieldBottomPx = bottom
    }

    /**
     * Room for the floating tab bar at the bottom (the View lists' padForFloatingBar rule), plus
     * what rides above it (the download pill while it has something to say,
     * FloatingBarHider.extraRoom, W6-DLVISIBLE): the last row and the snackbar stay clear of it.
     */
    private fun updateBarPad() {
        val r = root ?: return
        if (!r.isAttachedToWindow) return
        val bar = (activity as? MainActivity)?.floatingBar ?: return
        val d = resources.displayMetrics.density
        val gap = (BAR_GAP_DP * d).toInt()
        val navInset = ViewCompat.getRootWindowInsets(r)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val extra = FloatingBarHider.of(bar).extraRoom
        ui.barPadPx = extra + if (bar.visibility != View.VISIBLE || bar.height == 0) navInset + gap else {
            val loc = IntArray(2)
            val top = r.rootView
            top.getLocationOnScreen(loc)
            val screenBottom = loc[1] + top.height
            bar.getLocationOnScreen(loc)
            // Room for the bar at full size, also while it shrinks to icons.
            val full = maxOf(bar.height, FloatingBarHider.of(bar).fullHeight)
            val barTop = loc[1] - bar.translationY.toInt() + bar.height - full
            (screenBottom - barTop + gap).coerceAtLeast(gap)
        }
    }

    /**
     * The title's height (px): measured once drawn; before that, one line of its type (the lift is
     * corrected, at once, when the measure differs).
     */
    private fun titleHeight(): Int = titlePx.takeIf { it > 0 }
        ?: TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TITLE_LINE_SP, resources.displayMetrics).roundToInt()

    override fun onTitleHeight(px: Int) {
        if (px <= 0 || px == titlePx) return
        titlePx = px
        // The lift follows at once (a second line at a large font size).
        root?.post {
            if (root != null && ui.mode == SearchMoods.Mode.IDLE) applyLook(shownMode ?: SearchMoods.Mode.IDLE, instant = true)
        }
    }

    /**
     * The look of [mode] (Lumora, SearchMoods): idle, the title shown, the field lowered under it
     * and, under the field, MOODS with the chips; a mood's titles, the field at its usual place with
     * the chips under it; typing, the field up and the chips only over a mood (dimmed). The page
     * moves on the field's own spring for the user's change on a page on screen; at once after a
     * fold or restore, on a hidden page and the first time.
     */
    private fun applyLook(mode: SearchMoods.Mode, instant: Boolean = false) {
        val r = root ?: return
        val idle = mode == SearchMoods.Mode.IDLE
        if (!idle) idleCollapsed = false
        // Idle with the column scrolled down: the header collapses (the field at its usual place,
        // no title, no MOODS), so the results get the screen (round 1 critics: 42% of the cover
        // screen stayed pinned over a cut-off list).
        val open = idle && !idleCollapsed
        val lift = if (open) SearchR2.idleLiftPx(titleHeight(), resources.displayMetrics.density) else 0
        val dial = SearchMoods.dialShown(mode, moodsAvailable(), mood.value != null) && !(idle && idleCollapsed)
        // The field: given the lift whenever it doesn't have it (closed, it keeps it for its next
        // open, which grows out of the chip and lowers together).
        pill?.let { p -> if (p.lift != lift) p.setLift(lift, animate = !instantLift && !instant) }
        val onScreen = !isHidden && r.isAttachedToWindow && r.isShown
        ui.instant = !lookApplied || instant || instantLift || !onScreen
        lookApplied = true
        ui.mode = mode
        ui.liftPx = lift
        ui.dialShown = dial
        ui.dialAlpha = if (dial) SearchMoods.dialAlpha(mode) else 0f
    }

    // ── Moods and the field (Lumora L-09) ──

    /** The activity's LumenHost, while the activity lives (never made again for one going away). */
    private fun lumenHost(): LumenHost? {
        val act = activity ?: return null
        if (!act.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return null
        return LumenHost.of(act)
    }

    /** Moods are a Stremio profile's (their recipes run over its addons' catalogs). */
    private fun moodsAvailable(): Boolean = shell.activePlaylist.value?.isStremio == true

    /**
     * The breathing field (112% of the page, centred, so its drift never shows an edge) and the
     * touches that keep it breathing; Back for a picked mood. Once per view.
     */
    private fun setupField(r: SearchPageFrame, f: BreathingField) {
        r.addOnLayoutChangeListener { _, l, t, rr, btm, _, _, _, _ ->
            val w = ((rr - l) * SearchMoods.FIELD_SCALE).roundToInt()
            val h = ((btm - t) * SearchMoods.FIELD_SCALE).roundToInt()
            val lp = f.layoutParams
            if (w > 0 && h > 0 && (lp.width != w || lp.height != h)) f.post {
                f.updateLayoutParams<FrameLayout.LayoutParams> {
                    width = w
                    height = h
                }
            }
        }
        r.onTouchDown = { if (f.visibility == View.VISIBLE) f.touched() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, moodBack)
        if (!isHidden) {
            pill?.onBack = { clearMood() }
            applyLumen(animate = false)
        }
        syncMoodBack()
    }

    /** Back (the field's arrow, the system's) clears a picked mood while Search is on screen. */
    private fun syncMoodBack() {
        moodBack.isEnabled = mood.value != null && !isHidden && root != null
        pill?.canUndo = moodBack.isEnabled
    }

    /**
     * The mood picked on the chips ([fromDial]), or by code (a restore, Back, the profile). Picked
     * while typing: the text goes, the mood's titles take the page. The page, the field and the bar
     * fade to the mood's colours (or back).
     */
    private fun setMood(m: Mood?, fromDial: Boolean) {
        if (mood.value == m) return
        mood.value = m
        ui.moods.selected = m
        // Picked by code: its chip comes into view.
        if (!fromDial && m != null) ui.moods.reveal++
        syncMoodBack()
        if (m != null && SearchMoods.pickClearsQuery(shownMode, m) && currentQuery().isNotEmpty()) {
            // The field empties (it tells the page at once): the mood's titles come up.
            pill?.setQuery("")
        }
        applyLumen(animate = true)
        updateState()
    }

    /** The field's back arrow or Back: the mood goes and the page is idle again. False: no mood. */
    private fun clearMood(): Boolean {
        if (mood.value == null || root == null || isHidden) return false
        setMood(null, fromDial = false)
        return true
    }

    /**
     * The page's light (D.2, G.4): the picked mood's palette, else the last title palette the app
     * showed. Shown on the activity's LumenHost too (the bar keeps it, and the M3E theme takes its
     * colours from it) and on the breathing field (the title's backdrop
     * from Coil's cache when it is a Stremio title; a mood is its own colour). Living art off: no
     * field (LumenHost keeps the system palette) and the page takes the theme's surface.
     */
    private fun applyLumen(animate: Boolean) {
        val f = field ?: return
        if (isHidden) return
        val host = lumenHost() ?: return
        val m = mood.value
        val p: ArtPalette? = m?.palette() ?: lastArt
        if (p == null) host.clear(this) else host.show(p, owner = this, animate = animate)
        val living = LumoraPrefs.livingArt(requireContext())
        ui.livingArt = living
        if (f.isVisible != living) f.isVisible = living
        if (living) {
            f.still = false
            f.show(p, if (m == null) p?.let { SearchMoods.backdropKeyUrl(it.key, it.source)?.let { url -> TitleArt.backdrop(url) } } else null, null, animate)
        }
    }

    /** On mobile data (or any metered network): the mood engine asks less (G.3). */
    private fun metered(ctx: Context): Boolean = try {
        ctx.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    } catch (_: Exception) {
        true
    }

    /** The mood's (profile, mood, type) for the page now; null: no mood, or not a Stremio profile. */
    private fun moodKeyNow(): MoodKey? {
        val m = mood.value ?: return null
        val p = shell.activePlaylist.value?.takeIf { it.isStremio } ?: return null
        return MoodKey(p.id, m, SearchMoods.typeFor(kind.value))
    }

    /** The mood's titles asked for, unless they are (or are being) asked already for the same key. */
    private fun ensureMood() {
        val key = moodKeyNow() ?: return
        if (moodLoad.value?.key == key) return
        loadMood(key)
    }

    /** Try again: the same mood asked again. */
    private fun retryMood() {
        val key = moodKeyNow() ?: return
        loadMood(key)
    }

    /**
     * [key]'s titles (MoodEngine, G.2 / G.3): its copy made earlier at once when there is one (read
     * off the main thread), then the engine's answer. First good answer wins: titles already on
     * screen are never swapped under the user. Only real answers count; a failure with nothing to
     * show is the error with Try again. No speculative art: the grid loads what it shows.
     */
    private fun loadMood(key: MoodKey) {
        moodJob?.cancel()
        moodLoad.value = MoodLoad(key, loading = true, failed = false, items = emptyList())
        val ctx = requireContext()
        val app = ctx.app
        moodJob = viewLifecycleOwner.lifecycleScope.launch {
            val engine = MoodEngine(app, key.pid)
            val quick = try {
                withContext(Dispatchers.IO) { engine.cached(key.mood, key.type) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!quick.isNullOrEmpty() && moodLoad.value?.key == key) {
                moodLoad.value = MoodLoad(key, loading = true, failed = false, items = quick)
            }
            val answer = try {
                engine.titles(key.mood, key.type, metered(ctx), emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "mood titles failed", e)
                null
            }
            val now = moodLoad.value
            if (now?.key != key) return@launch
            moodLoad.value = SearchMoods.settle(now.items, answer?.items, answer == null || answer.failed)
                .let { (items, failed) -> MoodLoad(key, loading = false, failed = failed, items = items) }
        }
    }

    /** A mood's titles on its grid, each with My List's bookmark as it is now (P37's way). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun followMoodTitles(repo: PlaylistRepository) {
        val favs: Flow<Set<String>> = shell.activePlaylist.map { p -> p?.takeIf { it.isStremio }?.id }.distinctUntilChanged()
            .flatMapLatest { pid -> if (pid == null) flowOf(emptySet<String>()) else myListUrls(repo, pid) }
        combine(moodLoad, favs) { load, f -> load to f }.collectLatest { (load, f) ->
            val key = load?.key
            val items = load?.items.orEmpty()
            val rows = if (key == null) emptyList<ChannelRow>() else items.mapIndexed { i, m ->
                val url = Stremio.key(m.type, m.id)
                factsLine(m)?.let { moodFacts[url] = it }
                ChannelRow(m.toTransientRow(key.pid, i).copy(id = stableId(url)), url in f)
            }
            moodPendingKey = key?.takeIf { rows.isNotEmpty() }
            moodPosters.submitData(PagingData.from(rows.distinctBy { it.channel.id }))
        }
    }

    /**
     * A mood's titles in the idle column's place (G.1): the header ("Tense"), then the grid;
     * loading tiles in its shape while it loads; the empty language with Try again when it failed;
     * a line when nothing fits.
     */
    private fun showMoodResult() {
        ui.idleShown = false
        shownRecents = null
        ui.empty = null
        val m = mood.value ?: return
        ensureMood()
        val load = moodLoad.value
        val label = getString(m.label)
        val shownHere = load != null && moodShownKey == load.key && moodPosters.count > 0
        val show = SearchMoods.show(
            loading = load == null || load.loading || (load.items.isNotEmpty() && !shownHere),
            failed = load?.failed == true,
            count = if (shownHere) moodPosters.count else 0,
        )
        val empty = when (show) {
            SearchMoods.Show.ERROR -> EmptyModel(
                EmptyIcon.INFO, getString(R.string.lumora_search_mood_failed, label), getString(R.string.lumora_search_mood_failed_hint),
                retry = true, retryLabel = getString(R.string.lumora_search_try_again),
            )
            SearchMoods.Show.EMPTY -> EmptyModel(
                EmptyIcon.SEARCH, getString(R.string.lumora_search_mood_none, label), getString(R.string.lumora_search_mood_none_hint),
            )
            else -> null
        }
        ui.moodBody = MoodBody(getString(R.string.lumora_search_mood_header, label), getString(R.string.lumora_search_mood_subtitle), show, empty)
        ui.moodShown = true
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) {
            // Search closed: a hidden page clears its owner (B.8), its field holds still, and the
            // next search starts on the idle page (the mood goes with this one).
            lumenHost()?.clear(this)
            field?.still = true
            if (mood.value != null) setMood(null, fromDial = false)
            moodBack.isEnabled = false
            pill?.canUndo = false
            // An open long-press menu (the kit's overlay) goes with the page.
            if (ui.menu != null) (activity as? androidx.activity.ComponentActivity)?.let {
                com.fahadali.lumora.ui.m3e.components.LumoraOverlay.dismiss(it, com.fahadali.lumora.ui.m3e.components.LumoraOverlay.MENU_TAG)
            }
            ui.menu = null
            ui.backup = null
            removeGhost()
        } else {
            field?.still = false
            pill?.onBack = { clearMood() }
            applyLumen(animate = true)
            syncMoodBack()
        }
        if (!hidden) {
            // A new search: the smart tab switch may help again.
            userPickedTab = false
            view?.post { layoutUnderPill(); updateState() }
            selectHintTab()
            // "20 min left" was true when it was drawn: the programmes say how long they have now.
            ui.minuteTick++
            updateState()
        }
    }

    /** A Stremio profile with TV / channel catalogs (their channels search like IPTV's). */
    private var stremioLive = false

    /** Whether the Type menu offers Live TV: IPTV always, Stremio only with TV catalogs (as the tabs did). */
    private fun liveAllowed(): Boolean = shell.activePlaylist.value?.isStremio != true || stremioLive

    /** Stremio without live channels: no Live TV in the Type menu (and start on Movies). */
    private fun applySourceTabs() {
        if (root == null) return
        if (!liveAllowed() && kind.value == Kind.LIVE) selectTab(1)
        updateState()
    }

    private fun selectHintTab() {
        if (root == null) return
        applySourceTabs()
        // Back after a fold: the Type that was on screen, not the one search was opened from.
        restoredKind?.let { k ->
            restoredKind = null
            if (k != Kind.LIVE || liveAllowed()) selectTab(kinds.indexOf(k))
            return
        }
        if (shell.activePlaylist.value?.isStremio == true && shell.searchKindHint == Kind.LIVE) return
        val i = kinds.indexOf(shell.searchKindHint).coerceAtLeast(0)
        if (kinds.indexOf(kind.value) != i) selectTab(i)
    }

    /** By code (the hint, the smart switch, a fold): not the user's pick. */
    private fun selectTab(i: Int) {
        val k = kinds.getOrNull(i) ?: return
        if (kind.value != k) kind.value = k
    }

    private val tabNames = listOf(R.string.tab_live, R.string.tab_movies, R.string.tab_series)

    /** Counts for [q] are in: on the tabs ("Movies 20"), then maybe a better tab. */
    private fun setCounts(q: String, c: Map<String, Int>) {
        // Stremio's come in parts (channels, then the search as it fills in): the same query adds up.
        counts = if (countsFor == q) counts.orEmpty() + c else c
        countsFor = q
        showCounts()
        val r = root ?: return
        r.removeCallbacks(switchTab)
        r.postDelayed(switchTab, SWITCH_SETTLE_MS)
    }

    /**
     * The Type chip (it replaced the tabs, docs 13.6): the kind on screen and its count ("Movies
     * 24", 999+ past that; no count before a query), and in its menu every kind the profile has,
     * each with its count.
     */
    private fun showCounts() {
        if (root == null) return
        val q = currentQuery()
        val c = counts?.takeIf { SearchR2.isQuery(q) && countsFor == q }
        val options = kinds.filter { it != Kind.LIVE || liveAllowed() }.map { k ->
            val name = getString(tabNames[kinds.indexOf(k)])
            val n = c?.let { countOf(it, k, q) }
            if (n != null && n > COUNT_CAP) ChipOption(k, name, null, capped = true) else ChipOption(k, name, n)
        }
        ui.typeChip = ChipModel(getString(R.string.cine_search_type), options, kind.value, clearable = false, enabled = true)
    }

    /**
     * The tab on screen has nothing and another has results: go there (searching a film's name
     * from IPTV used to stay on Live TV saying "No results"). Only once the counts are settled for
     * the query on screen (a Stremio search: once every addon has answered), and never after the
     * user picked a tab: tabs mustn't jump while typing or while results stream in.
     */
    private fun maybeSwitchTab() {
        if (root == null) return
        val q = currentQuery()
        val c = counts ?: return
        if (userPickedTab || countsFor != q || !SearchR2.isQuery(q)) return
        val stremio = shell.activePlaylist.value?.isStremio == true
        if (stremio && currentSession(q)?.asking != false) return
        val here = kind.value
        // Live TV isn't empty while the guide may still answer (a programme counts there).
        if (here == Kind.LIVE && guidePending(q)) return
        if (countOf(c, here, q) > 0) return
        val target = kinds.indices.firstOrNull { i -> !(stremio && kinds[i] == Kind.LIVE) && countOf(c, kinds[i], q) > 0 } ?: return
        selectTab(target)
    }

    private fun updateState() {
        val r = root ?: return
        val q = currentQuery()
        layoutUnderPill()
        // The query is back in the field: nothing left to wait for.
        if (q.isNotEmpty()) restoredQuery = null
        // A pasted link (P36): its one card, nothing searched. Just after a fold, the link the field
        // is about to get back already has its card (no flash of the idle column meanwhile).
        val link = SearchLinks.of(q.ifEmpty { restoredQuery.orEmpty() })
        // Idle until the first character (one letter isn't a search yet, but the field rises); with
        // a mood picked and the field empty, the mood's titles (Lumora).
        val mode = SearchMoods.mode(q, restoredQuery != null, mood.value != null, link != null)
        shownMode = mode
        applyLook(mode)
        if (mode != SearchMoods.Mode.MOOD) ui.moodShown = false
        if (link != null) {
            showLink(link)
            return
        }
        hideLink()
        showCounts()
        bindFilterChips(q)
        val p = shell.activePlaylist.value
        val stremio = p?.isStremio == true
        val live = kind.value == Kind.LIVE
        // The grid the addons fill (Stremio films / series).
        val addonGrid = stremio && !live
        // A query that folds to nothing ("--", B15) is not a search: no list, no addon, the hint.
        val typing = SearchR2.isQuery(q)
        val settled = query?.value == q
        // Live TV: the channels and the programmes of "On now & next" above them.
        val count = if (live) rows.count + onNowCount() else posters.count
        val s = currentSession(q)
        val shownHere = if (live) rowsShownQ == q else postersShownQ == q && postersShownKind == kind.value
        val asking = addonGrid && typing && (s == null || s.asking)
        // An older query's titles kept on screen until the new search has something.
        val stale = addonGrid && typing && count > 0 && !shownHere
        // Live TV with nothing yet isn't "No results" while the guide may still answer.
        val guideWait = live && typing && guidePending(q)
        val loading = typing && (!settled || !shownHere || asking || guideWait || (if (live) rowsLoading else postersLoading))
        val showResults = typing && count > 0

        ui.listShown = showResults && live
        ui.gridShown = showResults && !live
        ui.gridDim = stale
        ui.progress = showResults && !live && (stale || asking)
        r.removeCallbacks(remember)
        if (showResults && !stale) r.postDelayed(remember, REMEMBER_MS)
        r.removeCallbacks(recheck)

        if (showResults) {
            ui.idleShown = false
            ui.empty = null
            ui.skeleton = false
            shownRecents = null
            return
        }
        val fs = filters.value
        if (typing && loading) {
            // The answer comes from the database in a moment (the lists, or a Stremio search's local
            // matches): the page stays as it is (the browse column, the hint, the last "No results")
            // instead of flashing a loading state. Only the addons get the loading tiles.
            val quick = !settled || !addonGrid || !shownHere
            val waited = SystemClock.uptimeMillis() - typedAt
            if (quick && waited < QUICK_MS) {
                r.postDelayed(recheck, QUICK_MS - waited)
                return
            }
            ui.idleShown = false
            shownRecents = null
            if (live) {
                ui.skeleton = false
                ui.empty = EmptyModel(EmptyIcon.SEARCH, getString(R.string.searching), null, loading = true)
            } else {
                // Addons being asked and nothing to show yet: poster-shaped loading tiles.
                ui.empty = null
                ui.skeleton = true
            }
            return
        }
        ui.skeleton = false
        if (typing) {
            ui.idleShown = false
            shownRecents = null
            val noResults = getString(R.string.cine_search_no_results_for, q)
            ui.empty = when {
                // Say what actually happened instead of "No results" (B7).
                addonGrid && s != null && s.asked > 0 && s.failedNames.size >= s.asked ->
                    EmptyModel(EmptyIcon.INFO, getString(R.string.search_addons_unreachable), getString(R.string.search_addons_unreachable_hint), retry = true)
                // Found, but the Genre / Year filters leave none of it (docs 5.4): say so, Clear filters.
                addonGrid && s != null && fs.on && kindRows(s, kind.value, personFilter.value).isNotEmpty() ->
                    EmptyModel(EmptyIcon.SEARCH, filterNoneTitle(fs), getString(R.string.cine_search_filter_none_hint), clear = true)
                addonGrid && s != null && s.failedNames.isNotEmpty() ->
                    EmptyModel(EmptyIcon.SEARCH, noResults, failedText(s), retry = true)
                addonGrid && s != null && !s.canSearch ->
                    EmptyModel(EmptyIcon.SEARCH, noResults, getString(R.string.search_no_search_addons))
                live && !SearchR2.guideQuery(q) ->
                    EmptyModel(EmptyIcon.SEARCH, noResults, getString(R.string.search_guide_minimum))
                // Only a Stremio search knows people (the person card).
                else -> EmptyModel(
                    EmptyIcon.SEARCH, noResults,
                    getString(if (addonGrid) R.string.cine_search_no_results_hint_person else R.string.cine_search_no_results_hint),
                )
            }
            return
        }

        if (q.length == 1) {
            ui.idleShown = false
            shownRecents = null
            ui.empty = EmptyModel(EmptyIcon.SEARCH, getString(R.string.search_too_short),
                if (live) getString(R.string.search_guide_minimum) else null)
            return
        }
        if (q.length >= 2) {
            // Only punctuation ("--"): the plain hint, never "No results" nor every channel (B15).
            ui.idleShown = false
            shownRecents = null
            ui.empty = hintEmpty(stremio)
            return
        }

        // A mood picked (Lumora): its titles in the idle column's place.
        if (mode == SearchMoods.Mode.MOOD) {
            showMoodResult()
            return
        }

        // The empty field: recent searches, then something to browse.
        val idle = idleModel(p?.id, stremio)
        ui.idle = idle
        if (idle.any) {
            ui.empty = null
            ui.idleShown = true
            return
        }
        ui.idleShown = false
        // The blocks for this tab not read yet: nothing rather than a hint that is gone a moment later.
        val ready = p == null || browse?.let { it.pid == p.id && it.kind == kind.value } == true
        ui.empty = if (ready) hintEmpty(stremio) else null
    }

    /** The plain prompt: what Search finds here. */
    private fun hintEmpty(stremio: Boolean) = EmptyModel(
        EmptyIcon.SEARCH, getString(R.string.search_hint_title),
        getString(if (stremio) R.string.search_hint_stremio else R.string.search_hint),
    )

    // ── Type / Genre / Year (D-09) ──

    /** A filter chip's model; one with nothing to offer stays, quiet (one whose options are still read keeps its look). */
    private fun chip(options: List<ChipOption>, selected: String?, placeholder: String, clearable: Boolean, pending: Boolean) =
        ChipModel(placeholder, options, selected, clearable, enabled = pending || options.isNotEmpty() || selected != null)

    /**
     * Whether Genre and Year filter what is shown (a Stremio search's films and series), rather
     * than lead somewhere (Discover on a genre or a year; IPTV's and Live TV's categories).
     */
    private fun filtering(q: String = currentQuery()): Boolean {
        val p = shell.activePlaylist.value ?: return false
        return p.isStremio && kind.value != Kind.LIVE && SearchR2.isQuery(q)
    }

    /** Genre and Year for the page as it is: filters with results, ways in before typing. */
    private fun bindFilterChips(q: String) {
        val p = shell.activePlaylist.value
        val k = kind.value
        // Year: films and series of a Stremio profile only (IPTV and Live TV: Type and Genre share the row).
        val yearShown = p?.isStremio == true && k != Kind.LIVE
        val genreName = getString(R.string.cine_search_genre)
        val yearName = getString(R.string.cine_search_year)
        if (filtering(q)) {
            val fs = filters.value
            val s = currentSession(q)
            val (genres, decades) = filterOptions(s, k, fs)
            // Addons still answering: what they say may bring genres and years (not dimmed meanwhile).
            val pending = s == null || s.asking
            ui.genreChip = chip(genres.map { ChipOption(it.key, it.label, it.count) }, fs.genre, genreName, clearable = true, pending = pending)
            ui.yearChip = if (yearShown) {
                chip(decades.map { ChipOption(it.key, decadeLabel(it.key), it.count) }, fs.decade, yearName, clearable = true, pending = pending)
            } else null
            return
        }
        // A way in: never a value the chips keep. This kind's blocks not read yet: plain "Genre" /
        // "Year" meanwhile (not dimmed for the moment it takes).
        val br = browse?.takeIf { p != null && it.pid == p.id && it.kind == k }
        val pending = br == null
        ui.genreChip = chip(br?.chips.orEmpty().map { ChipOption(it.label, it.label) }, null, genreName, clearable = false, pending = pending)
        ui.yearChip = if (yearShown) {
            chip(br?.years?.years.orEmpty().map { ChipOption(it, it) }, null, yearName, clearable = false, pending = pending)
        } else null
    }

    /**
     * The Genre and Year options of [s]'s titles of kind [k] (as "Only their titles" leaves them),
     * each counted over what the OTHER filter leaves, the chosen values always among them.
     * Worked out again only when the search, what is known of its titles or the filters changed.
     */
    private fun filterOptions(s: StremioSearch?, k: String, fs: FilterState): Pair<List<SearchFilters.Option>, List<SearchFilters.Option>> {
        val pf = personFilter.value
        val key = "${s?.pid}|${s?.q}|${s?.gen}|${s?.rows?.size}|$factsVersion|$peopleVersion|$k|$fs|$pf"
        if (key == optionsMemoKey) return optionsMemo
        val base = if (s == null) emptyList<ChannelRow>() else kindRows(s, k, pf)
        val genres = SearchFilters.genreOptions(SearchFilters.apply(base, null, fs.decade, factsFor), fs.genre, factsFor)
        val decades = SearchFilters.decadeOptions(SearchFilters.apply(base, fs.genre, null, factsFor), fs.decade, factsFor)
        optionsMemoKey = key
        optionsMemo = genres to decades
        return optionsMemo
    }

    /** "2020s", or "Older" for everything before 1990. */
    private fun decadeLabel(key: String): String =
        SearchFilters.decadeStart(key)?.let { getString(R.string.cine_search_decade, it) }
            ?: getString(R.string.cine_search_decade_older)

    /** "No Sci-Fi titles from the 2010s", "No older titles", "No Drama titles"... */
    private fun filterNoneTitle(fs: FilterState): String {
        val g = fs.genre
        val dk = fs.decade
        val older = dk == SearchFilters.OLDER
        return when {
            g != null && dk != null ->
                if (older) getString(R.string.cine_search_filter_none_both_older, g)
                else getString(R.string.cine_search_filter_none_both, g, decadeLabel(dk))
            g != null -> getString(R.string.cine_search_filter_none_genre, g)
            older -> getString(R.string.cine_search_filter_none_older)
            dk != null -> getString(R.string.cine_search_filter_none_decade, decadeLabel(dk))
            else -> getString(R.string.no_results)
        }
    }

    /** New filters: the grid narrows (from its first result), the Type counts follow. */
    private fun setFilters(next: FilterState) {
        if (next == filters.value) return
        // A filter is the user's choice: the smart Type switch stays out of the way.
        userPickedTab = true
        filters.value = next
        ui.grid.requestScrollToItem(0)
        updateState()
    }

    /** The query or the profile went: the filters with them. */
    private fun resetFilters() {
        if (filters.value != FilterState()) filters.value = FilterState()
        optionsMemoKey = null
    }

    override fun scrollToTop() {
        ui.allTop++
    }

    // ── What the page's composables call (SearchHost) ──

    /** The idle column scrolled past its top (collapse the header) or back to it (open it). */
    private var idleCollapsed = false

    override fun onIdleCollapsed(collapsed: Boolean) {
        if (collapsed == idleCollapsed) return
        if (root == null || ui.mode != SearchMoods.Mode.IDLE) return
        idleCollapsed = collapsed
        applyLook(shownMode ?: SearchMoods.Mode.IDLE)
    }

    override fun onMoodPick(m: Mood?) = setMood(m, fromDial = true)

    /** The Type chip's pick: the user's (the smart switch stays out of the way); the same one again goes to the top. */
    override fun onPickType(key: String) {
        if (key !in kinds) return
        if (key == kind.value) {
            scrollToTop()
            return
        }
        userPickedTab = true
        kind.value = key
    }

    /** Genre picked: a filter (results), or Discover on it / the category (before typing; IPTV, Live TV). */
    override fun onPickGenre(key: String?) {
        if (root == null) return
        if (filtering()) {
            setFilters(filters.value.copy(genre = key))
            return
        }
        // A way in: it opens a page, the chip keeps nothing.
        val chip = key?.let { k -> browse?.chips?.firstOrNull { it.label == k } } ?: return
        openChip(chip)
    }

    /** Year picked: a decade filter (results), or Discover on that year's catalog (before typing). */
    override fun onPickYear(key: String?) {
        if (root == null) return
        if (filtering()) {
            setFilters(filters.value.copy(decade = key))
            return
        }
        val year = key ?: return
        val br = browse ?: return
        val src = br.years ?: return
        val ctx = context ?: return
        // Discover's type is the kind ("movie" / "series", Stremio.TYPE_*); the year is its "genre".
        Navigator.start(ctx, DiscoverActivity.intent(ctx, br.pid, br.kind, src.addonBase, src.catalogId, year))
    }

    /** A recent search, searched again. */
    override fun onRecent(q: String) = shell.searchFor(q)

    override fun onRemoveRecent(q: String) {
        recents.remove(shell.activePlaylist.value?.isStremio == true, q)
        shownRecents = null
        updateState()
    }

    override fun onClearRecents() {
        recents.clear(shell.activePlaylist.value?.isStremio == true)
        shownRecents = null
        updateState()
    }

    /** Try again: the mood's titles, or the addons, asked again. */
    override fun onRetry() {
        if (shownMode == SearchMoods.Mode.MOOD) retryMood() else retrySearch()
    }

    override fun onClearFilters() = setFilters(FilterState())

    /** A tile, a row, a programme's channel: its page, or it plays. */
    override fun onOpen(ch: ChannelEntity) {
        val ctx = context ?: return
        Navigator.open(ctx, ch)
    }

    override fun onPosterLong(row: ChannelRow, key: String, bounds: Rect?) {
        // A film listed several times: "Versions (3)" first, each version by its raw name.
        val g = groupOf(row)
        val extra: List<Pair<String, () -> Unit>> =
            if (g == null) emptyList()
            else listOf(getString(R.string.r2s_versions_menu, g.versions.size + 1) to { showVersions(key, g) })
        openMenu(row.channel, key, extra)
        // A trailer moment grows out of the tile beside the menu, where the policy allows it.
        placeGhost(bounds)?.let { anchor ->
            // The window takes the title's colour from the ghost's palette key (Moments.paletteKeyOf).
            Moments.tagPaletteKey(anchor, PaletteStore.keyFor(row.channel.url))
            TileMoments.onLongPress(anchor, row.channel.playlistId, row.channel.url, still = { ui.menu?.key == key })
        }
    }

    override fun onChannelLong(ch: ChannelEntity, key: String) = openMenu(ch, key)

    override fun onPopularLong(ch: ChannelEntity, key: String, bounds: Rect?) {
        openMenu(ch, key)
        placeGhost(bounds)?.let { anchor ->
            Moments.tagPaletteKey(anchor, PaletteStore.keyFor(ch.url))
            TileMoments.onLongPress(anchor, ch.playlistId, ch.url, still = { ui.menu?.key == key })
        }
    }

    override fun onMenuDismiss() = removeGhost()

    override fun onProgramme(m: ProgrammeMatch) = openProgramme(m)

    override fun onPerson(c: PersonCard) = openPerson(c)

    override fun onPersonFilter(c: PersonCard) = togglePersonFilter(c)

    override fun onBrowseChip(chip: BrowseChip) = openChip(chip)

    /**
     * Two films with one name (Dune) told apart: the year and first genre an addon gave, else the
     * year in an IPTV name, and how many versions of it the playlist has ("2021 · 3 versions"). A
     * mood's tiles: their addons' answer.
     */
    override fun subtitle(row: ChannelRow, mood: Boolean): String? {
        val url = row.channel.url
        return if (mood) moodFacts[url] else facts[url] ?: iptvLine(row)
    }

    /** The one badge vocabulary (R2-11): a followed show with a new episode out says so. */
    override fun newEpisode(row: ChannelRow): Boolean = newEpisodeStatus(row)

    override fun watched(row: ChannelRow): Boolean {
        val ch = row.channel
        val ctx = context ?: return false
        return ch.kind != Kind.LIVE && ctx.app.watchedFor(ch.playlistId).isWatched(ch.url)
    }

    /** "Now: News · 20 min left" and how far it is, else the channel's group. */
    override fun liveLine(ch: ChannelEntity): Pair<String?, Float?> {
        val now = nowPlaying.get(ch.tvgId) ?: return ch.groupTitle.takeIf { it.isNotBlank() } to null
        val t = System.currentTimeMillis()
        val left = ((now.endMs - t) / 60_000).coerceAtLeast(1)
        val progress = if (now.endMs > now.startMs) ((t - now.startMs).toFloat() / (now.endMs - now.startMs)).coerceIn(0f, 1f) else null
        return getString(R.string.now_on, now.title, left) to progress
    }

    override fun programmeLine(m: ProgrammeMatch): String = programmeLine(requireContext(), m, System.currentTimeMillis())

    // ── Long-press menus (the kit's menu at a still copy of the tile: SearchScreen.TileMenuHost) ──

    /**
     * A tile's or a channel's menu (ItemActions' set): live channels Watch, TV guide, Backup channel
     * and Favorites; films Play and Watched; Details for an IPTV title with a page; My List. [extra]
     * first (Versions). It opens at [key]'s tile once My List has been asked.
     */
    private fun openMenu(ch: ChannelEntity, key: String, extra: List<Pair<String, () -> Unit>> = emptyList()) {
        val ctx = requireContext()
        val app = ctx.app
        viewLifecycleOwner.lifecycleScope.launch {
            val fav = try {
                app.repository.isFavorite(ch.playlistId, ch.url)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                false
            }
            val actions = ArrayList<Pair<String, () -> Unit>>()
            if (ch.kind == Kind.LIVE) {
                actions += getString(R.string.action_watch) to { Navigator.open(ctx, ch) }
                if (ch.tvgId != null || ch.streamId != null) {
                    actions += getString(R.string.tv_guide) to { ctx.startActivity(GuideActivity.intent(ctx, ch.id)) }
                }
                // Where the player goes by itself when this one freezes (LiveRescue).
                if (ch.id > 0) actions += getString(R.string.backup_channel) to { pickBackup(ch) }
            } else {
                if (ch.kind == Kind.MOVIE) {
                    actions += getString(R.string.play) to {
                        ctx.startActivity(
                            PlayerActivity.queueIntent(
                                ctx, ch.playlistId,
                                listOf(PlayerActivity.QueueItem(ch.name, ch.groupTitle, ch.url, ch.logo, ch.id)), 0,
                            ),
                        )
                    }
                    // Watched / not, without opening the page.
                    val ticks = app.watchedFor(ch.playlistId)
                    val seen = ticks.isWatched(ch.url)
                    actions += getString(if (seen) R.string.mark_unwatched else R.string.mark_watched) to {
                        ticks.set(ch.url, !seen)
                        notice(getString(if (seen) R.string.mark_unwatched_done else R.string.mark_watched_done))
                    }
                }
                // The title's page.
                if (ch.streamId != null) actions += getString(R.string.action_details) to { Navigator.open(ctx, ch) }
            }
            // Films and series are in My List; live channels keep Favorites.
            val myList = ch.kind != Kind.LIVE
            val label = when {
                myList && fav -> R.string.r1_lib_remove_my_list
                myList -> R.string.r1_lib_add_my_list
                fav -> R.string.remove_favorite
                else -> R.string.add_favorite
            }
            actions += getString(label) to { toggleMyList(ch, fav) }
            if (root == null || isHidden) return@launch
            ui.menu = TileMenu(key, extra + actions)
        }
    }

    /**
     * In or out of My List (films, series) / favourites (live channels) at once, with Undo both
     * ways. The change runs on the app's scope (it pushes to the Stremio Library), so leaving the
     * page right after doesn't cancel it. Undo waits for it, then looks again.
     */
    private fun toggleMyList(ch: ChannelEntity, was: Boolean) {
        val app = requireContext().app
        val repo = app.repository
        val myList = ch.kind != Kind.LIVE
        val change = app.appScope.launch { quietly { repo.setFavorite(ch.playlistId, ch.url, !was, ch) } }
        val text = when {
            myList && was -> R.string.r1_lib_removed_my_list
            myList -> R.string.r1_lib_added_my_list
            was -> R.string.removed_favorite
            else -> R.string.added_favorite
        }
        ui.snack(viewLifecycleOwner.lifecycleScope, getString(text), getString(R.string.undo)) {
            app.appScope.launch {
                change.join()
                quietly { if (repo.isFavorite(ch.playlistId, ch.url) != was) repo.setFavorite(ch.playlistId, ch.url, was, ch) }
            }
        }
    }

    /** Live TV: a channel of the same group (or none) as [ch]'s backup feed. */
    private fun pickBackup(ch: ChannelEntity) {
        val ctx = requireContext()
        val rescue = LiveRescue(ctx.app.settings.prefs)
        viewLifecycleOwner.lifecycleScope.launch {
            val options = quietly {
                ctx.app.repository.channelsForZapping(ch.playlistId, Kind.LIVE, ch.groupTitle, false)
                    .filter { it.url != ch.url }.take(BACKUP_OPTIONS)
            } ?: return@launch
            val now = rescue.backup(ch.playlistId, ch.url)
            val labels = listOf(getString(R.string.backup_none)) + options.map { it.name }
            val checked = options.indexOfFirst { it.url == now }.let { if (it < 0) 0 else it + 1 }
            if (root == null) return@launch
            ui.backup = BackupPick(getString(R.string.backup_for, ch.name), labels, checked) { i ->
                rescue.setBackup(ch.playlistId, ch.url, options.getOrNull(i - 1)?.url)
                if (i > 0) notice(getString(R.string.backup_set, options[i - 1].name))
            }
        }
    }

    /** A short notice at the foot of the page. */
    private fun notice(text: String) {
        if (root == null) return
        ui.snack(viewLifecycleOwner.lifecycleScope, text)
    }

    /** Fire-and-forget work: a failure is logged, never a crash (cancellation still cancels). */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "search action failed", e)
        null
    }

    /**
     * A still View at a long-pressed tile's spot (in the window): what a trailer moment grows out
     * of. It goes with the menu (the moment with it).
     */
    private fun placeGhost(bounds: Rect?): View? {
        removeGhost()
        val b = bounds ?: return null
        val content = activity?.findViewById<FrameLayout>(android.R.id.content) ?: return null
        val at = IntArray(2).also { content.getLocationInWindow(it) }
        val v = View(content.context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        content.addView(
            v,
            FrameLayout.LayoutParams(b.width.roundToInt().coerceAtLeast(1), b.height.roundToInt().coerceAtLeast(1)).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                leftMargin = b.left.roundToInt() - at[0]
                topMargin = b.top.roundToInt() - at[1]
            },
        )
        ghost = v
        return v
    }

    private fun removeGhost() {
        ghost?.let { g -> (g.parent as? ViewGroup)?.removeView(g) }
        ghost = null
    }

    override fun onDestroyView() {
        idleCollapsed = false
        root?.let { r ->
            r.removeCallbacks(remember)
            r.removeCallbacks(switchTab)
            r.removeCallbacks(recheck)
            if (r.viewTreeObserver.isAlive) r.viewTreeObserver.removeOnGlobalLayoutListener(barPadListener)
        }
        (activity as? MainActivity)?.floatingBar?.let { FloatingBarHider.of(it).removeSettledListener(barSettledListener) }
        // The link card goes with the view (a new view looks the title up again).
        linkJob?.cancel()
        linkJob = null
        linkTitle = null
        ui.link = null
        optionsMemoKey = null
        lookApplied = false
        titlePx = 0
        // Lumora: a load cut short is asked again by the next view.
        moodJob?.cancel()
        moodJob = null
        if (moodLoad.value?.loading == true) moodLoad.value = null
        moodShownKey = null
        moodPendingKey = null
        shownMode = null
        pill?.let { p -> if (p.onBack != null) p.onBack = null }
        lumenHost()?.clear(this)
        removeGhost()
        ui.menu = null
        ui.backup = null
        ui.barHider = null
        ui.onDrag = null
        browse = null
        shownRecents = null
        query = null
        session = null
        grouped.clear()
        root = null
        field = null
        super.onDestroyView()
    }

    // ── Types ──

    /** "Open title"'s lookup of [imdbId] on [pid]'s addons: [state], and once found its [type] and [preview]. */
    private class LinkTitle(
        val pid: Long,
        val imdbId: String,
        val state: Int,
        val type: String? = null,
        val preview: MetaPreview? = null,
    ) {
        companion object {
            const val LOOKING = 0
            const val FOUND = 1
            const val MISSING = 2
        }
    }

    /** A mood's titles asked for: whose profile, which mood, which type (null: films and series). */
    private data class MoodKey(val pid: Long, val mood: Mood, val type: String?)

    /** How [key]'s titles went: still [loading], [failed] (nothing to show), and the [items] shown. */
    private data class MoodLoad(val key: MoodKey, val loading: Boolean, val failed: Boolean, val items: List<MetaPreview>)

    /** "Only their titles" on for one (profile, query, tab). */
    private data class PersonFilterKey(val pid: Long, val q: String, val kind: String)

    /** The guide's answer for one (profile, query). */
    private data class GuideAnswer(val pid: Long?, val q: String, val matches: List<ProgrammeMatch>)

    private data class GroupedKey(val pid: Long, val kind: String, val q: String)

    /**
     * One grouped search: when it was asked, its answer (shared), and whether it failed. Touched
     * on the main thread only.
     */
    private class GroupedEntry(val at: Long) {
        lateinit var answer: Deferred<List<TitleGroup>?>
        var failed = false
        /** Callers waiting on [answer] right now. */
        var waiting = 0
        /** Typed past (no longer in the map): stopped once nobody waits on it. */
        private var dropped = false

        fun drop() {
            dropped = true
            stopIfUnwanted()
        }

        /** Dropped, nobody waiting and still running: stopped, never cut short under a caller. */
        fun stopIfUnwanted() {
            if (dropped && waiting == 0 && ::answer.isInitialized && answer.isActive) answer.cancel()
        }
    }

    private data class SessionKey(val pid: Long?, val stremio: Boolean, val q: String, val gen: Int)
    private data class PostersKey(val pid: Long?, val stremio: Boolean, val kind: String, val q: String)
    /** What a Stremio search's grid is made from: the search, the two filters and My List (P37). */
    private data class PostersInput(val s: StremioSearch, val person: PersonFilterKey?, val filters: FilterState, val myList: Set<String>)
    private data class BrowseKey(val pid: Long?, val stremio: Boolean, val kind: String, val hide: Boolean)

    /**
     * One Stremio search as it stands. [rows]: films and series in the order shown, the local
     * matches first. [asking]: some search catalog hasn't answered yet. [answered] of [asked]
     * catalogs have (or failed); [failedNames]: the addons of those that failed. [timedOut]: nobody
     * answered within [STALE_MS], so an older search's titles may go.
     */
    private data class StremioSearch(
        val pid: Long,
        val q: String,
        val gen: Int,
        val rows: List<ChannelRow>,
        val asking: Boolean,
        val asked: Int,
        val answered: Int,
        val failedNames: List<String>,
        val canSearch: Boolean,
        val timedOut: Boolean,
    )

    /** What one tab shows before typing (and what the Genre / Year chips lead to then). */
    private data class Browse(
        val pid: Long,
        val kind: String,
        val popularTitle: String? = null,
        val popular: List<ChannelEntity> = emptyList(),
        val chipsTitle: String? = null,
        val chips: List<BrowseChip> = emptyList(),
        val recent: List<ChannelEntity> = emptyList(),
        val years: YearSource? = null,
    )

    /** A year catalog (Stremio: Cinemeta's "New"), its [years] newest first: the Year chip's way into Discover. */
    private data class YearSource(val addonBase: String, val catalogId: String, val years: List<String>)

    /** The Genre / Year filters (null: off). */
    private data class FilterState(val genre: String? = null, val decade: String? = null) {
        val on: Boolean get() = genre != null || decade != null
    }

    private companion object {
        /** The counts have to stay put this long before the tab may change by itself. */
        const val SWITCH_SETTLE_MS = 450L
        /** The pause in typing a search waits for. */
        const val DEBOUNCE_MS = 250L
        /** A local answer this soon after typing (the debounce, then the database) leaves the page as it is. */
        const val QUICK_MS = 450L
        /** The first addon answers wait this long for each other, then go in addon order. */
        const val GRACE_MS = 400L
        /** Nobody answered by then: the previous query's titles go (the loading tiles show). */
        const val STALE_MS = 2_000L
        const val REMEMBER_MS = 1_500L
        const val POPULAR_ROWS = 10
        /** The Year chip's menu before typing: the newest years of the catalog (Discover lists all). */
        const val YEAR_OPTIONS = 30
        /** Counts past this read "999+". */
        const val COUNT_CAP = 999
        const val GENRE_CHIPS = 30
        const val CATEGORY_CHIPS = 12
        const val RECENT_CHANNELS = 12
        /** Recent searches the idle column shows (the newest; RecentSearches keeps 8). */
        const val RECENTS_SHOWN = 5
        const val FACTS_MAX = 2_000
        /** A live channel's backup choices at most. */
        const val BACKUP_OPTIONS = 500
        /** A grouped search's answer is reused this long (the grid and the counts ask together). */
        const val GROUPED_TTL_MS = 15_000L
        /** PlaylistRepository.searchGrouped's own limit: more rows than this are paged instead. */
        const val GROUPED_LIMIT = 600
        /** No guide last time: asked again after this long (it may have loaded since). */
        const val GUIDE_RECHECK_MS = 5 * 60_000L
        /** The channel list waits this long at most for the guide's answer to the same query. */
        const val GUIDE_WAIT_MS = 600L
        const val KEY_FILTER_PID = "r2s_filter_pid"
        const val KEY_FILTER_Q = "r2s_filter_q"
        const val KEY_FILTER_KIND = "r2s_filter_kind"
        const val KEY_KIND = "cine_search_kind"
        const val KEY_QUERY = "cine_search_query"
        const val KEY_USER_KIND = "cine_search_user_kind"
        const val KEY_GENRE = "cine_search_genre"
        const val KEY_DECADE = "cine_search_decade"
        const val KEY_MOOD = "lumora_search_mood"
        /** The field's height, for when it can't be asked (SearchPill's M3 search bar). */
        const val PILL_HEIGHT_DP = 56
        /** The field's gap under the status bar (SearchPill's), for when it can't be asked. */
        const val PILL_GAP_DP = 6
        /** One line of "Find something." (displaySmall's line height), before it is measured. */
        const val TITLE_LINE_SP = 44f
        /** Lists end this far over the floating tab bar. */
        const val BAR_GAP_DP = 12
        /** "Open title": the first answer with a name waits this long at most for the other type's. */
        const val OTHER_TYPE_WAIT_MS = 1_500L
        private val YEAR_DATE = Regex("""^\d{4}-\d{2}-\d{2}.*""")

        fun cacheKey(pid: Long, q: String) = pid.toString() + ":" + q.lowercase()

        /** A tile's id from its key: negative (not in the database), the same on every answer. */
        fun stableId(url: String): Long {
            var h = 1125899906842597L
            for (c in url) h = 31 * h + c.code
            return -(h and Long.MAX_VALUE) - 1
        }

        /** "imdb:tt1234567" for an IMDb id (ignoring an episode suffix), else null. */
        fun imdbKey(id: String?): String? =
            id?.takeIf { it.startsWith("tt") }?.substringBefore(':')?.let { "imdb:$it" }

        /** "2021 · Sci-Fi" (P31): the year (as the addon gives it, a date cut to its year) and the first genre. */
        fun factsLine(m: MetaPreview): String? {
            val year = m.releaseInfo?.trim()?.let { r -> if (YEAR_DATE.matches(r)) r.take(4) else r }?.takeIf { it.isNotEmpty() }
            val genre = m.genres.firstOrNull { it.isNotBlank() }?.trim()
            return listOfNotNull(year, genre).joinToString(" · ").ifEmpty { null }
        }

        fun nameOf(a: SearchAnswer) = when (a) {
            is SearchAnswer.Ok -> a.addonName
            is SearchAnswer.Failed -> a.addonName
        }

        fun looksAdult(name: String): Boolean {
            val n = name.lowercase()
            return "adult" in n || "xxx" in n || "porn" in n || "18+" in n
        }

        /** What one copy of a title lacks, from another addon's copy. */
        fun MetaPreview.fillFrom(o: MetaPreview) = copy(
            poster = poster ?: o.poster,
            background = background ?: o.background,
            logo = logo ?: o.logo,
            description = description ?: o.description,
            releaseInfo = releaseInfo ?: o.releaseInfo,
            imdbRating = imdbRating ?: o.imdbRating,
            genres = genres.ifEmpty { o.genres },
            imdbId = imdbId ?: o.imdbId,
            cast = cast.ifEmpty { o.cast },
            director = director.ifEmpty { o.director },
            writers = writers.ifEmpty { o.writers },
        )
    }
}

/**
 * Search's root (Lumora): every touch on the page goes down as usual, and [onTouchDown] hears its
 * start first, so the breathing field knows the page is in use (it rests after 60 s without one).
 */
class SearchPageFrame @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : FrameLayout(context, attrs) {

    /** Called on every ACTION_DOWN on the page (before it is handled). */
    var onTouchDown: (() -> Unit)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTouchDown?.invoke()
        return super.dispatchTouchEvent(ev)
    }
}
