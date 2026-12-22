@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.stremio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import com.fahadali.lumora.ui.lumen.Lumen
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.ExploreAddon
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.ChannelLogo
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.m3e.components.LumoraSheetBottom
import com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSubheader
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBarSearch
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.lumoraTitleBrush
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.sheetTitle
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import kotlinx.coroutines.launch

/*
 * Explore addons (R2-13, P35) in Material 3 Expressive (W1-EXPLORE): Stremio's own addon lists as
 * a plain page in LumoraTheme, opened from Settings › Addons (also Compose: the trip never crosses
 * into One UI).
 *
 * - The kit's collapsing top bar (Back, Search, a tap on it back to the top); Search turns it into
 *   the kit's search field (accents and Arabic letter forms ignored: ExploreList). Under it, never
 *   scrolled away, the kit's borderless filter chips All / Sources / Catalogs / Subtitles.
 * - Official and Community as M3E segmented groups (LumoraSegmentedItem): the addon's logo on an
 *   app-icon tile in the scheme's tonal container, its name, two lines about it (reserved when short,
 *   so the rows and their actions line up), and one 40dp action slot: Install (+) / Configure
 *   (gear) as tonal icon buttons, Installing (LoadingIndicator), Installed (a quiet tick). The honest note about
 *   community addons under them. A logo loads only for a row on screen (a lazy item).
 * - A tap on a row: the details in an M3 modal sheet (the whole description, version, official or
 *   community, what it provides, the types it is for, the notes) with the row's action, the main
 *   one with Lumora's halo.
 * - Loading: LumoraLoading. Offline, no match, no match under a filter, nothing usable: the kit's
 *   LumoraEmptyState (Try again / Show all where there is a way out).
 * - A fold (the activity is recreated) keeps the filter, the search with its words, the scroll and
 *   an open sheet (by the addon's manifest id): all saved state of this page.
 * - Unfolded: a readable column (at most [COLUMN_MAX] wide) in the middle, not rows 800dp wide.
 *
 * What it does (installs, the parental PIN, the configure page) is the activity's
 * ([ExploreActions]); this page only shows [ExploreState]. Always dark, no breathing field, in
 * Settings' page colours (the Addons page it comes from).
 */

/** What the page shows. */
@Immutable
internal class ExploreState(
    /** Both lists (cleaned, in Stremio's order), null until they came. */
    val all: List<ExploreAddon>?,
    /** No list answered (offline): the error, with Try again. */
    val failed: Boolean,
    /** The manifest ids of this profile's addons (an install lands: Installed). */
    val installedIds: Set<String>,
    /** The manifest urls being installed into this profile (their rows say Installing…). */
    val busyUrls: Set<String>,
    /** Signed in to Stremio: an install reaches the account too, and the details say so first. */
    val signedIn: Boolean,
)

/** What the page's buttons do (the activity's: the PIN first when one is set). */
@Stable
internal class ExploreActions(
    val onRetry: () -> Unit,
    val onInstall: (ExploreAddon) -> Unit,
    val onConfigure: (ExploreAddon) -> Unit,
    val onBack: () -> Unit,
)

/** The page's glow from the top (its mid tone at this strength) and where it has faded (fraction of the height). */
private const val PAGE_GLOW = 0.38f
private const val PAGE_GLOW_END = 0.55f
private const val OPAQUE = -0x1000000 // 0xFF000000

/**
 * The addon pages' Lumora light (Explore addons and Settings › Stremio addons, so going from one to
 * the other never changes the page's colour): with Living art on, the activity's LumenHost page
 * roles' deep base with a soft glow of their mid tone from the top, painted once (a static gradient,
 * nothing per frame); null with Living art off (the scheme's surface then).
 */
@Composable
internal fun rememberAddonsPageBrush(): Brush? {
    val ctx = LocalContext.current
    val living = remember(ctx) { LumoraPrefs.livingArt(ctx) }
    val pageRoles = remember(ctx, living) { if (living) Lumen.page(ctx) else null }
    return remember(pageRoles) {
        pageRoles?.let { r ->
            val deep = Color(r.deep or OPAQUE)
            Brush.verticalGradient(
                0f to Color(r.mid).copy(alpha = PAGE_GLOW).compositeOver(deep),
                PAGE_GLOW_END to deep,
                1f to deep,
            )
        }
    }
}

