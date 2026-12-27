@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.downloads

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.m3e.settings.MaxPageWidth
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.Downloads
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.m3e.components.lumoraTitleBrush
import com.fahadali.lumora.ui.m3e.components.DrawablePainter
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraBackButton
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraNavButton
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadFailedAction
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadRing
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.PageScope
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsList
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import com.fahadali.lumora.ui.main.ProfilePin
import com.fahadali.lumora.ui.main.ProfilePinDialog
import com.fahadali.lumora.ui.library.rememberLibraryPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The Downloads page (Material 3 Expressive): the settings kit's large flexible top app bar (the
 * storage line under "Downloads", the show's line under its name; "3 selected" with Select all,
 * Delete, Pause and Resume while picking) over card groups of rows. The list and an open show's
 * view cross-fade into each other; each keeps its own scroll place. Every question (delete, mobile
 * data, a profile's PIN) is a Compose dialog kept in the activity's saved state.
 */
@Composable
internal fun DownloadsScreen(a: DownloadsActivity, ui: DownloadsUi) {
    val host = rememberSettingsHost(onBack = { a.back() })
    // Lumora light: a show's view is owned by that one show, so it wears the show's palette (cached,
    // or read from its poster in Coil's cache once the head row's poster is in); the list of many
    // titles wears the Library's colours (the last title palette the app showed, as the Library tab
    // it opens from; a download's cached palette stands in before the app showed any), never a flat
    // neutral page. The tree is the same either way: the scheme cross-fades, nothing is rebuilt.
    val seed = remember { ShowSeed() }
    val showKey = ui.shownShow?.let { remember(it) { PaletteStore.keyFor(it) } }
    val leadKey = ui.items?.firstOrNull()?.key?.let { remember(it) { PaletteStore.keyFor(it) } }
    val listPalette = rememberLibraryPalette(leadKey)
    val palette = showKey?.let { k -> seed.palette?.takeIf { seed.key == k } ?: PaletteStore.cached(k) } ?: listPalette
    CompositionLocalProvider(LocalSettingsHost provides host, LocalShowSeed provides seed) {
        LumoraTitleTheme(palette) { DownloadsPageView(a, ui, host) }
    }
}

/** The open show's palette, handed over by its head row's poster ([ShowPageRow]) once it has one. */
private class ShowSeed {
    var key by mutableStateOf<String?>(null)
        private set
    var palette by mutableStateOf<ArtPalette?>(null)
        private set

    fun set(key: String, palette: ArtPalette) {
        this.key = key
        this.palette = palette
    }
}

private val LocalShowSeed = staticCompositionLocalOf<ShowSeed?> { null }

@Composable
private fun DownloadsPageView(a: DownloadsActivity, ui: DownloadsUi, host: SettingsHost) {
    val cs = MaterialTheme.colorScheme
    val widthDp = LocalConfiguration.current.screenWidthDp
    // Side by side from DeskMetrics.TWO_PANE_DP (the Fold's open inner screen upright, 802dp): the
    // list stays on the start side and a show's episodes stand beside it instead of replacing it.
    // Narrower, the page is as it was: one list, the show's view in its place.
    val wide = widthDp >= DeskMetrics.TWO_PANE_DP
    // Side by side the page under the bar is always the list; the show has its own pane.
    val page = a.page(if (wide) null else ui.shownShow)
    // Only while there is a show to stand beside the list: with films alone the second half said
    // "No show open" about a list that has none (the owner's Fold, one film downloading). The first
    // show is there until one is picked.
    val firstShow = if (wide) page.groups.firstNotNullOfOrNull { g -> g.rows.firstNotNullOfOrNull { (it as? DlRow.Show)?.showKey } } else null
    val paneShow = ui.shownShow ?: firstShow
    val twoPane = wide && paneShow != null
    // The open show's pane: null side by side with nothing open, or when its downloads are gone
    // (page() answers the list then). Never built on a narrow screen.
    val showPane = if (twoPane) paneShow?.let { s -> a.page(s).takeIf { it.show != null } } else null

    if (page.ready) {
        // Picked ones that left the page aren't picked any more; open profiles that went (or
        // locked again) close. Side by side, both panes' rows count as on the page.
        val onPage = if (showPane != null) page.ids + showPane.ids else page.ids
        LaunchedEffect(onPage) { a.pruneSelection(onPage) }
        if (page.show == null) LaunchedEffect(page.openOwners) { a.keepOwners(page.openOwners) }
    }
    // Side by side a show isn't a step in: Back leaves the page (or ends a selection).
    BackHandler(enabled = a.backStays && (!twoPane || ui.selecting)) { a.back() }

    // A quick settle: the bar never rests half collapsed after a fling.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    // A new page (list <-> show) starts with its big title, like any page opened.
    var lastShow by rememberSaveable { mutableStateOf(page.show) }
    LaunchedEffect(page.show) {
        if (page.show != lastShow) {
            lastShow = page.show
            scrollBehavior.state.heightOffset = 0f
        }
    }

    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.ime)
    val topInset = remember(statusBars, density) { { statusBars.getTop(density) } }
    val listState = rememberLazyListState()
    // Side by side, a still is sized from the pane it is in, never from the window.
    val stillWidth = stillWidth(if (twoPane) widthDp - LIST_PANE_DP else widthDp)
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val rise = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()

    val selecting = ui.selecting
    val title = when {
        selecting -> pluralStringResource(R.plurals.m3d_selected, ui.selected.size, ui.selected.size)
        page.title.isNotEmpty() -> page.title
        else -> stringResource(R.string.downloads)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        // The page's tone, the same as Settings, History, Coming up and Channels: the surface at rest,
        // the bar one tone up (surfaceContainer) once it collapses.
        containerColor = cs.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { LumoraSnackbarHost(host.snackbar, Modifier.windowInsetsPadding(bottomInsets)) },
        topBar = {
            // The bar's row lines up with the list's column (at most MaxPageWidth, centred, unfolded):
            // the back, the big title, the storage line and the actions sit over the rows, not at the
            // window's edges. Its colour still spans the window (the same lerp as the bar's own, read
            // in the draw phase), and the sides take the touches as the bar does.
            Box(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(lerp(cs.surface, cs.surfaceContainer, FastOutLinearInEasing.transform(scrollBehavior.state.collapsedFraction)))
                    }
                    .pointerInput(Unit) { }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                // Side by side the bar spans both panes, edge to edge: Back over the list, the
                // actions at the window's end (they hung in the middle of the second pane).
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.widthIn(max = if (twoPane) Dp.Unspecified else MaxPageWidth).fillMaxWidth()) {
                LumoraTopAppBar(
                    title = title,
                    subtitle = if (selecting) null else page.subtitle,
                    large = true,
                    scrollBehavior = scrollBehavior,
                    topInset = topInset,
                    containerColor = cs.surface,
                    scrolledContainerColor = cs.surfaceContainer,
                    navigationIcon = {
                        // The kit's tonal back chip (as on every page); Close in the same chip while selecting.
                        if (selecting) {
                            LumoraNavButton(LumoraIcons.close, stringResource(R.string.m3d_end_selection)) { a.endSelection() }
                        } else {
                            LumoraBackButton { a.back() }
                        }
                    },
                    actions = {
                        if (selecting) {
                            val ids = page.ids
                            val all = ids.isNotEmpty() && ui.selected.containsAll(ids)
                            val label = stringResource(R.string.m3d_select_all)
                            TriStateCheckbox(
                                state = when {
                                    all -> ToggleableState.On
                                    ui.selected.isEmpty() -> ToggleableState.Off
                                    else -> ToggleableState.Indeterminate
                                },
                                onClick = { a.selectAll(ids) },
                                enabled = ids.isNotEmpty(),
                                modifier = Modifier.semantics { contentDescription = label },
                            )
                        } else if (page.ready) {
                            // Pause all / Resume all: only while something on the page moves (or is paused).
                            val moving = page.onPage.any { it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED }
                            val paused = page.onPage.any { it.state == DownloadItem.State.PAUSED }
                            if (moving) {
                                BarAction(Icons.Rounded.Pause, stringResource(R.string.downloads_pause_all)) { a.pauseAll(page.ids) }
                            } else if (paused) {
                                BarAction(Icons.Rounded.Download, stringResource(R.string.downloads_resume_all)) { a.resumeAll(page.ids) }
                            }
                        }
                    },
                )
                }
            }
        },
    ) { padding ->
        val contentPadding = remember(padding, bottomInsets, density, selecting) {
            // The last row comes clear of the toolbar over it.
            ListPadding(padding, bottomInsets, density, if (selecting) TOOLBAR_ROOM_DP.dp else 0.dp)
        }
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (twoPane) {
                // Side by side (the open Fold): the list on the start side, the open show's
                // episodes beside it. The list never leaves, so it keeps its place and its scroll.
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(LIST_PANE_DP.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        // Lit from the tap (openShow), not from shownShow: the row must not wait for the meta read.
                        PaneList(a, ui, page, listState, contentPadding, stillWidth, scrollBehavior, live = true, selectedShow = ui.openShow ?: firstShow)
                    }
                    VerticalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        AnimatedContent(
                            targetState = showPane?.show,
                            transitionSpec = { (fadeIn(fade) + slideInVertically(rise) { it / 32 }) togetherWith fadeOut(fade) },
                            label = "downloads_show_pane",
                        ) { show ->
                            // The pane leaving keeps drawing what it was while it fades.
                            val shown = if (show == showPane?.show) showPane else show?.let { a.page(it) }
                            if (show == null || shown == null) {
                                NoShowBlock(contentPadding)
                            } else {
                                val state = remember(show) { LazyListState() }
                                PaneList(a, ui, shown, state, contentPadding, stillWidth, scrollBehavior, live = show == showPane?.show, selectedShow = null)
                            }
                        }
                    }
                }
            } else {
                AnimatedContent(
                    targetState = page.show,
                    transitionSpec = { (fadeIn(fade) + slideInVertically(rise) { it / 32 }) togetherWith fadeOut(fade) },
                    label = "downloads_page",
                ) { show ->
                    // The page leaving keeps drawing what it was while it fades.
                    val shown = if (show == page.show) page else a.page(show)
                    // The list keeps its place while a show is open; a show's view starts at its top.
                    val state = if (show == null) listState else rememberLazyListState()
                    PaneList(a, ui, shown, state, contentPadding, stillWidth, scrollBehavior, live = show == page.show, selectedShow = null)
                }
            }
            PickedToolbar(a, ui, page, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomInsets))
        }
    }

    Dialogs(a, ui)
    // The download the page was opened at stays lit for a moment once it is scrolled to, then the
    // row is plain again. A target whose row never comes (a locked profile's) is let go.
    val target = ui.target
    if (target != null) {
        LaunchedEffect(target) {
            kotlinx.coroutines.delay(TARGET_GIVE_UP_MS)
            if (ui.target == target) ui.target = null
        }
    }
    val lit = ui.highlight
    if (lit != null && target == null) {
        LaunchedEffect(lit) {
            kotlinx.coroutines.delay(HIGHLIGHT_MS)
            if (ui.highlight == lit) ui.highlight = null
        }
    }
}

