@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.home

import com.fahadali.lumora.ui.common.tapHeard
import com.fahadali.lumora.ui.m3e.components.RowEdge
import com.fahadali.lumora.ui.m3e.components.LocalRowEdge
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.lumen.moments.Moments
import com.fahadali.lumora.ui.m3e.components.ServiceMark
import com.fahadali.lumora.ui.m3e.rowHeader
import com.fahadali.lumora.ui.m3e.wordmark
import com.fahadali.lumora.ui.m3e.components.HeroShowcase
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import com.fahadali.lumora.ui.m3e.LocalPlaceholderPulse
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.rememberListScrolling
import com.fahadali.lumora.ui.m3e.rememberPagePulse
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraInlineError
import com.fahadali.lumora.ui.m3e.components.LumoraLiveTile
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraRowHeader
import com.fahadali.lumora.ui.m3e.components.LumoraPlaceholder
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraRankedTile
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraWideTile
import com.fahadali.lumora.ui.m3e.components.MoodChipsState
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.StillMenuItem
import com.fahadali.lumora.ui.m3e.components.TileLongPress
import com.fahadali.lumora.ui.m3e.components.TonightCardState
import com.fahadali.lumora.ui.m3e.components.FollowBottomRoom
import com.fahadali.lumora.ui.m3e.components.rememberShellBarPadding
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.shellBarScroll
import com.fahadali.lumora.ui.m3e.components.tileBounds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/** The subscription notice under the hero (P47): what it says. */
internal data class ExpiryUi(val expired: Boolean, val title: String, val body: String)

/** The page with nothing on it (no playlist, the update failed, no catalog addons, live TV only). */
internal data class EmptyUi(val icon: ImageVector, val title: String, val body: String?, val action: String)

/** A poster tile's words and state, as the page works them out (no logic in the composable). */
internal data class PosterLook(
    val name: String,
    val poster: String?,
    val backdrop: String?,
    val glowKey: String,
    val rating: String?,
    val line: String?,
    val ticked: Boolean,
    val newEpisode: Boolean,
    val pill: String?,
    val description: String?,
)

/** A Continue-watching card's words and pictures. */
internal data class ResumeLook(
    val name: String,
    val wide: List<String>,
    val poster: String?,
    val logo: String?,
    val glowKey: String,
    val chip: String?,
    val chipAccent: Boolean,
    val line: String?,
    val progress: Float?,
    val description: String?,
    val details: String?,
)

/** A live channel tile's words: what's on now (P10). */
internal data class LiveLook(
    val name: String,
    val logo: String?,
    val glowKey: String,
    val live: Boolean,
    val programme: String?,
    val progress: Float?,
    val description: String?,
)

/**
 * What Home's page shows, written by [HomeFragment] (main thread) and read by [HomeScreen]. Snapshot
 * state: a change recomposes only what reads it.
 */
@Stable
internal class HomeUi(
    val hero: HeroShowcaseHost,
    val model: HomeRowsModel,
    /** The page's width (dp): the tiles' sizes and the page inset come from it. */
    val pageDp: Int,
) {
    var rows by mutableStateOf<List<HomeRow>>(emptyList())
    /** The hero has something to show (else the rows start under the top strip). */
    var heroShown by mutableStateOf(false)
    /** Home's moods and Tonight under the hero (Home only). */
    var strip by mutableStateOf(false)
    var tonightShown by mutableStateOf(false)
    val mood = MoodChipsState()
    val tonight = TonightCardState()
    var notice by mutableStateOf<ExpiryUi?>(null)
    /** "Streaming services" on Home until one is picked or the card is closed ([StreamingServices.invites]). */
    var services by mutableStateOf(false)
    var empty by mutableStateOf<EmptyUi?>(null)
    /**
     * What the page says when its rows came in and every one of them turned out empty (catalogs that
     * answered nothing): the playlist's empty state, shown under whatever is left (round 1 critics:
     * Movies drew a blank page). Written by the fragment with [empty]'s reasons.
     */
    var fallback by mutableStateOf<EmptyUi?>(null)
    /** The playlist's rows have come in at least once (before that, the page's LoadingIndicator). */
    var loaded by mutableStateOf(false)
    /** A pull's refresh is running (the contained LoadingIndicator stays up). */
    var refreshing by mutableStateOf(false)
    /** Bumped when failed rows are asked again (Try again, a pull): their loads start again. */
    var retries by mutableIntStateOf(0)
    /** Titles and ratings under posters (Settings › Appearance; off by default: clean rows). */
    var posterTitles by mutableStateOf(false)
    /** Bumped when Continue watching's words change (new episodes, a film's year, Hide spoilers). */
    var labels by mutableIntStateOf(0)
    /** Bumped when watched ticks change (any profile's). */
    var ticks by mutableIntStateOf(0)
    /** Bumped when what's on now changes (the minute tick, the guide's answers). */
    var now by mutableIntStateOf(0)
    /** The playlist has a guide: live tiles keep a line for the programme (one height). */
    var guideOn by mutableStateOf(false)
    /** Bumped when the status pills change (Top 10 ranks, new episodes of shows). */
    var status by mutableIntStateOf(0)
    var topInsetPx by mutableIntStateOf(0)
    /** Bumped to scroll back to the top (the lit tab tapped again). */
    var scrollTop by mutableIntStateOf(0)
    /** The entrance after a switch: its time, and the rows on screen then, in order. */
    var entrance by mutableLongStateOf(0L)
    var entranceKeys: List<String> = emptyList()
    /** Rows whose part of the current [entrance] has started: it plays once, not again when the row scrolls back. */
    val entrancePlayed = HashSet<String>()
    /** The page is shown (not hidden, not covered): first appearances rise, else they just appear. */
    var shown = false
        set(v) {
            field = v
            if (visible != v) visible = v
        }
    /**
     * [shown] as state: the page's LoadingIndicator only animates while the page is on screen, and
     * the placeholder pulse only runs then.
     */
    var visible by mutableStateOf(false)
        private set
    /**
     * The page is not hidden, covered or not: the page's theme follows the palette while this is
     * true and holds it while false (LocalPageShown, W5-HOME). Not [visible]: the loading curtain,
     * "Who's watching?" and the source chooser cover the page while LumenHost moves to the new
     * hero's / profile's palette behind them, and the curtain fades out (240 ms) with the page
     * showing through: the page must already be in its colours then, not snap to them after.
     * Behind a cover the theme changes at once (pages don't cross-fade), so nothing runs per frame.
     */
    var themeShown by mutableStateOf(false)
    /**
     * Rows on screen (or composed just ahead of it) that still show placeholders: the page's ONE
     * placeholder pulse runs only while there is one (rememberPagePulse). Counted by the rows.
     */
    var loadingRows by mutableIntStateOf(0)
    /** The hero's alpha as it goes under the top strip (a graphicsLayer: no relayout). */
    var heroAlpha by mutableFloatStateOf(1f)
    /** The open long-press menu: its tile's key and rows. */
    var menu by mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null)
    /** The page's long-press (StillMenu at the pressed tile's still spot); set by the screen. */
    var longPress: TileLongPress? = null
    var list: LazyListState? = null
    /** Rows that have risen once (their entrance plays the first time they come on screen). */
    val risen = HashSet<String>()
    /** Each row's sideways list, by its state key (the settled card, D.5). */
    val rowLists = HashMap<String, Pair<HomeRow, LazyListState>>()

    val insetDp: Int get() = CineSizes.insetDp(pageDp)

    /** A switch's entrance is still under way ([entrance] + its stagger and the spring's settle). */
    fun entranceRunning(): Boolean =
        entrance != 0L && android.os.SystemClock.uptimeMillis() - entrance < ENTRANCE_WINDOW_MS

    /**
     * How many tiles of a [style] row the outer list's prefetch composes ahead (W5-HOME): every
     * tile of the row's first screen (the page's width from DeskMetrics, less the start inset, over
     * the tile's width and the gap, rounded up) and one more, so a row scrolled in arrives whole.
     */
    fun prefetchTiles(style: RowStyle): Int {
        val w = tileSize(style).width.value * if (style == RowStyle.RANKED) RANKED_WIDTH else 1f
        if (w <= 0f) return 2
        val visible = (pageDp - insetDp) / (w + CineSizes.GAP_DP)
        return kotlin.math.ceil(visible).toInt().coerceAtLeast(1) + 1
    }

    /** A tile's size (dp) for [style] (CineSizes: the page's width, the start inset). */
    fun tileSize(style: RowStyle): DpSize {
        val tile = when (style) {
            // ONE poster size per row kind on Home, Movies and Series (round 1 critics, 2026-11-01:
            // the page's featured catalog row was the Top 10's big size, so "Top rated" was big on
            // Movies and small on Home, and two neighbouring catalog rows differed). Every catalog
            // row is a POSTER row; only the Top 10 keeps its own (ranked) card.
            RowStyle.POSTER, RowStyle.FEATURED -> CineSizes.Tile.POSTER
            RowStyle.RANKED -> CineSizes.Tile.RANKED
            RowStyle.WIDE -> CineSizes.Tile.WIDE
            RowStyle.LOGO -> CineSizes.Tile.LOGO
        }
        val s = CineSizes.tile(tile, pageDp, insetDp)
        return DpSize(s.w.dp, s.h.dp)
    }
}

