@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.browse

import com.fahadali.lumora.ui.common.tapHeard
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.paging.map
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.DiscoverSource
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.rememberListScrolling
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.components.ChoiceSheet
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraGridDefaults
import com.fahadali.lumora.ui.search.LumoraDropChip
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraMenuDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraPosterGridSpec
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.rememberPosterGrid
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.TileLongPress
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.tileBounds
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * Discover (phone, Stremio profiles) in Material 3 Expressive (W1-DISCOVER): one catalog of the
 * profile's addons as an endless poster grid, by type, catalog and genre or year:
 * [Movies ▾] [Popular · Cinemeta ▾] [Genre ▾]. Every Stremio "See all", a genre tapped on a title
 * page, Search's catalog chips and All categories open it (DiscoverActivity.intent).
 *
 * - The kit's collapsing top bar (LumoraTopAppBar: Back, the type as its title, a tap on it back to
 *   the top) with the filter row under it, never scrolled away: they read as one bar (the row takes
 *   the bar's colour as it collapses).
 * - Filters: the kit's borderless filter chips. Type and catalog open an M3 dropdown at their chip;
 *   genre / year (a list that can hold a hundred years) the kit's ChoiceSheet, the one look every
 *   Lumora sheet has (its scrim, raised container, sheet title, rows and foot; the row in use in the
 *   accent container with a tick), in the chips' scheme. Which one is open is saved state (a fold
 *   opens it again); what is picked lives in DiscoverViewModel's saved state.
 * - The grid: LumoraPosterTile in the kit's columns for the page's width (rememberPosterGrid), keyed
 *   by url, its name and "2021 · Adventure" under it, the rating, My List and the watched tick (this
 *   title's own profile). A poster loads when its tile is composed (what is on screen, and the
 *   grid's next row): nothing is warmed ahead, no backdrop is fetched, no palette is read on bind (the
 *   glow reads it when it lights). A tap opens the title through Navigator (its meta and art start on
 *   the tap).
 * - Pages load as the grid scrolls; the foot says when the next one loads (LumoraLoading), when it
 *   failed (Try again) and when it is the end. While the first page of a choice loads, still tiles
 *   in the grid's shape cover the grid (an older answer under them stays hidden).
 * - Empty, error and no-catalog-addon states: the kit's LumoraEmptyState.
 * - Long-press: the kit's still menu (ItemActions.channelActions, each with its Material Symbol:
 *   ItemActions.iconLookup) at the tile's spot as it was
 *   pressed, and the title's trailer moment out of a ghost there (where MomentPolicy allows).
 * - Back to top: a tap on the bar, or the small button that comes in on the way back up a long grid.
 *
 * Lumora light (round 2 critics: a page of posters read as another app next to the tabs): the grid's
 * lead title colours the page (LumoraTheme follows the activity's LumenHost) and, with Living art
 * on, its breathing field is behind the page (DiscoverActivity). Always dark (LumoraTheme).
 */

/** One poster of the grid, with the ask ([answer]: DiscoverViewModel.Answer.key) its page belongs to. */
internal class DiscoverTile(val answer: Any?, val row: ChannelRow)

/** What the page does: DiscoverViewModel's actions (or a render's own). */
@Stable
internal class DiscoverPage(
    val playlistId: Long,
    /** The second line under a poster ("2021 · Adventure"). */
    val subtitle: (url: String) -> String?,
    val setType: (String) -> Unit,
    val setSource: (DiscoverSource) -> Unit,
    /** A genre or year; null = all of them. */
    val setValue: (String?) -> Unit,
    /**
     * The grid's lead title (its first tile) as an answer comes on screen: the page takes its
     * colours (DiscoverActivity: the palette from Coil's cache, the breathing field behind).
     */
    val onLead: (ChannelEntity) -> Unit = {},
)

/** Nothing asked yet (the grid's first pages haven't been handed over). */
private object NotAsked

/** DiscoverViewModel's choices and pages, on [DiscoverScreen]. */
@Composable
internal fun DiscoverRoute(
    activity: AppCompatActivity,
    vm: DiscoverViewModel,
    livingArt: Boolean = false,
    onLead: (ChannelEntity) -> Unit = {},
    onBack: () -> Unit,
) {
    val selection by vm.selection.collectAsStateWithLifecycle()
    // The ask of the pages handed to the grid last: written just before the grid takes them, so a
    // tile of an older answer can be told from the new one's.
    val asked = remember { mutableStateOf<Any?>(NotAsked) }
    val pages = remember(vm) {
        vm.pages.map { a ->
            asked.value = a.key
            a.data.map { row -> DiscoverTile(a.key, row) }
        }
    }
    val tiles = pages.collectAsLazyPagingItems()
    val lead by rememberUpdatedState(onLead)
    val page = remember(vm) { DiscoverPage(vm.playlistId, vm::subtitle, vm::setType, vm::setSource, vm::setValue) { lead(it) } }
    DiscoverScreen(activity, selection, page, tiles, asked.value, livingArt, onBack)
}

/** Which of the filter row's choices is open (saved: a fold opens it again). */
private const val OPEN_TYPE = "type"
private const val OPEN_SOURCE = "source"
private const val OPEN_VALUE = "value"

/**
 * The page. [selection]: what is browsed and what can be picked; [tiles]: the grid's pages;
 * [asked]: the ask the newest pages belong to (tiles of another one are an older answer still on
 * screen).
 */
@Composable
internal fun DiscoverScreen(
    activity: AppCompatActivity,
    selection: DiscoverViewModel.Selection,
    page: DiscoverPage,
    tiles: LazyPagingItems<DiscoverTile>,
    asked: Any?,
    /** Living art: the breathing field is behind the page (no page colour of its own). */
    livingArt: Boolean = false,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberPosterGrid()
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    // ── What the grid is showing ──
    val count = tiles.itemCount
    val first = if (count > 0) tiles.peek(0) else null
    val changing = first != null && first.answer != asked
    val states = tiles.loadState
    val shown = DiscoverFilters.shown(selection.source != null, states.refresh, states.append, count, changing)
    // A new answer on screen: from its top (not the first pages this page gets: a fold keeps its place).
    val lastShown = remember { arrayOfNulls<Any>(1) }
    val shownAnswer = if (!changing) first?.answer else null
    SideEffect {
        if (shownAnswer != null) {
            val before = lastShown[0]
            if (before != null && before != shownAnswer) grid.requestScrollToItem(0)
            lastShown[0] = shownAnswer
        }
    }

    // ── The lead title: the page takes its colours (once per answer on screen, after its first frame) ──
    val leadCh = if (shown == DiscoverShown.GRID) first?.row?.channel else null
    LaunchedEffect(leadCh?.url) { leadCh?.let(page.onLead) }

    // ── Back to the top: the bar's tap, the button ──
    var backToTop by remember { mutableStateOf(false) }
    val toTop: () -> Unit = {
        backToTop = false
        // A jump, not a glide (a long grid took seconds), with the bar opened out again.
        scope.launch { grid.scrollToItem(0) }
        scrollBehavior.state.heightOffset = 0f
    }
    FollowBackToTop(grid, spec.columns) { backToTop = it }

    // ── Long press ──
    val longPress = rememberTileLongPress()
    var menu by remember { mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null) }
    val onLong: (ChannelEntity, Rect?) -> Unit = { ch, bounds ->
        scope.launch {
            val items = try {
                ItemActions.channelActions(activity, activity.lifecycleScope, ch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "Discover: menu not built", e)
                emptyList()
            }
            if (items.isEmpty()) return@launch
            menu = ch.url to items
            longPress.open(ch.url, bounds)
            // The trailer moment beside the menu (TileMoments: Wi-Fi, no power saver...), from the
            // title's OWN profile, for as long as this menu stays open.
            longPress.moment(ch.playlistId, ch.url)
        }
    }

    // ── The page ──
    // With Living art the breathing field shows through (DiscoverActivity); the bar fills in as it collapses.
    // ONE surface in every state (grid, loading, empty, error, no catalogs): the field (its plain
    // no-art colour until a title's palette arrives), or the scheme's surface with Living art off.
    val rest = if (livingArt) Color.Transparent else cs.surface
    // The lifted bar sits a step BELOW the unset chips (LumoraDropChip: surfaceContainer), so they keep
    // a visible pill over it (round 3 critics: on a surfaceContainer bar the unset Genre chip read
    // as bare text plus a caret next to the filled ones).
    // With Living art the collapsed band is the PAGE's colour: the breathing field's own base (the
    // lead title's dark page deep, lit a little by its mid tone, as the field reads at the top), so
    // the bar is the page closing over the grid, not a dead grey slab on an olive page (round 2
    // critics). It follows the host's palette as the lead title changes (a fade, only on a change).
    val lumenHost = remember(activity) { com.fahadali.lumora.ui.lumen.LumenHost.of(activity) }
    val hostPalette by lumenHost.palette.collectAsStateWithLifecycle()
    val nightMode = com.fahadali.lumora.ui.m3e.isNight()
    val pageBand = remember(hostPalette, nightMode) {
        val r = hostPalette.page(nightMode)
        val deep = Color(r.deep).copy(alpha = 1f)
        Color(r.mid).copy(alpha = BAND_MID_LIGHT).compositeOver(deep)
    }
    val bandColor by animateColorAsState(pageBand, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "discoverBand")
    val scrolled = if (livingArt) bandColor else cs.surfaceContainerLow
    val barState = scrollBehavior.state
    // How far the band is in (0..1): as much as the bar has collapsed, and at least as much as the
    // grid has left its top. A scroll that doesn't go through the bar's nested scroll (the title's
    // tap, back to top, an accessibility scroll, a restore at a scrolled place) left the bar open and
    // see-through over a grid scrolled up under it: captions cut off at the chips with no band
    // (round 3 critics). Read only in the draw phase (no recomposition, no work while idle).
    val bandRampPx = with(LocalDensity.current) { BAND_RAMP.toPx() }
    val bandIn: () -> Float = {
        val away = when {
            shown != DiscoverShown.GRID -> 0f
            grid.firstVisibleItemIndex > 0 -> 1f
            else -> (grid.firstVisibleItemScrollOffset / bandRampPx).coerceIn(0f, 1f)
        }
        maxOf(FastOutLinearInEasing.transform(barState.collapsedFraction), away)
    }
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val title = stringResource(if (selection.type == Stremio.TYPE_SERIES) R.string.tab_series else R.string.tab_movies)
    val barShift = (spec.inset - BAR_CONTENT_START).coerceAtLeast(0.dp)
    // The page and, over ALL of it (the bar and the filter row too), the long-press menu's dim: inside
    // the content box it dimmed only the grid and left a hard edge under the chips (round 2 critics).
    Box(Modifier.fillMaxSize().tapHeard()) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = rest,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // The bar and the filter row read as one bar: the row takes the bar's colour as it collapses.
            // The band is painted HERE and only here (the bar and the chip row read as one bar,
            // so the bar itself is handed Color.Transparent): a translucent band painted twice
            // comes out at double strength over the bar's own width.
            Column(
                Modifier.drawBehind {
                    drawRect(com.fahadali.lumora.ui.m3e.components.barBand(rest, scrolled, bandIn()))
                },
            ) {
                // The bar's back arrow glyph and its title sit 16dp in (its own 4dp + 12dp); the chips
                // and the grid sit on the page inset (24dp unfolded): the bar is moved in by the
                // difference, so the header and the content share one left edge (0 on the cover).
                Box(Modifier.windowInsetsPadding(horizontal).padding(horizontal = barShift)) {
                    LumoraTopAppBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        onBack = onBack,
                        onTitleTap = toTop,
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    )
                }
                // A set chip is the page accent's tonal fill. With no title colour yet (loading, the
                // error / empty states: the neutral graphite scheme) that tint was one grey with the
                // unset chips, so the set ones (a genre in use) read as unset and the chips changed
                // look once the grid's art arrived (round 4 critics). The row then takes Lumora's own
                // light, the warm lamp seed the empty states' action uses ([LUMORA_LIGHT_SEED]).
                // One structure either way (no state reset when the art arrives): seed null follows
                // the page's palette, as the page's own theme does.
                val neutralRow = remember(cs.primary) { isNeutralAccent(cs.primary) }
                LumoraTheme(seed = if (neutralRow) Color(LUMORA_LIGHT_SEED) else null) {
                    FilterRow(
                        selection = selection,
                        page = page,
                        open = open,
                        onOpen = { open = it },
                        inset = spec.inset,
                        modifier = Modifier.windowInsetsPadding(horizontal),
                    )
                }
            }
        },
    ) { padding ->
        // The Scaffold's padding as a modifier (read while laying out, after the bar is measured):
        // read in composition it kept the open bar's height after the bar collapsed (a gap the
        // bar's travel tall over the grid).
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(horizontal),
        ) {
            // Only the grid's own answer shows: an older one (or a failed one) is hidden under the
            // loading tiles and the messages, which are see-through with Living art (the field).
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (shown == DiscoverShown.GRID) 1f else 0f }) {
                PosterGrid(activity, selection, page, tiles, grid, spec, shown, onLong, longPress)
            }
            // The messages take the filter row's accent (Lumora's warm light while the page has
            // no title colour), so the error badge and button match the chips above them: the empty
            // state itself follows the scheme it is given (round 2 critics: orange under olive chips).
            // The loading tiles stay in the page's own scheme (outside that theme).
            if (shown == DiscoverShown.LOADING) LoadingTiles(spec, rest)
            val neutralPage = remember(cs.primary) { isNeutralAccent(cs.primary) }
            if (shown != DiscoverShown.GRID && shown != DiscoverShown.LOADING) LumoraTheme(seed = if (neutralPage) Color(LUMORA_LIGHT_SEED) else null) {
            when (shown) {
                DiscoverShown.GRID, DiscoverShown.LOADING -> Unit
                DiscoverShown.EMPTY -> Message(rest) {
                    val sel = selection
                    val all = stringResource(if (sel.isYear) R.string.discover_all_years else R.string.discover_all_genres)
                    val pick = stringResource(if (sel.isYear) R.string.discover_pick_year else R.string.discover_genre)
                    LumoraEmptyState(
                        icon = LumoraIcons.search,
                        title = stringResource(R.string.discover_empty, sel.shownName.orEmpty()),
                        body = stringResource(if (sel.isYear) R.string.discover_empty_year_hint else R.string.discover_empty_hint),
                        action = when (DiscoverFilters.emptyAction(sel)) {
                            DiscoverFilters.EmptyAction.ALL -> all to { page.setValue(null) }
                            DiscoverFilters.EmptyAction.PICK -> pick to { open = OPEN_VALUE }
                            DiscoverFilters.EmptyAction.NONE -> null
                        },
                    )
                }
                DiscoverShown.ERROR -> Message(rest) {
                    LumoraEmptyState(
                        icon = LumoraIcons.error,
                        title = stringResource(R.string.discover_error),
                        body = stringResource(R.string.discover_error_hint),
                        action = stringResource(R.string.discover_try_again) to { tiles.retry() },
                    )
                }
                DiscoverShown.NO_SOURCES -> Message(rest) {
                    LumoraEmptyState(
                        icon = LumoraIcons.empty,
                        title = stringResource(R.string.discover_no_sources),
                        body = stringResource(R.string.discover_m3e_no_sources_hint),
                        action = stringResource(R.string.discover_m3e_add_addon) to {
                            SettingsActivity.open(activity, SettingsActivity.Page.ADDONS)
                        },
                    )
                }
            }
            }
            // The collapsed band never ends in a hard edge across the captions (round 2 critics:
            // "Coraline" cut in half at it): it fades into the page over BAND_FADE, as much as the
            // bar has collapsed. Drawn only (no touch handling), read in the draw phase.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(BAND_FADE)
                    .drawBehind {
                        val f = bandIn()
                        if (f > 0f) {
                            val c = com.fahadali.lumora.ui.m3e.components.barBand(rest, scrolled, f)
                            drawRect(Brush.verticalGradient(0f to c, 0.45f to c.copy(alpha = c.alpha * 0.6f), 1f to c.copy(alpha = 0f)))
                        }
                    },
            )
            BackToTopButton(backToTop && shown == DiscoverShown.GRID, toTop, Modifier.align(Alignment.BottomEnd))
        }
    }
    // Over the whole page, never inside the grid: what scrolls under the menu never moves it, and
    // the dim covers the header as well (the pressed tile's hole is in window coordinates).
    // Every action with its Material Symbol, as ItemActions' own menus and the chip menus.
    val iconOf = remember(activity) { ItemActions.iconLookup(activity) }
    StillMenu(longPress, items = { key -> menu?.takeIf { it.first == key }?.second.orEmpty() }, iconOf = iconOf)
    }

    // The genre / year list: a sheet (it can hold a hundred years), opened again after a fold.
    if (open == OPEN_VALUE) {
        val sel = selection
        val choices = DiscoverFilters.valueChoices(
            sel, stringResource(if (sel.isYear) R.string.discover_all_years else R.string.discover_all_genres),
        )
        if (choices == null) {
            SideEffect { open = null }
        } else {
            val haptics = LocalHapticFeedback.current
            // The kit's ChoiceSheet (round 2 critics: a private copy here had M3's light 32% scrim,
            // a plain titleLarge title 8dp left of its rows, no sheet foot and its own selected
            // tone). It opens at the row in use, slides away before picking and takes one tap
            // only. In the filter row's scheme (Lumora's warm light while the page has no title
            // colour), so the sheet's "in use" reads in the same hue as the chip that opened it.
            val neutralSheet = remember(cs.primary) { isNeutralAccent(cs.primary) }
            LumoraTheme(seed = if (neutralSheet) Color(LUMORA_LIGHT_SEED) else null) {
                ChoiceSheet(
                    title = stringResource(if (sel.isYear) R.string.discover_year else R.string.discover_genre),
                    labels = choices.labels,
                    checked = choices.checked,
                    onPick = { i ->
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        page.setValue(choices.valueAt(i))
                    },
                    onDismiss = { open = null },
                )
            }
        }
    }
}

