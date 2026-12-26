package com.fahadali.lumora.ui.home

import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.moods.MoodOfTheMoment
import com.fahadali.lumora.data.moods.TonightPlanner
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.FilmYears
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.TileMoments
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.library.LibraryRules
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.lumen.moments.MomentPolicy
import com.fahadali.lumora.ui.lumen.moments.Moments
import com.fahadali.lumora.ui.m3e.LocalPageShown
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.HeroItem
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.moods.BedtimeDialog
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Hero-first catalog page, used for three tabs (Home: kind = null; Movies / Series: kind = MOVIE /
 * SERIES). Material 3 Expressive in Compose since W2-HOME ([HomeScreen]: ONE LazyColumn in
 * LumoraTheme); this fragment keeps the page's rules and wiring, [HomeRowsModel] its data:
 *
 *  - The hero showcase first ([HeroShowcaseHost]: the day's picks; on Home the Now card leads, what
 *    you're watching or Tonight's pick, beside the LUMORA wordmark). On Home, the remote's mood chips
 *    and Tonight under it ([HomeRemote]); with Cover screen Home at "Remote" (the cover screen) the
 *    rows follow the remote's order: Continue watching without the Now card's title, the mood row,
 *    then the rest. Else the user's order (Edit rows, P11).
 *  - Then the subscription notice (P47), then the rows: Continue watching (P13), My List, Because you
 *    watched (P1, titled by mood G.7), the one Top 10 (P2) with ink numerals, the page's one FEATURED
 *    row, the catalogs / categories (lazy: loaded when they come on screen), live channel rows with
 *    what's on (P10). Kit tiles, keyed by url, each with Lumora's glow.
 *  - Lumora (docs/DESIGN_IDENTITY.md "As built" D, E, G): the breathing field behind the page
 *    follows the hero's card in the middle while the hero is at least 40% on screen, then the settled
 *    card of the last row scrolled sideways, or a mood the user picked ([HomeLumenRules]); the same
 *    palette goes to the activity's LumenHost (the theme and the bar). Moments on a long-press (with
 *    the StillMenu) and, unfolded, on a 1 s hover.
 *  - Pull to refresh (the M3E contained LoadingIndicator) tells the truth: offline, carried on in the
 *    background, or the error with Retry (Hud).
 */
class HomeFragment : Fragment(), MainActivity.Section {

    private val shell get() = requireActivity() as MainActivity
    private val repo get() = requireContext().app.repository
    private val settings get() = requireContext().app.settings

    /** null = mixed Home. */
    private val kind: String? by lazy { arguments?.getString(ARG_KIND) }

    /** The page's own width (dp): the window's (the desk is gone). Read once: a fold recreates the page. */
    private val pageDp: Int by lazy { DeskMetrics.widthDp(requireContext()) }

    private var model: HomeRowsModel? = null
    private var ui: HomeUi? = null
    private var hero: HeroShowcaseHost? = null
    private var field: BreathingField? = null
    private var compose: ComposeView? = null
    private val viewReady get() = ui != null && view != null

    /** Titles and ratings under Home's posters (P67; off by default: clean poster rows). */
    private var posterTitles = false

    /** Settings › Playback › Hide spoilers, as last read (onResume). */
    private var spoilerSafe = false

    private var newEpisodes = HomeRowsModel.NewEpisodes()

    /** Films' release years for Continue watching's line ("Movie · 2026"), from the saved metas. */
    private val filmYears = FilmYears()

    private var topRanks: Map<String, HomeRowsModel.Rank> = emptyMap()

    /** What's on now on the live channel tiles (P10); null until the view exists. */
    private var nowPlaying: NowPlaying? = null
    private var guideOn = false
    private var guideFor: Pair<Long, Long?>? = null
    private var nowTicker: Job? = null