/**
 * One pane's list: its blocks, and the scroll to the download the page was opened at. [live] is
 * false for a copy still fading out (it must not run the effects or take the target).
 */
@Composable
private fun PaneList(
    a: DownloadsActivity,
    ui: DownloadsUi,
    shown: DownloadsPage,
    state: LazyListState,
    contentPadding: PaddingValues,
    stillWidth: Dp,
    scrollBehavior: TopAppBarScrollBehavior,
    live: Boolean,
    selectedShow: String?,
) {
    val blocks = PageScope().apply { build(a, ui, shown, stillWidth, selectedShow) }.blocks
    // Opened at a download (W6-DLVISIBLE, EXTRA_ITEM_ID): once its row is on this page,
    // scrolled into view (the row above it too, so its heading shows), once.
    // animateScrollToItem doesn't go through the nested scroll, so the large bar would
    // stay open in the page's plain surface over a list that has moved (the first row
    // cut flat under the big title): it collapses with the scroll, as a drag would, and
    // takes its scrolled tone (surfaceContainer) from collapsedFraction.
    val target = ui.target
    val bar = scrollBehavior.state
    val collapse = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    if (target != null && live && shown.ready) {
        LaunchedEffect(target, blocks.size) {
            val i = blocks.indexOfFirst { it.key.endsWith("/$target") }
            if (i >= 0) {
                val to = (i - 1).coerceAtLeast(0)
                val limit = bar.heightOffsetLimit
                coroutineScope {
                    // Only when the list really leaves its top (a short page stays as it is).
                    if (to > 0 && state.canScrollForward && limit < 0f && limit > -Float.MAX_VALUE && bar.heightOffset > limit) {
                        launch {
                            androidx.compose.animation.core.animate(bar.heightOffset, limit, animationSpec = collapse) { v, _ ->
                                bar.heightOffset = v
                            }
                        }
                    }
                    state.animateScrollToItem(to)
                }
                ui.target = null
            }
        }
    }
    SettingsList(blocks, state, contentPadding)
}

