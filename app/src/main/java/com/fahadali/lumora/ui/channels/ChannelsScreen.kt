@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.channels

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedState
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.browse.CategoryPagesTheme
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.posterLine
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.library.rememberLibraryPalette
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.m3e.rememberListScrolling
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.ChoiceSheet
import com.fahadali.lumora.ui.m3e.components.ChoiceGroup
import com.fahadali.lumora.ui.m3e.components.GroupedChoiceSheet
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraPageMenuDefaults
import com.fahadali.lumora.ui.common.categoryLabel
import com.fahadali.lumora.ui.common.groupByPrefix
import com.fahadali.lumora.ui.common.splitPrefix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraMenuDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraPosterGridSpec
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBarSearch
import com.fahadali.lumora.ui.m3e.components.LumoraListDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.browse.LocalCategoryPagesPalette
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.rememberPosterGrid
import com.fahadali.lumora.ui.m3e.components.FittedPosterGridBox
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.tileBounds
import com.fahadali.lumora.ui.search.SearchR2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.work.RefreshScheduler
import androidx.compose.material.icons.rounded.Radio
import kotlinx.coroutines.launch

/*
 * Channels (W1-CHANNELS) in Material 3 Expressive: every See all, My List, category grid, live list
 * and the multi-view picker (ChannelsActivity).
 *
 * - The kit's collapsing top bar (LumoraTopAppBar: Back, the page's name, a tap on it back to the
 *   top) with Categories (long live lists), Sort (poster grids) and Search. The search is the bar's
 *   own field (LumoraTopAppBarSearch); what is typed lives in the saved state, so a fold keeps it,
 *   and the picker opens with it. Back clears what is typed first, then closes it.
 * - Sort: an M3 dropdown at its button, the order in use ticked (GridSort's terms per grid).
 * - The filter row under the bar on poster grids, never scrolled away (it takes the bar's colour as
 *   it collapses): [Genre ▾] [Decade ▾] [Unwatched], the kit's borderless filter chips. A short list
 *   of genres or decades drops from its chip; a long one (GridFilters.longList) is the kit's
 *   ChoiceSheet, as is the category picker. Which one is open is saved: a fold opens it again.
 * - Films and series: a grid of the kit's poster tiles in the kit's columns for the page's width
 *   (rememberPosterGrid: DeskMetrics.widthDp; its tiles fitted to the grid's real width,
 *   FittedPosterGridBox), keyed by url, the name and its facts line under each,
 *   the rating, My List, the watched tick (the title's OWN profile), NEW EPISODE on My List's shows,
 *   a progress bar on titles part way through, and the count of versions on an IPTV "All" tile.
 * - Live channels: the kit's segmented rows, the channel's logo plate, what is on now (and how far
 *   through), and the favourite toggle (with Undo); in the picker a tap picks (the row ticks) and
 *   the page answers with its id.
 * - While a list's first page loads: still tiles in the grid's shape (or the M3E loading indicator
 *   on a live list); while a Genre / Decade pick's first page comes, the same tiles cover the old
 *   answer. Empty, nothing-matches, everything-watched and error states are the kit's
 *   LumoraEmptyState, each with its one way out.
 * - Long press: the kit's still menu (ItemActions.channelActions; "Versions (3)" first on a grouped
 *   title) at the tile's spot as it was pressed, and a Stremio title's trailer moment out of a ghost
 *   there (TileMoments, where MomentPolicy allows).
 * - Back to top: a tap on the bar, or the small button that comes in on the way back up.
 *
 * Lumora light: a STILL breathing field behind the page in its palette (Live TV's and the Library's
 * rule: no drift), so a list opened from Live TV keeps the tab's light (round 2 critics); Living art
 * off: the plain surface. Always dark (LumoraTheme). Nothing here animates or asks for frames while
 * the page sits still.
 */

/** What the intent says about the page (fixed for its life). */
@Immutable
internal class ChannelsSetup(
    /** The name the caller gave the page ("Movies", "UK | Sports"). */
    val title: String?,
    /** The multi-view picker: a tap answers with the channel instead of playing it. */
    val pickMode: Boolean,
    /** A live list opened on all its channels: Categories switches it to one. */
    val canPickGroup: Boolean,
)

/** Which menu or sheet is open (saved: a fold opens it again). */
private const val OPEN_SORT = "sort"
private const val OPEN_GENRE = "genre"
private const val OPEN_DECADE = "decade"
private const val OPEN_GROUP = "group"

private const val TAG = "Lumora-Channels"

/** A Genre / Decade pick whose pages never come: the old answer shows again after this. */
private const val CHANGE_TIMEOUT_MS = 4_000L

/** Between rows of posters (the tile's name and line are part of the tile). */
private val RowGap = 14.dp

/** A live row's logo plate (P71). */
private val PlateSize = DpSize(56.dp, 40.dp)

/** What the content area shows over (or instead of) the list. */
private enum class Shown { LIST, LOADING, COVER, EMPTY, ERROR }

/**
 * ChannelsViewModel's choices and pages on the page. [titleColours]: a page of titles that isn't an
 * IPTV categories page (My List, See all of a Stremio row, History): Lumora light's many-titles rule
 * (LumoraTitleTheme): it wears the last title colour the app showed (the Library's), else the first
 * of its leading titles whose palette is already known (PaletteStore.cached, never decoded here),
 * kept for the page's life, so it is the same warm Lumora surface family as the live lists opened
 * from this activity, not a flat neutral page (round 2 critics); none known: CategoryPagesTheme's
 * warm palette (round 3). The categories pages pass false:
 * the activity already gives them CategoryPagesTheme.
 */
@Composable
internal fun ChannelsRoute(activity: ChannelsActivity, vm: ChannelsViewModel, setup: ChannelsSetup, titleColours: Boolean = false) {
    // Straight from the view model's cached flow: a recreated page gets its pages on the first frame.
    val tiles = vm.pages.collectAsLazyPagingItems()
    if (!titleColours) {
        // The categories pages' palette (the activity wraps this route in CategoryPagesTheme; read in
        // the same frame as its scheme), and when none is known at all (a fresh process, no channel's
        // logo in Coil's cache): Lumora's warm colour, as My List and Edit categories, never the
        // neutral graphite (round 2 critics: the live list, its category sheet and a category's
        // posters on #1F1F1F / #262626 with grey hearts and bars). One tree whichever is in use: the
        // page keeps its state when the real palette arrives (the colours cross-fade).
        val known = LocalCategoryPagesPalette.current
        val warm = remember { ArtPalette.fromSeed(WARM_FALLBACK_KEY, WARM_FALLBACK_SEED, ArtPalette.Source.POSTER) }
        val page = known ?: warm
        LumoraTitleTheme(page) { ChannelsPage(activity, vm, setup, tiles, fieldPalette = page) }
        return
    }
    // Memory lookups only (no extraction): the first few loaded tiles, until one has a palette.
    val count = tiles.itemCount
    val context = androidx.compose.ui.platform.LocalContext.current
    var lead by remember { mutableStateOf<String?>(null) }
    var decodeTried by remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        if (lead != null) return@LaunchedEffect
        for (i in 0 until minOf(count, LEAD_TILES)) {
            val key = tiles.peek(i)?.row?.channel?.url?.let { PaletteStore.keyFor(it) } ?: continue
            if (PaletteStore.cached(key) != null) {
                lead = key
                break
            }
        }
        // None in memory (round 4: My List rendered on the flat graphite): once per page, after the
        // first posters have had time to land in Coil's cache, ask PaletteStore for the leading
        // posters' palettes (Coil's cache only, never the network; PaletteStore's own gate), a
        // page-level one-off, never on bind.
        if (lead != null || decodeTried || count == 0) return@LaunchedEffect
        decodeTried = true
        delay(LEAD_DECODE_DELAY_MS)
        for (i in 0 until minOf(count, LEAD_DECODES)) {
            val ch = tiles.peek(i)?.row?.channel ?: continue
            val key = PaletteStore.keyFor(ch.url)
            val p = PaletteStore.of(context, key, null, ch.logo)
            if (p != null && p.source != ArtPalette.Source.SYSTEM) {
                lead = key
                break
            }
        }
    }
    // No title colour known yet (a fresh process, nothing in the Library seen): the categories
    // pages' warm palette (the last shown, else the playlist's), never the neutral graphite and a grey
    // menu (round 3 critics: My List looked like another app next to Live TV). One tree whichever
    // palette is in use, so the page keeps its state when the title colour arrives; the categories
    // palette only goes into LumenHost while it is the one in use.
    val titlePalette = rememberLibraryPalette(lead)
    // Nothing known at all (no title colour, no categories palette: CategoryPagesTheme then leaves
    // the activity's LumenHost on the system graphite): Lumora's warm page colour, so My List is
    // never a flat neutral page next to Live TV's warm one (round 4 critics). A real palette, when
    // one arrives, takes over (same tree: the colours cross-fade, the page keeps its state).
    val lumen = remember(activity) { LumenHost.of(activity) }
    val onShow by lumen.palette.collectAsStateWithLifecycle()
    val warm = remember { ArtPalette.fromSeed(WARM_FALLBACK_KEY, WARM_FALLBACK_SEED, ArtPalette.Source.POSTER) }
    val pagePalette = titlePalette ?: warm.takeIf { onShow.source == ArtPalette.Source.SYSTEM }
    CategoryPagesTheme(record = false, shown = titlePalette == null, playlistId = vm.playlistId) {
        // The field behind the page: the title colour, else the categories palette on show, else the warm one.
        val field = titlePalette ?: onShow.takeIf { it.source != ArtPalette.Source.SYSTEM } ?: warm
        LumoraTitleTheme(pagePalette) { ChannelsPage(activity, vm, setup, tiles, fieldPalette = field) }
    }
}

