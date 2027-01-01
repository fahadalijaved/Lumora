@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.details

import com.fahadali.lumora.ui.common.tapHeard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import android.app.Activity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.m3e.findActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.fahadali.lumora.R
import com.fahadali.lumora.data.xtream.Episode
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadGlyphRing
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraStatusPill
import com.fahadali.lumora.ui.m3e.components.posterGridSpec
import com.fahadali.lumora.ui.m3e.components.lumoraTitleBrush
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.isNight
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import com.fahadali.lumora.ui.m3e.rememberListScrolling
import com.fahadali.lumora.ui.m3e.settings.SettingsSwitch
import com.fahadali.lumora.ui.m3e.rowHeader
import kotlinx.coroutines.launch

/** What the page's list is made of, in order (each with a stable key). */
internal sealed interface PageRow {
    val key: String

    data object Hero : PageRow { override val key = "hero" }
    data object Play : PageRow { override val key = "play" }
    data object Actions : PageRow { override val key = "actions" }
    data object Notify : PageRow { override val key = "notify" }
    data object Plot : PageRow { override val key = "plot" }
    /** Unfolded: Play, the actions and Notify in the column, the synopsis beside them. */
    data object Lead : PageRow { override val key = "lead" }
    data object Loading : PageRow { override val key = "loading" }
    data class Error(val note: ErrorNote) : PageRow { override val key = "error" }
    data object Tabs : PageRow { override val key = "tabs" }
    data object Find : PageRow { override val key = "find" }
    data object NoMatch : PageRow { override val key = "nomatch" }
    /**
     * One row of episode cards. Keyed by the chunk's first episode (season, number, id), unique per
     * chunk ([episodeRows] makes a repeat unique): a ~200-episode season no longer joins every
     * episode's id into a string each time the rows are worked out.
     */
    data class Episodes(val eps: List<Episode>, override val key: String) : PageRow
    data class Header(val title: String, val id: String) : PageRow { override val key = "h:$id" }
    data class Posters(val tiles: List<PosterTile>, val index: Int) : PageRow { override val key = "p:$index" }
    data class RelatedNote(val view: RelatedView) : PageRow { override val key = "rel" }
    data object Cast : PageRow { override val key = "cast" }
    data class Fact(val row: FactRow, val id: String) : PageRow { override val key = "f:$id" }
    data object Trailers : PageRow { override val key = "trailers" }
    data object Genres : PageRow { override val key = "genres" }
    data object MoreFromRow : PageRow { override val key = "morefrom" }
    data object SeriesRow : PageRow { override val key = "series" }
    data object FindHold : PageRow { override val key = "findhold" }
}

/**
 * [episodes] in rows of [columns] cards, each keyed by its first episode ("ep:season:number:id"). An
 * episode listed twice (a provider's duplicate) would repeat a key, which a lazy list refuses: the
 * repeat gets "#n" after it.
 */
internal fun episodeRows(episodes: List<Episode>, columns: Int): List<PageRow.Episodes> {
    if (episodes.isEmpty()) return emptyList()
    val seen = HashSet<String>()
    return episodes.chunked(columns.coerceAtLeast(1)).map { chunk ->
        val e = chunk.first()
        val base = "ep:${e.season}:${e.number}:${e.id}"
        var key = base
        var n = 1
        while (!seen.add(key)) key = "$base#${n++}"
        PageRow.Episodes(chunk, key)
    }
}

/** The section titles the rows carry (read once per configuration, outside the rows' derivation). */
internal class RowLabels(val cast: String, val trailers: String, val genres: String, val facts: String)

/** The page's sizes for the window it is in now (it lives through a fold). */
internal class PageMetrics(val widthDp: Int, val heightDp: Float) {
    val inset: Dp = CineSizes.insetDp(widthDp).dp
    val wide: Boolean = widthDp >= CineSizes.UNFOLDED_MIN_DP
    val column: Float = CineSizes.columnDp(widthDp)
    /**
     * The page's one column: the full width on the cover screen; wider, the title block's column
     * (CineSizes.columnDp: 520dp at most), so the title, Play, the actions, the synopsis and the tabs
     * all line up on one width instead of three.
     */
    val body: Dp = if (wide) minOf(column, widthDp - 2 * inset.value).dp else (widthDp - 2 * inset.value).dp
    // Wide, a little shorter: the art's top (often plain sky) stood as an empty band above the
    // picture, and the controls and the synopsis come up the page with it.
    // The cover screen's ends a title block under its picture (CineSizes.titleCoverHeaderDp).
    val heroHeight: Dp = minOf(CineSizes.titleHeaderHeightDp(widthDp, heightDp), heightDp * if (wide) 0.5f else 0.62f)
        .let { full -> if (wide) full else CineSizes.titleCoverHeaderDp(full, CineSizes.titleArtHeightDp(widthDp.toFloat(), full)) }.dp
    /**
     * Where the picture starts. Wide, it stands to the right of the title column instead of under
     * it (the NEW EPISODE badge and the SOUTH PARK logo sat on a face, the meta line on bright
     * snow): it starts past most of the column.
     */
    val artStart: Dp = if (wide) minOf(inset + column.dp * 0.6f, (widthDp * 0.42f).dp) else 0.dp
    /**
     * How tall the picture is drawn: the hero's height, but on the cover screen never so tall for
     * its width that a centre crop keeps only a sliver of a 16:9 backdrop (CineSizes.titleArtHeightDp,
     * [artCapped]): 307dp at the top of a 457dp hero, its foot fading out above the title block.
     * Wide, the picture stands beside the title column and keeps the hero's height (as before).
     */
    val artHeight: Dp = if (wide) heroHeight else CineSizes.titleArtHeightDp(widthDp - artStart.value, heroHeight.value).dp
    val artCapped: Boolean = artHeight < heroHeight
    val listDp: Int = widthDp - 2 * (CineSizes.insetDp(widthDp) - EpisodeRows.ROW_PAD_DP)
    val episodeColumns: Int = EpisodeRows.columns(listDp)
    val plotBelow: Boolean = EpisodeRows.plotBelow(listDp, episodeColumns)
    val still: CineSizes.Size = CineSizes.tile(CineSizes.Tile.STILL, widthDp, columnDp = EpisodeRows.rowContentDp(listDp, episodeColumns) - 24f)
    /** More like this: the kit's grid for the page (its columns; its tile width is the posters' decode). */
    val gridSpec = posterGridSpec(widthDp, CineSizes.insetDp(widthDp))
    val gridColumns: Int = gridSpec.columns
    /**
     * A grid poster's picture height: 2:3 of a tile at the page's own gap ([POSTER_GAP_DP]), one
     * height for every column (a column a pixel narrower no longer moves its caption).
     */
    val gridPicture: Dp = (gridTileDp(widthDp - 2 * inset.value, gridColumns, POSTER_GAP_DP.toFloat()) * 1.5f).dp

    private fun gridTileDp(contentDp: Float, columns: Int, gapDp: Float): Float =
        if (columns <= 0) 0f else ((contentDp - (columns - 1) * gapDp) / columns).coerceAtLeast(0f)
}

/**
 * The title page (docs/M3E_MIGRATION.md 4): one lazy list under a collapsing top bar. The bar is
 * clear over the art (only the back button), and turns solid with the title once the hero has gone
 * under it; the section tabs (and on Episodes the season chips) are pinned under it from the moment
 * they reach it. No background of its own with Living art on: the breathing field shows through.
 */
