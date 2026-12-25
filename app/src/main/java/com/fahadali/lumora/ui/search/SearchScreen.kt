@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.fahadali.lumora.ui.search

import com.fahadali.lumora.ui.common.tapHeard
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import com.fahadali.lumora.ui.m3e.rememberListScrolling
import com.fahadali.lumora.ui.m3e.components.lumoraTopEdgeFade
import com.fahadali.lumora.ui.m3e.components.posterGridSpec
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeader
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeaderTextAction
import com.fahadali.lumora.ui.m3e.components.FittedPosterGridBox
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.ui.m3e.LumoraTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ProgrammeMatch
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.m3e.components.ChoiceDialog
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraChannelStyle
import com.fahadali.lumora.ui.m3e.components.LumoraChannelTile
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.tileBounds
import com.fahadali.lumora.ui.m3e.components.MoodChips
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.ChoiceSheet
import com.fahadali.lumora.ui.m3e.components.LumoraAnchoredMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraMenuEntry
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraRankedTile
import com.fahadali.lumora.ui.m3e.components.LumoraTagChip
import kotlin.math.roundToInt

/** The page's sizes for the width it has (the desk's left pane on an unfolded Main). */
internal class SearchMetrics(val widthDp: Int) {
    val inset: Dp = CineSizes.insetDp(widthDp).dp
    /**
     * The kit's poster grid over the page inset (3 columns on the cover screen, 5 unfolded). The
     * grids fit it to the width they really have (FittedPosterGridBox: beside the rail it is less
     * than the screen's); that fitted tile's width is what a poster is decoded at (about 112dp on the
     * cover screen, not the kit's 160dp default) and its picture height is every column's (one
     * baseline per row).
     */
    val grid = posterGridSpec(widthDp, CineSizes.insetDp(widthDp))
    /** The kit's poster columns over the page inset (3 on the cover screen, 5 unfolded). */
    val columns: Int = grid.columns
}

/**
 * Search (docs/M3E_MIGRATION.md 5), Material 3 Expressive. The field is the shell's M3E search bar
 * (SearchPill, floating over this page); everything else is here:
 *
 *  - Idle: "Find something." (displaySmall) over the field, which sits lowered under it (the
 *    field's lift); MOODS with the mood toggle chips (a Stremio profile); the Type / Genre / Year
 *    filter chips with their dropdown menus; then the idle column: Recent (list items, × each,
 *    Clear), Popular right now (a ranked list), Browse by genre (assist chips), or on Live TV the
 *    channels watched last.
 *  - Typing: the field at its usual place, everything under it rising with it (one spatial spring,
 *    the same the field uses); results as a poster grid (the person card first) or, on Live TV,
 *    M3 list items ("On now & next" first); a wavy line under the chips while addons answer.
 *  - A mood picked: its titles in the idle column's place. A pasted link: one card.
 *
 * The page has no background of its own with Living art on (the breathing field shows through).
 */
@Composable
internal fun SearchScreen(ui: SearchUi, host: SearchHost) {
    // The title is the theme here too: with no title palette on the page (the neutral graphite
    // scheme read as a flat grey-brown page next to Home), the page takes Popular's #1 title's
    // colours. The same LumoraTheme always wraps the page (no branch: nothing is composed again).
    LumoraTheme(seed = rememberSearchSeed(ui, host)) { SearchPage(ui, host) }
}

/**
 * The seed for Search's scheme when the LumenHost has no title palette (null: follow the host as
 * usual): the top Popular title's palette, from PaletteStore's memory at once, else asked once
 * per title from Coil's cache (network disabled) a moment after the page is up, never on a first frame.
 *
 * Once known, that palette is also shown on the activity's LumenHost with the page ([page], the
 * Search fragment) as its owner: the fragment takes it as the page's light (its breathing field and
 * the bar's selected pill follow, as they do for any title palette), and clears it when the page is
 * hidden (B.8). Round 2 critics: the scheme alone left a flat graphite page with a grey tab pill.
 */
@Composable
private fun rememberSearchSeed(ui: SearchUi, page: SearchHost): androidx.compose.ui.graphics.Color? {
    val ctx = LocalContext.current
    val host = remember(ctx) { com.fahadali.lumora.ui.lumen.Lumen.activityOf(ctx)?.let { com.fahadali.lumora.ui.lumen.LumenHost.of(it) } }
    val palette = host?.palette?.collectAsStateWithLifecycle()?.value
    val noArt = palette == null || palette.source == com.fahadali.lumora.ui.lumen.ArtPalette.Source.SYSTEM
    if (!ui.livingArt || !noArt) return null
    val top = ui.idle.popular.firstOrNull()?.ch ?: return null
    val key = remember(top.url) { com.fahadali.lumora.ui.lumen.PaletteStore.keyFor(top.url) }
    val seed by produceState(
        initialValue = com.fahadali.lumora.ui.lumen.PaletteStore.cached(key),
        key1 = key,
    ) {
        if (value == null) {
            kotlinx.coroutines.delay(SEED_ASK_DELAY_MS)
            value = com.fahadali.lumora.ui.lumen.PaletteStore.of(
                ctx, key,
                backdrop = com.fahadali.lumora.data.stremio.TitleArt.backdrop(top.url),
                poster = top.logo,
            )
        }
        // The page's light too (see above): only while the page is on show, after the first frame.
        val p = value ?: return@produceState
        kotlinx.coroutines.yield()
        val shown = (page as? androidx.fragment.app.Fragment)?.let { it.isAdded && !it.isHidden } ?: false
        if (shown) host?.show(p, owner = page, animate = true)
    }
    return seed?.art?.accent?.let { androidx.compose.ui.graphics.Color(it) }
}

private const val SEED_ASK_DELAY_MS = 800L

/** The title's room at its end for the profile avatar on the strip's line (52dp and a gap). */
private val AVATAR_ROOM = 64.dp