/** How many leading tiles a titles page looks through for a known palette. */
private const val LEAD_TILES = 12

/** How many leading posters a titles page decodes (from Coil's cache) when none is known, and when. */
private const val LEAD_DECODES = 4
private const val LEAD_DECODE_DELAY_MS = 1_200L

/** A titles page's colour when the app knows none: Lumora's warm copper (never the graphite). */
private const val WARM_FALLBACK_KEY = "lumora:warm"
private const val WARM_FALLBACK_SEED = 0xFFB0683A.toInt()

/** The page itself, in the theme [ChannelsRoute] gives it. */
@Composable
private fun ChannelsPage(
    activity: ChannelsActivity,
    vm: ChannelsViewModel,
    setup: ChannelsSetup,
    tiles: LazyPagingItems<ChannelsViewModel.Tile>,
    /** The breathing field's palette; null: the one on show in the activity's LumenHost (the categories pages'). */
    fieldPalette: ArtPalette?,
) {
    val app = activity.app
    val repo = app.repository
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val group by vm.group.collectAsStateWithLifecycle()
    val sort by vm.sortBy.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val hideWatched by vm.hideWatched.collectAsStateWithLifecycle()
    val genre by vm.genre.collectAsStateWithLifecycle()
    val decade by vm.decade.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()
    val decades by vm.decades.collectAsStateWithLifecycle()
    val asked by vm.asked.collectAsStateWithLifecycle()
    val stremio by produceState<Boolean?>(null) { value = vm.isStremio() }

    val posterGrid = vm.posterGrid
    val pickMode = setup.pickMode
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    // ── The page's name ──
    val myListTitle = when (vm.kinds.toSet()) {
        setOf(Kind.MOVIE) -> stringResource(R.string.r1_lib_my_list_kind, stringResource(R.string.tab_movies))
        setOf(Kind.SERIES) -> stringResource(R.string.r1_lib_my_list_kind, stringResource(R.string.tab_series))
        else -> stringResource(R.string.my_list)
    }
    val rawTitle = group.takeIf { setup.canPickGroup }
        ?: myListTitle.takeIf { vm.myList }
        ?: setup.title
        ?: stringResource(R.string.all_channels)
    // A category's page: the provider's raw name ("UK | Sports") is only the filter key (vm.group).
    // The page says "Sports", its prefix ("UK") as the bar's subtitle, as Live TV shows it ("Sports"
    // under "UK") and the category sheet does (round 1 critics: a pipe in a display title read as
    // unformatted data, and one category had two names). Other pages' names are as given.
    val (subtitle, title) = remember(rawTitle, group) {
        if (group != null && rawTitle == group) splitPrefix(rawTitle) else null to rawTitle
    }

    // ── The search: the bar's field ──
    var field by rememberSaveable { mutableStateOf(vm.query.value) }
    val closeSearch: () -> Unit = {
        field = ""
        vm.setQuery("")
        vm.setSearching(false)
    }
    // Back clears what is typed first, then closes the search (the old bar's "clear, dismiss").
    BackHandler(enabled = searching) {
        if (field.isNotEmpty()) {
            field = ""
            vm.setQuery("")
        } else {
            closeSearch()
        }
    }

    // ── What the list is showing ──
    val grid = rememberLazyGridState()
    val list = rememberLazyListState()
    // The grid (and the filter row over it) starts where the bar's back button does, at every
    // width: the kit's wider unfolded inset (24dp) pushed the posters and the Unwatched chip in from
    // the back arrow's 16dp (round 2 critics). Columns still come from the page's width.
    val spec = rememberPosterGrid(insetDp = BAR_START_DP)
    val count = tiles.itemCount
    val first = if (count > 0) tiles.peek(0) else null
    // A Genre / Decade pick: its first pages cover the old answer until they are in (or a while).
    var timedOut by remember { mutableStateOf<ChannelsViewModel.Ask?>(null) }
    LaunchedEffect(asked) {
        delay(CHANGE_TIMEOUT_MS)
        timedOut = asked
    }
    val a = asked
    val changing = posterGrid && first != null && a != null && timedOut != a &&
        (first.ask.genre != a.genre || first.ask.decade != a.decade)
    // A new answer on screen (a sort, a filter, a search, a category): from its top. Not the first
    // pages this page gets: a fold keeps its place.
    val shownAsk = if (!changing) first?.ask else null
    val lastShown = remember { arrayOfNulls<ChannelsViewModel.Ask>(1) }
    SideEffect {
        if (shownAsk != null) {
            val before = lastShown[0]
            if (before != null && before != shownAsk) {
                if (posterGrid) grid.requestScrollToItem(0) else list.requestScrollToItem(0)
            }
            lastShown[0] = shownAsk
        }
    }
    val states = tiles.loadState
    val filtering = vm.canHideWatched && hideWatched
    // Pages filtered down to nothing are only "empty" once there is nothing more to load.
    val done = states.refresh is LoadState.NotLoading &&
        (!filtering || states.append.endOfPaginationReached || states.append is LoadState.Error)
    val shown = when {
        changing -> Shown.COVER
        count > 0 -> Shown.LIST
        states.refresh is LoadState.Error -> Shown.ERROR
        done -> Shown.EMPTY
        else -> Shown.LOADING
    }

    // ── Back to the top: the bar's tap, the button ──
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    var backToTop by remember { mutableStateOf(false) }
    val toTop: () -> Unit = {
        backToTop = false
        // A jump, not a glide (a long list took seconds), with the bar opened out again.
        scope.launch { if (posterGrid) grid.scrollToItem(0) else list.scrollToItem(0) }
        scrollBehavior.state.heightOffset = 0f
    }
    if (posterGrid) FollowBackToTop(grid, spec.columns) { backToTop = it } else FollowBackToTop(list) { backToTop = it }

    // ── Choices ──
    val tick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val applySort: (Int) -> Unit = { s ->
        if (s != vm.sortBy.value) {
            tick()
            vm.setSort(s)
        }
    }
    val applyGenre: (String?) -> Unit = { g ->
        if (g != vm.genre.value) {
            tick()
            vm.setGenre(g)
        }
    }
    val applyDecade: (Int?) -> Unit = { d ->
        if (d != vm.decade.value) {
            tick()
            vm.setDecade(d)
        }
    }

    // ── Opening things ──
    val opening = remember { arrayOfNulls<Job>(1) }
    val openTile: (ChannelsViewModel.Tile) -> Unit = { t ->
        val ch = t.row.channel
        val key = ch.titleKey
        when {
            pickMode -> activity.pick(ch)
            // A grouped title (P33) opens its best version (versionsOf's first: the one this
            // profile is watching, else the one in My List, else the best feed), as Search does.
            key != null && t.versions >= 2 && ch.kind != Kind.LIVE -> {
                if (opening[0]?.isActive != true) opening[0] = scope.launch {
                    val best = try {
                        repo.versionsOf(vm.playlistId, ch.kind, key).firstOrNull()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "versions of ${ch.name} not read", e)
                        null
                    }
                    Navigator.open(activity, best ?: ch, vm.group.value, vm.favoritesOnly)
                }
            }
            else -> Navigator.open(activity, ch, vm.group.value, vm.favoritesOnly)
        }
    }

    // ── Long press: the still menu at the tile ──
    val longPress = rememberTileLongPress()
    var menu by remember { mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null) }
    val showVersions: (ChannelsViewModel.Tile, Rect?, String) -> Unit = { t, bounds, key ->
        scope.launch {
            val ch = t.row.channel
            val all = try {
                repo.versionsOf(vm.playlistId, ch.kind, key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "versions of ${ch.name} not read", e)
                emptyList()
            }
            if (all.isEmpty()) return@launch
            // Every version by its raw name ("EN| Dune 4K", "FHD| Dune (2021)"), at the same spot.
            val labels = SearchR2.versionLabels(all)
            menu = t.key to all.mapIndexed { i, v -> labels[i] to { Navigator.open(activity, v, vm.group.value, vm.favoritesOnly) } }
            longPress.open(t.key, bounds)
        }
    }
    val onLong: (ChannelsViewModel.Tile, Rect?) -> Unit = { t, bounds ->
        scope.launch {
            val ch = t.row.channel
            val actions = try {
                ItemActions.channelActions(activity, activity.lifecycleScope, ch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "menu of ${ch.name} not built", e)
                emptyList()
            }
            val titleKey = ch.titleKey
            val versions = if (t.versions < 2 || titleKey == null || ch.kind == Kind.LIVE) {
                emptyList()
            } else {
                listOf(activity.getString(R.string.r2s_versions_menu, t.versions) to { showVersions(t, bounds, titleKey) })
            }
            val items = versions + actions
            if (items.isEmpty()) return@launch
            menu = t.key to items
            longPress.open(t.key, bounds)
            // A film's / show's trailer moment beside the menu (TileMoments: Stremio titles, Wi-Fi,
            // no power saver...), from the title's OWN profile, for as long as this menu is open.
            if (ch.kind != Kind.LIVE) longPress.moment(ch.playlistId, ch.url)
        }
    }

    // ── The page ──
    // Lumora light (round 2 critics): the list one level under Live TV keeps the tab's still
    // breathing field in the page's palette, so going deeper never drops to a flat neutral page.
    // Living art off: the theme's plain surface, as before.
    val living = remember(activity) { LumoraPrefs.livingArt(activity) }
    val lumenPalette by remember(activity) { LumenHost.of(activity).palette }.collectAsStateWithLifecycle()
    val pageFieldPalette = fieldPalette ?: lumenPalette.takeIf { it.source != ArtPalette.Source.SYSTEM }
    if (living) PageField(activity, pageFieldPalette)
    // Live TV's cards (round 2 critics): over the field the live rows are the field's own colour
    // lifted a tone (LumoraFieldTints, as Live TV's and Edit categories' rows), never the scheme's
    // near-neutral surfaceContainerHigh beside the tab's tinted cards. Off: the scheme's containers.
    val fieldRoles = if (living) (pageFieldPalette ?: ArtPalette.system(activity)).page(com.fahadali.lumora.ui.m3e.isNight()) else null
    val tints = remember(fieldRoles) { fieldRoles?.let { LumoraFieldTints.of(it) } }
    val rest = if (living) Color.Transparent else cs.surface
    // What covers the list (loading, cover, messages): the page colour, or nothing over the field
    // (the list under it is then hidden instead, so an older answer never shows through).
    val coverFill = if (living) Color.Transparent else cs.surface
    // The bar's band as it collapses: over the field, the field's own deep colour (the shell's top
    // band, DESIGN_ONE_SYSTEM 4), never the scheme's grey-brown surfaceContainer over a red field.
    val scrolled = fieldRoles?.let { Color(it.deep).copy(alpha = 1f) } ?: cs.surfaceContainer
    val barState = scrollBehavior.state
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val filterRow = GridFilters.row(
        vm.canFilter, vm.canHideWatched, genres?.size, decades?.size, genre, decade, vm.expectFilters, searching,
    )
    // Nothing here at all (no search, no filter, no pick that could be undone): sorting or hiding
    // watched titles has nothing to act on, so the sort is off and the filter row steps aside.
    val bareEmpty = shown == Shown.EMPTY && query.isEmpty() && !filtering && genre == null && decade == null
    val showFilterRow = posterGrid && !pickMode && (vm.canFilter || vm.canHideWatched) && filterRow.visible && !bareEmpty
    val searchHint = stringResource(if (posterGrid) R.string.channels_search_titles else R.string.channels_search_channels)
    val sortOptions = stremio?.let { GridSort.options(vm.myList, it) }
    // The page's overlays (the long-press and sort menus, the category / genre / decade sheets) wear
    // the field's tints on the title's light, as its rows do (round 3 critics: a khaki menu and a
    // grey-brown sheet over a red page). Living art off: null, the scheme's containers.
    CompositionLocalProvider(LocalLumoraFieldTints provides tints) {
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = rest,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // The bar and the filter row read as one bar: the row takes the bar's colour as it collapses.
            // The band is painted HERE and only here (the bar is handed Color.Transparent below):
            // a translucent band painted twice comes out at double strength over the bar's width.
            Column(
                Modifier.drawBehind {
                    drawRect(
                        com.fahadali.lumora.ui.m3e.components.barBand(
                            rest, scrolled, FastOutLinearInEasing.transform(barState.collapsedFraction),
                        ),
                    )
                },
            ) {
                // The live list stops growing at LIVE_MAX_WIDTH, centred (as Live TV): so does the bar,
                // so its title keeps the rows' start edge. The band behind it (above) stays full width.
                Box(
                    Modifier
                        .windowInsetsPadding(horizontal)
                        .then(if (posterGrid) Modifier else Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = LIVE_MAX_WIDTH)),
                ) {
                    LumoraTopAppBar(
                        title = title,
                        subtitle = subtitle,
                        scrollBehavior = scrollBehavior,
                        onBack = { activity.finish() },
                        onTitleTap = toTop,
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        search = if (!searching) {
                            null
                        } else {
                            {
                                LumoraTopAppBarSearch(
                                    query = field,
                                    onQueryChange = {
                                        field = it
                                        vm.setQuery(it.trim())
                                    },
                                    onClose = closeSearch,
                                    placeholder = searchHint,
                                )
                            }
                        },
                        actions = {
                            if (setup.canPickGroup) {
                                IconButton(onClick = { open = OPEN_GROUP }, shapes = IconButtonDefaults.shapes()) {
                                    Icon(Icons.AutoMirrored.Rounded.List, contentDescription = stringResource(R.string.all_categories))
                                }
                            }
                            if (posterGrid) {
                                Box {
                                    IconButton(onClick = { open = OPEN_SORT }, enabled = !bareEmpty, shapes = IconButtonDefaults.shapes()) {
                                        Icon(LumoraIcons.sort, contentDescription = stringResource(R.string.sort))
                                    }
                                    val options = sortOptions
                                    FilterMenu(open == OPEN_SORT && options != null, { open = null }) {
                                        if (options != null) {
                                            val checked = GridSort.shownAs(sort, options)
                                            for (o in options) {
                                                MenuRow(stringResource(labelOf(o.label)), o.sort == checked) {
                                                    open = null
                                                    applySort(o.sort)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // Nothing here to look through (an empty Favourites, an empty category):
                            // off, as Sort is (round 1 critics: an enabled Search over an empty list).
                            IconButton(onClick = { vm.setSearching(true) }, enabled = !bareEmpty, shapes = IconButtonDefaults.shapes()) {
                                Icon(LumoraIcons.search, contentDescription = stringResource(R.string.search))
                            }
                        },
                    )
                }
                if (showFilterRow) {
                    FilterRow(
                        row = filterRow,
                        genre = genre,
                        decade = decade,
                        genres = genres,
                        decades = decades,
                        hideWatched = hideWatched,
                        open = open,
                        onOpen = { open = it },
                        onGenre = applyGenre,
                        onDecade = applyDecade,
                        onUnwatched = {
                            tick()
                            vm.setHideWatched(!vm.hideWatched.value)
                        },
                        inset = spec.inset,
                        modifier = Modifier.windowInsetsPadding(horizontal),
                    )
                }
            }
        },
    ) { padding ->
        // The Scaffold's padding as a modifier (read while laying out, after the bar is measured):
        // read in composition it kept the open bar's height after the bar collapsed (Discover's
        // lesson: a gap the bar's travel tall over the list). Only its top is set (no insets here).
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(horizontal),
        ) {
            // Over the field the covers are see-through: the list under them steps out of sight.
            val hideList = living && shown != Shown.LIST
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (hideList) 0f else 1f }) {
                if (posterGrid) {
                    PosterGrid(activity, vm, tiles, grid, spec, pickMode, openTile, onLong, longPress::isOpen)
                } else {
                    LiveList(activity, vm, tiles, list, pickMode, openTile, onLong, longPress::isOpen, tints)
                }
            }
            when (shown) {
                Shown.LIST -> Unit
                Shown.COVER -> LoadingTiles(spec, coverFill)
                Shown.LOADING -> if (posterGrid) LoadingTiles(spec, coverFill) else LoadingLive(coverFill)
                Shown.ERROR -> Message(coverFill) {
                    LumoraEmptyState(
                        icon = LumoraIcons.error,
                        title = stringResource(R.string.channels_error),
                        body = stringResource(R.string.channels_error_hint),
                        action = stringResource(R.string.channels_try_again) to { tiles.retry() },
                    )
                }
                Shown.EMPTY -> Message(coverFill) {
                    EmptyContent(activity, vm, setup, title, query, filtering)
                }
            }
            BackToTopButton(backToTop && shown == Shown.LIST, toTop, Modifier.align(Alignment.BottomEnd))
        }
    }
    // Over the whole page (bar included), never inside the list: what scrolls under the menu never
    // moves it, and its dim covers the top bar as Live TV's does (no lit band over a dark list,
    // round 1 critics). The kit's long-press menu as every page has it: the app's one symbol set
    // (ItemActions.iconLookup, the StillMenu default), no header: the pressed tile stays lit in the
    // dim and its glow lights (menuOpen below), which says which one the menu is for.
    StillMenu(longPress, items = { key -> menu?.takeIf { it.first == key }?.second.orEmpty() })
    }

    // ── Sheets (opened again after a fold) ──
    when (open) {
        OPEN_GENRE -> {
            val options = genres
            if (options != null) {
                val opts = GridFilters.genreOptions(options, genre)
                if (GridFilters.longList(opts.size)) {
                    val key = GridFilters.genreKey(opts, genre)
                    ChoiceSheet(
                        title = stringResource(R.string.cine_search_genre),
                        items = listOf(ChoiceItem(stringResource(R.string.discover_all_genres))) +
                            opts.map { ChoiceItem(it.first, countLine(it.second)) },
                        checked = opts.indexOfFirst { it.first == key } + 1,
                        onPick = { i -> applyGenre(if (i <= 0) null else opts.getOrNull(i - 1)?.first) },
                        onDismiss = { open = null },
                    )
                }
            }
        }
        OPEN_DECADE -> {
            val options = decades
            if (options != null) {
                val opts = GridFilters.decadeOptions(options, decade)
                if (GridFilters.longList(opts.size)) {
                    ChoiceSheet(
                        title = stringResource(R.string.r3g_decade),
                        items = listOf(ChoiceItem(stringResource(R.string.r3g_all_decades))) +
                            opts.map { ChoiceItem(stringResource(R.string.cine_search_decade, it.first), countLine(it.second)) },
                        checked = opts.indexOfFirst { it.first == decade } + 1,
                        onPick = { i -> applyDecade(if (i <= 0) null else opts.getOrNull(i - 1)?.first) },
                        onDismiss = { open = null },
                    )
                }
            }
        }
        OPEN_GROUP -> GroupSheet(app, vm, group, onPick = { g ->
            tick()
            vm.setGroup(g)
        }) { open = null }
    }
    }
}