/** The page. */
@Composable
internal fun ExploreAddonsScreen(state: ExploreState, actions: ExploreActions) {
    // The whole page in Lumora's light with no title colour (LumoraLightTheme), as Settings ›
    // Stremio addons (the page that opens it) and every settings page: the bar, the chips, the
    // headers, the rows and the sheet in one scheme. Only the accents took the warm light before, so
    // the bar and the page around them stayed graphite (round 2 critics, 2026-11-02).
    com.fahadali.lumora.ui.m3e.LumoraLightTheme { ExploreAddonsPage(state, actions) }
}

@Composable
private fun ExploreAddonsPage(state: ExploreState, actions: ExploreActions) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    // ── Saved state: a fold keeps all of it ──
    var filterIndex by rememberSaveable { mutableIntStateOf(ExploreList.Filter.ALL.ordinal) }
    val filter = ExploreList.Filter.entries.getOrElse(filterIndex) { ExploreList.Filter.ALL }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    /** The addon (manifest id) whose details are open. */
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    // Side by side from DeskMetrics.TWO_PANE_DP (the Fold's open inner screen, 802dp): the list on
    // the start side, the addon's details beside it. Narrower, the details are a sheet as before.
    val twoPane = LocalConfiguration.current.screenWidthDp >= DeskMetrics.TWO_PANE_DP

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    val toTop: () -> Unit = {
        scope.launch { list.scrollToItem(0) }
        scrollBehavior.state.heightOffset = 0f
    }
    /** A filter picked: the list starts at its top once the new rows are in (the next measure). */
    val pick: (ExploreList.Filter) -> Unit = { f ->
        if (f.ordinal != filterIndex) {
            filterIndex = f.ordinal
            list.requestScrollToItem(0)
        }
    }
    val closeSearch: () -> Unit = {
        searching = false
        query = ""
    }
    // Search open: Back clears what was typed first, then closes it (One UI's CLEAR_DISMISS, kept).
    BackHandler(enabled = searching) { if (query.isNotEmpty()) query = "" else closeSearch() }

    // ── What the page shows ──
    val all = state.all
    val q = query.trim()
    val split = remember(all, filter, q) { all?.let { ExploreList.split(it, filter, q) } }

    // Side by side the pane is never empty while the list isn't: the first addon stands in it until
    // one is picked ("No addon open" beside a full list was half a screen of nothing). Not a saved
    // pick: narrower, nothing comes up as a sheet by itself.
    val paneId = detailsId ?: split?.let { it.official.firstOrNull() ?: it.community.firstOrNull() }?.addon?.manifest?.id

    // The open sheet's addon gone (the lists came back without it) or the lists failed: closed.
    LaunchedEffect(all, state.failed, detailsId) {
        val id = detailsId ?: return@LaunchedEffect
        if (state.failed || (all != null && all.none { it.addon.manifest.id == id })) detailsId = null
    }

    // The browse pages' colours, as Discover: surface at rest, surfaceContainer once the bar is
    // lifted, so going between the browse pages never changes the page's shade (it was
    // Settings' surfaceContainer, a lighter brown than Discover). The grouped rows stay on
    // surfaceBright (settingsRowColors), a clear tone above the page.
    //
    // Lumora light (round 2 critics: a cold neutral near-black page with none of the light, next to
    // Discover's and Search's warm field): with Living art on, the page is the field's own base
    // (the activity's LumenHost page roles: the title's when one is shown, else the warm graphite
    // the other browse pages sit on) with a soft glow of its mid tone from the top, painted once
    // (a static gradient: no field drift, nothing per frame). The bar is clear at rest over it.
    // Settings › Stremio addons (the page that opens this one) paints the same ([AddonsScreen]).
    val pageBrush = rememberAddonsPageBrush()
    val rest = if (pageBrush != null) Color.Transparent else cs.surface
    // Lifted: the page light's top colour, as SettingsPage's bar (Stremio addons), so the two
    // pages' bars collapse into the same band; Living art off: surfaceContainer.
    val scrolled = com.fahadali.lumora.ui.m3e.rememberLumoraPageLight()?.top ?: cs.surfaceContainer
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val barState = scrollBehavior.state
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .then(if (pageBrush != null) Modifier.background(pageBrush) else Modifier)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = rest,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // The bar and the filter row read as one bar: the row takes the bar's colour as it
            // collapses, and the search field's band follows the same lerp (LumoraTopAppBar's
            // search slot), so with search open the row is still the page's surface at rest: the
            // surfaceContainerHigh chips keep their clear tonal step and the band never ends in a
            // flat lighter step above the results (round 3: a fixed surfaceContainer band there
            // swallowed the unselected chips).
            //
            // Unfolded, the back, the title, the search and the chips sit in the list's own centred
            // column ([COLUMN_MAX]), so the header starts where the rows start (round 3 critics: the
            // header pinned to the screen's edge ~280px left of a centred list read as broken). The
            // band is drawn here across the whole width; the bar itself draws nothing (clear at both
            // ends), so it never paints a narrower block of its own inside the band. Side by side
            // there is no centred column: the panes fill the window and the header with them.
            Box(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(com.fahadali.lumora.ui.m3e.components.barBand(rest, scrolled, FastOutLinearInEasing.transform(barState.collapsedFraction)))
                    }
                    .windowInsetsPadding(horizontal),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.widthIn(max = if (twoPane) Dp.Unspecified else COLUMN_MAX).fillMaxWidth()) {
                    Box {
                        LumoraTopAppBar(
                            title = stringResource(R.string.r2acc_explore_title),
                            scrollBehavior = scrollBehavior,
                            onBack = actions.onBack,
                            actions = {
                                // The bar draws the actions' tonal pill itself (the back button's colours):
                                // a plain IconButton in it, as every other bar's actions. A tonal circle of
                                // its own here drew a second circle over the pill (round 2 critics).
                                IconButton(onClick = { searching = true }, shapes = IconButtonDefaults.shapes()) {
                                    Icon(LumoraIcons.search, contentDescription = stringResource(R.string.search))
                                }
                            },
                            search = if (searching) {
                                {
                                    LumoraTopAppBarSearch(
                                        query = query,
                                        onQueryChange = { query = it },
                                        onClose = closeSearch,
                                        placeholder = stringResource(R.string.m3e_explore_search_hint),
                                    )
                                }
                            } else null,
                            onTitleTap = toTop,
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        )
                    }
                    // The band under the chips is surface at rest and surfaceContainer once lifted (search
                    // open or not), as Discover's: the kit's surfaceContainerHigh chips stay a tone above
                    // it, the same chips as Discover's.
                    FilterChips(filter, pick, Modifier)
                }
            }
        },
    ) { padding ->
        // The Scaffold's padding as a modifier (read while laying out, after the bar is measured).
        Row(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(horizontal),
        ) {
            Box(
                Modifier.weight(1f).fillMaxHeight(),
                contentAlignment = Alignment.TopCenter,
            ) {
                when {
                    all == null && !state.failed -> Message {
                        val loading = stringResource(R.string.m3e_explore_loading)
                        LumoraLoading(Modifier.semantics { contentDescription = loading })
                    }
                    all == null -> Message {
                        LumoraEmptyState(
                            icon = LumoraIcons.offline,
                            title = stringResource(R.string.r2acc_load_failed),
                            body = stringResource(R.string.r2acc_load_failed_hint),
                            action = stringResource(R.string.r2acc_try_again) to actions.onRetry,
                        )
                    }
                    split == null || split.isEmpty -> Message {
                        when {
                            q.isNotBlank() && filter == ExploreList.Filter.ALL -> LumoraEmptyState(
                                icon = LumoraIcons.search,
                                title = stringResource(R.string.r2acc_no_match),
                                body = stringResource(R.string.r2acc_no_match_hint),
                            )
                            filter != ExploreList.Filter.ALL -> LumoraEmptyState(
                                icon = LumoraIcons.search,
                                title = stringResource(R.string.r2acc_no_match),
                                body = stringResource(R.string.r2acc_no_match_filter_hint, filterLabel(filter)),
                                action = stringResource(R.string.r2acc_show_all) to { pick(ExploreList.Filter.ALL) },
                            )
                            // Both lists answered with nothing this app can use: nothing to try again.
                            else -> LumoraEmptyState(
                                icon = LumoraIcons.empty,
                                title = stringResource(R.string.r2acc_empty),
                                body = stringResource(R.string.r3_lists_explore_empty_hint),
                            )
                        }
                    }
                    else -> AddonList(
                        split, state, list,
                        onOpen = { detailsId = it.addon.manifest.id },
                        actions,
                        selectedId = if (twoPane) paneId else null,
                    )
                }
            }
            // Side by side (the open Fold): the addon's details stand beside the list instead of
            // coming up as a sheet over it. The list keeps its place and its scroll.
            if (twoPane) {
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val shown = paneId?.let { id -> all?.firstOrNull { it.addon.manifest.id == id } }
                    if (shown == null) {
                        Message {
                            LumoraEmptyState(
                                icon = LumoraIcons.info,
                                title = stringResource(R.string.r2acc_pane_empty),
                                body = stringResource(R.string.r2acc_pane_empty_hint),
                            )
                        }
                    } else {
                        DetailsPane(
                            e = shown,
                            action = ExploreList.action(shown, state.installedIds),
                            busy = shown.addon.manifestUrl in state.busyUrls,
                            signedIn = state.signedIn,
                            onInstall = { actions.onInstall(shown) },
                            onConfigure = { actions.onConfigure(shown) },
                        )
                    }
                }
            }
        }
    }

    // The open sheet (made again after a fold, once the lists are back). Side by side it never
    // opens: the same addon stands in the pane.
    val open = detailsId?.takeIf { !twoPane }?.let { id -> all?.firstOrNull { it.addon.manifest.id == id } }
    if (open != null) {
        DetailsSheet(
            e = open,
            action = ExploreList.action(open, state.installedIds),
            busy = open.addon.manifestUrl in state.busyUrls,
            signedIn = state.signedIn,
            onDismiss = { detailsId = null },
            onInstall = { actions.onInstall(open) },
            onConfigure = { actions.onConfigure(open) },
        )
    }
}

