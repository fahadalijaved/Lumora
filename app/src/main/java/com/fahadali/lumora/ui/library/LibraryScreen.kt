@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.library

import com.fahadali.lumora.data.ListState
import com.fahadali.lumora.ui.common.tapHeard
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ripple
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.m3e.components.plateColors
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.findActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import coil3.request.allowHardware
import coil3.toBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ChannelLogo
import com.fahadali.lumora.ui.common.LogoTone
import com.fahadali.lumora.ui.common.POSTER_GUTTER_DP
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.posterGridColumns
import com.fahadali.lumora.ui.common.posterTileDp
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraArt
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadArt
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadFailedAction
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadRing
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeader
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeaderAction
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraContinueCard
import com.fahadali.lumora.ui.m3e.components.LumoraPlaceholder
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.LumoraWideTile
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The page's sizes for the width it has now (DeskMetrics.widthDp: the window's width; the cover
 * screen is 384dp). The same rules the View page had (LibraryRules on CineSizes): a centred
 * column from 600dp, tiles sized from it so a row always shows part of the next tile.
 */
internal class LibraryMetrics(val widthDp: Int, paneDp: Int = widthDp) {
    // The whole width with the page inset, as Home's: unfolded, switching tabs the title and the rows
    // stay where they were (a centred 840dp column moved them sideways). Lists and cards cap at [card]'s width.
    // [paneDp]: half of it, for the two sections that share a line on the open Fold ([SideBySide]).
    val columnDp: Int = paneDp.coerceAtLeast(0)
    val side: Dp = 0.dp
    val insetDp: Int = CineSizes.insetDp(widthDp)
    val inset: Dp = insetDp.dp
    private val sizes = LibraryRules.Shape.entries.associateWith { s ->
        LibraryRules.tileSizeDp(s, columnDp, insetDp).let { (w, h) -> DpSize(w.dp, h.dp) }
    }
    val card: DpSize = LibraryRules.cardSizeDp(columnDp, insetDp).let { (w, h) -> DpSize(w.dp, h.dp) }
    private val gridContent: Float = (columnDp - 2 * insetDp).toFloat()
    val gridColumns: Int = posterGridColumns(gridContent, widthDp)
    val gridTile: Dp = posterTileDp(gridContent, gridColumns).dp

    fun size(shape: LibraryRules.Shape): DpSize = sizes.getValue(shape)
}

/**
 * The Library tab (docs/M3E_MIGRATION.md 5; Lumora Cinematic D-06, docs 5.5): everything that is
 * "yours", art first, in Material 3 Expressive. "Library" and whose it is at the top (beside the
 * floating avatar chip), then the Continue card (the most recent Continue-watching entry, its own
 * title's colours), rows under headers that open their whole list, My List as a poster grid with
 * Movies | Series as the kit's filter chips and a sort menu, the Downloads card and IPTV's tools.
 * Loading shows the shapes of what comes; an empty library says so with one button. No background
 * of its own with Living art on (the still field shows through).
 */