/** "12 titles" under a genre or a decade in the sheet. */
@Composable
private fun countLine(n: Int): String? = if (n > 0) pluralStringResource(R.plurals.channels_title_count, n, n) else null

private fun labelOf(label: GridSort.Label): Int = when (label) {
    GridSort.Label.DATE_ADDED -> R.string.r1_lib_sort_added
    GridSort.Label.CATALOG_ORDER -> R.string.r2g_sort_catalog
    GridSort.Label.PROVIDER_ORDER -> R.string.sort_default
    GridSort.Label.RECENTLY_ADDED -> R.string.sort_newest
    GridSort.Label.NEWEST_RELEASE -> R.string.r3g_sort_newest_release
    GridSort.Label.TOP_RATED -> R.string.sort_top
    GridSort.Label.IMDB_RATING -> R.string.r1_lib_sort_imdb
    GridSort.Label.RATING -> R.string.r1_lib_sort_rating
    GridSort.Label.AZ -> R.string.sort_az
}

// ── The category sheet ──

/**
 * THE category sheet's rows, the Channels page's and the TV guide's alike (one feature, one sheet,
 * one name format, round 3 critics: two sheet looks and three name formats): [groups] for the kit's
 * GroupedChoiceSheet and [keys], what each row stands for in the same order.
 */
