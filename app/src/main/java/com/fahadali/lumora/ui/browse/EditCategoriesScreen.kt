@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.outlined.PushPin
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.m3e.components.LumoraSubheader
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBarSearch
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.tileBounds
import com.fahadali.lumora.ui.m3e.settings.DragHandle
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalBlockKey
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.PageBlock
import com.fahadali.lumora.ui.m3e.settings.PageScope
import com.fahadali.lumora.ui.m3e.settings.ReorderState
import com.fahadali.lumora.ui.m3e.settings.SearchAction
import com.fahadali.lumora.ui.m3e.settings.SettingsSwitch
import com.fahadali.lumora.ui.m3e.settings.groupItemKey
import com.fahadali.lumora.ui.m3e.settings.makeWay
import com.fahadali.lumora.ui.m3e.settings.rememberPageSearch
import com.fahadali.lumora.ui.m3e.settings.rememberReorderState
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.viewinterop.AndroidView
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.m3e.findActivity
import com.fahadali.lumora.ui.common.categoryLabel

/** The Pinned group's key (its rows' list keys: [groupItemKey]). */
private const val PINNED = "pinned"
private const val ALL = "all"

/** One category as the page shows it. */
private data class EditCategory(val name: String, val count: Int, val hidden: Boolean, val pinned: Boolean)

/**
 * Edit categories in Material 3 Expressive (see [EditCategoriesActivity]), in the page kit of the
 * screens it opens from (Live TV, Channels: near-black page, the kit's bar with the tonal Back and
 * Search, subheaders on the cards' edge), on the settings builder (PageScope): a "Pinned" group whose rows are dragged into a new order by their
 * handle, and "All categories". Every row's switch shows or hides the category (a tap on the row
 * does too), its pin puts it in Pinned (or takes it out), and a long-press opens a still menu with
 * both. Everything is saved at once (CategoryPrefs, per playlist and kind) and every category list
 * follows; a drag saves once, when the finger lifts.
 */
@Composable
internal fun EditCategoriesScreen(playlistId: Long, kind: String, onBack: () -> Unit) {
    // Its own activity has no title on show: the Lumora light of the Live TV / categories page it
    // was opened from (CategoryPagesTheme), never the neutral graphite of a different-looking app.
    // Lumora light (round 3 critics: a flat cs.surface here looked like another app next to Live TV):
    // the still breathing field of Live TV and the channel lists behind the page, in the palette the
    // page is drawn in; nothing known at all (a fresh process, no channel's logo cached): the warm
    // Lumora colour the channel lists fall back to, never the neutral graphite. Living art off: the
    // theme's plain surface, as before (LumoraTitleTheme gives the system palette then).
    val context = LocalContext.current
    val living = remember(context) { LumoraPrefs.livingArt(context) }
    val warm = remember { ArtPalette.fromSeed(WARM_FALLBACK_KEY, WARM_FALLBACK_SEED, ArtPalette.Source.POSTER) }
    CategoryPagesTheme(record = true, playlistId = playlistId) {
        // The palette the theme draws in, in the same frame (LocalCategoryPagesPalette, as Live TV's
        // cards): read through onPalette it came a frame late, so every open with a known palette
        // started on the warm one and faded over to it.
        val shown = LocalCategoryPagesPalette.current ?: warm
        // Live TV's cards (round 2 critics): the rows are the field's colour lifted a tone, the
        // lifted row a tone more, never the scheme's grey-brown surfaceContainerHigh over the field.
        val field = shown.takeIf { living }
        val nightMode = com.fahadali.lumora.ui.m3e.isNight()
        val tints = remember(field, nightMode) { field?.let { LumoraFieldTints.of(it.page(nightMode)) } }
        Box(Modifier.fillMaxSize()) {
            if (living) PageField(shown)
            // One tree whichever palette is in use: the page keeps its state when the real one arrives.
            LumoraTitleTheme(shown) {
                // The kit's own local (round 4 critics: a private one left the kit blind to the
                // page's light): the bar's Back and Search discs, the search field, the long-press
                // menu and the rows all wear the field's tints, never #3F322B discs over red rows.
                CompositionLocalProvider(LocalLumoraFieldTints provides tints) {
                    EditCategoriesContent(playlistId, kind, living, field?.let { Color(it.page(nightMode).deep).copy(alpha = 1f) }, onBack)
                }
            }
        }
    }
}