@Composable
internal fun LibraryScreen(ui: LibraryUi, host: LibraryHost) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val m = remember(config.screenWidthDp, config.orientation) { LibraryMetrics(DeskMetrics.widthDp(context)) }
    val density = LocalDensity.current
    val bottom = with(density) { ui.bottomPadPx.toDp() }
    val top = with(density) { ui.topInsetPx.toDp() }
    val list = rememberLazyListState()
    LaunchedEffect(ui.scrollTop) { if (ui.scrollTop > 0) list.animateScrollToItem(0) }
    LaunchedEffect(ui.jumpTop) { if (ui.jumpTop > 0) list.scrollToItem(0) }
    // Parked at the end: the last row follows the bar's room growing (the download pill coming).
    com.fahadali.lumora.ui.m3e.components.FollowBottomRoom(list)
    // The Downloads section on screen (a row's worth of it below the top strip): the shell's pill
    // steps aside, it says the same right here (W6-DLVISIBLE; at rest on the cover screen it sat on
    // the Continue card's Play). It comes back once the section scrolls away.
    val onScreenPx = with(density) { DOWNLOADS_ON_SCREEN.roundToPx() }
    val downloadsOnScreen by remember(list, onScreenPx, m) {
        derivedStateOf {
            val v = ui.view as? LibraryView.Sections ?: return@derivedStateOf false
            if (v.sections.none { it is LibrarySection.Downloads }) return@derivedStateOf false
            // On the open Fold it shares the Continue card's line: that line is where it is.
            val line = if (sharedLine(v.sections, m) != null) v.sections[0].key else LibrarySection.Downloads.key
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == line } ?: return@derivedStateOf false
            item.offset + item.size > ui.topInsetPx + onScreenPx
        }
    }
    LaunchedEffect(host) { snapshotFlow { downloadsOnScreen }.collect { host.downloadsOnScreen(it) } }
    // The Library's colours (the last title palette the app showed), handed to its own pages.
    LaunchedEffect(context) {
        val activity = context.findActivity() as? androidx.fragment.app.FragmentActivity ?: return@LaunchedEffect
        LumenHost.of(activity).palette.collect { p -> if (p.source != ArtPalette.Source.SYSTEM) LibraryPalette.last = p }
    }
    // The page's ink (round 4 critics): the root is a plain Box over the field, with no Surface to
    // set LocalContentColor, so a bare Icon / IconButton / Text fell back to Color.Black (My List's
    // sort button was drawn black on the dark field). Every bare piece of the tab now takes onSurface.
    CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
        Box(
            Modifier
                .fillMaxSize()
                .tapHeard()
                .then(if (ui.livingArt) Modifier else Modifier.background(cs.surface)),
        ) {
            // The shell's top protection (MainActivity.onOwnTitle, as Live TV and Search): its resting
            // fade ends above "Library" (round 1 critics: it veiled the title from #A89A8C at its top
            // to #E0D2C4 at its foot), and its band comes in behind the strip as the page scrolls
            // under it. Each view reports its own scroll (a message scrolls; nothing yet doesn't).
            when (val v = ui.view) {
                LibraryView.Nothing -> {
                    ReportOwnTitle(ui.topInsetPx) { 0 }
                    NothingYet(ui, m, top, bottom)
                }
                // A page with no title on it wears Lumora's warm light (LumoraLightTheme), as Discover's
                // error, Playlists, Addons and Explore do: the fragment clears the palette for a message,
                // and the graphite scheme's grey badge, halo and light-grey action read as disabled
                // (round 4 critics). A title colour, when one is on, is kept (the theme is a no-op then).
                is LibraryView.Message -> com.fahadali.lumora.ui.m3e.LumoraLightTheme {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        MessagePage(v, ui, host, m, top, bottom)
                    }
                }
                is LibraryView.Sections -> {
                    // The title is the list's first item: past it, the page is fully under the strip.
                    ReportOwnTitle(ui.topInsetPx) {
                        if (list.firstVisibleItemIndex > 0) Int.MAX_VALUE else list.firstVisibleItemScrollOffset
                    }
                    val sections: @Composable () -> Unit = {
                        LazyColumn(
                            state = list,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = m.side, end = m.side, bottom = bottom + 12.dp),
                        ) {
                            item(key = "title", contentType = "title") { TitleBlock(ui.subtitle, m, top) }
                            if (ui.hub.values.sum() > 0) item(key = "hub", contentType = "hub") {
                                HubChips(ui.hub, null, m.inset, Modifier.padding(top = 4.dp, bottom = 4.dp)) { host.openHub(it) }
                            }
                            // The open Fold: the Continue card and Downloads share a line (each is
                            // capped at the card's width: alone, a quarter of the page stood empty
                            // beside them, one under the other).
                            val pair = sharedLine(v.sections, m)
                            val shown = if (pair == null) v.sections else v.sections.filterNot { it === pair }
                            itemsIndexed(shown, key = { _, s -> s.key }, contentType = { _, s -> s::class.simpleName }) { i, s ->
                                Box(
                                    Modifier
                                        .padding(top = if (i == 0) FIRST_GAP else SECTION_GAP)
                                        .riseIn(ui.entrance, i),
                                ) {
                                    if (i == 0 && pair != null) SideBySide(s, pair, ui, host, m) else Section(s, ui, host, m)
                                }
                            }
                        }
                    }
                    // The empty library as sections (its empty state in the list, Downloads / the
                    // tools kept around it) has no title on it either: the WHOLE list wears Lumora's
                    // light, as the whole-page message does (round 1 critics: only the empty state
                    // did, so the Downloads line and the bar kept the last title's purple over the
                    // field). The fragment clears the palette for it too (LibraryFragment.artless).
                    val artless = remember(v.sections) { v.sections.any { it is LibrarySection.Empty } }
                    if (artless) {
                        com.fahadali.lumora.ui.m3e.LumoraLightTheme {
                            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { sections() }
                        }
                    } else {
                        sections()
                    }
                }
            }
            LumoraSnackbarHost(
                ui.snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottom),
            )
        }
    }
}

/** The Downloads section, when it stands beside the Continue card on the first line (a wide page). */
private fun sharedLine(sections: List<LibrarySection>, m: LibraryMetrics): LibrarySection.Downloads? =
    if (m.widthDp >= SIDE_BY_SIDE_FROM_DP && sections.getOrNull(0) is LibrarySection.ContinueCard) {
        sections.getOrNull(1) as? LibrarySection.Downloads
    } else null

/** "Library" in the display type, on the page inset under the status bar (level with the avatar chip), and whose it is. */
@Composable
private fun TitleBlock(subtitle: String?, m: LibraryMetrics, topInset: Dp) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = m.inset, end = m.inset + CHIP_ROOM, top = topInset + TITLE_TOP, bottom = 4.dp),
    ) {
        Text(
            stringResource(R.string.library),
            // The kit's large top bar title (LumoraTopAppBar): displaySmall SemiBold, as Live TV, Movies,
            // Series and the guide: a page's name keeps one weight from tab to tab.
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
            modifier = Modifier.semantics { heading() },
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Tells the shell where "Library" sits at rest ([TITLE_TOP] under the status bar, [topInsetPx]: the
 * page runs edge to edge) and how far the page has scrolled ([scrolledPx]): MainActivity.onOwnTitle
 * ends its resting fade above the title and brings the band in behind the strip as the title goes
 * under it. Followed in a snapshotFlow (the page never recomposes for it), only a change is sent;
 * the shell keeps the last report for the section and applies it only while Library is on screen.
 */
@Composable
private fun ReportOwnTitle(topInsetPx: Int, scrolledPx: () -> Int) {
    val view = LocalView.current
    val topPx = topInsetPx + with(LocalDensity.current) { TITLE_TOP.roundToPx() }
    val scrolled by rememberUpdatedState(scrolledPx)
    LaunchedEffect(view, topPx) {
        val page = try {
            androidx.fragment.app.FragmentManager.findFragment<androidx.fragment.app.Fragment>(view)
        } catch (_: IllegalStateException) {
            null
        } ?: return@LaunchedEffect
        val shell = page.activity as? com.fahadali.lumora.ui.main.MainActivity ?: return@LaunchedEffect
        snapshotFlow { scrolled() }.collect { shell.onOwnTitle(page, topPx, it) }
    }
}

/**
 * Nothing chosen yet (the playlist table hasn't answered): the title and, if that takes a moment,
 * the M3E loading indicator in the page's middle (round 1 critics: a bare page read as broken).
 * It fades in after [NOTHING_INDICATOR_DELAY_MS], so a quick answer never flashes it.
 */
@Composable
private fun NothingYet(ui: LibraryUi, m: LibraryMetrics, top: Dp, bottom: Dp) {
    val label = stringResource(R.string.discover_m3e_loading)
    val shown = remember { Animatable(0f) }
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(Unit) {
        delay(NOTHING_INDICATOR_DELAY_MS)
        shown.animateTo(1f, fade)
    }
    Box(Modifier.fillMaxSize()) {
        TitleBlock(ui.subtitle, m, top)
        LumoraLoading(
            Modifier
                .align(Alignment.Center)
                .padding(bottom = bottom)
                .graphicsLayer { alpha = shown.value }
                .semantics { contentDescription = label },
        )
    }
}

/** The whole page's message (no playlist; an empty library): the title, then the M3E empty state. It scrolls. */
@Composable
private fun MessagePage(v: LibraryView.Message, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics, top: Dp, bottom: Dp) {
    val scroll = rememberScrollState()
    ReportOwnTitle(ui.topInsetPx) { scroll.value }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minHeight = maxHeight
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = m.side, end = m.side, bottom = bottom),
        ) {
            TitleBlock(ui.subtitle, m, top)
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight * 0.66f)
                    .riseIn(ui.entrance, 0),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = if (v.playlist) Icons.AutoMirrored.Rounded.PlaylistPlay else Icons.Rounded.VideoLibrary,
                    title = v.title,
                    hint = v.hint.takeIf { it.isNotBlank() },
                    action = v.action?.let { it to { host.messageAction(v.key) } },
                )
            }
        }
    }
}