// ── The filter row ──

/**
 * The scheme has no title colour (the no-art graphite): its accent has (almost) no chroma. Explore
 * addons uses the same test, so both browse pages take Lumora's warm light ([LUMORA_LIGHT_SEED]) on
 * their chips, messages and actions when no title colour is shown (round 4 critics).
 */
internal fun isNeutralAccent(primary: Color): Boolean =
    com.materialkolor.hct.Hct.fromInt(primary.toArgb()).chroma < NEUTRAL_ACCENT_CHROMA

/** As LumoraEmptyState's neutral test. */
private const val NEUTRAL_ACCENT_CHROMA = 16.0

private const val CHIP_TYPE = "type"
private const val CHIP_SOURCE = "source"
private const val CHIP_VALUE = "value"

/** The catalog chip, the long one, gives way to the others down to this. */
private val SourceMinWidth = 112.dp
private val ChipGap = 8.dp

/**
 * [Movies ▾] [Popular · Cinemeta ▾] [Genre ▾] on the page inset, under the bar. All three fit the row
 * (the 384dp cover screen included): the catalog chip gives way to its own name ("Popular"); the row scrolls
 * sideways only if even that isn't enough. A genre (or a year) in use fills its chip.
 */
@Composable
private fun FilterRow(
    selection: DiscoverViewModel.Selection,
    page: DiscoverPage,
    open: String?,
    onOpen: (String?) -> Unit,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val pick: (() -> Unit) -> Unit = { run ->
        onOpen(null)
        // A filter choice: the tick, as every chip gives on a pick.
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        run()
    }
    ChipsLayout(inset, modifier.padding(bottom = 4.dp)) {
        // The type: always a value (its menu checks the one in use).
        Box(Modifier.layoutId(CHIP_TYPE)) {
            val series = selection.type == Stremio.TYPE_SERIES
            // Always a value: filled, as Search's type chip (one drop-down chip recipe, no icon).
            DropChip(
                selected = true,
                onClick = { onOpen(OPEN_TYPE) },
                label = stringResource(if (series) R.string.tab_series else R.string.tab_movies),
            )
            FilterMenu(
                open == OPEN_TYPE, { onOpen(null) },
                listOf(
                    MenuChoice(stringResource(R.string.tab_movies), !series) { pick { page.setType(Stremio.TYPE_MOVIE) } },
                    MenuChoice(stringResource(R.string.tab_series), series) { pick { page.setType(Stremio.TYPE_SERIES) } },
                ),
            )
        }
        // The catalog: "Popular · Cinemeta", the catalog and the addon it comes from.
        val src = selection.source
        if (src != null) {
            Box(Modifier.layoutId(CHIP_SOURCE)) {
                // Always a value (a catalog is always browsed): filled, as the type chip, so it never
                // reads as disabled beside it (round 1 critics: "Popular looks disabled").
                SourceChip(
                    full = sourceLabel(src),
                    short = src.catalog.name,
                    onClick = { onOpen(OPEN_SOURCE) },
                )
                val current = DiscoverFilters.sourceKey(src)
                FilterMenu(
                    open == OPEN_SOURCE, { onOpen(null) },
                    selection.sources.map { s -> MenuChoice(sourceLabel(s), DiscoverFilters.sourceKey(s) == current) { pick { page.setSource(s) } } },
                )
            }
        }
        // Genre / year: "Genre" until one is picked; a year a catalog needs always has one.
        val f = selection.filter
        if (f != null && src != null) {
            Box(Modifier.layoutId(CHIP_VALUE)) {
                DropChip(
                    selected = selection.value != null,
                    onClick = { onOpen(OPEN_VALUE) },
                    label = selection.value ?: stringResource(if (selection.isYear) R.string.discover_year else R.string.discover_genre),
                )
            }
        }
    }
}