/** A message in the middle of the page, above the navigation bar and the keyboard. */
@Composable
private fun Message(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * The filter chips, one line that scrolls sideways when it doesn't fit. They start at the bar's own
 * inset, under the back button and the title (as Discover's); unfolded, the whole header (bar and
 * chips) shares the list's centred column, so nothing is a block apart (round 2 and 3 critics).
 */
@Composable
private fun FilterChips(selected: ExploreList.Filter, onPick: (ExploreList.Filter) -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // On the addon page light (a warm deep base with its glow) the kit's surfaceContainerHigh
            // chip sat one invisible step above the page (round 1 critics: near-black on near-black).
            // Here the chips take the next tones up: unset on surfaceContainerHighest, the set chip's
            // tonal accent over surfaceBright, so both read as chips. Living art off (plain surface):
            // the kit's own colours.
            val cs = MaterialTheme.colorScheme
            val lifted = if (rememberAddonsPageBrush() != null) {
                cs.copy(surfaceContainerHigh = cs.surfaceContainerHighest, surfaceContainerHighest = com.fahadali.lumora.ui.m3e.settings.settingsCardOf(cs))
            } else cs
            MaterialTheme(colorScheme = lifted, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, motionScheme = MaterialTheme.motionScheme) {
                for (f in ExploreList.Filter.entries) {
                    LumoraFilterChip(selected = f == selected, onClick = { onPick(f) }, label = filterLabel(f))
                }
            }
        }
    }
}

