@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.fahadali.lumora.ui.common.FloatingBarHider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeader
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.epg.EventClusters
import com.fahadali.lumora.ui.m3e.components.LumoraChannelTile
import com.fahadali.lumora.ui.m3e.components.LumoraListDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraFavouriteMark
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraSubheader
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.LumoraMenuScrimDefaults
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.tileBounds
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.SegmentedListItem
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.m3e.findActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.fahadali.lumora.app
import kotlinx.coroutines.launch

/*
 * Live TV and the IPTV Movie / Series categories in Material 3 Expressive (W1-LIVE). BrowseFragment
 * keeps the page's rules and data (which sections, the events lookup, every screen a row opens) and
 * writes [LiveUi]; [LiveScreen] only draws it and calls back through [LiveHost].
 *
 * The page is CALM: a STILL breathing field behind it (BrowseFragment, as Library's: no drift),
 * running on under the rail unfolded, in the title's scheme ([CategoryPagesTheme]: the same Lumora light on every
 * sibling page of the playlist, Edit categories included); its cards are that field's colour lifted a
 * tone ([LumoraFieldTints]), not the scheme's grey containers. It draws its own title (an OwnHeaderPage: no SESL header over it), level with the
 * shell's avatar chip on the Live tab, under the chip row's back chip on the category sub pages
 * (they draw no back arrow of their own).
 */

/** What the Live TV / categories page shows, as Compose reads it. Main thread. */
@Stable
internal class LiveUi(val kind: String) {
    var view by mutableStateOf<LiveView>(LiveView.Waiting)

    /** The title's line: the playlist in use (what the shell's header used to say). */
    var subtitle by mutableStateOf<String?>(null)

    /** Room under the list for the floating tab bar and the gesture bar (px). */
    var bottomPadPx by mutableIntStateOf(0)

    /** The status bar's height (px): the title sits under it (the page runs edge to edge). */
    var topInsetPx by mutableIntStateOf(0)

    /** Asks for a smooth scroll to the top (the tab tapped again). */
    var scrollTop by mutableIntStateOf(0)

    /** The page is on screen (not a hidden section): only then does anything animate. */
    var shown by mutableStateOf(true)

    /**
     * The user just moved a category (pinned, unpinned, hidden, Undo): the rows' next moves animate.
     * Only then: data that arrives on its own (Events now after the first lookup, a refresh) puts the
     * rows in place at once, never sliding them over the rows that came in above them.
     */
    var animateMoves by mutableStateOf(false)

    /** The category pages are sub pages: the chip row's back chip sits at the top left. */
    val sub: Boolean get() = kind != Kind.LIVE

    /** The floating tab bar's hider (hide / shrink on scroll, the setting); null off screen. Not state. */
    var barHider: FloatingBarHider? = null

    /**
     * Living art on: the fragment's still breathing field is behind the page (and under the rail,
     * unfolded), so the page draws no surface of its own; off: the theme's plain surface.
     */
    var livingArt by mutableStateOf(false)

    /** The palette the page is drawn in ([CategoryPagesTheme]'s), for the field behind it. Not state. */
    var onPalette: ((ArtPalette?) -> Unit)? = null
}

/** The page: nothing yet (loading), one message with its one action, or the sections. */
internal sealed interface LiveView {
    data object Waiting : LiveView

    /** [what]: the action's meaning ([LiveHost.messageAction]). */
    data class Message(val what: Int, val title: String, val body: String?, val action: String?) : LiveView

    data class Sections(val sections: List<LiveSection>) : LiveView

    companion object {
        const val NO_PLAYLIST = 1
        const val NO_CHANNELS = 2
        const val UPDATE_FAILED = 3
    }
}

/** A part of the page under its subheader: a sideways strip of channels, or a group of rows. */
internal sealed interface LiveSection {
    val key: String

    /** Recently watched / Favourites: channel tiles; [favorites]: the strip of favourites (See all, zapping in them). */
    @Immutable
    data class Strip(override val key: String, val title: String, val channels: List<ChannelEntity>, val favorites: Boolean) : LiveSection

    /** Segmented rows under [title] (none: a gap above them instead). */
    @Immutable
    data class Rows(override val key: String, val title: String?, val rows: List<LiveRow>) : LiveSection
}

/** One row of a group. */
internal sealed interface LiveRow {
    val key: String

    /** Favourites (live) / My List (films, series): the list of them. */
    data class Favorites(val label: String, val count: Int) : LiveRow {
        override val key get() = "favorites"
    }

    /** Everything of the kind (hidden categories too). */
    data class All(val label: String, val count: Int) : LiveRow {
        override val key get() = "all"
    }

    /** A provider category: [name] is its full name (what the lists filter by), [display] without the card's prefix. */
    data class Category(val name: String, val display: String, val count: Int, val pinned: Boolean) : LiveRow {
        override val key get() = "cat:$name"
    }

    /** Hide, pin and order the categories; [hidden]: how many are hidden. */
    data class Edit(val label: String, val hidden: Int) : LiveRow {
        override val key get() = "edit"
    }