/**
 * The catalog's chip: "Popular · Cinemeta" when it fits the room it is given, else the catalog's
 * own name ("Popular", the part that says what the grid is) at its full width, never "Popular · …"
 * (the 384dp cover screen). TalkBack (and the menu's rows) still say the full label.
 */
@Composable
private fun SourceChip(full: String, short: String, onClick: () -> Unit) {
    Layout(
        content = {
            DropChip(selected = true, onClick = onClick, label = full)
            DropChip(
                selected = true,
                onClick = onClick,
                label = short,
                modifier = Modifier.semantics { contentDescription = full },
            )
        },
    ) { measurables, c ->
        val loose = c.copy(minWidth = 0)
        val fits = measurables[0].maxIntrinsicWidth(c.maxHeight) <= c.maxWidth
        // The short one ellipsizes only when the catalog's own name is longer than the room left.
        val p = if (fits || short == full) measurables[0].measure(loose) else measurables[1].measure(loose)
        layout(p.width, p.height) { p.placeRelative(0, 0) }
    }
}

/**
 * Discover's chips: Lumora's ONE drop-down chip ([LumoraDropChip], Search's too): round, tonal,
 * no leading icon and no tick; a value in use fills it with the page accent's tonal tint.
 */
@Composable
private fun DropChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    LumoraDropChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.SemiBold else null)
        },
        modifier = modifier,
    )
}