@Composable
fun DetailsScreen(ui: DetailsUi, host: DetailsHost) {
    val cs = MaterialTheme.colorScheme
    val dark = isNight()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .tapHeard()
            .then(if (ui.livingArt) Modifier else Modifier.background(cs.surface)),
    ) {
        val m = remember(maxWidth, maxHeight) { PageMetrics(maxWidth.value.toInt(), maxHeight.value) }
        val density = LocalDensity.current
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val barHeight = topInset + BAR_DP.dp
        val barPx = with(density) { barHeight.toPx() }
        val heroPx = with(density) { m.heroHeight.toPx() }
        val scope = rememberCoroutineScope()
        val list = ui.list

        // The rows are worked out from the page's state in a derived state: only a change of what
        // they are made of (an episode list, a section, the related grid) makes new rows, and equal
        // rows tell nobody. Never on a scroll or a palette frame.
        val labels = RowLabels(
            cast = stringResource(R.string.cast_title),
            trailers = stringResource(R.string.r2t_trailers),
            genres = stringResource(R.string.cine_title_genres),
            facts = stringResource(R.string.cine_title_facts),
        )
        val rows by remember(ui, m, labels.cast, labels.trailers, labels.genres, labels.facts) {
            derivedStateOf(structuralEqualityPolicy()) { pageRows(ui, m, labels) }
        }
        val tabsIndex = remember(rows) { rows.indexOf(PageRow.Tabs) }
        val firstEpisodeIndex = remember(rows) { rows.indexOfFirst { it is PageRow.Episodes || it is PageRow.Find } }

        // How far the hero has gone under the bar (0: all there, 1: gone): the bar's fill and title.
        // Read from the hero's laid-out foot (not the scroll offset against an assumed height), and
        // late: the band only starts once the foot is 1.5 bars down and is full when the foot is
        // half way up the bar, so it never cuts across art still on screen.
        val barFill by remember(heroPx, barPx) {
            derivedStateOf {
                val hero = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                if (hero == null) {
                    if (list.firstVisibleItemIndex > 0) 1f else 0f
                } else {
                    val foot = (hero.offset + hero.size).toFloat()
                    ((barPx * 1.5f - foot) / barPx).coerceIn(0f, 1f)
                }
            }
        }
        val pinned by remember(tabsIndex, barPx) {
            derivedStateOf {
                if (tabsIndex < 0) false
                else {
                    val tabs = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == tabsIndex }
                    if (tabs != null) tabs.offset < barPx else list.firstVisibleItemIndex > tabsIndex
                }
            }
        }

        androidx.compose.runtime.SideEffect { ui.debugPinned = pinned }
        // Status bar icons: white over the art; the page's own once the bar is solid in light mode.
        val view = LocalView.current
        LaunchedEffect(dark) {
            snapshotFlow { !dark && barFill > 0.5f }.collect { light ->
                val w = (view.context as? Activity)?.window ?: return@collect
                WindowInsetsControllerCompat(w, view).isAppearanceLightStatusBars = light
            }
        }

        // How far below the pinned block (or the solid bar) the list's fade-in runs (see the mask below).
        val maskBelowPx = with(density) { PINNED_MASK_BELOW_DP.dp.toPx() }

        // ── Landing on a section's top (round 1 critics, title page) ──
        // A section picked while the tabs are pinned (or docked at the bar's foot) lands at its top:
        // the tabs' row in the list right under the bar, the section's first row right under them.
        // The list starts under the bar (the bar is drawn over it), so the old jump to the first row
        // at -(pinnedPx + mask) left that row a bar's height under the band; and a short section
        // (Details & cast, More like this) could not scroll that far at all: the list stopped at its
        // end with the "Cast" heading or the first posters erased under the band. Landed, the tabs sit
        // where the pinned ones were (not pinned: the pinned block plus its mask is 40dp taller than
        // the tabs' own row, so a pinned landing always hid the first row's top).
        // [EndHold]: room past the last row, read by the list's measure (its bottom padding), made
        // generous for the landing and trimmed to what the section needs once it is laid out.
        val landingTop = kotlin.math.ceil(barPx).toInt()
        val bottomPad = bottomInset + 32.dp
        val hold = remember(bottomPad, density) { EndHold(bottomPad, density) }
        val basePx = with(density) { bottomPad.toPx() }
        val viewportPx = constraints.maxHeight.toFloat()
        val landing = remember { SectionLanding(ui.section) }
        // The hold trimmed to what the list needs to keep its place and (when the tabs' row is laid
        // out) to land the tabs at the bar's foot: never less, so trimming never moves the list.
        fun trimHold() {
            val h = hold.px.floatValue
            if (h <= 0f || hold.pending) return
            val info = list.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) return
            val height = info.viewportSize.height.toFloat().takeIf { it > 0f } ?: viewportPx
            val last = items.last()
            val tabs = items.firstOrNull { it.key == PageRow.Tabs.key }
            val tabsAbove = tabs == null && landing.tabsIndex in 0 until items.first().index
            val next = when {
                last.index == info.totalItemsCount - 1 -> {
                    val end = (last.offset + last.size).toFloat()
                    val keep = height - basePx - end
                    val need = if (tabs != null) height - basePx - landingTop - (end - tabs.offset) else 0f
                    kotlin.math.ceil(maxOf(keep, need, 0f)).let { if (it > 0f) it + 1f else 0f }
                }
                // The end below the screen with the tabs at (or above) the bar's foot: from the
                // tabs down the section runs past the screen, it needs no room.
                tabsAbove || (tabs != null && tabs.offset <= landingTop + basePx) -> 0f
                // The tabs lower down (back up toward the hero): not known yet, kept for the way down.
                else -> return
            }
            if (next < h) hold.px.floatValue = next
        }
        LaunchedEffect(hold, landingTop, viewportPx) {
            // Reads the layout only while there is room to trim: nothing at all with no hold.
            snapshotFlow { if (hold.px.floatValue > 0f) list.layoutInfo else null }.collect { if (it != null) trimHold() }
        }
        // Lands [index] at [offset] (scrolled past the top: negative is below the list's top) with
        // room to get there; [animate]: on the motion scheme's scroll (the season / find jumps).
        fun land(index: Int, offset: Int, animate: Boolean) {
            if (index < 0) return
            hold.px.floatValue = viewportPx
            hold.pending = true
            val gen = ++hold.generation
            if (!animate) list.requestScrollToItem(index, offset)
            scope.launch {
                try {
                    androidx.compose.runtime.withFrameNanos { }
                    if (animate) list.animateScrollToItem(index, offset)
                } finally {
                    if (hold.generation == gen) {
                        hold.pending = false
                        trimHold()
                    }
                }
            }
        }
        // The tabs' row at the bar's foot or above it (pinned), in the layout drawn now.
        fun tabsDocked(tabsAt: Int): Boolean {
            val tabs = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == PageRow.Tabs.key }
            return if (tabs != null) tabs.offset <= landingTop + 1 else tabsAt in 0 until list.firstVisibleItemIndex
        }
        val sectionScroll = remember { HashMap<DetailsSection, Pair<Int, Int>>() }
        // Every section change (a tab, the activity, a render) lands here, while the list still
        // holds the old section's layout: its place is kept for a return, and a docked page lands
        // the new section's top in this very frame (requestScrollToItem: no frame of the new rows
        // at the old place).
        val section = ui.section
        androidx.compose.runtime.SideEffect {
            val old = landing.section
            if (section != old) {
                landing.section = section
                val docked = tabsDocked(landing.tabsIndex)
                if (old != null) sectionScroll[old] = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
                if (old != null && section != null && docked && tabsIndex >= 0) {
                    val back = sectionScroll[section]?.takeIf { it.first > tabsIndex }
                    if (back != null) land(back.first, back.second, animate = false)
                    else land(tabsIndex, -landingTop, animate = false)
                }
            }
            landing.tabsIndex = tabsIndex
        }
        // An episode picked in the ratings: its card, under the bar and the tabs.
        val jump = ui.jumpTo
        LaunchedEffect(jump, rows) {
            if (jump == null) return@LaunchedEffect
            val at = rows.indexOfFirst { r -> r is PageRow.Episodes && r.eps.any { it.season == jump.first && it.number == jump.second } }
            if (at < 0) return@LaunchedEffect
            ui.jumpTo = null
            // Not pinned yet, the tabs' row will be by then: as tall as it stands in the list.
            val tabs = ui.pinnedPx.takeIf { it > 0f }?.toInt() ?: list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == PageRow.Tabs.key }?.size ?: 0
            // (And clear of the soft edge under them.)
            land(at, -landingTop - tabs - with(density) { 28.dp.roundToPx() }, animate = true)
        }
        val onSection: (DetailsSection) -> Unit = { s -> host.onSection(s) }
        val onSeason: (Int, Boolean) -> Unit = { i, fromPinned ->
            val docked = !fromPinned && tabsDocked(tabsIndex)
            host.onSeason(i)
            // From the pinned chips: the new season's top, as before (now with the tabs at the bar's
            // foot, the first episode under them). Docked: kept there (a shorter season can't clamp it down).
            if (fromPinned && firstEpisodeIndex >= 0) land(tabsIndex, -landingTop, animate = true)
            else if (docked) land(tabsIndex, -landingTop, animate = false)
        }

        // While the tabs are pinned, the list itself is erased under the band and its foot (a
        // DstIn mask, ending in a ramp around the foot's end): a card that has
        // scrolled up disappears under the band instead of ghosting, half-faded, through the foot
        // ("4. Big Gay Al's..." sliced under the chips, round 1 critics). Draw-only: the mask
        // reads pinnedPx in the draw phase, nothing runs while idle.
        // The list stays clear under the opaque band AND most of its foot, then comes back over a
        // ramp around the foot's end. A ramp over the whole foot left the
        // top card's title and play disc as a half-transparent ghost under the chips (round 1
        // critics, "Boat Ride", the Cast heading): text is gone before it nears the chips, and the
        // foot still softens the band's edge against the field.
        // Round 3 critics: a 6dp ramp at the foot's end still read as a guillotine (the stroke tops
        // of "4. Let Them Eat Goo", a still cut flat). The ramp now starts just inside the foot
        // ([PINNED_MASK_ABOVE_DP]) and runs [PINNED_MASK_BELOW_DP] past it, a cos ease, so a card
        // leaving the page fades out into the band and nothing shows as a hard sliver under it.
        val maskAbovePx = with(density) { PINNED_MASK_ABOVE_DP.dp.toPx() }
        // W5 rule 6: the resting glows (Play's halo, the episode stills, the trailer cards) hold
        // while the list scrolls. lumoraGlow reads this State in DRAW, so a scroll's start and end
        // redraw the lit tiles and recompose nothing.
        val scrolling = rememberListScrolling(list)
        // Living art on, the band is see-through (the field's lift, [rememberBarTint]): what makes
        // it a band is the list erased under it. While the bar fills over the art the content under
        // it fades out with the fill (the same strip and ease as the solid bar's mask, so the two
        // meet at fill 1), and the field itself shows through, a tone lighter: never a slab.
        val seeThrough = ui.livingArt
        CompositionLocalProvider(LocalListScrolling provides scrolling) {
            LazyColumn(
                state = list,
                modifier = Modifier
                    .fillMaxSize()
                    // The same fade under the solid bar before the tabs pin (the overview going up
                    // under it was cut flat too, "Aug 14, 1997" unfolded).
                    // W5: no full-size offscreen layer any more. Below the ramp the list draws as it
                    // is; only the ramp's own strip goes through a layer (the content once more, then
                    // the DstIn ease); nothing is drawn above it. The ease is one brush in the strip's
                    // own coordinates, built per size; pinned, pinnedPx and the bar's fill are read
                    // here, in the draw phase.
                    .drawWithCache {
                        val ramp = maskAbovePx + maskBelowPx
                        val stops = pinnedMaskStops(0f, 1f)
                        val mask = Brush.verticalGradient(*stops, startY = 0f, endY = ramp)
                        // The same ease turned over (opaque at the top): what a filling band erases.
                        val erase = Brush.verticalGradient(
                            *Array(stops.size) { i -> stops[i].first to Color.Black.copy(alpha = 1f - stops[i].second.alpha) },
                            startY = 0f,
                            endY = ramp,
                        )
                        val paint = Paint()
                        onDrawWithContent {
                            val masked = if (pinned) ui.pinnedPx > 0f else barFill >= 1f
                            if (!masked) {
                                val f = if (seeThrough) barFill else 0f
                                if (f <= 0f) drawContent()
                                else drawTopErased(start = (barPx - maskAbovePx).coerceAtLeast(0f), end = barPx + maskBelowPx, ramp, erase, paint, f)
                            } else {
                                val edge = barPx + if (pinned) ui.pinnedPx else 0f
                                val from = (edge - maskAbovePx).coerceAtLeast(0f)
                                drawBandFaded(vertical = true, start = from, end = edge + maskBelowPx, ramp, mask, paint, keepBefore = false, keepAfter = true)
                            }
                        }
                    }
                    // The list's content as one display list: the mask above draws it twice (below the
                    // ramp, and in the ramp's strip) by reference, never recording the rows twice.
                    .graphicsLayer(),
                // The bar's room at the end, plus the landing's hold (read in the list's measure).
                contentPadding = hold,
            ) {
                pageItems(rows, ui, host, m, pinned, onSection, onSeason) { findIndex ->
                    // The field right under the tabs (docked at the bar's foot); with no tabs, under
                    // the bar's fade.
                    if (tabsIndex >= 0) land(tabsIndex, -landingTop, animate = true)
                    else land(findIndex, -(landingTop + maskBelowPx.toInt()), animate = true)
                }
            }
        }

        // The bar: clear over the art, solid with the title past it. Its colour fades with the
        // page's palette: a State read only where it is drawn (the band, the foot, the back disc),
        // so a palette's 600 ms fade redraws them and recomposes nothing.
        val edgeTint = rememberBarTint(ui.livingArt, cs)
        val tint = { edgeTint.value }
        TopBar(ui, host, { barFill }, topInset, tint)
        // The tabs (and the seasons) pinned under it, and the band's soft foot: while the bar fills
        // over the art it melts into it over [EDGE_DP] instead of slicing the art with a hard edge.
        // A solid opaque bar has no foot: text vanishes under the opaque band (a long fade left the
        // synopsis ghosted under it); the see-through lift keeps its foot. The pinned block is the band's own surface plus a soft foot
        // ([PINNED_FOOT_DP]): episode cards slid under a hard straight cut against
        // the breathing field (round 3 critics). The foot counts in [DetailsUi.pinnedPx] (the
        // list's mask reads it). A section / season jump lands with the tabs docked instead (see
        // "Landing on a section's top"), so nothing it shows starts under the band.
        Column(Modifier.padding(top = barHeight).fillMaxWidth()) {
            if (pinned) {
                Column(Modifier.fillMaxWidth().onSizeChanged { ui.pinnedPx = it.height.toFloat() }) {
                    // The band runs a little past the chips ([PINNED_SOLID_DP], still opaque), so a
                    // card's top never sits flush under the chip row, then melts out over a foot long
                    // enough to read as an edge ([PINNED_FOOT_DP], a cos ease: round 3 critics saw
                    // "4. Big Gay Al's..." sliced 4dp under the chips with the old 12dp foot).
                    Column(Modifier.fillMaxWidth().drawBehind { drawRect(tint()) }) {
                        SectionHeader(ui, m, onSection, { onSeason(it, true) }, host, menus = true)
                        Spacer(Modifier.height(PINNED_SOLID_DP.dp))
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(PINNED_FOOT_DP.dp)
                            // The stops follow the tint in the cache (rebuilt only while it fades).
                            .drawWithCache {
                                val brush = Brush.verticalGradient(*pinnedFootStops(tint()))
                                onDrawBehind { drawRect(brush) }
                            },
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(EDGE_DP.dp)
                    // Opaque band (Living art off): only while the bar is filling over the art;
                    // once it is solid (or the tabs are pinned) content goes under a hard, opaque
                    // edge, never half-faded behind it. See-through band (the field's lift): with
                    // the band, solid too, so the lift melts into the field instead of ending in a
                    // hard line (round 4 critics); the list under it is already erased / easing
                    // back in over the same strip, so no text ghosts under it. Pinned: the pinned
                    // block's own foot.
                    .graphicsLayer {
                        alpha = when {
                            pinned -> 0f
                            seeThrough -> barFill
                            else -> 1f - kotlin.math.abs(2f * barFill - 1f)
                        }
                    }
                    .drawWithCache {
                        val t = tint()
                        // To the tint at alpha 0 (not transparent black): no grey mid-tone in the ease.
                        val brush = Brush.verticalGradient(0f to t, 0.4f to t.copy(alpha = t.alpha * 0.6f), 1f to t.copy(alpha = 0f))
                        onDrawBehind { drawRect(brush) }
                    },
            )
        }
        LumoraSnackbarHost(
            ui.snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        )
        ui.dialog?.let { d ->
            AlertDialog(
                onDismissRequest = { ui.dialog = null },
                title = { Text(d.title) },
                text = { Text(d.message) },
                confirmButton = {
                    TextButton(onClick = { ui.dialog = null; d.onConfirm() }, shapes = ButtonDefaults.shapes()) { Text(d.confirm) }
                },
                dismissButton = {
                    TextButton(onClick = { ui.dialog = null; d.onDismiss?.invoke() }, shapes = ButtonDefaults.shapes()) { Text(d.dismiss) }
                },
            )
        }
    }
}