internal class CategoryChoices(val groups: List<ChoiceGroup>, val keys: List<String?>) {
    /** The row of [key] (-1: not in the sheet). */
    fun indexOf(key: String?): Int = keys.indexOf(key)
}

/**
 * The category sheet laid out as the Live TV page it mirrors (BrowseFragment.sectionsOf): the
 * [lead] rows first (the page's All; the guide's Favourites and All channels) as one group without a
 * subheader, then the pinned categories under "Pinned", each in its own words ("Sports · UK":
 * categoryLabel, Pinned mixes prefixes), then one segmented group per provider prefix (UK, EN…) with
 * the prefix stripped ("Entertainment" under "UK"), the categories without one under "Other" (no
 * subheader when they are all there is). Every row ends in its count. The Stremio Library's internal
 * group (live Stremio TV favourites are kept there), blank names and empty categories are left out,
 * as Browse does (P38). Keys: the lead's own, then each category's full name (the filter key).
 */
internal fun categoryChoices(
    lead: List<Pair<String?, ChoiceItem>>,
    categories: List<GroupCount>,
    pinned: Set<String>,
    pinnedTitle: String,
    otherTitle: String,
): CategoryChoices {
    val gs = categories.filter { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP && it.name.isNotBlank() && it.count > 0 }
    val groups = ArrayList<ChoiceGroup>()
    val keys = ArrayList<String?>()
    fun add(header: String?, rows: List<Pair<String?, ChoiceItem>>) {
        if (rows.isEmpty()) return
        groups += ChoiceGroup(header, rows.map { it.second })
        rows.forEach { keys += it.first }
    }
    add(null, lead)
    val counts = gs.associate { it.name to it.count }
    val pins = gs.filter { it.name in pinned }
    add(pinnedTitle, pins.map { it.name to ChoiceItem(categoryLabel(it.name), trailing = it.count.toString()) })
    val prefixed = groupByPrefix(gs.map { it.name }.filter { it !in pinned })
    fun rowsOf(items: List<Pair<String, String>>) = items.map { (full, shown) -> full to ChoiceItem(shown, trailing = (counts[full] ?: 0).toString()) }
    prefixed.forEach { (prefix, items) -> if (prefix != null) add(prefix, rowsOf(items)) }
    val loose = prefixed.filter { it.first == null }.flatMap { it.second }
    if (loose.isNotEmpty()) {
        val titled = prefixed.any { it.first != null } || pins.isNotEmpty()
        add(if (titled) otherTitle else null, rowsOf(loose))
    }
    return CategoryChoices(groups, keys)
}

/**
 * The category picker of a long live list (and the picker): the kit's GroupedChoiceSheet over
 * [categoryChoices] (All first, with the kind's glyph and everything's count). A tap picks and
 * closes; the checked row carries the tick and starts in view.
 */
@Composable
private fun GroupSheet(app: LumoraApp, vm: ChannelsViewModel, group: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val read by produceState<Pair<List<GroupCount>, Int>?>(null) {
        value = try {
            val hide = app.settings.hideAdult
            val gs = app.repository.observeGroups(vm.playlistId, vm.kind, hide).first()
            // All counts everything of the kind, hidden categories too (the Live page's All row).
            val total = app.repository.observeAllGroups(vm.playlistId, vm.kind, hide).first().sumOf { it.count }
            gs to total
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "categories not read", e)
            emptyList<GroupCount>() to 0
        }
    }
    val (gs, total) = read ?: return
    val allLabel = stringResource(
        when (vm.kind) {
            Kind.MOVIE -> R.string.all_movies
            Kind.SERIES -> R.string.all_series
            else -> R.string.all_channels
        }
    )
    val choices = remember(gs, total, allLabel) {
        categoryChoices(
            lead = listOf(null to ChoiceItem(allLabel, icon = kindSymbol(vm.kind), trailing = total.toString())),
            categories = gs,
            pinned = app.categoryPrefs.pinned(vm.playlistId, vm.kind).toSet(),
            pinnedTitle = ctx.getString(R.string.categories_pinned),
            otherTitle = ctx.getString(R.string.live_group_other),
        )
    }
    GroupedChoiceSheet(
        title = stringResource(R.string.all_categories),
        groups = choices.groups,
        checked = choices.indexOf(group),
        onPick = { i -> if (i in choices.keys.indices) onPick(choices.keys[i]) },
        onDismiss = onDismiss,
    )
}

/** The kind's glyph for the All row (the Live page's All row has the same). */
private fun kindSymbol(kind: String): ImageVector = when (kind) {
    Kind.MOVIE -> LumoraIcons.movie
    Kind.SERIES -> LumoraIcons.series
    else -> LumoraIcons.live
}

// ── The filter row ──

/**
 * [Genre ▾] [Decade ▾] [Unwatched] on the page inset, under the bar ([row]: GridFilters' answer for
 * the options, the picks and the search). While the options are read the row keeps its room with
 * nothing in it; the chips then come in together, with one fade. A genre or decade in use fills
 * its chip; its menu's first row ("All genres") clears it.
 */
@Composable
private fun FilterRow(
    row: GridFilters.Row,
    genre: String?,
    decade: Int?,
    genres: List<Pair<String, Int>>?,
    decades: List<Pair<Int, Int>>?,
    hideWatched: Boolean,
    open: String?,
    onOpen: (String?) -> Unit,
    onGenre: (String?) -> Unit,
    onDecade: (Int?) -> Unit,
    onUnwatched: () -> Unit,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    val fade = remember { Animatable(if (row.reserved) 0f else 1f) }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(row.reserved) {
        if (row.reserved) fade.snapTo(0f) else if (fade.value < 1f) fade.animateTo(1f, effects)
    }
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = inset)
            .padding(bottom = 6.dp)
            .graphicsLayer { alpha = fade.value },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.reserved) {
            // The room of one chip, nothing in it (no touch, nothing read out).
            LumoraFilterChip(
                selected = false,
                onClick = {},
                label = stringResource(R.string.r3g_unwatched),
                enabled = false,
                modifier = Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { },
            )
            return@Row
        }
        if (row.genre) {
            val opts = GridFilters.genreOptions(genres.orEmpty(), genre)
            val key = GridFilters.genreKey(opts, genre)
            Box {
                LumoraFilterChip(
                    selected = genre != null,
                    onClick = { if (genres != null) onOpen(OPEN_GENRE) },
                    label = key ?: stringResource(R.string.cine_search_genre),
                    dropDown = true,
                )
                FilterMenu(open == OPEN_GENRE && genres != null && !GridFilters.longList(opts.size), { onOpen(null) }) {
                    MenuRow(stringResource(R.string.discover_all_genres), key == null) {
                        onOpen(null)
                        onGenre(null)
                    }
                    for ((g, n) in opts) {
                        MenuRow(g, g == key, n) {
                            onOpen(null)
                            onGenre(g)
                        }
                    }
                }
            }
        }
        if (row.decade) {
            val opts = GridFilters.decadeOptions(decades.orEmpty(), decade)
            Box {
                LumoraFilterChip(
                    selected = decade != null,
                    onClick = { if (decades != null) onOpen(OPEN_DECADE) },
                    label = decade?.let { stringResource(R.string.cine_search_decade, it) } ?: stringResource(R.string.r3g_decade),
                    dropDown = true,
                )
                FilterMenu(open == OPEN_DECADE && decades != null && !GridFilters.longList(opts.size), { onOpen(null) }) {
                    MenuRow(stringResource(R.string.r3g_all_decades), decade == null) {
                        onOpen(null)
                        onDecade(null)
                    }
                    for ((d, n) in opts) {
                        MenuRow(stringResource(R.string.cine_search_decade, d), d == decade, n) {
                            onOpen(null)
                            onDecade(d)
                        }
                    }
                }
            }
        }
        if (row.unwatched) {
            LumoraFilterChip(
                selected = hideWatched,
                onClick = onUnwatched,
                label = stringResource(R.string.r3g_unwatched),
            )
        }
    }
}