@Composable
private fun sourceLabel(s: DiscoverSource): String =
    stringResource(R.string.discover_source_label, s.catalog.name, s.addon.manifest.name)

/**
 * The chips in a row: the type and the genre at their own width, the catalog in the room left
 * (at least [SourceMinWidth]), [ChipGap] apart, sideways-scrolling only when that still doesn't fit.
 */
@Composable
private fun ChipsLayout(inset: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = constraints.maxWidth - with(density) { (inset * 2).roundToPx() }
        val gap = with(density) { ChipGap.roundToPx() }
        val minSource = with(density) { SourceMinWidth.roundToPx() }
        Layout(
            content = content,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = inset),
        ) { measurables, c ->
            val loose = Constraints(maxHeight = c.maxHeight)
            val type = measurables.firstOrNull { it.layoutId == CHIP_TYPE }?.measure(loose)
            val value = measurables.firstOrNull { it.layoutId == CHIP_VALUE }?.measure(loose)
            val sourceM = measurables.firstOrNull { it.layoutId == CHIP_SOURCE }
            val others = listOfNotNull(type, value).sumOf { it.width }
            val gaps = gap * ((listOfNotNull(type, value).size + if (sourceM != null) 1 else 0) - 1).coerceAtLeast(0)
            val source = sourceM?.measure(loose.copy(maxWidth = maxOf(room - others - gaps, minSource)))
            val placed = listOfNotNull(type, source, value)
            val w = placed.sumOf { it.width } + gaps
            val h = placed.maxOfOrNull { it.height } ?: 0
            layout(w, h) {
                var x = 0
                for (p in placed) {
                    p.placeRelative(x, (h - p.height) / 2)
                    x += p.width + gap
                }
            }
        }
    }
}