/**
 * Discover's drop-down chips (DiscoverScreen's DropChip): the kit's ONE chip
 * ([LumoraFilterChip] with `dropDown`, round as Search's), nothing of its own any more (round 1
 * critics: this page copy had no tick, so a value in use read one way here and another on Library
 * and the title page). A value in use is the kit's tonal fill with the tick; the drop-down arrow at
 * its end unless [trailingIcon] says otherwise. Unset chips sit on surfaceContainer (Discover's
 * lifted bar is a step under it). New callers use [LumoraFilterChip] directly.
 */
@Composable
internal fun LumoraDropChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
    colors: androidx.compose.material3.SelectableChipColors =
        LumoraChipDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
) {
    LumoraFilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        dropDown = true,
        enabled = enabled,
        colors = colors,
        pill = true,
        trailingIcon = trailingIcon,
    )
}

@Composable
private fun SearchPage(ui: SearchUi, host: SearchHost) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val widthDp = remember(config) { DeskMetrics.widthDp(ctx) }
    val m = remember(widthDp) { SearchMetrics(widthDp) }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // The stack under the field: moved by the field's lift plus the dial's block (a placement:
    // the rows inside are never composed again for it).
    val lift = remember { Animatable(ui.liftPx.toFloat()) }
    LaunchedEffect(ui.liftPx) {
        val to = ui.liftPx.toFloat()
        if (ui.instant) lift.snapTo(to) else lift.animateTo(to, spatial)
    }
    val dialTarget = if (ui.dialShown) 1f else 0f
    val dialRoom = remember { Animatable(dialTarget) }
    LaunchedEffect(dialTarget) {
        if (ui.instant) dialRoom.snapTo(dialTarget) else dialRoom.animateTo(dialTarget, spatial)
    }
    val dialAlphaTarget = if (ui.dialShown) ui.dialAlpha else 0f
    val dialAlpha = remember { Animatable(dialAlphaTarget) }
    LaunchedEffect(dialAlphaTarget) {
        if (ui.instant) dialAlpha.snapTo(dialAlphaTarget) else dialAlpha.animateTo(dialAlphaTarget, effects)
    }
    var moodsPx by remember { mutableIntStateOf(0) }
    val idle = ui.mode == SearchMoods.Mode.IDLE
    // The title is up while the page is idle and its header open: scrolling the idle column
    // collapses it (the field rises to its usual place, MOODS goes; SearchFragment.onIdleCollapsed).
    val titleShown = idle && ui.liftPx > 0
    val titleAlpha = remember { Animatable(if (titleShown) 1f else 0f) }
    LaunchedEffect(titleShown) {
        val to = if (titleShown) 1f else 0f
        if (ui.instant) titleAlpha.snapTo(to) else titleAlpha.animateTo(to, if (titleShown) effects else fast)
    }
    val gapPx = with(density) { FILTERS_GAP.roundToPx() }

    // The profile avatar stays on the strip's line while the field is lowered under the title (round
    // 3 critics: it vanished on Search, the one tab without it); the field rising takes it away.
    val activity = remember(ctx) { com.fahadali.lumora.ui.lumen.Lumen.activityOf(ctx) }
    val lowered = idle && ui.liftPx > 0
    LaunchedEffect(lowered) {
        // A page that settles at once (its first look, a restore) has no field animation to wait for.
        activity?.let { com.fahadali.lumora.ui.main.ShellTopStrip.of(it)?.setSearchAvatar(lowered, instant = ui.instant) }
    }
    DisposableEffect(activity) {
        onDispose { activity?.let { com.fahadali.lumora.ui.main.ShellTopStrip.of(it)?.setSearchAvatar(false) } }
    }
    // Whose search this is, under the title, as Library and Live TV say whose page it is.
    val profiles = remember(activity) {
        (activity as? com.fahadali.lumora.ui.main.MainActivity)?.let { a -> runCatching { a.activePlaylist }.getOrNull() }
    }
    // Only once there are several to tell apart, as Library.
    val several = remember(activity) { activity?.let { (it.applicationContext as com.fahadali.lumora.LumoraApp).repository.observePlaylists() } }
        ?.collectAsStateWithLifecycle(initialValue = emptyList())?.value.orEmpty().size > 1
    val profileName = profiles?.collectAsStateWithLifecycle()?.value?.name?.takeIf { it.isNotBlank() && several }
    // The shell's top protection (MainActivity.onOwnTitle, as Live TV): its resting fade ends above
    // "Find something." (round 3 critics: the fade ran over the heading, each glyph going from
    // #9b8e82 at its top to #d9cdc4 at its foot, a muddy gradient beside Discover's flat title).
    ReportOwnTitle(ui, host, activity)

    Box(Modifier.fillMaxSize().tapHeard().then(if (ui.livingArt) Modifier else Modifier.background(cs.surface))) {
        // "Find something." and whose search it is: 4dp under the field's usual top, on the page
        // inset, clear of the avatar at the end (the kit's page header: Library, Live TV). The
        // field lowers under both (their measured height). Read out only while idle.
        Column(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, ui.fieldTopPx + (SearchR2.IDLE_TITLE_OFFSET_DP * density.density).roundToInt()) }
                .padding(start = m.inset, end = m.inset + AVATAR_ROOM)
                .onSizeChanged { host.onTitleHeight(it.height) }
                .graphicsLayer { alpha = titleAlpha.value }
                .then(if (titleShown) Modifier else Modifier.clearAndSetSemantics { }),
        ) {
            Text(
                stringResource(R.string.cine_search_title),
                // The kit's large page title (LumoraTopAppBar, Library, Live TV, the guide): displaySmall
                // SemiBold, so a page's name keeps one weight from tab to tab (round 3: Search's was light).
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            profileName?.let { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // Everything under the field: the filter chips, the progress line and the results. Its top
        // is the field's bottom edge + 16dp, moved down by the lift and the dial; it ends on the
        // screen's bottom however far it is moved.
        Column(
            Modifier
                .fillMaxSize()
                .layout { measurable, c ->
                    val top = (ui.fieldBottomPx + gapPx + lift.value + moodsPx * dialRoom.value).roundToInt().coerceAtLeast(0)
                    val h = (c.maxHeight - top).coerceAtLeast(0)
                    val p = measurable.measure(c.copy(minHeight = h, maxHeight = h))
                    layout(c.maxWidth, c.maxHeight) { p.place(0, top) }
                },
        ) {
            if (ui.filtersShown && ui.link == null) FilterRow(ui, host, m)
            // A newer query or an addon still being asked: keeps its room while hidden.
            Box(Modifier.fillMaxWidth().height(PROGRESS_ROOM).padding(horizontal = m.inset), contentAlignment = Alignment.Center) {
                if (ui.progress && ui.link == null) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            // Results scrolled under the chips leave through a soft fade, never a hard cut. W5: the
            // ramp is a layer bounded to the 20dp strip (lumoraTopEdgeFade), never the whole results
            // area offscreen; at rest (nothing scrolled) nothing extra is drawn. Whether a list has
            // left its top is followed outside composition (the page never recomposes for it) and
            // the fade's amount is read in draw.
            val edge = remember { Animatable(0f) }
            LaunchedEffect(ui) {
                snapshotFlow {
                    (ui.idleShown && ui.idleList.canScrollBackward) || (ui.gridShown && ui.grid.canScrollBackward) ||
                        (ui.listShown && ui.list.canScrollBackward) || (ui.moodShown && ui.moodGrid.canScrollBackward)
                }.collectLatest { scrolled -> edge.animateTo(if (scrolled) 1f else 0f, fast) }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .lumoraTopEdgeFade(RESULTS_EDGE_FADE) { edge.value },
            ) { Results(ui, host, m) }
        }

        // MOODS and the mood chips, under the field and moving with it (over the stack, which is
        // moved below them). Composed while shown or still fading out: decided once per change
        // (the fade's alpha itself is read in the layer, never in composition).
        val dialVisible by remember(ui) { derivedStateOf { ui.dialShown || dialAlpha.value > 0f } }
        if (dialVisible) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, ui.fieldBottomPx + lift.value.roundToInt()) }
                    .onSizeChanged { moodsPx = it.height }
                    .graphicsLayer { alpha = dialAlpha.value }
                    .then(if (ui.dialShown) Modifier else Modifier.clearAndSetSemantics { }),
            ) {
                SectionHeader(stringResource(R.string.lumora_search_moods), m, top = MOODS_HEADER_TOP)
                MoodChips(ui.moods, onPick = { mood -> if (ui.dialShown) host.onMoodPick(mood) })
            }
        }

        LumoraSnackbarHost(
            ui.snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = with(density) { ui.barPadPx.toDp() } + 8.dp),
        )
        BackupDialog(ui)
    }
}