    /** Events now: the same match / show on several channels; [line]: "63′ in" / "at 20:00", [feeds]: "3 feeds". */
    data class Event(val event: EventClusters.Event, val line: String, val feeds: String) : LiveRow {
        override val key get() = "event:${event.title}@${event.startMs}"
    }
}

/** What the page's composables call: the fragment. */
internal interface LiveHost {
    fun open(row: LiveRow)

    /** A channel tile tapped; [favorites]: it is in the favourites strip (zapping goes through the favourites). */
    fun openChannel(ch: ChannelEntity, favorites: Boolean)
    fun seeAllFavorites()

    /** A channel's long-press actions (ItemActions.channelActions); empty when there are none. */
    suspend fun channelMenu(ch: ChannelEntity): List<Pair<String, () -> Unit>>

    /** A row's long-press actions (a category's Pin / Hide, an event's Watch feeds); empty: no menu. */
    fun rowMenu(row: LiveRow): List<Pair<String, () -> Unit>>

    /** The message's one action ([LiveView.Message.what]). */
    fun messageAction(what: Int)
}

/**
 * Live TV / Movies / Series (IPTV categories): the title and the playlist's name, then Events now,
 * Recently watched and Favourites as strips of channel tiles (the kit's LumoraChannelTile with its
 * glow), the Favourites / All card, the pinned categories, one segmented group per provider prefix
 * (UK, US, AR…) and Edit categories. A long-press opens the kit's still menu at the item.
 */
@Composable
internal fun LiveScreen(ui: LiveUi, host: LiveHost) {
    // Lumora light, the same on every sibling page of the playlist (Live TV, Movies, Series, Edit
    // categories, the empty / error states): the palette on show, else the one these pages showed last.
    CategoryPagesTheme(record = ui.shown, shown = ui.shown, onPalette = ui.onPalette) { LiveContent(ui, host) }
}

/**
 * The categories pages' Lumora light: the activity's LumenHost palette when a title (or Live TV's
 * channel) is on show, remembered for the sibling pages; none on show (a Movies tab with no title
 * seen yet, Edit categories' own activity, a page with no channels): the palette these pages showed
 * last, so moving between the tabs of one playlist never drops to the neutral graphite and back.
 * Nothing shown yet in this process (a fold-less restart, a page opened straight after process
 * death): the last one's key, kept in prefs, read back from PaletteStore (memory / disk, never a
 * decode); else, given [playlistId], Live TV's own colour: the playlist's channel watched last,
 * from its logo already in Coil's cache (as Live TV's tab, never the network). Read once per page.
 * Living art off: the system palette, as everywhere ([LumoraTitleTheme]).
 */
@Composable
internal fun CategoryPagesTheme(
    record: Boolean,
    shown: Boolean = true,
    playlistId: Long? = null,
    /** Told the palette the page is drawn in whenever it changes (a field behind the page follows it). */
    onPalette: ((ArtPalette?) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val lumen = remember(context) { (context.findActivity() as? FragmentActivity)?.let { LumenHost.of(it) } }
    val palette = lumen?.palette?.collectAsStateWithLifecycle()?.value
    val own = palette?.takeIf { it.source != ArtPalette.Source.SYSTEM }
    if (own != null && record) SideEffect { CategoryPagesArt.record(context, own) }
    // Nothing in memory: the saved key, then the playlist's last channel (once, off the main thread
    // for the disk read; PaletteStore.of awaits its own preload).
    var restored by remember { mutableStateOf<ArtPalette?>(null) }
    val needsRestore = own == null && CategoryPagesArt.last == null
    LaunchedEffect(needsRestore, playlistId) {
        if (!needsRestore || restored != null) return@LaunchedEffect
        restored = CategoryPagesArt.restore(context, playlistId)
    }
    // The activity's chrome (status-bar band, tab bar, avatar, breathing field) follows LumenHost,
    // not this theme: while shown, the page puts the palette it draws in into LumenHost at the
    // restore priority (-1: any real owner, a title or Live TV's channel, still wins), so the Guide,
    // a channel list or Edit categories never sit in grey chrome next to a tinted Live tab (round 2).
    // Hidden or gone, it takes it out again (a hidden page clears its owner). No per-frame work.
    val keep = own ?: CategoryPagesArt.last ?: restored
    val owner = remember { Any() }
    LaunchedEffect(lumen, shown, keep) {
        val host = lumen ?: return@LaunchedEffect
        if (shown && keep != null) host.show(keep, owner, animate = true, priority = PAGES_LIGHT_PRIORITY)
        else host.clear(owner)
    }
    DisposableEffect(lumen) { onDispose { lumen?.clear(owner) } }
    val tell by rememberUpdatedState(onPalette)
    LaunchedEffect(keep) { tell?.invoke(keep) }
    // The palette is also handed to the content (the field-tinted cards: [LocalCategoryPagesPalette]),
    // in the same frame as the scheme, so the cards never wait a frame for onPalette.
    LumoraTitleTheme(keep) { CompositionLocalProvider(LocalCategoryPagesPalette provides keep, content = content) }
}

/**
 * The palette a [CategoryPagesTheme] page is drawn in (the one its still breathing field shows, via
 * onPalette); null: none known (the field is then [ArtPalette.system]'s). Read by the page's cards
 * ([LumoraFieldTints]): the field's own colour, not the scheme's neutral containers.
 */
internal val LocalCategoryPagesPalette = compositionLocalOf<ArtPalette?> { null }

/** Below every real LumenHost owner (as a restore): the categories pages' remembered palette. */
private const val PAGES_LIGHT_PRIORITY = -1

/** The palette the categories pages showed last (this process; main thread), its key kept in prefs. */
private object CategoryPagesArt {
    private const val PREFS = "lumora_category_pages"
    private const val KEY = "last_palette_key"

    var last: ArtPalette? = null
        private set

    fun record(context: android.content.Context, p: ArtPalette) {
        if (last === p) return
        val changed = last?.key != p.key
        last = p
        if (changed && p.key.isNotEmpty()) {
            context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(KEY, p.key).apply()
        }
    }

    /** The last palette from an earlier process, else the playlist's last channel's; null: none known. */
    suspend fun restore(context: android.content.Context, playlistId: Long?): ArtPalette? {
        val app = context.applicationContext
        return try {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY, null)
            }
            saved?.let { PaletteStore.of(app, it, null, null) }
                ?: playlistId?.takeIf { it > 0 }?.let { id ->
                    val ch = app.app.repository.observeRecentChannels(id)
                        .first().firstOrNull { !it.logo.isNullOrBlank() }
                    ch?.let { PaletteStore.of(app, PaletteStore.keyFor(it.url), null, it.logo) }
                }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }?.takeIf { it.source != ArtPalette.Source.SYSTEM }
    }
}