/** A row of a chip's menu; the one in use ([checked]) has the tick. */
private class MenuChoice(val label: String, val checked: Boolean, val onClick: () -> Unit)

/**
 * A chip's menu: the M3E dropdown (MenuDefaults' expressive group and item shapes, as ItemActions'
 * menus) under its chip, which never scrolls (the row stays under the bar). The one in use has the
 * tick in the accent; the others keep their labels in line with it.
 */
@Composable
private fun FilterMenu(expanded: Boolean, onDismiss: () -> Unit, rows: List<MenuChoice>) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
            MenuAnchorPosition.Below,
            DpOffset(0.dp, LumoraMenuDefaults.Gap),
        ),
    ) {
        // The kit's menu look (as the long-press menus): a tone above the page and lifted, so it
        // reads as a raised menu over the posters, not a slab cut into the grid.
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(0, 1),
            containerColor = LumoraMenuDefaults.containerColor(),
            shadowElevation = LumoraMenuDefaults.Shadow,
        ) {
            rows.forEachIndexed { i, r ->
                val shape = MenuDefaults.itemShape(i, rows.size).shape
                // The one in use is marked as a selected chip is: a secondaryContainer fill, its
                // label and tick in onSecondaryContainer.
                val ink = if (r.checked) cs.onSecondaryContainer else cs.onSurface
                DropdownMenuItem(
                    onClick = r.onClick,
                    text = { Text(r.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    shape = shape,
                    modifier = if (r.checked) Modifier.clip(shape).background(cs.secondaryContainer) else Modifier,
                    colors = MenuDefaults.itemColors(textColor = ink, leadingIconColor = ink),
                    leadingIcon = {
                        if (r.checked) Icon(LumoraIcons.check, contentDescription = null) else Spacer(Modifier.size(24.dp))
                    },
                )
            }
        }
    }
}