@Composable
private fun filterLabel(f: ExploreList.Filter): String = stringResource(
    when (f) {
        ExploreList.Filter.ALL -> R.string.r2acc_filter_all
        ExploreList.Filter.SOURCES -> R.string.r2acc_filter_sources
        ExploreList.Filter.CATALOGS -> R.string.r2acc_filter_catalogs
        ExploreList.Filter.SUBTITLES -> R.string.r2acc_filter_subtitles
    }
)

/** Official, then Community (each in Stremio's order), then the note about community addons. */
@Composable
private fun AddonList(
    split: ExploreList.Split,
    state: ExploreState,
    list: androidx.compose.foundation.lazy.LazyListState,
    onOpen: (ExploreAddon) -> Unit,
    actions: ExploreActions,
    /** Side by side: the addon whose details stand in the pane (its row wears the selected container). */
    selectedId: String? = null,
) {
    val density = LocalDensity.current
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime)
    val padding = remember(bottom, density) { ListPadding(bottom, density) }
    val official = stringResource(R.string.r2acc_group_official)
    val community = stringResource(R.string.r2acc_group_community)
    val note = stringResource(R.string.r2acc_note_community)
    LazyColumn(
        modifier = Modifier.fillMaxHeight().widthIn(max = COLUMN_MAX).fillMaxWidth(),
        state = list,
        contentPadding = padding,
    ) {
        fun group(name: String, key: String, rows: List<ExploreAddon>, top: Dp) {
            if (rows.isEmpty()) return
            item(key = "h:$key", contentType = "header") { LumoraSubheader(name, top = top) }
            itemsIndexed(rows, key = { _, e -> "$key:" + e.addon.manifest.id }, contentType = { _, _ -> "addon" }) { i, e ->
                AddonRow(
                    e = e,
                    index = i,
                    count = rows.size,
                    action = ExploreList.action(e, state.installedIds),
                    busy = e.addon.manifestUrl in state.busyUrls,
                    onOpen = { onOpen(e) },
                    onInstall = { actions.onInstall(e) },
                    onConfigure = { actions.onConfigure(e) },
                    selected = e.addon.manifest.id == selectedId,
                )
            }
        }
        group(official, "official", split.official, top = 8.dp)
        group(community, "community", split.community, top = if (split.official.isEmpty()) 8.dp else 20.dp)
        if (split.community.isNotEmpty()) {
            item(key = "note", contentType = "note") {
                Text(
                    note,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The list's padding: 16dp at the sides, 0 at the top (the first subheader has its own), the
 * navigation bar or the keyboard plus 24dp at the bottom. Read when the list is measured (the
 * keyboard's rise is layout, not composition).
 */
private class ListPadding(private val bottom: WindowInsets, private val density: Density) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateTopPadding(): Dp = 0.dp
    override fun calculateBottomPadding(): Dp = 24.dp + with(density) { bottom.getBottom(this).toDp() }
}

/** One addon: its tile, name and two lines, and its button. A tap anywhere else: the details. */
@Composable
private fun AddonRow(
    e: ExploreAddon,
    index: Int,
    count: Int,
    action: ExploreList.Action,
    busy: Boolean,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
    onConfigure: () -> Unit,
    selected: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val m = e.addon.manifest
    val name = remember(m.name) { Stremio.decodeEntities(m.name) }
    val kinds = kindsLine(e)
    val about = remember(m.description, kinds) { ExploreList.plainText(m.description, keepLines = false) ?: kinds }
    LumoraSegmentedItem(
        index = index,
        count = count,
        onClick = onOpen,
        colors = settingsRowColors(if (selected) cs.secondaryContainer else Color.Unspecified),
        leading = { AddonTile(m.logo, name, ROW_TILE) },
        trailing = { RowAction(name, action, busy, onInstall, onConfigure) },
    ) {
        Column {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Up to two lines, sized to the text: a reserved empty second line left a band under
            // one-line descriptions with the tile and the button pinned to the top of a row taller
            // than its content (round 3 critics). A short row is now a two-line item, which M3
            // centres (tile, text and button on one axis); a long one keeps its top alignment.
            Text(
                about,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The addon's logo on an app-icon tile (the scheme's tonal container, ~32% corners), fitted with a
 * margin. While it loads, and when there is none or it fails (asked again the next time the row is
 * composed): the addon's monogram in white on its OWN colour pair (its name's hash, as a title
 * with no picture: lumoraTitleBrush), so a list of addons without logos is not a wall of identical
 * grey glyphs. Through the app's Coil loader, at the tile's size.
 */
@Composable
internal fun AddonTile(logo: String?, name: String, size: Dp) {
    val cs = MaterialTheme.colorScheme
    val url = remember(logo) { logo?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) } }
    val inner = size * TILE_LOGO_SHARE
    val px = with(LocalDensity.current) { inner.roundToPx() }
    val bitmap = rememberArt(url, px, px)
    val shape = RoundedCornerShape(size * TILE_CORNER_SHARE)
    if (bitmap != null) {
        Box(
            Modifier
                .size(size)
                .clip(shape)
                .background(cs.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Image(bitmap, contentDescription = null, modifier = Modifier.size(inner), contentScale = ContentScale.Fit)
        }
    } else {
        val brush = remember(name) { lumoraTitleBrush(name) }
        val monogram = remember(name) { ChannelLogo.initials(name).take(2) }
        val density = LocalDensity.current
        Box(
            Modifier
                .size(size)
                .clip(shape)
                .background(brush),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                monogram,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = with(density) { (size * 0.38f).toSp() },
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
            )
        }
    }
}

/**
 * A row's action, one 40dp icon slot for every state (it never moves the text beside it, and the
 * trailing column lines up; a text pill of the widest label took ~110dp of a 384dp row and cut the
 * description to two short lines): Install (a tonal icon button with +), Configure (tonal, the
 * gear), Installing (a small LoadingIndicator), Installed (a quiet tick in primary that does
 * nothing). The filled, haloed button is the details sheet's main action only. Read out with the
 * addon's name.
 */
@Composable
private fun RowAction(
    name: String,
    action: ExploreList.Action,
    busy: Boolean,
    onInstall: () -> Unit,
    onConfigure: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val label = stringResource(
        when {
            busy -> R.string.addon_installing
            action == ExploreList.Action.INSTALLED -> R.string.r2acc_installed
            action == ExploreList.Action.CONFIGURE -> R.string.addon_configure
            else -> R.string.addon_install
        }
    )
    val cd = stringResource(R.string.r2acc_action_cd, label, name)
    val slot = Modifier.size(ROW_ACTION)
    when {
        busy -> Box(slot.semantics { contentDescription = cd }, contentAlignment = Alignment.Center) {
            LoadingIndicator(Modifier.size(ROW_ACTION_ICON + 4.dp))
        }
        // Installed: the same tonal circle as + and the gear (one family of row actions), with the
        // tick; it does nothing (round 5: a loose tick read as a different control).
        action == ExploreList.Action.INSTALLED -> Box(
            Modifier
                .size(ROW_ACTION_INSTALLED)
                .clip(CircleShape)
                .background(cs.secondaryContainer)
                .semantics { contentDescription = cd },
            contentAlignment = Alignment.Center,
        ) {
            Icon(LumoraIcons.check, contentDescription = null, tint = cs.onSecondaryContainer, modifier = Modifier.size(ROW_ACTION_ICON))
        }
        else -> {
            val configure = action == ExploreList.Action.CONFIGURE
            FilledTonalIconButton(
                onClick = if (configure) onConfigure else onInstall,
                shapes = IconButtonDefaults.shapes(),
                modifier = slot,
            ) {
                Icon(
                    if (configure) LumoraIcons.configure else LumoraIcons.add,
                    contentDescription = cd,
                    modifier = Modifier.size(ROW_ACTION_ICON),
                )
            }
        }
    }
}

/** "Streams, subtitles" (under "Provides"): what it has, when it says nothing about itself. */
@Composable
private fun kindsLine(e: ExploreAddon): String {
    val names = mapOf(
        ExploreAddon.KIND_SOURCES to stringResource(R.string.res_stream),
        ExploreAddon.KIND_CATALOGS to stringResource(R.string.res_catalog),
        ExploreAddon.KIND_SUBTITLES to stringResource(R.string.res_subtitles),
        ExploreAddon.KIND_METADATA to stringResource(R.string.res_meta),
    )
    return e.kinds.mapNotNull { names[it] }.joinToString(", ").replaceFirstChar { it.uppercase(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]) }
}

/** "Films, series" (under "For", the types this app shows), or null. */
@Composable
private fun typesLine(e: ExploreAddon): String? {
    val names = mapOf(
        Stremio.TYPE_MOVIE to stringResource(R.string.r2acc_type_movie),
        Stremio.TYPE_SERIES to stringResource(R.string.r2acc_type_series),
        Stremio.TYPE_TV to stringResource(R.string.r2acc_type_tv),
        Stremio.TYPE_CHANNEL to stringResource(R.string.r2acc_type_channel),
    )
    val shown = e.addon.manifest.types.mapNotNull { names[it] }.distinct()
    if (shown.isEmpty()) return null
    return shown.joinToString(", ").replaceFirstChar { it.uppercase(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]) }
}

/**
 * The details in an M3 modal sheet: the tile, the name and "Version 1.2 · Official", what it
 * provides and the types it is for, the whole description (its lines kept), the notes (installed
 * here; set up on its own site first; signed in: it reaches the Stremio account too), then the
 * row's action: Install (with Configure beside it when it can be set up first), Configure, or
 * Close when it is installed. The sheet goes down, then the action runs.
 */
@Composable
private fun DetailsSheet(
    e: ExploreAddon,
    action: ExploreList.Action,
    busy: Boolean,
    signedIn: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onConfigure: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val after: (() -> Unit) -> Unit = { run ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            run()
        }
    }
    // The kit's sheet look (LumoraSheetDefaults, as ChoiceSheet and Add playlist): the page behind
    // dimmed as under the form dialogs (50-80%, not M3's light 32%: the addon rows behind stayed
    // readable and competed with the sheet, round 4 critics), the sheet a raised
    // surfaceContainerHigh, its fact circles one tone up again (the sheet's row colour).
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LumoraSheetDefaults.containerColor(),
        contentColor = cs.onSurface,
        scrimColor = LumoraSheetDefaults.scrimColor(),
    ) {
        // 8dp + the kit's sheet foot (the nav bar, at least 16dp): the buttons clear the gesture
        // handle; never less than the 24dp it had before.
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        ) {
            DetailsBody(e, action, busy, signedIn, after, onInstall, onConfigure, inSheet = true)
        }
    }
}