    /** Settings › Appearance (titles under posters, Living art, Cover screen Home, Tonight) switched while on screen. */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == HomeRowPrefs.KEY_POSTER_TITLES || key == null) applyPosterTitles()
        when (key) {
            LumoraPrefs.KEY_LIVING_ART, null -> applyLivingArt()
            LumoraPrefs.KEY_COVER_HOME -> refreshRemote()
            LumoraPrefs.KEY_TONIGHT -> {
                pushStrip()
                pushNow()
                submitShown()
                refreshRemote()
            }
        }
    }

    // ── Lumora ──

    private var livingArt = true
    /** Cover screen Home at "Remote": the rows in the remote's order. */
    private var remoteOn = false
    private var heroPicks: List<ChannelEntity> = emptyList()
    /** Whose they are. */
    private var heroFor: Long? = null

    /** The rows as the rows flow gave them, for the playlist [baseFor]; [lastShown]: as last shown. */
    private var baseRows: List<HomeRow>? = null
    private var baseFor: Long? = null
    private var lastShown: List<HomeRow>? = null
    private var pendingSwitch = false

    private var lumenTarget: HomeLumenRules.Target? = null
    private var lumenShownKey: String? = null
    private var lumenPendingKey: String? = null
    private var lumenJob: Job? = null
    private val lumenRetries = HashMap<String, Int>()
    private var settled: HomeLumenRules.Settled? = null
    private var heroLeads = true
    /** The hero's share of the screen at the last scroll (0..1). */
    private var heroShareNow = 0f
    /** The hero's top in the window at its last report (px; [heroCardBounds] reads the list itself first). */
    private var heroTopWindow = 0f

    /** A long-press's trailer lookup, a hover waiting its 1 s, and the still ghost a moment grows out of. */
    private var momentJob: Job? = null
    private var hoverJob: Job? = null
    private var ghost: View? = null

    /** The mood the user picked, for the profile it was picked on (the session only, F.8). */
    private var moodPick: Pair<Long, Mood>? = null
    private var moodPickAt = 0L
    private var moodOfMoment: Mood? = null

    /** Home's Now card (the hero's first): where it comes from, the item, its card and its title's row. */
    private var nowFrom = HomeLumenRules.NowFrom.NONE
    private var nowItem: NowItem? = null
    private var nowModel: HeroItem? = null
    private var nowChannel: ChannelEntity? = null
    private var nowFavJob: Job? = null
    private var tonightPlan: TonightPlanner.Plan? = null
    private var tonightAt = 0L
    private val tonightResume = HashMap<String, WatchProgressEntity>()
    private val tonightTitles = HashMap<String, ChannelEntity>()
    private var remoteJob: Job? = null
    /** A test's plan (renders can't wait for 17:00): kept over what the planner says. */
    private var tonightForced: TonightPlanner.Plan? = null
    private var warmed = false

    /** Something covers the page (MainActivity's overlays: [setCovered]). */
    private var covered = false
    private var warmPending = false

    /** "Pick for me" made ready once the page has been still a while: it opens complete, instead of building itself on the way up. */
    private fun warmPick() {
        val act = activity as? androidx.appcompat.app.AppCompatActivity ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            kotlinx.coroutines.delay(PICK_WARM_MS)
            val p = shell.activePlaylist.value ?: return@launch
            if (isAdded && !isHidden && !covered) com.fahadali.lumora.ui.pick.PickSheet.warm(act, p.id, p.isStremio)
        }
    }

    private var pageSettleJob: Job? = null

    /**
     * MainActivity: something covers Home now (an overlay, a sheet, the curtain), or no longer.
     * Covered, nothing on it moves: the hero's turn holds and the breathing field holds still; a
     * Moments warm-up that was due runs when it is uncovered.
     */
    fun setCovered(covered: Boolean) {
        if (this.covered == covered) return
        this.covered = covered
        hero?.covered = covered
        ui?.shown = !isHidden && !covered
        field?.still = fieldStill()
        if (!covered && warmPending && viewReady && !isHidden) {
            warmPending = false
            activity?.let { Moments.warm(it) }
            warmPick()
        }
    }

    /** Profiles whose "Streaming services" card was closed just now (the prefs remember it). */
    private val servicesClosed = kotlinx.coroutines.flow.MutableStateFlow<Set<Long>>(emptySet())

    /** The field holds still when the page is hidden, covered or not started. */
    private fun fieldStill(): Boolean =
        isHidden || covered || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** What Home's Now card is about. */
    private sealed interface NowItem {
        val url: String
        data class Resume(val p: WatchProgressEntity) : NowItem { override val url get() = p.url }
        data class Pick(val pick: TonightPlanner.Pick) : NowItem { override val url get() = pick.url }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val m = HomeRowsModel(ctx.app, ctx, kind, shell.refreshing).also { it.pageDp = pageDp; model = it }
        val h = HeroShowcaseHost(
            ctx,
            scope = viewLifecycleOwner.lifecycleScope,
            loadExtra = { repo.heroExtra(it) },
            loadPrint = { repo.heroPrint(it) },
        ).also { hero = it }
        val section = sectionId
        val mark = activity?.let { com.fahadali.lumora.ui.main.ShellTopStrip.of(it)?.mark }
        h.state.markInShell = { mark?.page == section }
        val u = HomeUi(h, m, pageDp).also { ui = it }
        u.themeShown = !isHidden
        u.mood.inset = u.insetDp.toFloat().let { androidx.compose.ui.unit.Dp(it) }
        // Lumora D: the breathing field behind the page (112%, HomeFieldFrame), nothing over it.
        val root = HomeFieldFrame(ctx)
        field = BreathingField(ctx).also { f ->
            f.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            root.addView(f, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val host = PageHost()
        compose = ComposeView(ctx).apply {
            // An id of its own: the list's place comes back after a fold.
            id = R.id.lumora_home_page
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // W5-HOME: the page says itself whether its theme follows the palette (u.themeShown:
            // not hidden, set at once in onHiddenChanged). Hidden, its theme holds the palette it
            // has and catches up once when shown again. Covered (the curtain, "Who's watching?",
            // the source chooser) it follows: LumenHost moves to the new palette behind the cover,
            // and the page shows through the curtain's fade, so it must be in it when it lifts.
            setContent {
                CompositionLocalProvider(LocalPageShown provides u.themeShown) {
                    LumoraTheme { HomeScreen(u, host, activity) }
                }
            }
        }
        root.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Where a moment plays over the hero's card: a View over the page, moved with the hero.
        root.addView(h.artBox, FrameLayout.LayoutParams(h.artBoxWidthPx, h.artBoxHeightPx, Gravity.TOP or Gravity.START))
        h.artBox.isVisible = false
        h.anchorView = compose
        return root
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val u = ui ?: return
        val m = model ?: return
        val h = hero ?: return
        followTicks()
        posterTitles = HomeRowPrefs.posterTitles(settings.prefs)
        u.posterTitles = posterTitles
        spoilerSafe = settings.hideSpoilers
        livingArt = LumoraPrefs.livingArt(requireContext())
        savedInstanceState?.let { restoreMood(it) }
        u.mood.selected = moodPickNow()
        remoteOn = remoteWanted()
        u.strip = stripWanted()
        u.shown = !isHidden && !covered
        u.themeShown = !isHidden
        applyFieldVisibility()
        field?.still = isHidden || covered
        h.covered = covered
        h.livingArt = livingArt
        h.listener = heroListener
        h.onPalette = { key -> if (hero?.focusedKey?.value == key) applyLumen() }
        h.onFocus = { applyLumen() }
        h.onItemsChanged = { heroGap() }
        // The wordmark line sits under the status bar from the first layout (round 4).
        heroGap()
        nowPlaying = NowPlaying(viewLifecycleOwner.lifecycleScope, requireContext().app.epg, { shell.activePlaylist.value?.id ?: -1L }) {
            ui?.let { it.now++ }
        }
        savedInstanceState?.getString(STATE_HERO_URL)?.let { h.startOnUrl = it }
        // Tonight's bedtime changed ("I go to bed at…", a dialog that survives a fold): plan again.
        if (kind == null) {
            requireActivity().supportFragmentManager.setFragmentResultListener(BedtimeDialog.KEY_RESULT, viewLifecycleOwner) { _, _ ->
                refreshRemote()
            }
        }
        // The hero's turn needs the page RESUMED (a page on top isn't).
        viewLifecycleOwner.lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) hero?.resumed = true
            if (e == Lifecycle.Event.ON_PAUSE) hero?.resumed = false
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // hasNoPlaylists must be part of the combine: it settles after activePlaylist.
                    combine(shell.activePlaylist, shell.refreshing, shell.hasNoPlaylists) { p, busy, none ->
                        Triple(p, p != null && p.id in busy, none)
                    }.collect { (p, _, none) ->
                        bindAccount(p, none)
                        updateNotice(p)
                        updateGuide(p)
                        if (p == null && kind == null && none) shell.markReady()
                    }
                }
                if (kind == null) launch {
                    // "Streaming services" on Home, until one is picked or it is closed.
                    val stremioApp = requireContext().app
                    shell.activePlaylist.map { p -> p?.takeIf { it.isStremio }?.id }.distinctUntilChanged()
                        .flatMapLatest { id ->
                            if (id == null) flowOf(false)
                            else combine(stremioApp.stremioFor(id).addons, servicesClosed) { addons, now ->
                                StreamingServices.invites(addons, closed = id in now || settings.prefs.getBoolean(StreamingServices.closedKey(id), false))
                            }
                        }
                        .distinctUntilChanged()
                        .collect { u.services = it }
                }
                launch {
                    // The day's picks (P5): they follow the adult filter and the database itself.
                    shell.activePlaylist.map { p -> p?.takeUnless { com.fahadali.lumora.data.ImportProgress.comingIn(it) }?.id }.distinctUntilChanged()
                        .flatMapLatest { id -> if (id == null) flowOf(null to emptyList<ChannelEntity>()) else repo.heroPicks(id, kind).map { id to it } }
                        .collect { (id, picks) ->
                            heroFor = id
                            heroPicks = picks.take(HERO_ITEMS)
                            submitHero()
                            heroGap()
                            applyLumen()
                        }
                }
                launch {
                    // P6: the buttons follow the title on show AND what changes about it while on show.
                    h.current
                        .flatMapLatest { ch -> if (ch == null) flowOf(null) else heroState(ch) }
                        .collect { state -> if (state != null) showHeroActions(state) }
                }
                launch {
                    // A film's year read from its saved meta: Continue watching's line.
                    filmYears.years.collect { labelsChanged() }
                }
                launch {
                    // P3: new episodes of the followed shows (Home and the Series tab).
                    shell.activePlaylist.map { p -> p?.takeIf { kind != Kind.MOVIE && it.isStremio }?.id }.distinctUntilChanged()
                        .flatMapLatest { id -> if (id == null) flowOf(HomeRowsModel.NewEpisodes()) else m.newEpisodes(id) }
                        .collect { now ->
                            val was = newEpisodes
                            if (now == was) return@collect
                            newEpisodes = now
                            val v = ui ?: return@collect
                            if (now.episodes != was.episodes) labelsChanged()
                            if (now.shows != was.shows) v.status++
                        }
                }
                shell.activePlaylist
                    // null = playlist not known yet: don't render (or release the splash) on that.
                    .flatMapLatest { p ->
                        when {
                            p == null -> flowOf(null)
                            com.fahadali.lumora.data.ImportProgress.comingIn(p) -> flowOf(null).onStart {
                                leaveFor(p)
                                // The splash doesn't wait for it: "Setting up" stands over the page.
                                if (kind == null) view?.post { if (isAdded) shell.markReady() }
                            }
                            else -> m.rows(p).onStart { leaveFor(p) }
                        }
                    }
                    .collect { rows ->
                        if (rows == null) return@collect
                        val forPlaylist = shell.activePlaylist.value?.id
                        if ((m.rowsFor != null && m.rowsFor != forPlaylist) || (baseFor != null && baseFor != forPlaylist)) {
                            pendingSwitch = true
                            settled = null
                        }
                        baseRows = rows
                        baseFor = forPlaylist
                        submitShown(force = true)
                        if (remoteWanted() || stripWanted()) refreshRemote()
                    }
            }
        }
    }

    /**
     * On the way to [p]: nothing of the playlist before it stays on the page. Its rows stood there until the new ones were in,
     * so with a long playlist IPTV opened on Stremio's titles (the owner, 2026-12-26). The page says that it loads meanwhile.
     */
    private fun leaveFor(p: PlaylistEntity) {
        val u = ui ?: return
        if ((baseFor ?: return) == p.id) return
        baseRows = null
        lastShown = null
        baseFor = null
        pendingSwitch = true
        settled = null
        model?.rowsFor = null
        u.rows = emptyList()
        u.empty = null
        u.fallback = null
        u.loaded = false
        // The hero's titles are the old playlist's too, unless the new one's are in already.
        if (heroFor != p.id) {
            heroPicks = emptyList()
            submitHero()
        }
    }

    /** The rows of [playlistId] are on the page. */
    suspend fun awaitRows(playlistId: Long) {
        while (model?.rowsFor != playlistId) delay(40)
    }

    /**
     * The page's first frame after a profile / source switch or a long break, as the curtain fades
     * off it (P80): the hero stays still (the curtain's fade is its entrance), and the rows on screen
     * under it rise 16dp one after another (at most [ENTRANCE_STEPS]), on the expressive spring.
     */
    fun playEntrance() {
        val u = ui ?: return
        if (isHidden) return
        val list = u.list ?: return
        u.entranceKeys = list.layoutInfo.visibleItemsInfo
            .mapNotNull { it.key as? String }
            .filter { it != "hero" }
            .take(ENTRANCE_STEPS)
        u.entrancePlayed.clear()
        u.entrance = SystemClock.uptimeMillis()
    }

    /**
     * Shows the rows as they should be now: [baseRows], and on the remote Continue watching without
     * the Now card's title and the mood row under it (F.8). Unchanged rows aren't shown again unless
     * [force] (a new emission: it releases the splash and settles the page).
     */
    private fun submitShown(force: Boolean = false) {
        val u = ui ?: return
        val m = model ?: return
        val base = baseRows ?: return
        val forPlaylist = baseFor
        // Continue watching is whole, also when the hero has its first title: the hero moves on, and that title was nowhere
        // (the owner, 2026-12-25: "still i dont see the one in home").
        val rows = when {
            remoteOn -> remoteRows(base)
            u.strip -> classicRows(base)
            else -> base
        }
        if (!force && rows == lastShown) return
        lastShown = rows
        if (pendingSwitch) {
            pendingSwitch = false
            u.risen.clear()
            resumeLooks.clear()
            val keep = shell.activePlaylist.value?.let { "${it.id}:${it.updatedAt}:" }
            m.cache.forget(keep)
            u.list?.let { l -> viewLifecycleOwner.lifecycleScope.launch { l.scrollToItem(0) } }
        }
        // Only the current rows' cards are worth keeping (every refresh added a full set under new keys).
        m.cache.retain(rows.mapTo(HashSet()) { it.cacheKey })
        // The rows' tiles' looks, made now for what came in (only new cards cost anything).
        for (r in rows) if (r.cards.isNotEmpty()) primeLooks(r, r.cards)
        u.rows = rows
        m.rowsFor = forPlaylist
        u.loaded = true
        showEmptyState(shell.activePlaylist.value)
        updateRanks()
        view?.post { reportArtBottom(force = true) }
        if (kind == null) view?.post { if (isAdded) shell.markReady() }
        // Moments' one WebView, 3 s after the page is up and idle, when the policy allows (G.6, I).
        if (!warmed && kind == null) {
            warmed = true
            if (covered) warmPending = true else {
                activity?.let { Moments.warm(it) }
                warmPick()
            }
        }
    }

    // ── Home's remote and Now card (F.8) ──

    /** Home on the cover screen (Cover screen Home at "Remote"): the rows in the remote's order. */
    private fun remoteWanted(): Boolean {
        val ctx = context ?: return false
        return kind == null && LumoraPrefs.remoteHome(ctx) && pageDp < DeskMetrics.MIN_DESK_DP
    }

    /** Home's moods and Tonight under the hero: Home itself (not Movies / Series). */
    private fun stripWanted(): Boolean = kind == null && context != null

    /** The strip's state now: the chips' pick and Tonight (not when its pick is the hero's Now card). */
    private fun pushStrip() {
        val u = ui ?: return
        val ctx = context ?: return
        val pick = moodPickNow()
        if (u.mood.selected != pick) u.mood.selected = pick
        val plan = tonightPlan?.takeIf { LumoraPrefs.tonight(ctx) }
        val shown = plan != null && tonightCardWanted(plan)
        if (plan != null && shown) {
            TonightCopy.bind(ctx, u.tonight, plan, tonightAt.takeIf { it > 0L } ?: System.currentTimeMillis(), tonightPlayLabel(plan))
        }
        u.tonightShown = shown
    }

    /** Whether Tonight's card shows [plan] (Home's strip, and not already what the Now card shows). */
    private fun tonightCardWanted(plan: TonightPlanner.Plan): Boolean =
        ui?.strip == true && !HomeLumenRules.tonightUsedAsNow(nowFrom, nowItem?.url, plan.picks.firstOrNull()?.url)

    /** Play, or Resume for a pick already started. */
    private fun tonightPlayLabel(plan: TonightPlanner.Plan): String? {
        val first = plan.picks.firstOrNull() ?: return null
        val started = tonightResume[first.url]?.takeIf { it.positionMs > 0L } ?: return null
        return started.let { getString(R.string.hero_resume) }
    }

    /** The classic Home's rows: the mood row right under Continue watching (else first). */
    private fun classicRows(base: List<HomeRow>): List<HomeRow> {
        val mood = moodRow() ?: return base
        val at = base.indexOfFirst { it.key == HomeRowsModel.ROW_RESUME }
        val out = ArrayList<HomeRow>(base.size + 1)
        out.addAll(base)
        out.add(if (at >= 0) at + 1 else 0, mood)
        return out
    }

    /** The top of the page as it should be now: the rows' order, the hero's Now card and Tonight's line, the strip. */
    private fun syncTop() {
        if (!viewReady) return
        remoteOn = remoteWanted()
        pushNow()
        submitHero()
        pushStrip()
        submitShown()
        heroGap()
    }

    /**
     * The hero's picks. On the cover remote (Cover screen Home at "Remote", F.8) the top is the
     * wordmark and the Now card alone, with the moods and Tonight under it: the day's picks step
     * aside while there is a Now card (round 2: the remote was pixel for pixel the classic carousel).
     * With no Now card the classic hero comes back ([HomeLumenRules.nowSource]'s NONE).
     */
    private fun submitHero() {
        val h = hero ?: return
        h.submit(if (remoteOn && nowModel != null) emptyList() else heroPicks)
    }

    /**
     * The hero's Now card (Home's first card) and Tonight's line beside the wordmark. The line only
     * stands in for Tonight's card: while the card is on the page its headline says the same
     * ("You have 4h 42m" twice on one screen, round 2), so the wordmark goes alone.
     */
    private fun pushNow() {
        val h = hero ?: return
        val ctx = context ?: return
        val plan = tonightPlan?.takeIf { kind == null && LumoraPrefs.tonight(ctx) && !tonightCardWanted(it) }
        h.tonightLine = plan?.let {
            if (it.short) ctx.getString(R.string.lumora_tonight_short)
            else ctx.getString(R.string.lumora_tonight_you_have, TonightCopy.duration(ctx, it.minutes))
        }
        h.setNow(nowModel, nowItem?.url)
    }

    /** Continue watching's entries, as the rows flow gave them (films and episodes, newest first). */
    private fun resumeEntries(): List<WatchProgressEntity> =
        baseRows?.firstOrNull { it.key == HomeRowsModel.ROW_RESUME }?.cards?.mapNotNull { (it as? HomeCard.Resume)?.p }.orEmpty()

    /**
     * Works Home's top out again: Tonight's plan (saved metas only, never the network), the mood of
     * the moment, and the Now card (the first Continue-watching title, else Tonight's pick). Runs when
     * the rows come in, every minute, and when the bedtime or Tonight changed.
     */
    private fun refreshRemote() {
        if (!viewReady) return
        if (!stripWanted()) {
            syncTop()
            return
        }
        val p = shell.activePlaylist.value ?: return
        val ctx = requireContext()
        remoteJob?.cancel()
        remoteJob = viewLifecycleOwner.lifecycleScope.launch {
            val resume = resumeEntries()
            val now = System.currentTimeMillis()
            val plan = tonightForced ?: quietlyOrNull("tonight") { if (LumoraPrefs.tonight(ctx)) planTonight(ctx, p, resume, now) else null }
            val mood = quietlyOrNull("mood of the moment") { momentMood(ctx, p, now) }
            val (from, item) = HomeLumenRules.nowSource<NowItem>(
                resume.firstOrNull()?.let { NowItem.Resume(it) },
                plan?.picks?.firstOrNull()?.let { NowItem.Pick(it) },
                null,
            )
            val built = item?.let { quietlyOrNull("now card") { buildNow(ctx, p, it, plan, now) } }
            if (!viewReady) return@launch
            tonightPlan = plan
            tonightAt = now
            moodOfMoment = mood
            nowItem = if (built != null) item else null
            nowFrom = if (built != null) from else HomeLumenRules.NowFrom.NONE
            nowModel = built?.first
            nowChannel = built?.second
            followNowFavourite()
            syncTop()
        }
    }

    /** [block]'s answer, or null when it failed (logged); cancellation still cancels. */
    private suspend fun <T> quietlyOrNull(what: String, block: suspend () -> T?): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("HomeFragment", "$what failed", e)
        null
    }

    /** The Now card's My List button follows the database (its tap, Undo, the title's page). */
    private fun followNowFavourite() {
        nowFavJob?.cancel()
        nowFavJob = null
        val ch = nowChannel ?: return
        nowFavJob = viewLifecycleOwner.lifecycleScope.launch {
            repo.observeIsFavorite(ch.playlistId, ch.url).distinctUntilChanged().collect { on ->
                val m = nowModel ?: return@collect
                if (m.listed == on || nowChannel?.url != ch.url) return@collect
                nowModel = m.copy(listed = on)
                pushNow()
            }
        }
    }

    /** The mood of the moment (G.3): the time, the day and the genres of the title finished last (saved meta). */
    private suspend fun momentMood(ctx: android.content.Context, p: PlaylistEntity, now: Long): Mood {
        val done = repo.lastFinished(p.id)
        val last = listOfNotNull(done.movie, done.series).maxByOrNull { it.at }
        val genres = if (last == null || !p.isStremio) emptyList() else {
            val key = Stremio.parseKey(last.key)
            if (key == null) emptyList() else {
                val id = if (key.first == Stremio.TYPE_SERIES) Stremio.showIdOf(key.second) else key.second
                ctx.app.stremioFor(p.id).savedMeta(key.first, id)?.preview?.genres.orEmpty()
            }
        }
        return MoodOfTheMoment.pick(now, java.util.TimeZone.getDefault(), genres)
    }

    /**
     * Tonight (G.5) at [now]: the window to bedtime, the show being watched (its next episodes and
     * their runtimes from the saved meta), the started films' time left, My List's films and the mood
     * row's films with a runtime in their saved meta (never the network), and a kid profile's nightly
     * limit. Null outside the window, or when nothing fits.
     */
    private suspend fun planTonight(ctx: android.content.Context, p: PlaylistEntity, resume: List<WatchProgressEntity>, now: Long): TonightPlanner.Plan? {
        val w = TonightPlanner.window(now, java.util.TimeZone.getDefault(), LumoraPrefs.bedtime(ctx, p.id)) ?: return null
        val plays = HashMap<String, WatchProgressEntity>()
        val titles = HashMap<String, ChannelEntity>()
        val stremio = if (p.isStremio) ctx.app.stremioFor(p.id) else null
        var show: TonightPlanner.ShowCandidate? = null
        for (e in resume.take(TONIGHT_SCAN)) {
            if (!ResumeLabels.isSeries(e)) continue
            val c = showCandidate(ctx, e, stremio, now) ?: continue
            show = c
            plays[c.url] = e
            break
        }
        val films = ArrayList<TonightPlanner.FilmCandidate>()
        for (e in resume) {
            if (ResumeLabels.isSeries(e) || e.positionMs <= 0L) continue
            val left = TimeLeft.minutes(e.durationMs, e.positionMs) ?: continue
            val look = ResumeLabels.of(ctx, e, hideSpoilers = spoilerSafe)
            films += TonightPlanner.FilmCandidate(
                url = e.url, title = look.title, minutes = left, started = true, inMyList = false, addedAt = 0L,
                backdrop = look.art?.takeIf { !look.artIsPoster }, poster = look.fallbackPoster ?: e.poster,
                paletteKey = PaletteStore.keyFor(e.url),
            )
            plays[e.url] = e
        }
        if (stremio != null) {
            val listed = baseRows?.firstOrNull { it.key == "fav" || it.key == "myList" }?.cards.orEmpty()
                .mapNotNull { (it as? HomeCard.Channel)?.ch }.filter { it.kind == Kind.MOVIE }.take(TONIGHT_FILMS)
            listed.forEachIndexed { i, ch -> filmOf(stremio, ch, inMyList = true, addedAt = (listed.size - i).toLong())?.let { films += it; titles[ch.url] = ch } }
            val moodRow = lastShown?.firstOrNull { it.key == HomeRowsModel.ROW_MOOD }
            val moodTitles = moodRow?.let { model?.cache?.get(it.cacheKey) }.orEmpty()
                .mapNotNull { (it as? HomeCard.Channel)?.ch }.filter { it.kind == Kind.MOVIE }.take(TONIGHT_FILMS)
            for (ch in moodTitles) filmOf(stremio, ch, inMyList = false, addedAt = 0L)?.let { films += it; titles[ch.url] = ch }
        }
        val prefs = settings.prefs
        val limit = prefs.getString("nightly_limit_${p.id}", "0")?.toIntOrNull() ?: 0
        val nightlyLeft = if (limit > 0) {
            limit - com.fahadali.lumora.player.BedtimeController.tonight(
                prefs.getString("nightly_episodes_${p.id}", null),
                com.fahadali.lumora.player.BedtimeController.nightOf(now),
            ).size
        } else null
        val plan = TonightPlanner.plan(w, show, films.distinctBy { it.url }, nightlyLeft)
        tonightResume.clear()
        tonightResume.putAll(plays)
        tonightTitles.clear()
        tonightTitles.putAll(titles)
        return plan
    }

    /** Tonight's show from a Continue-watching episode [e] (shared with the TV: TonightCandidates). */
    private suspend fun showCandidate(
        ctx: android.content.Context,
        e: WatchProgressEntity,
        stremio: com.fahadali.lumora.data.stremio.StremioRepository?,
        now: Long,
    ): TonightPlanner.ShowCandidate? = com.fahadali.lumora.data.moods.TonightCandidates.showCandidate(ctx, e, stremio, now)

    /** A film of a row as Tonight's candidate (shared with the TV: TonightCandidates). */
    private suspend fun filmOf(
        stremio: com.fahadali.lumora.data.stremio.StremioRepository,
        ch: ChannelEntity,
        inMyList: Boolean,
        addedAt: Long,
    ): TonightPlanner.FilmCandidate? = com.fahadali.lumora.data.moods.TonightCandidates.filmOf(stremio, ch, inMyList, addedAt)

    /**
     * The hero's Now card for [item] (F.8 item 3), with the title's row (My List, Details). Continue
     * watching: "S2 E9 · The Winter Line" and "38m left · ends 23:10", Resume and the wavy bar;
     * Tonight's pick: "You have 1h 40m" and its end line.
     */
    private suspend fun buildNow(
        ctx: android.content.Context,
        p: PlaylistEntity,
        item: NowItem,
        plan: TonightPlanner.Plan?,
        now: Long,
    ): Pair<HeroItem, ChannelEntity?> = when (item) {
        is NowItem.Resume -> {
            val e = item.p
            val look = ResumeLabels.of(ctx, e, newEpisode = e.url in newEpisodes.episodes, hideSpoilers = spoilerSafe)
            val episode = ResumeLabels.episode(e) != null
            val wideArt = look.art?.takeIf { !look.artIsPoster }
            val backdrop = if (episode) TitleArt.backdrop(e.url) ?: wideArt else wideArt
            val left = TimeLeft.minutes(e.durationMs, e.positionMs)
            val time = if (left != null) {
                ctx.getString(
                    R.string.lumora_home_now_time,
                    CineCopy.timeLeft(ctx, e.durationMs - e.positionMs.coerceAtLeast(0L)),
                    TonightCopy.clock(ctx, TonightPlanner.endsAt(now, left)),
                )
            } else ctx.getString(R.string.up_next)
            val ch = titleRowOf(ctx, e, p)
            val started = e.positionMs > 0L && e.durationMs > 0L
            HeroItem(
                key = HeroShowcaseHost.NOW_PREFIX + e.url,
                title = look.title,
                // Its own words: the Continue watching row right under the card says "Continue
                // watching" (round 3 critics: the same phrase twice on the first screen).
                eyebrow = ctx.getString(R.string.m3e_hero_now_resume),
                meta = resumeLine(e),
                timeLine = time,
                backdrop = backdrop,
                poster = look.fallbackPoster ?: look.art?.takeIf { look.artIsPoster } ?: e.poster,
                logos = listOfNotNull(TitleArt.logo(e.url)),
                paletteKey = PaletteStore.keyFor(e.url),
                playLabel = ctx.getString(if (started) R.string.hero_resume else R.string.play),
                listed = ch?.let { repo.isFavorite(it.playlistId, it.url) },
                progress = if (started) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else null,
            ) to ch
        }
        is NowItem.Pick -> {
            val pick = item.pick
            val started = tonightResume[pick.url]
            val (backdrop, poster, key) = when (pick) {
                is TonightPlanner.FilmPick -> Triple(pick.film.backdrop, pick.film.poster, pick.film.paletteKey)
                is TonightPlanner.ShowPick -> Triple(pick.show.backdrop, pick.show.poster, pick.show.paletteKey)
            }
            val ch = tonightTitles[pick.url] ?: started?.let { titleRowOf(ctx, it, p) }
            HeroItem(
                key = HeroShowcaseHost.NOW_PREFIX + pick.url,
                title = pick.title,
                eyebrow = ctx.getString(R.string.m3e_hero_tonight),
                meta = plan?.let { ctx.getString(R.string.lumora_tonight_you_have, TonightCopy.duration(ctx, it.minutes)) },
                timeLine = TonightCopy.rowLine(ctx, pick, now),
                backdrop = backdrop,
                poster = poster,
                logos = listOfNotNull(TitleArt.logo(pick.url)),
                paletteKey = key ?: PaletteStore.keyFor(pick.url),
                playLabel = ctx.getString(if (started != null && started.positionMs > 0L) R.string.hero_resume else R.string.play),
                listed = ch?.let { repo.isFavorite(it.playlistId, it.url) },
                progress = started?.takeIf { it.positionMs > 0L && it.durationMs > 0L }
                    ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) },
            ) to ch
        }
    }

    /**
     * The title row of a Continue-watching entry (a show for an episode), in the entry's OWN
     * playlist: its own row, else that playlist's row for its key, else (a Stremio title the catalogs
     * don't list) a transient row that My List stores under the Stremio library (CLAUDE.md "Data").
     */
    private suspend fun titleRowOf(ctx: android.content.Context, e: WatchProgressEntity, p: PlaylistEntity): ChannelEntity? {
        e.detailsChannelId?.takeIf { it > 0 }?.let { repo.getChannel(it) }?.let { return it }
        val owner = HomeRowsModel.ownerOf(e, p.id)
        val key = Stremio.parseKey(e.url) ?: return repo.channelByUrl(owner, e.url)
        val series = key.first == Stremio.TYPE_SERIES
        val url = Stremio.key(key.first, if (series) Stremio.showIdOf(key.second) else key.second)
        repo.channelByUrl(owner, url)?.let { return it }
        return ChannelEntity(
            id = -1L, playlistId = owner, position = 0,
            name = ResumeLabels.of(ctx, e).title, groupTitle = "", logo = e.poster, url = url,
            kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
    }

    /** Continue watching, the mood row and the rest, in the remote's order (F.8, [HomeLumenRules.remoteOrder]). */
    private fun remoteRows(base: List<HomeRow>): List<HomeRow> {
        val cw = base.firstOrNull { it.key == HomeRowsModel.ROW_RESUME }
        val rest = base.filter { it.key != HomeRowsModel.ROW_RESUME }
        val nowUrl = (nowItem as? NowItem.Resume)?.p?.url
        val cwShown = cw?.let { r ->
            val keep = HomeLumenRules.continueWithoutNow(r.cards.map { c -> (c as? HomeCard.Resume)?.p?.url.orEmpty() }, nowUrl)
            if (keep.size == r.cards.size) r else r.copy(cards = keep.map { r.cards[it] })
        }?.takeIf { it.cards.isNotEmpty() }
        val mood = moodRow()
        val plan = tonightPlan?.takeIf { context?.let { c -> LumoraPrefs.tonight(c) } == true }
        val order = HomeLumenRules.remoteOrder(
            hasNow = nowModel != null, nowFrom = nowFrom, hasTonight = plan != null,
            tonightUsedAsNow = HomeLumenRules.tonightUsedAsNow(nowFrom, nowItem?.url, plan?.picks?.firstOrNull()?.url),
        )
        return order.flatMap { part ->
            when (part) {
                HomeLumenRules.Part.CONTINUE -> listOfNotNull(cwShown)
                HomeLumenRules.Part.MOOD_ROW -> listOfNotNull(mood)
                HomeLumenRules.Part.REST -> rest
                else -> emptyList()
            }
        }
    }

    /** The chips' pick for the profile on show (null: none, or it was picked on another profile). */
    private fun moodPickNow(): Mood? = moodPick?.takeIf { it.first == shell.activePlaylist.value?.id }?.second

    /** The mood row's mood: the chips' pick, else the mood of the moment. */
    private fun moodNow(): Mood? = moodPickNow() ?: moodOfMoment

    /**
     * The mood row (F.8 item 7, G.3): "<Mood> tonight" from 17:00, else "<Mood> picks"; Stremio
     * profiles only (an IPTV playlist has no catalogs to pick from).
     */
    private fun moodRow(): HomeRow? {
        val ctx = context ?: return null
        val m = model ?: return null
        val p = shell.activePlaylist.value?.takeIf { it.isStremio && it.id == baseFor } ?: return null
        val mood = moodNow() ?: return null
        val name = ctx.getString(mood.label)
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val title = ctx.getString(if (HomeLumenRules.moodRowTonight(hour)) R.string.lumora_mood_row_tonight else R.string.lumora_mood_row_picks, name)
        val sub = if (moodPickNow() != null) ctx.getString(R.string.lumora_home_mood_sub_picked)
        else ctx.getString(R.string.lumora_home_mood_sub_moment, ctx.getString(when (hour) {
            in 5..11 -> R.string.lumora_part_morning
            in 12..16 -> R.string.lumora_part_afternoon
            in 17..21 -> R.string.lumora_part_evening
            else -> R.string.lumora_part_night
        }))
        return m.moodRow(p, mood, title, sub)
    }

    /** A mood picked on the chips (null: cleared): the page takes its colours at once, and the row reloads (G.4). */
    private fun pickMood(mood: Mood?) {
        val pid = shell.activePlaylist.value?.id ?: return
        compose?.let { Motion.tick(it) }
        moodPick = mood?.let { pid to it }
        moodPickAt = SystemClock.uptimeMillis()
        pushStrip()
        // A mood picked is the user's own choice: made at once, not held for a vertical settle
        // (W5-HOME), which keeps it anyway. Cleared, the settle (if one is due) picks the row.
        if (mood != null) settleDue = false
        applyLumen()
        submitShown()
    }

    /** From a held tab or the app icon ([com.fahadali.lumora.ui.main.TabPlaces]). */
    internal fun showMood(mood: Mood) {
        scrollToTop()
        pickMood(mood)
    }

    internal fun openPickForMe() = openPick()

    private fun openPick() {
        val act = activity as? androidx.appcompat.app.AppCompatActivity ?: return
        val p = shell.activePlaylist.value ?: return
        // The page holds still under the sheet: its field, its glows and the bar's frost were all drawn again for every frame of the
        // sheet's way up (2026-12-23, "it gets stuck for a sec").
        setCovered(true)
        val up = com.fahadali.lumora.ui.pick.PickSheet.show(act, p.id, p.isStremio, model?.kind) { setCovered(false) }
        if (!up) setCovered(false)
    }

    private fun restoreMood(state: Bundle) {
        val mood = Mood.of(state.getString(STATE_MOOD)) ?: return
        moodPick = state.getLong(STATE_MOOD_PROFILE, -1L) to mood
        moodPickAt = SystemClock.uptimeMillis()
    }

    /** Tonight's Play: the Continue-watching entry it continues, else the film's own Play. */
    private fun tonightPlay(pick: TonightPlanner.Pick) {
        val act = activity as? androidx.appcompat.app.AppCompatActivity ?: return
        tonightResume[pick.url]?.let {
            Navigator.resume(act, it)
            return
        }
        val ch = tonightTitles[pick.url] ?: return
        Navigator.playTitle(act, ch)
    }

    /** A tap on one of Tonight's rows: the title's page. */
    private fun tonightOpen(pick: TonightPlanner.Pick) {
        val ctx = context ?: return
        tonightResume[pick.url]?.let {
            ItemActions.openDetails(ctx, it)
            return
        }
        tonightTitles[pick.url]?.let { Navigator.open(ctx, it) }
    }

    /** A render's Tonight (the planner's window opens at 17:00): the remote shows [plan] as if it were planned now. */
    @VisibleForTesting
    internal fun showTonightForTest(plan: TonightPlanner.Plan) {
        tonightForced = plan
        refreshRemote()
    }

    /** The hero's taps: a pick by its row, the Now card by what it is about. */
    private val heroListener = object : HeroShowcaseHost.Listener {
        override fun onOpen(ch: ChannelEntity) {
            context?.let { Navigator.open(it, ch) }
        }

        override fun onPrimary(ch: ChannelEntity) = heroPrimary(ch)

        override fun onList(ch: ChannelEntity) = heroToggleList(ch)

        override fun onLongPress(ch: ChannelEntity) = heroLongPress(ch.url, ch.url, null, ch)

        override fun onNowOpen() {
            val ctx = context ?: return
            when (val item = nowItem) {
                is NowItem.Resume -> ItemActions.openDetails(ctx, item.p)
                is NowItem.Pick -> tonightOpen(item.pick)
                null -> Unit
            }
        }

        override fun onNowPlay() {
            val act = activity as? androidx.appcompat.app.AppCompatActivity ?: return
            when (val item = nowItem) {
                is NowItem.Resume -> Navigator.resume(act, item.p)
                is NowItem.Pick -> tonightPlay(item.pick)
                null -> Unit
            }
        }

        override fun onNowList() {
            nowChannel?.let { heroToggleList(it) }
        }

        override fun onNowLongPress() {
            val item = nowItem ?: return
            val key = nowModel?.key ?: return
            heroLongPress(key, item.url, (item as? NowItem.Resume)?.p, nowChannel)
        }
    }

    /**
     * A long-press on the hero's card in the middle ([key]): its actions in the page's StillMenu at the
     * card's still spot (the turn holds while it is open; a Continue-watching entry's when [resume],
     * else its title's), and its moment in the card's art box alongside (G.6, decision 6).
     */
    private fun heroLongPress(key: String, url: String, resume: WatchProgressEntity?, ch: ChannelEntity?) {
        val ctx = context ?: return
        val h = hero ?: return
        val scope = viewLifecycleOwner.lifecycleScope
        scope.launch {
            val actions = quietlyOrNull("hero menu") {
                when {
                    resume != null -> ItemActions.resumeActions(ctx, scope, resume)
                    ch != null -> ItemActions.channelActions(ctx, scope, ch)
                    else -> null
                }
            }.orEmpty()
            val u = ui ?: return@launch
            if (hero !== h || h.focusedKey.value != key || actions.isEmpty()) return@launch
            u.menu = key to actions
            h.holdForMenu(key)
            u.longPress?.open(key, heroCardBounds())
        }
        val pid = ch?.playlistId ?: resume?.playlistId?.takeIf { it > 0 } ?: shell.activePlaylist.value?.id ?: return
        startHeroMoment(url, pid)
    }

    /** The hero's card in the middle, in the window (px), as it is now. */
    private fun heroCardBounds(): Rect? {
        val h = hero ?: return null
        val root = view ?: return null
        val loc = IntArray(2).also { root.getLocationInWindow(it) }
        val w = h.cardWidthPx
        val left = loc[0] + (root.width - w) / 2f
        // The hero's place now, from the list (its last report as a fallback).
        val item = ui?.list?.layoutInfo?.visibleItemsInfo?.firstOrNull()?.takeIf { it.index == 0 }
        val heroTop = item?.let { (loc[1] + it.offset).toFloat() } ?: heroTopWindow
        val top = heroTop + h.cardTopPx
        return Rect(left, top, left + w, top + h.cardHeightPx)
    }

    /** [url]'s trailer moment in the hero card's art box (Moments.playInCard), when the device's rules allow. */
    private fun startHeroMoment(url: String, playlistId: Long) {
        val ctx = context ?: return
        val box = hero?.artBox ?: return
        val (type, raw) = Stremio.parseKey(url) ?: return
        if (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES) return
        if (MomentPolicy.checkDevice(ctx) != null) return
        val id = if (type == Stremio.TYPE_SERIES) Stremio.showIdOf(raw) else raw
        val app = ctx.app
        momentJob?.cancel()
        momentJob = viewLifecycleOwner.lifecycleScope.launch {
            val yt = quietlyOrNull("moment meta") {
                val r = app.stremioFor(playlistId)
                (r.savedMeta(type, id) ?: r.meta(type, id, saved = true))?.trailers?.firstOrNull()
            } ?: return@launch
            if (!box.isAttachedToWindow || !box.isVisible || isHidden) return@launch
            if (MomentPolicy.check(ctx, yt) != null) return@launch
            Moments.playInCard(box, box, yt)
        }
    }

    // ── Lumora: the field and the palette (D, E) ──

    private fun applyFieldVisibility() {
        val f = field ?: return
        f.isVisible = livingArt
        hero?.livingArt = livingArt
        claimRail()
    }

    /** Settings › Appearance › Living art switched: the field comes or goes, today's look or the palette. */
    private fun applyLivingArt() {
        val ctx = context ?: return
        val on = LumoraPrefs.livingArt(ctx)
        if (on == livingArt) return
        livingArt = on
        applyFieldVisibility()
        lumenTarget = null
        lumenShownKey = null
        applyLumen(animate = false)
    }

    /**
     * A vertical scroll: only the hero passing 40% on screen hands the palette over (D.5). While the
     * page moves the flip is only recorded: the palette changes once the scroll stops
     * ([PageHost.onListScrolling]), never mid-scroll (W5-HOME); at once when the page is still.
     */
    private fun checkHeroLead() {
        val leads = heroShareNow >= HomeLumenRules.HERO_SHARE
        if (leads == heroLeads) return
        heroLeads = leads
        if (lumenHeld()) {
            lumenDeferred = true
            return
        }
        applyLumen()
    }

    /**
     * A palette change came while the page moved (or while its stop waited for the vertical
     * settle): it is made when the scroll stops, or by the settle ([onPageSettled]).
     */
    private var lumenDeferred = false

    /**
     * The page's scroll stopped and the vertical settle ([onPageSettled], [HomeLumenRules.SETTLE_MS]
     * later) will pick the row it stopped on: until then the palette holds (W5-HOME). The settled
     * card the page has may be a row it has left: fading to it, then to the row it stopped on,
     * would be two changes at rest. Cleared by the settle, a new scroll, a mood pick and a row
     * scrolled sideways (the user's own choices are made at once).
     */
    private var settleDue = false

    /** Palette changes wait: the page moves, or its stop waits for the vertical settle ([settleDue]). */
    private fun lumenHeld(): Boolean = settleDue || pageMoving()

    /**
     * The page follows what it should now ([HomeLumenRules.followTarget]): the field and the
     * activity's LumenHost (the theme, the bar) cross-fade to its palette in 600 ms. A title whose
     * palette isn't known yet is extracted from the art on screen (Coil's cache only). Never on a
     * hidden page; never waited for by the curtain. Never while the page's list moves (W5-HOME):
     * then it is noted and made when the scroll stops ([PageHost.onListScrolling]), or, when the
     * vertical settle will pick the row it stopped on ([settleDue]), by the settle.
     */
    private fun applyLumen(animate: Boolean = true) {
        if (!viewReady || isHidden || !isAdded) return
        if (lumenHeld()) {
            lumenDeferred = true
            return
        }
        lumenDeferred = false
        val act = activity ?: return
        if (!livingArt) {
            lumenJob?.cancel()
            lumenPendingKey = null
            if (lumenShownKey != OFF_KEY) {
                lumenShownKey = OFF_KEY
                LumenHost.of(act).show(null, this, animate = animate)
            }
            return
        }
        val heroArt = hero?.currentArt()
        val share = if (ui?.heroShown == true) heroShareNow else 0f
        val mood = moodPickNow()?.let { HomeLumenRules.MoodPick(it.key, moodPickAt) }
        val t = HomeLumenRules.followTarget(share, heroArt, settled, mood, lumenTarget)
        lumenTarget = t
        if (t.key == lumenShownKey) {
            lumenJob?.cancel()
            lumenPendingKey = null
            return
        }
        if (t.key == lumenPendingKey && lumenJob?.isActive == true) return
        lumenJob?.cancel()
        lumenPendingKey = null
        when (t) {
            is HomeLumenRules.Target.Hero -> showArt(t.key, t.art, animate)
            is HomeLumenRules.Target.Card -> showArt(t.key, t.art, animate)
            is HomeLumenRules.Target.Mood -> showLumen(t.key, Mood.of(t.moodKey)?.palette(), null, null, animate)
            HomeLumenRules.Target.None -> showLumen(t.key, null, null, null, animate)
        }
    }

    private fun showArt(key: String, art: HomeLumenRules.Art, animate: Boolean) {
        PaletteStore.cached(art.key)?.let {
            showLumen(key, it, art.backdrop, art.poster, animate)
            return
        }
        val ctx = context?.applicationContext ?: return
        lumenPendingKey = key
        lumenJob = viewLifecycleOwner.lifecycleScope.launch {
            val p = quietlyOrNull("palette") { PaletteStore.of(ctx, art.key, art.backdrop, art.poster) }
            if (lumenPendingKey == key) lumenPendingKey = null
            if (lumenTarget?.key != key) return@launch
            // Found while the page moves: shown when it stops (then from the store's memory).
            if (p != null && lumenHeld()) {
                lumenDeferred = true
                return@launch
            }
            if (p == null) {
                // Not in Coil's cache yet: the colours stay, and it looks again a little later.
                val tries = lumenRetries[key] ?: 0
                if (tries < LUMEN_RETRIES) {
                    lumenRetries[key] = tries + 1
                    delay(LUMEN_RETRY_MS)
                    if (lumenTarget?.key == key && lumenShownKey != key) applyLumen()
                }
                return@launch
            }
            showLumen(key, p, art.backdrop, art.poster, animate)
        }
    }

    private fun showLumen(key: String, p: ArtPalette?, backdrop: String?, poster: String?, animate: Boolean) {
        val f = field ?: return
        val act = activity ?: return
        val host = LumenHost.of(act)
        lumenShownKey = key
        val fade = animate && SystemClock.uptimeMillis() >= host.snapUntil
        // The field and the host (the theme, the bar, the top strip) take the SAME palette: round 4
        // critics, Movies' Spider-Man had a red field under a navy bar, because the host still had
        // the art's dominant-led page roles while the field was led by the accent.
        val shown = fieldPalette(p)
        f.show(shown, backdrop, poster, animate = fade)
        host.show(shown, this, animate = fade)
    }

    /** The last [fieldPalette] made (its source palette, the field's), so a repeat is the same object. */
    private var fieldPaletteMade: Pair<ArtPalette, ArtPalette>? = null

    /**
     * The field's palette for the title palette [p] (round 2 critics: Movies' Spider-Man had a red
     * card, Play and actions over a navy field). The theme is seeded by the title's ACCENT (its vivid
     * hue) while the field tints with the page roles, led by the art's DOMINANT hue; when the two
     * hues are far apart, the field takes a palette led by the accent too, so the page and the title
     * read as one colour. Close hues, muted art, moods and the system palette: [p] as it is.
     */
    private fun fieldPalette(p: ArtPalette?): ArtPalette? {
        if (p == null || p.neutral) return p
        if (p.source != ArtPalette.Source.BACKDROP && p.source != ArtPalette.Source.POSTER) return p
        fieldPaletteMade?.let { (src, out) -> if (src === p) return out }
        val accent = Oklch.toLab(p.art.accent)
        val mid = Oklch.toLab(p.page(true).mid)
        val out = if (Oklch.chroma(accent) < FIELD_MIN_ACCENT_C || hueGap(Oklch.hue(accent), Oklch.hue(mid)) < FIELD_HUE_GAP) p
        else ArtPalette.fromSeed(p.key, p.art.accent, p.source)
        fieldPaletteMade = p to out
        return out
    }

    private fun hueGap(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    /** The activity's LumenHost, or null for one going away (never made again for it). */
    private fun lumenHost(): LumenHost? {
        val act = activity ?: return null
        if (!act.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return null
        return LumenHost.of(act)
    }

    /** A card's title as the field reads it; null for a live channel. */
    private fun artOfCard(card: HomeCard): HomeLumenRules.Art? = when (card) {
        is HomeCard.Channel -> card.ch.takeIf { it.kind != Kind.LIVE }?.let { ch ->
            HomeLumenRules.Art(PaletteStore.keyFor(ch.url), TitleArt.backdrop(ch.url), ch.logo)
        }
        is HomeCard.Resume -> resumeArt(card.p)
    }

    /** A Continue-watching card's title art: its show's / film's backdrop and its poster. */
    private fun resumeArt(p: WatchProgressEntity): HomeLumenRules.Art {
        val look = ResumeLabels.of(requireContext(), p, hideSpoilers = spoilerSafe)
        val backdrop = TitleArt.backdrop(p.url) ?: look.art?.takeIf { !look.artIsPoster }
        return HomeLumenRules.Art(PaletteStore.keyFor(p.url), backdrop, look.fallbackPoster ?: p.poster)
    }

    /**
     * The bold pass ("As built" O.4): a vertical scroll came to rest with the hero mostly gone: the
     * focused row ([HomeLumenRules.focusedRow]) settles its first card inside the start inset, and
     * the page cross-fades to it. A mood the user picked is kept.
     *
     * W5-HOME: the hold since the stop ([settleDue]) ends here. The change the scroll held back
     * ([lumenDeferred]) is made here too when no new card settles (no row on screen, a live
     * channel's card, the card already shown): nothing the scroll held back is lost.
     */
    private fun onPageSettled() {
        settleDue = false
        if (!settleFocusedCard() && lumenDeferred) applyLumen()
    }

    /** [onPageSettled]'s pick: true when a card settled and the page was told to follow it. */
    private fun settleFocusedCard(): Boolean {
        val u = ui ?: return false
        val list = u.list ?: return false
        if (isHidden || !livingArt || list.isScrollInProgress) return false
        if (moodPickNow() != null) return false
        if (u.heroShown && heroShareNow >= HomeLumenRules.HERO_SHARE) return false
        val info = list.layoutInfo
        val rows = info.visibleItemsInfo.mapNotNull { item -> u.rowLists[item.key as? String]?.let { item to it } }
        if (rows.isEmpty()) return false
        val d = resources.displayMetrics.density
        val header = (HEADER_DP * d).roundToInt()
        val tops = IntArray(rows.size) { rows[it].first.offset + header }
        val bottoms = IntArray(rows.size) { rows[it].first.offset + rows[it].first.size }
        val act = activity as? MainActivity
        val topPx = if (act != null && act.isEdgeReady) act.edge.topInset else 0
        val at = HomeLumenRules.focusedRow(tops, bottoms, topPx, info.viewportEndOffset - info.afterContentPadding)
        if (at < 0) return false
        val (row, state) = rows[at].second
        val cards = model?.shownCards(row) ?: return false
        val card = cards.getOrNull(settledIndex(state)) ?: return false
        val art = artOfCard(card) ?: return false
        if (settled?.art?.key == art.key && lumenShownKey == art.key) return false
        settled = HomeLumenRules.Settled(art, SystemClock.uptimeMillis())
        applyLumen()
        return true
    }

    // ── Moments (G.6): a still ghost at the tile's spot ──

    /**
     * A View at [b] (window px) in android.R.id.content: what a tile's moment grows out of (a window
     * for a poster) or plays in (a wide card's art box). It never moves; it goes with the menu, a
     * drag of the page and the page itself.
     */
    private fun placeGhost(b: Rect?): FrameLayout? {
        removeGhost()
        val act = activity ?: return null
        if (b == null) return null
        val content = act.findViewById<FrameLayout>(android.R.id.content) ?: return null
        val at = IntArray(2).also { content.getLocationInWindow(it) }
        val v = FrameLayout(act).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            val radius = 10 * resources.displayMetrics.density
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    if (v.width > 0 && v.height > 0) outline.setRoundRect(0, 0, v.width, v.height, radius)
                }
            }
            clipToOutline = true
        }
        content.addView(
            v,
            FrameLayout.LayoutParams(b.width.roundToInt().coerceAtLeast(1), b.height.roundToInt().coerceAtLeast(1)).apply {
                gravity = Gravity.TOP or Gravity.START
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

    /** A tile's moment: a poster's window out of the ghost, a wide card's in it. Stremio titles only. */
    private fun tileMoment(card: HomeCard, bounds: Rect?, still: () -> Boolean) {
        when (card) {
            is HomeCard.Channel -> {
                if (card.ch.kind == Kind.LIVE) return
                val g = placeGhost(bounds) ?: return
                TileMoments.onLongPress(g, card.ch.playlistId, card.ch.url, still = still)
            }
            is HomeCard.Resume -> {
                val h = ui?.tileSize(RowStyle.WIDE) ?: return
                val d = resources.displayMetrics.density
                // The card's picture: the top of the tile (its footer under it).
                val pic = bounds?.let { Rect(it.left, it.top, it.right, it.top + h.height.value * d) }
                val g = placeGhost(pic) ?: return
                TileMoments.onLongPress(g, HomeRowsModel.ownerOf(card.p, shell.activePlaylist.value?.id ?: -1L), card.p.url, artBox = g, still = still)
            }
        }
    }

    // ── Prepare (behind the curtain) ──

    /**
     * Called behind the loading curtain: waits for this page's rows, then fills every category row
     * and warms the poster cache, so scrolling later never shows rows filling in.
     */
    suspend fun prepare(playlistId: Long) {
        awaitRows(playlistId)
        val m = model ?: return
        val rows = ui?.rows.orEmpty()
        m.prepare(rows, hero?.logoUrls.orEmpty(), spoilerSafe)
        // The rows filled behind the curtain: their tiles' looks are made now, not as they compose.
        for (r in rows) m.shownCards(r)?.let { primeLooks(r, it) }
        updateRanks()
    }

    // ── Edit rows / Hide row ──

    /** From the top strip's Edit rows button and a row title's long-press: the Edit rows page (P11). */
    fun editRows() {
        val p = shell.activePlaylist.value ?: return
        val m = model ?: return
        val rows = m.editableRows()
        if (rows.isEmpty()) return
        startActivity(
            EditRowsActivity.intent(
                requireContext(), p.id, m.pageKey,
                keys = rows.map { it.key },
                titles = m.editTitles(rows),
                blocks = rows.map { it.block.orEmpty() },
            )
        )
    }

    /** "Not for me" on a poster: the taste remembers (with Undo), and For you drops it. */
    private fun notForMe(ch: ChannelEntity) {
        val ctx = context ?: return
        val store = com.fahadali.lumora.data.taste.TasteStore.of(ctx)
        val key = com.fahadali.lumora.data.stremio.Related.titleKey(ch.url) ?: ch.url
        store.dismiss(ch.playlistId, key)
        model?.dropFromForYou(ch.url)
        Hud.show(ctx, getString(R.string.not_for_me_done, com.fahadali.lumora.ui.common.Titles.clean(ch.name)), getString(R.string.undo)) {
            store.undo(ch.playlistId, key)
        }
    }

    private fun hideRow(row: HomeRow) {
        val p = shell.activePlaylist.value ?: return
        val m = model ?: return
        m.hideRow(p.id, row)
        Hud.show(requireContext(), getString(R.string.r2h_row_hidden, m.editTitles(listOf(row)).first()), getString(R.string.undo)) {
            m.unhideRow(p.id, row.key)
        }
    }

    private fun openAll(p: Long, k: String, group: String?, sort: Int = SORT_DEFAULT, title: String? = null) {
        val t = title ?: group ?: getString(if (k == Kind.SERIES) R.string.all_series else R.string.all_movies)
        startActivity(ChannelsActivity.intent(requireContext(), p, k, t, group = group, sort = sort))
    }

    /**
     * See all on a Stremio catalog row (P17): Discover on that catalog (a "Popular in <genre>" row
     * with that genre picked); a row Discover doesn't know: the row's titles, as before.
     */
    private fun openCatalog(p: Long, k: String, group: String) {
        val ctx = requireContext()
        val type = if (k == Kind.SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE
        if (repo.isGenreGroup(group)) {
            repo.genreRowOf(group)?.let { row ->
                startActivity(DiscoverActivity.intent(ctx, p, type, row.addonBase, row.catalogId, row.genre))
                return
            }
        }
        val source = ctx.app.stremioFor(p).catalogFor(type, group)
        if (source != null) startActivity(DiscoverActivity.intent(ctx, p, type, source.addon.base, source.catalog.id))
        else openAll(p, k, group)
    }

    /** My List's grid, newest first: one kind ([k]), or films and series together (null, P8). */
    private fun openMyList(p: Long, k: String?) {
        startActivity(
            ChannelsActivity.intent(
                requireContext(), p, k ?: Kind.MOVIE, getString(R.string.r1_home_my_list),
                favoritesOnly = true,
                kinds = if (k == null) listOf(Kind.MOVIE, Kind.SERIES) else null,
            )
        )
    }

    // ── Hero actions: Play / Resume and My List ──

    private class HeroState(val ch: ChannelEntity, val listed: Boolean, val resume: WatchProgressEntity?)

    /** [ch]'s state, again whenever its My List entry or any resume point changes (its own playlist's). */
    private fun heroState(ch: ChannelEntity): Flow<HeroState> =
        combine(repo.observeIsFavorite(ch.playlistId, ch.url), repo.observeProgressChanges()) { listed, _ ->
            HeroState(ch, listed, repo.resumeFor(ch))
        }

    private var heroResume: Pair<String, WatchProgressEntity?>? = null
    private var heroListed: Pair<String, Boolean>? = null

    private fun showHeroActions(state: HeroState) {
        val ch = state.ch
        val resume = state.resume
        heroResume = ch.url to resume
        heroListed = ch.url to state.listed
        val leftMs = resume?.takeIf { TimeLeft.minutes(it.durationMs, it.positionMs) != null }
            ?.let { it.durationMs - it.positionMs.coerceAtLeast(0L) }
        val ctx = requireContext()
        val label = when {
            leftMs != null -> CineCopy.resume(ctx, leftMs)
            resume != null -> getString(R.string.hero_resume)
            ch.kind == Kind.SERIES -> getString(R.string.episodes)
            else -> getString(R.string.play)
        }
        hero?.showActions(
            ch.url, label, play = resume != null || ch.kind != Kind.SERIES, listed = state.listed.takeIf { ch.id > 0 },
            spoken = leftMs?.let { CineCopy.resumeSpoken(ctx, it) },
            progress = resume?.takeIf { it.positionMs > 0L && it.durationMs > 0L }
                ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) },
        )
    }

    /** Play / Resume: a film plays (its sources, as from its page), a started show resumes its episode. */
    private fun heroPrimary(ch: ChannelEntity) {
        val activity = activity as? androidx.appcompat.app.AppCompatActivity ?: return
        val known = heroResume?.takeIf { it.first == ch.url }
        if (known == null) {
            viewLifecycleOwner.lifecycleScope.launch { heroGo(activity, ch, repo.resumeFor(ch)) }
            return
        }
        heroGo(activity, ch, known.second)
    }

    private fun heroGo(activity: androidx.appcompat.app.AppCompatActivity, ch: ChannelEntity, resume: WatchProgressEntity?) {
        when {
            resume != null -> Navigator.resume(activity, resume)
            ch.kind == Kind.SERIES -> Navigator.open(activity, ch)
            else -> Navigator.playTitle(activity, ch)
        }
    }

    /** In or out of My List at once, with Undo; the button follows the database from then on. */
    private fun heroToggleList(ch: ChannelEntity) {
        val ctx = requireContext()
        val app = ctx.app
        val repo = app.repository
        viewLifecycleOwner.lifecycleScope.launch {
            val was = heroListed?.takeIf { it.first == ch.url }?.second
                ?: nowModel?.takeIf { nowChannel?.url == ch.url }?.listed
                ?: repo.isFavorite(ch.playlistId, ch.url)
            heroListed = ch.url to !was
            hero?.showActions(ch.url, null, play = false, listed = !was, keepLabel = true)
            if (nowChannel?.url == ch.url) nowModel?.let { m ->
                nowModel = m.copy(listed = !was)
                pushNow()
            }
            val change = app.appScope.launch { quietly("hero My List") { repo.setFavorite(ch.playlistId, ch.url, !was, ch) } }
            Hud.show(
                ctx,
                getString(if (was) R.string.r1_home_removed_my_list else R.string.r1_home_added_my_list),
                getString(R.string.undo),
            ) {
                app.appScope.launch {
                    change.join()
                    quietly("hero My List undo") {
                        if (repo.isFavorite(ch.playlistId, ch.url) != was) repo.setFavorite(ch.playlistId, ch.url, was, ch)
                    }
                }
            }
        }
    }

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("HomeFragment", "$what failed", e)
        }
    }

    // ── Empty states and the notice ──

    /** No playlist at all: the "add one" state; else the empty state when there is nothing. */
    private fun bindAccount(p: PlaylistEntity?, noPlaylists: Boolean) {
        val u = ui ?: return
        if (p == null && noPlaylists) {
            u.empty = EmptyUi(LumoraIcons.live, getString(R.string.no_playlists), getString(R.string.no_playlists_hint), getString(R.string.add_playlist))
            emptyAction = { shell.dialogs.showAddChooser() }
            hero?.submit(emptyList())
            hero?.setNow(null, null)
        } else {
            showEmptyState(p)
        }
    }

    private var emptyAction: (() -> Unit)? = null

    /** A page with nothing on it says WHY, with the one button that fixes it (no rows and no hero). */
    private fun showEmptyState(p: PlaylistEntity?) {
        val u = ui ?: return
        // Only once this playlist's rows are in (never "nothing here" while they are on their way).
        // The mood row alone is not something to show: it picks from the catalogs, so with none it
        // only ever held skeletons (the "no catalogs" Home showed four empty posters and no message).
        val blank = u.rows.none { it.key != HomeRowsModel.ROW_MOOD } && hero?.isEmpty != false && model?.rowsFor == p?.id
        if (p == null) {
            u.fallback = null
            if (!shell.hasNoPlaylists.value) u.empty = null
            return
        }
        // The same reasons stand by for rows that all come in empty (HomeScreen's fallback): the
        // page never ends up blank. Its action is the button's while it shows.
        val why = emptyFor(p)
        u.fallback = why
        if (!blank) {
            u.empty = null
            return
        }
        u.empty = why
    }

    /** Why [p]'s page has nothing to show, with the one button that fixes it ([emptyAction]). */
    private fun emptyFor(p: PlaylistEntity): EmptyUi {
        return when {
            // The last refresh failed: that is why there is nothing, so offer to try again.
            p.lastError != null -> {
                emptyAction = {
                    com.fahadali.lumora.work.RefreshScheduler.refreshNow(
                        requireContext(), p.id, replace = true,
                        requiresNetwork = !com.fahadali.lumora.work.RefreshScheduler.isLocal(p.source),
                    )
                }
                EmptyUi(LumoraIcons.error, getString(R.string.home_update_failed, p.name), p.lastError, getString(R.string.home_try_again))
            }
            // A Stremio profile with no catalog addons has nothing to list.
            p.isStremio -> {
                emptyAction = { shell.select(R.id.nav_addons) }
                EmptyUi(LumoraIcons.add, getString(R.string.home_no_catalogs), getString(R.string.home_no_catalogs_hint), getString(R.string.home_add_addons))
            }
            // An IPTV playlist with channels but no films or series.
            else -> {
                emptyAction = { shell.select(R.id.nav_live) }
                EmptyUi(LumoraIcons.live, getString(R.string.home_live_only), getString(R.string.home_live_only_hint), getString(R.string.home_open_live))
            }
        }
    }

    /** The playlist the notice is about. */
    private var noticeFor: PlaylistEntity? = null

    /**
     * IPTV Home only, for an Xtream playlist that ends within a week or has ended, unless the user
     * put this step's notice away (it comes back at the next one: 7, 3, 1 days, ended).
     */
    private fun updateNotice(p: PlaylistEntity?) {
        val u = ui ?: return
        val due = p != null && kind == null && !p.isStremio && p.isXtream &&
            ExpiryNotice.state(p) != ExpiryNotice.State.OK && !ExpiryNotice.dismissed(settings.prefs, p)
        noticeFor = if (due) p else null
        u.notice = if (due && p != null) expiryUi(p) else null
    }

    private fun expiryUi(p: PlaylistEntity): ExpiryUi {
        val ctx = requireContext()
        val expired = ExpiryNotice.state(p) == ExpiryNotice.State.EXPIRED
        val days = ExpiryNotice.daysLeft(p)?.coerceAtLeast(1) ?: 1
        val title = if (expired) ctx.getString(R.string.r2h_expiry_expired)
        else ctx.resources.getQuantityString(R.plurals.r2h_expiry_soon, days, days)
        val body = if (expired) ctx.getString(R.string.r2h_expiry_renew, p.name) else {
            val end = p.expiresAt?.let { DateUtils.formatDateTime(ctx, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR) }
            if (end != null) ctx.getString(R.string.r2h_expiry_ends_on, p.name, end) else p.name
        }
        return ExpiryUi(expired, title, body)
    }

    /**
     * The footer line: an episode as "S2 E8 · The Winter Line" (its own title as the player saved it;
     * an Up next's title is left out under Hide spoilers), "S2 E8" without one; a film as "Movie ·
     * 2026" or "Movie", the way Library's continue card says it.
     */
    private fun resumeLine(p: WatchProgressEntity): String? {
        val ep = ResumeLabels.episode(p)
        if (ep == null) {
            val movie = getString(R.string.movie_label)
            val year = Titles.year(p.title.orEmpty()) ?: filmYears.years.value[p.url] ?: run {
                askYear(p)
                null
            }
            return year?.let { getString(R.string.cine_home_line, movie, it) } ?: movie
        }
        val (season, number) = ep
        val code = CineCopy.episode(requireContext(), season, number)
        val title = LibraryRules.episodeTitle(p)?.takeIf { !(spoilerSafe && p.durationMs <= 0L) }
        return if (title != null) getString(R.string.cine_home_line, code, title) else code
    }

    private fun askYear(p: WatchProgressEntity) {
        val profile = shell.activePlaylist.value?.takeIf { it.isStremio } ?: return
        filmYears.ask(lifecycleScope, requireContext().app, profile.id, p.url)
    }

    override fun scrollToTop() {
        val u = ui ?: return
        u.scrollTop++
        // Back at the top, the tab bar is always there (a jump reports no scroll the bar can follow).
        FloatingBarHider.of(shell.floatingBar).let { h -> if (h.hidden) h.show() }
    }

    override fun onStart() {
        super.onStart()
        settings.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        applyPosterTitles()
        applyLivingArt()
        field?.still = isHidden || covered
        if (!isHidden) applyLumen()
        if (stripWanted()) refreshRemote()
        claimRail()
    }

    /**
     * The rail draws no fill while this page is shown with its field (the field runs on under it:
     * [HomeFieldFrame]); hidden, destroyed or with Living art off, the rail paints its own again.
     */
    private fun claimRail() {
        val a = activity as? MainActivity ?: return
        val on = view != null && !isHidden && field?.isVisible == true
        runCatching { a.navigationBar }.getOrNull()?.setRailUnderlay(this, on)
    }

    override fun onStop() {
        settings.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        // The field holds still while the page is stopped (D.4).
        field?.still = true
        cancelHover()
        ui?.refreshing = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) hero?.start()
        view?.post {
            updateOverArt()
            reportArtBottom(force = true)
        }
        val safe = settings.hideSpoilers
        if (safe != spoilerSafe) {
            spoilerSafe = safe
            labelsChanged()
        }
        // A day may have passed: the subscription notice's step (and whether it shows).
        updateNotice(shell.activePlaylist.value)
        if (!isHidden && guideOn) ui?.let { it.now++ }
        startNowTicker()
    }

    override fun onPause() {
        hero?.stop()
        nowTicker?.cancel()
        nowTicker = null
        super.onPause()
    }

    /**
     * Pull to refresh, telling the truth: offline it says so, a refresh that takes long carries on in
     * the background with a word, and a failure says why with Retry. Signed in to Stremio, the indicator goes as soon as the
     * account's films are in; the addons' rows follow behind it (one slow addon held it up).
     */
    private fun startPullRefresh() {
        val u = ui ?: return
        val p = shell.activePlaylist.value ?: return
        val ctx = requireContext()
        val r = com.fahadali.lumora.work.RefreshScheduler
        u.refreshing = true
        // A newer pull has the indicator: the one before it, still waiting for its rows, leaves it alone.
        val mine = ++pulls
        r.refreshNow(ctx, p.id, replace = true, requiresNetwork = !r.isLocal(p.source))
        // MLT2: rows that failed (offline) are asked again, with their placeholders back meanwhile.
        if (model?.retryFailed() == true) u.retries++
        val errorBefore = p.lastError
        var films = false
        viewLifecycleOwner.lifecycleScope.launch {
            films = repo.askAccount(p.id)
            if (films && mine == pulls) ui?.refreshing = false
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val state = r.observeState(ctx, p.id)
                val started = kotlinx.coroutines.withTimeoutOrNull(START_WAIT_MS) { state.first { it != com.fahadali.lumora.work.RefreshScheduler.RefreshState.Idle } }
                if (started is com.fahadali.lumora.work.RefreshScheduler.RefreshState.Waiting && started.noNetwork) {
                    if (mine == pulls) ui?.refreshing = false
                    Hud.show(ctx, R.string.home_pull_offline)
                    return@launch
                }
                val finished = kotlinx.coroutines.withTimeoutOrNull(PULL_SPIN_MS) { state.first { it == com.fahadali.lumora.work.RefreshScheduler.RefreshState.Idle } }
                if (mine == pulls) ui?.refreshing = false
                if (finished == null) {
                    if (!films) Hud.show(ctx, R.string.home_pull_background)
                    return@launch
                }
                val after = repo.getPlaylist(p.id) ?: return@launch
                val err = after.lastError
                if (err != null && err != errorBefore && isAdded) {
                    Hud.show(ctx, getString(R.string.last_error, err), getString(R.string.retry)) {
                        r.refreshNow(ctx, p.id, replace = true, requiresNetwork = !r.isLocal(after.source))
                    }
                }
            } finally {
                // Whatever ends this wait (a failure, the view going), the indicator never stays up.
                if (mine == pulls) ui?.refreshing = false
            }
        }
    }

    private var pulls = 0

    /**
     * The hero follows the status bar's height (its wordmark line sits under it); no hero: the rows
     * start under the status bar and the top strip.
     */
    private fun heroGap() {
        val u = ui ?: return
        val h = hero ?: return
        if (shell.isEdgeReady) {
            h.topInset = shell.edge.topInset
            u.topInsetPx = shell.edge.topInset
            if (!followsTopInset) {
                followsTopInset = true
                shell.edge.onTopInset { px ->
                    hero?.topInset = px
                    ui?.topInsetPx = px
                }
            }
        }
        val shown = !h.isEmpty
        if (u.heroShown != shown) u.heroShown = shown
        if (!shown) h.artBox.isVisible = false
        updateOverArt()
        view?.post { reportArtBottom(force = true) }
    }

    private var followsTopInset = false

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) hero?.stop() else hero?.start()
        ui?.shown = !hidden && !covered
        ui?.themeShown = !hidden
        // A hidden page holds its field still and gives the bar back (B.8); shown again, it takes it.
        field?.still = hidden || covered
        if (hidden) {
            ui?.refreshing = false
            hero?.onScreen = false
            lumenHost()?.clear(this)
            lumenJob?.cancel()
            lumenPendingKey = null
            lumenShownKey = null
            Moments.stopMoment()
            cancelHover()
            removeGhost()
            ui?.longPress?.dismiss()
        } else {
            ui?.list?.let { onListScrolled(it) }
            applyLumen()
            if (remoteWanted() || stripWanted()) refreshRemote()
        }
        claimRail()
        if (!hidden) view?.post {
            updateOverArt()
            reportArtBottom(force = true)
        }
        if (!hidden && guideOn) ui?.let { it.now++ }
    }

    /** The hero's cards start under the chip line: the page's own icons and frost. */
    private fun updateOverArt() {
        if (isHidden || !isResumed) return
        val act = activity as? MainActivity ?: return
        if (!act.isEdgeReady) return
        act.edge.setOverArt(false)
    }

    /**
     * The page scrolled (or was laid out): how much of the hero is on screen (its turn, the palette's
     * lead), where the art ends for the shell's top band (P77) and the hero's fade under it, the art
     * box over the hero's card, and the bar back at the top.
     *
     * W5-HOME: HomeScreen calls this only while the hero (no hero: the first rows) moves, and once
     * more as it goes; past it, a scroll frame doesn't get here. No allocation, no prefs, no post.
     */
    private fun onListScrolled(list: LazyListState) {
        val u = ui ?: return
        followPageTop(list)
        val h = hero ?: return
        val info = list.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull()
        val heroItem = first?.takeIf { it.index == 0 && u.heroShown }
        heroShareNow = if (heroItem != null) {
            HomeLumenRules.visibleShare(heroItem.offset, heroItem.size, info.viewportEndOffset)
        } else 0f
        h.onScreen = !isHidden && heroShareNow > 1f / 3f
        if (heroItem == null && h.artBox.isVisible) h.artBox.isVisible = false
        checkHeroLead()
        reportArtBottom()
        // Back at the top, the tab bar is always there (a jump reports no drag). Only on arriving
        // there: a hero that resizes while the page already sits at the top is no scroll, and must
        // not undo a shrink / slide the bar is in the middle of.
        val atTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
        if (atTop && !wasAtTop && !isHidden) {
            activity?.let { FloatingBarHider.of(shell.floatingBar).let { b -> if (b.hidden) b.show() } }
        }
        wasAtTop = atTop
    }

    /** The page was at the top at the last [onListScrolled] (the bar comes back on arriving there). */
    private var wasAtTop = false

    /** The shell's section for this page: Home, Movies or Series. */
    private val sectionId: Int
        get() = when (kind) {
            Kind.MOVIE -> R.id.nav_movies
            Kind.SERIES -> R.id.nav_series
            else -> R.id.nav_home
        }

    /** The list [followPageTop] follows, and its job (one per view). */
    private var topList: LazyListState? = null
    private var topJob: Job? = null

    /**
     * Tells the shell whether the page's first screen is up with more of the page under the bar
     * (the hero, or the wordmark's room with no hero, and the row under it, at rest; the list can
     * still scroll on): the download pill steps aside over it, where it sat on the Continue row's
     * cards and their (i) (round 1 critics), and the profile's ring says what runs instead. The
     * first screen lasts until the page has moved a quarter of its height (or past its first item).
     * A page that ends above the pill's room (it fits, or it is parked at its end: the list keeps
     * that room under its last row) has nothing under the pill: it shows there.
     *
     * Started from [onListScrolled] (the list is the page's own, from its composition). The answer is
     * a derived state: past the first item it reads only the first index, so a scroll frame further
     * down costs one int compare; the shell hears only a change.
     */
    private fun followPageTop(list: LazyListState) {
        if (topList === list && topJob?.isActive == true) return
        val owner = viewLifecycleOwnerLiveData.value ?: return
        topJob?.cancel()
        topList = list
        val top = androidx.compose.runtime.derivedStateOf {
            if (list.firstVisibleItemIndex != 0) return@derivedStateOf false
            val h = list.layoutInfo.viewportSize.height
            // Not measured yet: the first screen (the pill never flashes up before the page is laid out).
            if (h == 0) return@derivedStateOf true
            list.firstVisibleItemScrollOffset < h / 4 && list.canScrollForward
        }
        topJob = owner.lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { top.value }.distinctUntilChanged().collect { t ->
                (activity as? MainActivity)?.setPageTop(sectionId, t)
            }
        }
    }

    /** The page's list is moving: a drag, a fling or a pull ([PageHost.onListScrolling]). */
    private var pageScrolling = false

    /** The art's bottom last went to the shell as "scrolled away", and the hero is still gone. */
    private var artAway = false

    /** The page's list is moving now (the flag, or the list itself a frame before the flag hears it). */
    private fun pageMoving(): Boolean = pageScrolling || ui?.list?.isScrollInProgress == true

    /**
     * P77: tells the shell where this page's art ends (window px): the hero's card top; scrolled
     * away, far above the screen; with no hero, the first row's top. And the hero fades as its
     * buttons come up under the strip. The shell's TopProtectionView is the page's ONE top
     * treatment (W5-HOME): this is its input.
     *
     * Once "scrolled away" has been told and the hero is still gone, nothing more is done (no View
     * call) unless [force]: the page shown again, resumed or laid out anew (the shell starts every
     * section with no band, and drops what a page not on show tells it).
     */
    private fun reportArtBottom(force: Boolean = false) {
        if (isHidden || !isAdded) return
        val u = ui ?: return
        val list = u.list ?: return
        val info = list.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return
        val h = hero
        val withHero = u.heroShown && h != null
        val away = if (withHero) first.index != 0 else list.firstVisibleItemIndex > 1
        if (away) {
            if (artAway && !force) return
            val act = activity as? MainActivity ?: return
            artAway = true
            act.onArtBottom(this, SCROLLED_AWAY_PX)
            return
        }
        artAway = false
        val act = activity as? MainActivity ?: return
        val root = view ?: return
        val rootTop = IntArray(2).also { root.getLocationInWindow(it) }[1]
        val y: Int = if (withHero && h != null) {
            val top = rootTop + first.offset
            heroTopWindow = top.toFloat()
            // Gone by the time the card's buttons reach the band: a hero still fading under the
            // strip showed a ghost of Play, My List and the dashes behind the top protection.
            val band = act.topBandBottom
            val a = h.fadeUnder(if (band > 0) band + (HERO_FADE_LEAD_DP * resources.displayMetrics.density).roundToInt() else band, top)
            if (u.heroAlpha != a) u.heroAlpha = a
            // The art box only matters to a moment, and a moment never plays while the page moves
            // (a scroll or a pull stops it): placed at rest, or while one is in the box.
            if (!pageMoving() || h.artBox.childCount > 0) placeArtBox(top, rootTop)
            top + h.cardTopPx
        } else {
            // No hero: the first row's top (item 1, under the wordmark's room); none yet: nothing.
            val row = if (first.index >= 1) first else info.visibleItemsInfo.getOrNull(1) ?: return
            rootTop + row.offset
        }
        act.onArtBottom(this, y)
    }

    /** The art box over the hero's card in the middle (its top 16:9), moved with the hero. */
    private fun placeArtBox(heroTop: Int, rootTop: Int) {
        val h = hero ?: return
        val root = view ?: return
        val box = h.artBox
        // The card's real width (the carousel's keylines can make it narrower than the guess).
        val w = h.cardWidthPx
        val bh = h.cardArtHeightPx
        box.layoutParams?.let { lp ->
            if (lp.width != w || lp.height != bh) {
                lp.width = w
                lp.height = bh
                box.layoutParams = lp
            }
        }
        val x = (root.width - w) / 2f
        val y = (heroTop - rootTop + h.cardTopPx).toFloat()
        if (box.translationX != x) box.translationX = x
        if (box.translationY != y) box.translationY = y
        if (!box.isVisible) box.isVisible = true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        hero?.shownItemUrl?.let { outState.putString(STATE_HERO_URL, it) }
        moodPick?.let { (profile, mood) ->
            outState.putString(STATE_MOOD, mood.key)
            outState.putLong(STATE_MOOD_PROFILE, profile)
        }
    }

    override fun onDestroyView() {
        (activity as? MainActivity)?.let { a -> runCatching { a.navigationBar }.getOrNull()?.setRailUnderlay(this, false) }
        // No first screen of this page on show any more: the pill may show over the next one.
        topJob?.cancel()
        topJob = null
        topList = null
        (activity as? MainActivity)?.setPageTop(sectionId, false)
        super.onDestroyView()
        hero?.release()
        hero = null
        lumenHost()?.clear(this)
        lumenJob?.cancel()
        lumenJob = null
        lumenPendingKey = null
        lumenShownKey = null
        lumenTarget = null
        momentJob?.cancel()
        momentJob = null
        cancelHover()
        removeGhost()
        remoteJob?.cancel()
        remoteJob = null
        nowFavJob?.cancel()
        nowFavJob = null
        pageSettleJob?.cancel()
        pageSettleJob = null
        remoteOn = false
        lastShown = null
        nowTicker?.cancel()
        nowTicker = null
        nowPlaying = null
        guideFor = null
        followsTopInset = false
        posterBases.evictAll()
        resumeLooks.clear()
        resumeWarmed.clear()
        pageScrolling = false
        lumenDeferred = false
        settleDue = false
        artAway = false
        ui = null
        model = null
        field = null
        compose = null
    }

    /** The Top 10 rows' ranks (P2): the hero's "#3 in Movies" and the TOP 10 pills elsewhere. */
    private fun updateRanks() {
        val u = ui ?: return
        val m = model ?: return
        if (!isAdded) return
        val map = m.ranks(u.rows)
        if (map == topRanks) return
        topRanks = map
        hero?.setRanks(map.mapValues { (_, r) ->
            getString(if (r.kind == Kind.SERIES) R.string.r2h_rank_series else R.string.r2h_rank_movies, r.place)
        })
        u.status++
    }

    /** "Titles under posters" (P67) as it is now. */
    private fun applyPosterTitles() {
        val u = ui ?: return
        val on = HomeRowPrefs.posterTitles(settings.prefs)
        if (on == posterTitles) return
        posterTitles = on
        u.posterTitles = on
    }

    /** The active playlist's guide (P10): a new playlist, or its guide refreshed, forgets the programmes known. */
    private fun updateGuide(p: PlaylistEntity?) {
        val key = p?.let { it.id to it.epgUpdatedAt }
        if (key == guideFor) return
        guideFor = key
        guideOn = p != null && !p.isStremio && p.epgUpdatedAt != null
        nowPlaying?.clear()
        ui?.let {
            it.guideOn = guideOn
            it.now++
        }
    }

    /** Live tiles' programmes once a minute, and Tonight's end times, while Home is resumed and shown. */
    private fun startNowTicker() {
        nowTicker?.cancel()
        nowTicker = viewLifecycleOwner.lifecycleScope.launch {
            while (true) {
                delay(NOW_TICK_MS)
                if (!isHidden && guideOn) ui?.let { it.now++ }
                if (!isHidden && (remoteWanted() || stripWanted())) refreshRemote()
            }
        }
    }

    private fun cancelHover() {
        hoverJob?.cancel()
        hoverJob = null
    }

    // ── The tiles' looks (W5-HOME): made once per card, when its row's cards arrive ──

    /** A poster tile's words and pictures that stay while the title's row stays the same. */
    private class PosterBase(
        val name: String,
        /** The name with its rating, as a clean poster is read out ("Dune, IMDb 8.1"). */
        val named: String,
        val ratingLine: String?,
        val backdrop: String?,
        val glowKey: String,
        /** Added in the last week: the NEW pill (not on the New rows' own cards). */
        val fresh: Boolean,
    ) {
        /** Its logo went to ArtPrefetch's disk warm-up (once, as a tile first showed it). */
        var warmed = false
    }

    /** Poster looks by the title's row as it is (a refreshed row with new data is made again); bounded. */
    private val posterBases = android.util.LruCache<ChannelEntity, PosterBase>(POSTER_LOOKS)

    /** Continue watching's looks by url, with the entry they were made from; cleared when their words change. */
    private val resumeLooks = HashMap<String, Pair<WatchProgressEntity, ResumeLook>>()

    /** Continue-watching cards whose art went to ArtPrefetch (once per card, as its tile first showed it). */
    private val resumeWarmed = HashSet<String>()

    private val badgeLive: String by lazy { getString(R.string.r2k_badge_live) }
    private val badgeTop10: String by lazy { getString(R.string.r2k_badge_top10) }
    private val badgeNew: String by lazy { getString(R.string.r2k_badge_new) }

    /** [ch]'s poster look as made once (Titles.clean, the rating's words, the art's keys). */
    private fun posterBase(ch: ChannelEntity): PosterBase {
        posterBases.get(ch)?.let { return it }
        val shown = if (ch.kind == Kind.LIVE) ch.name else Titles.clean(ch.name)
        val rating = ratingLabel(ch.rating)?.removePrefix("★")?.trim()
        val named = if (rating == null) shown
        else getString(if (Stremio.parseKey(ch.url) != null) R.string.r2h_poster_imdb else R.string.r2h_poster_rated, shown, rating)
        val base = PosterBase(
            name = shown,
            named = named,
            ratingLine = ratingLabel(ch.rating),
            backdrop = TitleArt.backdrop(ch.url),
            glowKey = PaletteStore.keyFor(ch.url),
            fresh = (ch.addedAt ?: 0) > System.currentTimeMillis() - HomeRowsModel.NEW_WINDOW_MS,
        )
        posterBases.put(ch, base)
        return base
    }

    /** [p]'s Continue-watching look: made once per entry, again when the words change ([labelsChanged]). */
    private fun resumeLook(p: WatchProgressEntity): ResumeLook {
        resumeLooks[p.url]?.let { (was, look) -> if (was == p) return look }
        val look = buildResume(p)
        resumeLooks[p.url] = p to look
        return look
    }

    /**
     * A row's cards arrived (or the rows came in): their looks are made now, so a tile coming on
     * screen (or composed ahead of it by the prefetch) only looks them up. No artwork is asked for
     * here: that waits for a tile to show the card (ArtPrefetch's rules).
     */
    private fun primeLooks(row: HomeRow, cards: List<HomeCard>) {
        if (view == null || row.style == RowStyle.LOGO) return
        for (c in cards) {
            when (c) {
                is HomeCard.Channel -> posterBase(c.ch)
                is HomeCard.Resume -> resumeLook(c.p)
            }
        }
    }

    /** Continue watching's words changed (new episodes, a film's year, Hide spoilers): made again as shown. */
    private fun labelsChanged() {
        resumeLooks.clear()
        ui?.let { it.labels++ }
    }

    /** The profile on show's ticks as last seen (kept across stops: a change made while stopped still counts). */
    private var ticksSeen: Set<String>? = null

    /**
     * Watched ticks (CLAUDE.md "Data": per profile). Every card on this page is the profile on show's
     * (its own playlist's rows), so only that profile's store is followed: a tick in another profile
     * no longer re-derives the page's tiles (W5-HOME). The set last seen is remembered across stops,
     * never `drop(1)` (a change made on the title's page must still show when Home comes back).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun followTicks() {
        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                shell.activePlaylist.map { it?.id }.distinctUntilChanged()
                    .flatMapLatest { id -> if (id == null) flowOf(null) else app.watchedFor(id).keys }
                    .collect { keys ->
                        val seen = ticksSeen
                        ticksSeen = keys
                        if (seen != null && keys != null && keys !== seen) ui?.let { it.ticks++ }
                    }
            }
        }
    }

    /** A Continue-watching card's words and pictures (no artwork asked for: [PageHost.resume] does that). */
    private fun buildResume(p: WatchProgressEntity): ResumeLook {
        val ctx = requireContext()
        val isNew = p.url in newEpisodes.episodes
        val look = ResumeLabels.of(ctx, p, newEpisode = isNew, hideSpoilers = spoilerSafe)
        val episode = ResumeLabels.episode(p) != null
        val art = look.art?.takeIf { it.isNotBlank() }
        val portrait = art != null && (look.artIsPoster || (episode && METAHUB_POSTER in art))
        val wide = listOfNotNull(art?.takeIf { !portrait }, if (episode) TitleArt.backdrop(p.url) else null)
            .filter { it.isNotBlank() }.distinct()
        val poster = (look.fallbackPoster ?: art?.takeIf { portrait })?.takeIf { it.isNotBlank() }
        val line = resumeLine(p)
        val chip = ResumeChip.of(TimeLeft.minutes(p.durationMs, p.positionMs), isNew, pillSaysNew = false)
        val time = when (chip.kind) {
            ResumeChip.Kind.TIME -> CineCopy.timeLeft(ctx, chip.minutes * MINUTE_MS)
            ResumeChip.Kind.NEW_EPISODE -> getString(R.string.r2h_new_episode)
            ResumeChip.Kind.UP_NEXT -> getString(R.string.up_next)
        }
        // "New episode" is state (the one accent); with time left it leads the chip.
        val chipText = if (isNew && chip.kind == ResumeChip.Kind.TIME) getString(R.string.lumora_dot_join, getString(R.string.r2h_new_episode), time) else time
        val spoken = when (chip.kind) {
            ResumeChip.Kind.TIME -> CineCopy.timeLeftSpoken(ctx, chip.minutes * MINUTE_MS)
            ResumeChip.Kind.NEW_EPISODE -> getString(R.string.r2h_new_episode)
            ResumeChip.Kind.UP_NEXT -> getString(R.string.up_next)
        }
        val said = listOfNotNull(look.title.takeIf { it.isNotBlank() }, line, spoken)
        val details = p.detailsChannelId != null || Stremio.parseKey(p.url) != null || shell.activePlaylist.value?.isXtream == true
        return ResumeLook(
            name = look.title,
            wide = wide,
            poster = poster,
            logo = TitleArt.logo(p.url),
            glowKey = PaletteStore.keyFor(p.url),
            chip = chipText,
            chipAccent = isNew,
            line = line,
            progress = look.progress?.let { it / 1000f },
            description = said.takeIf { it.isNotEmpty() }?.reduce { a, c -> getString(R.string.r1_home_resume_card, a, c) },
            details = if (details) getString(R.string.r2h_resume_details, look.title) else null,
        )
    }

    // ── The page's host (HomeScreen's taps, loads and scroll) ──

    private inner class PageHost : HomeHost {

        override fun ensureLoaded(row: HomeRow) {
            val m = model ?: return
            m.ensureLoaded(row, viewLifecycleOwner.lifecycleScope) { r, cards ->
                // The row's tiles' looks are made now, once, not as each tile composes (W5-HOME).
                if (cards != null) primeLooks(r, cards)
                if (cards != null && r.style == RowStyle.RANKED) updateRanks()
                // The mood row's films can be Tonight's pick (G.5).
                if (cards != null && r.key == HomeRowsModel.ROW_MOOD && stripWanted()) refreshRemote()
            }
        }

        override fun poster(row: HomeRow, ch: ChannelEntity, titles: Boolean): PosterLook {
            val b = posterBase(ch)
            // Its logo to the disk cache while the user browses: once, as a tile first shows it
            // (only tiles that are composed reach this; logos only, never a backdrop).
            if (!b.warmed) {
                b.warmed = true
                ArtPrefetch.card(requireContext(), ch.url)
            }
            val pill = when {
                ch.kind == Kind.LIVE -> badgeLive
                row.style != RowStyle.RANKED && ch.url in topRanks -> badgeTop10
                b.fresh && row.key !in HomeRowsModel.NEW_ROWS -> badgeNew
                else -> null
            }
            return PosterLook(
                name = b.name,
                poster = ch.logo,
                backdrop = b.backdrop ?: TitleArt.backdrop(ch.url),
                glowKey = b.glowKey,
                rating = ch.rating,
                line = if (titles) b.ratingLine else null,
                ticked = model?.ticked(ch) == true,
                newEpisode = ch.kind == Kind.SERIES && ch.url in newEpisodes.shows,
                pill = pill,
                description = if (!titles) b.named else null,
            )
        }

        override fun resume(p: WatchProgressEntity, index: Int): ResumeLook {
            val look = resumeLook(p)
            // Likely played next: logo into memory, backdrop to disk, for the player's loading cover;
            // further along the row, its logo only. Once per card, as its tile first shows it.
            val near = index < ART_PREFETCH_CARDS
            if (resumeWarmed.add(if (near) p.url else CARD_WARM_PREFIX + p.url)) {
                val ctx = requireContext()
                if (near) ArtPrefetch.forItem(ctx, p.url) else ArtPrefetch.card(ctx, p.url)
            }
            return look
        }

        override fun live(ch: ChannelEntity): LiveLook {
            val on = if (ch.kind == Kind.LIVE && guideOn) nowPlaying?.get(ch.tvgId) else null
            val now = System.currentTimeMillis()
            val elapsed = on?.takeIf { it.endMs > it.startMs }?.let { ((now - it.startMs).toFloat() / (it.endMs - it.startMs)).coerceIn(0f, 1f) }
            return LiveLook(
                name = ch.name,
                logo = ch.logo,
                glowKey = PaletteStore.keyFor(ch.url),
                live = ch.kind == Kind.LIVE && on == null,
                programme = on?.title,
                progress = elapsed,
                description = on?.let { getString(R.string.r2h_live_now, ch.name, it.title) } ?: ch.name,
            )
        }

        override fun open(card: HomeCard) {
            val ctx = context ?: return
            when (card) {
                is HomeCard.Channel -> Navigator.open(ctx, card.ch)
                is HomeCard.Resume -> Navigator.resume(ctx, card.p)
            }
        }

        override fun details(p: WatchProgressEntity) {
            context?.let { ItemActions.openDetails(it, p) }
        }

        override fun longPress(card: HomeCard, bounds: Rect?) {
            val ctx = context ?: return
            val scope = viewLifecycleOwner.lifecycleScope
            scope.launch {
                val actions = quietlyOrNull("tile menu") {
                    when (card) {
                        is HomeCard.Channel -> ItemActions.channelActions(ctx, scope, card.ch) + listOfNotNull(
                            // Suggestions leave it out from now on (data/taste); it goes from For you at once.
                            if (card.ch.kind == Kind.LIVE) null else getString(R.string.not_for_me) to { notForMe(card.ch) },
                        )
                        is HomeCard.Resume -> ItemActions.resumeActions(ctx, scope, card.p)
                    }
                }.orEmpty()
                val u = ui ?: return@launch
                val lp = u.longPress ?: return@launch
                if (actions.isEmpty()) return@launch
                u.menu = card.key to actions
                lp.open(card.key, bounds)
                // G.6: a poster's moment window grows out of it, a wide card's plays in its picture.
                tileMoment(card, bounds) { lp.key == card.key }
            }
        }

        override fun seeAll(row: HomeRow) {
            when (val s = row.seeAll ?: return) {
                is SeeAll.All -> openAll(s.playlistId, s.kind, s.group, s.sort, s.title)
                is SeeAll.Catalog -> openCatalog(s.playlistId, s.kind, s.group)
                is SeeAll.MyList -> openMyList(s.playlistId, s.kind)
                SeeAll.LiveTab -> shell.select(R.id.nav_live)
            }
        }

        override fun rowMenu(row: HomeRow, bounds: Rect?) {
            val u = ui ?: return
            val lp = u.longPress ?: return
            val key = ROW_MENU_PREFIX + row.key
            u.menu = key to listOf(
                getString(R.string.r2h_row_hide) to { hideRow(row) },
                getString(R.string.edit_rows) to { editRows() },
            )
            lp.open(key, bounds)
        }

        override fun retryMood(key: String, quiet: Boolean) {
            if (!quiet) compose?.let { Motion.tick(it) }
            model?.retry(key)
            ui?.let { it.retries++ }
        }

        override fun refresh() = startPullRefresh()

        override fun pullArmed() {
            compose?.let { Motion.tick(it) }
        }

        override fun noticeDetails() {
            val p = noticeFor ?: return
            shell.dialogs.showAccount(p) { shell.select(R.id.nav_playlists) }
        }

        override fun noticeDismiss() {
            val p = noticeFor ?: return
            compose?.let { Motion.tick(it) }
            ExpiryNotice.dismiss(settings.prefs, p)
            updateNotice(p)
        }

        override fun servicesOpen() {
            activity?.let { SettingsActivity.open(it, SettingsActivity.Page.SERVICES) }
        }

        override fun servicesClose() {
            val id = shell.activePlaylist.value?.id ?: return
            compose?.let { Motion.tick(it) }
            settings.prefs.edit().putBoolean(StreamingServices.closedKey(id), true).apply()
            servicesClosed.value += id
        }

        override fun emptyAction() {
            emptyAction?.invoke()
        }

        override fun pickMood(mood: Mood?) = this@HomeFragment.pickMood(mood)

        override fun pickForMe() = openPick()

        override fun tonightPlay() {
            val plan = tonightPlan ?: return
            compose?.let { Motion.confirm(it) }
            plan.picks.firstOrNull()?.let { tonightPlay(it) }
        }

        override fun tonightOpen(index: Int) {
            val plan = tonightPlan ?: return
            compose?.let { Motion.tick(it) }
            plan.picks.getOrNull(index)?.let { tonightOpen(it) }
        }

        override fun tonightBedtime() {
            val act = activity ?: return
            val pid = shell.activePlaylist.value?.id ?: return
            BedtimeDialog.show(act, pid, LumoraPrefs.bedtime(act, pid))
        }

        override fun tonightHide() {
            val ctx = requireContext()
            LumoraPrefs.setTonight(ctx, false)
            pushStrip()
            pushNow()
            submitShown()
            val app = ctx.applicationContext
            Hud.show(ctx, ctx.getString(R.string.lumora_tonight_hidden), ctx.getString(R.string.lumora_tonight_undo)) {
                LumoraPrefs.setTonight(app, true)
                if (viewReady) refreshRemote()
            }
        }

        override fun onListScrolled(list: LazyListState) = this@HomeFragment.onListScrolled(list)

        override fun onListScrolling(scrolling: Boolean) {
            pageSettleJob?.cancel()
            pageScrolling = scrolling
            // A new scroll (or this stop) decides the hold again.
            settleDue = false
            if (scrolling) {
                // The page scrolling closes a moment (G.6) and its ghost, and a long-press menu
                // whose tile has moved away (its dim's lit hole would stay at the old spot).
                Moments.stopMoment()
                removeGhost()
                ui?.longPress?.takeIf { it.key != null }?.dismiss()
                return
            }
            if (!viewReady) return
            // At rest: the palette change the scroll held back (the hero's lead, its turn, a
            // palette that arrived), and the hero's art box back over its card. Made now only when
            // the vertical settle won't pick a card (the hero leads, a mood is kept: W5-HOME);
            // else the settle picks the row the page stopped on and makes it then, ONE change: the
            // settled card the page has may be a row it has left (a fade to it, then another).
            val heroLeadsNow = ui?.heroShown == true && heroShareNow >= HomeLumenRules.HERO_SHARE
            settleDue = livingArt && !isHidden && !HomeLumenRules.changeAtStop(heroLeadsNow, moodPickNow() != null)
            if (lumenDeferred && !settleDue) applyLumen()
            reportArtBottom()
            pageSettleJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(HomeLumenRules.SETTLE_MS)
                onPageSettled()
            }
        }

        override fun onRowSettled(row: HomeRow, card: HomeCard) {
            if (!viewReady || isHidden) return
            val art = artOfCard(card) ?: return
            settled = HomeLumenRules.Settled(art, SystemClock.uptimeMillis())
            // A row scrolled sideways is the user's own pick: made at once (W5-HOME: not held).
            settleDue = false
            applyLumen()
        }

        override fun onMenuClosed() {
            hero?.holdForMenu(null)
            removeGhost()
        }

        override fun hoverStart(card: HomeCard, bounds: Rect?) {
            cancelHover()
            hoverJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(HOVER_MS)
                tileMoment(card, bounds) { true }
            }
        }

        override fun hoverEnd() {
            val started = hoverJob?.isCompleted == true
            cancelHover()
            if (started) {
                Moments.stopMoment()
                removeGhost()
            }
        }
    }

    companion object {
        private const val PICK_WARM_MS = 4_500L
        private const val ARG_KIND = "kind"
        private const val STATE_HERO_URL = "hero_item_url"
        private const val STATE_MOOD = "lumora_mood"
        private const val STATE_MOOD_PROFILE = "lumora_mood_profile"
        private const val ROW_MENU_PREFIX = "row:"

        private const val ENTRANCE_STEPS = 6
        private const val HERO_ITEMS = 10
        private const val START_WAIT_MS = 3_000L
        private const val PULL_SPIN_MS = 20_000L
        /** Cards per row whose title art is warmed when they are composed (ArtPrefetch). */
        private const val ART_PREFETCH_CARDS = 12
        /** [ART_PREFETCH_CARDS]' warm-up set: a card warmed for its logo only. */
        private const val CARD_WARM_PREFIX = "card:"
        /** Poster looks kept (a few screens of every row, a profile's worth). */
        private const val POSTER_LOOKS = 1500
        private const val NOW_TICK_MS = 60_000L
        private const val MINUTE_MS = 60_000L
        /** P77: the art's bottom once the hero has scrolled away (far above any band). */
        private const val SCROLLED_AWAY_PX = -100_000
        /** The hero is gone once its card's bottom is this far under the top band (its buttons' row and padding). */
        private const val HERO_FADE_LEAD_DP = 72f
        /** A row's header above its tiles (the focused row's tiles start under it). */
        private const val HEADER_DP = 54
        /** A MetaHub poster's address (portrait), as opposed to its backgrounds and episode stills. */
        private const val METAHUB_POSTER = "images.metahub.space/poster/"
        /** LumenHost's key while Living art is off (the system palette). */
        private const val OFF_KEY = "lumora_off"
        private const val LUMEN_RETRY_MS = 1_000L
        private const val LUMEN_RETRIES = 4
        /** The field follows the accent when its hue is this far (degrees) from the page roles' ... */
        private const val FIELD_HUE_GAP = 45f
        /** ... and the accent has a colour of its own (OKLCH chroma). */
        private const val FIELD_MIN_ACCENT_C = 0.04f
        /** A stylus / mouse rests this long on a card before its moment plays (G.6). */
        private const val HOVER_MS = 1_000L
        private const val TONIGHT_SCAN = 6
        private const val TONIGHT_FILMS = 12

        fun newInstance(kind: String?) = HomeFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, kind) }
        }
    }
}