/** Two sections on one line, each laid out as if half the page were all of it. */
@Composable
private fun SideBySide(start: LibrarySection, end: LibrarySection, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val half = (maxWidth.value / 2f).toInt()
        val pane = remember(m, half) { LibraryMetrics(m.widthDp, half) }
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) { Section(start, ui, host, pane) }
            Box(Modifier.weight(1f)) { Section(end, ui, host, pane) }
        }
    }
}

/** From this window width Downloads and Continue share a line (the Fold's inner screen: 802dp). */
private const val SIDE_BY_SIDE_FROM_DP = 720

@Composable
private fun Section(s: LibrarySection, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    when (s) {
        is LibrarySection.ContinueCard -> ContinueCard(s.card, ui, host, m)
        is LibrarySection.Row -> TileRow(s, ui, host, m)
        is LibrarySection.MyList -> MyListSection(s, ui, host, m)
        is LibrarySection.Downloads -> DownloadsSection(ui, host, m)
        is LibrarySection.Tools -> ToolsCard(s, host, m)
        is LibrarySection.Empty -> Box(Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
            // Lumora's light with no title colour: the whole list around it wears it (LibraryScreen).
            EmptyState(
                icon = Icons.Rounded.VideoLibrary,
                title = s.title,
                hint = s.hint.takeIf { it.isNotBlank() },
                action = s.action?.let { it to { host.messageAction(LibrarySection.KEY_EMPTY) } },
            )
        }
    }
}

// ── Headers ──

/*
 * A section's header is the kit's ONE tab section header (LumoraRowHeader: Home's, Search's and
 * Live TV's too, DESIGN_ONE_SYSTEM 3), whatever the section holds (a row of tiles, a card, Tools'
 * segmented list); with See all the whole header opens the list. The kit's small subheader
 * (LumoraSubheader) is for the groups INSIDE a list page, never a tab's sections.
 */

// ── Rows ──

@Composable
private fun TileRow(s: LibrarySection.Row, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    Column {
        LumoraRowHeader(
            s.title, subtitle = s.subtitle, inset = m.inset, loading = s.skeleton,
            onSeeAll = if (s.seeAll && !s.skeleton) ({ host.seeAll(s.key) }) else null,
        )
        Spacer(Modifier.height(HEADER_GAP))
        // Each row keeps its own scroll place (saved with the page's list item: across a refresh, a fold).
        val state = rememberLazyListState()
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = m.inset),
            horizontalArrangement = Arrangement.spacedBy(LibraryRules.GAP_DP.dp),
        ) {
            items(s.tiles, key = { it.key }, contentType = { it.shape }) { t ->
                Tile(t, ui, host, m, anchor = s.key + "/" + t.key)
            }
        }
    }
}