/**
 * Tells the shell where the idle title's top sits (window px: the page runs edge to edge, the title
 * [SearchR2.IDLE_TITLE_OFFSET_DP] under the field's usual top), so MainActivity.onOwnTitle ends the
 * resting fade above it. Always that spot, also while the title is folded away (the field then
 * covers that line, and the protection never jumps under a fading title). Nothing on this page goes
 * under the strip (the lists start under the field and clip), so the band stays out (0 scrolled).
 * Followed in a snapshotFlow (the page never recomposes for it); only a change is sent. The shell
 * keeps the report for the section and applies it whenever Search is the page on screen.
 */
@Composable
private fun ReportOwnTitle(ui: SearchUi, host: SearchHost, activity: android.app.Activity?) {
    val offsetPx = with(LocalDensity.current) { SearchR2.IDLE_TITLE_OFFSET_DP.dp.roundToPx() }
    LaunchedEffect(ui, host, activity, offsetPx) {
        val page = host as? androidx.fragment.app.Fragment ?: return@LaunchedEffect
        val shell = activity as? com.fahadali.lumora.ui.main.MainActivity ?: return@LaunchedEffect
        snapshotFlow { ui.fieldTopPx }
            .collect { top -> shell.onOwnTitle(page, top + offsetPx, 0) }
    }
}

// ── The filter row ──

@Composable
private fun FilterRow(ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    // Compact chips at their own width, as Discover's type / catalog / genre row (round 2 critics:
    // stretched half-width boxes read as exposed dropdown fields, a second control for the same
    // choice). The row scrolls sideways only when a long genre name doesn't fit.
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Before the fragment has filled a chip in (ChipModel.EMPTY), it still says what it is: an
        // unlabelled pill read as a disabled skeleton (round 1 critics). Type is a short list (the
        // kit's menu under the chip); Genre and Year are long ones (the kit's ChoiceSheet).
        DropChip(ui.typeChip, onPick = { k -> k?.let(host::onPickType) }, fallback = stringResource(R.string.cine_search_type))
        DropChip(ui.genreChip, onPick = host::onPickGenre, fallback = stringResource(R.string.cine_search_genre), sheet = true)
        ui.yearChip?.let { y -> DropChip(y, onPick = host::onPickYear, fallback = stringResource(R.string.cine_search_year), sheet = true) }
    }
}

/**
 * A filter chip and its choices (M3E): the placeholder ("Genre") without a value; with one,
 * selected, "Movies  24" (the count quieter) and, when it can be cleared, × at its end. The chip is
 * the kit's chip height and the mood chips' fill (one chip family on the page, round 1 critics).
 * Its choices: every option with its count, "Any" first when clearable, the one chosen marked; a
 * SHORT list ([sheet] false: Type) in the kit's menu under the chip, a LONG one ([sheet]: Genre's
 * ~20, Year's) in the kit's ChoiceSheet. Open survives a fold (rememberSaveable: the recreated page
 * opens it again, the kit's fold rule for Compose pages).
 */