/**
 * The rows of the page for what is known now (the sections' content after the tabs). Plain code over
 * [ui]'s state (DetailsScreen derives it, so it reruns only when what it reads changes).
 */
internal fun pageRows(ui: DetailsUi, m: PageMetrics, labels: RowLabels): List<PageRow> {
    val rows = ArrayList<PageRow>(48)
    rows += PageRow.Hero
    if (m.wide) {
        rows += PageRow.Lead
    } else {
        rows += PageRow.Play
        rows += PageRow.Actions
        rows += PageRow.Notify
        rows += PageRow.Plot
    }
    if (ui.loading) rows += PageRow.Loading
    val error = ui.error
    if (error != null && !error.episodesOnly) rows += PageRow.Error(error)
    val sections = ui.sections
    val section = ui.section.takeIf { sections.isNotEmpty() }
    val seasonsRow = section == DetailsSection.EPISODES && ui.seasons.size > 1
    if (sections.size > 1 || seasonsRow) rows += PageRow.Tabs
    when (section) {
        DetailsSection.EPISODES -> {
            if (ui.findShown) rows += PageRow.Find
            if (ui.noMatch) rows += PageRow.NoMatch
            if (error != null && error.episodesOnly) rows += PageRow.Error(error)
            rows += episodeRows(ui.episodes, m.episodeColumns)
            if (ui.findShown && ui.query.isNotEmpty()) rows += PageRow.FindHold
        }
        DetailsSection.MORE -> {
            if (sections.size == 1) rows += PageRow.Header(ui.relatedTitle, "related")
            val tiles = moreTiles(ui.seriesParts, ui.related)
            if (tiles == null) rows += PageRow.RelatedNote(ui.related)
            else tiles.chunked(m.gridColumns).forEachIndexed { i, c -> rows += PageRow.Posters(c, i) }
        }
        DetailsSection.DETAILS -> {
            if (ui.cast.isNotEmpty()) {
                rows += PageRow.Header(labels.cast, "cast")
                rows += PageRow.Cast
            }
            ui.crew?.let { rows += PageRow.Fact(it, "crew") }
            ui.filmSeries?.let {
                rows += PageRow.Header(it.title, "series")
                rows += PageRow.SeriesRow
            }
            if (ui.trailers.isNotEmpty()) {
                rows += PageRow.Header(labels.trailers, "trailers")
                rows += PageRow.Trailers
            }
            if (ui.genres.isNotEmpty()) {
                rows += PageRow.Header(labels.genres, "genres")
                rows += PageRow.Genres
            }
            if (ui.facts.isNotEmpty()) {
                rows += PageRow.Header(labels.facts, "facts")
                ui.facts.forEachIndexed { i, f -> rows += PageRow.Fact(f, "$i") }
            }
            ui.moreFrom?.let {
                rows += PageRow.Header(it.title, "morefrom")
                rows += PageRow.MoreFromRow
            }
        }
        null -> Unit
    }
    return rows
}

private fun LazyListScope.pageItems(
    rows: List<PageRow>,
    ui: DetailsUi,
    host: DetailsHost,
    m: PageMetrics,
    pinned: Boolean,
    onSection: (DetailsSection) -> Unit,
    onSeason: (Int, Boolean) -> Unit,
    onFindFocused: (Int) -> Unit,
) {
    itemsIndexed(rows, key = { _, r -> r.key }, contentType = { _, r -> r::class }) { index, row ->
        when (row) {
            PageRow.Hero -> Hero(ui, host, m)
            PageRow.Play -> PlayBlock(ui, host, m)
            PageRow.Actions -> ActionGroup(ui, host, m)
            PageRow.Notify -> NotifyCard(ui, host, m)
            PageRow.Plot -> Synopsis(ui, m)
            PageRow.Lead -> LeadBlock(ui, host, m)
            PageRow.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                LumoraLoading()
            }
            is PageRow.Error -> ErrorBlock(row.note, host, m)
            PageRow.Tabs -> Box(Modifier.padding(top = 8.dp)) { SectionHeader(ui, m, onSection, { onSeason(it, false) }, host, menus = !pinned) }
            PageRow.Find -> FindField(ui, host, m) { onFindFocused(index) }
            PageRow.NoMatch -> Text(
                stringResource(R.string.r2d_find_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = m.inset, vertical = 24.dp),
            )
            is PageRow.Episodes -> EpisodeRow(row.eps, ui, host, m)
            is PageRow.Header -> SectionTitle(row.title, m)
            is PageRow.Posters -> PosterGridRow(row.tiles, ui, host, m)
            is PageRow.RelatedNote -> RelatedNote(row.view, ui, host, m)
            PageRow.Cast -> CastRow(ui, host, m)
            is PageRow.Fact -> FactItem(row.row, "fact:${row.id}", ui, host, m)
            PageRow.Trailers -> TrailerRowView(ui, host, m)
            PageRow.Genres -> GenreChips(ui, m)
            PageRow.MoreFromRow -> ui.moreFrom?.let { MoreFromRowView(it, "mf", ui, host, m) }
            PageRow.SeriesRow -> ui.filmSeries?.let { MoreFromRowView(it, "se", ui, host, m) }
            PageRow.FindHold -> Spacer(Modifier.height((m.heightDp * 0.7f).dp))
        }
    }
}

// ── The bar ──

@Composable
private fun TopBar(ui: DetailsUi, host: DetailsHost, fill: () -> Float, topInset: Dp, tint: () -> Color) {
    // The band and the title read the fill in the draw phase, after this frame's layout, so they
    // always match where the list is (a section switch that moves the list never shows one frame
    // of the band over the art). The tint too: nothing here recomposes on a scroll or a fade.
    val cs = MaterialTheme.colorScheme
    val back = com.fahadali.lumora.ui.m3e.components.barColors()
    val disc = back.container
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(tint(), alpha = fill()) }
            .padding(top = topInset)
            .height(BAR_DP.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = host::onBack,
            shapes = IconButtonDefaults.shapes(),
            // Over the art: the tonal disc (it needs a ground there). On the band: the band's own
            // colour, so the filled bar reads as one M3E top app bar with a plain icon button.
            // The container is clear and the disc is drawn inside the button's (squishing) clip,
            // its colour lerped from the bar's fill in the draw phase. A see-through band (the
            // field's lift) is already drawn under the button: the disc fades out into it instead
            // (lerped to the lift, the disc would stack a second lift there: a faint disc).
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = Color.Transparent,
                contentColor = back.content,
            ),
            modifier = Modifier.size(48.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val t = tint()
                        val f = fill()
                        if (t.alpha >= 1f) drawRect(androidx.compose.ui.graphics.lerp(disc, t, f))
                        else if (f < 1f) drawRect(disc, alpha = 1f - f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        }
        // The collapsed bar's title on the header face, as the kit's LumoraTopAppBar collapses to
        // and every row header (round 1 critics: Roboto Flex here, Google Sans Rounded elsewhere).
        Text(
            ui.title,
            style = MaterialTheme.typography.rowHeader,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 12.dp, end = 8.dp)
                .weight(1f)
                .graphicsLayer {
                    val f = fill()
                    alpha = f
                    translationY = (1f - f) * 8.dp.toPx()
                },
        )
    }
}

/**
 * The collapsed bar's (and the pinned tabs') fill. Living art on: a see-through LIFT over the
 * breathing field itself (round 4 critics): the list is erased under the band (see the list's
 * mask), so the band is the field that runs on under it plus one tone of light in the field's own
 * hue ([barLift]), the way an M3 scrolled top app bar is one container tone OVER its page. The old
 * opaque estimate of the field's colour (deep a little toward mid) rendered a tone UNDER the real
 * field (Inception: bar (0,26,38) on a (3,42,56) field) and ended in a hard 1px edge: a dark slab
 * over the page. Living art off (no field): the scheme's surfaceContainer, opaque, one tone over
 * the page's surface, as before. A palette change fades with the page's own 600 ms.
 *
 * W5: the fade's State itself, never its value: callers read it only in the draw phase (the band,
 * the pinned block and its foot, the bar's foot, the back disc), so the 600 ms fade redraws those
 * and recomposes nothing. The target is worked out from the palette (a change of palette: once).
 */