/**
 * Home's page with the breathing field behind it (Lumora D.4): the field is measured at 112% of the
 * page and centred (its drift never shows an edge), and every touch on the page wakes its drift
 * ([BreathingField.touched]; it rests after 60 s without one). Touches go on to the page as usual.
 */
class HomeFieldFrame @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private var field: BreathingField? = null

    private fun fieldView(): BreathingField? {
        field?.let { if (it.parent === this) return it }
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c is BreathingField) {
                field = c
                return c
            }
        }
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val f = fieldView() ?: return
        if (f.visibility == View.GONE) return
        val w = ((measuredWidth + bleed()) * OVERSCAN).toInt().coerceAtLeast(1)
        val h = (measuredHeight * OVERSCAN).toInt().coerceAtLeast(1)
        f.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val f = fieldView() ?: return
        if (f.visibility == View.GONE) return
        val b = bleed()
        if (b > 0) {
            // Drawn past this frame's start edge, under the rail: the page's container must not clip it.
            clipChildren = false
            (parent as? ViewGroup)?.clipChildren = false
        }
        val l = (width + b - f.measuredWidth) / 2 - b
        val t = (height - f.measuredHeight) / 2
        f.layout(l, t, l + f.measuredWidth, t + f.measuredHeight)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) fieldView()?.touched()
        return super.dispatchTouchEvent(ev)
    }

    /**
     * How far the field runs on past the page's start edge: the start margin the shell gives the
     * page's container on an expanded screen (the navigation rail's room, LumoraNavigationBar), so
     * the field is under the rail too and the rail and the page read as one surface.
     */
    private fun bleed(): Int {
        val lp = (parent as? View)?.layoutParams as? ViewGroup.MarginLayoutParams ?: return 0
        return lp.marginStart.coerceAtLeast(0)
    }

    private companion object {
        /** The field is this much of the page (D.4: 112%). */
        const val OVERSCAN = 1.12f
    }
}