/**
 * What the page does: the taps, the loads and the scroll, the fragment's. The looks ([poster],
 * [resume]) come from the fragment's cache, built once per card when its row's cards arrive; a tile
 * reads them through a derivedStateOf that follows only the counters they depend on.
 */
internal interface HomeHost {
    fun ensureLoaded(row: HomeRow)
    /** A poster / ranked tile's look; [titles]: Titles under posters. */
    fun poster(row: HomeRow, ch: ChannelEntity, titles: Boolean): PosterLook
    fun resume(p: WatchProgressEntity, index: Int): ResumeLook
    fun live(ch: ChannelEntity): LiveLook
    fun open(card: HomeCard)
    fun details(p: WatchProgressEntity)
    fun longPress(card: HomeCard, bounds: Rect?)
    fun seeAll(row: HomeRow)
    fun rowMenu(row: HomeRow, bounds: Rect?)
    /** [quiet]: the row asking by itself, not a tap. */
    fun retryMood(key: String, quiet: Boolean = false)
    fun refresh()
    fun pullArmed()
    fun noticeDetails()
    fun noticeDismiss()
    fun servicesOpen()
    fun servicesClose()
    fun emptyAction()
    fun pickMood(mood: com.fahadali.lumora.data.moods.Mood?)
    /** "Pick for me": one title, chosen for this profile (ui/pick). */
    fun pickForMe()
    fun tonightPlay()
    fun tonightOpen(index: Int)
    fun tonightBedtime()
    fun tonightHide()
    fun onListScrolled(list: LazyListState)
    fun onListScrolling(scrolling: Boolean)
    fun onRowSettled(row: HomeRow, card: HomeCard)
    fun onMenuClosed()
    fun hoverStart(card: HomeCard, bounds: Rect?)
    fun hoverEnd()
}

/** How much taller the pull makes the hero's card at full pull (its height grows, nothing is scaled). */
private val PULL_STRETCH = 40.dp

/**
 * Only a finger pulls the page (round 2 critics). An accessibility scroll (TalkBack's "scroll
 * backward", a semantics ScrollBy) reaches the list's nested scroll as UserInput too, but it never
 * flings, and PullToRefreshBox lets go of a pull only on a fling: its overshoot past the top started
 * a pull that was never released (the indicator stuck on the wordmark's line, the hero's card
 * stretched, and the page's palette held for good, since a pull counts as the page scrolling).
 * Between the list and the pull, this takes the overshoot past the top of a scroll made with no
 * finger on the page ([fingers], set from the list's pointer events, before any scroll sees them),
 * so the pull never hears it. A plain flag: nothing is composed or drawn for it, nothing at rest.
 */
private class FingerOnlyPull : NestedScrollConnection {
    /** A finger (or more) is down on the list. */
    var fingers = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (!fingers && source == NestedScrollSource.UserInput && available.y > 0f) Offset(0f, available.y) else Offset.Zero
}

/**
 * Follows the fingers on the list for [guard]: down on the first pass (before the list's drag can
 * start), up after everything has had the event. Never consumes anything.
 */
private fun Modifier.fingersFor(guard: FingerOnlyPull): Modifier = pointerInput(guard) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        guard.fingers = true
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            guard.fingers = false
        }
    }
}

/** A row's first card counts as settled inside the start inset within this many px. */
private const val SETTLE_SLACK_PX = 2