@Composable
private fun rememberBarTint(livingArt: Boolean, cs: androidx.compose.material3.ColorScheme): State<Color> {
    val context = LocalContext.current
    val host = remember(context) {
        (context.findActivity() as? androidx.fragment.app.FragmentActivity)?.let { com.fahadali.lumora.ui.lumen.LumenHost.of(it) }
    }
    val palette = if (livingArt && host != null) host.palette.collectAsStateWithLifecycle() else null
    val fallback = cs.surfaceContainer
    val target by remember(palette, fallback, livingArt, context) {
        derivedStateOf {
            if (!livingArt) fallback
            // No host palette (yet): the field is the system palette's, so is its lift.
            else barLift(palette?.value ?: com.fahadali.lumora.ui.lumen.ArtPalette.system(context))
        }
    }
    return androidx.compose.animation.animateColorAsState(
        target,
        animationSpec = androidx.compose.animation.core.tween(600, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "barTint",
    )
}

/**
 * The band's lift over the field: a light tone ([BAR_LIFT_L]) in the hue the field is steered to
 * (FieldBitmap mixes every pixel toward the page's [Roles.mid]), softly coloured, at
 * [BAR_LIFT_ALPHA]. Over the field (dark, Y <= 0.042) that is about 6 L* lighter wherever the band
 * lies, whatever the field does under it: the M3 scrolled bar's surface -> surfaceContainer step,
 * in the title's colour. White ink keeps 9:1 or more over the field's brightest pixel lifted.
 */
private fun barLift(p: com.fahadali.lumora.ui.lumen.ArtPalette): Color {
    val lch = com.fahadali.lumora.ui.lumen.Oklch.toLch(p.page(true).mid)
    val argb = com.fahadali.lumora.ui.lumen.Oklch.fromLch(BAR_LIFT_L, minOf(lch[1] * BAR_LIFT_C_SHARE, BAR_LIFT_MAX_C), lch[2])
    return Color(argb).copy(alpha = BAR_LIFT_ALPHA)
}

// The lift: one tone of light over the field (M3's level-2 tonal elevation is 8% of a light tone),
// in the field's hue at a soft chroma, never a different colour.
private const val BAR_LIFT_L = 0.90f
private const val BAR_LIFT_C_SHARE = 0.6f
private const val BAR_LIFT_MAX_C = 0.06f
private const val BAR_LIFT_ALPHA = 0.08f

/** The band's soft foot under the bar / the pinned block. */
private const val EDGE_DP = 24

/** The pinned band's opaque run under the season chips, before its foot starts. */
private const val PINNED_SOLID_DP = 8

/** The pinned tabs' foot: the band melting into the field (the list is clear under most of it). */
private const val PINNED_FOOT_DP = 16

/** Where the list's fade-in ramp starts: this far above the pinned foot's end (clear above it). */
private const val PINNED_MASK_ABOVE_DP = 4

/** Where the list's fade-in ramp ends: this far below the pinned foot's end (opaque past it). */
private const val PINNED_MASK_BELOW_DP = 24

/**
 * The page list's bottom padding: [base] (the gesture bar and a margin) plus [px], the room a
 * section's landing needs past the last row (DetailsScreen's "Landing on a section's top"). Read in
 * the list's measure (one state read), so a landing's hold is in place for the very measure that
 * lands it, and a change remeasures the list without recomposing the page.
 */
private class EndHold(private val base: Dp, private val density: androidx.compose.ui.unit.Density) : PaddingValues {
    val px = androidx.compose.runtime.mutableFloatStateOf(0f)

    /** A landing asked for and not laid out yet: the trim waits for it ([generation]: the latest). */
    var pending = false
    var generation = 0

    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection): Dp = 0.dp
    override fun calculateTopPadding(): Dp = 0.dp
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection): Dp = 0.dp
    override fun calculateBottomPadding(): Dp {
        val h = px.floatValue
        return if (h <= 0f) base else base + with(density) { h.toDp() }
    }
}

/** The section the page last showed and where its tabs' row was (the old layout's, for a landing). */
private class SectionLanding(var section: DetailsSection?) {
    var tabsIndex = -1
}

/** The list's mask under the pinned block: clear down to [from], a cos ease to opaque at [to]. */
private fun pinnedMaskStops(from: Float, to: Float): Array<Pair<Float, Color>> {
    val a = from.coerceIn(0f, 1f)
    val b = to.coerceIn(a, 1f)
    return Array(11) { i ->
        when (i) {
            0 -> 0f to Color.Transparent
            10 -> 1f to Color.Black
            else -> {
                val t = (i - 1) / 8f
                (a + (b - a) * t) to Color.Black.copy(alpha = 0.5f - 0.5f * kotlin.math.cos(Math.PI * t).toFloat())
            }
        }
    }
}

/** A cos ease from the band's colour to clear (the curve the shell's protection uses). */
private fun pinnedFootStops(tint: Color): Array<Pair<Float, Color>> = Array(9) { i ->
    val t = i / 8f
    t to tint.copy(alpha = tint.alpha * (0.5f + 0.5f * kotlin.math.cos(Math.PI * t).toFloat()))
}

/**
 * The content with its top erased by [amount] (0..1): above [start] by [amount] itself, from
 * [start] to [end] px by [amount] times [erase]'s ease (opaque at the top, clear at its end; built
 * for a ramp [length] long and stretched, as [drawBandFaded]'s mask). At [amount] 1 this is
 * exactly [drawBandFaded] with the turned-over ease and keepBefore = false: the see-through band
 * filling over the art meets the solid bar's mask. Below [end] the content draws as it is; only the
 * strip above it goes through a layer, bounded to it (W5 rule 2), and only while the bar fills.
 */
private fun ContentDrawScope.drawTopErased(
    start: Float,
    end: Float,
    length: Float,
    erase: Brush,
    paint: Paint,
    amount: Float,
) {
    val w = size.width
    val h = size.height
    val a = start.coerceIn(0f, h)
    val b = end.coerceIn(a, h)
    if (b < h) clipRect(top = b) { this@drawTopErased.drawContent() }
    if (b <= 0f) return
    val strip = Rect(0f, 0f, w, b)
    val canvas = drawContext.canvas
    canvas.saveLayer(strip, paint)
    clipRect(strip.left, strip.top, strip.right, strip.bottom) {
        this@drawTopErased.drawContent()
        if (a > 0f) drawRect(Color.Black, size = Size(w, a), alpha = amount, blendMode = BlendMode.DstOut)
        if (b > a && length > 0f) {
            val stretch = (end - start) / length
            withTransform({
                translate(top = start)
                scale(1f, stretch, pivot = Offset.Zero)
            }) {
                drawRect(erase, size = Size(w, length), alpha = amount, blendMode = BlendMode.DstOut)
            }
        }
    }
    canvas.restore()
}

/**
 * The content with a fade over one band, [start] to [end] px (down when [vertical], else across),
 * without a full-size offscreen layer (docs/M3E_MIGRATION.md "Performance (W5)" 2): the content
 * before the band ([keepBefore]) and after it ([keepAfter]) is drawn as it is, clipped; only the
 * band goes through a layer, bounded to it: the content once more, then [mask] with DstIn.
 * [mask] is built in the band's own coordinates for a band [length] long (0 at its start) and
 * stretched to the band's real length, so a caller builds it once per size, never per frame.
 * What lies on neither kept side of the band is not drawn at all.
 */
private fun ContentDrawScope.drawBandFaded(
    vertical: Boolean,
    start: Float,
    end: Float,
    length: Float,
    mask: Brush,
    paint: Paint,
    keepBefore: Boolean,
    keepAfter: Boolean,
) {
    val w = size.width
    val h = size.height
    val limit = if (vertical) h else w
    val a = start.coerceIn(0f, limit)
    val b = end.coerceIn(a, limit)
    if (keepBefore && a > 0f) {
        if (vertical) clipRect(bottom = a) { this@drawBandFaded.drawContent() }
        else clipRect(right = a) { this@drawBandFaded.drawContent() }
    }
    if (keepAfter && b < limit) {
        if (vertical) clipRect(top = b) { this@drawBandFaded.drawContent() }
        else clipRect(left = b) { this@drawBandFaded.drawContent() }
    }
    if (b <= a || length <= 0f) return
    val band = if (vertical) Rect(0f, a, w, b) else Rect(a, 0f, b, h)
    val canvas = drawContext.canvas
    canvas.saveLayer(band, paint)
    clipRect(band.left, band.top, band.right, band.bottom) {
        this@drawBandFaded.drawContent()
        // The mask from the band's real start, stretched to its real length (a band cut short at
        // the edge keeps its whole ease, as the old full-height gradient's stops did).
        val stretch = (end - start) / length
        withTransform({
            if (vertical) {
                translate(top = start)
                scale(1f, stretch, pivot = Offset.Zero)
            } else {
                translate(left = start)
                scale(stretch, 1f, pivot = Offset.Zero)
            }
        }) {
            drawRect(mask, size = if (vertical) Size(w, length) else Size(length, h), blendMode = BlendMode.DstIn)
        }
    }
    canvas.restore()
}

// ── The hero ──

@Composable
private fun Hero(ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val dark = isNight()
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    // The title block rises in once per visit (a fold, a section change or a restore never replays
    // it: ui.entered). The backdrop has no inner zoom of its own any more (W5): the page already
    // grows out of the tapped tile (Navigator's scale-up) or in on the page transition, and a
    // second 1.12 → 1 zoom inside that window animation was a double zoom, redrawn every frame.
    val rise = remember { Animatable(if (ui.entered) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!ui.entered) {
            rise.animateTo(1f, motion.slowSpatialSpec())
            ui.entered = true
        }
    }
    // Dark, its foot fades into the page. A light page can't take that fade (near-black ran into
    // cream over a few dp and read as a fault, 2026-12-22): there the picture ends in rounded
    // corners, dark to its edge, as Home's hero card stands on the page.
    val fadeDp = m.heroHeight * 0.22f
    val ground = remember(cs.primary) { androidx.compose.ui.graphics.lerp(Color(0xFF0B0B0C), cs.primary, 0.12f) }
    val list = ui.list
    Box(
        Modifier
            .fillMaxWidth()
            .height(m.heroHeight)
            .then(if (dark) Modifier.clipToBounds() else Modifier.clip(RoundedCornerShape(bottomStart = LIGHT_CORNER, bottomEnd = LIGHT_CORNER)).background(ground)),
    ) {
        // The art, fading at its foot into what is under the page (the field, or the surface).
        // W5: the foot's fade goes through a layer bounded to the fade band (the parallax moves the
        // picture under it every scroll frame); above the band the art draws as it is.
        Box(
            if (!dark) Modifier.fillMaxSize() else Modifier
                .fillMaxSize()
                .drawWithCache {
                    val fadePx = fadeDp.toPx().coerceIn(0f, size.height)
                    val mask = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = 0f, endY = fadePx)
                    val paint = Paint()
                    onDrawWithContent {
                        val from = size.height - fadePx
                        drawBandFaded(vertical = true, start = from, end = size.height, fadePx, mask, paint, keepBefore = true, keepAfter = false)
                    }
                }
                // The stack as one display list, drawn twice by reference.
                .graphicsLayer(),
        ) {
            val parallax = Modifier.graphicsLayer {
                val y = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 0f
                translationY = y * 0.45f
            }
            // No art at all: the title's own colours (capped, only where the picture goes: below
            // it the title block stands on what is under the page, never on a colour the art has
            // nothing to do with).
            if (!m.artCapped) Box(Modifier.fillMaxSize().background(lumoraTitleBrush(ui.title)))
            // Wide, the picture stands to the right of the title column instead of under it (the
            // NEW EPISODE badge and the SOUTH PARK logo sat on a face, the meta line on bright snow):
            // it starts past most of the column (m.artStart) and fades in from its left edge, so the
            // logo, the meta line and the badge are over the title's own colours. The fade goes
            // through a layer bounded to its ramp (38% of the picture's width); past it the picture
            // draws as is.
            Box(
                if (!m.wide) Modifier.fillMaxSize() else Modifier
                    .fillMaxSize()
                    .padding(start = m.artStart)
                    .drawWithCache {
                        val rampPx = size.width * WIDE_ART_RAMP
                        val mask = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = rampPx)
                        val paint = Paint()
                        onDrawWithContent {
                            drawBandFaded(vertical = false, start = 0f, end = rampPx, rampPx, mask, paint, keepBefore = false, keepAfter = true)
                        }
                    }
                    .graphicsLayer(),
            ) {
            // Capped (the cover screen, m.artCapped): the picture is 5:4 at the hero's top, not the
            // whole 555dp hero (a centre crop that tall kept only the middle 39% of a 16:9 backdrop:
            // South Park without Stan, Cartman a sliver, 125dp of plain sky over them). It moves
            // with the parallax as one piece, and its foot fades out (a layer bounded to the fade
            // band, drawn inside the parallax layer: a scroll only moves it) into what is under the
            // page, where the title block stands under the scrim.
            Box(
                if (!m.artCapped) Modifier.fillMaxSize() else Modifier
                    .fillMaxWidth()
                    .height(m.artHeight)
                    .then(parallax)
                    .drawWithCache {
                        val fadePx = size.height * ART_FOOT_FADE
                        val mask = Brush.verticalGradient(
                            0f to Color.Black,
                            0.5f to Color.Black.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = fadePx,
                        )
                        val paint = Paint()
                        onDrawWithContent {
                            val from = size.height - fadePx
                            drawBandFaded(vertical = true, start = from, end = size.height, fadePx, mask, paint, keepBefore = true, keepAfter = false)
                        }
                    }
                    .graphicsLayer(),
            ) {
            if (m.artCapped) Box(Modifier.fillMaxSize().background(lumoraTitleBrush(ui.title)))
            Crossfade(ui.backdrop != null, animationSpec = motion.slowEffectsSpec(), label = "art") { real ->
                val bmp = if (real) ui.backdrop else ui.poster
                if (bmp != null) {
                    // Behind the poster cover, use a wash decoded once off the main thread
                    // (LumoraSoftArt), and it is drawn scaled up with filtering. No blur pass, on
                    // every API level. Cropped a little above the middle: where a crop is
                    // vertical (the portrait stand-in, a box wider than the art) the faces stay.
                    Image(
                        bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = ART_ALIGNMENT,
                        filterQuality = if (real) FilterQuality.Medium else FilterQuality.Low,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (m.artCapped) Modifier else parallax),
                    )
                }
                if (!real) ui.posterCover?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.78f).padding(top = 12.dp))
                }
            }
            }
            }
            // The scrim: the back button's corner, clear through the middle, dark under the title.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.40f),
                            0.22f to Color.Transparent,
                            0.45f to Color.Black.copy(alpha = 0.06f),
                            0.72f to Color.Black.copy(alpha = 0.50f),
                            1f to Color.Black.copy(alpha = 0.82f),
                        ),
                    ),
            )
            if (m.wide) {
                // Wide, the title block stands at the left over the art's middle (light skies and
                // snow showed through the meta line): a start-to-end scrim measured on the text
                // column itself, dark under the whole column and gone a little past its end, so
                // the right of the picture stays clear. Drawn once per size (no per-frame work).
                val textEnd = m.inset + m.column.dp
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val end = textEnd.toPx()
                            val stop = (end + 160.dp.toPx()).coerceAtMost(size.width)
                            val brush = Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = 0.80f),
                                (end * 0.55f / stop) to Color.Black.copy(alpha = 0.70f),
                                (end / stop) to Color.Black.copy(alpha = 0.42f),
                                1f to Color.Transparent,
                                startX = 0f,
                                endX = stop,
                            )
                            onDrawBehind { drawRect(brush) }
                        },
                )
            }
        }
        // The pad under the title block (light: clear of the picture's round corners).
        val footPad = heroFootPad(dark)
        TitleBlock(
            ui, m,
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = m.inset, end = m.inset, bottom = footPad)
                .width(m.column.dp)
                .graphicsLayer {
                    alpha = rise.value.coerceIn(0f, 1f)
                    translationY = (1f - rise.value) * 32.dp.toPx()
                },
        )
    }
}