@Composable
private fun Tile(t: LibraryTile, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics, anchor: String, width: Dp? = null) {
    LaunchedEffect(t.key) { host.warm(t) }
    val glowKey = LibraryArt.paletteKey(t)
    val open = { host.openTile(t) }
    val long = { host.longPressTile(t, anchor) }
    when (t) {
        is LibraryTile.Placeholder -> PlaceholderTile(t, m, width)
        is LibraryTile.Resume -> {
            val (wide, poster) = remember(t) { LibraryArt.resumePictures(t) }
            LumoraWideTile(
                size = m.size(LibraryRules.Shape.WIDE), wide = wide, poster = poster, name = t.look.title,
                onClick = open, onLongClick = long,
                logo = TitleArt.logo(t.p.url), glowKey = glowKey,
                pill = if (t.newEpisode) stringResource(R.string.r2k_badge_new_episode) else null, pillAccent = true,
                progress = t.look.progress?.let { it / 1000f },
                showLine = true, line = t.look.line,
                shape = MaterialTheme.shapes.large, squish = true,
                description = t.look.line?.let { stringResource(R.string.r2l_card_desc, t.look.title, it) } ?: t.look.title,
                menuOnPicture = true, menu = { MenuAt(ui, anchor) },
            )
        }
        is LibraryTile.Episode -> LumoraWideTile(
            size = m.size(LibraryRules.Shape.WIDE), wide = t.art, poster = t.poster, name = t.ep.showName,
            onClick = open, onLongClick = long,
            logo = t.logo, glowKey = glowKey,
            pill = if (!t.upcoming) stringResource(R.string.r2k_badge_new_episode) else t.pill, pillAccent = !t.upcoming || t.accent,
            bell = t.reminder, showLine = true, line = t.line,
            shape = MaterialTheme.shapes.large, squish = true, description = t.description,
            menuOnPicture = true, menu = { MenuAt(ui, anchor) },
        )
        is LibraryTile.Poster -> LumoraPosterTile(
            name = Titles.clean(t.ch.name), poster = t.ch.logo,
            onClick = open, onLongClick = long,
            modifier = Modifier.width(width ?: m.size(LibraryRules.Shape.POSTER).width),
            glowKey = glowKey, rating = t.ch.rating,
            newEpisode = t.newEpisode, ticked = host.isTicked(t.ch).also { ui.ticks },
            showName = true, shape = MaterialTheme.shapes.large,
            decodeWidth = width ?: m.size(LibraryRules.Shape.POSTER).width, squish = true,
            description = Titles.clean(t.ch.name),
            menuOnPicture = true, menu = { MenuAt(ui, anchor) },
        )
        is LibraryTile.Watched -> {
            val ctx = LocalContext.current
            val last = remember(t.e.lastEpisode) {
                t.e.lastEpisode?.let { LibraryRules.episodeLabel(it) { s, e -> CineCopy.episode(ctx, s, e) } }
            }
            LumoraPosterTile(
                name = t.e.name, poster = t.e.poster,
                onClick = open, onLongClick = long,
                modifier = Modifier.width(width ?: m.size(LibraryRules.Shape.POSTER).width),
                glowKey = glowKey,
                showName = true, line = last, reserveLine = true, shape = MaterialTheme.shapes.large,
                decodeWidth = width ?: m.size(LibraryRules.Shape.POSTER).width, squish = true,
                description = last?.let { stringResource(R.string.r2l_card_desc, t.e.name, it) } ?: t.e.name,
                menuOnPicture = true, menu = { MenuAt(ui, anchor) },
            )
        }
        is LibraryTile.Channel -> ChannelTile(
            name = t.ch.name, logo = t.ch.logo,
            onClick = open, onLongClick = long,
            plate = m.size(LibraryRules.Shape.LOGO),
            glowKey = glowKey,
            menu = { MenuAt(ui, anchor) },
        )
    }
}

/**
 * A channel's card (Favorite channels, Recently watched): [LibraryChannelPlate] (its monogram, then its logo, on the scheme's plate for its tone: a
 * light logo on a dark plate, a dark one on a light plate, a mixed one on the bright surface), lit at
 * rest by Lumora light in the channel's colour (its cached palette, else the page's), like the
 * favourites on Channels: never a plain dark box. Press: the squish and the full glow; the menu
 * drops from the plate. The column is the touch target; the name sits at the start under it.
 */
@Composable
private fun ChannelTile(
    name: String,
    logo: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    plate: DpSize,
    glowKey: String?,
    menu: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) CHANNEL_SQUISH else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "squish")
    val shape = MaterialTheme.shapes.large
    val logoUrl = logo?.takeIf { it.isNotBlank() }
    Column(
        Modifier
            .width(plate.width)
            .combinedClickable(
                interactionSource = press,
                indication = null,
                onClickLabel = name,
                role = Role.Button,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
                onClick = onClick,
            )
            .semantics { contentDescription = name },
    ) {
        Box {
            Box(
                Modifier
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .lumoraGlow(shape, press, key = glowKey, poster = logoUrl, rest = CHANNEL_GLOW_REST)
                    .clip(shape)
                    .indication(press, ripple()),
            ) {
                LibraryChannelPlate(logoUrl, name, plate)
            }
            menu()
        }
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = LumoraTileDefaults.NameGap, start = 2.dp, end = 2.dp)
                .clearAndSetSemantics { },
        )
    }
}

/**
 * A channel's plate in the page's scheme (round 1 critics: two cold greys, #4a4a50 / #2c2d33, with
 * nothing on them while the logos loaded, against a warm page): the channel's monogram (its
 * initials) on the scheme's tonal container from the first frame, and its logo fading in over it
 * once Coil has it (the app's loader: LumoraApp.imageHttp) on the scheme's own plate for the
 * logo's tone: a light mark on the high surface, a dark one on the inverse surface, a colourful
 * one on the bright surface. A dead link simply keeps the monogram.
 */
@Composable
private fun LibraryChannelPlate(url: String?, name: String, size: DpSize) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val wPx = with(density) { size.width.roundToPx() }
    val hPx = with(density) { size.height.roundToPx() }
    var logo by remember(url) { mutableStateOf<Pair<androidx.compose.ui.graphics.ImageBitmap, LogoTone.Tone>?>(null) }
    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        logo = try {
            val req = coil3.request.ImageRequest.Builder(ctx).data(url)
                // Read on a software canvas (LogoTone); logos are small.
                .allowHardware(false)
                .size(wPx.coerceAtLeast(1), hPx.coerceAtLeast(1))
                .scale(coil3.size.Scale.FIT)
                .precision(coil3.size.Precision.INEXACT)
                .build()
            val r = coil3.SingletonImageLoader.get(ctx).execute(req)
            if (r is coil3.request.SuccessResult) {
                val bmp = r.image.toBitmap()
                bmp.asImageBitmap() to LogoTone.of(url, bmp)
            } else null
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    val shown = logo
    val plateTarget = when (shown?.second) {
        null -> cs.secondaryContainer
        // A light theme's plates are the other way round (plateColors).
        LogoTone.Tone.LIGHT -> if (com.fahadali.lumora.ui.m3e.isNight()) cs.surfaceContainerHighest else plateColors(cs).dark
        LogoTone.Tone.DARK -> if (com.fahadali.lumora.ui.m3e.isNight()) cs.inverseSurface else plateColors(cs).light
        LogoTone.Tone.MIXED -> if (com.fahadali.lumora.ui.m3e.isNight()) cs.surfaceBright else plateColors(cs).tonal
    }
    // W5: the fades are read where they are drawn (the plate's colour in drawBehind, the alphas in
    // the layers); composition only hears whether the monogram is still needed, once per change.
    val plate = animateColorAsState(plateTarget, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "plate")
    val logoAlpha = animateFloatAsState(if (shown != null) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "logo")
    val monogram by remember { derivedStateOf { logoAlpha.value < 1f } }
    Box(Modifier.size(size).drawBehind { drawRect(plate.value) }, contentAlignment = Alignment.Center) {
        if (monogram) {
            Text(
                ChannelShortName.of(name).ifEmpty { ChannelLogo.initials(name) }.ifEmpty { "#" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSecondaryContainer,
                maxLines = 1,
                modifier = Modifier.graphicsLayer { alpha = 1f - logoAlpha.value },
            )
        }
        if (shown != null) {
            Image(
                shown.first, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = size.width * PLATE_PAD_SHARE, vertical = size.height * PLATE_PAD_SHARE)
                    .graphicsLayer { alpha = logoAlpha.value },
            )
        }
    }
}

