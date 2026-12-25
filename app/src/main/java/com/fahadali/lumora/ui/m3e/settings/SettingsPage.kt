@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import com.fahadali.lumora.ui.common.tapFelt
import androidx.compose.ui.draw.clipToBounds
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBarSearch
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar

/**
 * A settings page in the Android 16 Settings look: an M3E large flexible top app bar
 * ([SettingsTopAppBar]) that collapses on scroll (exitUntilCollapsed), its title gliding into the
 * collapsed bar, and below it headers, descriptions and segmented card groups built by [content].
 *
 * [content] runs during composition after the page has read the host's version, so it reads the
 * saved settings directly: every change bumps the version (a SharedPreferences listener, and every
 * row's callback), which builds the page again (a few dozen rows, cheap). Rows that depend on other
 * rows (enabled only while a switch is on) need no extra state. Every row of a group is an item of
 * its own in the list, so scrolling composes one row at a time.
 *
 * The list's scroll and the bar's collapse are saved state: a fold (the activity is recreated) or a
 * theme change comes back to the same spot. Edge to edge: the bar takes the status bar's height,
 * the list ends above the navigation bar (or the keyboard).
 */
@Composable
fun SettingsPage(
    title: String,
    subtitle: String? = null,
    large: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    /** The page's list state (a page that reorders rows needs it); null: the page's own. */
    listState: LazyListState? = null,
    /** A search mode: while it is open the bar is a search field ([SearchTopBar]). */
    search: PageSearch? = null,
    /** Rows that can be dragged into a new order ([rememberReorderState]). */
    reorder: ReorderState? = null,
    /** Shown in the middle of the page when [content] builds nothing (no playlists, no match). */
    empty: (@Composable () -> Unit)? = null,
    content: PageScope.() -> Unit,
) {
    // Lumora light (round 2 critics, 2026-11-02): with no title colour the page wears Lumora's warm
    // light, not the hue-free graphite (grey cards, headers and switches on the warm page brush; a
    // checked switch that read as disabled), the same accent Explore addons wears; a title's scheme
    // (History, a title's page) is kept as it is.
    com.fahadali.lumora.ui.m3e.LumoraLightTheme {
        SectionTheme {
            androidx.compose.runtime.CompositionLocalProvider(LocalSlowTurn provides rememberSlowTurn()) {
                SettingsPageBody(title, subtitle, large, actions, listState, search, reorder, empty, content)
            }
        }
    }
}