@Composable
private fun DropChip(model: ChipModel, onPick: (String?) -> Unit, modifier: Modifier = Modifier, fallback: String = "", sheet: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    val value = model.value
    val clears = value != null && model.clearable
    val clearLabel = stringResource(R.string.cine_dropdown_clear)
    val anyLabel = stringResource(R.string.cine_dropdown_any)
    val placeholder = model.placeholder.ifBlank { fallback }
    val description = if (value == null) placeholder else stringResource(R.string.cine_dropdown_value, placeholder, value.label)
    val (_, setInk) = LumoraChipDefaults.checkedTonal()
    val canOpen = model.options.isNotEmpty() && model.enabled
    Box(modifier) {
        // The kit's chip (round 1 critics: a page copy without the tick read differently from
        // Library's My List and the title page's seasons): pill like the mood chips beside it, a set
        // value in the kit's tonal fill with its tick and the kit's label weight, the arrow (or ×)
        // at its end.
        LumoraFilterChip(
            selected = value != null,
            onClick = { if (model.options.isNotEmpty()) open = true },
            label = {
                Text(
                    if (value == null) AnnotatedString(placeholder) else chipText(value, setInk.copy(alpha = QUIET_COUNT)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            enabled = model.enabled,
            dropDown = true,
            pill = true,
            trailingIcon = if (clears) {
                {
                    // A tap on the × clears (the chip's own height: no 48dp button inside it).
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = clearLabel,
                        modifier = Modifier
                            .size(FilterChipDefaults.IconSize)
                            .clip(CircleShape)
                            .clickable(onClickLabel = clearLabel, role = Role.Button) { onPick(null) },
                    )
                }
            } else {
                null
            },
            // The kit's colours: unset on surfaceContainerHigh, the mood chips' fill (one chip family).
            colors = LumoraChipDefaults.colors(containerColor = cs.surfaceContainerHigh),
            modifier = Modifier
                .height(LumoraChipDefaults.Height)
                .widthIn(max = DROP_CHIP_MAX)
                .semantics {
                    contentDescription = description
                    role = Role.DropdownList
                },
        )
        if (sheet) {
            if (open && canOpen) {
                val res = LocalContext.current.resources
                val items = remember(model, anyLabel, res) {
                    val any = if (model.clearable) listOf(ChoiceItem(anyLabel)) else emptyList()
                    any + model.options.map { o -> ChoiceItem(o.label, supporting = countLine(res, o)) }
                }
                val offset = if (model.clearable) 1 else 0
                val checked = model.options.indexOfFirst { it.key == value?.key }.let { i ->
                    if (i >= 0) i + offset else if (model.clearable && value == null) 0 else -1
                }
                ChoiceSheet(
                    title = placeholder,
                    items = items,
                    checked = checked,
                    onPick = { i ->
                        if (model.clearable && i == 0) onPick(null)
                        else model.options.getOrNull(i - offset)?.let { onPick(it.key) }
                    },
                    onDismiss = { open = false },
                )
            }
        } else {
            LumoraDropMenu(expanded = open && canOpen, onDismiss = { open = false }) {
                val n = model.options.size + if (model.clearable) 1 else 0
                if (model.clearable) {
                    LumoraDropMenuItem(
                        label = anyLabel,
                        onClick = {
                            open = false
                            onPick(null)
                        },
                        index = 0,
                        count = n,
                        checked = value == null,
                    )
                }
                val offset = if (model.clearable) 1 else 0
                model.options.forEachIndexed { i, o ->
                    LumoraDropMenuItem(
                        label = o.label,
                        onClick = {
                            open = false
                            onPick(o.key)
                        },
                        index = i + offset,
                        count = n,
                        checked = o.key == value?.key,
                        trailingText = countText(o),
                    )
                }
            }
        }
    }
}

/** A chosen value's count on its chip: the label's ink, a little quieter. */
private const val QUIET_COUNT = 0.8f

/** An option's count as the chip says it ("24", "999+"), null without one. */
private fun countText(o: ChipOption): String? = when {
    o.capped -> "999+"
    o.count != null -> o.count.toString()
    else -> null
}

/** An option's count in a choice sheet's second line ("24 titles", "999+"). */
private fun countLine(res: android.content.res.Resources, o: ChipOption): String? = when {
    o.capped -> "999+"
    o.count != null -> res.getQuantityString(R.plurals.channels_title_count, o.count, o.count)
    else -> null
}

/** A filter chip never grows past this (a long genre name ellipsizes). */
private val DROP_CHIP_MAX = 220.dp

/** "Movies  24", "Movies  999+" (the count quieter). */
private fun chipText(o: ChipOption, quiet: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    append(o.label)
    val n = when {
        o.capped -> "999+"
        o.count != null -> o.count.toString()
        else -> null
    }
    if (n != null) {
        append("  ")
        withStyle(SpanStyle(color = quiet, fontWeight = FontWeight.Normal)) { append(n) }
    }
}

// ── The results area ──

@Composable
private fun BoxScope.Results(ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    val link = ui.link
    if (link != null) {
        LinkBlock(link, ui, m)
        return
    }
    if (ui.listShown) LiveList(ui, host, m)
    if (ui.gridShown) {
        val dim by animateFloatAsState(if (ui.gridDim) STALE_ALPHA else 1f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "dim")
        PosterGrid(ui, host, m, ui.posters, ui.grid, "g", ui.person, Modifier.graphicsLayer { alpha = dim })
    }
    if (ui.skeleton) Skeleton(m)
    AnimatedVisibility(
        visible = ui.moodShown,
        enter = if (ui.instant) EnterTransition.None else fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 12 },
        exit = if (ui.instant) ExitTransition.None else fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) { MoodBlock(ui, host, m) }
    ui.empty?.let { EmptyBlock(it, host) }
    AnimatedVisibility(
        visible = ui.idleShown,
        enter = if (ui.instant) EnterTransition.None else fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 40 },
        exit = ExitTransition.None,
    ) { IdleColumn(ui, host, m) }
    // Nothing decided yet (the page's first state, before the idle column or any answer is up):
    // the M3E loading indicator, after a short wait so a quick fill never flashes it, never a blank page.
    val undecided = !ui.listShown && !ui.gridShown && !ui.skeleton && !ui.moodShown && ui.empty == null && !ui.idleShown && !ui.progress
    if (undecided) {
        val shown = remember { Animatable(0f) }
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(UNDECIDED_INDICATOR_DELAY_MS)
            shown.animateTo(1f, fade)
        }
        LumoraLoading(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 96.dp)
                .graphicsLayer { alpha = shown.value },
        )
    }
}

/** The idle header collapses after the column has been scrolled this far. */
private val IDLE_COLLAPSE_AFTER = 24.dp