/** The show pane with nothing open yet (side by side only): what it is for, no action of its own. */
@Composable
private fun NoShowBlock(contentPadding: PaddingValues) {
    Box(
        Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        EmptyState(
            Icons.Rounded.DownloadForOffline,
            stringResource(R.string.downloads_pane_empty),
            stringResource(R.string.downloads_pane_empty_hint),
        )
    }
}

/** The page's blocks: loading, the empty page (an item of the list: it scrolls), or the groups. */
private fun PageScope.build(a: DownloadsActivity, ui: DownloadsUi, page: DownloadsPage, stillWidth: Dp, selectedShow: String? = null) {
    if (!page.ready) {
        loading()
        return
    }
    if (page.empty) {
        item("empty") { EmptyBlock(a) }
        return
    }
    for (g in page.groups) {
        if (g.label != null) header(g.label, key = g.key)
        group(g.key) {
            for (r in g.rows) custom(r.key) { shapes -> RowView(a, ui, r, shapes, stillWidth, selectedShow) }
        }
    }
}

/**
 * Nothing anywhere: the kit's empty state with one way on. An item of the page's list, as tall as
 * most of the screen: it scrolls with the page (and the bar collapses with it), never an overlay
 * that keeps the touches to itself.
 */
@Composable
private fun EmptyBlock(a: DownloadsActivity) {
    val min = (LocalConfiguration.current.screenHeightDp - EMPTY_CHROME_DP).coerceAtLeast(EMPTY_MIN_DP).dp
    Box(Modifier.fillMaxWidth().heightIn(min = min), contentAlignment = Alignment.Center) {
        EmptyState(
            Icons.Rounded.DownloadForOffline,
            stringResource(R.string.downloads_empty),
            stringResource(R.string.downloads_empty_hint),
            stringResource(R.string.r2dl_find_something) to { a.findSomething() },
        )
    }
}

@Composable
private fun RowView(a: DownloadsActivity, ui: DownloadsUi, r: DlRow, shapes: ListItemShapes, stillWidth: Dp, selectedShow: String?) {
    when (r) {
        is DlRow.Item -> ItemRow(a, ui, r, shapes, stillWidth)
        is DlRow.Show -> ShowRow(a, ui, r, shapes, r.showKey == selectedShow)
        is DlRow.ShowPage -> ShowPageRow(a, ui, r, shapes)
        is DlRow.DeleteWatched -> DeleteWatchedRow(a, ui, r, shapes)
        is DlRow.Owner -> OwnerRow(a, ui, r, shapes)
        DlRow.Note -> NoteRow(shapes)
    }
}