// ── The grid ──

/** Between rows of posters (the tile's name and line are part of the tile). */
private val RowGap = 14.dp

@Composable
private fun PosterGrid(
    activity: AppCompatActivity,
    selection: DiscoverViewModel.Selection,
    page: DiscoverPage,
    tiles: LazyPagingItems<DiscoverTile>,
    grid: LazyGridState,
    spec: LumoraPosterGridSpec,
    shown: DiscoverShown,
    onLong: (ChannelEntity, Rect?) -> Unit,
    longPress: TileLongPress,
) {
    val app = activity.app
    // A tick changed here or on a title's page before Back: the tiles that show it follow.
    val ticks by app.watchedStores.version.collectAsStateWithLifecycle()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pictureHeight = discoverPictureHeight(spec)
    // Resting glows hold while the grid is flung (lumoraGlow reads it in draw: W5 rule 6).
    CompositionLocalProvider(LocalListScrolling provides rememberListScrolling(grid)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(spec.columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = spec.inset, end = spec.inset, top = 8.dp, bottom = bottom + 16.dp),
            horizontalArrangement = spec.horizontalArrangement,
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            // The count is read HERE, with the items, in the grid's own snapshot: read in the page's
            // composition it lagged the pages a frame, and a shorter new answer (a genre picked) asked
            // the grid for a key past its end ("index 25 in ItemSnapshotList of size 25").
            val count = tiles.itemCount
            val append = tiles.loadState.append
            val endName = DiscoverFilters.endName(selection, count)
            val footer = shown == DiscoverShown.GRID && DiscoverFilters.hasFooter(append, endName)
            items(
                count = count,
                key = tiles.itemKey { it.row.channel.url },
                contentType = tiles.itemContentType { "poster" },
            ) { i ->
                val t = tiles[i]
                if (t == null) {
                    LumoraTileSlot(Modifier.fillMaxWidth(), pictureHeight = pictureHeight.takeIf { it.isSpecified })
                } else {
                    val ch = t.row.channel
                    @Suppress("UNUSED_VARIABLE") val v = ticks
                    val seen = ch.kind != Kind.LIVE && app.watchedFor(ch.playlistId).isWatched(ch.url)
                    DiscoverPoster(t.row, page.subtitle(ch.url), seen, spec, pictureHeight, { Navigator.open(activity, ch) }, onLong, longPress.isOpen(ch.url))
                }
            }
            if (footer) {
                item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                    Footer(append, endName) { tiles.retry() }
                }
            }
        }
    }
}