/** The soft edge results leave through under the chips. */
private val RESULTS_EDGE_FADE = 20.dp

/** Search's fragment: told when the idle column's scroll collapses or opens the page's header. */
internal interface SearchCollapseHost {
    fun onIdleCollapsed(collapsed: Boolean)
}

/** Nothing decided for this long: the loading indicator comes in. */
private const val UNDECIDED_INDICATOR_DELAY_MS = 400L

/** The channels (Live TV), "On now & next" first: M3 segmented list items. */
@Composable
private fun LiveList(ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    val rows = ui.rows
    val n = rows.itemCount
    val density = LocalDensity.current
    // The tab tapped again goes up (a new query starts at its first result: SearchFragment asks).
    OnSignal(ui.allTop) { ui.list.animateScrollToItem(0) }
    LazyColumn(
        state = ui.list,
        modifier = Modifier.fillMaxSize().nestedScroll(rememberBarHider(ui) { !ui.list.canScrollBackward }),
        contentPadding = PaddingValues(start = m.inset, end = m.inset, top = 4.dp, bottom = with(density) { ui.barPadPx.toDp() } + 16.dp),
        verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
    ) {
        ui.onNow?.let { on -> item(key = "onnow", contentType = "onnow") { OnNowBlock(on, ui, host) } }
        items(count = n, key = { i -> rows.peek(i)?.channel?.id ?: "slot$i" }, contentType = { "channel" }) { i ->
            val row = rows.get(i)
            if (row != null) ChannelItem(row.channel, i, n, ui, host) else Spacer(Modifier.height(ROW_MIN))
        }
    }
}

@Composable
private fun ChannelItem(ch: ChannelEntity, index: Int, count: Int, ui: SearchUi, host: SearchHost) {
    val haptics = LocalHapticFeedback.current
    @Suppress("UNUSED_VARIABLE") val now = ui.nowTick
    val (line, progress) = host.liveLine(ch)
    val key = "c:${ch.id}"
    Box {
        SegmentedListItem(
            onClick = { host.onOpen(ch) },
            shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                host.onChannelLong(ch, key)
            },
            leadingContent = { LumoraLogoPlate(ch.logo, ch.name, DpSize(LOGO_W, LOGO_H)) },
            supportingContent = if (line != null || progress != null) {
                {
                    Column {
                        if (line != null) Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp),
                            )
                        }
                    }
                }
            } else null,
            colors = rowColors(),
            content = { Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        TileMenuHost(ui, host, key)
    }
}

/** "On now & next" (P34): programmes on now or soon whose title matches, then "Channels". */
@Composable
private fun OnNowBlock(on: OnNow, ui: SearchUi, host: SearchHost) {
    @Suppress("UNUSED_VARIABLE") val minute = ui.minuteTick
    // Another query's answer in the same place: one short fade, nothing moves.
    val shown = remember(on.q) { Animatable(0f) }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(on.q) { shown.animateTo(1f, effects) }
    Column(Modifier.fillMaxWidth()) {
        SubHeader(stringResource(R.string.r2s_on_now_next), top = HEADER_TOP_FIRST)
        Column(Modifier.graphicsLayer { alpha = shown.value }, verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP)) {
            on.matches.forEachIndexed { i, pm -> ProgrammeItem(pm, i, on.matches.size, host) }
        }
        if (on.channels) SubHeader(stringResource(R.string.r2s_channels), top = HEADER_TOP)
    }
}

@Composable
private fun ProgrammeItem(pm: ProgrammeMatch, index: Int, count: Int, host: SearchHost) {
    val first = pm.channels.firstOrNull() ?: return
    val now = System.currentTimeMillis()
    val on = pm.startMs <= now && pm.endMs > now && pm.endMs > pm.startMs
    SegmentedListItem(
        onClick = { host.onProgramme(pm) },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        leadingContent = { LumoraLogoPlate(first.logo, first.name, DpSize(LOGO_W, LOGO_H)) },
        supportingContent = {
            Column {
                Text(host.programmeLine(pm), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (on) {
                    val f = ((now - pm.startMs).toFloat() / (pm.endMs - pm.startMs)).coerceIn(0f, 1f)
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp))
                }
            }
        },
        colors = rowColors(),
        content = { Text(pm.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/**
 * A poster grid (the results', a mood's): the kit's columns on the page inset, [person] first
 * across the whole row. Pages load as tiles are drawn ([PagedRows.get]).
 */
@Composable
private fun PosterGrid(
    ui: SearchUi,
    host: SearchHost,
    m: SearchMetrics,
    rows: PagedRows,
    state: LazyGridState,
    prefix: String,
    person: PersonCard?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val n = rows.itemCount
    OnSignal(ui.allTop) { state.animateScrollToItem(0) }
    val barHider = rememberBarHider(ui) { !state.canScrollBackward }
    // The grid at the width it really has: Search is a section in MainActivity's container, which
    // gives the navigation rail its room at 840dp and wider (the Fold's screens in landscape), so the
    // page's spec (m.grid, the screen's width) is wider than the real cells there. Fitted, the columns
    // stay the spec's and each picture is 2:3 of its real cell (a fixed spec height cropped them).
    FittedPosterGridBox(m.grid, modifier.fillMaxSize()) { grid ->
        // Resting glows hold while the grid is flung (lumoraGlow reads it in draw: W5 rule 6).
        CompositionLocalProvider(LocalListScrolling provides rememberListScrolling(state)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(grid.columns),
                state = state,
                modifier = Modifier.fillMaxSize().nestedScroll(barHider),
                // The fitted spec's own inset and gutter, so the cells are exactly the ones it was fitted to.
                contentPadding = PaddingValues(start = grid.inset, end = grid.inset, top = 8.dp, bottom = with(density) { ui.barPadPx.toDp() } + 16.dp),
                horizontalArrangement = grid.horizontalArrangement,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (person != null) {
                    item(key = "person", span = { GridItemSpan(maxLineSpan) }, contentType = "person") { PersonCardView(person, host) }
                }
                items(count = n, key = { i -> rows.peek(i)?.channel?.id ?: "slot$i" }, contentType = { "poster" }) { i ->
                    val row = rows.get(i)
                    if (row != null) {
                        SearchPoster(row, "$prefix:${row.channel.id}", ui, host, grid)
                    } else {
                        LumoraTileSlot(Modifier.fillMaxWidth(), pictureHeight = grid.posterHeight, shape = SearchPosterShape)
                    }
                }
            }
        }
    }
}

/** Two rows of poster-shaped tiles in the grid's own shape while the addons are asked, the M3E indicator over them. */
@Composable
private fun Skeleton(m: SearchMetrics) {
    Box(Modifier.fillMaxWidth().padding(start = m.inset, end = m.inset, top = 8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(SKELETON_ROWS) {
                Row(horizontalArrangement = Arrangement.spacedBy(GRID_GUTTER)) {
                    repeat(m.columns) { Box(Modifier.weight(1f)) { LumoraTileSlot(Modifier.fillMaxWidth(), shape = SearchPosterShape) } }
                }
            }
        }
        LumoraLoading(Modifier.align(Alignment.Center))
    }
}

/** A mood's titles in the idle column's place: its header, then the grid (or loading, nothing, failed). */
@Composable
private fun MoodBlock(ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    val body = ui.moodBody
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = m.inset, end = m.inset, top = 8.dp, bottom = 4.dp)) {
            Text(
                body.title,
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(body.subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (body.show) {
                SearchMoods.Show.GRID -> PosterGrid(ui, host, m, ui.moodPosters, ui.moodGrid, "m", null)
                SearchMoods.Show.LOADING -> Skeleton(m)
                SearchMoods.Show.EMPTY, SearchMoods.Show.ERROR -> body.empty?.let { EmptyBlock(it, host) }
            }
        }
    }
}

/** Empty, error and "the filters leave nothing" (M3E: the icon in a cookie shape, a title, a line, one action). */
@Composable
private fun EmptyBlock(e: EmptyModel, host: SearchHost) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(bottom = 80.dp), contentAlignment = Alignment.Center) {
        if (e.loading) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LumoraLoading()
                Spacer(Modifier.height(16.dp))
                Text(e.title, style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
            }
        } else {
            val action = when {
                e.retry -> (e.retryLabel ?: stringResource(R.string.search_try_again)) to { host.onRetry() }
                e.clear -> stringResource(R.string.cine_search_clear_filters) to { host.onClearFilters() }
                else -> null
            }
            EmptyState(
                icon = if (e.icon == EmptyIcon.INFO) Icons.Rounded.ErrorOutline else Icons.Rounded.Search,
                title = e.title,
                hint = e.subtitle,
                action = action,
            )
        }
    }
}