/**
 * Home, Movies and Series (W2-HOME): ONE M3E LazyColumn in LumoraTheme. The hero showcase first (or
 * the room for the top strip when there is no hero), on Home the remote's moods and Tonight, then
 * the subscription notice, then the rows: LazyRows of the kit's tiles keyed by url, each lazy row
 * loading when it comes on screen (placeholders at the tiles' size meanwhile). Pull to refresh is the
 * M3E contained LoadingIndicator; pulling also makes the hero's card taller (its art fills it; the
 * wordmark line and the dashes keep their size and the rows move down; nothing runs at rest). A
 * long-press opens the kit's StillMenu at the pressed tile's still spot, never anchored to a moving
 * tile or the auto-advancing hero.
 *
 * W5-HOME (docs/M3E_MIGRATION.md "Performance (W5)"): a scroll frame hands the fragment one Long
 * (no allocation) and only while the hero (or the no-hero page's first rows) moves; the shell's
 * TopProtectionView is the page's only top treatment (fed by act.onArtBottom); every row reads the
 * lazy cache through its own derivedStateOf, so a row that loads recomposes that row only; the
 * inner rows prefetch their whole first screen; rows only rise during a switch's entrance; one
 * placeholder pulse for the page ([LocalPlaceholderPulse]) and the list's scrolling for the glows
 * ([LocalListScrolling]).
 */
@Composable
internal fun HomeScreen(ui: HomeUi, host: HomeHost, activity: Activity?) {
    val list = rememberLazyListState()
    val longPress = rememberTileLongPress()
    SideEffect {
        ui.longPress = longPress
        ui.list = list
    }
    val pull = rememberPullToRefreshState()
    val pullGuard = remember { FingerOnlyPull() }
    val density = LocalDensity.current
    val topInset = with(density) { ui.topInsetPx.toDp() }
    val inset = ui.insetDp.dp
    val barPad = rememberShellBarPadding(gap = LAST_ROW_GAP)
    // Parked at its end when the room under it grows (the download pill coming above the bar), the
    // list follows, so its last row never sits under the pill until the next scroll (round 1 critics).
    FollowBottomRoom(list)

    // The page's scroll: the hero's share, the art's bottom for the shell's top band, the bar back at
    // the top. One Long per frame, no list (W5-HOME): the hero's offset and size while it is on
    // screen (its arrival and the pull's stretch count too: its picks come in after the first
    // layout, and its share must be worked out then), then ONE "past the hero" value, so once it is
    // gone a scroll frame emits nothing and the fragment does nothing.
    LaunchedEffect(list) {
        snapshotFlow { scrollSignal(list, ui.heroShown) }.collect { host.onListScrolled(list) }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.distinctUntilChanged().collect { host.onListScrolling(it) }
    }
    LaunchedEffect(ui.scrollTop) {
        if (ui.scrollTop == 0) return@LaunchedEffect
        // Jump close first so "back to top" is quick even from far down, then glide.
        if (list.firstVisibleItemIndex > 4) list.scrollToItem(4)
        list.animateScrollToItem(0)
    }
    // Back closes an open long-press menu (its dim and lit hole with it) before anything else.
    BackHandler(enabled = longPress.key != null) { longPress.dismiss() }
    // The menu closed (a pick, outside, Back): the hero's turn goes on, a moment's ghost goes.
    LaunchedEffect(longPress) {
        var was: String? = null
        snapshotFlow { longPress.key }.collect { k ->
            if (was != null && k == null) host.onMenuClosed()
            was = k
        }
    }
    // The pull's stretch (round 2): only the hero CARD grows taller (HeroShowcase lays the card
    // out at its height + stretchPx: its artwork fills it), so the item grows and what is under it
    // moves down. The wordmark line and the dashes are never scaled (a scale of the whole item
    // pushed the dashes under the mood chips and slid the wordmark sideways). Written only while
    // the pull's fraction changes: nothing runs at rest.
    LaunchedEffect(pull, density) {
        val maxPx = with(density) { PULL_STRETCH.toPx() }
        var pulling = false
        snapshotFlow { pull.distanceFraction.coerceIn(0f, 1.5f) }.distinctUntilChanged().collect { f ->
            // A pull belongs to the page, as a scroll does: a long-press menu still open (its dim
            // over the page and the pressed tile's lit hole, at a spot the page has left), a
            // moment and its ghost all go when it starts (round 1 critics: a stray poster-sized
            // light over the hero and the whole top dimmed while pulling).
            if (f > 0f && longPress.key != null) longPress.dismiss()
            val now = f > 0f
            if (now != pulling) {
                pulling = now
                host.onListScrolling(now)
            }
            val px = maxPx * f
            if (ui.hero.state.stretchPx != px) ui.hero.state.stretchPx = px
        }
    }
    // The pull crossing the refresh point: one tick (the old ring's "armed").
    LaunchedEffect(pull) {
        var armed = false
        snapshotFlow { pull.distanceFraction >= 1f }.collect { on ->
            if (on && !armed) host.pullArmed()
            armed = on
        }
    }

    // The rows the list shows, worked out once per change of what they depend on (W5-HOME): an
    // empty page shows only its empty state (no skeleton rows that never fill), and a lazy row that
    // came in empty (or a deferred one that failed) takes no space. A row's load elsewhere leaves
    // this list (and so the column's items) alone.
    val shownRows = remember(ui) {
        derivedStateOf { if (ui.empty != null) emptyList() else ui.rows.filter { !ui.model.collapsed(it) } }
    }
    // One placeholder pulse for the page, running only while it is shown and a row on (or just
    // ahead of) the screen still waits for its cards; the list's scrolling for the resting glows.
    val pulseOn by remember(ui) { derivedStateOf { ui.visible && ui.loadingRows > 0 } }
    val pulse = rememberPagePulse(running = pulseOn)
    val scrolling = rememberListScrolling(list)

    CompositionLocalProvider(LocalPlaceholderPulse provides pulse, LocalListScrolling provides scrolling) {
        // No veil over the rows (2026-12-21). #35 laid a hue-free grey (surface's green channel in
        // all three) over the breathing field below the hero, to calm colour spill on Home. In
        // dark mode that grey is near-black and read as the field; in light mode it is WHITE, and
        // the page lost the title's colour everywhere but the bars (the owner: "the page is still
        // white"). The field already keeps text legible on its own (FieldBitmap: Y <= 0.042 dark,
        // Y >= 0.80 light), so the rows sit on it directly, as they did before #35.
        Box(Modifier.fillMaxSize().tapHeard().shellBarScroll(activity)) {
            PullToRefreshBox(
                isRefreshing = ui.refreshing,
                onRefresh = host::refresh,
                state = pull,
                modifier = Modifier.fillMaxSize(),
                indicator = { HomePullIndicator(pull, ui.refreshing, topInset) },
            ) {
                LazyColumn(
                    state = list,
                    // Only a finger's overscroll at the top reaches the pull ([FingerOnlyPull]).
                    modifier = Modifier.fillMaxSize().fingersFor(pullGuard).nestedScroll(pullGuard).testTag(LIST_TAG),
                    contentPadding = barPad,
                ) {
                    item(key = KEY_HERO, contentType = KEY_HERO) {
                        if (ui.heroShown) {
                            // The hero fades as it goes under the strip: read in the layer (no
                            // recomposition), its alpha on each draw (no offscreen layer, W5 rule 3).
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        alpha = ui.heroAlpha
                                        compositingStrategy = CompositingStrategy.ModulateAlpha
                                    },
                            ) {
                                HeroShowcase(ui.hero.state, ui.hero.actions)
                            }
                        } else {
                            // No hero: the rows start under the status bar and the top strip. Every tab
                            // keeps the wordmark on the strip's line (as the hero's header has it), so the
                            // top reads the same on Home, Movies and Series (round 1: Series had none and
                            // its first row header sat under the avatar).
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(topInset + NO_HERO_TOP)
                                    .padding(top = topInset + WORDMARK_TOP, start = inset, end = inset + 64.dp),
                                contentAlignment = Alignment.TopStart,
                            ) {
                                Box(Modifier.height(WORDMARK_LINE), contentAlignment = Alignment.CenterStart) {
                                    Text(
                                        stringResource(R.string.lumora_home_wordmark),
                                        style = MaterialTheme.typography.wordmark,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        modifier = Modifier.graphicsLayer { alpha = if (ui.hero.state.markInShell()) 0f else 1f }.clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    }
                    // Not over an empty page: the empty state is the one thing it says.
                    if (ui.strip && ui.empty == null) {
                        item(key = KEY_MOODS, contentType = KEY_MOODS) {
                            HomeMoods(ui.mood, host::pickMood, Modifier.padding(top = RemoteGaps.Chips), onPickForMe = host::pickForMe)
                        }
                        if (ui.tonightShown) {
                            item(key = KEY_TONIGHT, contentType = KEY_TONIGHT) {
                                HomeTonight(ui.tonight, host, inset, Modifier.padding(top = RemoteGaps.Tonight).rise(KEY_TONIGHT, ui, list))
                            }
                        }
                    }
                    ui.notice?.let { n ->
                        item(key = KEY_NOTICE, contentType = KEY_NOTICE) {
                            ExpiryNoticeCard(n, inset, host)
                        }
                    }
                    val rows = shownRows.value
                    // The first row (Continue watching, mostly) stays right under the hero; the card comes after it.
                    val lead = if (ui.services && ui.empty == null) rows.take(1) else rows
                    itemsIndexed(lead, key = { _, r -> r.stateKey }, contentType = { _, r -> r.style }) { i, row ->
                        val first = i == 0 && ui.notice == null && !ui.strip && ui.heroShown
                        HomeRowItem(row, ui, host, longPress, Modifier.padding(top = if (first) FIRST_ROW_GAP else ROW_GAP).rise(row.stateKey, ui, list))
                    }
                    if (lead.size < rows.size) {
                        item(key = KEY_SERVICES, contentType = KEY_SERVICES) {
                            ServicesCard(host, Modifier.padding(start = inset, end = inset, top = ROW_GAP).rise(KEY_SERVICES, ui, list))
                        }
                        items(rows.drop(1), key = { it.stateKey }, contentType = { it.style }) { row ->
                            HomeRowItem(row, ui, host, longPress, Modifier.padding(top = ROW_GAP).rise(row.stateKey, ui, list))
                        }
                    }
                    // Every row came in empty and there is no hero: say why (never a blank page).
                    val fallback = ui.fallback
                    if (fallback != null && ui.empty == null && ui.loaded && !ui.heroShown && rows.isEmpty()) {
                        item(key = KEY_FALLBACK, contentType = KEY_FALLBACK) {
                            Box(Modifier.fillMaxWidth().padding(top = FALLBACK_TOP, bottom = 48.dp), contentAlignment = Alignment.Center) {
                                HomeEmptyState(
                                    icon = fallback.icon,
                                    title = fallback.title,
                                    body = fallback.body,
                                    action = fallback.action to host::emptyAction,
                                )
                            }
                        }
                    }
                }
            }
            // The top of the page has no treatment of its own (W5-HOME, the owner): the shell's
            // TopProtectionView is the one protection, fed by the page's art bottom (act.onArtBottom).
            // The rows are on their way and nothing else is up yet: M3E's LoadingIndicator in the page's
            // middle (round 1: Movies drew only the field). Composed only while the page is on screen,
            // and only over an empty page: once any row (even its placeholders) is drawn it would
            // float over them like a stray spinner (round 1 critics, the curtain
            // render); the rows' own placeholders and the pull's indicator say "loading" from then on.
            if (!ui.loaded && ui.empty == null && !ui.heroShown && ui.visible && ui.rows.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(bottom = 48.dp), contentAlignment = Alignment.Center) {
                    LumoraLoading()
                }
            }
            ui.empty?.let { e ->
                Box(Modifier.fillMaxSize().padding(bottom = 48.dp), contentAlignment = Alignment.Center) {
                    HomeEmptyState(
                        icon = e.icon,
                        title = e.title,
                        body = e.body,
                        action = e.action to host::emptyAction,
                    )
                }
            }
            // Over the list, never inside it: what scrolls under the menu never moves it.
            val ctx = LocalContext.current
            val iconOf = remember(ctx) { ItemActions.iconLookup(ctx) }
            StillMenu(longPress) { key ->
                val rows = ui.menu?.takeIf { it.first == key }?.second.orEmpty()
                rows.forEachIndexed { i, (label, run) -> StillMenuItem(longPress, label, run, i, rows.size, iconOf(label)) }
            }
        }
    }
}