/** Lumora's warm page colour (the channel lists' fallback): the page is never a flat neutral one. */
private const val WARM_FALLBACK_KEY = "lumora:warm"
private const val WARM_FALLBACK_SEED = 0xFFB0683A.toInt()

/**
 * The page's still breathing field (Live TV's and the channel lists' rule): [p]'s field, its title's
 * backdrop from Coil's cache when it is a Stremio title's palette (never fetched), behind the whole
 * page. The window's background goes while it is up (one full-screen layer, not two). Still: no
 * drift, no frames at rest.
 */
@Composable
private fun PageField(p: ArtPalette) {
    val context = LocalContext.current
    val shownOnce = remember { booleanArrayOf(false) }
    AndroidView(
        factory = { ctx ->
            BreathingField(ctx).apply {
                still = true
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { f ->
            val backdrop = fieldBackdropKey(p)?.let { TitleArt.backdrop(it) }
            // The first show snaps (the page's first frame), later palettes cross-fade.
            f.show(p, backdrop, null, animate = shownOnce[0])
            shownOnce[0] = true
        },
    )
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        val saved = window?.decorView?.background
        window?.setBackgroundDrawable(null)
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

@Composable
private fun EditCategoriesContent(
    playlistId: Long,
    kind: String,
    living: Boolean,
    /** The field's deep colour (Living art on): the bar's band as it collapses, as the shell's top band. */
    band: Color?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val app = remember(context) { context.app }
    val cats = app.categoryPrefs
    val strings = remember(context) { context.resources }
    val host = rememberSettingsHost(onBack)
    val search = rememberPageSearch()
    val listState = rememberLazyListState()
    val longPress = rememberTileLongPress()
    var menu by remember { mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null) }
    /** The pinned order while a row is dragged (saved once, when the finger lifts). */
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    // Hidden ones included, in the provider's order. The adult filter as it was when the page opened.
    val groupsFlow = remember(playlistId, kind) { app.repository.observeAllGroups(playlistId, kind, app.settings.hideAdult) }
    val groups: List<GroupCount>? by groupsFlow.collectAsStateWithLifecycle(initialValue = null)
    // Read: the page is built again on every change (here, a list page, another screen).
    cats.version.collectAsStateWithLifecycle().value

    val prefix = groupItemKey(PINNED, "")
    val reorder = rememberReorderState(
        listState = listState,
        group = PINNED,
        onMove = { from, to ->
            val order = (dragOrder ?: cats.pinned(playlistId, kind)).toMutableList()
            val i = order.indexOf(from.removePrefix(prefix))
            val j = order.indexOf(to.removePrefix(prefix))
            if (i >= 0 && j >= 0) {
                order.add(j, order.removeAt(i))
                dragOrder = order
            }
        },
        onDrop = {
            // Saved first: the rebuild that follows reads the new order (no jump back for a frame).
            dragOrder?.let { cats.setPinnedOrder(playlistId, kind, it) }
            dragOrder = null
        },
    )

    val kindName = stringResource(
        when (kind) {
            Kind.MOVIE -> R.string.tab_movies
            Kind.SERIES -> R.string.tab_series
            else -> R.string.tab_live
        }
    )

    fun pin(c: EditCategory) = cats.setPinned(playlistId, kind, c.name, !c.pinned)
    fun hide(c: EditCategory) = cats.setHidden(playlistId, kind, c.name, !c.hidden)

    fun menuOf(c: EditCategory): List<Pair<String, () -> Unit>> = listOf(
        strings.getString(if (c.pinned) R.string.category_unpin else R.string.category_pin) to { pin(c); host.changed() },
        // host.changed(), as the row's own switch and pin: the page is rebuilt from host.version only.
        strings.getString(if (c.hidden) R.string.category_show else R.string.category_hide) to { hide(c); host.changed() },
    )

    // The page is built from the host's version (every row's change bumps it) and the drag's state.
    host.version
    val dragging = reorder.draggingKey
    val page = PageScope().apply {
        val all = groups
        if (all == null) {
            loading()
            return@apply
        }
        val hidden = cats.hidden(playlistId, kind)
        val saved = cats.pinned(playlistId, kind)
        val byName = all.associateBy { it.name }
        val q = search.query.trim()
        // The raw name ("UK | Sports") or what the row says ("Sports · UK"): either finds it.
        val match = { name: String -> q.isEmpty() || name.contains(q, ignoreCase = true) || categoryLabel(name).contains(q, ignoreCase = true) }
        val pinned = (dragOrder ?: saved).mapNotNull { byName[it] }
            .map { EditCategory(it.name, it.count, hidden = false, pinned = true) }
        val pinnedShown = pinned.filter { match(it.name) }
        val rest = all.filter { it.name !in saved && match(it.name) }
            .map { EditCategory(it.name, it.count, hidden = it.name in hidden, pinned = false) }
        if (pinnedShown.isEmpty() && rest.isEmpty()) return@apply

        if (q.isEmpty()) {
            val help = strings.getString(R.string.live_edit_help)
            add("d:help", PageBlock.TYPE_DESCRIPTION) { PageDescription(help) }
            if (kind == com.fahadali.lumora.data.db.Kind.LIVE && cats.hidden(playlistId, com.fahadali.lumora.data.CategoryPrefs.ONE).isNotEmpty()) {
                add("d:back", PageBlock.TYPE_DESCRIPTION) {
                    androidx.compose.material3.TextButton(
                        onClick = { cats.showOnly(playlistId, com.fahadali.lumora.data.CategoryPrefs.ONE, emptyList(), null); host.changed() },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) { Text(strings.getString(R.string.channels_back)) }
                }
            }
        }
        val order = pinned.map { it.name }

        fun summary(c: EditCategory): String {
            val count = strings.getQuantityString(R.plurals.categories_channels, c.count, c.count)
            return if (c.hidden) strings.getString(R.string.categories_row_hidden, count) else count
        }

        fun open(c: EditCategory, at: Rect?) {
            menu = c.name to menuOf(c)
            longPress.open(c.name, at)
        }

        if (pinnedShown.isNotEmpty()) subheader(strings.getString(R.string.categories_pinned), PINNED)
        // The lifted row is out of the group while it is dragged: the rows on either side of its
        // empty slot close their corners there (two whole cards), never a square edge over a gap.
        val lifted = pinnedShown.indexOfFirst { prefix + it.name == dragging }
        val n = pinnedShown.size
        group(PINNED) {
            pinnedShown.forEachIndexed { i, c ->
                // Drag has no voice: screen readers get Move up / Move down / Move to top on the row.
                val at = order.indexOf(c.name)
                val moves = buildList<Pair<String, () -> Unit>> {
                    fun move(to: Int) {
                        val next = order.toMutableList().apply { add(to.coerceIn(0, size - 1), removeAt(at)) }
                        cats.setPinnedOrder(playlistId, kind, next)
                        view.announceForAccessibility(strings.getString(R.string.r2hp_moved, categoryLabel(c.name)))
                    }
                    if (at > 0) {
                        add(strings.getString(R.string.r2hp_move_up) to { move(at - 1) })
                        add(strings.getString(R.string.r2hp_move_to_top) to { move(0) })
                    }
                    if (at in 0 until order.size - 1) add(strings.getString(R.string.r2hp_move_down) to { move(at + 1) })
                }
                custom(c.name, PageBlock.TYPE_SWITCH) { shapes ->
                    val rowShapes = when {
                        lifted < 0 || i == lifted -> shapes
                        i < lifted -> ListItemDefaults.segmentedShapes(index = i, count = lifted)
                        else -> ListItemDefaults.segmentedShapes(index = i - lifted - 1, count = n - lifted - 1)
                    }
                    CategoryRow(c, summary(c), rowShapes, reorder, moves, { hide(c) }, { pin(c) }) { b -> open(c, b) }
                }
            }
        }
        if (rest.isNotEmpty()) subheader(strings.getString(R.string.categories_all), ALL)
        group(ALL) {
            for (c in rest) {
                custom(c.name, PageBlock.TYPE_SWITCH) { shapes ->
                    CategoryRow(c, summary(c), shapes, null, emptyList(), { hide(c) }, { pin(c) }) { b -> open(c, b) }
                }
            }
        }
    }
    val blocks = page.blocks
    // A row lifted for a reorder: an open long-press menu (and its dim) goes at once.
    LaunchedEffect(dragging != null) { if (dragging != null) longPress.dismiss() }

    // The page kit of the screens it is opened from (Live TV, Channels): the Lumora-lit page (the still field), the kit's
    // collapsing bar with the tonal Back, subheaders and rows on one 16dp edge, at most LIST_MAX wide.
    val cs = MaterialTheme.colorScheme
    // Over the breathing field (Living art on) the page draws no fill of its own; the bar's band
    // still takes one tone up as it collapses, so rows scrolling under it never show through.
    val pageColor = if (living) Color.Transparent else cs.surface
    // Over the field the band is the field's own deep colour (DESIGN_ONE_SYSTEM 4's top band), never
    // the scheme's grey-brown surfaceContainer over a red field (two palettes on one page).
    val scrolled = band ?: cs.surfaceContainer
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    val scope = rememberCoroutineScope()
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.ime)
    val toTop: () -> Unit = {
        scope.launch { listState.animateScrollToItem(0) }
        scrollBehavior.state.heightOffset = 0f
    }

    CompositionLocalProvider(LocalSettingsHost provides host) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = pageColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { LumoraSnackbarHost(host.snackbar, Modifier.windowInsetsPadding(bottomInsets)) },
            topBar = {
                // The bar's back, title and search on the list's edge: the bar is as wide as the
                // list (LIST_MAX, centred), and its band (the page's colour, one tone up as it
                // collapses, as the bar draws it) is drawn here across the whole window, in the draw phase.
                val barState = scrollBehavior.state
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawRect(lerp(pageColor, scrolled, FastOutLinearInEasing.transform(barState.collapsedFraction)))
                        }
                        .windowInsetsPadding(horizontal),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    LumoraTopAppBar(
                        modifier = Modifier.widthIn(max = LIST_MAX).fillMaxWidth(),
                        title = stringResource(R.string.categories_edit),
                        subtitle = kindName,
                        scrollBehavior = scrollBehavior,
                        onBack = onBack,
                        onTitleTap = toTop,
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        search = if (!search.active) {
                            null
                        } else {
                            {
                                LumoraTopAppBarSearch(
                                    query = search.query,
                                    onQueryChange = { search.query = it },
                                    onClose = { search.close() },
                                )
                            }
                        },
                        actions = { SearchAction(search) },
                    )
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .windowInsetsPadding(horizontal),
                contentAlignment = Alignment.TopCenter,
            ) {
                val bottom = bottomInsets.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    modifier = Modifier.fillMaxHeight().widthIn(max = LIST_MAX).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 24.dp),
                ) {
                    items(blocks, key = { it.key }, contentType = { it.type }) { block ->
                        // As SettingsList: the pinned rows make way on a spring, the dragged one follows the finger.
                        // Every other item also opens room around the lifted card (makeWay), so it never
                        // covers a resting row between two swaps.
                        val way = Modifier.makeWay(reorder, block.key)
                        if (reorder.owns(block.key)) {
                            CompositionLocalProvider(LocalBlockKey provides block.key) {
                                Box(reorder.itemModifier(this, block.key).then(way)) { block.content() }
                            }
                        } else {
                            Box(way) { block.content() }
                        }
                    }
                }
                if (blocks.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (search.query.isBlank()) {
                            EmptyState(Icons.AutoMirrored.Rounded.List, stringResource(R.string.no_channels), stringResource(R.string.r3_lists_categories_empty_hint))
                        } else {
                            EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.r3_lists_no_match_hint))
                        }
                    }
                }
                // Over the list, never inside it: what scrolls under the menu never moves it.
                // The kit's long-press menu as every page has it: the app's one symbol set
                // (ItemActions.iconLookup, the StillMenu default: pin, eye-off / eye).
                StillMenu(longPress, items = { key -> menu?.takeIf { it.first == key }?.second.orEmpty() })
            }
        }
    }
    // Search open: Back closes it first (and clears what was typed).
    BackHandler(enabled = search.active) { search.close() }
}