/**
 * The same details beside the list (side by side, the open Fold): no sheet, no scrim and no handle,
 * and its buttons act in place — the pane stays open on the addon, which is still in the list.
 */
@Composable
private fun DetailsPane(
    e: ExploreAddon,
    action: ExploreList.Action,
    busy: Boolean,
    signedIn: Boolean,
    onInstall: () -> Unit,
    onConfigure: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
    ) {
        DetailsBody(e, action, busy, signedIn, after = { it() }, onInstall, onConfigure, inSheet = false)
    }
}

/**
 * What the details say, in the sheet or in the pane: the addon's tile and name, its facts, its
 * description, the notes and its buttons. [after] closes the sheet before an action runs (in the
 * pane it simply runs it).
 */
@Composable
private fun DetailsBody(
    e: ExploreAddon,
    action: ExploreList.Action,
    busy: Boolean,
    signedIn: Boolean,
    after: (() -> Unit) -> Unit,
    onInstall: () -> Unit,
    onConfigure: () -> Unit,
    inSheet: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val m = e.addon.manifest
    val name = remember(m.name) { Stremio.decodeEntities(m.name) }
    val description = remember(m.description) { ExploreList.plainText(m.description, keepLines = true) }
    val meta = listOfNotNull(
        m.version.takeIf { it.isNotBlank() }?.let { stringResource(R.string.r2acc_details_version, it) },
        stringResource(if (e.official) R.string.r2acc_details_official else R.string.r2acc_details_community),
    ).joinToString(" · ")
    val kinds = kindsLine(e)
    val types = typesLine(e)
    Row(verticalAlignment = Alignment.CenterVertically) {
        AddonTile(m.logo, name, SHEET_TILE)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.sheetTitle,
                color = cs.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(2.dp))
            Text(meta, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
    // The facts as icon rows (a glyph, labelSmall over bodyMedium), then the description
    // below them in bodyMedium: the facts lead, the long text doesn't shout over them.
    Spacer(Modifier.height(20.dp))
    Fact(Icons.Rounded.Category, stringResource(R.string.r2acc_details_provides_label), kinds)
    if (types != null) Fact(LumoraIcons.movie, stringResource(R.string.r2acc_details_for_label), types)
    if (description != null) {
        Spacer(Modifier.height(4.dp))
        Text(description, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
    when (action) {
        ExploreList.Action.INSTALLED -> Note(LumoraIcons.check, stringResource(R.string.r2acc_details_installed))
        ExploreList.Action.CONFIGURE -> Note(LumoraIcons.info, stringResource(R.string.r2acc_details_configure_note))
        ExploreList.Action.INSTALL -> Unit
    }
    // Signed in, an install reaches the real Stremio account: said before it happens.
    if (action != ExploreList.Action.INSTALLED && signedIn) {
        Note(LumoraIcons.info, stringResource(R.string.r2acc_details_account_note))
    }
    Spacer(Modifier.height(24.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            busy -> SheetButton(stringResource(R.string.addon_installing), enabled = false) {}
            // Close belongs to the sheet; the pane has nothing to close (the addon stays shown).
            action == ExploreList.Action.INSTALLED ->
                if (inSheet) SheetButton(stringResource(R.string.close)) { after {} } else Unit
            action == ExploreList.Action.CONFIGURE -> MainAction(stringResource(R.string.addon_configure)) { after(onConfigure) }
            else -> {
                // It works as it is, and can be set up first too.
                if (e.configurable) SheetButton(stringResource(R.string.addon_configure)) { after(onConfigure) }
                MainAction(stringResource(R.string.addon_install)) { after(onInstall) }
            }
        }
    }
    if (inSheet) LumoraSheetBottom()
}

/**
 * A fact in the sheet as an icon row: its glyph on a 40dp tonal circle, then its label (labelSmall,
 * onSurfaceVariant) over its value (bodyMedium, onSurface).
 */
@Composable
private fun Fact(icon: ImageVector, label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(LumoraSheetDefaults.rowColor()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
        }
    }
}

/** A note in the sheet: a small glyph in the scheme's primary beside the line. */
@Composable
private fun Note(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(top = 1.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** The sheet's second action: a tonal M3E button, medium. */
@Composable
private fun RowScope.SheetButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val h = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapesFor(h),
        contentPadding = ButtonDefaults.contentPaddingFor(h),
        modifier = Modifier.weight(1f).height(h),
    ) {
        Text(label, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The sheet's main action: a filled M3E button with Lumora's halo (lit at rest, brighter pressed). */
@Composable
private fun RowScope.MainAction(label: String, onClick: () -> Unit) {
    val h = ButtonDefaults.MediumContainerHeight
    val shapes = ButtonDefaults.shapesFor(h)
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        shapes = shapes,
        interactionSource = press,
        contentPadding = ButtonDefaults.contentPaddingFor(h),
        modifier = Modifier
            .weight(1f)
            .height(h)
            .lumoraGlow(shapes.shape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false),
    ) {
        Text(label, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Unfolded: the page's readable column (the old page's ~640dp). */
private val COLUMN_MAX = 640.dp

/** The row's app-icon tile and the sheet's. */
private val ROW_TILE = 44.dp
private val SHEET_TILE = 56.dp

/** The logo inside its tile (the rest is margin), and the tile's corner radius, as shares of its size. */
private const val TILE_LOGO_SHARE = 0.68f
private const val TILE_CORNER_SHARE = 0.32f

/** The row's action: a 40dp icon button (its touch target is still 48dp) and its glyph. */
private val ROW_ACTION = 40.dp
private val ROW_ACTION_ICON = 24.dp

/**
 * The installed tick's tonal circle: exactly the + / gear buttons' 40dp container (round 1 critics: a
 * 44dp tick read as a bigger, different control above the 40dp + and gear); the secondaryContainer
 * fill and the tick tell the state, not the size.
 */
private val ROW_ACTION_INSTALLED = ROW_ACTION