/** A menu at its button or chip: an M3 dropdown (what it hangs from never scrolls under it). */
@Composable
private fun FilterMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // The same M3E menu group as the long-press menus (StillMenu): one look for every menu of the page.
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below),
    ) {
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(0, 1),
            // The kit's one menu surface, the long-press menus' own (LumoraPageMenuDefaults: the
            // field's tone on the title's light, else LumoraMenuDefaults' surface with the page's tonal
            // lift): never a second, neutral menu colour (round 1 critics).
            containerColor = LumoraPageMenuDefaults.containerColor(),
            shadowElevation = LumoraMenuDefaults.Shadow,
        ) { content() }
    }
}

/** A row of a menu: the one in use has the tick; [count] (how many titles) at its end. */
@Composable
private fun MenuRow(label: String, checked: Boolean, count: Int? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        leadingIcon = {
            if (checked) Icon(LumoraIcons.check, contentDescription = null, tint = cs.primary) else Spacer(Modifier.size(24.dp))
        },
        trailingIcon = if (count != null && count > 0) {
            { Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant) }
        } else {
            null
        },
    )
}

// ── Films and series: the grid ──

@Composable
private fun PosterGrid(
    activity: ChannelsActivity,
    vm: ChannelsViewModel,
    tiles: LazyPagingItems<ChannelsViewModel.Tile>,
    grid: LazyGridState,
    spec: LumoraPosterGridSpec,
    pickMode: Boolean,
    onOpen: (ChannelsViewModel.Tile) -> Unit,
    onLong: (ChannelsViewModel.Tile, Rect?) -> Unit,
    menuOpen: (String) -> Boolean,
) {
    val app = activity.app
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val book = remember { TileBook(scope, app) }
    // Facts that arrive (warmed for the tiles, a refresh, a meta read on a title's page) and progress
    // saved anywhere (the player, a title's page): the tiles on screen follow. Again on every start:
    // what changed while the page was away is caught on the way back.
    LaunchedEffect(book) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                book.factsChanged(null)
                app.facts.changes.collect { book.factsChanged(it) }
            }
            launch { app.repository.observeProgressChanges().collect { book.recheck() } }
        }
    }
    // A tick changed here or on a title's page before Back: the tiles that show it follow.
    val ticks by app.watchedStores.version.collectAsStateWithLifecycle()
    // My List's shows (P3): a show with a new episode out says so. Never on the way to the first
    // posters: the feed's stored copy first, then a refresh if it is older than its 6 h.
    var feed by remember { mutableStateOf<EpisodeFeed?>(null) }
    LaunchedEffect(Unit) {
        if (!vm.myList || Kind.SERIES !in vm.kinds || !vm.isStremio()) return@LaunchedEffect
        val f = EpisodeFeeds.of(app, vm.playlistId)
        feed = f
        try {
            // On the app's scope: leaving the page doesn't throw away an answer half in.
            app.appScope.async { f.refresh() }.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "episode feed refresh failed", e)
        }
    }
    // My List's mark only where it tells you something (a category, a See all): on My List itself
    // every poster is in it, and nine accent discs said so nine times over the art (round 1 critics).
    val markFavorite = !vm.favoritesOnly
    val noFeed = remember { MutableStateFlow<FeedState?>(null) }
    val feedState by (feed?.state ?: noFeed).collectAsStateWithLifecycle()
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    // The grid at the width it really has (inside the safe-drawing sides: a camera cut-out or a side
    // nav bar in landscape make it narrower than the page's spec): the spec's columns, each picture
    // 2:3 of its real cell and decoded at it (the spec's own height cropped the posters there).
    FittedPosterGridBox(spec, Modifier.fillMaxSize()) { fitted ->
        // Resting glows hold while the grid is flung (lumoraGlow reads it in draw: W5 rule 6).
        CompositionLocalProvider(LocalListScrolling provides rememberListScrolling(grid)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(fitted.columns),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = fitted.inset, end = fitted.inset, top = 8.dp, bottom = bottom + 16.dp),
                horizontalArrangement = fitted.horizontalArrangement,
                verticalArrangement = Arrangement.spacedBy(RowGap),
            ) {
                items(
                    count = tiles.itemCount,
                    key = tiles.itemKey { it.key },
                    contentType = tiles.itemContentType { "poster" },
                ) { i ->
                    val t = tiles[i]
                    if (t == null) {
                        LumoraTileSlot(Modifier.fillMaxWidth(), pictureHeight = fitted.posterHeight)
                    } else {
                        val ch = t.row.channel
                        @Suppress("UNUSED_VARIABLE") val v = ticks
                        @Suppress("UNUSED_VARIABLE") val f = feedState
                        val seen = ch.kind != Kind.LIVE && app.watchedFor(ch.playlistId).isWatched(ch.url)
                        val newEpisode = ch.kind == Kind.SERIES && (feed?.newCount(ch.url) ?: 0) > 0
                        PosterItem(
                            t, book, seen, newEpisode, pickMode, onOpen, onLong, menuOpen(t.key), fitted.posterHeight, fitted.tileWidth,
                            markFavorite = markFavorite,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A title's poster: its name and facts line under it; a long-press reports where it was. An IPTV
 * "All" tile that stands for several versions says how many (top-start, where a status would be).
 */
@Composable
private fun PosterItem(
    t: ChannelsViewModel.Tile,
    book: TileBook,
    seen: Boolean,
    newEpisode: Boolean,
    pickMode: Boolean,
    onOpen: (ChannelsViewModel.Tile) -> Unit,
    onLong: (ChannelsViewModel.Tile, Rect?) -> Unit,
    menuOpen: Boolean,
    /** The grid's one picture height (its fitted spec's posterHeight): the grid hands its columns a pixel more or less, so a 2:3 of each column's own width left the last column's posters shorter (round 3). */
    pictureHeight: Dp,
    /** The grid's tile width (its fitted spec's tileWidth): what the poster is decoded at (about 112dp on the cover screen, not the kit's 160dp default). */
    decodeWidth: Dp,
    /** Whether a title in My List carries the kit's mark (false on My List itself: they all are). */
    markFavorite: Boolean,
) {
    val ch = t.row.channel
    val bounds = rememberTileBounds()
    DisposableEffect(t.key, t.row) {
        book.attach(t.row)
        onDispose { book.detach(ch.url) }
    }
    Box(Modifier.fillMaxWidth().tileBounds(bounds)) {
        LumoraPosterTile(
            name = remember(ch.name) { Titles.clean(ch.name) },
            poster = ch.logo,
            onClick = { onOpen(t) },
            onLongClick = if (pickMode) null else ({ onLong(t, bounds.bounds()) }),
            modifier = Modifier.fillMaxWidth(),
            // The title its long-press menu is for: lit (its glow) while the menu is open.
            selected = menuOpen,
            pictureHeight = pictureHeight,
            decodeWidth = decodeWidth,
            glowKey = remember(ch.url) { PaletteStore.keyFor(ch.url) },
            // A Stremio title's backdrop (what the glow's palette may find in Coil's cache); IPTV has none.
            backdrop = remember(ch.url) { if (ch.url.startsWith("stremio:")) TitleArt.backdrop(ch.url) else null },
            rating = ch.rating,
            favorite = markFavorite && t.row.isFavorite,
            ticked = seen,
            newEpisode = newEpisode,
            progress = book.progressOf(ch.url),
            showName = true,
            line = book.lineOf(ch),
            reserveLine = true,
            // Lumora light at rest, as the channel rows' favourite plates: a soft halo in the title's
            // colour when its palette is known (PaletteStore.cached; never asked for on bind), else the
            // page's. Static: it draws once, no frames.
            glowRest = POSTER_GLOW,
        )
        if (t.versions > 1 && !newEpisode) VersionsPill(t.versions, Modifier.align(Alignment.TopStart).padding(6.dp))
    }
}

/** "⧉ 3": how many versions a grouped tile stands for (P33), white on black 60%, read as "3 versions". */
@Composable
private fun VersionsPill(count: Int, modifier: Modifier) {
    val description = pluralStringResource(R.plurals.r2s_versions, count, count)
    Row(
        modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.8f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.FilterNone, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
    }
}

// ── Live channels: the list ──

@Composable
private fun LiveList(
    activity: ChannelsActivity,
    vm: ChannelsViewModel,
    tiles: LazyPagingItems<ChannelsViewModel.Tile>,
    list: LazyListState,
    pickMode: Boolean,
    onOpen: (ChannelsViewModel.Tile) -> Unit,
    onLong: (ChannelsViewModel.Tile, Rect?) -> Unit,
    menuOpen: (String) -> Boolean,
    /** The field-tinted rows (Living art on), else null: the scheme's containers. */
    tints: LumoraFieldTints?,
) {
    val app = activity.app
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The bar's title starts 16dp in, as Live TV's rows and subheaders do: the rows line up with it.
    val inset = LIVE_INSET
    // What's on now (the guide), looked up for the rows on screen in one query a frame; a minute's
    // tick moves "min left" on (only while the page is started; not in the picker).
    var nowTick by remember { mutableIntStateOf(0) }
    val nowPlaying = remember { NowPlaying(scope, app.epg, { vm.playlistId }) { nowTick++ } }
    if (!pickMode) {
        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
                    nowTick++
                }
            }
        }
    }
    val group by vm.group.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    // Unfolded, the rows stop growing at LIVE_MAX_WIDTH, centred (a 1000dp row stretched its progress
    // bar to ~700dp and left the time left and the heart far from the name).
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxHeight().widthIn(max = LIVE_MAX_WIDTH).fillMaxWidth(),
            contentPadding = PaddingValues(start = inset, end = inset, top = 8.dp, bottom = bottom + 16.dp),
        ) {
            // The count is read HERE, with the keys: read in the composable it went stale when the
            // pages shrank (a search typed) before the list recomposed, and itemKey asked the new,
            // shorter pages for a row past their end (IndexOutOfBoundsException).
            val n = tiles.itemCount
            items(
                count = n,
                key = tiles.itemKey { it.key },
                contentType = tiles.itemContentType { "channel" },
            ) { i ->
                val t = tiles[i]
                if (t == null) {
                    Spacer(Modifier.height(ROW_SLOT))
                } else {
                    @Suppress("UNUSED_VARIABLE") val tickNow = nowTick
                    val now = if (pickMode) null else nowPlaying.get(t.row.channel.tvgId)
                    ChannelItem(
                        activity, t, i, n, now, showGroup = group == null, pickMode = pickMode, picked = picked == t.key,
                        onOpen = {
                            if (pickMode) picked = t.key
                            onOpen(t)
                        },
                        onLong = onLong,
                        menuOpen = !pickMode && menuOpen(t.key),
                        tints = tints,
                    )
                }
            }
        }
    }
}