@Composable
private fun SettingsPageBody(
    title: String,
    subtitle: String?,
    large: Boolean,
    actions: @Composable RowScope.() -> Unit,
    listState: LazyListState?,
    search: PageSearch?,
    reorder: ReorderState?,
    empty: (@Composable () -> Unit)?,
    content: PageScope.() -> Unit,
) {
    val host = LocalSettingsHost.current
    val cs = MaterialTheme.colorScheme
    host.version // read: the page is built again when a setting changes
    // The builder sees the page's own scheme (Lumora light or the title's), not the one around SettingsPage.
    val scope = PageScope(cs).apply(content)
    val blocks = scope.blocks

    // A quick settle: the bar never rests half collapsed after a fling.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    val ownState = rememberLazyListState()
    val list = listState ?: ownState
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.ime)
    // Read by the app bar while it is measured, never during composition.
    val topInset = remember(statusBars, density) { { statusBars.getTop(density) } }

    // The page's light: the warm brush Explore / Stremio addons wear (rememberLumoraPageLight: the
    // page roles' deep base with a soft glow from the top), the bar clear over it at rest and in
    // the brush's top colour once it collapses. Living art off: the plain surface, the bar one tone
    // up (surfaceContainer) once it collapses; the cards above it.
    val section = LocalSettingsSection.current
    // A section's page is lit by the section (SectionBackdrop), not by the title's brush.
    val light = com.fahadali.lumora.ui.m3e.rememberLumoraPageLight().takeIf { section == null && LocalSettingsAccent.current == null }
    val rest = Color.Transparent
    val scrolled = light?.top ?: (section ?: SettingsSection.PLAYBACK.takeIf { LocalSettingsAccent.current != null })?.let { rememberSectionColours(it).card } ?: cs.surfaceContainer
    Box(Modifier.fillMaxSize().tapFelt().then(if (light != null) Modifier.background(light.brush) else Modifier.background(cs.surface)).clipToBounds()) {
    if (section != null || LocalSettingsAccent.current != null) SectionBackdrop(section) { scrollBehavior.state.collapsedFraction }
    Scaffold(
        // The list's scroll reaches the bar first (exitUntilCollapsed): it collapses before the rows move under it.
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            LumoraSnackbarHost(host.snackbar, Modifier.windowInsetsPadding(bottomInsets))
        },
        topBar = {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                if (search != null && search.active) {
                    // The kit's search bar (its round tonal Back, as every page's search), on the
                    // page's band: never a bare arrow. The band spans the window, the field sits in
                    // the list's column, like the bar's back and title below.
                    val searchBand = if (light != null) scrolled else cs.surfaceContainerHigh
                    Box(
                        Modifier.fillMaxWidth().background(searchBand),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        LumoraTopAppBar(
                            title = title,
                            scrollBehavior = scrollBehavior,
                            modifier = Modifier.widthIn(max = MaxPageWidth).fillMaxWidth(),
                            search = {
                                LumoraTopAppBarSearch(
                                    query = search.query,
                                    onQueryChange = { search.query = it },
                                    onClose = { search.close() },
                                )
                            },
                            containerColor = searchBand,
                            scrolledContainerColor = searchBand,
                        )
                    }
                } else {
                    // The kit's bar with its own back (the tonal LumoraBackButton, as on Channels),
                    // so the back and the action pill share one icon-button style. The band spans
                    // the window, but the bar's back, title and actions sit in the list's column
                    // (at most MaxPageWidth, centred), so unfolded the header lines up with the
                    // cards under it instead of reaching the screen's edges (round 2).
                    val barState = scrollBehavior.state
                    Box(
                        Modifier
                            .fillMaxWidth()
                            // The band is painted HERE and only here (the bar is handed
                            // Color.Transparent below): drawing it twice over the bar's own width
                            // doubled a translucent band and left a seam down the page column.
                            .drawBehind {
                                drawRect(
                                    com.fahadali.lumora.ui.m3e.components.barBand(
                                        rest, scrolled,
                                        androidx.compose.animation.core.FastOutLinearInEasing.transform(barState.collapsedFraction),
                                    ),
                                )
                            }
                            .pointerInput(Unit) { },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        LumoraTopAppBar(
                            title = title,
                            scrollBehavior = scrollBehavior,
                            modifier = Modifier.widthIn(max = MaxPageWidth).fillMaxWidth(),
                            subtitle = subtitle,
                            large = large,
                            onBack = host.onBack,
                            actions = actions,
                            topInset = topInset,
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        )
                    }
                }
            }
        },
    ) { padding ->
        val contentPadding = remember(padding, bottomInsets, density) { PagePadding(padding, bottomInsets, density) }
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            SettingsList(blocks, list, contentPadding, reorder = reorder)
            if (blocks.isEmpty() && empty != null) {
                Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) { empty() }
            }
        }
    }
    }
    // Search open: Back closes it first (and clears what was typed).
    if (search != null) androidx.activity.compose.BackHandler(enabled = search.active) { search.close() }
    // The page's open dialog or sheet (declared by the builder under its key; kept across a fold).
    host.dialog?.let { key -> scope.dialogs[key]?.invoke() }
}