// ── Rows ──

/**
 * One download: its poster (an episode in the show view: its 16:9 picture), its title, what it is
 * doing (running: a wavy bar under the numbers), and its button (pause / resume / retry / Download
 * now in a wavy ring while it is on its way; Play once here, a film's with its page's Info before
 * it); a finished one's resume bar.
 * A tap plays a finished one; a long-press starts picking.
 */
@Composable
private fun ItemRow(a: DownloadsActivity, ui: DownloadsUi, r: DlRow.Item, shapes: ListItemShapes, stillWidth: Dp) {
    val item = r.item
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val selecting = ui.selecting
    val picked = item.id in ui.selected
    val done = item.state == DownloadItem.State.DONE
    // A failed one is marked as such: its line and its retry button in the error colour, its picture dimmed.
    val failed = item.state == DownloadItem.State.FAILED
    val title = if (r.inShow) a.episodeTitle(item) else item.title
    val status = when {
        !done -> a.status(item)
        // A finished episode only shows outside its show for another profile (withShow).
        r.inShow -> StatusText(a.doneLine(item, episode = true))
        else -> StatusText(a.doneLine(item, episode = !r.withShow && Downloads.episodeOf(item) != null))
    }
    val info = done && !r.inShow && Downloads.episodeOf(item) == null
    val resume = a.resumeOf(item)
    // Opened at this download (W6-DLVISIBLE): lit for a moment.
    val lit = item.id == ui.highlight
    // The row's press and focus light its picture (Lumora light), in its title's colour.
    val press = remember { MutableInteractionSource() }
    val glowKey = remember(item.key) { PaletteStore.keyFor(item.key) }
    SegmentedListItem(
        onClick = { a.onItem(item) },
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (selecting) a.toggleSelected(item.id) else a.startSelecting(listOf(item.id))
        },
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            if (r.inShow) Still(a, item, stillWidth, press, glowKey, dim = failed)
            else Poster(item.poster, item.title, press, glowKey, dim = failed)
        },
        // Picking: its tick. On its way: its button in the ring. A finished episode: Play in the
        // tonal circle (round 4: the show view's rows had no trailing action at all, unlike every
        // other Downloads row; the row's tap plays it too). A finished film: the same Play circle
        // (round 4 critics: the most playable row on the page had no Play, only an open-in glyph),
        // with the way to its title page before it as an Info glyph: an in-app page is never
        // OpenInNew (that glyph means leaving the app).
        trailingContent = {
            when {
                selecting -> Checkbox(checked = picked, onCheckedChange = { a.toggleSelected(item.id) })
                // Failed: its clear button is under its reason (in words), nothing at the end.
                failed -> Unit
                info -> Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { a.onItemButton(item) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            LumoraIcons.info,
                            contentDescription = stringResource(R.string.r2dl_film_info, item.title),
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    RowAction(LumoraIcons.play, stringResource(R.string.play)) { a.onItem(item) }
                }
                done -> RowAction(LumoraIcons.play, stringResource(R.string.play)) { a.onItem(item) }
                else -> ItemButton(a, item)
            }
        },
        supportingContent = {
            Column {
                Text(
                    buildAnnotatedString {
                        append(status.first)
                        status.second?.let {
                            append('\n')
                            withStyle(SpanStyle(color = cs.primary)) { append(it) }
                        }
                    },
                    color = if (failed) cs.error else Color.Unspecified,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                // No total known: no bar (the ring turns instead), never a made-up percent.
                if (item.state == DownloadItem.State.RUNNING && item.total > 0) {
                    val p by animateFloatAsState(item.progress, MaterialTheme.motionScheme.slowEffectsSpec(), label = "bar")
                    LinearWavyProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                // Failed: ONE clear button, in words (W6-DLVISIBLE): Retry, or Choose another source.
                if (failed && !selecting) {
                    LumoraDownloadFailedAction(
                        chooseSource = item.needsNewSource,
                        onClick = { a.onFailedAction(item) },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (resume != null) {
                    // Where it was left (the same resume point as streaming it).
                    LinearProgressIndicator(
                        progress = { resume },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp),
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        },
        colors = settingsRowColors(
            when {
                picked -> cs.secondaryContainer
                lit -> cs.primaryContainer
                else -> Color.Unspecified
            },
        ),
        interactionSource = press,
        content = {
            // An episode outside its show: the show on one line, "S1 E1 · Winter Is Coming" (the
            // phone's one copy, as History and Coming up) on the next, so a wrap never starts a line with a dot.
            // (The saved meta's name is read here, so the line follows it when it arrives.)
            val known = if (r.inShow) null else ui.showVideos[item.key]?.title
            val split = if (r.inShow) null else remember(item.title, item.showTitle, item.subtitle, item.season, item.episode, known) {
                episodeLines(a, item)
            }
            if (split != null) {
                Column {
                    Text(split.first, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(split.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
    )
}

/**
 * An episode download's title as two lines: its show, then "S1 E1 · Name" ("S1 E1" without a
 * name), the code in the phone's one copy (CineCopy.episode, round 4 critics: the shared "S1 · E1"
 * strings are the TV's). The name is the show view's too ([DownloadsActivity.episodeName]: saved
 * meta, subtitle, then the title). Null for a film, or one without a show's name.
 */
private fun episodeLines(a: DownloadsActivity, item: DownloadItem): Pair<String, String>? {
    val ep = Downloads.episodeOf(item) ?: return null
    val show = a.episodeShow(item) ?: return null
    val name = a.episodeName(item)
    val code = CineCopy.episode(a, ep.second, ep.third)
    val line = if (name != null) a.getString(R.string.r3_home_episode_line, code, name) else code
    return show to line
}

/**
 * Pause / resume / Download now, as a tonal button; while the download is on its way (or paused)
 * inside the kit's progress ring (LumoraDownloadRing: wavy while it runs, flat and still while it
 * waits or is paused; with no total known, the turning wave, never a made-up percent).
 */
@Composable
private fun ItemButton(a: DownloadsActivity, item: DownloadItem) {
    val waiting = a.downloads.waitsForWifi(item)
    val running = item.state == DownloadItem.State.RUNNING || item.state == DownloadItem.State.QUEUED
    val failed = item.state == DownloadItem.State.FAILED
    val icon = when {
        waiting -> Icons.Rounded.Download
        running -> Icons.Rounded.Pause
        failed -> Icons.Rounded.Refresh
        else -> Icons.Rounded.Download
    }
    val description = stringResource(
        when {
            waiting -> R.string.r2dl_download_now
            running -> R.string.download_pause
            failed -> R.string.download_retry
            else -> R.string.download_resume
        },
    )
    val paused = item.state == DownloadItem.State.PAUSED
    LumoraDownloadRing(
        progress = if (item.total > 0) item.progress else null,
        moving = item.state == DownloadItem.State.RUNNING,
        icon = icon,
        description = description,
        onClick = { a.onItemButton(item) },
        ring = running || paused,
        error = failed,
    )
}

/** A show at the top level: its poster once, "4 episodes · 6.2 GB · 2 watched" › (P46). */
@Composable
private fun ShowRow(a: DownloadsActivity, ui: DownloadsUi, r: DlRow.Show, shapes: ListItemShapes, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val selecting = ui.selecting
    val all = r.ids.isNotEmpty() && ui.selected.containsAll(r.ids)
    val line = a.showLine(r.ids.size, r.bytes, r.watched)
    val press = remember { MutableInteractionSource() }
    val glowKey = remember(r.showKey) { PaletteStore.keyFor(r.showKey) }
    SegmentedListItem(
        onClick = { if (selecting) a.toggleRun(r.ids) else a.openShowView(r.showKey) },
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (selecting) a.toggleRun(r.ids) else a.startSelecting(r.ids)
        },
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Poster(r.poster, r.name, press, glowKey) },
        trailingContent = {
            if (selecting) Checkbox(checked = all, onCheckedChange = { a.toggleRun(r.ids) })
            else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
        },
        // One line: on the cover screen it ellipsizes, it never wraps under the chevron.
        supportingContent = { Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Side by side: the show whose episodes stand in the pane wears the selected container.
        colors = settingsRowColors(if ((all && selecting) || selected) cs.secondaryContainer else Color.Unspecified),
        interactionSource = press,
        content = { Text(r.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** The show view's head: its poster and name, and the way to its page. */
@Composable
private fun ShowPageRow(a: DownloadsActivity, ui: DownloadsUi, r: DlRow.ShowPage, shapes: ListItemShapes) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val glowKey = remember(r.showKey) { PaletteStore.keyFor(r.showKey) }
    SegmentedListItem(
        onClick = { a.openShowPage(r) },
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        enabled = !ui.selecting,
        interactionSource = press,
        // Its poster hands the show's palette to the page (the view wears its show's colours).
        leadingContent = { Poster(r.poster, r.name, press, glowKey, seedsPage = true) },
        // An action (its page), so a tonal circle like every row action; the chevron is the series groups' only.
        // The title page is in the app, so Info (as a finished film's page), never OpenInNew (round 4
        // critics: that glyph means leaving the app). Gone while selecting, as the row is
        // disabled then: a tap on it must never leave the page mid-selection.
        trailingContent = if (ui.selecting) null else {
            { RowAction(LumoraIcons.info, stringResource(R.string.r2dl_show_page), enabled = !ui.selecting) { a.openShowPage(r) } }
        },
        supportingContent = { Text(stringResource(R.string.r2dl_show_page), color = cs.primary) },
        colors = settingsRowColors(),
        content = { Text(r.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** "Delete watched · 2 episodes · 2.9 GB": its words line up with the poster rows'. */
@Composable
private fun DeleteWatchedRow(a: DownloadsActivity, ui: DownloadsUi, r: DlRow.DeleteWatched, shapes: ListItemShapes) {
    val cs = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = { ui.dialog = DownloadsActivity.DIALOG_DELETE_WATCHED + r.showKey },
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        enabled = !ui.selecting,
        leadingContent = {
            // As wide as the posters above: the words start where theirs do.
            Box(Modifier.width(POSTER_W_DP.dp).height(40.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = cs.error)
            }
        },
        supportingContent = { Text(a.deleteWatchedLine(r)) },
        colors = settingsRowColors(),
        content = { Text(stringResource(R.string.r2dl_delete_watched), color = cs.error) },
    )
}

/** Another profile's downloads: its picture, name and count; opened / folded (a locked one: its PIN first). */
@Composable
private fun OwnerRow(a: DownloadsActivity, ui: DownloadsUi, r: DlRow.Owner, shapes: ListItemShapes) {
    val cs = MaterialTheme.colorScheme
    val version = ui.avatarsVersion
    val painter = remember(r.id, version) { DrawablePainter(a.avatarOf(r.id)) }
    SegmentedListItem(
        onClick = { a.toggleOwner(r) },
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            Image(
                painter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape),
            )
        },
        trailingContent = {
            RowAction(
                when {
                    r.open -> Icons.Rounded.ExpandLess
                    r.locked -> Icons.Rounded.Lock
                    else -> Icons.Rounded.ExpandMore
                },
                stringResource(if (r.open) R.string.r1_lib_downloads_hide else R.string.r1_lib_downloads_show, r.name),
            ) { a.toggleOwner(r) }
        },
        supportingContent = { Text(a.ownerLine(r), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        colors = settingsRowColors(),
        content = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** "No downloads in this profile", above the other profiles' rows: words, not a button. */
@Composable
private fun NoteRow(shapes: ListItemShapes) {
    SegmentedListItem(
        shapes = shapes,
        // Text and trailing icons centred on the poster (top-aligned left an empty band under them).
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = { Text(stringResource(R.string.r1_lib_downloads_none_yours_hint), maxLines = 3) },
        colors = settingsRowColors(),
        content = { Text(stringResource(R.string.r1_lib_downloads_none_yours)) },
    )
}

// ── Pictures ──

/**
 * A poster, 52 x 78 in the kit's poster shape: a quiet tile while it loads, and the kit's no-art
 * stand-in (the title's own gradient, [lumoraTitleBrush] of [name], as the poster, wide and channel
 * tiles) when there is none. Lumora light: it glows in its title's colour ([glowKey], read from the
 * poster in Coil's cache) while its row ([press]) is pressed or focused; the halo is the small one
 * (it sits in a card). [seedsPage]: the show view's head, whose palette the page wears.
 */
@Composable
private fun Poster(
    url: String?,
    name: String,
    press: InteractionSource? = null,
    glowKey: String? = null,
    seedsPage: Boolean = false,
    dim: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val w = with(density) { POSTER_W_DP.dp.roundToPx() }
    val h = with(density) { POSTER_H_DP.dp.roundToPx() }
    val u = url?.takeIf { it.isNotBlank() }
    val picture = rememberPicture(listOfNotNull(u), w, h)
    val art = picture.bitmap
    val alpha by animateFloatAsState(if (art != null) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "poster")
    val shape = LumoraTileDefaults.PosterShape
    // The show view's head hands its show's palette to the page: cached at once, else read from
    // the poster in Coil's cache once it is in (never on bind).
    val seed = if (seedsPage) LocalShowSeed.current else null
    if (seed != null && glowKey != null) {
        val context = LocalContext.current
        LaunchedEffect(glowKey, art != null) {
            if (seed.key == glowKey && seed.palette != null) return@LaunchedEffect
            PaletteStore.cached(glowKey)?.let {
                seed.set(glowKey, it)
                return@LaunchedEffect
            }
            if (art == null) return@LaunchedEffect
            val p = try {
                PaletteStore.of(context, glowKey, null, u)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (p != null) seed.set(glowKey, p)
        }
    }
    Box(
        Modifier
            .size(POSTER_W_DP.dp, POSTER_H_DP.dp)
            .lumoraGlow(shape, press, key = glowKey, poster = u, halo = LumoraGlowDefaults.HaloSmall)
            .clip(shape)
            .then(if (dim) Modifier.graphicsLayer { this.alpha = FAILED_DIM } else Modifier)
            .then(if (picture.none) Modifier.background(lumoraTitleBrush(name)) else Modifier.background(cs.surfaceContainerHighest)),
        contentAlignment = Alignment.Center,
    ) {
        // While it loads, and when there is none: the title's initial, so the tile never reads as an
        // empty box (it fades out under the art as that comes in).
        if (alpha < 1f) ArtInitial(name, Modifier.graphicsLayer { this.alpha = 1f - alpha })
        if (art != null) {
            Image(
                art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
            )
        }
    }
}

/** A picture's stand-in mark: the title's first letter (or digit), else a film glyph. */
@Composable
private fun ArtInitial(name: String, modifier: Modifier = Modifier) {
    val initial = remember(name) {
        name.trim().removePrefix("The ").trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
    }
    val tint = Color.White.copy(alpha = 0.78f)
    if (initial != null) {
        Text(
            initial,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = tint,
            modifier = modifier,
        )
    } else {
        Icon(androidx.compose.material.icons.Icons.Rounded.Movie, contentDescription = null, tint = tint, modifier = modifier.size(24.dp))
    }
}

/**
 * An episode's 16:9 picture in the kit's wide shape: its own, the saved meta's, the show's poster
 * (the next when one fails). Hide spoilers on and not watched yet: blurred (Android 12+), else the
 * show's backdrop. It glows like [Poster], in its show's colour (the palette is read from the
 * show's poster, never from an episode's picture).
 */
@Composable
private fun Still(
    a: DownloadsActivity,
    item: DownloadItem,
    width: Dp,
    press: InteractionSource? = null,
    glowKey: String? = null,
    dim: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val secret = a.isSecret(item)
    val blur = secret && Build.VERSION.SDK_INT >= 31
    val urls = if (secret && !blur) a.spoilerFree(item) else a.stillsOf(item)
    val height = width * 9f / 16f
    val w = with(density) { width.roundToPx() }
    val h = with(density) { height.roundToPx() }
    val picture = rememberPicture(urls, w, h)
    val art = picture.bitmap
    val alpha by animateFloatAsState(if (art != null) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "still")
    val shape = LumoraTileDefaults.WideShape
    Box(
        Modifier
            .width(width)
            .height(height)
            .lumoraGlow(shape, press, key = glowKey, poster = item.poster?.takeIf { it.isNotBlank() }, halo = LumoraGlowDefaults.HaloSmall)
            .clip(shape)
            .then(if (dim) Modifier.graphicsLayer { this.alpha = FAILED_DIM } else Modifier)
            // None of its pictures: the kit's no-art stand-in, the title's own gradient.
            .then(if (picture.none) Modifier.background(lumoraTitleBrush(item.title)) else Modifier.background(cs.surfaceContainerHighest)),
        contentAlignment = Alignment.Center,
    ) {
        if (alpha < 1f) ArtInitial(item.showTitle?.takeIf { it.isNotBlank() } ?: item.title, Modifier.graphicsLayer { this.alpha = 1f - alpha })
        if (art != null) {
            Image(
                art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = alpha }
                    .then(if (blur) Modifier.blur(SPOILER_BLUR_DP.dp) else Modifier),
            )
        }
    }
}

/** A row's picture: its [bitmap] once in; [none]: there is none (no url, or every one failed). */
private class Picture {
    var bitmap by mutableStateOf<ImageBitmap?>(null)
    var none by mutableStateOf(false)
}

/**
 * The first of [urls] that loads, through the app's Coil loader (its own pool for the artwork
 * host), decoded at most [widthPx] x [heightPx]. No bitmap while it comes and when none does
 * ([Picture.none] then). Kept for as long as the row is composed: the once-a-second progress ticks
 * never load it again.
 */
@Composable
private fun rememberPicture(urls: List<String>, widthPx: Int, heightPx: Int): Picture {
    val ctx = LocalContext.current
    val picture = remember(urls) { Picture().apply { none = urls.isEmpty() } }
    LaunchedEffect(urls) {
        for (u in urls) {
            val req = ImageRequest.Builder(ctx).data(u)
                .size(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1))
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .build()
            val image = try {
                (ctx.imageLoader.execute(req) as? SuccessResult)?.image
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (image != null) {
                picture.bitmap = image.toBitmap().asImageBitmap()
                return@LaunchedEffect
            }
        }
        picture.none = true
    }
    return picture
}

/** An episode picture's width: 30% of the page's column (640dp at most unfolded), 112–148dp. Never a fixed width. */
private fun stillWidth(screenWidthDp: Int): Dp {
    val column = if (screenWidthDp >= WIDE_DP) minOf(screenWidthDp, COLUMN_DP) else screenWidthDp
    return (column * STILL_SHARE).coerceIn(STILL_MIN_DP, STILL_MAX_DP).dp
}

// ── Questions ──

/** The open question (kept in the activity's saved state: a fold brings it back), and a profile's PIN. */
@Composable
private fun Dialogs(a: DownloadsActivity, ui: DownloadsUi) {
    val d = ui.dialog
    when {
        d == null -> Unit
        d == DownloadsActivity.DIALOG_DELETE_PICKED -> {
            val n = ui.selected.size
            if (n == 0) {
                LaunchedEffect(d) { ui.dialog = null }
            } else {
                // One question for them all (no Undo: the files go).
                AlertDialog(
                    onDismissRequest = { ui.dialog = null },
                    title = { Text(pluralStringResource(R.plurals.downloads_delete_n, n, n)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ui.dialog = null
                            a.deletePicked()
                        }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.profile_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { ui.dialog = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
                )
            }
        }
        d.startsWith(DownloadsActivity.DIALOG_DELETE_WATCHED) -> {
            val show = d.removePrefix(DownloadsActivity.DIALOG_DELETE_WATCHED)
            val list = a.watchedDoneOf(show)
            if (ui.items != null && list.isEmpty()) {
                LaunchedEffect(d) { ui.dialog = null }
            } else if (list.isNotEmpty()) {
                AlertDialog(
                    onDismissRequest = { ui.dialog = null },
                    title = { Text(pluralStringResource(R.plurals.r2dl_delete_watched_q, list.size, list.size)) },
                    text = { Text(stringResource(R.string.r2dl_delete_watched_message)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ui.dialog = null
                            a.deleteAll(list)
                        }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.delete)) }
                    },
                    dismissButton = { TextButton(onClick = { ui.dialog = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
                )
            }
        }
        d.startsWith(DownloadsActivity.DIALOG_DOWNLOAD_NOW) -> {
            // A row waiting for Wi-Fi was tapped: ask before it uses mobile data (its button doesn't ask).
            val id = d.removePrefix(DownloadsActivity.DIALOG_DOWNLOAD_NOW)
            val item = ui.items?.firstOrNull { it.id == id }
            if (ui.items != null && item == null) {
                LaunchedEffect(d) { ui.dialog = null }
            } else if (item != null) {
                AlertDialog(
                    onDismissRequest = { ui.dialog = null },
                    title = { Text(stringResource(R.string.r2dl_download_now_title)) },
                    text = { Text(stringResource(R.string.r2dl_download_now_message, item.title)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ui.dialog = null
                            a.downloadNow(id)
                        }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.r2dl_download_now)) }
                    },
                    dismissButton = { TextButton(onClick = { ui.dialog = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
                )
            }
        }
        else -> LaunchedEffect(d) { ui.dialog = null }
    }
    ProfilePin.parse(ui.pin)?.let { (mode, profile, _) ->
        ProfilePinDialog(
            mode = mode,
            profile = profile,
            title = stringResource(R.string.profile_pin_enter, a.ownerName(profile)),
            finger = stringResource(R.string.finger_open, a.ownerName(profile)),
            onDismiss = { ui.pin = null },
            onDone = { event ->
                ui.pin = null
                if (event == ProfilePin.EVENT_UNLOCKED) a.unlockedOwner(profile)
            },
        )
    }
}

/**
 * The list's padding (the kit's): 16dp at the sides, the app bar plus 8dp at the top, and the
 * navigation bar (or keyboard) plus 24dp at the bottom. Read when the list is measured.
 */
private class ListPadding(
    private val scaffold: PaddingValues,
    private val bottom: WindowInsets,
    private val density: Density,
    private val under: Dp = 0.dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateTopPadding(): Dp = scaffold.calculateTopPadding() + 8.dp
    override fun calculateBottomPadding(): Dp = 24.dp + under + with(density) { bottom.getBottom(this).toDp() }
}

/** How long the download the page was opened at stays lit (ms), and how long its row is waited for. */
private const val HIGHLIGHT_MS = 2_600L
private const val TARGET_GIVE_UP_MS = 6_000L
private const val POSTER_W_DP = 52
/** What the picked downloads' toolbar takes over the list's foot. */
private const val TOOLBAR_ROOM_DP = 72
private const val POSTER_H_DP = 78
/** A failed download's picture is dimmed to this. */
private const val FAILED_DIM = 0.45f
/** How soft an unwatched episode's picture is with spoilers hidden. */
private const val SPOILER_BLUR_DP = 14
/** The page column unfolded, and an episode picture's share of it and its width range. */
private const val WIDE_DP = 600
private const val COLUMN_DP = 640
private const val STILL_SHARE = 0.3f
private const val STILL_MIN_DP = 112f
private const val STILL_MAX_DP = 148f
/** The empty page fills the screen less the bar and the insets (at least this tall). */
/** Side by side: the list pane's width, as Settings' (the show's pane takes the rest). */
private const val LIST_PANE_DP = 360

private const val EMPTY_CHROME_DP = 300
private const val EMPTY_MIN_DP = 320


/**
 * A row's trailing action, ONE pattern for every row type (W3-POLISH-A): a 40dp tonal circle with
 * a 20dp glyph, as the download's own button ([ItemButton]) is. Only a series group keeps a chevron.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

/**
 * A top bar action that says what it does in words ("Resume all", "Pause all"): a lone play circle
 * beside the big title read as playing something. A small tonal button with its glyph and label.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.FilledTonalButton(
        onClick = onClick,
        shapes = androidx.compose.material3.ButtonDefaults.shapes(),
        // The bar's action pill (LumoraTopAppBar) wraps the actions and is drawn in
        // surfaceContainerHighest: the button fills it exactly in the same tone, so the bar shows
        // ONE pill (an end padding left an 8dp sliver of the pill past the button: a doubled shape).
        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = androidx.compose.material3.ButtonDefaults.ButtonWithIconContentPadding,
        modifier = Modifier.height(40.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1)
    }
}

/**
 * What can be done with the picked downloads, under the thumb (M3 Expressive's floating toolbar, 2026-12-24; four small icons in
 * the top bar before): Pause and Resume while they mean something for what is picked, and Delete, lit, which asks first.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickedToolbar(a: DownloadsActivity, ui: DownloadsUi, page: DownloadsPage, modifier: Modifier = Modifier) {
    val motion = MaterialTheme.motionScheme
    androidx.compose.animation.AnimatedVisibility(
        visible = ui.selecting,
        modifier = modifier,
        enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
        exit = androidx.compose.animation.slideOutVertically(motion.fastSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
    ) {
        val picked = page.onPage.filter { it.id in ui.selected }
        val pill = androidx.compose.foundation.shape.CircleShape
        androidx.compose.material3.HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.padding(bottom = 16.dp).lumoraGlow(pill, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction),
            colors = androidx.compose.material3.FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            shape = pill,
        ) {
            IconButton(onClick = { a.pausePicked() }, enabled = picked.any { it.state.canPause }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Pause, contentDescription = stringResource(R.string.download_pause))
            }
            IconButton(onClick = { a.resumePicked() }, enabled = picked.any { it.state.canResume }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.download_resume))
            }
            androidx.compose.material3.Button(
                onClick = { ui.dialog = DownloadsActivity.DIALOG_DELETE_PICKED },
                shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                enabled = picked.isNotEmpty(),
                modifier = Modifier.padding(start = 4.dp),
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.delete), maxLines = 1)
            }
        }
    }
}