/**
 * A live channel: its logo plate, its name, what's on now with the time left and how far through
 * (else its rating and, on "all", its category), and the favourite toggle; in the picker no toggle
 * (a tap picks) and the picked row's tick.
 */
@Composable
private fun ChannelItem(
    activity: ChannelsActivity,
    t: ChannelsViewModel.Tile,
    index: Int,
    count: Int,
    now: com.fahadali.lumora.data.db.ProgrammeEntity?,
    showGroup: Boolean,
    pickMode: Boolean,
    picked: Boolean,
    onOpen: () -> Unit,
    onLong: (ChannelsViewModel.Tile, Rect?) -> Unit,
    menuOpen: Boolean,
    tints: LumoraFieldTints?,
) {
    val ch = t.row.channel
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val bounds = rememberTileBounds()
    val at = System.currentTimeMillis()
    // What's on and the time left are two pieces: a long title is cut on its own, the time left
    // always shows (one string cut as "Escape to the Country · ..." left a dangling separator).
    val left = now?.let { stringResource(R.string.minutes_left, ((it.endMs - at) / 60_000).coerceAtLeast(1).toInt()) }
    val summary = if (now != null) {
        stringResource(R.string.live_now_on_title, now.title)
    } else {
        // On "all" the rows mix every prefix's categories: "Sports · UK" (categoryLabel), never the raw "UK | Sports".
        listOfNotNull(ratingLabel(ch.rating), ch.groupTitle.takeIf { showGroup && it.isNotBlank() }?.let { categoryLabel(it) }).joinToString("  ·  ")
    }
    val progress = now?.takeIf { it.endMs > it.startMs }?.let { ((at - it.startMs).toFloat() / (it.endMs - it.startMs)).coerceIn(0f, 1f) }
    val fav = t.row.isFavorite
    val trailing: (@Composable () -> Unit)? = when {
        !pickMode -> {
            {
                IconToggleButton(
                    checked = fav,
                    onCheckedChange = { on ->
                        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                        // In or out at once, with Undo (the snackbar), on the app's scope.
                        ItemActions.toggleMyList(activity, ch, was = fav)
                    },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = cs.primary),
                ) {
                    Icon(
                        if (fav) LumoraIcons.favouriteFilled else LumoraIcons.favourite,
                        contentDescription = stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite),
                    )
                }
            }
        }
        picked -> {
            { Icon(LumoraIcons.check, contentDescription = stringResource(R.string.channels_picked)) }
        }
        else -> null
    }
    LumoraSegmentedItem(
        index = index,
        count = count,
        modifier = Modifier.tileBounds(bounds),
        onClick = onOpen,
        onLongClick = if (pickMode) null else ({
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onLong(t, bounds.bounds())
        }),
        selected = if (pickMode) picked else null,
        // The row its long-press menu is for: one tone up while the menu is open (the menu opens
        // under it and may cover the next row, never this one). On the field: Live TV's cards.
        colors = LumoraListDefaults.colors(
            when {
                tints != null -> if (menuOpen) tints.raised else tints.card
                menuOpen -> cs.surfaceContainerHighest
                else -> Color.Unspecified
            },
        ),
        // Lumora light: every plate is lit at the same rest share (CHANNEL_REST, as Home's and
        // Library's channel cards and Live TV's rows) in its own channel's colour (read from the logo
        // already in Coil's cache, never fetched), full while its menu is open. The same on every
        // row, favourite or not (round 5: a lit favourite among plain ones read as random; plain
        // everywhere read as a cheaper kit next to the glowing posters, round 1 critics).
        leading = {
            val glowKey = remember(ch.url) { PaletteStore.keyFor(ch.url) }
            LumoraLogoPlate(
                ch.logo, ch.name, PlateSize,
                modifier = Modifier.lumoraGlow(
                    LumoraTileDefaults.PlateShape,
                    key = glowKey,
                    poster = ch.logo?.takeIf { it.isNotBlank() },
                    rest = if (menuOpen) 1f else LumoraGlowDefaults.CHANNEL_REST,
                    halo = LumoraGlowDefaults.HaloSmall,
                    rim = false,
                ),
            )
        },
        trailing = trailing,
    ) {
        Column {
            Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ink = if (picked) cs.onSecondaryContainer else cs.onSurfaceVariant
            // What's on gets the row's whole width; the time left sits at the end of the progress
            // line under it, so it lines up row after row and never takes the title's room.
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null || left != null) {
                // The time left's slot is as wide as a three-digit "888 min left" (end-aligned), so
                // every row's bar ends on the same column whether 1 or 66 minutes are left (round 1:
                // the bars' lengths followed the label's).
                val leftStyle = MaterialTheme.typography.labelMedium
                val measurer = rememberTextMeasurer()
                val sample = stringResource(R.string.minutes_left, 888)
                val density = LocalDensity.current
                val leftSlot = remember(sample, leftStyle, density) {
                    with(density) { measurer.measure(sample, leftStyle, maxLines = 1, softWrap = false).size.width.toDp() }
                }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (progress != null) {
                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.weight(1f).height(4.dp),
                            color = cs.primary,
                            // On a field-tinted card: the guide's track (ink at 16%, the card's own
                            // hue under it), not the scheme's grey container.
                            trackColor = if (tints != null) cs.onSurface.copy(alpha = 0.16f) else cs.surfaceContainerHighest,
                            // The one live-progress look (as the programme sheet and the guide):
                            // flat, round, no gap, no stop dot.
                            amplitude = { 0f },
                            gapSize = 0.dp,
                            stopSize = 0.dp,
                            wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                            waveSpeed = 0.dp,
                        )
                    }
                    if (left != null) {
                        Text(
                            left,
                            style = leftStyle,
                            color = ink,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = if (progress != null) TextAlign.End else TextAlign.Start,
                            modifier = Modifier
                                .padding(start = if (progress != null) 10.dp else 0.dp)
                                .then(if (progress != null) Modifier.widthIn(min = leftSlot) else Modifier),
                        )
                    }
                }
            }
        }
    }
}

private const val MINUTE_MS = 60_000L

/** A favourite channel's plate: this share of the small halo at rest. */

/** A poster of the grid (category, My List, search): this share of the halo at rest. */
private const val POSTER_GLOW = 0.35f

/** A row still on its way (the list's own placeholder height). */
private val ROW_SLOT = 72.dp

/**
 * The live list's (and then the bar's) widest, centred: Edit categories' column (LIST_MAX). 840dp ran
 * nearly the whole unfolded window: progress bars ~1300px long, the heart and "min left" far from the
 * name, and wider than the Edit categories column next to it (round 3 critics).
 */
private val LIVE_MAX_WIDTH = 640.dp

/** The bar's start line (its back button's glyph: 4dp + a 48dp button's 12dp), which the poster grid keeps. */
private const val BAR_START_DP = 16

/** The live rows' side inset: the bar's title start (and Live TV's PAGE_INSET). */
private val LIVE_INSET = 16.dp

// ── Empty ──

/**
 * The empty list's words and its one way out, as the old page said them: a filter that found
 * nothing ("No Comedy titles from the 1990s here", Clear filters), everything here watched (Show
 * watched), a search that found nothing, an empty My List (how to add, and a way to something to
 * add), an empty grid, an empty live list (favourites: how to add one).
 */