// ── The idle column ──

@Composable
private fun IdleColumn(ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    val idle = ui.idle
    val density = LocalDensity.current
    val collapse = host as? SearchCollapseHost
    OnSignal(ui.allTop) {
        ui.idleList.animateScrollToItem(0)
        collapse?.onIdleCollapsed(false)
    }
    // The header (title, lowered field, MOODS) collapses once the user scrolls the column past a
    // little way down, and opens again when they scroll back to its top. Driven by the user's own
    // scrolls, never by layout, so the column growing under a collapsed header can't bounce it.
    val threshold = with(density) { IDLE_COLLAPSE_AFTER.toPx() }
    val collapser = remember(ui, collapse) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val c = collapse ?: return Offset.Zero
                val list = ui.idleList
                if (consumed.y < 0f && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > threshold)) {
                    c.onIdleCollapsed(true)
                } else if ((consumed.y > 0f || available.y > 0f) && !list.canScrollBackward) {
                    c.onIdleCollapsed(false)
                }
                return Offset.Zero
            }
        }
    }
    LazyColumn(
        state = ui.idleList,
        modifier = Modifier.fillMaxSize().nestedScroll(collapser),
        contentPadding = PaddingValues(top = 0.dp, bottom = with(density) { ui.barPadPx.toDp() } + 24.dp),
    ) {
        var first = true
        if (idle.recents.isNotEmpty()) {
            val isFirst = first
            item(key = "recent-head") {
                SectionHeader(stringResource(R.string.cine_search_recent), m, headerTop(isFirst)) {
                    // The kit's worded header action: monochrome, as the row headers' chevron.
                    LumoraRowHeaderTextAction(
                        stringResource(R.string.clear),
                        onClick = host::onClearRecents,
                        contentDescription = stringResource(R.string.cine_search_clear_recents),
                    )
                }
            }
            itemsIndexed(idle.recents, key = { _, q -> "recent:$q" }) { i, q ->
                Box(Modifier.animateItem().padding(horizontal = m.inset).padding(bottom = SEGMENT_GAP)) {
                    RecentItem(q, i, idle.recents.size, host)
                }
            }
            first = false
        }
        if (idle.popularTitle != null && idle.popular.isNotEmpty()) {
            val isFirst = first
            item(key = "popular-head") { SectionHeader(idle.popularTitle, m, headerTop(isFirst)) }
            item(key = "popular", contentType = "popular") { PopularRow(idle.popular, ui, host, m) }
            first = false
        }
        if (idle.genresTitle != null && idle.genres.isNotEmpty()) {
            val isFirst = first
            item(key = "genres-head") { SectionHeader(idle.genresTitle, m, headerTop(isFirst)) }
            item(key = "genres") { GenreChips(idle.genres, host, m) }
            first = false
        }
        if (idle.recentChannels.isNotEmpty()) {
            val isFirst = first
            item(key = "channels-head") { SectionHeader(stringResource(R.string.home_recent_channels), m, headerTop(isFirst)) }
            item(key = "channels") { RecentChannels(idle.recentChannels, ui, host, m) }
        }
    }
}