/**
 * [logo] cut to its visible pixels (alpha over [LOGO_ALPHA_MIN]), worked out once per logo off the
 * main thread; null while that runs (a few ms; the title's cross-fade covers it). A logo with no
 * margin, or one that can't be read, is drawn whole.
 */
@Composable
private fun rememberTrimmedLogo(logo: ImageBitmap): BitmapPainter? {
    // The hero item is disposed when it scrolls off (a section switch that scrolls the list) and
    // made again when it comes back: the bounds are kept per logo, so it comes back with its logo
    // in the first frame instead of an empty gap that blinks to the logo a moment later.
    val painter by produceState(LogoTrim.cached(logo), logo) {
        if (value != null) return@produceState
        val r = withContext(Dispatchers.Default) {
            try {
                visibleBounds(logo.asAndroidBitmap())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        LogoTrim.put(logo, r)
        value = LogoTrim.painter(logo, r)
    }
    return painter
}

/** Each logo's visible bounds, worked out once (weak keys: the logo's bitmap owns the entry). */
private object LogoTrim {
    private val NONE = android.graphics.Rect()
    private val bounds = java.util.WeakHashMap<ImageBitmap, android.graphics.Rect>()

    @Synchronized
    fun put(logo: ImageBitmap, r: android.graphics.Rect?) {
        bounds[logo] = r ?: NONE
    }

    @Synchronized
    fun cached(logo: ImageBitmap): BitmapPainter? {
        val r = bounds[logo] ?: return null
        return painter(logo, r.takeIf { it !== NONE })
    }

    fun painter(logo: ImageBitmap, r: android.graphics.Rect?): BitmapPainter =
        if (r == null || (r.left == 0 && r.top == 0 && r.width() == logo.width && r.height() == logo.height)) {
            BitmapPainter(logo)
        } else {
            BitmapPainter(logo, IntOffset(r.left, r.top), IntSize(r.width(), r.height()))
        }
}

/** The bounds of [b]'s visible pixels; null: nothing visible (draw it whole). */
private fun visibleBounds(src: android.graphics.Bitmap): android.graphics.Rect? {
    val b = if (src.config == android.graphics.Bitmap.Config.HARDWARE) src.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else src
    val w = b.width
    val h = b.height
    if (w <= 0 || h <= 0) return null
    val row = IntArray(w)
    var left = w
    var right = -1
    var top = -1
    var bottom = -1
    for (y in 0 until h) {
        b.getPixels(row, 0, w, 0, y, w, 1)
        var first = -1
        var last = -1
        for (x in 0 until w) {
            if ((row[x] ushr 24) > LOGO_ALPHA_MIN) {
                if (first < 0) first = x
                last = x
            }
        }
        if (first < 0) continue
        if (top < 0) top = y
        bottom = y
        if (first < left) left = first
        if (last > right) right = last
    }
    if (b !== src) b.recycle()
    if (top < 0) return null
    return android.graphics.Rect(left, top, right + 1, bottom + 1)
}

private const val LOGO_ALPHA_MIN = 16

/** The hero's title block's pad under its foot (light: clear of the picture's round corners). */
private fun heroFootPad(dark: Boolean): Dp = if (dark) 8.dp else 22.dp

/** The title block's meta line ("Movie · 2010 · 2h 28m · Adventure, Sci-Fi"): its type and its lines. */
@Composable
private fun metaLineStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)

private const val META_LINES = 2
/** The title block's gap between its parts, and its IMDb row's height. */
private const val TITLE_GAP_DP = 10
private const val IMDB_ROW_DP = 26

/**
 * Wide only: how far the meta line's top sits above the hero's foot, plus the pad under it. The
 * synopsis beside Play lifts by this much, so it starts level with the meta line instead of
 * leaving an empty hole to the right of the logo and the meta.
 *
 * Worked out in composition from what [TitleBlock]'s foot shows (the meta line measured at the
 * block's width, the IMDb row, the gap between them), so the right column moves in the SAME frame
 * as the foot. It was measured from the hero's layout and handed to the row through state: the
 * row followed a frame later, and a page caught at that frame had its synopsis, people, genres
 * and tabs ~30dp low (level with the IMDb row), then jumped (round 1). Keep it in step with the
 * foot in [TitleBlock].
 */
@Composable
private fun leadLift(ui: DetailsUi, m: PageMetrics): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = metaLineStyle()
    val line = ui.metaLine
    val row = ui.imdb != null || ui.titleMode == TitleMode.HELD
    val widthPx = with(density) { m.column.dp.roundToPx() }
    val metaPx = remember(line, widthPx, style, measurer) {
        if (line.isEmpty() || widthPx <= 0) 0
        else measurer.measure(
            line, style, overflow = TextOverflow.Ellipsis, maxLines = META_LINES, constraints = Constraints(maxWidth = widthPx),
        ).size.height
    }
    if (metaPx == 0 && !row) return 0.dp
    val footPx = with(density) {
        metaPx +
            (if (row) IMDB_ROW_DP.dp.roundToPx() else 0) +
            (if (metaPx > 0 && row) TITLE_GAP_DP.dp.roundToPx() else 0)
    }
    return with(density) { footPx.toDp() } + heroFootPad(isNight())
}