@Composable
private fun EmptyContent(
    activity: ChannelsActivity,
    vm: ChannelsViewModel,
    setup: ChannelsSetup,
    pageTitle: String,
    query: String,
    filtering: Boolean,
) {
    val scope = rememberCoroutineScope()
    val hid = filtering && vm.hiddenCount > 0
    val genre by vm.genre.collectAsStateWithLifecycle()
    val decade by vm.decade.collectAsStateWithLifecycle()
    // The filter row's own empty state (the search doesn't use the filters).
    val filtered = if (vm.canFilter && query.isEmpty()) GridFilters.emptyText(genre, decade, hid) else null
    val posterGrid = vm.posterGrid
    when {
        filtered != null -> LumoraEmptyState(
            icon = LumoraIcons.search,
            title = filterEmptyTitle(filtered),
            body = stringResource(if (filtered.unwatched) R.string.r3g_filter_none_hint_unwatched else R.string.r3g_filter_none_hint),
            action = stringResource(R.string.cine_search_clear_filters) to { vm.clearFilters(filtered.unwatched) },
        )
        hid -> LumoraEmptyState(
            icon = LumoraIcons.check,
            title = stringResource(R.string.r2g_no_unwatched_in, pageTitle),
            body = stringResource(R.string.r1_lib_all_watched_hint),
            action = stringResource(R.string.r1_lib_show_watched) to { vm.setHideWatched(false) },
        )
        vm.myList && query.isNotEmpty() -> LumoraEmptyState(
            icon = LumoraIcons.search,
            title = stringResource(R.string.r1_lib_my_list_no_match, query),
        )
        vm.myList -> {
            val series = browseKind(vm) == Kind.SERIES
            LumoraEmptyState(
                icon = LumoraIcons.inMyList,
                title = stringResource(R.string.r1_lib_my_list_empty),
                body = stringResource(R.string.r1_lib_my_list_empty_hint),
                action = stringResource(if (series) R.string.r1_lib_browse_series else R.string.r1_lib_browse_movies) to {
                    scope.launch { browse(activity, vm) }
                    Unit
                },
            )
        }
        posterGrid && query.isNotEmpty() -> LumoraEmptyState(
            icon = LumoraIcons.search,
            title = stringResource(R.string.r2g_no_match, query),
        )
        // A category (or a whole catalog) of films / series with nothing in it: what may bring titles
        // in and the playlist's refresh, as the empty live list (and Live TV's own empty page) offer.
        posterGrid -> {
            val group by vm.group.collectAsStateWithLifecycle()
            LumoraEmptyState(
                icon = if (vm.kind == Kind.SERIES) LumoraIcons.series else LumoraIcons.movie,
                title = stringResource(R.string.r2g_empty_grid, pageTitle),
                body = stringResource(if (group != null) R.string.live_empty_category_hint else R.string.live_empty_hint),
                action = stringResource(R.string.refresh) to { refreshPlaylist(activity, vm) },
            )
        }
        // A live search that found nothing says what was looked for (P38).
        query.isNotEmpty() -> LumoraEmptyState(
            icon = LumoraIcons.search,
            title = stringResource(R.string.r3g_no_channels_match, query),
        )
        // Live favourites: the heart next to a channel adds it, and the way to the channels to add
        // (the kit's empty state has its one action: round 1 critics, a dead end without it).
        vm.favoritesOnly && !setup.pickMode -> LumoraEmptyState(
            icon = LumoraIcons.favourite,
            title = stringResource(R.string.channels_no_favorites),
            body = stringResource(R.string.channels_no_favorites_hint),
            action = stringResource(R.string.r2l_browse_channels) to { browseChannels(activity, vm) },
        )
        // A category (or the whole list) with nothing in it: say so and offer the refresh, as Live TV's
        // own empty page does (the same refresh: replace, no network needed for a playlist on the device).
        else -> {
            val group by vm.group.collectAsStateWithLifecycle()
            val radio = (group ?: pageTitle).contains("radio", ignoreCase = true)
            LumoraEmptyState(
                icon = if (radio) Icons.Rounded.Radio else LumoraIcons.live,
                title = stringResource(R.string.no_channels),
                body = stringResource(if (group != null) R.string.live_empty_category_hint else R.string.live_empty_hint),
                action = stringResource(R.string.refresh) to { refreshPlaylist(activity, vm) },
            )
        }
    }
}

/** The empty Favourites' way out: the playlist's All channels list (each row's heart adds one). */
private fun browseChannels(activity: ChannelsActivity, vm: ChannelsViewModel) {
    if (activity.isFinishing || activity.isDestroyed) return
    activity.startActivity(ChannelsActivity.intent(activity, vm.playlistId, Kind.LIVE, activity.getString(R.string.all_channels)))
}

/** The empty page's way out: the playlist's refresh (replace; no network needed for one on the device). */
private fun refreshPlaylist(activity: ChannelsActivity, vm: ChannelsViewModel) {
    val ctx = activity.applicationContext
    activity.lifecycleScope.launch {
        val p = activity.app.repository.getPlaylist(vm.playlistId) ?: return@launch
        RefreshScheduler.refreshNow(ctx, p.id, replace = true, requiresNetwork = !RefreshScheduler.isLocal(p.source))
    }
}

/** "No Comedy titles from the 1990s here", "No unwatched titles from the 1980s here"... */
@Composable
private fun filterEmptyTitle(e: GridFilters.EmptyText): String {
    val decade = e.decade?.let { stringResource(R.string.cine_search_decade, it) }
    return when (e.shape) {
        GridFilters.Empty.GENRE_AND_DECADE ->
            stringResource(if (e.unwatched) R.string.r3g_filter_none_both_unwatched else R.string.r3g_filter_none_both, e.genre.orEmpty(), decade.orEmpty())
        GridFilters.Empty.GENRE ->
            stringResource(if (e.unwatched) R.string.r3g_filter_none_genre_unwatched else R.string.r3g_filter_none_genre, e.genre.orEmpty())
        GridFilters.Empty.DECADE ->
            stringResource(if (e.unwatched) R.string.r3g_filter_none_decade_unwatched else R.string.r3g_filter_none_decade, decade.orEmpty())
    }
}

/** The kind the empty My List's button browses: the page's own (a mixed list: films). */
private fun browseKind(vm: ChannelsViewModel): String =
    if (vm.kind == Kind.SERIES || (Kind.MOVIE !in vm.kinds && Kind.SERIES in vm.kinds)) Kind.SERIES else Kind.MOVIE

/** Something to add: Discover on a Stremio profile, the whole catalog on IPTV. */
private suspend fun browse(activity: ChannelsActivity, vm: ChannelsViewModel) {
    val k = browseKind(vm)
    val stremio = activity.app.repository.getPlaylist(vm.playlistId)?.isStremio == true
    if (activity.isFinishing || activity.isDestroyed) return
    activity.startActivity(
        if (stremio) DiscoverActivity.intent(activity, vm.playlistId, k)
        else ChannelsActivity.intent(activity, vm.playlistId, k, activity.getString(if (k == Kind.SERIES) R.string.all_series else R.string.all_movies)),
    )
}

// ── Loading ──

/** Rows of still tiles in the grid's shape. */
private const val LOADING_ROWS = 6

/**
 * Posters on their way: still tiles where the posters will be (on the page colour, so an older
 * answer under them never shows through, and taking the touches meanwhile) and the M3E loading
 * indicator over them.
 */
@Composable
private fun LoadingTiles(spec: LumoraPosterGridSpec, fill: Color) {
    val label = stringResource(R.string.channels_loading)
    Box(
        Modifier
            .fillMaxSize()
            .background(fill)
            .pointerInput(Unit) { }
            .semantics { contentDescription = label },
    ) {
        // Fitted to its real width, as the grid it stands in for (PosterGrid).
        FittedPosterGridBox(spec, Modifier.fillMaxSize()) { fitted ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(fitted.columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = fitted.inset, end = fitted.inset, top = 8.dp),
                horizontalArrangement = fitted.horizontalArrangement,
                verticalArrangement = Arrangement.spacedBy(RowGap),
                userScrollEnabled = false,
            ) {
                items(fitted.columns * LOADING_ROWS, contentType = { "slot" }) { LumoraTileSlot(Modifier.fillMaxWidth(), pictureHeight = fitted.posterHeight) }
            }
        }
        LumoraLoading(Modifier.align(Alignment.Center))
    }
}

/** A live list on its way: the M3E loading indicator in the middle of the page. */
@Composable
private fun LoadingLive(fill: Color) {
    val label = stringResource(R.string.channels_loading)
    Box(
        Modifier
            .fillMaxSize()
            .background(fill)
            .pointerInput(Unit) { }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { LumoraLoading() }
}

/** Where a message sits in the list's room: centred across, a little above the middle. */
private val MESSAGE_ALIGNMENT = BiasAlignment(0f, -0.3f)

/** A message in the middle of the list's room (scrolls when the room is short), on the page colour. */
@Composable
private fun Message(fill: Color, content: @Composable () -> Unit) {
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(fill)
            .pointerInput(Unit) { },
    ) {
        val room = maxHeight
        Box(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = bottom),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(maxOf(room - bottom, 0.dp))
                    .padding(vertical = 24.dp),
                // A little above the middle: under the tall bar (and the filter row) the true middle
                // read as low on the page, with a wide gap under the header.
                contentAlignment = MESSAGE_ALIGNMENT,
            ) { content() }
        }
    }
}

// ── Back to top ──

/** The list this many screens down (and going back up): the button comes in. */
private const val FAR_SCREENS = 1.5f

/** Still this long: the button goes. */
private const val IDLE_HIDE_MS = 2_000L

/** Where a list is: its first item, how far into it, and whether that is far down. */
private data class Spot(val index: Int, val offset: Int, val far: Boolean)

@Composable
private fun FollowBackToTop(grid: LazyGridState, columns: Int, onShow: (Boolean) -> Unit) {
    val spot = remember(grid, columns) {
        {
            val info = grid.layoutInfo
            val i = grid.firstVisibleItemIndex
            val o = grid.firstVisibleItemScrollOffset
            val row = (info.visibleItemsInfo.firstOrNull()?.size?.height ?: 0) + info.mainAxisItemSpacing
            Spot(i, o, (i / columns.coerceAtLeast(1)).toLong() * row + o > info.viewportSize.height * FAR_SCREENS)
        }
    }
    val moving = remember(grid) { { grid.isScrollInProgress } }
    FollowBackToTop(spot, moving, onShow)
}