@Composable
private fun RecentItem(q: String, index: Int, count: Int, host: SearchHost) {
    val cs = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = { host.onRecent(q) },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        leadingContent = { Icon(Icons.Rounded.History, contentDescription = null, tint = cs.onSurfaceVariant) },
        trailingContent = {
            IconButton(onClick = { host.onRemoveRecent(q) }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cine_search_remove_recent, q))
            }
        },
        colors = rowColors(),
        content = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/**
 * Popular right now: the SAME presentation as the Movies / Series tabs' Top 10 (round 1 critics: the
 * same ranked catalogue was big posters with huge numerals there and a Settings-style list of
 * 40x60dp thumbs here, "Movie" repeated on every row under a Movies chip). A sideways row of the
 * kit's Top 10 cards ([LumoraRankedTile]: the numeral in ink beside the poster), sized as Home's
 * (CineSizes RANKED for the page's width), the rating on the poster, no line under it. Lit at rest
 * in each title's colour as Home's rows are; resting glows hold while the row is flung.
 */
@Composable
private fun PopularRow(items: List<PopularItem>, ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    val poster = remember(m.widthDp) {
        CineSizes.tile(CineSizes.Tile.RANKED, m.widthDp, CineSizes.insetDp(m.widthDp)).let { DpSize(it.w.dp, it.h.dp) }
    }
    val state = rememberLazyListState()
    CompositionLocalProvider(LocalListScrolling provides rememberListScrolling(state)) {
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = m.inset),
            horizontalArrangement = Arrangement.spacedBy(CineSizes.GAP_DP.dp),
        ) {
            itemsIndexed(items, key = { _, p -> "popular:${p.ch.url}" }, contentType = { _, _ -> "ranked" }) { i, p ->
                PopularTile(p, i + 1, ui, host, poster)
            }
        }
    }
}

/** MetaHub's poster for a Stremio title's IMDb id (null for IPTV and non-IMDb ids). */
private fun popularPosterFallback(url: String): String? =
    com.fahadali.lumora.data.stremio.TitleArt.imdbId(url)?.let { "https://images.metahub.space/poster/medium/$it/img" }

/**
 * One Top 10 card of Popular right now: a tap opens the title, a long-press its menu at the card
 * (the kit's menu, TileMenuHost) and a trailer moment from the card's bounds.
 */
@Composable
private fun PopularTile(p: PopularItem, rank: Int, ui: SearchUi, host: SearchHost, posterSize: DpSize) {
    val ch = p.ch
    val key = "p:${ch.url}"
    val bounds = rememberTileBounds()
    // A catalog row without its poster url (a title stored before its poster was known) takes
    // MetaHub's poster for its IMDb id, as its Home tile does: never an empty grey square.
    val poster = remember(ch.url, ch.logo) { ch.logo?.takeIf { it.isNotBlank() } ?: popularPosterFallback(ch.url) }
    val glowKey = remember(ch.url) { com.fahadali.lumora.ui.lumen.PaletteStore.keyFor(ch.url) }
    LumoraRankedTile(
        rank = rank,
        name = Titles.clean(ch.name),
        poster = poster,
        posterSize = posterSize,
        onClick = { host.onOpen(ch) },
        onLongClick = { host.onPopularLong(ch, key, bounds.bounds()) },
        modifier = Modifier.tileBounds(bounds),
        glowKey = glowKey,
        backdrop = remember(ch.url) { com.fahadali.lumora.data.stremio.TitleArt.backdrop(ch.url) },
        rating = ch.rating,
        glowRest = LumoraGlowDefaults.ROW_REST,
        menu = { TileMenuHost(ui, host, key) },
    )
}

/**
 * Browse by genre (or the categories): the kit's tags you can tap ([LumoraTagChip]: a filled pill,
 * no arrow, no outline: DESIGN_ONE_SYSTEM 2), the kit's chip height and the mood chips' fill, so the
 * page has one chip family (round 1 critics: 19 chevrons under the drop-down arrows). A tap is the
 * way into Discover / the category's list.
 */
@Composable
private fun GenreChips(chips: List<BrowseChip>, host: SearchHost, m: SearchMetrics) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        // The same 8dp between lines as between chips (round 3 critics: the lines sat about 1dp
        // apart and the pills read as one cramped block).
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chips.forEach { chip ->
            LumoraTagChip(
                label = chip.label,
                onClick = { host.onBrowseChip(chip) },
                modifier = Modifier.height(LumoraChipDefaults.Height),
            )
        }
    }
}

/** Live TV: the channels watched last, a sideways row of logo plates. */
@Composable
private fun RecentChannels(list: List<ChannelEntity>, ui: SearchUi, host: SearchHost, m: SearchMetrics) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(list, key = { "rc:${it.url}" }) { ch ->
            // A channel watched lately: its plate and its name; a tap plays, a long-press is its menu.
            val key = "rc:${ch.url}"
            LumoraChannelTile(
                name = ch.name,
                logo = ch.logo,
                onClick = { host.onOpen(ch) },
                onLongClick = { host.onChannelLong(ch, key) },
                modifier = Modifier.width(RECENT_TILE_W),
                plate = DpSize(RECENT_PLATE, RECENT_PLATE),
                style = LumoraChannelStyle.STRIP,
                glowKey = ch.url,
                menu = { TileMenuHost(ui, host, key) },
            )
        }
    }
}

// ── The pasted link (P36) ──

@Composable
private fun LinkBlock(card: LinkCard, ui: SearchUi, m: SearchMetrics) {
    // In once (a short rise), then settled; after a fold, simply there.
    val enter = remember { Animatable(if (ui.instant) 1f else 0f) }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(enter) { enter.animateTo(1f, spatial) }
    val density = LocalDensity.current
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter.value.coerceIn(0f, 1f)
                translationY = (1f - enter.value) * with(density) { 16.dp.toPx() }
            },
    ) {
        SectionHeader(stringResource(R.string.r3s_link_overline), m, HEADER_TOP_FIRST)
        LinkCardView(card, Modifier.padding(horizontal = m.inset))
    }
}

// ── Dialogs ──

/**
 * Live TV's backup feed for a channel: one pick, "No backup" first (the kit's ChoiceDialog). In-page
 * and not restored after a fold this wave; wave 2 moves it to the fold-safe BackupChannelDialog.
 */
@Composable
private fun BackupDialog(ui: SearchUi) {
    val b = ui.backup ?: return
    ChoiceDialog(
        title = b.title,
        labels = b.labels,
        checked = b.checked,
        onPick = b.onPick,
        onDismiss = { ui.backup = null },
    )
}