/** A loading tile: the shape of what comes, softly pulsing (no shimmer sweep). */
@Composable
private fun PlaceholderTile(t: LibraryTile.Placeholder, m: LibraryMetrics, width: Dp?) {
    val size = m.size(t.shape)
    val w = width ?: size.width
    val h = if (width != null && t.shape == LibraryRules.Shape.POSTER) width * 1.5f else size.height
    val wide = t.shape == LibraryRules.Shape.WIDE
    LumoraTileSlot(
        modifier = Modifier.width(w),
        pictureHeight = h,
        shape = MaterialTheme.shapes.large,
        lines = if (wide || !t.subtitle) 1 else 2,
        pulse = true,
        nameShare = if (wide) 0.6f else 0.8f,
    )
}

@Composable
private fun Placeholder(modifier: Modifier, shape: Shape) = LumoraPlaceholder(modifier, shape)

/**
 * The menu the fragment opened at [anchor], if it is this one: THE long-press menu of the app
 * (LumoraOverlay.menuAt: the same M3E menu, groups and Material Symbols as ItemActions' everywhere
 * else, the page dimmed under it with the pressed tile left lit), at a STILL copy of the tile's box
 * read now, so it never slides with a scrolling row. The slot itself is an empty point inside the
 * tile's picture box; it only keeps that box's coordinates (a reference, no work per frame). The
 * lit hole has the tile's own corners and closes once the tile leaves its spot (read only while
 * the page draws).
 */
@Composable
private fun MenuAt(ui: LibraryUi, anchor: String) {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Spacer(Modifier.size(0.dp).onPlaced { coords[0] = it })
    val menu = ui.menu?.takeIf { it.anchor == anchor } ?: return
    val activity = LocalActivity.current as? ComponentActivity
    // The tile's corners (the Continue card is extraLarge, every other tile large).
    val shape = if (anchor == CARD_ANCHOR) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large
    val density = LocalDensity.current
    LaunchedEffect(menu) {
        if (ui.menu !== menu) return@LaunchedEffect
        ui.menu = null
        val r = coords[0]?.pictureBoxInWindow() ?: return@LaunchedEffect
        if (activity == null) return@LaunchedEffect
        val corner = with(density) {
            shape.topStart.toPx(androidx.compose.ui.geometry.Size(r.width().toFloat(), r.height().toFloat()), density).toDp()
        }
        LumoraOverlay.menuAt(
            activity,
            r,
            menu.items,
            holeCorner = corner,
            boundsNow = { coords[0]?.pictureBoxInWindow() },
        )
    }
}

/** The picture box a [MenuAt] slot sits in, in window pixels (rounded); null when gone or empty. */
private fun LayoutCoordinates.pictureBoxInWindow(): android.graphics.Rect? {
    // parentLayoutCoordinates may only be read while attached (a tile scrolled away is not).
    if (!isAttached) return null
    val box = (parentLayoutCoordinates ?: this).takeIf { it.isAttached } ?: return null
    val r = box.boundsInWindow()
    if (r.width <= 0f || r.height <= 0f) return null
    return android.graphics.Rect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
}

// ── The Continue card ──

/**
 * The Continue card (docs 5.5): the most recent Continue-watching entry as the kit's
 * LumoraContinueCard (its own title's colours once its palette is known). [card] null: its
 * loading shape.
 */
@Composable
private fun ContinueCard(card: LibraryCard?, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    val size = m.card
    val shape = MaterialTheme.shapes.extraLarge
    if (card == null) {
        Placeholder(Modifier.padding(horizontal = m.inset).size(size), shape)
        return
    }
    val tile = card.tile
    val (wide, poster) = remember(tile) { LibraryArt.resumePictures(tile) }
    val key = remember(tile.p.url) { PaletteStore.keyFor(tile.p.url) }
    LumoraContinueCard(
        size = size, wide = wide, poster = poster, paletteKey = key, name = card.name,
        chip = card.chip, chipAccent = card.accent,
        onClick = { host.openTile(tile) }, onLongClick = { host.longPressTile(tile, CARD_ANCHOR) },
        modifier = Modifier.padding(horizontal = m.inset),
        logo = card.logo, line = card.line, progress = tile.look.progress?.let { it / 1000f },
        description = card.description,
        shape = shape,
        menu = { MenuAt(ui, CARD_ANCHOR) },
    )
}

// ── My List ──

/**
 * My List (docs 5.5, M3E): the header ("My List", "12 titles", the sort menu, See all), Movies |
 * Series as the kit's filter chips when both have titles, and a grid of posters (two rows; See
 * all N under it when there are more).
 */