/**
 * What a scroll frame changes for [HomeHost.onListScrolled], packed in one Long (no allocation:
 * values from -128 to 127 are the JVM's cached boxes):
 * - the hero on screen: its offset (high word) and size (low word, bit 31 clear);
 * - no hero, the first rows still near the top: the first row's offset (high word), bit 31 set;
 * - past the hero / past the top: one constant, so further frames emit nothing.
 */
internal fun scrollSignal(list: LazyListState, heroShown: Boolean): Long {
    val first = list.layoutInfo.visibleItemsInfo.firstOrNull() ?: return SIGNAL_EMPTY
    return scrollSignalOf(heroShown, first.index, first.offset, first.size)
}

/** [scrollSignal] for the list's first visible item ([index], [offset], [size]): pure, unit-tested. */
internal fun scrollSignalOf(heroShown: Boolean, index: Int, offset: Int, size: Int): Long {
    if (heroShown) {
        if (index != 0) return SIGNAL_PAST_HERO
        return (offset.toLong() shl 32) or (size.toLong() and 0x7FFF_FFFFL)
    }
    if (index > 1) return SIGNAL_PAST_TOP
    // The first row's top (item 1): the wordmark's room above it, or itself at the top.
    val rowTop = if (index == 0) offset + size else offset
    return (rowTop.toLong() shl 32) or NO_HERO_BIT
}