/**
 * A title's poster: its name and "2021 · Adventure" under it; a long-press reports where it was.
 * Decoded at [spec]'s tile width (about 112dp on the cover screen, not the kit's 160dp default);
 * its picture [pictureHeight] tall ([discoverPictureHeight]).
 */
@Composable
private fun DiscoverPoster(
    row: ChannelRow,
    line: String?,
    seen: Boolean,
    spec: LumoraPosterGridSpec,
    pictureHeight: Dp,
    onOpen: () -> Unit,
    onLong: (ChannelEntity, Rect?) -> Unit,
    menuOpen: Boolean = false,
) {
    val ch = row.channel
    val bounds = rememberTileBounds()
    LumoraPosterTile(
        name = remember(ch.name) { Titles.clean(ch.name) },
        poster = ch.logo,
        onClick = onOpen,
        onLongClick = { onLong(ch, bounds.bounds()) },
        modifier = Modifier.tileBounds(bounds),
        glowKey = remember(ch.url) { PaletteStore.keyFor(ch.url) },
        backdrop = remember(ch.url) { TitleArt.backdrop(ch.url) },
        rating = ch.rating,
        favorite = row.isFavorite,
        ticked = seen,
        showName = true,
        line = line,
        reserveLine = true,
        // Its menu is open: the tile lights (selected), so the menu reads as this tile's.
        selected = menuOpen,
        // Lumora light at rest, as Library's tiles and Channels' grid: never a bare rectangle.
        glowRest = LumoraGridDefaults.PosterGlowRest,
        decodeWidth = spec.tileWidth,
        pictureHeight = pictureHeight,
    )
}

/**
 * The grid's one picture height (2:3 of the spec's tile), so every column's pictures are one height
 * and the captions of a row share a baseline (2:3 of each column's own width left the last column's
 * posters a pixel shorter). The grid sits inside the safe-drawing sides, so with a side inset (a
 * camera cut-out in landscape) its cells are narrower than the spec's tile: then each picture stays
 * 2:3 of its own cell (Unspecified) instead of being stretched.
 */