@Composable
private fun TitleBlock(ui: DetailsUi, m: PageMetrics, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val box = CineSizes.logoBox(m.column, m.widthDp, title = true)
    val imdb = ui.imdb
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(TITLE_GAP_DP.dp),
    ) {
        // The title: its logo, or its name; the box keeps its height whichever shows. The callout
        // sits just over what is DRAWN (inside the box, on the logo's own foot-aligned height), never
        // on top of an empty box above a wide, short logo (INCEPTION: the badge floated ~60dp up).
        Box(Modifier.fillMaxWidth().heightIn(min = box.h.dp), contentAlignment = Alignment.BottomStart) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(ui.callout != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    val c = ui.callout
                    if (c != null) {
                        // THE status badge (LumoraStatusPill), the same shape, case and colour role as
                        // the tiles' and the Continue card's: news ("NEW EPISODE", "PREMIERES FRI, 14 NOV")
                        // in the state colour and in capitals like the tiles' status labels; an award
                        // on the quiet dark pill, in its own words.
                        val locale = LocalConfiguration.current.locales[0]
                        LumoraStatusPill(if (c.news) c.text.uppercase(locale) else c.text, accent = c.news)
                    }
                }
                Crossfade(ui.titleMode, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "title") { mode ->
                    when (mode) {
                        TitleMode.LOGO -> ui.logo?.let { logo ->
                            val halo = ui.logoHalo
                            // Drawn from its visible bounds: a logo PNG's transparent margin pushed the
                            // title ~70dp in from the meta line and Play (South Park).
                            val trimmed = rememberTrimmedLogo(logo)
                            if (trimmed == null) {
                                Spacer(Modifier.width(box.w.dp))
                                return@let
                            }
                            // Aspect-fit in the box, as tall as it is drawn: a wide logo's box is
                            // its own height, so nothing above it waits on empty space.
                            val ratio = trimmed.intrinsicSize.let { if (it.width > 0f && it.height > 0f) it.height / it.width else box.h.toFloat() / box.w }
                            val drawnH = minOf(box.h.toFloat(), box.w * ratio)
                            val drawnW = if (box.w * ratio > box.h) box.h / ratio else box.w.toFloat()
                            Image(
                                trimmed,
                                contentDescription = ui.title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier
                                    .width(drawnW.dp)
                                    .height(drawnH.dp)
                                    .then(
                                        if (halo != null) Modifier.drawBehind {
                                            // A soft light (or shade) behind it, never a visible shape.
                                            drawRect(
                                                Brush.radialGradient(
                                                    0f to Color(halo).copy(alpha = 0.32f),
                                                    0.55f to Color(halo).copy(alpha = 0.12f),
                                                    1f to Color.Transparent,
                                                    center = Offset(size.width * 0.35f, size.height * 0.6f),
                                                    radius = size.width * 0.55f,
                                                ),
                                            )
                                        } else Modifier,
                                    ),
                            )
                        }
                        TitleMode.TEXT -> Text(
                            ui.title,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Held: the box's own min height keeps the place (nothing drawn yet).
                        TitleMode.HELD -> Spacer(Modifier.width(box.w.dp))
                    }
                }
            }
        }
        // The foot: the meta line over the IMDb row. leadLift works out its height from the same
        // style, lines, row height and gap: keep them in step.
        if (ui.metaLine.isNotEmpty()) {
            Text(
                ui.metaLine,
                style = metaLineStyle(),
                color = Color.White.copy(alpha = 0.86f),
                maxLines = META_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (imdb != null || ui.titleMode == TitleMode.HELD) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(IMDB_ROW_DP.dp),
            ) {
                if (imdb != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFF5C518))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        // A line of its own height: the page's (24sp) didn't fit in this row and pushed the letters to the badge's foot.
                        Text(
                            "IMDb",
                            color = Color.Black,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 16.sp),
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Text(
                        imdb,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

// ── Play, where you are ──

@Composable
private fun PlayBlock(ui: DetailsUi, host: DetailsHost, m: PageMetrics, place: Modifier? = null) {
    val cs = MaterialTheme.colorScheme
    val h = 64.dp
    val haptics = LocalHapticFeedback.current
    // The main action is always lit: a soft halo in the title's colour (the page's palette), brighter
    // while pressed. No rim: the button's corners squish on press.
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shapes = ButtonDefaults.shapesFor(h)
    Column(
        (place ?: Modifier.padding(horizontal = m.inset).then(if (m.wide) Modifier.width(m.body) else Modifier.fillMaxWidth()))
            .padding(top = 16.dp),
    ) {
        Box {
            // M3E's split button (the owner's yes, 2026-12-24): Play, and beside it the sources, which a long-press on Play
            // hid from almost everyone. One halo around both: it is one action, lit as before. Alone where Play opens the
            // list anyway.
            val split = ui.pickable && ui.playShown
            val long = Modifier.longPressFirst(ui.playShown) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                host.onPlayLong()
            }
            val lit = Modifier
                .fillMaxWidth()
                .height(h)
                .graphicsLayer { alpha = if (ui.playShown) 1f else 0f }
                .lumoraGlow(
                    if (split) CircleShape else shapes.shape, press,
                    rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false,
                )
            if (split) {
                SplitButtonLayout(
                    modifier = lit,
                    leadingButton = {
                        SplitButtonDefaults.LeadingButton(
                            onClick = host::onPlay,
                            shapes = SplitButtonDefaults.leadingButtonShapesFor(h),
                            contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
                            interactionSource = press,
                            modifier = Modifier.fillMaxWidth().height(h).then(long),
                        ) { PlayFace(ui, h) }
                    },
                    trailingButton = {
                        SplitButtonDefaults.TrailingButton(
                            onClick = host::onPickSource,
                            shapes = SplitButtonDefaults.trailingButtonShapesFor(h),
                            contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(h),
                            modifier = Modifier.height(h),
                        ) {
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.choose_source),
                                modifier = Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(h)),
                            )
                        }
                    },
                )
            } else {
                Button(
                    onClick = host::onPlay,
                    shapes = shapes,
                    contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
                    interactionSource = press,
                    modifier = lit.then(long),
                    enabled = ui.playShown,
                ) { PlayFace(ui, h) }
            }
            AnchorMenu(ui, DetailsActivity.MENU_PLAY)
        }
        val where = ui.where
        val hold = ui.whereHold
        AnimatedVisibility(
            where != null || hold != null,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(Modifier.padding(top = 10.dp).graphicsLayer { alpha = if (where == null) 0f else 1f }) {
                val f = where?.fraction
                if (f != null || (where == null && hold == true)) {
                    LinearWavyProgressIndicator(
                        progress = { (f ?: 0f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(10.dp),
                        waveSpeed = 0.dp,
                        wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        where?.line.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val again = where?.startOver
                    if (again != null) {
                        TextButton(
                            onClick = again,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.semantics { where.startOverLabel?.let { contentDescription = it } },
                        ) { Text(stringResource(R.string.start_over)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayFace(ui: DetailsUi, h: Dp) {
    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
    Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
    Text(ui.playLabel, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * A long-press that the button under it never sees as a click: the press is watched on the
 * initial pass, and once it is long the rest of the gesture is consumed.
 */
private fun Modifier.longPressFirst(enabled: Boolean, onLong: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(onLong) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
            if (up == null) {
                onLong()
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
            }
        }
    }

// ── The quick actions: one connected group ──

private class Action(
    val key: String,
    val label: String,
    val description: String,
    val icon: ImageVector,
    val checked: Boolean,
    val toggle: Boolean,
    val onClick: () -> Unit,
    /** A download on its way: its glyph in the kit's ring ([progress]: the fraction, null with no total yet). */
    val ring: Boolean = false,
    val progress: Float? = null,
    /** The ring waves while it runs; queued or paused it lies flat and still. */
    val moving: Boolean = false,
    /** The glyph's own colour: a failed download's error role, a downloaded one's accent (state, not a fill). */
    val tint: Color? = null,
    /** A failed download: TalkBack's action is the label ("Retry"), its description says why it failed. */
    val error: Boolean = false,
    /** What the face says when [label] can't fit even with the group's room shared out ("42%" for "Downloading"). */
    val short: String? = null,
)

@Composable
private fun ActionGroup(ui: DetailsUi, host: DetailsHost, m: PageMetrics, place: Modifier? = null) {
    val cs = MaterialTheme.colorScheme
    val h = 68.dp
    val actions = buildList {
        add(Action(
            "list", stringResource(R.string.my_list),
            stringResource(if (ui.favorite) R.string.in_my_list else R.string.my_list),
            // The kit's My List pair (one meaning, one glyph: the long-press menus' and the
            // poster badge's bookmark), never + / tick.
            if (ui.favorite) LumoraIcons.inMyList else LumoraIcons.myList, ui.favorite, true, host::onToggleList,
        ))
        if (ui.showWatched) add(Action(
            "watched", stringResource(R.string.watched),
            stringResource(if (ui.watchedOn) R.string.watched else R.string.mark_watched),
            if (ui.watchedOn) Icons.Rounded.CheckCircle else Icons.Outlined.CheckCircle, ui.watchedOn, true, host::onToggleWatched,
        ))
        if (ui.playsOn) add(Action(
            "tv", stringResource(R.string.cast_tv), stringResource(R.string.cast), LumoraIcons.cast, false, false, host::onPlayOn,
        ))
        if (ui.trailer != null) add(Action(
            "trailer", stringResource(R.string.trailer), stringResource(R.string.trailer), Icons.Rounded.SmartDisplay, false, false, host::onTrailer,
        ))
        if (ui.showDownload) {
            val d = ui.download
            val onItsWay = d.state == DownloadFaceRules.ON_ITS_WAY
            add(Action(
                "download", d.label.ifEmpty { stringResource(R.string.download) }, d.description.ifEmpty { stringResource(R.string.download) },
                when (d.state) {
                    DownloadFaceRules.DONE -> Icons.Rounded.DownloadDone
                    DownloadFaceRules.FAILED -> LumoraIcons.error
                    else -> Icons.Rounded.Download
                },
                // Not a toggle, so never "checked": a checked button of the group turns into a
                // primary-filled circle (a second primary fill under Play, its label cut by the
                // circle). Its state is the glyph: the tick in the accent, the error glyph in the
                // error role on the same tonal fill as its siblings, the ring while on its way.
                checked = false, toggle = false, onClick = host::onDownload,
                ring = onItsWay,
                progress = if (onItsWay) d.progress.takeIf { it >= 0f } else null,
                moving = onItsWay && !d.queued,
                tint = when (d.state) {
                    DownloadFaceRules.DONE -> cs.primary
                    DownloadFaceRules.FAILED -> cs.error
                    else -> null
                },
                error = d.state == DownloadFaceRules.FAILED,
                short = d.short.ifEmpty { null },
            ))
        }
        // With seasons it stands first in their row; a show of one season has no such row.
        if (ui.showAny && ui.seasons.size <= 1) add(Action(
            "any", stringResource(R.string.any_episode), stringResource(R.string.any_episode), Icons.Rounded.Casino, false, false, host::onAnyEpisode,
        ))
        if (ui.showShare) add(Action(
            "share", stringResource(R.string.share), stringResource(R.string.share), Icons.Rounded.Share, false, false, host::onShare,
        ))
    }
    Box(
        // As wide as Play: one block of controls.
        (place ?: Modifier.padding(horizontal = m.inset).then(if (m.wide) Modifier.width(m.body) else Modifier.fillMaxWidth()))
            .padding(top = 12.dp)
            .height(h),
    ) {
        AnimatedVisibility(ui.actionsShown, enter = fadeIn(MaterialTheme.motionScheme.slowEffectsSpec()), exit = fadeOut()) {
            ActionRow(actions, h, ui)
        }
    }
}

/**
 * The quick actions as one connected M3E group whose labels are all ONE size, on one line, never
 * cut ([fitActions]): the buttons share the row equally while every label fits its share (the
 * group as it always was); a longer one ("Downloading", "Downloaded", "New source" on the cover
 * screen, a fifth of 384dp) takes the width it needs and the others share the rest
 * ([ActionWidths]). A width that changes with the download's state moves on the motion scheme's
 * spatial spring, read in layout (no recomposition per frame).
 */
@Composable
private fun ActionRow(available: List<Action>, h: Dp, ui: DetailsUi) {
    val base = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // The widest short label (a percent): its room never changes while the percent ticks.
    val shortSample = stringResource(R.string.w6p_download_percent, 100)
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var open by remember { mutableStateOf(false) }
        val capacity = (maxWidth.value / (82f * density.fontScale.coerceAtLeast(1f))).toInt().coerceAtLeast(2)
        val overflow = if (available.size <= capacity) emptyList() else
            available.sortedBy { listOf("share", "any", "trailer", "watched", "list", "download").indexOf(it.key) }
                .take(available.size - capacity + 1)
        val actions = if (overflow.isEmpty()) available else {
            val more = Action("more", stringResource(R.string.cine_title_more), stringResource(R.string.more_options),
                Icons.Rounded.MoreVert, false, false, { open = true })
            Box(Modifier.align(Alignment.BottomEnd)) {
                LumoraDropMenu(expanded = open, onDismiss = { open = false }) {
                    overflow.asReversed().forEachIndexed { i, action ->
                        LumoraDropMenuItem(action.description, { open = false; action.onClick() }, i, overflow.size, icon = action.icon)
                    }
                }
            }
            (available - overflow.toSet()) + more
        }
        val gapPx = with(density) { ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx() }
        val room = if (constraints.hasBoundedWidth) (constraints.maxWidth - gapPx * (actions.size - 1)).coerceAtLeast(0) else 0
        val labels = actions.map { it.label }
        val shorts = actions.map { it.short != null }
        val fit = remember(labels, shorts, room, base, density, shortSample) {
            fitActions(measurer, labels, shorts, shortSample, room.toFloat(), base, density)
        }
        val widths = actions.mapIndexed { i, a ->
            key(a.key) { animateFloatAsState(fit.widths.getOrElse(i) { 1f }, spec, label = "action_width") }
        }
        Layout(
            content = {
                actions.forEachIndexed { i, a ->
                    key(a.key) {
                        val text = if (fit.useShort.getOrElse(i) { false }) a.short ?: a.label else a.label
                        ActionButton(a, i, actions.size, h, fit.style, text, ui)
                    }
                }
            },
        ) { measurables, c ->
            val n = measurables.size
            val gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
            val total = (c.maxWidth - gap * (n - 1)).coerceAtLeast(0)
            var sum = 0f
            for (i in 0 until n) sum += widths.getOrNull(i)?.value?.coerceAtLeast(1f) ?: 1f
            var used = 0
            val placeables = measurables.mapIndexed { i, m ->
                val share = widths.getOrNull(i)?.value?.coerceAtLeast(1f) ?: 1f
                val w = if (i == n - 1) total - used else (total * share / sum).roundToInt().coerceIn(0, total - used)
                used += w
                m.measure(Constraints.fixed(w.coerceAtLeast(0), c.maxHeight))
            }
            layout(c.maxWidth, c.maxHeight) {
                var x = 0
                placeables.forEach { p ->
                    p.placeRelative(x, 0)
                    x += p.width + gap
                }
            }
        }
    }
}

/** One action of the group: a tonal M3E toggle button, its connected shape by its place. */
@Composable
private fun ActionButton(a: Action, index: Int, count: Int, h: Dp, style: TextStyle, text: String, ui: DetailsUi) {
    val cs = MaterialTheme.colorScheme
    val shapes = when {
        count == 1 -> ToggleButtonDefaults.shapesFor(h)
        index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        index == count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
    }
    Box {
        ToggleButton(
            checked = a.checked,
            onCheckedChange = { a.onClick() },
            shapes = shapes,
            colors = ToggleButtonDefaults.colors(
                containerColor = cs.secondaryContainer,
                contentColor = cs.onSecondaryContainer,
                checkedContainerColor = cs.primary,
                checkedContentColor = cs.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = ACTION_PAD_H, vertical = 6.dp),
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (a.toggle) Modifier.semantics { contentDescription = a.description }
                    else Modifier.clearAndSetSemantics {
                        role = Role.Button
                        contentDescription = a.description
                        // A failed download: the description says why, the action says what a tap does.
                        onClick(label = if (a.error) a.label else null) { a.onClick(); true }
                    },
                ),
        ) {
            ActionFace(a, style, text)
        }
        if (a.key == "download") AnchorMenu(ui, DetailsActivity.MENU_DOWNLOAD)
    }
}

/**
 * An action's icon over its one-line label, the same box and the same line for every action of the
 * group (a download on its way: the kit's glyph ring in that box, with a visible track; failed: the
 * error glyph in the error role).
 */
@Composable
private fun ActionFace(a: Action, style: TextStyle, text: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(ACTION_ICON_BOX), contentAlignment = Alignment.Center) {
            if (a.ring) {
                LumoraDownloadGlyphRing(a.progress, a.moving, a.icon, size = ACTION_ICON_BOX)
            } else {
                Icon(a.icon, contentDescription = null, tint = a.tint ?: LocalContentColor.current, modifier = Modifier.size(24.dp))
            }
        }
        Text(
            text,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** How the group sets its labels: [style] for all of them, which say their short form, each button's width (px). */
private class ActionFit(val style: TextStyle, val useShort: BooleanArray, val widths: FloatArray)

/**
 * The group's one label size and its widths in [room] px: the style's own size if every label fits
 * with the room shared out ([ActionWidths.of]), then with the download's short form; else the
 * whole group steps down together (without letter spacing) to [ActionWidths.MIN_SP], so the labels
 * stay one size. Only a font too large for even that cuts a label (in proportion to what each needs).
 */
private fun fitActions(
    measurer: TextMeasurer,
    labels: List<String>,
    shorts: List<Boolean>,
    shortSample: String,
    room: Float,
    base: TextStyle,
    density: Density,
): ActionFit {
    val n = labels.size
    val pad = with(density) { (ACTION_PAD_H * 2 + ACTION_SLACK).toPx() }
    val icon = with(density) { ACTION_ICON_BOX.toPx() }
    fun need(text: String, style: TextStyle): Float =
        maxOf(icon, measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.toFloat()) + pad
    val anyShort = shorts.any { it }
    fun attempt(style: TextStyle, short: Boolean): ActionFit? {
        if (short && !anyShort) return null
        val use = BooleanArray(n) { short && shorts[it] }
        val needs = FloatArray(n) { need(if (use[it]) shortSample else labels[it], style) }
        return ActionWidths.of(needs, room)?.let { ActionFit(style, use, it) }
    }
    if (n == 0 || room <= 0f) return ActionFit(base, BooleanArray(n), FloatArray(n) { 1f })
    attempt(base, short = false)?.let { return it }
    attempt(base, short = true)?.let { return it }
    var size = base.fontSize.value - ActionWidths.STEP_SP
    while (size >= ActionWidths.MIN_SP - 0.01f) {
        val s = base.copy(fontSize = size.sp, letterSpacing = 0.sp)
        attempt(s, short = false)?.let { return it }
        attempt(s, short = true)?.let { return it }
        size -= ActionWidths.STEP_SP
    }
    val s = base.copy(fontSize = ActionWidths.MIN_SP.sp, letterSpacing = 0.sp)
    val use = BooleanArray(n) { shorts[it] }
    return ActionFit(s, use, FloatArray(n) { need(if (use[it]) shortSample else labels[it], s) })
}

/**
 * The quick actions' widths (pure; DownloadFaceRulesTest): every button at least what its face
 * needs, in the row's room.
 */
internal object ActionWidths {
    /** The smallest the group's labels get (all together) before one is cut. */
    const val MIN_SP = 10f
    /** How the group's label size steps down. */
    const val STEP_SP = 0.5f

    /**
     * Each button's width from what its face needs ([needs]) in [room]: equal shares while every
     * face fits its share; else a face that needs more than its share takes what it needs and the
     * others share what is left equally (again, until every share holds its face). Null: the faces
     * don't fit side by side (the labels must get smaller).
     */
    fun of(needs: FloatArray, room: Float): FloatArray? {
        val n = needs.size
        if (n == 0) return FloatArray(0)
        if (needs.sum() > room) return null
        val own = BooleanArray(n)
        var left = room
        var free = n
        var share = left / free
        while (free > 0) {
            var grew = false
            for (i in 0 until n) {
                if (!own[i] && needs[i] > share) {
                    own[i] = true
                    left -= needs[i]
                    free--
                    grew = true
                }
            }
            if (!grew) break
            if (free > 0) share = left / free
        }
        // Every face took what it needs: what is left goes to all of them alike.
        return if (free == 0) FloatArray(n) { needs[it] + left / n } else FloatArray(n) { if (own[it]) needs[it] else share }
    }
}

/** The actions' inside padding, their icon box and a hair of room so a measured label never lands on its edge. */
private val ACTION_PAD_H = 2.dp
private val ACTION_ICON_BOX = 28.dp
private val ACTION_SLACK = 2.dp

// ── Notify me ──

@Composable
private fun NotifyCard(ui: DetailsUi, host: DetailsHost, m: PageMetrics, place: Modifier? = null) {
    val cs = MaterialTheme.colorScheme
    val state = stringResource(if (ui.notifyOn) R.string.on else R.string.off)
    AnimatedVisibility(
        ui.notifyShown,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Box((place ?: Modifier.padding(start = m.inset, end = m.inset)).padding(top = 16.dp)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.r2d_notify_title)) },
                supportingContent = { Text(stringResource(R.string.r2d_notify_summary)) },
                trailingContent = { SettingsSwitch(ui.notifyOn) },
                colors = ListItemDefaults.colors(containerColor = cs.surfaceContainerHigh),
                modifier = Modifier
                    .then(if (m.wide && place == null) Modifier.width(m.body) else Modifier.fillMaxWidth())
                    .clip(RoundedCornerShape(28.dp))
                    .clickable(role = Role.Switch) { host.onNotify(!ui.notifyOn) }
                    .semantics { stateDescription = state },
            )
        }
    }
}

// ── The synopsis ──

@Composable
private fun Synopsis(ui: DetailsUi, m: PageMetrics, place: Modifier? = null, lines: Int = PLOT_LINES) {
    val plot = ui.plot ?: return
    val style = MaterialTheme.typography.bodyLarge
    val measurer = rememberTextMeasurer()
    Column(
        (place ?: Modifier.padding(horizontal = m.inset).then(if (m.wide) Modifier.width(m.body) else Modifier.fillMaxWidth()))
            .padding(top = 20.dp)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        // Whether the plot is cut short is decided BEFORE the first layout, at the column's real
        // width, so "More" is there on the first frame (it popped in after onTextLayout and pushed
        // the tabs and everything below down by a line).
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = constraints.maxWidth
            val overflow = remember(plot, width, lines, style) {
                width > 0 && width != Constraints.Infinity &&
                    measurer.measure(plot, style, overflow = TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = width)).hasVisualOverflow
            }
            val long = overflow || ui.plotExpanded
            Column {
                Text(
                    plot,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (ui.plotExpanded) Int.MAX_VALUE else lines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = long, onClickLabel = null) { ui.plotExpanded = !ui.plotExpanded },
                )
                if (long) {
                    TextButton(
                        onClick = { ui.plotExpanded = !ui.plotExpanded },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.offset(x = (-12).dp),
                    ) {
                        Text(stringResource(if (ui.plotExpanded) R.string.cine_title_less else R.string.cine_title_more), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// ── Unfolded: the controls and the synopsis side by side ──

/**
 * On a wide window the title block's column (Play, the actions, Notify) keeps its width at the
 * start, and the synopsis takes the rest of the row beside it, so the page reads across the whole
 * window instead of leaving the right side empty (the desk is gone for good).
 */
@Composable
private fun LeadBlock(ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(LEAD_GAP_DP.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.width(m.body)) {
            val fill = Modifier.fillMaxWidth()
            PlayBlock(ui, host, m, fill)
            ActionGroup(ui, host, m, fill)
            NotifyCard(ui, host, m, fill)
        }
        // The synopsis starts level with the meta line beside the logo (it reaches up into the
        // hero's dark foot, so the right column has no hole above it); with no meta line, level
        // with the top of Play (Play's 16dp, less the synopsis' own 20dp).
        // A light page's ink can't be read on that dark foot: there it starts level with Play (2026-12-22).
        val lift = if (isNight()) leadLift(ui, m) else 0.dp
        // Beside the tall block of controls the synopsis gets more lines, and the title's people
        // and genres follow it, so the right column fills the height of Play and the actions
        // instead of three lines over an empty hole.
        // Lifted by a layout, not an offset: the column also takes the lift off the height it
        // reports, or the row kept the unlifted height and left an empty band above the tabs.
        val up = if (lift > 0.dp) 20.dp + lift else 4.dp
        Column(Modifier.weight(1f).liftedBy(up)) {
            Synopsis(ui, m, Modifier.fillMaxWidth(), lines = WIDE_PLOT_LINES)
            LeadFacts(ui)
            if (ui.genres.isNotEmpty()) {
                GenreChips(ui, m, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** Wide only: the crew line and the first of the cast, as plain lines (Details & cast has them in full). */
@Composable
private fun LeadFacts(ui: DetailsUi) {
    val cs = MaterialTheme.colorScheme
    val crew = ui.crew
    val cast = ui.cast.take(LEAD_CAST).joinToString(", ") { it.name }
    if (crew == null && cast.isEmpty()) return
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        @Composable
        fun line(label: String, value: String) {
            Column {
                Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, maxLines = 1)
                Text(
                    value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (crew != null) line(crew.label, crew.value)
        if (cast.isNotEmpty()) line(stringResource(R.string.r2t_person_starring), cast)
    }
}

/** Draws the content [up] higher and reports its height less [up] (never below 0). */
private fun Modifier.liftedBy(up: Dp): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val shift = up.roundToPx()
    layout(p.width, (p.height - shift).coerceAtLeast(0)) { p.place(0, -shift) }
}

private const val WIDE_PLOT_LINES = 5
private const val LEAD_CAST = 4

private const val LEAD_GAP_DP = 40

// ── Errors ──

@Composable
private fun ErrorBlock(note: ErrorNote, host: DetailsHost, m: PageMetrics) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = m.inset, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            note.message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (note.retry) {
            FilledTonalButton(onClick = host::onRetry, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 12.dp)) {
                Text(stringResource(R.string.details_retry))
            }
        }
    }
}

// ── The sections' header: tabs and seasons ──

@Composable
private fun SectionHeader(
    ui: DetailsUi,
    m: PageMetrics,
    onSection: (DetailsSection) -> Unit,
    onSeason: (Int) -> Unit,
    host: DetailsHost,
    menus: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val sections = ui.sections
    val selected = sections.indexOf(ui.section).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth()) {
        if (sections.size > 1) {
            val labels = sections.map { ui.sectionLabels[it].orEmpty() }
            val measurer = rememberTextMeasurer()
            val style = MaterialTheme.typography.titleSmall
            val density = LocalDensity.current
            // Wider, the tabs run across the same width as the season chips and the episode cards
            // they control: start-aligned (the first label over the first chip), never stretched,
            // over a hairline that spans the content.
            val rowDp = m.widthDp.toFloat()
            val fitsEvenly = remember(labels, rowDp) {
                val each = rowDp / labels.size
                labels.all { l -> with(density) { measurer.measure(l, style).size.width.toDp().value } + 32f <= each }
            }
            val fits = fitsEvenly && !m.wide
            // Our own underline, drawn from the tabs' live bounds while the selection springs from
            // one tab to the next (the tab row's built-in indicator could lag a layout behind).
            val holder = remember { TabBounds() }
            val pos by androidx.compose.animation.core.animateFloatAsState(
                selected.toFloat(), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "tab",
            )
            val line = cs.primary
            val hairline = cs.outlineVariant
            val rowModifier = Modifier
                .then(
                    if (m.wide) Modifier.fillMaxWidth().padding(start = m.inset - TAB_PAD, end = m.inset)
                    else Modifier,
                )
                .onGloballyPositioned { holder.row = it }
                .drawWithContent {
                    drawContent()
                    if (m.wide) {
                        val t = 1.dp.toPx()
                        drawRect(hairline, topLeft = Offset(TAB_PAD.toPx(), size.height - t), size = androidx.compose.ui.geometry.Size(size.width - TAB_PAD.toPx(), t))
                    }
                    val row = holder.row ?: return@drawWithContent
                    fun bounds(i: Int): Pair<Float, Float>? {
                        val c = holder.tabs[i]?.takeIf { it.isAttached } ?: return null
                        if (!row.isAttached) return null
                        return row.localPositionOf(c, Offset.Zero).x to c.size.width.toFloat()
                    }
                    val lo = kotlin.math.floor(pos).toInt()
                    val a0 = bounds(lo) ?: return@drawWithContent
                    val b0 = bounds(lo + 1) ?: a0
                    val t = pos - lo
                    val x = a0.first + (b0.first - a0.first) * t
                    val w = a0.second + (b0.second - a0.second) * t
                    val lineW = (w - 32.dp.toPx()).coerceIn(24.dp.toPx(), 64.dp.toPx())
                    val h = 3.dp.toPx()
                    drawRoundRect(
                        line,
                        topLeft = Offset(x + (w - lineW) / 2f, size.height - h),
                        size = androidx.compose.ui.geometry.Size(lineW, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(h, h),
                    )
                }
            val tabs: @Composable () -> Unit = {
                labels.forEachIndexed { i, l ->
                    Tab(
                        selected = i == selected,
                        onClick = { sections.getOrNull(i)?.let(onSection) },
                        text = { Text(l, style = style, maxLines = 1) },
                        // The selected label in ink over the accent underline, as the Guide's day
                        // tabs (DESIGN_ONE_SYSTEM 2 "Section tabs": white when selected, not cyan /
                        // peach text; round 1 critics: one tab row in primary, the other in ink).
                        selectedContentColor = cs.onSurface,
                        unselectedContentColor = cs.onSurfaceVariant,
                        modifier = Modifier.onGloballyPositioned { holder.tabs[i] = it },
                    )
                }
            }
            if (fits) {
                PrimaryTabRow(
                    selectedTabIndex = selected,
                    containerColor = Color.Transparent,
                    indicator = {},
                    divider = {},
                    modifier = rowModifier,
                ) { tabs() }
            } else {
                PrimaryScrollableTabRow(
                    selectedTabIndex = selected,
                    containerColor = Color.Transparent,
                    edgePadding = if (m.wide) 0.dp else m.inset - 8.dp,
                    indicator = {},
                    divider = {},
                    modifier = rowModifier,
                ) { tabs() }
            }
        }
        if (ui.section == DetailsSection.EPISODES && ui.seasons.size > 1) {
            SeasonChips(ui, m, onSeason, host, menus)
        } else if (sections.size > 1) {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** A Tab's own start padding: wide, the row starts this far before the inset so the first label sits on it. */
private val TAB_PAD = 16.dp

/** The tab row's and its tabs' layout (read when the underline is drawn). */
private class TabBounds {
    var row: androidx.compose.ui.layout.LayoutCoordinates? = null
    val tabs = HashMap<Int, androidx.compose.ui.layout.LayoutCoordinates>()
}

/**
 * The seasons as one scrolling row of the kit's filter chips (19 seasons stay readable). Round 1
 * critics: a chip row of this page's own wore Play's solid primary on the selected season (it read
 * as a second main action) and its own corners. Now [LumoraFilterChip], as Channels, Explore and
 * Search: the selected season in the kit's ONE "in use" fill ([LumoraChipDefaults.checkedTonal])
 * with its tick, the others in the title's tonal secondaryContainer like the page's other unselected
 * controls (the action group, the genre chips), at the kit's one chip height. A watched season
 * leads with the page's Watched glyph (the ticked circle of the Watched action), never the kit's
 * bare tick, which says "selected". A tap on another season switches; a long press opens the
 * season's menu at the chip (the kit chip's own long press: one haptic, never also a tap).
 */
@Composable
private fun SeasonChips(ui: DetailsUi, m: PageMetrics, onSeason: (Int) -> Unit, host: DetailsHost, menus: Boolean) {
    val cs = MaterialTheme.colorScheme
    val colors = LumoraChipDefaults.colors(containerColor = cs.secondaryContainer, labelColor = cs.onSecondaryContainer)
    // "Any episode" comes before the seasons.
    val lead = (if (ui.showAny) 1 else 0) + (if (ui.ratingsShown) 1 else 0)
    fun showing(season: Int) = if (season == 0) 0 else season - 1 + lead
    val state = rememberLazyListState(initialFirstVisibleItemIndex = showing(ui.seasonIndex))
    LaunchedEffect(ui.seasonIndex) {
        val at = ui.seasonIndex + lead
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == at } || visible.lastOrNull()?.index == at) state.animateScrollToItem(showing(ui.seasonIndex))
    }
    // The row runs to the screen's edges on every width (a chip scrolls off the edge, never cut
    // inside a box at the inset, round 1 critics unfolded); the inset is content padding.
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = m.inset, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ui.showAny) item(key = "any") {
            LumoraFilterChip(
                selected = false,
                onClick = host::onAnyEpisode,
                label = stringResource(R.string.any_episode),
                leadingIcon = Icons.Rounded.Casino,
                colors = colors,
                modifier = Modifier.height(LumoraChipDefaults.Height),
            )
        }
        if (ui.ratingsShown) item(key = "ratings") {
            LumoraFilterChip(
                selected = false,
                onClick = host::onRatings,
                label = stringResource(R.string.episode_ratings_chip),
                leadingIcon = Icons.Rounded.BarChart,
                colors = colors,
                modifier = Modifier.height(LumoraChipDefaults.Height),
            )
        }
        itemsIndexed(ui.seasons, key = { _, s -> s.number }) { i, s ->
            val on = i == ui.seasonIndex
            Box {
                LumoraFilterChip(
                    selected = on,
                    onClick = { if (!on) onSeason(i) },
                    label = s.label,
                    leadingIcon = if (s.done) Icons.Rounded.CheckCircle else null,
                    colors = colors,
                    onLongClick = { host.onSeasonLong(i) },
                    modifier = Modifier.height(LumoraChipDefaults.Height),
                )
                if (menus) AnchorMenu(ui, "${DetailsActivity.MENU_SEASON}$i")
            }
        }
    }
}

// ── Find an episode ──

@Composable
private fun FindField(ui: DetailsUi, host: DetailsHost, m: PageMetrics, onFocused: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    TextField(
        value = ui.query,
        onValueChange = host::onQuery,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.r2d_find_episode)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (ui.query.isNotEmpty()) {
            {
                IconButton(onClick = { host.onQuery("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.r2d_find_clear))
                }
            }
        } else null,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh,
            unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier
            .padding(horizontal = m.inset, vertical = 4.dp)
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocused() },
    )
}

// ── Shared bits ──

/**
 * A section's title in Details & cast (and More like this as a film's lone section): the row
 * header's style on the header face, as Home's, Library's, Search's and Live TV's row headers.
 */
@Composable
internal fun SectionTitle(title: String, m: PageMetrics) {
    Text(
        title,
        style = MaterialTheme.typography.rowHeader,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(start = m.inset, end = m.inset, top = 24.dp, bottom = 12.dp)
            .semantics { heading() },
    )
}

/**
 * The menu the activity opened at [key], if it is this one, anchored to its parent box: the kit's
 * menu ([LumoraDropMenu] + [LumoraDropMenuItem]: MenuDefaults' expressive group and item shapes, the
 * page-tinted container, its lift), with the symbol column every other long-press menu of the app
 * has ([ItemActions.iconLookup]: a poster held here reads as the same poster held on Home, Library
 * or Discover; round 2 critics). The rows stay while it fades out (a pick clears [DetailsUi.menu]
 * at once) and a pick during the fade runs nothing; a long list (a film's writers) scrolls, as the
 * old menu did.
 */
@Composable
internal fun AnchorMenu(ui: DetailsUi, key: String) {
    val menu = ui.menu?.takeIf { it.anchor == key }
    // Not snapshot state: only the exit fade reads it, after this composition has written it.
    val last = remember { arrayOfNulls<AnchoredMenu>(1) }
    if (menu != null) last[0] = menu
    LumoraDropMenu(
        expanded = menu != null,
        onDismiss = { if (ui.menu?.anchor == key) ui.menu = null },
    ) {
        val rows = (menu ?: last[0])?.items.orEmpty()
        val context = LocalContext.current
        val iconOf = remember(context) { ItemActions.iconLookup(context) }
        val icons = remember(rows) { rows.map { iconOf(it.first) } }
        val column = icons.any { it != null }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            rows.forEachIndexed { i, (label, run) ->
                LumoraDropMenuItem(
                    label = label,
                    onClick = {
                        if (ui.menu?.anchor == key) {
                            ui.menu = null
                            run()
                        }
                    },
                    index = i,
                    count = rows.size,
                    icon = icons[i],
                    iconColumn = column,
                )
            }
        }
    }
}

/** combinedClickable with the platform's ripple (foundation's is experimental in name only). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)?, label: String? = null): Modifier =
    this.combinedClickable(onClickLabel = label, onLongClick = onLongClick, onClick = onClick)

private const val BAR_DP = 64
private const val PLOT_LINES = 3
private val LIGHT_CORNER = 28.dp

/** Wide: the picture fades in from its left edge over this share of its width. */
private const val WIDE_ART_RAMP = 0.38f
/** A capped picture's foot fade, as a share of its height (cover: ~123dp of 307dp). */
private const val ART_FOOT_FADE = 0.4f
/** The picture's crop: centred across, a little above the middle where it crops vertically. */
private val ART_ALIGNMENT = BiasAlignment(0f, -0.4f)