@Composable
private fun FollowBackToTop(list: LazyListState, onShow: (Boolean) -> Unit) {
    val spot = remember(list) {
        {
            val info = list.layoutInfo
            val i = list.firstVisibleItemIndex
            val o = list.firstVisibleItemScrollOffset
            val row = (info.visibleItemsInfo.firstOrNull()?.size ?: 0) + info.mainAxisItemSpacing
            Spot(i, o, i.toLong() * row + o > info.viewportSize.height * FAR_SCREENS)
        }
    }
    val moving = remember(list) { { list.isScrollInProgress } }
    FollowBackToTop(spot, moving, onShow)
}

/**
 * Whether the back-to-top button should show: far down a long list and scrolling back up; not on
 * the way down, near the top, or after a pause. Followed only while the list moves (no work at rest).
 */
@Composable
private fun FollowBackToTop(spot: () -> Spot, moving: () -> Boolean, onShow: (Boolean) -> Unit) {
    val show by rememberUpdatedState(onShow)
    var shown by remember { mutableStateOf(false) }
    val set: (Boolean) -> Unit = { want ->
        if (shown != want) {
            shown = want
            show(want)
        }
    }
    LaunchedEffect(spot) {
        var last: Spot? = null
        snapshotFlow { spot() }.collect { s ->
            val l = last
            last = s
            if (l == null) return@collect
            val down = s.index > l.index || (s.index == l.index && s.offset > l.offset)
            val up = s.index < l.index || (s.index == l.index && s.offset < l.offset)
            if (down || up) set(s.far && up)
        }
    }
    LaunchedEffect(moving) {
        snapshotFlow { moving() }.collectLatest { m ->
            if (!m && shown) {
                delay(IDLE_HIDE_MS)
                set(false)
            }
        }
    }
}

/** M3's small FAB at the page's bottom end, clear of the gesture bar, in the bars' tonal colour. */
@Composable
private fun BackToTopButton(visible: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp),
        enter = scaleIn(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
        exit = scaleOut(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        SmallFloatingActionButton(onClick = onClick, containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface) {
            Icon(LumoraIcons.toTop, contentDescription = stringResource(R.string.back_to_top))
        }
    }
}

// ── What the poster tiles know besides their row ──

/**
 * The poster tiles on screen and what they show besides their row: how far through each title is
 * (this profile's resume point; a show's newest episode watched) and its facts line ("2021 ·
 * Sci-Fi", [posterLine]). Tiles register while they are composed; what they need is asked for once
 * per frame for all of them (a fling composes hundreds: never a query per tile): the facts warmed
 * from the table ([com.fahadali.lumora.data.FactsStore.warm]), the progress looked up one batch at
 * a time, each for what is still on a tile when it starts (passing tiles are skipped, and asked
 * again if they come back). Main thread only.
 */
@Stable
private class TileBook(private val scope: CoroutineScope, private val app: LumoraApp) {

    private class OnTile(var row: ChannelRow, var count: Int)

    /** The urls on tiles now (two tiles of one url count twice). */
    private val onTiles = HashMap<String, OnTile>()

    /** The answers: a title part way through, 0..1 (snapshot state: its tile follows). */
    private val progress = mutableStateMapOf<String, Float>()

    /** Titles whose progress is known (with or without a bar) until something is watched again. */
    private val answered = HashSet<String>()

    /** Titles waiting for their lookup (the newest composition wins). */
    private val asking = LinkedHashMap<String, ChannelRow>()

    /** The titles of the lookup running now (a recomposition meanwhile doesn't ask them twice). */
    private val inFlight = HashSet<String>()

    /** Facts to read into memory, per profile (the next batch). */
    private val warming = HashMap<Long, MutableSet<String>>()

    private var batchPosted = false
    private var lookup: Job? = null

    /** Moves on when facts the tiles show arrive: their lines are read again. */
    var factsVersion by mutableIntStateOf(0)
        private set

    fun progressOf(url: String): Float? = progress[url]

    /** The line under [ch]'s poster: its facts' year and first genre, else the year in its name. */
    fun lineOf(ch: ChannelEntity): String? {
        @Suppress("UNUSED_VARIABLE") val v = factsVersion
        return posterLine(app.facts.peek(ch.playlistId, ch.url), ch.name)
    }

    fun attach(row: ChannelRow) {
        val url = row.channel.url
        val on = onTiles[url]
        if (on != null) {
            on.count++
            on.row = row
        } else {
            onTiles[url] = OnTile(row, 1)
        }
        if (url !in answered && url !in inFlight) asking[url] = row
        val pid = row.channel.playlistId
        if (app.facts.peek(pid, url) == null) warming.getOrPut(pid) { HashSet() } += url
        postBatch()
    }

    fun detach(url: String) {
        val on = onTiles[url] ?: return
        on.count--
        if (on.count <= 0) onTiles.remove(url)
    }

    /** Facts arrived for [urls] (null: any): the lines on tiles are read again if any is theirs. */
    fun factsChanged(urls: Set<String>?) {
        if (urls == null || urls.any { it in onTiles }) factsVersion++
    }

    /** Something was watched (here, on a title's page, in the player): the tiles on screen look again. */
    fun recheck() {
        answered.clear()
        for (k in progress.keys.toList()) if (k !in onTiles) progress.remove(k)
        for ((url, on) in onTiles) if (url !in inFlight) asking[url] = on.row
        postBatch()
    }

    /** The tiles composed in this frame, handed on together a frame later. */
    private fun postBatch() {
        if (batchPosted) return
        batchPosted = true
        scope.launch {
            delay(BATCH_MS)
            batchPosted = false
            if (warming.isNotEmpty()) {
                for ((pid, urls) in warming) app.facts.warm(pid, urls)
                warming.clear()
            }
            askProgress()
        }
    }

    private fun askProgress() {
        if (asking.isEmpty() || lookup?.isActive == true) return
        lookup = scope.launch {
            try {
                while (asking.isNotEmpty()) {
                    val batch = asking.values.filter { it.channel.url in onTiles }
                    asking.clear()
                    if (batch.isEmpty()) break
                    batch.mapTo(inFlight) { it.channel.url }
                    val found = try {
                        lookUp(batch)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Not remembered: these tiles ask again when they are composed again.
                        Log.w(TAG, "tile progress not read", e)
                        null
                    } finally {
                        inFlight.clear()
                    }
                    if (found == null) continue
                    for (r in batch) {
                        val url = r.channel.url
                        answered += url
                        val f = found[url]
                        if (f == null) progress.remove(url) else if (progress[url] != f) progress[url] = f
                    }
                }
            } finally {
                // Cancelled (the page closed) or done: nothing is left half asked.
                inFlight.clear()
            }
        }
    }

    /** A film's own resume point; a show's: the episode watched last (an Up next one, never played, has no bar). */
    private suspend fun lookUp(rows: List<ChannelRow>): Map<String, Float> {
        val repo = app.repository
        val out = HashMap<String, Float>()
        // Films: one query per profile (in chunks inside), their own resume points.
        rows.filter { it.channel.kind == Kind.MOVIE }.groupBy { it.channel.playlistId }.forEach { (pid, rs) ->
            for ((url, p) in repo.progressFor(pid, rs.map { it.channel.url }.distinct())) {
                GridFilters.progress(p.positionMs, p.durationMs)?.let { out[url] = it }
            }
        }
        for (r in rows.filter { it.channel.kind == Kind.SERIES }.distinctBy { it.channel.url }) {
            repo.resumeFor(r.channel)?.let { p -> GridFilters.progress(p.positionMs, p.durationMs)?.let { out[r.channel.url] = it } }
        }
        return out
    }

    private companion object {
        /** Two frames: the tiles of one frame (or a fling's step) go together. */
        const val BATCH_MS = 32L
    }
}

/**
 * The page's still breathing field (BrowseFragment's rule for Live TV): [p]'s field (null: the system
 * palette), its title's backdrop from Coil's cache when it is a Stremio title's palette (never
 * fetched), behind the whole page. The window's background goes while it is up (one full-screen
 * layer, not two). Still: no drift, no frames at rest.
 */
@Composable
private fun PageField(activity: ChannelsActivity, p: ArtPalette?) {
    val shownOnce = remember { booleanArrayOf(false) }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            BreathingField(ctx).apply {
                still = true
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { f ->
            val backdrop = p?.let { fieldBackdropKey(it) }?.let { TitleArt.backdrop(it) }
            // The first show snaps (the page's first frame), later palettes cross-fade.
            f.show(p, backdrop, null, animate = shownOnce[0])
            shownOnce[0] = true
        },
    )
    DisposableEffect(activity) {
        val window = activity.window
        val saved = window.decorView.background
        window.setBackgroundDrawable(null)
        onDispose { saved?.let { window.setBackgroundDrawable(it) } }
    }
}

/** The Stremio key of a palette's title (a film's or a show's), to find its backdrop; null otherwise. */
private fun fieldBackdropKey(p: ArtPalette): String? {
    if (p.source == ArtPalette.Source.MOOD || p.source == ArtPalette.Source.SYSTEM) return null
    val type = p.key.substringBefore(':', "")
    val id = p.key.substringAfter(':', "")
    if (id.isEmpty() || (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES)) return null
    return Stremio.key(type, id)
}