/** A group's subheader, Live TV's (LumoraSubheader): on the cards' edge, 8dp under the bar first. */
private fun PageScope.subheader(title: String, key: String) {
    val top = if (blocks.isEmpty()) 8.dp else 20.dp
    add("h:$key", PageBlock.TYPE_HEADER) { LumoraSubheader(title, top = top) }
}

/** The page's help line, on the cards' edge. */
@Composable
private fun PageDescription(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = PAGE_INSET, end = PAGE_INSET, top = 4.dp, bottom = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A category's row: the drag handle last on a pinned one (it drags at once; the other rows keep
 * its slot, and a hidden row its pin's, so the columns line up), the name and how many
 * channels, the pin and the shown / hidden switch at the end. A tap shows or hides it, a long-press
 * opens its menu at the row's spot ([onLongPress] gets where the row is, read at the press).
 */
@Composable
private fun CategoryRow(
    c: EditCategory,
    summary: String,
    shapes: ListItemShapes,
    reorder: ReorderState?,
    moves: List<Pair<String, () -> Unit>>,
    onToggleHidden: () -> Unit,
    onTogglePin: () -> Unit,
    onLongPress: (Rect?) -> Unit,
) {
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemKey = LocalBlockKey.current
    val interactions = remember { MutableInteractionSource() }
    val bounds = rememberTileBounds()
    val cs = MaterialTheme.colorScheme
    /** The finger is down on this row's drag handle: the row's long press is the drag's, not the menu's. */
    var handleHeld by remember { mutableStateOf(false) }
    // The lifted row (dragged, or settling into its slot): an M3E pick-up, raised over the rows at
    // rest. A whole tonal card (secondaryContainer, the title's tone; the rows are
    // surfaceContainerHigh), all corners round while it is out of the group, a shadow and a small
    // scale-up on the motion scheme's spring. No outline: a lift, not a selected box.
    // On the field (Living art on) the rows are Live TV's cards (LumoraFieldTints: the field's colour
    // a tone up) and the lifted one a tone over them, with the page's ink (round 2 critics: grey-brown
    // slabs here next to Live TV's red cards).
    val tints = LocalLumoraFieldTints.current
    val lifted = reorder != null && itemKey != null && reorder.draggingKey == itemKey
    val liftShape = MaterialTheme.shapes.large
    val night = com.fahadali.lumora.ui.m3e.isNight()
    val lift by animateDpAsState(if (lifted) LIFT_SHADOW else 0.dp, MaterialTheme.motionScheme.fastEffectsSpec(), label = "lift")
    val scale by animateFloatAsState(if (lifted) LIFT_SCALE else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "liftScale")
    val restColor = tints?.card ?: cs.surfaceContainerHigh
    val liftColor = tints?.raised ?: cs.secondaryContainer
    val liftInk = if (tints != null) cs.onSurface else cs.onSecondaryContainer
    // Live TV's and Channels' rows: a card one tone above the page.
    val container by animateColorAsState(
        if (lifted) liftColor else restColor,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "liftColor",
    )
    val rowColors = ListItemDefaults.segmentedColors(
        containerColor = container,
        disabledContainerColor = container,
        contentColor = if (lifted) liftInk else cs.onSurface,
        leadingContentColor = if (lifted) liftInk else cs.onSurfaceVariant,
        supportingContentColor = if (lifted) liftInk.copy(alpha = 0.8f) else cs.onSurfaceVariant,
        draggedContainerColor = liftColor,
        draggedContentColor = liftInk,
        draggedLeadingContentColor = liftInk,
        draggedTrailingContentColor = liftInk,
        draggedSupportingContentColor = liftInk,
    )
    SegmentedListItem(
        onClick = {
            haptics.performHapticFeedback(if (c.hidden) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onToggleHidden()
            host.changed()
        },
        onLongClick = {
            // A reorder and the menu never together (round 2 critics: the menu's dim and its lit
            // hole showed over a drag): no menu while the finger is on a drag handle, or while any
            // row is lifted (a second finger's long press mid-drag).
            if (handleHeld || reorder?.draggingKey != null) return@SegmentedListItem
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            // Under the row's END (its pin and switch), as Live TV's: the pressed row's name, the next
            // row's name and the next group's subheader stay readable.
            val room = with(density) { MENU_ROOM.toPx() }
            onLongPress(bounds.bounds()?.let { b -> Rect((b.right - room).coerceAtLeast(b.left), b.top, b.right, b.bottom) })
        },
        shapes = if (lifted) shapes.copy(shape = liftShape, draggedShape = liftShape) else shapes,
        modifier = Modifier
            .padding(horizontal = PAGE_INSET)
            .graphicsLayer {
                shadowElevation = lift.toPx()
                if (!night) {
                    // Black at full strength is a hard frame on a pale page.
                    ambientShadowColor = Color.Black.copy(alpha = 0.3f)
                    spotShadowColor = Color.Black.copy(alpha = 0.3f)
                }
                shape = liftShape
                clip = false
                scaleX = scale
                scaleY = scale
            }
            .tileBounds(bounds)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(!c.hidden)
                if (moves.isNotEmpty()) {
                    customActions = moves.map { (label, action) ->
                        CustomAccessibilityAction(label) {
                            action()
                            host.changed()
                            true
                        }
                    }
                }
            },
        // The drag handle sits in the trailing controls, not before the name: a leading handle
        // pushed pinned names ~56dp in from the other rows' (round 2). It is the FIRST of them
        // (handle, pin, switch) and every other row keeps its slot empty there, between the name and
        // the pin: the switches sit against the end padding and the pins and switches form one
        // column in both groups (round 1 of the polish: a handle after the switch moved a pinned
        // row's controls ~40dp left of the others').
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.pinned) {
                    // Watches the handle's touches without taking them (the Initial pass, nothing
                    // consumed): the drag still starts at once, the row only learns not to open its menu.
                    Box(
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                handleHeld = true
                                try {
                                    do {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                    } while (e.changes.any { it.pressed })
                                } finally {
                                    handleHeld = false
                                }
                            }
                        },
                    ) { DragHandle(reorder, itemKey, interactions) }
                } else {
                    Spacer(Modifier.size(HANDLE_SLOT))
                }
                // A hidden category has no pin: pinning would show it again (the switch does that).
                if (!c.hidden) {
                    IconToggleButton(
                        checked = c.pinned,
                        onCheckedChange = { on ->
                            haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                            onTogglePin()
                            host.changed()
                        },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = cs.primary),
                    ) {
                        Icon(
                            if (c.pinned) LumoraIcons.pin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(if (c.pinned) R.string.category_unpin else R.string.category_pin),
                        )
                    }
                } else {
                    // The pin's slot stays: every row's pin and switch on the same columns.
                    Spacer(Modifier.minimumInteractiveComponentSize().size(PIN_SLOT))
                }
                SettingsSwitch(!c.hidden)
            }
        },
        supportingContent = { Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = rowColors,
        interactionSource = interactions,
        // The page lists every prefix's categories together: "Sports · UK" (categoryLabel), as Live TV's
        // Pinned group says it, never the provider's raw "UK | Sports" (round 1 critics). The raw
        // name stays what is saved (CategoryPrefs) and searched.
        content = { Text(remember(c.name) { categoryLabel(c.name) }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** The lifted row's shadow (M3 dragged state, a level up: on the dark page level 3 didn't show). */
private val LIFT_SHADOW = 8.dp

/** The lifted row's scale-up. */
private const val LIFT_SCALE = 1.03f

/** A row's long-press menu sits under the last [MENU_ROOM] of the row (Live TV's). */
private val MENU_ROOM = 168.dp

/** The page's side inset: subheaders, the help line and the cards on one edge (Live TV's PAGE_INSET). */
private val PAGE_INSET = 16.dp

/**
 * Unfolded, the page (its bar's back, title and search, the help line, the subheaders and the
 * cards) stops growing here, centred, so the controls stay near the names (round 1: 840dp left the
 * pin and switch far from the names, and the bar stayed at the window's edge).
 */
private val LIST_MAX = 640.dp

/** The drag handle's slot (DragHandle's 40dp box), kept empty on rows that can't be dragged. */
private val HANDLE_SLOT = 40.dp

/** The pin's slot on a hidden row (IconButton's container; the touch target pads it to 48dp). */
private val PIN_SLOT = 40.dp