/** The list of a settings page: one lazy item per block, at most [MaxPageWidth] wide (centred). */
@Composable
fun SettingsList(
    blocks: List<PageBlock>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    reorder: ReorderState? = null,
) {
    LazyColumn(
        modifier = modifier.fillMaxHeight().widthIn(max = MaxPageWidth).fillMaxWidth(),
        state = listState,
        contentPadding = contentPadding,
    ) {
        items(blocks, key = { it.key }, contentType = { it.type }) { block ->
            // No item animations: a page fills in right after its first frame (the playlist table
            // answers, a line arrives) and its rows must land in place, not slide or fade there.
            // Rows that are dragged into a new order are the exception: the others make way on a
            // spring, and the dragged one follows the finger above them.
            // While one is lifted, every item also opens room around it (makeWay), so the card
            // never sits over a resting row's text between two swaps.
            if (reorder == null) {
                block.content()
            } else if (reorder.owns(block.key)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalBlockKey provides block.key, LocalReorder provides reorder) {
                    Box(reorder.itemModifier(this, block.key).makeWay(reorder, block.key)) { block.content() }
                }
            } else {
                Box(Modifier.makeWay(reorder, block.key)) { block.content() }
            }
        }
    }
}

/**
 * The list's padding: 16dp at the sides, the Scaffold's top padding (the collapsing app bar) plus
 * 8dp at the top, and the navigation bar or keyboard plus 24dp at the bottom. Read when the list is
 * measured, never during composition.
 */
private class PagePadding(
    private val scaffold: PaddingValues,
    private val bottom: WindowInsets,
    private val density: androidx.compose.ui.unit.Density,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateTopPadding(): Dp = scaffold.calculateTopPadding() + 8.dp
    override fun calculateBottomPadding(): Dp = 24.dp + with(density) { bottom.getBottom(this).toDp() }
}

/** The list key of row [row] in group [group] (what [ReorderState] and a scroll-to work with). */
fun groupItemKey(group: Any, row: String): String = "g:$group/$row"

/** Unfolded and in landscape the cards stop growing at this width, centred. */
val MaxPageWidth: Dp = 720.dp

/** The list key of the block being composed (a reorderable row starts its drag with it). */
val LocalBlockKey = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/** The reorder of the group whose row is being composed (its rows' shapes follow a drag). */
internal val LocalReorder = androidx.compose.runtime.staticCompositionLocalOf<ReorderState?> { null }

/**
 * Row [index]'s shapes in a group of [count] whose list keys are [keys], while row [dragging] (if
 * any, of this group) is lifted: the lifted row is a card of its own (large corners all round) and
 * the group splits at its slot, so the rows either side of the hole close it with large corners
 * instead of small inner ones over an empty gap (round 1 critics).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun groupRowShapes(index: Int, count: Int, keys: List<String>): androidx.compose.material3.ListItemShapes {
    val dragging = LocalReorder.current?.draggingKey
    val d = if (dragging == null) -1 else keys.indexOf(dragging)
    return when {
        d < 0 -> ListItemDefaults.segmentedShapes(index = index, count = count)
        index == d -> ListItemDefaults.segmentedShapes(index = 0, count = 1)
        index < d -> ListItemDefaults.segmentedShapes(index = index, count = d)
        else -> ListItemDefaults.segmentedShapes(index = index - d - 1, count = count - d - 1)
    }
}

/** One item of a page's list: a header, a description, one row of a card group, or anything else. */
class PageBlock internal constructor(
    val key: String,
    val type: Int,
    val content: @Composable () -> Unit,
) {
    companion object {
        const val TYPE_HEADER = 1
        const val TYPE_DESCRIPTION = 2
        const val TYPE_ITEM = 4

        // Rows of card groups: one content type per kind of row, so the list only reuses a row for one of the same kind.
        const val TYPE_SWITCH = 5
        const val TYPE_MAIN_SWITCH = 6
        const val TYPE_VALUE = 7
        const val TYPE_LINK = 8
        const val TYPE_ACTION = 9
        const val TYPE_BUTTONS = 11
        const val TYPE_SLIDER = 12
        const val TYPE_SPLIT = 13
        const val TYPE_CUSTOM = 14
        const val TYPE_INFO = 15
    }
}