@Composable
private fun discoverPictureHeight(spec: LumoraPosterGridSpec): Dp {
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val cut = sides.getLeft(density, dir) + sides.getRight(density, dir)
    return if (cut == 0) spec.posterHeight else Dp.Unspecified
}

/** The foot of the grid: the next page loading, a page that failed (Try again), or the end. */
@Composable
private fun Footer(append: LoadState, endName: String?, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        when (append) {
            is LoadState.Loading -> {
                val label = stringResource(R.string.discover_loading_more)
                LumoraLoading(Modifier.semantics { contentDescription = label }, contained = false, size = 40.dp)
            }
            is LoadState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.discover_load_more_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    Icon(LumoraIcons.refresh, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.discover_try_again))
                }
            }
            is LoadState.NotLoading -> if (endName != null) {
                Text(
                    stringResource(R.string.discover_end, endName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** Rows of still tiles in the grid's shape, while the first page of a choice loads. */
private const val LOADING_ROWS = 6

/**
 * The first page of a choice on its way: still tiles where the posters will be (on the page colour,
 * so an older answer under them never shows through, and taking the touches meanwhile) and the M3E
 * loading indicator over them.
 */
@Composable
private fun LoadingTiles(spec: LumoraPosterGridSpec, page: Color) {
    val label = stringResource(R.string.discover_m3e_loading)
    Box(
        Modifier
            .fillMaxSize()
            .background(page)
            .pointerInput(Unit) { }
            .semantics { contentDescription = label },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(spec.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = spec.inset, end = spec.inset, top = 8.dp),
            horizontalArrangement = spec.horizontalArrangement,
            verticalArrangement = Arrangement.spacedBy(RowGap),
            userScrollEnabled = false,
        ) {
            items(spec.columns * LOADING_ROWS, contentType = { "slot" }) { LumoraTileSlot(Modifier.fillMaxWidth()) }
        }
        LumoraLoading(Modifier.align(Alignment.Center))
    }
}

/** A message in the middle of the grid's room (scrolls when the room is short), on the page colour. */
@Composable
private fun Message(page: Color, content: @Composable () -> Unit) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(page)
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
                contentAlignment = Alignment.Center,
            ) { content() }
        }
    }
}

// ── Back to top ──

/** The grid this many screens down (and going back up): the button comes in. */
private const val FAR_SCREENS = 1.5f
/** Still this long: the button goes. */
private const val IDLE_HIDE_MS = 2_000L

/**
 * Whether the back-to-top button should show: far down a long grid and scrolling back up; not on
 * the way down, near the top, or after a pause. Followed only while the grid moves (no work at rest).
 */
@Composable
private fun FollowBackToTop(grid: LazyGridState, columns: Int, onShow: (Boolean) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    val set: (Boolean) -> Unit = { want ->
        if (shown != want) {
            shown = want
            onShow(want)
        }
    }
    LaunchedEffect(grid, columns) {
        var lastIndex = grid.firstVisibleItemIndex
        var lastOffset = grid.firstVisibleItemScrollOffset
        snapshotFlow { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }.collect { (i, o) ->
            val down = i > lastIndex || (i == lastIndex && o > lastOffset)
            val up = i < lastIndex || (i == lastIndex && o < lastOffset)
            lastIndex = i
            lastOffset = o
            if (!down && !up) return@collect
            val info = grid.layoutInfo
            val row = (info.visibleItemsInfo.firstOrNull()?.size?.height ?: 0) + info.mainAxisItemSpacing
            val far = (i / columns.coerceAtLeast(1)).toLong() * row + o > info.viewportSize.height * FAR_SCREENS
            set(far && up)
        }
    }
    LaunchedEffect(grid) {
        snapshotFlow { grid.isScrollInProgress }.collectLatest { moving ->
            if (!moving && shown) {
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

/** How much of the title's mid tone lights the collapsed band over its page deep (the field's top). */
private const val BAND_MID_LIGHT = 0.3f

/** The grid's scroll over which the band comes in when the bar itself stays open. */
private val BAND_RAMP = 32.dp

/** The collapsed band's soft fade into the page, under the filter row. */
private val BAND_FADE = 20.dp

/** Where LumoraTopAppBar draws its back arrow's glyph and its expanded title: 16dp from its start. */
private val BAR_CONTENT_START = 16.dp