@Composable
private fun MyListSection(s: LibrarySection.MyList, ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    var sortOpen by remember { mutableStateOf(false) }
    Column {
        LumoraRowHeader(
            s.title, subtitle = s.subtitle, inset = m.inset, loading = s.skeleton,
            onSeeAll = if (!s.skeleton && s.state == null) ({ host.seeAll(LibrarySection.KEY_MY_LIST) }) else null,
            trailing = if (s.skeleton) null else {
                {
                    Box {
                        // The header's action, in the header's ink as the See-all chevron beside it.
                        LumoraRowHeaderAction(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.m3l_sort), onClick = { sortOpen = true })
                        SortMenu(sortOpen, s.sort, onDismiss = { sortOpen = false }) { sortOpen = false; host.sortMyList(it) }
                    }
                }
            },
        )
        if (s.both) {
            Spacer(Modifier.height(8.dp))
            KindToggle(s.kind, loading = s.skeleton, m = m, onPick = host::pickMyList)
        }
        if (s.states.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            StateChips(s.states, s.state, m, host::pickListState)
        }
        Spacer(Modifier.height(HEADER_GAP + 2.dp))
        val columns = m.gridColumns
        // One state has no page of its own: the rest of it opens in place.
        var whole by rememberSaveable(s.state, s.kind) { mutableStateOf(false) }
        val shown = if (whole && s.state != null) s.tiles else s.tiles.take(columns * GRID_ROWS)
        shown.chunked(columns).forEach { row ->
            Row(
                Modifier.padding(start = m.inset, end = m.inset, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(POSTER_GUTTER_DP.dp),
            ) {
                row.forEach { t ->
                    Box(Modifier.width(m.gridTile)) {
                        Tile(t, ui, host, m, anchor = LibrarySection.KEY_MY_LIST + "/" + t.key, width = m.gridTile)
                    }
                }
            }
        }
        if (!s.skeleton && s.total > shown.size) {
            FilledTonalButton(
                onClick = { if (s.state != null) whole = true else host.seeAll(LibrarySection.KEY_MY_LIST) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(start = m.inset),
            ) {
                Text(stringResource(R.string.m3l_see_all_n, s.total))
            }
        }
    }
}

/** All | Watching | Plan to watch ...: the states My List's titles are in. */
@Composable
private fun StateChips(states: List<ListState>, now: ListState?, m: LibraryMetrics, onPick: (ListState?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(listOf<ListState?>(null) + states, key = { it?.name ?: "all" }) { state ->
            LumoraFilterChip(
                selected = state == now,
                onClick = { if (state != now) onPick(state) },
                label = stringResource(state?.label ?: R.string.all_sources),
                pill = true,
                modifier = Modifier.height(LumoraChipDefaults.Height),
            )
        }
    }
}

/**
 * Movies | Series: two of the kit's filter chips ([LumoraFilterChip], pill like Search's type chip),
 * the one shown selected: the kit's tonal "in use" fill with the tick in the accent, the other its
 * kind's glyph (the tick takes the glyph's place, so nothing moves on a switch). Round 1 critics: a
 * connected button group in solid primary was the loudest fill on the tab, and the same choice
 * looked three ways (here, Search, the title page's seasons). Loading: its two shapes.
 */
@Composable
private fun KindToggle(kind: String, loading: Boolean, m: LibraryMetrics, onPick: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            Placeholder(Modifier.width(KIND_CHIP_PLACEHOLDER).height(LumoraChipDefaults.Height), CircleShape)
            Placeholder(Modifier.width(KIND_CHIP_PLACEHOLDER).height(LumoraChipDefaults.Height), CircleShape)
            return@Row
        }
        val options = listOf(
            Triple(Kind.MOVIE, R.string.tab_movies, Icons.Rounded.Movie),
            Triple(Kind.SERIES, R.string.tab_series, Icons.Rounded.Tv),
        )
        options.forEach { (k, label, icon) ->
            val checked = kind == k
            LumoraFilterChip(
                selected = checked,
                onClick = { if (!checked) onPick(k) },
                label = stringResource(label),
                // Null when selected: the kit's tick.
                leadingIcon = if (checked) null else icon,
                pill = true,
                modifier = Modifier.height(LumoraChipDefaults.Height),
            )
        }
    }
}

/** A Movies / Series chip's loading shape: about the width of the chip it holds the place of. */
private val KIND_CHIP_PLACEHOLDER = 104.dp

/**
 * My List's sort: the kit's menu (LumoraDropMenu, the look of every long-press and chip menu: the
 * expressive group, the page-tinted container, the item shapes) under the sort button, the order in
 * use filled and ticked as a chip menu marks it (round 1 critics: a plain DropdownMenu with a
 * primary tick was one more menu look on the tab).
 */
@Composable
private fun SortMenu(open: Boolean, current: MyListSort, onDismiss: () -> Unit, onPick: (MyListSort) -> Unit) {
    val sorts = listOf(
        MyListSort.RECENT to R.string.m3l_sort_recent,
        MyListSort.TITLE to R.string.m3l_sort_title,
        MyListSort.RATING to R.string.m3l_sort_rating,
    )
    LumoraDropMenu(expanded = open, onDismiss = onDismiss) {
        sorts.forEachIndexed { i, (sort, label) ->
            LumoraDropMenuItem(
                label = stringResource(label),
                onClick = { onPick(sort) },
                index = i,
                count = sorts.size,
                checked = sort == current,
            )
        }
    }
}

// ── Cards ──

/**
 * Downloads (W6-DLVISIBLE), the tab's FIRST section, always there. With none: ONE compact line,
 * "Downloads · nothing yet", that opens Downloads (not a big empty state). With some: the header
 * (the line with the failed and paused counts first; it opens Downloads: See all) over up to four
 * rows in the line's order (failed, paused, running, queued, done; "N more in Downloads" as the
 * group's last row when there are more) as one segmented card group, live: a running one's percent and speed in its progress ring
 * (pause), a queued one's reason, a paused one (resume), a failed one's reason with ONE clear button
 * (Retry, or Choose another source), a finished one's art (lumoraGlow before its clip) and Play.
 * Only this section reads [LibraryUi.downloads]: its ~2 updates a second recompose nothing else.
 */