// ── Small parts ──

/**
 * A section's header: the kit's ONE tab section header ([LumoraRowHeader]: 20sp SemiBold white,
 * at least 48dp: Home's, Library's, Live TV's; DESIGN_ONE_SYSTEM 3), on the page inset (round 1
 * critics: Search's small primary subheaders changed the header language from the Library tab next
 * to it). The kit's small subheader (LumoraSubheader) is kept for the groups INSIDE a list page
 * (History, Coming up, Downloads), never a tab's sections. [top] above it; [trailing] at its end
 * (Clear), its label ending on the inset.
 */
@Composable
private fun SectionHeader(text: String, m: SearchMetrics, top: Dp, trailing: (@Composable RowScope.() -> Unit)? = null) {
    LumoraRowHeader(text, Modifier.padding(top = top, bottom = HEADER_BOTTOM), inset = m.inset, trailing = trailing)
}

/** A header's space above it: the first block's, or the space between blocks. */
private fun headerTop(first: Boolean): Dp = if (first) HEADER_TOP_FIRST else HEADER_TOP

/** A header inside the results' list ("On now & next", "Channels"): the same row header, on the list's edge. */
@Composable
private fun SubHeader(text: String, top: Dp) {
    LumoraRowHeader(text, Modifier.padding(top = top, bottom = HEADER_BOTTOM), inset = 0.dp)
}

/** Above the first block's header (the 48dp header box has its own air). */
private val HEADER_TOP_FIRST = 0.dp
/** Between blocks, above a header. */
private val HEADER_TOP = 12.dp
/** Above MOODS, under the lowered field. */
private val MOODS_HEADER_TOP = 4.dp
/** Under a header, before its block. */
private val HEADER_BOTTOM = 2.dp

/**
 * The long-press menu the fragment opened at [key] (ui.menu), if it is this tile's: THE long-press
 * menu of the app, the same as Library's (LumoraOverlay + LumoraAnchoredMenu: MenuDefaults'
 * expressive groups, the page-tinted container, each action's Material Symbol from ItemActions'
 * lookup), at a STILL copy of the tile's box read when it opens (it never follows a grid or a row
 * that moves under it; CLAUDE.md "Popups"). Round 1 critics: Search's plain DropdownMenu made a
 * title's long-press differ from the same title's on Library. The slot is an empty point in the
 * tile's box; it only keeps that box's coordinates (no work per frame).
 *
 * A pick clears ui.menu (and the trailer moment's ghost: host.onMenuDismiss) BEFORE its action runs,
 * so an action that opens a follow-up menu at the same tile (Versions) shows it at once; a tap outside
 * or Back clears it once the menu has gone. ui.menu cleared from outside (the page hidden, its view
 * gone) takes the menu down; so does the tile leaving the composition. The overlay closes on a fold.
 */
@Composable
internal fun TileMenuHost(ui: SearchUi, host: SearchHost, key: String) {
    val slot = remember { TileMenuSlot() }
    Spacer(Modifier.size(0.dp).onPlaced { slot.coords = it })
    val menu = ui.menu?.takeIf { it.key == key }
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(menu) {
        if (menu == null) {
            slot.takeDown()
            return@LaunchedEffect
        }
        if (slot.open === menu) return@LaunchedEffect
        slot.takeDown()
        val box = slot.coords?.let { it.parentLayoutCoordinates ?: it }?.takeIf { it.isAttached }
        val r = box?.boundsInWindow()
        val root = activity?.findViewById<android.view.ViewGroup>(android.R.id.content)
        if (activity == null || root == null || r == null || r.width <= 0f || r.height <= 0f) {
            // Nowhere to show it: as if it had been dismissed.
            if (ui.menu === menu) {
                ui.menu = null
                host.onMenuDismiss()
            }
            return@LaunchedEffect
        }
        // Window pixels -> the overlay's (it fills the content view), as LumoraOverlay.menuAt does.
        val at = IntArray(2).also { root.getLocationInWindow(it) }
        val anchor = android.graphics.Rect(
            r.left.roundToInt() - at[0], r.top.roundToInt() - at[1],
            r.right.roundToInt() - at[0], r.bottom.roundToInt() - at[1],
        )
        // This menu is over (picked, dismissed or taken down): whatever is still its own is cleared.
        val done = {
            if (slot.open === menu) {
                slot.open = null
                slot.close = null
            }
            if (ui.menu === menu) {
                ui.menu = null
                host.onMenuDismiss()
            }
        }
        val icons = ItemActions.iconLookup(activity)
        val entries = menu.items.map { (label, run) ->
            LumoraMenuEntry(label, icons(label)) {
                done()
                run()
            }
        }
        slot.open = menu
        slot.close = LumoraOverlay.show(activity, LumoraOverlay.MENU_TAG) { close ->
            LumoraAnchoredMenu(anchor, listOf(entries)) {
                close()
                done()
            }
        }
    }
    DisposableEffect(slot) { onDispose { slot.takeDown() } }
}

/** A tile's open menu: its box's coordinates, the [TileMenu] on show and how to take it down. */
private class TileMenuSlot {
    var coords: LayoutCoordinates? = null
    var open: TileMenu? = null
    var close: (() -> Unit)? = null

    /** Takes the menu on show down at once (no exit); nothing when none is. */
    fun takeDown() {
        val c = close
        open = null
        close = null
        c?.invoke()
    }
}

/** List rows' colours: a card a step above the page (or the breathing field). */
@Composable
internal fun rowColors() = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
)

private val FILTERS_GAP = 16.dp
private val PROGRESS_ROOM = 14.dp
private val SEGMENT_GAP = 2.dp
private val GRID_GUTTER = 8.dp
private val ROW_MIN = 72.dp
private val LOGO_W = 56.dp
private val LOGO_H = 40.dp
private val RECENT_TILE_W = 84.dp
private val RECENT_PLATE = 72.dp
private const val STALE_ALPHA = 0.6f
private const val SKELETON_ROWS = 2