/**
 * Builds a page: headers, descriptions and card groups in order. Keys keep scroll position and animations stable.
 *
 * [pageColors] is the scheme the page is drawn in ([SettingsPage] puts Lumora light around its body):
 * colours a builder bakes into a row's text (a subtitle's warning or error span) come from it, never
 * from MaterialTheme read outside SettingsPage, which is the scheme AROUND the page (the graphite with
 * no title colour). The Playlists page's "Ends in 3 days" took its tone from that graphite and came
 * out the page accent's amber (round 2 critics, 2026-11-06). A scope built outside a SettingsPage
 * (Edit categories, Downloads) gets Lumora light's scheme.
 */
class PageScope internal constructor(
    val pageColors: ColorScheme = com.fahadali.lumora.ui.m3e.LumoraSchemes.scheme(com.fahadali.lumora.ui.m3e.LumoraSchemes.lightKey()),
) {
    internal val blocks = ArrayList<PageBlock>()
    internal val dialogs = HashMap<String, @Composable () -> Unit>()
    private val keys = HashSet<String>()

    private fun uniqueKey(base: String): String {
        var key = base
        var n = 1
        while (!keys.add(key)) key = base + "#" + (n++)
        return key
    }

    internal fun add(base: String, type: Int, content: @Composable () -> Unit) {
        blocks.add(PageBlock(uniqueKey(base), type, content))
    }

    /** The space above a card group: none at the top of the page or under a header, 16dp after anything else. */
    private fun groupGap(): Dp =
        if (blocks.isEmpty() || blocks[blocks.size - 1].type == PageBlock.TYPE_HEADER) 0.dp else 16.dp

    /** titleSmall in the primary colour, over a group. [key] keeps it the same item when its text changes. */
    fun header(title: String, key: Any = title) {
        val top = if (blocks.isEmpty()) 8.dp else 20.dp
        add("h:$key", PageBlock.TYPE_HEADER) { SettingsHeader(title, top) }
    }

    /** One or two sentences under a group, in onSurfaceVariant. */
    fun description(text: String, key: Any = text) {
        add("d:$key", PageBlock.TYPE_DESCRIPTION) { SettingsDescription(text) }
    }

    /** A list that is still loading: an M3 Expressive LoadingIndicator, centred. */
    fun loading(key: Any = "loading") {
        add("l:$key", PageBlock.TYPE_ITEM) { SettingsLoading() }
    }

    /**
     * One segmented card group: rows with 2dp gaps, large outer corners on the first and last row.
     * Each row is an item of its own; its place in the group (so its shape) and the space above it
     * are fixed here. A group with no rows (all hidden in this mode) takes nothing.
     */
    fun group(key: Any? = null, rows: GroupScope.() -> Unit) {
        val list = GroupScope(this).apply(rows).rows
        if (list.isEmpty()) return
        val gap = groupGap()
        val prefix = if (key != null) "g:$key/" else "row:"
        val count = list.size
        val keys = list.map { prefix + it.key }
        list.forEachIndexed { index, row ->
            val top = if (index == 0) gap else ListItemDefaults.SegmentedGap
            add(prefix + row.key, row.type) {
                Box(Modifier.fillMaxWidth().padding(top = top)) {
                    row.content(groupRowShapes(index, count, keys))
                }
            }
        }
    }

    /** Anything else, full width (previews, the profile card). */
    fun item(key: Any, content: @Composable () -> Unit) {
        add("i:$key", PageBlock.TYPE_ITEM, content)
    }

    /**
     * A dialog or sheet of this page, shown while [SettingsHost.open] has [key]. Declared every
     * time the page is built, so after a fold the same key finds it again.
     */
    fun dialog(key: String, content: @Composable () -> Unit) {
        dialogs[key] = content
    }
}

@Composable
fun SettingsHeader(title: String, top: Dp = 20.dp, icon: ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = top, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = cs.primary)
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, color = cs.primary)
    }
}

@Composable
fun SettingsDescription(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SettingsLoading() {
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LoadingIndicator()
        Spacer(Modifier.height(0.dp))
    }
}