internal const val SIGNAL_EMPTY = -3L
internal const val SIGNAL_PAST_HERO = -1L
internal const val SIGNAL_PAST_TOP = -2L
private const val NO_HERO_BIT = 0x8000_0000L

/**
 * Home's empty and "nothing came in" states: the kit's [LumoraEmptyState] in Lumora's warm light
 * ([LUMORA_LIGHT_SEED]) while the page has no title colour (the no-art graphite), as Discover and
 * Explore addons wrap theirs (round 2 critics, 2026-11-02: "Add playlist" was a flat light-grey
 * pill that read as disabled, on a hue-free cookie). Under a title's scheme it keeps the title's.
 */
@Composable
private fun HomeEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String?,
    action: Pair<String, () -> Unit>?,
) {
    val primary = MaterialTheme.colorScheme.primary
    val neutral = remember(primary) { com.fahadali.lumora.ui.browse.isNeutralAccent(primary) }
    LumoraTheme(seed = if (neutral) Color(LUMORA_LIGHT_SEED) else null) {
        LumoraEmptyState(icon = icon, title = title, body = body, action = action)
    }
}

/** The page's list (screen renders find it by this tag and scroll it through its semantics). */
internal const val LIST_TAG = "home_list"

private const val KEY_HERO = "hero"
private const val KEY_MOODS = "moods"
private const val KEY_TONIGHT = "tonight"
private const val KEY_NOTICE = "notice"
private const val KEY_SERVICES = "services"
private const val KEY_FALLBACK = "fallback"

/** The fallback empty state's distance under the top. */
private val FALLBACK_TOP = 96.dp


/** Page rhythm (docs 3.2): 28dp between rows, the first row's header 24dp under the hero, 10dp to its tiles. */
private val ROW_GAP = 28.dp
private val FIRST_ROW_GAP = 16.dp
private val HEADER_GAP = 6.dp
/** Below the last row, above the bottom bar. */
private val LAST_ROW_GAP = 40.dp
/** No hero: room for the top strip above the first row. */
private val NO_HERO_TOP = 64.dp
/** The wordmark's line with no hero: where the hero's header puts it (6dp under the status bar, 52dp tall). */
private val WORDMARK_TOP = 6.dp
private val WORDMARK_LINE = 52.dp
/**
 * The pull's indicator sits in the wordmark's line, wholly under the status bar: its 48dp disc
 * centred in the 52dp line ([WORDMARK_TOP] + 2dp under the inset), its bottom above the hero card's
 * top (HeroShowcaseSizes.HEADER_DP), so it never sits over the art (round 1 critics). It drops in
 * by [PULL_DROP] while it grows and fades in; never above the inset (round 2 critics: the stock
 * indicator's clip at its own top cut the disc flat under the status bar).
 */
private val PULL_TOP = WORDMARK_TOP + 2.dp
private val PULL_DROP = 10.dp
private val PULL_DISC = 48.dp

/**
 * The pull's M3E contained LoadingIndicator, drawn by us so nothing clips it: while pulling the
 * determinate form (its shape morphs with the pull), refreshing the indeterminate one. The disc is
 * the scheme's tonal secondary container with its light on-colour shape (round 1/2 critics: a
 * primary disc read as a bare olive cookie, a bright primaryContainer as a hole). Composed only
 * while a pull or a refresh is on: nothing at rest; the pull itself moves it in the draw phase.
 */
@Composable
private fun BoxScope.HomePullIndicator(pull: PullToRefreshState, refreshing: Boolean, topInset: Dp) {
    val pulling by remember(pull) { derivedStateOf { pull.distanceFraction > 0f } }
    if (!pulling && !refreshing) return
    val cs = MaterialTheme.colorScheme
    val dropPx = with(LocalDensity.current) { PULL_DROP.toPx() }
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = topInset + PULL_TOP)
            .size(PULL_DISC)
            .graphicsLayer {
                val f = if (refreshing) 1f else pull.distanceFraction.coerceIn(0f, 1f)
                alpha = f
                val sc = 0.5f + 0.5f * f
                scaleX = sc
                scaleY = sc
                // Starts higher by PULL_DROP but scaled down about its centre, so its top never
                // reaches above the inset.
                translationY = -(1f - f) * dropPx
            },
    ) {
        if (refreshing) {
            ContainedLoadingIndicator(
                Modifier.fillMaxSize(),
                containerColor = cs.secondaryContainer,
                indicatorColor = cs.onSecondaryContainer,
            )
        } else {
            ContainedLoadingIndicator(
                progress = { pull.distanceFraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize(),
                containerColor = cs.secondaryContainer,
                indicatorColor = cs.onSecondaryContainer,
            )
        }
    }
}

/**
 * The rows' entrance after a switch (the curtain, a tab or profile switch: [HomeUi.entrance]): the
 * rows on screen then rise 16dp into place one after another on the expressive spring, and a row that
 * first appears while that entrance is still under way rises too. Any other first appearance (a
 * scroll bringing a row on, a row that loaded at rest) just appears: no animation per row on a
 * scroll (W5-HOME). A row that has risen once never rises again on its own. Its layer modulates
 * alpha on each draw (no offscreen layer); nothing runs at rest.
 */