@Composable
private fun DownloadsSection(ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DownloadsList(ui, host, m)
        LibraryLine(LumoraIcons.onThisPhone, stringResource(R.string.local_title), m, host::openLocal)
    }
}

@Composable
private fun DownloadsList(ui: LibraryUi, host: LibraryHost, m: LibraryMetrics) {
    val d = ui.downloads
    if (d == null || d.count == 0) {
        DownloadsNothingYet(host, m)
        return
    }
    Column {
        // Capped with its rows (the inset on both sides and the Continue card's width): on the rail
        // the header ran the full width and its chevron floated ~175dp past the cards' end.
        LumoraRowHeader(
            stringResource(R.string.downloads), subtitle = d.summary, inset = m.inset, onSeeAll = host::openDownloads,
            modifier = Modifier.widthIn(max = m.card.width + m.inset * 2),
        )
        Spacer(Modifier.height(HEADER_GAP))
        // At most the Continue card's width, as the tools: the buttons stay near their rows unfolded.
        Column(
            Modifier.padding(horizontal = m.inset).widthIn(max = m.card.width),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            // The rows the section leaves out are said, as the group's last row ("2 more in Downloads").
            val more = (d.count - d.rows.size).coerceAtLeast(0)
            val count = d.rows.size + if (more > 0) 1 else 0
            d.rows.forEachIndexed { i, r ->
                androidx.compose.runtime.key(r.id) { DownloadRow(r, i, count, host) }
            }
            if (more > 0) DownloadsMore(more, count, host)
        }
    }
}

/**
 * The Downloads group's last row while Downloads holds more than the section shows: "2 more in
 * Downloads" and a chevron, its words lined up with the rows' titles; it opens Downloads.
 */
@Composable
private fun DownloadsMore(more: Int, count: Int, host: LibraryHost) {
    val cs = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = host::openDownloads,
        shapes = ListItemDefaults.segmentedShapes(index = count - 1, count = count),
        verticalAlignment = Alignment.CenterVertically,
        // As wide as a row's poster, so the words start under the titles.
        leadingContent = { Spacer(Modifier.width(DOWNLOAD_ART_WIDTH)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant) },
        colors = ListItemDefaults.segmentedColors(containerColor = cs.surfaceContainerHigh),
        content = {
            Text(
                pluralStringResource(R.plurals.dlr1_lib_more, more, more),
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** A Downloads row's poster width (LumoraDownloadArt's 2:3 poster). */
private val DOWNLOAD_ART_WIDTH = 44.dp

/** No downloads in this profile: one compact line (the download glyph, the words, a chevron) that opens Downloads. */
@Composable
private fun DownloadsNothingYet(host: LibraryHost, m: LibraryMetrics) =
    LibraryLine(LumoraIcons.download, stringResource(R.string.dlv_lib_nothing_yet), m, host::openDownloads)

/** One compact line: a glyph, the words, a chevron. */
@Composable
private fun LibraryLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, m: LibraryMetrics, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.padding(horizontal = m.inset).widthIn(max = m.card.width)) {
        SegmentedListItem(
            onClick = onClick,
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = {
                Box(Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = cs.onSecondaryContainer, modifier = Modifier.size(24.dp))
                }
            },
            trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant) },
            colors = ListItemDefaults.segmentedColors(containerColor = cs.surfaceContainerHigh),
            content = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
    }
}