@Composable
private fun LiveContent(ui: LiveUi, host: LiveHost) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val top = with(density) { ui.topInsetPx.toDp() }
    val bottom = with(density) { ui.bottomPadPx.toDp() }
    val list = rememberLazyListState()
    // Lumora light on the cards: with Living art the field behind the page is its colour, so the rows,
    // Edit categories and the event pills take the field's own page roles (the palette it shows, else
    // the system one it falls back to), never the scheme's grey surfaceContainerHigh (round 1 critics:
    // grey slabs on a blood-red field). Off: the scheme's containers on its plain surface.
    val context = LocalContext.current
    val pagePalette = LocalCategoryPagesPalette.current
    val nightMode = com.fahadali.lumora.ui.m3e.isNight()
    val tints = remember(ui.livingArt, pagePalette, context, nightMode) {
        if (!ui.livingArt) null else LumoraFieldTints.of((pagePalette ?: ArtPalette.system(context)).page(nightMode))
    }
    val longPress = rememberTileLongPress()
    var menu by remember { mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null) }
    LaunchedEffect(ui.scrollTop) { if (ui.scrollTop > 0) list.animateScrollToItem(0) }
    // A user's move animates for one spring's length after the rows it changed arrive.
    val view = ui.view
    LaunchedEffect(ui.animateMoves, view) {
        if (ui.animateMoves) {
            delay(MOVE_WINDOW_MS)
            ui.animateMoves = false
        }
    }
    val moves = ui.animateMoves
    // A page that goes into the background takes its menu with it.
    LaunchedEffect(ui.shown) { if (!ui.shown) longPress.dismiss() }
    val openMenu: (String, List<Pair<String, () -> Unit>>, Rect?, Dp, Rect?) -> Unit = { key, items, at, corner, hole ->
        if (items.isNotEmpty()) {
            menu = key to items
            longPress.open(key, at, corner, hole)
        }
    }
    val kindName = stringResource(
        when (ui.kind) {
            Kind.MOVIE -> R.string.tab_movies
            Kind.SERIES -> R.string.tab_series
            else -> R.string.tab_live
        }
    )
    // The Movie / Series categories are a sub page of their tab (the strip's back button, the tab
    // lit in the bar): they say so, "All categories" (the action that opened them) over
    // "Movies · <playlist>", not the tab's own name again, which read as a second top-level Movies.
    val title = if (ui.sub) stringResource(R.string.all_categories) else kindName
    val subtitle = if (ui.sub) listOfNotNull(kindName, ui.subtitle?.takeIf { it.isNotBlank() }).joinToString(" · ") else ui.subtitle
    val messageScroll = rememberScrollState()
    // The floating tab bar hides (or shrinks to icons) while the page scrolls, as on the View lists.
    val barHider = rememberLiveBarHider(ui) {
        if (ui.view is LiveView.Message) !messageScroll.canScrollBackward else !list.canScrollBackward
    }
    // The shell's top protection (MainActivity.onOwnTitle): its resting fade ends above this title
    // (round 1 critics: it veiled "Live TV" in a muddy gradient), and its band comes in behind the
    // strip as the page scrolls under it.
    ReportOwnTitle(ui.shown, top + if (ui.sub) SUB_TITLE_TOP else TAB_TITLE_TOP) {
        when (ui.view) {
            is LiveView.Sections -> if (list.firstVisibleItemIndex > 0) Int.MAX_VALUE else list.firstVisibleItemScrollOffset
            is LiveView.Message -> messageScroll.value
            LiveView.Waiting -> 0
        }
    }
    // Living art: the still field behind the page is its colour (the title's light, as Library);
    // off, the theme's surface. The page's long-press menu wears the same field tints as its rows
    // (LocalLumoraFieldTints: round 3 critics, a khaki-brown menu over the maroon page).
    CompositionLocalProvider(LocalLumoraFieldTints provides tints) {
    BoxWithConstraints(Modifier.fillMaxSize().then(if (ui.livingArt) Modifier else Modifier.background(cs.surface))) {
        // Unfolded, the list stops growing at MAX_WIDTH, centred (as the settings pages).
        val side = ((maxWidth - MAX_WIDTH) / 2).coerceAtLeast(0.dp)
        // Expanded width (the unfolded screen): the groups' rows go two to a line, each column its own
        // segmented group, instead of one row stretched over the whole width (the name at the far
        // left, the count at the far right). The page then runs to the chip row's edge.
        val columns = if (maxWidth - side * 2 >= TWO_COLUMNS_FROM) 2 else 1
        val pageHeight = maxHeight
        when (val v = view) {
            LiveView.Waiting -> Column(Modifier.fillMaxSize().padding(horizontal = side)) {
                TitleBlock(title, subtitle, top, ui.sub)
                Box(Modifier.fillMaxWidth().weight(1f).padding(bottom = bottom), contentAlignment = Alignment.Center) {
                    // Composed only on screen: a hidden section asks for no frames.
                    if (ui.shown) LumoraLoading()
                }
            }
            is LiveView.Message -> Column(
                Modifier
                    .fillMaxSize()
                    .nestedScroll(barHider)
                    .verticalScroll(messageScroll)
                    .padding(start = side, end = side, bottom = bottom),
            ) {
                TitleBlock(title, subtitle, top, ui.sub)
                Box(Modifier.fillMaxWidth().heightIn(min = pageHeight * 0.66f), contentAlignment = Alignment.Center) {
                    LumoraEmptyState(
                        icon = when (v.what) {
                            LiveView.NO_PLAYLIST -> Icons.AutoMirrored.Rounded.PlaylistPlay
                            LiveView.UPDATE_FAILED -> LumoraIcons.error
                            else -> kindIcon(ui.kind)
                        },
                        title = v.title,
                        body = v.body?.takeIf { it.isNotBlank() },
                        action = v.action?.let { it to { host.messageAction(v.what) } },
                    )
                }
            }
            is LiveView.Sections -> LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().nestedScroll(barHider),
                contentPadding = PaddingValues(start = side, end = side, bottom = bottom + 12.dp),
            ) {
                item(key = "title", contentType = "title") { TitleBlock(title, subtitle, top, ui.sub) }
                v.sections.forEachIndexed { n, s ->
                    val headTop = if (n == 0) FIRST_GAP else SECTION_GAP
                    when (s) {
                        is LiveSection.Strip -> {
                            item(key = "h:${s.key}", contentType = "header") {
                                LiveRowHeader(
                                    s.title,
                                    modifier = Modifier.animateRow(this, moves),
                                    top = headTop,
                                    onSeeAll = if (s.favorites) host::seeAllFavorites else null,
                                )
                            }
                            item(key = s.key, contentType = "strip") {
                                ChannelStrip(s, host, openMenu, longPress::isOpen, Modifier.animateRow(this, moves))
                            }
                        }
                        is LiveSection.Rows -> {
                            if (s.title != null) {
                                item(key = "h:${s.key}", contentType = "header") {
                                    // Events now is a row of the page, as Home's rows: the row header. The
                                    // category groups (Pinned, UK, EN…) label list groups: subheaders.
                                    if (s.key == "events") {
                                        LiveRowHeader(s.title, modifier = Modifier.animateRow(this, moves), top = headTop)
                                    } else {
                                        LumoraSubheader(s.title, modifier = Modifier.animateRow(this, moves), top = headTop)
                                    }
                                }
                            } else {
                                item(key = "gap:${s.key}", contentType = "gap") {
                                    Spacer(Modifier.animateRow(this, moves).height(if (n == 0) FIRST_GAP else UNTITLED_GAP))
                                }
                            }
                            if (s.rows.all { it is LiveRow.Edit }) {
                                // Edit categories is an action of the page, not one more category: a tonal
                                // button under the groups, never a row of their look.
                                items(s.rows, key = { r -> "${s.key}/${r.key}" }, contentType = { "action" }) { r ->
                                    EditAction(r as LiveRow.Edit, tints, onClick = { host.open(r) }, modifier = Modifier.animateRow(this, moves))
                                }
                            } else if (columns == 1) {
                                itemsIndexed(s.rows, key = { _, r -> "${s.key}/${r.key}" }, contentType = { _, r -> r::class.simpleName }) { i, r ->
                                    val rowKey = "${s.key}/${r.key}"
                                    val shapes = ListItemDefaults.segmentedShapes(index = i, count = s.rows.size)
                                    RowItem(r, shapes, i > 0, ui.kind, host, openMenu, rowKey, longPress.isOpen(rowKey), tints, Modifier.animateRow(this, moves).padding(horizontal = PAGE_INSET))
                                }
                            } else {
                                // Two columns, in reading order: row 1 | row 2, row 3 | row 4... Each
                                // cell is its own card, fully rounded, GRID_GAP apart both ways: the
                                // segmented list's joined corners read as split bars across a grid
                                // (round 2), and an odd line's last cell matched no other row.
                                val lines = s.rows.chunked(2)
                                itemsIndexed(lines, key = { _, pair -> "${s.key}/${pair.first().key}" }, contentType = { _, pair -> "pair:" + pair.first()::class.simpleName }) { line, pair ->
                                    val cell = ListItemDefaults.segmentedShapes(index = 0, count = 1)
                                    Row(
                                        Modifier
                                            .animateRow(this, moves)
                                            .fillMaxWidth()
                                            .padding(horizontal = PAGE_INSET)
                                            .padding(top = if (line > 0) GRID_GAP else 0.dp)
                                            .height(IntrinsicSize.Min),
                                        horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
                                    ) {
                                        // Both cells of a line as tall as the taller (a two-line name): the grid stays square.
                                        for (col in 0..1) {
                                            val r = pair.getOrNull(col)
                                            if (r == null) {
                                                Spacer(Modifier.weight(1f))
                                                continue
                                            }
                                            val key = "${s.key}/${r.key}"
                                            RowItem(r, cell, false, ui.kind, host, openMenu, key, longPress.isOpen(key), tints, Modifier.weight(1f).fillMaxHeight())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Over the list, never inside it: what scrolls under the menu never moves it. The kit's
        // long-press menu as every page has it: the app's one symbol set (ItemActions.iconLookup, the
        // StillMenu default), no header (the pressed row or plate stays lit in the dim: that says
        // which one the menu is for).
        StillMenu(longPress, items = { key -> menu?.takeIf { it.first == key }?.second.orEmpty() })
    }
    }
}

/**
 * A row's header: the kit's ONE tab section header ([LumoraRowHeader], Home's, Library's and
 * Search's too, docs/DESIGN_ONE_SYSTEM.md 3) on the page inset; [top] above it. With [onSeeAll] the
 * whole header is the target (read out "<title>, see all") and ends in the kit's white chevron. A
 * row with nowhere to go (Recently watched, Events now) has no affordance, as on Home.
 */
@Composable
private fun LiveRowHeader(text: String, modifier: Modifier = Modifier, top: Dp, onSeeAll: (() -> Unit)? = null) {
    LumoraRowHeader(
        text,
        modifier = modifier.padding(top = top, bottom = 4.dp),
        inset = PAGE_INSET,
        onSeeAll = onSeeAll,
    )
}

/**
 * After the user's own move ([animate]: a category pinned, unpinned, hidden or back): rows slide on
 * the motion scheme's spatial spring, rows that come and go fade on its effects specs. Otherwise
 * nothing animates: what arrives by itself (Events now, a refresh) is simply in place.
 */
@Composable
private fun Modifier.animateRow(scope: LazyItemScope, animate: Boolean): Modifier {
    val motion = MaterialTheme.motionScheme
    return with(scope) {
        if (!animate) this@animateRow.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
        else this@animateRow.animateItem(
            fadeInSpec = motion.defaultEffectsSpec(),
            placementSpec = motion.defaultSpatialSpec(),
            fadeOutSpec = motion.fastEffectsSpec(),
        )
    }
}

/**
 * "Live TV" / "Movies" / "Series" in the display type, and the playlist's name. The Live tab's sits
 * level with the shell's avatar chip (room left for it at the end, as Library's); a category page's
 * sits under the chip row, whose back chip is the page's back.
 */
@Composable
private fun TitleBlock(title: String, subtitle: String?, topInset: Dp, sub: Boolean) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                start = PAGE_INSET,
                end = if (sub) PAGE_INSET else PAGE_INSET + CHIP_ROOM,
                top = topInset + if (sub) SUB_TITLE_TOP else TAB_TITLE_TOP,
                bottom = 4.dp,
            ),
    ) {
        Text(
            title,
            // The kit's large top bar title (LumoraTopAppBar): one type for a page's name everywhere.
            style = MaterialTheme.typography.displaySmall,
            // SemiBold as Library and the guide: a page's name keeps one weight from tab to tab.
            fontWeight = FontWeight.SemiBold,
            // The row headers' ink (DESIGN_ONE_SYSTEM 3; round 1 critics: a tinted title next to the
            // pure white "Events now" read as a third ink): white, or on a light page the page's ink
            // (2026-12-22: "Live TV" and "All categories" were white on cream).
            color = if (com.fahadali.lumora.ui.m3e.isNight()) Color.White else cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
 * Tells the shell where this page's title sits at rest ([titleTop] from the window's top: the page
 * runs edge to edge) and how far the page has scrolled ([scrolledPx]): MainActivity.onOwnTitle ends
 * its resting fade above the title and brings the band in as the title goes under the strip. Read
 * in a snapshotFlow (no recomposition), only a change is sent, and only while the page is [shown].
 */
@Composable
private fun ReportOwnTitle(shown: Boolean, titleTop: Dp, scrolledPx: () -> Int) {
    val view = LocalView.current
    val topPx = with(LocalDensity.current) { titleTop.roundToPx() }
    val scrolled by rememberUpdatedState(scrolledPx)
    LaunchedEffect(view, shown, topPx) {
        if (!shown) return@LaunchedEffect
        val page = try {
            androidx.fragment.app.FragmentManager.findFragment<androidx.fragment.app.Fragment>(view)
        } catch (_: IllegalStateException) {
            null
        } ?: return@LaunchedEffect
        val shell = page.activity as? com.fahadali.lumora.ui.main.MainActivity ?: return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { scrolled() }
            .collect { shell.onOwnTitle(page, topPx, it) }
    }
}

/** A sideways strip of channel tiles (logo plate + name): a tap plays, a long-press is the channel's menu. */
@Composable
private fun ChannelStrip(
    s: LiveSection.Strip,
    host: LiveHost,
    openMenu: (String, List<Pair<String, () -> Unit>>, Rect?, Dp, Rect?) -> Unit,
    isOpen: (String) -> Boolean,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        // Room above and below for the plates' halo (the list clips to its bounds).
        contentPadding = PaddingValues(horizontal = STRIP_INSET, vertical = STRIP_GLOW_ROOM),
        horizontalArrangement = Arrangement.spacedBy(STRIP_GAP),
    ) {
        items(s.channels, key = { it.url }, contentType = { "channel" }) { ch ->
            val bounds = rememberTileBounds()
            val glowKey = remember(ch.url) { PaletteStore.keyFor(ch.url) }
            Box {
                // The plate's own spot: the menu's anchor and the lit hole in the menu's dim (round 4:
                // the whole tile, name and padding, stayed lit as a square box behind the plate). The
                // plate lights only as state (pressed, its menu open): never at rest (round 5).
                Box(
                    Modifier
                        .padding(top = STRIP_PLATE_TOP)
                        .size(STRIP_PLATE)
                        .tileBounds(bounds),
                )
                LumoraChannelTile(
                    name = ch.name,
                    logo = ch.logo,
                    onClick = { host.openChannel(ch, s.favorites) },
                    onLongClick = {
                        // Where the tile is now, read at the press: the strip may scroll before the menu is built.
                        val at = bounds.bounds()
                        // The plate's own 20dp corners for the dim's hole: no lit corners outside the plate.
                        scope.launch { openMenu("${s.key}:${ch.url}", host.channelMenu(ch), at, STRIP_PLATE_RADIUS, null) }
                    },
                    glowKey = glowKey,
                    // Lit at rest as every channel plate; full while its menu is open.
                    rest = LumoraGlowDefaults.CHANNEL_REST,
                    // The tile its open menu acts on lights, as the rows lift a tone.
                    selected = isOpen("${s.key}:${ch.url}"),
                    modifier = Modifier.width(STRIP_TILE),
                )
            }
        }
    }
}

/**
 * Edit categories: an action of the page, set apart from the data (an M3E tonal button with its
 * glyph, under the groups), not one more row of the categories' look; how many are hidden beside it.
 * On the field ([tints]) the button is the field's colour a tone over the cards, not the scheme's
 * brown secondaryContainer beside red cards (round 1 critics: two palettes on one page).
 */
@Composable
private fun EditAction(r: LiveRow.Edit, tints: LumoraFieldTints?, onClick: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = PAGE_INSET, end = PAGE_INSET, top = EDIT_TOP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            colors = if (tints != null) {
                ButtonDefaults.filledTonalButtonColors(containerColor = tints.action, contentColor = cs.onSurface)
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(r.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (r.hidden > 0) {
            Text(
                stringResource(R.string.categories_hidden_n, r.hidden),
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp).weight(1f, fill = false),
            )
        }
    }
}

/** Above Edit categories: a little more than between groups, so it reads as the page's action. */
private val EDIT_TOP = 8.dp

/** One row of a group: an icon where the row is an action of the page, the count (or what it says) at the end. */
@Composable
private fun RowItem(
    r: LiveRow,
    shapes: ListItemShapes,
    gapAbove: Boolean,
    kind: String,
    host: LiveHost,
    openMenu: (String, List<Pair<String, () -> Unit>>, Rect?, Dp, Rect?) -> Unit,
    menuKey: String,
    menuOpen: Boolean,
    /** The field-tinted cards (Living art on), else null: the scheme's containers. */
    tints: LumoraFieldTints?,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val bounds = rememberTileBounds()
    val icon: ImageVector? = when (r) {
        is LiveRow.Favorites -> if (kind == Kind.LIVE) LumoraIcons.favouriteFilled else LumoraIcons.inMyList
        is LiveRow.All -> kindIcon(kind)
        is LiveRow.Edit -> LumoraIcons.reorder
        is LiveRow.Event -> LumoraIcons.live
        is LiveRow.Category -> null
    }
    val headline = when (r) {
        is LiveRow.Favorites -> r.label
        is LiveRow.All -> r.label
        is LiveRow.Category -> r.display
        is LiveRow.Edit -> r.label
        is LiveRow.Event -> r.event.title
    }
    val end: String? = when (r) {
        is LiveRow.Favorites -> r.count.toString()
        is LiveRow.All -> r.count.toString()
        is LiveRow.Category -> r.count.toString()
        is LiveRow.Edit -> if (r.hidden > 0) stringResource(R.string.categories_hidden_n, r.hidden) else null
        is LiveRow.Event -> r.feeds
    }
    val long: (() -> Unit)? = when (r) {
        is LiveRow.Category, is LiveRow.Event -> {
            {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                // The menu opens under the row's END (its count), not under its start: the pressed
                // row's name and the next group's subheader stay readable (the menu hid them).
                // The dim's lit hole is the WHOLE row (name and count), as the row lifts a tone:
                // only the anchor is the end (a hole at the end alone sat on half the row, round 2).
                val room = with(density) { MENU_ROOM.toPx() }
                val row = bounds.bounds()
                val at = row?.let { b -> Rect((b.right - room).coerceAtLeast(b.left), b.top, b.right, b.bottom) }
                openMenu(menuKey, host.rowMenu(r), at, LumoraMenuScrimDefaults.HoleCorner, row)
            }
        }
        else -> null
    }
    // The row its open menu acts on is lifted a tone, so it is plain which one that is. On the field
    // the cards are the field's colour (LumoraFieldTints), the lifted one a tone over them.
    val colors = when {
        tints != null -> LumoraListDefaults.colors(if (menuOpen) tints.raised else tints.card)
        menuOpen -> LumoraListDefaults.colors(cs.surfaceContainerHighest)
        else -> LumoraListDefaults.colors()
    }
    if (r is LiveRow.Event) {
        EventRow(r, shapes, gapAbove, colors, tints, onClick = { host.open(r) }, onLongClick = long, modifier = modifier.tileBounds(bounds))
        return
    }
    Segment(
        shapes = shapes,
        gapAbove = gapAbove,
        modifier = modifier.tileBounds(bounds),
        onClick = { host.open(r) },
        onLongClick = long,
        colors = colors,
        // The favourites' heart is a state mark: in the title's accent (LumoraFavouriteMark), never
        // a grey that reads as disabled (round 1 critics).
        leading = icon?.let {
            {
                if (it == LumoraIcons.favouriteFilled) LumoraFavouriteMark() else Icon(it, contentDescription = null, tint = cs.onSurfaceVariant)
            }
        },
        trailing = end?.let { { Text(it, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, maxLines = 1) } },
    ) {
        Text(headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * An event on now (Events now, the top of Live TV): the logo of its first feed on its plate, lit
 * only as state in the channel's own colour (Lumora light: read from the logo already in Coil's cache, never
 * fetched), the title, "25′ in" in the page's accent (state: it is on) or "at 20:00", and how many
 * feeds as a tonal pill (on the field, [tints]: the field's colour a tone over the card, not the
 * scheme's brown secondaryContainer). A tap plays the feeds, a long press opens the row's menu.
 */
@Composable
private fun EventRow(
    r: LiveRow.Event,
    shapes: ListItemShapes,
    gapAbove: Boolean,
    colors: androidx.compose.material3.ListItemColors,
    tints: LumoraFieldTints?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val feed = r.event.feeds.firstOrNull { !it.logo.isNullOrBlank() } ?: r.event.feeds.firstOrNull()
    val on = r.event.startMs <= System.currentTimeMillis()
    Segment(
        shapes = shapes,
        gapAbove = gapAbove,
        modifier = modifier,
        onClick = onClick,
        onLongClick = onLongClick,
        colors = colors,
        leading = {
            if (feed != null) {
                val glowKey = remember(feed.url) { PaletteStore.keyFor(feed.url) }
                LumoraLogoPlate(
                    feed.logo, feed.name, EVENT_PLATE,
                    modifier = Modifier.lumoraGlow(
                        LumoraTileDefaults.PlateShape,
                        key = glowKey,
                        poster = feed.logo?.takeIf { it.isNotBlank() },
                        // Lit at rest like every channel plate (Home's channel cards, Library's, the
                        // Channels list): the same share on every row, in each channel's own colour,
                        // so the Live rows are the same kit as the posters (critics: flat grey boxes).
                        rest = LumoraGlowDefaults.CHANNEL_REST,
                        halo = LumoraGlowDefaults.HaloSmall,
                        rim = false,
                    ),
                )
            } else {
                Icon(LumoraIcons.live, contentDescription = null, tint = cs.onSurfaceVariant)
            }
        },
        trailing = {
            Text(
                r.feeds,
                style = MaterialTheme.typography.labelLarge,
                color = if (tints != null) cs.onSurface else cs.onSecondaryContainer,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(tints?.action ?: cs.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        },
    ) {
        Column {
            // One line, ellipsised: a wrapped title made its card (and its grid neighbour) taller and
            // the row three lines, which top-aligns the plate and the feeds pill (round 1 critics).
            // Every event row is the same two-line height, its plate and pill centred.
            Text(r.event.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                r.line,
                style = MaterialTheme.typography.bodyMedium,
                color = if (on) cs.primary else cs.onSurfaceVariant,
                fontWeight = if (on) FontWeight.Medium else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * One segmented row of the page: the kit's row ([LumoraSegmentedItem]: its colours, the 2dp gap above
 * it when [gapAbove]) with the [shapes] given (a two-column group's cells are each a whole card).
 */
@Composable
private fun Segment(
    shapes: ListItemShapes,
    gapAbove: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    colors: androidx.compose.material3.ListItemColors = LumoraListDefaults.colors(),
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier.then(if (gapAbove) Modifier.padding(top = ListItemDefaults.SegmentedGap) else Modifier),
        leadingContent = leading,
        trailingContent = trailing,
        onLongClick = onLongClick,
        colors = colors,
        content = content,
    )
}

/** Between the cards of a two-column group, both ways (M3E card grid spacing). */
private val GRID_GAP = 8.dp

/** An event's logo plate (the channel lists' size). */
private val EVENT_PLATE = DpSize(56.dp, 40.dp)

/** An event's plate: this share of the small halo at rest (it is on now). */

private fun kindIcon(kind: String): ImageVector = when (kind) {
    Kind.MOVIE -> LumoraIcons.movie
    Kind.SERIES -> LumoraIcons.series
    else -> LumoraIcons.live
}

/** How long rows keep animating after the user's move (its rows arrive within a frame or two). */
private const val MOVE_WINDOW_MS = 1_200L

/** The page's side inset: subheaders, rows and the title line up on it. */
private val PAGE_INSET = 16.dp

/** Room at the title's end for the shell's avatar chip (Live tab), as Library leaves it. */
private val CHIP_ROOM = 64.dp

/** The Live tab's title: level with the chip row (its 52dp row starts 6dp under the status bar). */
private val TAB_TITLE_TOP = 14.dp

/** A category page's title: under the chip row (status bar + 6 + 52dp) and its back chip. */
private val SUB_TITLE_TOP = 64.dp

/** Unfolded, the page stops growing here, centred (its groups go two to a line from [TWO_COLUMNS_FROM]). */
private val MAX_WIDTH = 1200.dp

/** From this content width the groups' rows go two to a line (M3's expanded width, less a little). */
private val TWO_COLUMNS_FROM = 720.dp

private val FIRST_GAP = 8.dp
private val SECTION_GAP = 20.dp

/** Between two groups when the second has no subheader (the Favourites / All card, Edit). */
private val UNTITLED_GAP = 16.dp

/** A strip's tile: the 72dp plate with room for its name (it was 76dp under a 72dp plate). */
private val STRIP_TILE = 80.dp
private val STRIP_GAP = 4.dp
/** The plates start where the page's titles and rows do (at 12dp they hung 4dp out). */
private val STRIP_INSET = 16.dp

/** The strip tile's plate (LumoraChannelTile's STRIP style: 72dp, 20dp corners, 4dp under the tile's top). */
private val STRIP_PLATE = 72.dp
private val STRIP_PLATE_RADIUS = 20.dp
private val STRIP_PLATE_TOP = 4.dp

/** Above and below a strip: room for the small halo outside the tile's own 4dp. */
private val STRIP_GLOW_ROOM = 4.dp

/**
 * The floating tab bar tucks away (or shrinks, the setting) while the list scrolls down, comes
 * straight back up, at the top, and shortly after the scroll stops: FloatingBarHider.attach's rules,
 * as a nested scroll (a LazyColumn has no RecyclerView to attach to).
 */
@Composable
private fun rememberLiveBarHider(ui: LiveUi, atTop: () -> Boolean): NestedScrollConnection {
    val view = LocalView.current
    val slop = with(LocalDensity.current) { BAR_SLOP.toPx() }
    val top by rememberUpdatedState(atTop)
    return remember(ui, view, slop) {
        object : NestedScrollConnection {
            private var travelled = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val hider = ui.barHider ?: return Offset.Zero
                val dy = -consumed.y
                if (!ui.shown || dy == 0f) return Offset.Zero
                if (top()) {
                    travelled = 0f
                    hider.show()
                    return Offset.Zero
                }
                if ((dy > 0) != (travelled > 0)) travelled = 0f
                travelled += dy
                if (travelled > slop) hider.hide() else if (travelled < -slop) {
                    travelled = 0f
                    hider.show()
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val hider = ui.barHider ?: return Velocity.Zero
                if (hider.hidden) {
                    delay(BAR_SHOW_AGAIN_MS)
                    if (view.isAttachedToWindow) ui.barHider?.show()
                }
                return Velocity.Zero
            }
        }
    }
}

private val BAR_SLOP = 18.dp
private const val BAR_SHOW_AGAIN_MS = 300L

/** A row's long-press menu sits under the last [MENU_ROOM] of the row (the M3 menu's width and a little). */
private val MENU_ROOM = 168.dp