@Composable
private fun Modifier.rise(key: String, ui: HomeUi, list: LazyListState): Modifier {
    val motion = MaterialTheme.motionScheme
    // Decided once, as the row first composes (read without subscribing: a scroll starting or an
    // entrance never recomposes the row for it).
    val rises = remember {
        val first = ui.risen.add(key)
        first && ui.shown && animationsOn() && Snapshot.withoutReadObservation { !list.isScrollInProgress && ui.entranceRunning() }
    }
    val anim = remember { Animatable(if (rises) 0f else 1f) }
    val spec = motion.slowSpatialSpec<Float>()
    if (rises) {
        LaunchedEffect(Unit) {
            if (anim.value < 1f) anim.animateTo(1f, spec)
        }
    }
    LaunchedEffect(ui.entrance) {
        if (ui.entrance == 0L) return@LaunchedEffect
        val order = ui.entranceKeys.indexOf(key)
        if (order < 0 || !ui.entrancePlayed.add(key) || !animationsOn()) return@LaunchedEffect
        anim.snapTo(0f)
        delay(order * ENTRANCE_STAGGER_MS)
        anim.animateTo(1f, spec)
    }
    val risePx = with(LocalDensity.current) { 16.dp.toPx() }
    return graphicsLayer {
        val t = anim.value
        if (t >= 1f) {
            alpha = 1f
            translationY = 0f
        } else {
            alpha = t.coerceIn(0f, 1f)
            translationY = (1f - t) * risePx
        }
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

private const val ENTRANCE_STAGGER_MS = 40L

/**
 * How long after [HomeUi.entrance] a row's first appearance still rises: the stagger of the rows on
 * screen (HomeFragment's 6 steps) and the slow spatial spring's settle.
 */
internal const val ENTRANCE_WINDOW_MS = 6 * ENTRANCE_STAGGER_MS + 900L

/** A Top 10 card is its poster and the numeral's slot beside it (LumoraRankedTile; the placeholder's width). */
internal const val RANKED_WIDTH = 1.62f

/** The notice's wash of the page's primary over its container. */
private const val NOTICE_TINT = 0.14f

/** The notice's Details button: its side padding, pulled back so the label meets the text column. */
private val NOTICE_BUTTON_PAD = 12.dp

private fun animationsOn(): Boolean = android.animation.ValueAnimator.areAnimatorsEnabled()

/** The subscription notice (P47): an M3 card, its icon, what it says, Details and a close button. */
@Composable
private fun ExpiryNoticeCard(n: ExpiryUi, inset: Dp, host: HomeHost) {
    val cs = MaterialTheme.colorScheme
    // The page's scheme, not a flat grey: the surface takes a wash of the title's primary.
    val container = cs.primary.copy(alpha = NOTICE_TINT).compositeOver(cs.surfaceContainerHigh)
    Card(
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 16.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = cs.onSurface),
    ) {
        Row(Modifier.padding(start = 20.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
            Icon(
                if (n.expired) LumoraIcons.error else Icons.Rounded.Timer,
                contentDescription = null,
                tint = if (n.expired) cs.error else cs.primary,
                modifier = Modifier.padding(top = 4.dp, end = 16.dp).size(24.dp),
            )
            Column(Modifier.weight(1f)) {
                // Balanced lines: never "…ends in 3" over an orphan "days".
                Text(
                    n.title,
                    style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface,
                )
                Text(n.body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                // Its label lines up with the text above: the button's own padding is pulled back
                // (the minimum width centred a zero-padded label ~6dp in).
                TextButton(
                    onClick = host::noticeDetails,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = NOTICE_BUTTON_PAD),
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                    modifier = Modifier.offset(x = -NOTICE_BUTTON_PAD),
                ) {
                    Text(stringResource(R.string.r2h_expiry_details), fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = host::noticeDismiss, shapes = IconButtonDefaults.shapes()) {
                Icon(LumoraIcons.close, contentDescription = stringResource(R.string.r2h_expiry_dismiss), tint = cs.onSurfaceVariant)
            }
        }
    }
}

/**
 * "Streaming services": what Netflix, Prime Video and the others have, as rows here. Their names are on it, so somebody
 * looking for them finds it; a tap anywhere opens the page with the switches (which says whose lists they are).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ServicesCard(host: HomeHost, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Card(
        onClick = host::servicesOpen,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cs.primary.copy(alpha = NOTICE_TINT).compositeOver(cs.surfaceContainerHigh), contentColor = cs.onSurface),
    ) {
        Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.services),
                    style = MaterialTheme.typography.rowHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = host::servicesClose, shapes = IconButtonDefaults.shapes()) {
                    Icon(LumoraIcons.close, contentDescription = stringResource(R.string.r2h_expiry_dismiss), tint = cs.onSurfaceVariant)
                }
            }
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (s in StreamingServices.ALL.take(SERVICES_NAMED)) {
                    Row(
                        Modifier.background(cs.secondaryContainer, androidx.compose.foundation.shape.CircleShape).padding(start = 7.dp, top = 6.dp, end = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ServiceMark(s.code, 22.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(s.name, style = MaterialTheme.typography.labelLarge, color = cs.onSecondaryContainer, maxLines = 1)
                    }
                }
            }
            Text(
                stringResource(R.string.services_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, end = 12.dp),
            )
            Button(onClick = host::servicesOpen, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 12.dp)) {
                Text(stringResource(R.string.services_choose), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** How many of the services the card names. */
private const val SERVICES_NAMED = 5

/**
 * One row: its header (the title in titleLarge 20sp / 700 white, a subtitle only on rows that explain
 * themselves, the See all chevron in ink; a long-press is Hide row / Edit rows), then its tiles in a
 * LazyRow keyed by url, or placeholders at their size while a lazy row loads, or the mood row's
 * error with Try again.
 *
 * W5-HOME: the lazy cache is read for THIS row through derivedStateOf (the cache's maps are read
 * whole: without it every row recomposed on any row's load), and the LazyRow prefetches its whole
 * first screen ([HomeUi.prefetchTiles]), so the outer list's prefetch composes a row ahead of the
 * scroll with its tiles, while idle.
 */
@Composable
private fun HomeRowItem(row: HomeRow, ui: HomeUi, host: HomeHost, longPress: TileLongPress, modifier: Modifier) {
    val model = ui.model
    // ui.retries: Try again (or a pull) cleared a failure, so the load is asked for again.
    LaunchedEffect(row.cacheKey, row.cards.isEmpty(), ui.retries) { host.ensureLoaded(row) }
    val cards by remember(row) { derivedStateOf { model.shownCards(row) } }
    val failed by remember(row) { derivedStateOf { model.moodFailed(row) } }
    val heading = row.heading ?: RowTitles.Heading(row.title, null)
    val inset = ui.insetDp.dp
    val tile = remember(row.style) { ui.tileSize(row.style) }
    val shown = cards
    Column(modifier.fillMaxWidth()) {
        RowHeader(row, heading, loading = heading.title.isBlank() && shown == null, inset, host, longPress)
        Spacer(Modifier.height(HEADER_GAP))
        if (failed) {
            MoodRowError(row, ui, host, tile)
            return@Column
        }
        // Placeholders on screen (or composed just ahead of it): the page's one pulse runs.
        if (shown == null) {
            DisposableEffect(Unit) {
                ui.loadingRows++
                onDispose { ui.loadingRows-- }
            }
        }
        val prefetch = remember(row.style) { LazyListPrefetchStrategy(nestedPrefetchItemCount = ui.prefetchTiles(row.style)) }
        val state = rememberLazyListState(prefetchStrategy = prefetch)
        val current by rememberUpdatedState(row)
        DisposableEffect(row, state) {
            ui.rowLists[row.stateKey] = row to state
            onDispose { if (ui.rowLists[row.stateKey]?.second === state) ui.rowLists.remove(row.stateKey) }
        }
        // A drag closes a moment; IDLE after a drag, 350 ms on: the settled card leads the page (D.5).
        LaunchedEffect(state, row.stateKey) {
            var dragged = false
            snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().collect { scrolling ->
                if (scrolling) {
                    dragged = true
                    Moments.stopMoment()
                } else if (dragged) {
                    dragged = false
                    delay(HomeLumenRules.SETTLE_MS)
                    val r = current
                    val now = model.shownCards(r) ?: return@collect
                    settledIndex(state).takeIf { it >= 0 }?.let { now.getOrNull(it) }?.let { host.onRowSettled(r, it) }
                }
            }
        }
        val edgePx = with(LocalDensity.current) { ROW_EDGE.toPx() }
        // A row standing at its start stays there: by itself the list holds on to its first card, and what is newer goes in
        // front of it, out of sight (the owner, 2026-12-25: Home's Continue watching "still shows old shows").
        val lead = shown?.firstOrNull()?.key
        val ledBy = remember(state) { arrayOf(lead) }
        SideEffect {
            if (ledBy[0] == lead) return@SideEffect
            ledBy[0] = lead
            if (!state.isScrollInProgress && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
        }
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(CineSizes.GAP_DP.dp),
            userScrollEnabled = shown != null,
        ) {
            if (shown == null) {
                items(PLACEHOLDERS, key = { "placeholder:$it" }) { Placeholder(row.style, tile, ui.posterTitles) }
            } else {
                itemsIndexed(shown, key = { _, c -> c.key }, contentType = { _, _ -> row.style }) { i, card ->
                    CompositionLocalProvider(LocalRowEdge provides remember(state, i, edgePx) { RowEdge(state, i, edgePx) }) {
                        Tile(row, card, i, tile, ui, host, longPress)
                    }
                }
            }
        }
    }
}

/** The first card fully inside the start inset ([HomeLumenRules.settledIndex] in Compose terms); -1: none. */
internal fun settledIndex(state: LazyListState): Int {
    val items = state.layoutInfo.visibleItemsInfo
    return items.firstOrNull { it.offset >= -SETTLE_SLACK_PX }?.index ?: -1
}

private const val PLACEHOLDERS = 6

/** The rows' pictures end this far from the screen's sides, in round corners. */
private val ROW_EDGE = 6.dp

/** The Because rows' key prefix (HomeRowsModel.becauseRows) and how far their header may step down to fit. */
private const val BECAUSE_KEY = "because:"
private const val BECAUSE_MIN_SCALE = 0.88f

/**
 * A row's header: the kit's ONE tab section header ([LumoraRowHeader]: the title white, the line
 * under it white 70%, the See all chevron). The whole header opens the row's list when it has one;
 * a long-press is Hide row / Edit rows, its menu at the title's bounds read at the press.
 */
@Composable
private fun RowHeader(row: HomeRow, heading: RowTitles.Heading, loading: Boolean, inset: Dp, host: HomeHost, longPress: TileLongPress) {
    val bounds = rememberTileBounds()
    val headerSize = MaterialTheme.typography.rowHeader.fontSize
    LumoraRowHeader(
        title = heading.title,
        subtitle = heading.subtitle,
        inset = inset,
        loading = loading,
        onSeeAll = if (row.seeAll != null) ({ host.seeAll(row) }) else null,
        seeAllLabel = stringResource(R.string.cine_see_all_of, heading.title.ifBlank { row.title }),
        onLongClick = { host.rowMenu(row, bounds.bounds()) },
        titleModifier = Modifier.tileBounds(bounds),
        lead = remember(row.title) { StreamingServices.codeOf(row.title) }?.let { code -> { ServiceMark(code, 26.dp) } },
        // For you: the dice picks one of these for you.
        trailing = if (row.key == HomeRowsModel.ROW_FOR_YOU) ({
            com.fahadali.lumora.ui.m3e.components.LumoraRowHeaderAction(
                androidx.compose.material.icons.Icons.Rounded.Casino, stringResource(R.string.pick_for_me), host::pickForMe,
            )
        }) else null,
        // A mood "Because you watched" title is fitted to this line by the model (MoodTitles,
        // measured with LumoraHeaders.rowHeaderPaint): only its seed title is ever cut. Should a
        // measure still be a hair off, the line steps down a little rather than cutting the phrase.
        titleAutoSize = if (row.key.startsWith(BECAUSE_KEY)) {
            TextAutoSize.StepBased(
                minFontSize = headerSize * BECAUSE_MIN_SCALE,
                maxFontSize = headerSize,
                stepSize = 0.5.sp,
            )
        } else null,
    )
}

/** The mood row that failed: the kit's inline error (Try again) in its tiles' place, at their height. */
@Composable
private fun MoodRowError(row: HomeRow, ui: HomeUi, host: HomeHost, tile: DpSize) {
    val ctx = LocalContext.current
    val mood = ui.mood.selected
    LaunchedEffect(row.cacheKey) {
        delay(ui.model.moodWait(row.cacheKey) ?: return@LaunchedEffect)
        host.retryMood(row.cacheKey, quiet = true)
    }
    val title = ctx.getString(R.string.lumora_mood_failed, mood?.let { ctx.getString(it.label) } ?: row.title)
    Box(
        Modifier.fillMaxWidth().height(tile.height).padding(horizontal = ui.insetDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        LumoraInlineError(
            icon = LumoraIcons.error,
            title = title,
            body = stringResource(R.string.lumora_search_mood_failed_hint),
            action = stringResource(R.string.lumora_mood_try_again) to { host.retryMood(row.cacheKey) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A loading slot in the tile's final size (nothing jumps when the row's cards arrive). */
@Composable
private fun Placeholder(style: RowStyle, tile: DpSize, titles: Boolean) {
    when (style) {
        // The ranked tile's own width (LumoraRankedTile: the poster + a 0.62 numeral slot for 1-9), so
        // the row doesn't shift sideways when its cards arrive.
        RowStyle.RANKED -> Box(Modifier.width(tile.width * RANKED_WIDTH).height(tile.height), contentAlignment = Alignment.CenterEnd) {
            LumoraPlaceholder(Modifier.size(tile), LumoraTileDefaults.PosterShape)
        }
        RowStyle.WIDE -> LumoraPlaceholder(Modifier.size(tile), LumoraTileDefaults.WideShape)
        RowStyle.LOGO -> Column {
            LumoraPlaceholder(Modifier.size(tile), LumoraTileDefaults.WideShape)
            Spacer(Modifier.height(LumoraTileDefaults.NameGap))
            LumoraPlaceholder(Modifier.width(tile.width * 0.7f).height(12.dp), RoundedCornerShape(6.dp))
        }
        else -> Column(Modifier.width(tile.width)) {
            LumoraPlaceholder(Modifier.size(tile), LumoraTileDefaults.PosterShape)
            if (titles) {
                Spacer(Modifier.height(LumoraTileDefaults.NameGap))
                LumoraPlaceholder(Modifier.fillMaxWidth(0.8f).height(12.dp), RoundedCornerShape(6.dp))
            }
        }
    }
}

/**
 * A tile of the row's style: its look from the page, its long-press with its still bounds.
 *
 * W5-HOME: the look comes from the fragment's cache (built when the row's cards arrived) through a
 * derivedStateOf that follows only what it depends on ([HomeUi.ticks] / [HomeUi.status] for posters,
 * [HomeUi.labels] for Continue watching, [HomeUi.now] for live tiles only): a bump re-derives every
 * composed tile's look (map lookups) but recomposes only the tiles whose look changed. The menu's
 * selection is derived per tile too (opening a menu recomposes the pressed tile, not the page).
 */
@Composable
private fun Tile(row: HomeRow, card: HomeCard, index: Int, tile: DpSize, ui: HomeUi, host: HomeHost, longPress: TileLongPress) {
    val bounds = rememberTileBounds()
    val key = card.key
    val selected by remember(longPress, key) { derivedStateOf { longPress.isOpen(key) } }
    val hover = Modifier.hoverMoment(card, bounds, host)
    when (card) {
        is HomeCard.Resume -> {
            // Continue watching's words change with new episodes, years and Hide spoilers.
            val look by remember(card, index) { derivedStateOf { following(ui.labels) { host.resume(card.p, index) } } }
            Column(Modifier.width(tile.width).tileBounds(bounds).then(hover)) {
                LumoraWideTile(
                    size = tile,
                    wide = look.wide,
                    poster = look.poster,
                    name = look.name,
                    onClick = { host.open(card) },
                    onLongClick = { host.longPress(card, bounds.bounds()) },
                    logo = look.logo,
                    glowKey = look.glowKey,
                    selected = selected,
                    pill = look.chip,
                    pillAccent = look.chipAccent,
                    progress = look.progress,
                    description = look.description,
                    glowRest = 0f,
                )
                // The footer: Details, where you are ("ⓘ S3 E1"), one 44dp target as wide as its
                // words, starting under the card's own edge. The button used to sit at the card's
                // END in a filled circle, 8dp from the next card's words, and read as theirs
                // ("ⓘ Movie · 2026" under two different films; the owner's Fold, 2026-12-21).
                val details = look.details
                val cs = MaterialTheme.colorScheme
                Row(
                    Modifier
                        .padding(top = 4.dp)
                        .height(44.dp)
                        .then(
                            if (details == null) Modifier else Modifier
                                .clip(CircleShape)
                                .clickable(onClickLabel = details, role = Role.Button) { host.details(card.p) }
                                .semantics(mergeDescendants = true) { contentDescription = details }
                        )
                        .padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (details != null) {
                        Icon(
                            Icons.Outlined.Info, contentDescription = null, tint = cs.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp, end = 8.dp).size(20.dp),
                        )
                    }
                    Text(
                        look.line ?: "",
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = if (details == null) 2.dp else 0.dp),
                    )
                }
            }
        }
        is HomeCard.Channel -> {
            val ch = card.ch
            when (row.style) {
                RowStyle.LOGO -> {
                    // What's on now: the minute tick and the guide's answers (live tiles only).
                    val look = remember(card, ui.now) { host.live(ch) }
                    LumoraLiveTile(
                        name = look.name,
                        logo = look.logo,
                        size = tile,
                        onClick = { host.open(card) },
                        onLongClick = { host.longPress(card, bounds.bounds()) },
                        modifier = Modifier.tileBounds(bounds),
                        glowKey = look.glowKey,
                        selected = selected,
                        live = look.live,
                        programme = look.programme,
                        progress = look.progress,
                        reserveLine = ui.guideOn,
                        description = look.description,
                    )
                }
                RowStyle.RANKED -> {
                    val look by remember(card, row.style, row.key) {
                        derivedStateOf { following(ui.ticks, ui.status) { host.poster(row, ch, titles = false) } }
                    }
                    LumoraRankedTile(
                        rank = index + 1,
                        name = look.name,
                        poster = look.poster,
                        posterSize = tile,
                        onClick = { host.open(card) },
                        onLongClick = { host.longPress(card, bounds.bounds()) },
                        modifier = Modifier.tileBounds(bounds).then(hover),
                        glowKey = look.glowKey,
                        backdrop = look.backdrop,
                        selected = selected,
                        rating = look.rating,
                        ticked = look.ticked,
                        newEpisode = look.newEpisode,
                        glowRest = 0f,
                    )
                }
                else -> {
                    val look by remember(card, row.style, row.key) {
                        derivedStateOf { following(ui.ticks, ui.status) { host.poster(row, ch, ui.posterTitles) } }
                    }
                    LumoraPosterTile(
                        name = look.name,
                        poster = look.poster,
                        onClick = { host.open(card) },
                        onLongClick = { host.longPress(card, bounds.bounds()) },
                        modifier = Modifier.width(tile.width).tileBounds(bounds).then(hover),
                        glowKey = look.glowKey,
                        backdrop = look.backdrop,
                        selected = selected,
                        rating = if (ui.posterTitles) null else look.rating,
                        ticked = look.ticked,
                        newEpisode = look.newEpisode,
                        showName = ui.posterTitles,
                        line = look.line,
                        reserveLine = ui.posterTitles,
                        decodeWidth = tile.width,
                        description = look.description,
                        statusPill = look.pill,
                        glowRest = 0f,
                    )
                }
            }
        }
    }
}

/**
 * [block]'s answer, re-derived whenever [a] or [b] is bumped: reading them here is what the enclosing
 * derivedStateOf follows (the counters themselves are not part of the look).
 */
@Suppress("UNUSED_PARAMETER", "NOTHING_TO_INLINE")
private inline fun <T> following(a: Int, b: Int = 0, block: () -> T): T = block()

/**
 * Unfolded, a stylus or mouse resting on a card plays its moment after 1 s (G.6), and moving off
 * stops it. Hover events only: nothing for a finger, and nothing at all on the cover screen.
 */
@Composable
private fun Modifier.hoverMoment(card: HomeCard, bounds: com.fahadali.lumora.ui.m3e.components.TileBounds, host: HomeHost): Modifier {
    val ctx = LocalContext.current
    val on = remember(ctx) { ctx.resources.configuration.screenWidthDp >= HOVER_MIN_DP }
    if (!on) return this
    return pointerInput(card.key) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                when (e.type) {
                    PointerEventType.Enter -> host.hoverStart(card, bounds.bounds())
                    PointerEventType.Exit -> host.hoverEnd()
                }
            }
        }
    }
}

/** Hover moments only on a window this wide (unfolded). */
private const val HOVER_MIN_DP = 600