/** One of Library's Downloads rows (see [DownloadsSection]); its press lights its picture in its title's colour. */
@Composable
private fun DownloadRow(r: LibraryDownloadRow, index: Int, count: Int, host: LibraryHost) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val failed = r.state == com.fahadali.lumora.data.download.DownloadItem.State.FAILED
    val done = r.state == com.fahadali.lumora.data.download.DownloadItem.State.DONE
    SegmentedListItem(
        onClick = { host.downloadTap(r.id) },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        verticalAlignment = Alignment.CenterVertically,
        interactionSource = press,
        leadingContent = {
            LumoraDownloadArt(r.art, r.title, r.wide, interaction = press, glowKey = r.glowKey, poster = r.poster, dim = failed)
        },
        trailingContent = when {
            // Failed: its button is in words, under its reason.
            failed -> null
            done -> {
                {
                    // Play in the ring's slot without its ring: the same slot and the same 40dp button
                    // as a running or paused row's, so the column of buttons lines up (round 2 critics:
                    // a bare 40dp button sat ~6dp right of the ringed rows' smaller circle).
                    LumoraDownloadRing(
                        progress = null,
                        moving = false,
                        icon = LumoraIcons.play,
                        description = stringResource(R.string.play),
                        onClick = { host.downloadAction(r.id) },
                        ring = false,
                    )
                }
            }
            else -> {
                {
                    val paused = r.state == com.fahadali.lumora.data.download.DownloadItem.State.PAUSED
                    LumoraDownloadRing(
                        progress = r.progress,
                        moving = r.moving,
                        // Paused: resume is "go on downloading" (the download glyph, as Download now),
                        // never Play: a finished row's Play below means "watch the file".
                        icon = if (r.waiting || paused) LumoraIcons.download else LumoraIcons.pause,
                        description = stringResource(
                            when {
                                r.waiting -> R.string.r2dl_download_now
                                paused -> R.string.download_resume
                                else -> R.string.download_pause
                            },
                        ),
                        onClick = { host.downloadAction(r.id) },
                    )
                }
            }
        },
        supportingContent = {
            Column {
                Text(r.line, color = if (failed) cs.error else Color.Unspecified, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (failed) {
                    LumoraDownloadFailedAction(r.chooseSource, onClick = { host.downloadAction(r.id) }, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        colors = ListItemDefaults.segmentedColors(containerColor = cs.surfaceContainerHigh),
        modifier = Modifier.semantics { contentDescription = r.description },
        content = { Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** IPTV's tools: the TV guide and Multi-view as one segmented card group. */
@Composable
private fun ToolsCard(s: LibrarySection.Tools, host: LibraryHost, m: LibraryMetrics) {
    val cs = MaterialTheme.colorScheme
    Column {
        LumoraRowHeader(s.title, inset = m.inset)
        Spacer(Modifier.height(HEADER_GAP))
        val tools = listOf(
            // The kit's glyphs (one meaning, one glyph): the guide is the timeline everywhere (the
            // long-press menus too); the calendar means Coming up (round 2 critics).
            Triple(LumoraIcons.guide, R.string.tv_guide, LibraryHost.TOOL_GUIDE),
            Triple(LumoraIcons.multiView, R.string.multiview, LibraryHost.TOOL_MULTIVIEW),
        )
        // At most the Continue card's width, as the Downloads card: the chevron stays near its label unfolded.
        Column(
            Modifier.padding(horizontal = m.inset).widthIn(max = m.card.width),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            tools.forEachIndexed { i, (icon, label, tool) ->
                SegmentedListItem(
                    onClick = { host.openTool(tool) },
                    shapes = ListItemDefaults.segmentedShapes(index = i, count = tools.size),
                    leadingContent = {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = cs.onSecondaryContainer, modifier = Modifier.size(24.dp))
                        }
                    },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant) },
                    colors = ListItemDefaults.segmentedColors(containerColor = cs.surfaceContainerHigh),
                    content = { Text(stringResource(label)) },
                )
            }
        }
    }
}

// ── Entrance ──

/**
 * The first fill's entrance: the sections on screen rise in one after another (the default spatial
 * spring); anything composed after the window lands in place. A data update mid-entrance never
 * leaves a section half in (the animation belongs to the item, not to the data).
 */
@Composable
private fun Modifier.riseIn(entrance: Long, index: Int): Modifier {
    val play = entrance > 0L && SystemClock.uptimeMillis() - entrance < ENTRANCE_WINDOW_MS
    val a = remember(entrance) { Animatable(if (play) 0f else 1f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    if (play) {
        LaunchedEffect(entrance) {
            delay(minOf(index, MAX_STAGGERED) * STAGGER_MS)
            a.animateTo(1f, spec)
        }
    }
    val rise = with(LocalDensity.current) { RISE.toPx() }
    return graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * rise
    }
}

/** The Continue card's menu anchor. */
internal const val CARD_ANCHOR = "cw_card"

private val FIRST_GAP = 8.dp

/** How much of the Downloads section must show under the status bar to count as on screen: the top strip's band and a row. */
private val DOWNLOADS_ON_SCREEN = 120.dp
private val SECTION_GAP = 28.dp
private val HEADER_GAP = 10.dp
/** Beside the title: the floating avatar chip's room. */
private val CHIP_ROOM = 64.dp
/** The title's top under the status bar: level with the avatar chip (Live TV's tab title too). */
private val TITLE_TOP = 14.dp
private val RISE = 16.dp
/** A channel card's press squish (the kit's tiles'). */
private const val CHANNEL_SQUISH = 0.95f
/** A channel card's glow at rest: lit like Channels' favourites, a share of the full halo. */
private const val CHANNEL_GLOW_REST = LumoraGlowDefaults.CHANNEL_REST
private const val GRID_ROWS = 2
private const val STAGGER_MS = 45L
private const val MAX_STAGGERED = 6
private const val ENTRANCE_WINDOW_MS = 900L
/** Nothing chosen yet for this long: the loading indicator comes in. */
private const val NOTHING_INDICATOR_DELAY_MS = 400L
/** A logo's room on its plate: this share of the plate on each side. */
private const val PLATE_PAD_SHARE = 0.16f

/** How many loading tiles a row of [shape] needs to fill [columnDp] (and a bit of the next). */
internal fun placeholderCount(shape: LibraryRules.Shape, columnDp: Int): Int =
    ceil(LibraryRules.visibleTiles(shape, columnDp)).toInt() + 1

/**
 * Lumora light for the library's own pages (History, Downloads, Coming up, New episodes): pages of
 * many titles wear the Library tab's colours, the last title palette the app showed ([LibraryScreen]
 * records Main's LumenHost palette while it is composed), so they read as the same app as the tab
 * they open from instead of a flat neutral page.
 */
internal object LibraryPalette {
    /** With a fixed App colour, that; and a title's own from before it was fixed (or the other way round) is forgotten. */
    var last: ArtPalette?
        get() = com.fahadali.lumora.ui.lumen.AppColour.palette ?: shown?.takeIf { !it.key.startsWith("app:") }
        set(value) { shown = value }

    @Volatile
    private var shown: ArtPalette? = null
}

/**
 * The palette a library page wears ([LibraryPalette.last]; before the app showed any, [lead]'s
 * cached palette, a title on the page: PaletteStore.keyFor of it, never decoded here). The first
 * palette the page shows is kept for as long as it lives (its key is saved: a fold or a restore
 * keeps it), so the page never changes colour under the user. Null: none known (the system palette).
 * Living art off: LumoraTitleTheme drops it.
 */
@Composable
internal fun rememberLibraryPalette(lead: String? = null): ArtPalette? {
    var savedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf(LibraryPalette.last ?: savedKey?.let { PaletteStore.cached(it) }) }
    val leadPalette = remember(lead) { lead?.let { PaletteStore.cached(it) } }
    LaunchedEffect(leadPalette) { if (chosen == null && leadPalette != null) chosen = leadPalette }
    LaunchedEffect(chosen) { chosen?.let { savedKey = it.key } }
    return chosen
}
