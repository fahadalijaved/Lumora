@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.fahadali.lumora.player

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.min
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.fahadali.lumora.R
import com.fahadali.lumora.data.SearchText
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraSheetTitle
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-player channel list (TiviMate-style, the most asked-for IPTV feature), in Material 3
 * Expressive (M3E round 3): a card that slides in from the end edge over the video, always dark
 * ([PanelTheme]: the title's scheme). It lives in the player's panel slot ([PanelHost]):
 *
 *  - a group switch (a tonal button with the group's name): it opens the GROUPS PAGE inside the
 *    drawer, not a popup, as IPTV playlists have hundreds of groups: the group it zaps through,
 *    Favorites, All channels, then the playlist's groups (pinned first, hidden ones left out, adult
 *    ones too when they're hidden), with counts. Back returns to the list. A pick from another
 *    group makes that group the zapping list ([onPick] hands it back);
 *  - a search field ([PanelSearchField]): a name, with accents, case, hyphens and Arabic letter
 *    forms ignored (SearchText), or a number = the place in the list, the number every row and the
 *    zap banner show. Filtered off the main thread for long lists (All, 10k channels);
 *  - rows: the number, the logo on its plate (the kit's LumoraLogoPlate, initials when there's
 *    none; Lumora's glow while the row is pressed or focused, and on the channel playing), the name,
 *    what's on and the time left and a progress line on every row; the one playing in the kit's
 *    one "in use" fill ([panelSelected]). Keyed by channel, so a rebind never moves a focused row;
 *  - remote and keyboard: rows take focus (only with keys) and show it, focus stays inside while
 *    it's open ([panelFocusTrap], [PanelHost]); [onClosed] lets the player put focus back on Channels.
 *
 * Half-folded on a table the header and the list move into the tabletop deck together ([dock]):
 * the same state (group, search, scroll) drawn by a second ComposeView. Pasted links and an event's
 * feeds have no group switch.
 */
class ChannelDrawer(
    private val host: FrameLayout,
    private val scope: CoroutineScope,
    private val nowPlaying: NowPlaying,
    private val catalog: Catalog,
    private val onPick: (Pick) -> Unit,
    private val onClosed: (picked: Boolean) -> Unit = {},
) {
    /** One list of a playlist's live channels: a group, the favorites, or all of them. */
    data class ListKey(val group: String?, val favoritesOnly: Boolean) {
        companion object {
            val ALL = ListKey(null, false)
            val FAVORITES = ListKey(null, true)

            /** The channels watched last (no provider's group is called so). */
            val LAST = ListKey("\u0000last", false)
        }
    }

    /** What the group switch offers: the groups as the user keeps them, and how many favorites / channels. */
    class Groups(val groups: List<GroupCount>, val favorites: Int?, val all: Int?)

    /** Where the other lists come from: the player's playlist. */
    interface Catalog {
        suspend fun groups(): Groups
        suspend fun channels(key: ListKey): List<ChannelEntity>
    }

    /**
     * A channel picked: [list]'s channel at [index]. [key]: the list it's from (null: the player's
     * own list, which has no group: pasted links, an event's feeds). [list] is the player's own list
     * object when it came from there.
     */
    class Pick(val list: List<ChannelEntity>, val index: Int, val key: ListKey?)

    /** One row of the groups page. */
    private class GroupOption(val key: ListKey, val label: String, val count: Int?)

    /** A focus to give once the rows are laid out: a row ([position], -1: the first one shown), the field, the switch, the groups page. */
    private class FocusAsk(val target: Int, val position: Int = -1)

    /** A scroll to make once the rows are composed ([SCROLL_TOP] / [SCROLL_PLAYING] to [position]). */
    private class ScrollAsk(val mode: Int, val position: Int)

    private val ctx = host.context
    private var heading by mutableStateOf<String?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())

    // ── State (Compose snapshot state: the overlay and the docked view both draw it) ──

    /** The list the player zaps through, its key (null: no other lists) and the channel on. */
    private var zapList by mutableStateOf<List<ChannelEntity>>(emptyList(), referentialEqualityPolicy())
    private var zapKey by mutableStateOf<ListKey?>(null)
    private var playingId by mutableLongStateOf(Long.MIN_VALUE)
    private var playingUrl by mutableStateOf<String?>(null)

    /** What the rows show: [zapList], or another group being looked at; [shownKey] is [shownList]'s own. */
    private var shownList by mutableStateOf<List<ChannelEntity>>(emptyList(), referentialEqualityPolicy())
    private var shownKey by mutableStateOf<ListKey?>(null)
    /** A group picked whose channels are on their way (the switch says it already; the rows are still [shownKey]'s). */
    private var loadingKey by mutableStateOf<ListKey?>(null)
    /** Every channel id in [shownList] is different (the rows are keyed by channel id then). */
    private var uniqueIds by mutableStateOf(true)
    /** The rows: places in [hitsFor] (== [shownList]) the search found; null: all of it. */
    private var hits by mutableStateOf<IntArray?>(null, referentialEqualityPolicy())
    private var hitsFor by mutableStateOf<List<ChannelEntity>?>(null, referentialEqualityPolicy())
    /** The search applied to the rows (after the field's pause), and the field's own text. */
    private var query by mutableStateOf("")
    private var field by mutableStateOf("")
    /** A list on its way (or being filtered for the first time): placeholder rows in its shape. */
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var groups by mutableStateOf<Groups?>(null, referentialEqualityPolicy())
    private var groupsLoading by mutableStateOf(false)
    /** The groups page is up instead of the rows. */
    private var groupsPage by mutableStateOf(false)
    /** Bumped when what's on changed ([refresh]): the rows read it, so their now lines recompute. */
    private var nowTick by mutableIntStateOf(0)
    /** Digits in [shownList]'s longest number (the number column's width). */
    private var digits by mutableIntStateOf(2)
    /** Bars and the camera cut-out (px): the card's top, and its end edge (it grows by that much). */
    private var insetTop by mutableIntStateOf(0)
    private var insetEdge by mutableIntStateOf(0)
    /** Docked in the deck: the card never draws the content then (one list, one scroll state). */
    private var dockedNow by mutableStateOf(false)
    /** The next exit is instant (docking while open: the card just goes). */
    private var instantExit by mutableStateOf(false)
    private var scrollAsk by mutableStateOf<ScrollAsk?>(null, neverEqualPolicy())
    private var focusAsk by mutableStateOf<FocusAsk?>(null, neverEqualPolicy())
    /** The row that holds [rowFocus] (a focus asked for it). */
    private var focusRow by mutableIntStateOf(-1)
    /** The search field has focus (a pick takes it away, the keyboard goes down). */
    private var fieldFocused = false

    private var loadJob: Job? = null
    private var loadToken = 0
    private var filterJob: Job? = null
    private var filterToken = 0
    /** [shownList]'s names folded for the search, worked out once per list. */
    private var folded: Pair<List<ChannelEntity>, ChannelFilter.Names>? = null
    private var groupsJob: Job? = null

    /** Open (the card's target), or on its way out ([isOpen] false then). */
    private val shown = MutableTransitionState(false)
    private val listState = LazyListState()
    private val rowFocus = FocusRequester()
    private val fieldFocus = FocusRequester()
    private val chipFocus = FocusRequester()
    private val groupFocus = FocusRequester()

    /** Typing pauses this long before the list is filtered again. */
    private val filterRun: Runnable = Runnable {
        val q = field
        if (q != query) {
            query = q
            applyFilter(scrollTop = true)
        }
    }

    /** Docked in the tabletop deck: the list stays up there, a pick closes nothing. */
    private var docked: FrameLayout? = null
    private var dockView: ComposeView? = null

    // Made last: its content reads every field above.
    private val panel = PanelHost(host) { Overlay() }

    init {
        // Folded / unfolded with it open: the cut-out may be on another side now (the width follows by itself).
        host.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if ((r - l != or - ol || b - t != ob - ot) && isOpen) host.post { measureInsets() }
        }
    }

    val isOpen get() = shown.targetState

    /** Open and its slide-in over (the card fully in place): tests wait on frames for this, not on wall time. */
    @androidx.annotation.VisibleForTesting
    internal val isSettled get() = shown.targetState && shown.currentState && shown.isIdle && panel.isUp

    /** A key's focus is somewhere in the header or the rows (open, or docked in the deck). */
    val hasFocus get() = dockView?.hasFocus() == true || (panel.isUp && panel.view.hasFocus())

    /** Another playlist (a new intent): its groups are asked for again. */
    fun reset() {
        groupsJob?.cancel()
        groups = null
        groupsLoading = false
        cancelLoad()
        failed = false
    }

    /** A group still on its way is no longer wanted (another pick, a fresh open, another playlist). */
    private fun cancelLoad() {
        loadJob?.cancel()
        loadToken++
        loadingKey = null
        loading = false
    }

    /** The header and rows into [container] (the tabletop deck), or back into the drawer (null). */
    fun dock(container: FrameLayout?) {
        if (docked === container) return
        if (container != null && isOpen) {
            // The card just goes (no animation, no onClosed): the deck takes over.
            instantExit = true
            shown.targetState = false
            panel.closing(restore = false)
            panel.gone()
        }
        hideIme()
        dockView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        dockView = null
        docked = container
        dockedNow = container != null
        if (container != null) {
            val v = ComposeView(container.context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    PanelTheme {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                            // The same M3 sheet as Sources, Episodes and More (round 1 critics: a bare
                            // list straight under the hinge read as another component): the panel's
                            // surface with a rounded top a little below the hinge over the deck's
                            // gradient, the handle and the "Channels" title, then the header and
                            // rows at a reading width, centred (on the unfolded screen's deck the
                            // rows ran the whole ~800dp with hair-thin progress lines).
                            // Around the sheet (its sides on the unfolded deck, the strip above it)
                            // the deck is painted from the same scheme as the sheet: the scheme's
                            // lowest container down to black, so no other tint (the deck's own
                            // backdrop read as a cool purple-black next to a green sheet, round 3
                            // critics) shows beside it.
                            val cs = MaterialTheme.colorScheme
                            val around = remember(cs.surfaceContainerLow) {
                                Brush.verticalGradient(0f to cs.surfaceContainerLow, 1f to Color.Black)
                            }
                            Box(Modifier.fillMaxSize().background(around), contentAlignment = Alignment.TopCenter) {
                                Surface(
                                    modifier = Modifier
                                        .padding(top = DOCK_TOP)
                                        .fillMaxHeight()
                                        .widthIn(max = DOCK_MAX_W)
                                        .fillMaxWidth(),
                                    shape = RoundedCornerShape(topStart = PANEL_RADIUS, topEnd = PANEL_RADIUS),
                                    color = panelContainerColor(),
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ) {
                                    Column(Modifier.fillMaxSize()) {
                                        // A handle in the sheets' place; the deck has no drag (it
                                        // goes with the fold), so it only marks the sheet's top.
                                        Box(Modifier.fillMaxWidth().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                                            BottomSheetDefaults.DragHandle()
                                        }
                                        // The "Channels" title is DrawerContent's (the kit's
                                        // LumoraSheetTitle, as on the floating card).
                                        DrawerContent(Modifier.fillMaxWidth().weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            dockView = v
            container.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            loadGroups(force = false)
        }
    }

    /**
     * The player's zapping list ([items], the one on at [current], its [key]): shown when it's
     * what's on screen; while another group is being looked at (or loads), only the playing mark
     * follows. Docked, this is how the deck stays up to date (its group and search are kept).
     */
    fun setList(items: List<ChannelEntity>, current: Int, key: ListKey?) {
        val browsing = loadingKey != null || shownList !== zapList || shownKey != zapKey
        val sameList = items === zapList && key == zapKey
        setZap(items, current, key)
        when {
            // A zap in the list on screen (a tap, a channel key): the marks move in place, and the
            // list only scrolls when the one on is out of sight (never under the finger).
            sameList && !browsing && !failed && !loading -> revealPlaying()
            !browsing || failed -> show(zapList, zapKey, scrollToPlaying = true)
            // Another group is being looked at: only the playing mark follows (it's state).
            else -> Unit
        }
        if (docked != null) loadGroups(force = false)
    }

    /** Slides in with the zapping list, unfiltered, the channel on in view (and focused, with keys). */
    /** [title]: what a pick is for, when it isn't to watch it (null: "Channels"). */
    fun open(items: List<ChannelEntity>, current: Int, key: ListKey?, title: String? = null) {
        heading = title
        // Docked: it's on the deck already.
        if (docked != null) {
            setList(items, current, key)
            return
        }
        setZap(items, current, key)
        cancelLoad()
        filterJob?.cancel()
        failed = false
        groupsPage = false
        resetQuery("")
        show(zapList, zapKey, scrollToPlaying = true)
        // Fresh counts every time it opens (a heart since, a refresh).
        loadGroups(force = true)
        measureInsets()
        instantExit = false
        shown.targetState = true
        panel.open()
        focusPlaying()
    }

    /** [picked]: a channel was chosen (the player puts focus back on Channels when keys are in use). */
    fun close(picked: Boolean = false) {
        if (!isOpen) return
        hideIme()
        instantExit = false
        shown.targetState = false
        panel.closing(restore = false)
        onClosed(picked)
    }

    /** What's on changed (the guide answered): only those lines, in place. */
    fun refresh() {
        if (!loading) nowTick++
    }

    /**
     * A key typed with the drawer up and no field focused (a keyboard, a remote's digits): into
     * the search. False: there's no search here.
     */
    fun type(text: CharSequence): Boolean {
        if (!searchShown() || (!isOpen && docked == null)) return false
        onField(field + text)
        return true
    }

    /** Backspace with a row focused: the search's last character goes. False: nothing to erase. */
    fun erase(): Boolean {
        if (!searchShown() || (!isOpen && docked == null)) return false
        val t = field
        if (t.isEmpty()) return false
        onField(t.substring(0, t.length - Character.charCount(Character.codePointBefore(t, t.length))))
        return true
    }

    // ── What's shown ──

    private fun setZap(items: List<ChannelEntity>, current: Int, key: ListKey?) {
        zapList = items
        zapKey = key
        val ch = items.getOrNull(current)
        playingId = ch?.id ?: Long.MIN_VALUE
        playingUrl = ch?.url
    }

    private fun isPlaying(ch: ChannelEntity) = ch.id == playingId && ch.url == playingUrl

    /** The switch shows when the list has a group; the field when it does or the list is long. */
    private fun chipShown() = zapKey != null
    private fun searchShown() = zapKey != null || zapList.size > SEARCH_FROM

    /** [list] (its [key]) in the rows, the search applied; [scrollToPlaying]: the channel on in view. */
    private fun show(list: List<ChannelEntity>, key: ListKey?, scrollToPlaying: Boolean) {
        val same = list === shownList
        shownList = list
        shownKey = key
        failed = false
        if (!same) {
            uniqueIds = list.mapTo(HashSet(list.size * 2)) { it.id }.size == list.size
            digits = list.size.coerceAtLeast(1).toString().length.coerceAtLeast(2)
        }
        if (query.isNotBlank()) {
            applyFilter(scrollTop = !scrollToPlaying)
            return
        }
        hits = null
        hitsFor = null
        loading = false
        render(if (scrollToPlaying) SCROLL_PLAYING else SCROLL_KEEP)
    }

    /** What the group switch says: the group on its way, else the one shown, else the zapping one. */
    private fun chipKey(): ListKey? = loadingKey ?: shownKey ?: zapKey

    /** The groups page: the group it zaps through first, then Favorites, All channels and the groups. */
    private fun menu(): List<GroupOption> {
        val g = groups
        val out = ArrayList<GroupOption>((g?.groups?.size ?: 0) + 3)
        val seen = HashSet<String>()
        fun add(key: ListKey, label: String, count: Int?) {
            if (seen.add(keyOf(key))) out += GroupOption(key, label, count)
        }
        zapKey?.takeIf { it.group != null }?.let { k -> add(k, k.group!!, g?.groups?.firstOrNull { it.name == k.group }?.count) }
        add(ListKey.LAST, ctx.getString(R.string.last_channels), null)
        add(ListKey.FAVORITES, ctx.getString(R.string.favorites), g?.favorites)
        add(ListKey.ALL, ctx.getString(R.string.all_channels), g?.all)
        g?.groups?.forEach { add(ListKey(it.name, false), it.name, it.count) }
        // A group being looked at that the list no longer has (hidden meanwhile): still its own label.
        chipKey()?.takeIf { it.group != null }?.let { k -> add(k, k.group!!, null) }
        return out
    }

    private fun keyOf(k: ListKey): String = when {
        k.group != null -> KEY_GROUP + k.group
        k.favoritesOnly -> KEY_FAVORITES
        else -> KEY_ALL
    }

    /** The groups and counts for the switch: [force] asks again (a fresh open), else only when not known. */
    private fun loadGroups(force: Boolean) {
        if (zapKey == null || groupsJob?.isActive == true || (!force && groups != null)) return
        groupsLoading = true
        groupsJob = scope.launch {
            val g = try {
                catalog.groups()
            } catch (e: CancellationException) {
                groupsLoading = false
                throw e
            } catch (e: Exception) {
                // Not cached: the switch still has Favorites and All; asked again on the next open.
                null
            }
            groupsLoading = false
            if (g != null) groups = g
        }
    }

    private fun openGroups() {
        loadGroups(force = false)
        groupsPage = true
        if (!host.isInTouchMode) focusAsk = FocusAsk(FOCUS_GROUP)
    }

    /** Back to the rows from the groups page (the switch takes focus again, with keys). */
    private fun closeGroups() {
        groupsPage = false
        if (!host.isInTouchMode) focusAsk = FocusAsk(FOCUS_CHIP)
    }

    private fun pickGroup(key: ListKey) {
        // Already there (or on its way): nothing to do. A failed one is asked again.
        if (key == chipKey() && !failed) return
        if (key == zapKey) {
            cancelLoad()
            show(zapList, zapKey, scrollToPlaying = true)
            return
        }
        // Back to the group the rows still show, while another one was loading.
        if (key == shownKey && loadingKey != null && !failed) {
            cancelLoad()
            render(SCROLL_KEEP)
            return
        }
        load(key)
    }

    /**
     * Another group's channels: straight in when quick; placeholders in the rows' shape while a
     * long one loads. Until it's in, the rows stay [shownKey]'s (a tap there picks from them).
     */
    private fun load(key: ListKey) {
        loadJob?.cancel()
        filterJob?.cancel()
        val token = ++loadToken
        loadingKey = key
        failed = false
        mainHandler.postDelayed({
            if (token == loadToken && loadJob?.isActive == true) {
                loading = true
                render(SCROLL_TOP)
            }
        }, PLACEHOLDER_AFTER_MS)
        loadJob = scope.launch {
            val got = try {
                catalog.channels(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (token != loadToken) return@launch
            loadingKey = null
            loading = false
            if (got == null) {
                // Not cached: Retry asks again. The rows are this group's (none) with the error line.
                failed = true
                shownKey = key
                shownList = emptyList()
                uniqueIds = true
                hits = null
                hitsFor = null
                render(SCROLL_TOP)
                return@launch
            }
            show(got, key, scrollToPlaying = true)
        }
    }

    // ── The search ──

    /** The field's text changed (typing, the clear button, a key typed into it from a row). */
    private fun onField(v: String) {
        field = v
        mainHandler.removeCallbacks(filterRun)
        mainHandler.postDelayed(filterRun, FILTER_DEBOUNCE_MS)
    }

    /** The field and the filter emptied by us (a fresh open, Clear), not taken for typing. */
    private fun resetQuery(q: String) {
        mainHandler.removeCallbacks(filterRun)
        field = q
        query = q
    }

    /** Search / Enter: filtered now; with keys in use the first result takes focus (a pick is one more Enter away). */
    private fun onSearchAction() {
        mainHandler.removeCallbacks(filterRun)
        filterRun.run()
        if (!host.isInTouchMode) focusAsk = FocusAsk(FOCUS_ROW, 0)
    }

    /**
     * [query] over [shownList]: at once for a short list, else on a background thread (the same
     * list keeps its last results until the new ones are in; another list shows placeholders).
     */
    private fun applyFilter(scrollTop: Boolean) {
        filterJob?.cancel()
        val list = shownList
        val q = query
        val scroll = if (scrollTop) SCROLL_TOP else SCROLL_PLAYING
        if (q.isBlank()) {
            hits = null
            hitsFor = null
            loading = false
            render(scroll)
            return
        }
        val token = ++filterToken
        val ready = folded?.takeIf { it.first === list }?.second
        if (list.size <= SYNC_FILTER_MAX) {
            val names = ready ?: ChannelFilter.fold(list.map { it.name }).also { folded = list to it }
            hits = ChannelFilter.match(names, q)
            hitsFor = list
            loading = false
            render(scroll)
            return
        }
        if (hitsFor !== list) {
            loading = true
            render(SCROLL_TOP)
        }
        filterJob = scope.launch {
            val (names, found) = withContext(Dispatchers.Default) {
                val n = ready ?: ChannelFilter.fold(list.map { it.name })
                n to ChannelFilter.match(n, q)
            }
            if (token != filterToken || list !== shownList) return@launch
            folded = list to names
            hits = found
            hitsFor = list
            loading = false
            render(scroll)
        }
    }

    // ── Rows ──

    private fun rowCount(): Int = when {
        loading -> PLACEHOLDER_ROWS
        else -> hits?.takeIf { hitsFor === shownList }?.size ?: shownList.size
    }

    private fun listIndexAt(position: Int): Int {
        val h = hits?.takeIf { hitsFor === shownList } ?: return position
        return h.getOrElse(position) { -1 }
    }

    private fun positionOfPlaying(): Int {
        val at = shownList.indexOfFirst(::isPlaying)
        if (at < 0) return -1
        val h = hits?.takeIf { hitsFor === shownList } ?: return at
        return h.indexOf(at)
    }

    /** The rows follow the state by themselves; this only scrolls ([SCROLL_KEEP]: where they are). */
    private fun render(scroll: Int) {
        when (scroll) {
            SCROLL_TOP -> scrollAsk = ScrollAsk(SCROLL_TOP, 0)
            SCROLL_PLAYING -> positionOfPlaying().takeIf { it >= 0 }?.let { scrollAsk = ScrollAsk(SCROLL_PLAYING, it) }
        }
    }

    /** The channel on scrolled into view only when it's out of sight (or cut off at an edge). */
    private fun revealPlaying() {
        val at = positionOfPlaying().takeIf { it >= 0 } ?: return
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == at }
        if (item == null || item.offset < 0 || item.offset + item.size > info.viewportEndOffset) {
            scrollAsk = ScrollAsk(SCROLL_PLAYING, at)
        }
    }

    /** With keys, the channel on takes focus once it's laid out (the first row shown when it isn't listed). */
    private fun focusPlaying() {
        if (host.isInTouchMode) return
        focusAsk = FocusAsk(FOCUS_ROW, positionOfPlaying())
    }

    private fun pick(i: Int) {
        val ch = shownList.getOrNull(i) ?: return
        hideIme()
        // A group still on its way is dropped: the pick is from the rows on screen.
        if (loadingKey != null) cancelLoad()
        val list = shownList
        val key = if (list === zapList) zapKey else shownKey
        playingId = ch.id
        playingUrl = ch.url
        onPick(Pick(list, i, key))
        if (docked == null) close(picked = true)
    }

    /** The on-screen keyboard down; the field no longer typed in (a row keeps a key's focus). */
    private fun hideIme() {
        val v = dockView ?: panel.view
        ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
        if (fieldFocused) {
            fieldFocused = false
            v.clearFocus()
        }
    }

    /** "Sports · 23m left" (what's on), "1h 12m left" past an hour. */
    private fun nowLine(title: String, leftMs: Long): String =
        ctx.getString(R.string.r3p_now_line, title, leftLine(leftMs))

    /** "23m left", "1h 12m left": the row's trailing part, never cut (only the programme's name is). */
    private fun leftLine(leftMs: Long): String {
        val minutes = (leftMs / 60_000L).coerceAtLeast(1L).toInt()
        return if (minutes >= 60) ctx.getString(R.string.r3p_left_hours, minutes / 60, minutes % 60)
        else ctx.getString(R.string.r3p_left_minutes, minutes)
    }

    /** The bars and the camera cut-out on the card's sides (the player hides the bars; a cut-out stays). */
    private fun measureInsets() {
        val cut = ViewCompat.getRootWindowInsets(host)?.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        insetEdge = (if (rtl) cut?.left else cut?.right) ?: 0
        insetTop = cut?.top ?: 0
    }

    // ── Compose ──

    /** The overlay: the dim (a tap closes) and the card at the end edge, sliding in and out. */
    @Composable
    private fun Overlay() {
        val transition = rememberTransition(shown, label = "drawer")
        val motion = MaterialTheme.motionScheme
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val instant = instantExit
        LaunchedEffect(Unit) {
            // The exit is over: nothing left on screen (no touches, no focus).
            snapshotFlow { !shown.targetState && !shown.currentState && shown.isIdle }.collect { done ->
                if (done) panel.gone()
            }
        }
        Box(Modifier.fillMaxSize()) {
            transition.AnimatedVisibility(
                visible = { it },
                enter = fadeIn(motion.defaultEffectsSpec()),
                exit = if (instant) ExitTransition.None else fadeOut(motion.fastEffectsSpec()),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(PANEL_SCRIM)
                        .pointerInput(Unit) { detectTapGestures { close() } },
                )
            }
            // The card's size comes from modifiers, not a BoxWithConstraints: inside one the card's
            // AnimatedVisibility was first composed during the first measure, after open() had
            // already started the transition, and it could stay at its slide-in start (the first
            // open showed only the dim).
            val density = LocalDensity.current
            val edge = with(density) { insetEdge.toDp() }
            val top = with(density) { insetTop.toDp() }
            transition.AnimatedVisibility(
                visible = { it },
                modifier = Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally(motion.defaultSpatialSpec()) { w -> if (rtl) -w else w },
                exit = if (instant) ExitTransition.None else slideOutHorizontally(motion.fastSpatialSpec()) { w -> if (rtl) -w else w },
            ) {
                // A floating card: a margin from the end edge (and the cut-out), the top and the
                // bottom, rounded on every corner. At most PANEL_SHARE of the slot, PANEL_MAX_DP wide.
                Surface(
                    modifier = Modifier
                        .padding(top = top + PANEL_MARGIN, bottom = PANEL_MARGIN, end = edge + PANEL_MARGIN)
                        .fillMaxWidth(PANEL_SHARE)
                        .widthIn(max = PANEL_MAX_DP.dp)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(PANEL_RADIUS),
                    color = panelContainerColor(),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    if (!dockedNow) {
                        DrawerContent(
                            Modifier
                                .fillMaxSize()
                                .panelFocusTrap(),
                        )
                    }
                }
            }
        }
    }

    /** The header and the rows (or the groups page): in the card, or on the tabletop deck. */
    @Composable
    private fun DrawerContent(modifier: Modifier) {
        BackHandler(enabled = groupsPage) { closeGroups() }
        // Focus asked for the field, the switch or the groups page: once they're composed and laid out.
        val ask = focusAsk
        LaunchedEffect(ask) {
            if (ask == null || ask.target == FOCUS_ROW) return@LaunchedEffect
            withFrameNanos { }
            withFrameNanos { }
            val r = when (ask.target) {
                FOCUS_FIELD -> fieldFocus
                FOCUS_CHIP -> chipFocus
                else -> groupFocus
            }
            runCatching { r.requestFocus() }
            if (focusAsk === ask) focusAsk = null
        }
        Column(modifier) {
            if (groupsPage) {
                GroupsPage()
            } else {
                // The kit's sheet title, as Sources, Episodes and More have it, on the panel's one
                // inset: under the handle on the deck's sheet, at the top of the floating card
                // (round 2 critics: a thin titleLarge on the deck, no title at all on the card).
                LumoraSheetTitle(
                    heading ?: stringResource(R.string.channels),
                    Modifier.padding(start = PANEL_INSET, end = PANEL_INSET, top = if (dockedNow) 4.dp else 20.dp, bottom = 4.dp),
                )
                val header = chipShown() || searchShown()
                // The title is above: the header and rows start close to it.
                if (header) Header(top = 6.dp)
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    // At rest the first row keeps the same air under the header as between rows.
                    Rows(top = 8.dp)
                    Note()
                }
            }
        }
    }

    /**
     * The group switch and the search field: side by side when the header is wide enough (the
     * switch at most [CHIP_SHARE] of it), else stacked, each on the full width (the 384dp cover
     * screen's card: side by side they cut to "All chann..." and "Name o...").
     */
    @Composable
    private fun Header(top: Dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, top = top, end = 16.dp, bottom = 8.dp)) {
            val chipMax = maxWidth * CHIP_SHARE
            val stacked = maxWidth < HEADER_ROW_MIN
            val chip = chipShown()
            val search = searchShown()
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The same compact, start-aligned pill as side by side (a filter that opens the
                    // groups page, never a full-width bar that reads as the primary action).
                    if (chip) GroupSwitch(Modifier)
                    if (search) SearchField(Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chip) {
                        GroupSwitch(Modifier.widthIn(max = chipMax))
                        if (search) Spacer(Modifier.width(8.dp))
                    }
                    if (search) SearchField(Modifier.weight(1f))
                }
            }
        }
    }

    /** The group switch: a tonal button with the group's name and a drop-down arrow (opens the groups page). */
    @Composable
    private fun GroupSwitch(modifier: Modifier) {
        val key = chipKey()
        val label = key?.let { k -> menu().firstOrNull { it.key == k }?.label } ?: stringResource(R.string.r3p_drawer_group)
        val groupDesc = stringResource(R.string.r3p_drawer_group)
        FilledTonalButton(
            onClick = { openGroups() },
            shapes = ButtonDefaults.shapes(),
            modifier = modifier
                .heightIn(min = 48.dp)
                .focusRequester(chipFocus)
                .semantics { contentDescription = "$groupDesc, $label" },
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
        ) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.padding(start = 2.dp))
        }
    }

    @Composable
    private fun SearchField(modifier: Modifier) {
        PanelSearchField(
            value = field,
            onValueChange = ::onField,
            placeholder = stringResource(R.string.r3p_drawer_search_hint),
            description = stringResource(R.string.r3p_drawer_search_desc),
            modifier = modifier
                .focusRequester(fieldFocus)
                .onFocusChanged { fieldFocused = it.isFocused },
            onSearch = ::onSearchAction,
        )
    }

    /** The rows (or placeholders in their shape while a list is on its way). */
    @Composable
    private fun Rows(top: Dp) {
        val density = LocalDensity.current
        val ime = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        // Docked on the deck the list ends at the screen's bottom edge: the last row scrolls clear
        // of the navigation bar's area (hidden in the player, but still where the gesture is).
        val nav = if (dockedNow) with(density) { WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp() } else 0.dp
        // The list's foot fades out over a real height (and over the gesture strip, docked): with
        // the top's 8dp there too, the last row was hard-cut through its plate, name and bar
        // (round 4 critics). The top keeps its small fade (a row at the top reads whole).
        val bottomFade = BOTTOM_FADE + nav
        val numberStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        val measurer = rememberTextMeasurer()
        val n = digits
        val numberWidth = remember(n, numberStyle, density) {
            with(density) { measurer.measure("0".repeat(n), numberStyle).size.width.toDp() } + 2.dp
        }
        // A scroll asked for (a new list, the channel on): once the rows are here.
        val scroll = scrollAsk
        LaunchedEffect(scroll) {
            if (scroll == null) return@LaunchedEffect
            if (scroll.mode == SCROLL_TOP) {
                listState.scrollToItem(0)
            } else {
                listState.scrollToItem(scroll.position)
                withFrameNanos { }
                // The channel on a little below the top, with the ones before it in view (at most
                // PLAYING_ROWS_ABOVE, a whole row at the top, never one cut in half under the edge),
                // and clear of the foot's fade with the next row under it: on a short list (the
                // deck, the cover's card) a fixed 120dp left it flush on the list's foot, with
                // nothing saying more channels follow (round 4 critics).
                val info = listState.layoutInfo
                val row = info.visibleItemsInfo.firstOrNull { it.index == scroll.position }?.size ?: 0
                val above = if (row > 0) {
                    // Item coordinates: 0 is under the list's top padding.
                    val room = info.viewportEndOffset - with(density) { bottomFade.roundToPx() }
                    (room / row - 1).coerceIn(0, PLAYING_ROWS_ABOVE)
                } else {
                    PLAYING_ROWS_ABOVE
                }
                listState.scrollToItem((scroll.position - above).coerceAtLeast(0))
            }
            if (scrollAsk === scroll) scrollAsk = null
        }
        // A row's focus asked for: once that row (or the first one shown) is laid out. Never from
        // inside a focus callback.
        val ask = focusAsk
        LaunchedEffect(ask) {
            if (ask == null || ask.target != FOCUS_ROW) return@LaunchedEffect
            var frames = 0
            var target = -1
            while (frames++ < FOCUS_WAIT_FRAMES) {
                withFrameNanos { }
                if (scrollAsk != null) continue
                val visible = listState.layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) {
                    if (frames > 2 && !loading) break else continue
                }
                target = visible.firstOrNull { it.index == ask.position }?.index ?: visible.first().index
                break
            }
            if (target >= 0 && !loading && rowCount() > 0) {
                focusRow = target
                withFrameNanos { }
                withFrameNanos { }
                runCatching { rowFocus.requestFocus() }
            } else if (searchShown()) {
                runCatching { fieldFocus.requestFocus() }
            }
            if (focusAsk === ask) focusAsk = null
        }
        val count = rowCount()
        val isLoading = loading
        LazyColumn(
            state = listState,
            // A row scrolled under the header (or past the panel's foot) fades into the panel:
            // the list never reads as clipped against the search field.
            // The top fade only as tall as the list's own top padding: a row scrolled to the top
            // reads whole (a 20dp fade greyed the first row out, as if it were disabled). The foot
            // has its own, taller one ([bottomFade]).
            modifier = Modifier.fillMaxSize().panelScrollEdges(listState, panelContainerColor(), height = top, bottomHeight = bottomFade),
            contentPadding = PaddingValues(start = LIST_SIDE, top = top, end = LIST_SIDE, bottom = 12.dp + maxOf(ime, nav)),
        ) {
            if (isLoading) {
                items(count, key = { "ph$it" }) { PlaceholderRow(numberWidth) }
            } else {
                val list = shownList
                val unique = uniqueIds
                items(count, key = { p ->
                    val i = listIndexAt(p)
                    val ch = list.getOrNull(i)
                    when {
                        ch == null -> "gone$p"
                        unique -> ch.id
                        else -> "p$i"
                    }
                }) { p ->
                    val i = listIndexAt(p)
                    val ch = list.getOrNull(i)
                    if (ch != null) ChannelRow(ch, i, p, numberWidth, numberStyle)
                }
            }
        }
    }

    /** One row: the number, the 56 x 40dp plate, then the name over what's on and its progress. */
    @Composable
    private fun ChannelRow(ch: ChannelEntity, i: Int, position: Int, numberWidth: Dp, numberStyle: androidx.compose.ui.text.TextStyle) {
        val cs = MaterialTheme.colorScheme
        val on = ch.id == playingId && ch.url == playingUrl
        @Suppress("UNUSED_VARIABLE") val tick = nowTick
        val p = nowPlaying.get(ch.tvgId)
        val now = System.currentTimeMillis()
        val key = shownKey
        val group = ch.groupTitle.takeIf { it.isNotBlank() && (key == ListKey.ALL || key == ListKey.FAVORITES) }
        val nowText = p?.let { nowLine(it.title, it.endMs - now) }
        val line = nowText ?: group
        val span = p?.let { it.endMs - it.startMs } ?: 0L
        val fraction = if (p != null && span > 0) ((now - p.startMs).toFloat() / span).coerceIn(0f, 1f) else 0f
        val named = stringResource(R.string.r3p_drawer_row_desc, i + 1, ch.name)
        val playing = stringResource(R.string.r3p_drawer_playing)
        val desc = listOfNotNull(named, nowText, playing.takeIf { on }).joinToString(", ")
        var focused by remember { mutableStateOf(false) }
        val shape = MaterialTheme.shapes.large
        // The row's press and focus light its plate.
        val press = remember { MutableInteractionSource() }
        // The channel on wears the kit's one "in use" fill and its ink (the group switch's chips,
        // the player's choice rows, the kit's ChoiceSheet), not secondaryContainer (round 4 critics).
        val (onFill, onInk) = panelSelected()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = ROW_MIN)
                .then(if (position == focusRow) Modifier.focusRequester(rowFocus) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .background(
                    when {
                        focused -> cs.surfaceContainerHighest
                        on -> onFill
                        else -> Color.Transparent
                    },
                )
                .then(if (focused) Modifier.border(2.dp, cs.primary, shape) else Modifier)
                .clickable(interactionSource = press, indication = ripple()) { pick(i) }
                .semantics(mergeDescendants = true) { contentDescription = desc }
                .padding(start = 8.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (i + 1).toString(),
                modifier = Modifier.width(numberWidth),
                style = numberStyle,
                color = if (on) onInk else cs.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
            ChannelPlate(ch, press, on, Modifier.padding(start = 10.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                // A long name steps down a little before it is cut (the 384dp cover screen's drawer:
                // "Sky Sports Main Event").
                val nameStyle = MaterialTheme.typography.titleMedium
                Text(
                    ch.name,
                    style = nameStyle,
                    color = if (on) onInk else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = NAME_MIN_SP,
                        maxFontSize = nameStyle.fontSize,
                        stepSize = 0.5.sp,
                    ),
                )
                // The line and the bar keep their room either way: every row is one height, and
                // nothing jumps when the guide answers. What's on: only the programme's name is
                // ever cut, the time left stays whole at the end.
                val lineStyle = MaterialTheme.typography.bodySmall
                // ONE Text: the programme's name, then " · 28m left" (an AnnotatedString, so an
                // ellipsis never leaves a gap before the time). The name is cut to leave the time
                // its room, measured once per name / time / width.
                BoxWithConstraints(
                    Modifier
                        .padding(top = 2.dp)
                        .alpha(if (line == null) 0f else if (p != null) 1f else GROUP_ALPHA),
                ) {
                    val text = if (p != null) {
                        val measurer = rememberTextMeasurer()
                        val left = " · " + leftLine(p.endMs - now)
                        val room = constraints.maxWidth
                        remember(p.title, left, room, lineStyle) {
                            nowAnnotated(measurer, p.title, left, lineStyle, room)
                        }
                    } else {
                        AnnotatedString(line.orEmpty())
                    }
                    Text(
                        text,
                        style = lineStyle,
                        // On the checked fill its ink at full strength (a quieter ink can fall
                        // under 4.5:1 on the lighter fills).
                        color = if (on) onInk else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .height(PROGRESS_H)
                        .alpha(if (p != null && span > 0) 1f else 0f),
                    // The M3E linear indicator like the player's timeline: the gap between the
                    // part gone and the track, and the stop dot at the programme's end.
                    // The track contrasts with the row under it: on the playing row (the checked
                    // fill) and the focused one, the row's own ink at a quarter; a container tone
                    // like the fill's hid how much is left on the row that matters most (round 1
                    // critics).
                    color = cs.primary,
                    trackColor = when {
                        focused -> cs.onSurface.copy(alpha = TRACK_ON_FILL)
                        on -> onInk.copy(alpha = TRACK_ON_FILL)
                        else -> cs.secondaryContainer
                    },
                    strokeCap = StrokeCap.Round,
                    gapSize = ProgressIndicatorDefaults.LinearIndicatorTrackGapSize,
                )
            }
        }
    }

    /**
     * "Sports Centre · 28m left" as one string: [title] ellipsized by hand so [left] always fits
     * whole within [room] px (Text's own ellipsis would cut the time first).
     */
    private fun nowAnnotated(
        measurer: androidx.compose.ui.text.TextMeasurer,
        title: String,
        left: String,
        style: androidx.compose.ui.text.TextStyle,
        room: Int,
    ): AnnotatedString {
        val whole = measurer.measure(title + left, style, maxLines = 1, softWrap = false)
        val name = if (room <= 0 || whole.size.width <= room) title else {
            val leftW = measurer.measure(left + "…", style, maxLines = 1, softWrap = false).size.width
            val fit = measurer.measure(
                title, style, maxLines = 1, softWrap = false,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = (room - leftW).coerceAtLeast(0)),
                overflow = TextOverflow.Clip,
            )
            val end = fit.getLineEnd(0, visibleEnd = true).coerceIn(0, title.length)
            // The last glyph that fits whole: step back over one that the clip cut through.
            var cut = end
            while (cut > 0 && fit.getBoundingBox(cut - 1).right > (room - leftW)) cut--
            title.substring(0, cut).trimEnd() + "…"
        }
        return androidx.compose.ui.text.buildAnnotatedString {
            append(name)
            append(left)
        }
    }

    /**
     * The logo on its plate (the kit's [LumoraLogoPlate]: LIGHT logos on a dark plate, DARK ones on a
     * light plate, the initials on the channel's own colour when there's none), with Lumora's glow
     * while its row is pressed or focused, and on the channel playing ([on]). The small halo: a plate
     * inside a row.
     */
    @Composable
    private fun ChannelPlate(ch: ChannelEntity, press: InteractionSource, on: Boolean, modifier: Modifier) {
        val shape = LumoraTileDefaults.PlateShape
        Box(modifier.lumoraGlow(shape, press, selected = on, halo = LumoraGlowDefaults.HaloSmall).clip(shape)) {
            LumoraLogoPlate(ch.logo, ch.name, DpSize(LOGO_W, LOGO_H), shape = shape)
        }
    }

    /** A row still on its way: the plate and two lines, the row's own size. */
    @Composable
    private fun PlaceholderRow(numberWidth: Dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = ROW_MIN)
                .padding(start = 8.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(numberWidth.coerceAtLeast(20.dp)))
            PanelSkeleton(Modifier.padding(start = 10.dp).size(LOGO_W, LOGO_H))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                PanelSkeleton(Modifier.size(132.dp, 12.dp))
                PanelSkeleton(Modifier.padding(top = 8.dp).size(92.dp, 10.dp))
            }
        }
    }

    /** The honest empty / error line where the rows would be, with at most one action. */
    @Composable
    private fun Note() {
        if (loading || rowCount() > 0) return
        val q = query
        when {
            failed -> NoteBody(stringResource(R.string.r3p_drawer_failed), null, stringResource(R.string.retry)) { shownKey?.let(::load) }
            q.isNotBlank() -> NoteBody(stringResource(R.string.r3p_drawer_no_match, q.trim()), null, stringResource(R.string.r3p_drawer_clear)) {
                resetQuery("")
                applyFilter(scrollTop = false)
                if (!host.isInTouchMode && searchShown()) focusAsk = FocusAsk(FOCUS_FIELD)
            }
            shownKey == ListKey.FAVORITES -> NoteBody(stringResource(R.string.r3p_drawer_no_favorites), stringResource(R.string.r3p_drawer_no_favorites_hint), null, null)
            else -> NoteBody(stringResource(R.string.r3p_drawer_empty), null, null, null)
        }
    }

    @Composable
    private fun NoteBody(title: String, hint: String?, action: String?, run: (() -> Unit)?) {
        val cs = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, top = 32.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, textAlign = TextAlign.Center)
            if (hint != null) {
                Text(
                    hint,
                    modifier = Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (action != null && run != null) {
                TextButton(onClick = run, modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) { Text(action) }
            }
        }
    }

    /**
     * The groups page (the switch's list, hundreds of groups in some playlists): Back at the top,
     * then every list with its count, the one shown as the kit's ChoiceSheet shows a pick (the
     * checked fill, the tick after the count). A pick is that group, back to the rows.
     */
    @Composable
    private fun GroupsPage() {
        val cs = MaterialTheme.colorScheme
        val (checkedFill, checkedInk) = panelSelected()
        val options = menu()
        val selected = chipKey()
        val at = options.indexOfFirst { it.key == selected }
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (at - 2).coerceAtLeast(0))
        val ime = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { closeGroups() }, modifier = Modifier.size(48.dp), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = cs.onSurface)
                }
                Text(
                    stringResource(R.string.r3p_drawer_group),
                    modifier = Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
            }
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxWidth().weight(1f).panelScrollEdges(state, panelContainerColor()),
                contentPadding = PaddingValues(start = LIST_SIDE, top = 4.dp, end = LIST_SIDE, bottom = 12.dp + ime),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(options, key = { keyOf(it.key) }) { o ->
                    val isOn = o.key == selected
                    val count = o.count
                    var focused by remember { mutableStateOf(false) }
                    val shape = MaterialTheme.shapes.large
                    ListItem(
                        selected = isOn,
                        onClick = {
                            groupsPage = false
                            pickGroup(o.key)
                            if (!host.isInTouchMode) focusAsk = FocusAsk(FOCUS_CHIP)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isOn || (at < 0 && o === options.first())) Modifier.focusRequester(groupFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (focused) Modifier.border(2.dp, cs.primary, shape) else Modifier),
                        trailingContent = if (count != null || isOn) {
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (count != null) {
                                        // The count in the row's quieter ink; on the checked row its own ink.
                                        Text(
                                            count.toString(),
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            color = if (isOn) checkedInk else cs.onSurfaceVariant,
                                        )
                                    }
                                    if (isOn) {
                                        if (count != null) Spacer(Modifier.width(12.dp))
                                        Icon(LumoraIcons.check, contentDescription = null, tint = checkedInk)
                                    }
                                }
                            }
                        } else null,
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            selectedContainerColor = checkedFill,
                            contentColor = cs.onSurface,
                            selectedContentColor = checkedInk,
                        ),
                    ) {
                        Text(o.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (groupsLoading && groups == null) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            LoadingIndicator(Modifier.size(40.dp))
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val PANEL_MAX_DP = 380
        /** At most this share of the slot's width (before the cut-out). */
        const val PANEL_SHARE = 0.8f
        val PANEL_RADIUS = 28.dp
        /** The card's margin from the end edge, the top and the bottom (it floats over the picture). */
        val PANEL_MARGIN = 12.dp
        /** The group switch: at most this share of the header; the search field takes the rest. */
        const val CHIP_SHARE = 0.46f
        /** Narrower than this the header stacks the switch over the field. */
        val HEADER_ROW_MIN = 340.dp
        /** The docked list's widest (the unfolded screen's deck): a reading width, centred. */
        val DOCK_MAX_W = 600.dp
        /** The docked sheet's top below the hinge (its rounded corners show over the deck). */
        val DOCK_TOP = 8.dp
        /** The smallest a long channel name steps down to before it is cut. */
        val NAME_MIN_SP = 13.sp
        const val GROUP_ALPHA = 0.72f
        val LIST_SIDE = 8.dp
        val ROW_MIN = 64.dp
        val LOGO_W = 56.dp
        val LOGO_H = 40.dp
        val PROGRESS_H = 4.dp
        /** The programme track's ink on a filled row (the playing or the focused one). */
        const val TRACK_ON_FILL = 0.24f
        /** At most this many whole rows above the channel on when it's scrolled into view. */
        const val PLAYING_ROWS_ABOVE = 2
        /** The list's foot fade (the gesture strip's height on top of it, docked). */
        val BOTTOM_FADE = 32.dp
        /** A list longer than this gets the search field even without groups (pasted links). */
        const val SEARCH_FROM = 12
        /** Up to this many channels are filtered at once; more go to a background thread. */
        const val SYNC_FILTER_MAX = 1500
        const val FILTER_DEBOUNCE_MS = 140L
        /** A group that takes longer than this to load shows placeholder rows meanwhile. */
        const val PLACEHOLDER_AFTER_MS = 150L
        const val PLACEHOLDER_ROWS = 6
        /** How long a row focus waits for the rows to be laid out (frames). */
        const val FOCUS_WAIT_FRAMES = 12
        const val SCROLL_KEEP = 0
        const val SCROLL_TOP = 1
        const val SCROLL_PLAYING = 2
        const val FOCUS_ROW = 0
        const val FOCUS_FIELD = 1
        const val FOCUS_CHIP = 2
        const val FOCUS_GROUP = 3
        const val KEY_FAVORITES = "fav"
        const val KEY_ALL = "all"
        const val KEY_GROUP = "g:"
    }
}

/**
 * The channel list's search (R3-06, P66), pure so it is unit-tested (R3PlayerTest): names folded
 * like every search in the app ([SearchText.fold]: case, accents, hyphens and Arabic letter forms
 * ignored), and a number meaning the channel at that place in the list.
 */
object ChannelFilter {

    /** A list's names folded once ([words]) and without their spaces ([compact]: "spider man" finds "Spider-Man"). */
    class Names(val words: Array<String>, val compact: Array<String>) {
        val size: Int get() = words.size
    }

    fun fold(names: List<String>): Names {
        val words = Array(names.size) { SearchText.fold(names[it]) }
        return Names(words, Array(words.size) { words[it].replace(" ", "") })
    }

    /**
     * The places in the list whose names [query] finds, best first: a number is the channel at
     * that place (the number the rows and the zap banner show) and comes first; then names that
     * start with the query, then a word that starts with it, then the rest that have it anywhere,
     * in list order inside each. A query that folds to nothing ("--") finds nothing.
     */
    fun match(names: Names, query: String): IntArray {
        val q = SearchText.fold(query)
        if (q.isEmpty()) return IntArray(0)
        val compactQ = q.replace(" ", "")
        val number = if (q.all { it in '0'..'9' }) q.toIntOrNull()?.minus(1)?.takeIf { it in 0 until names.size } else null
        val wordQ = " $q"
        val starts = ArrayList<Int>()
        val words = ArrayList<Int>()
        val inside = ArrayList<Int>()
        for (i in 0 until names.size) {
            if (i == number) continue
            val n = names.words[i]
            when {
                n.startsWith(q) -> starts += i
                n.contains(wordQ) -> words += i
                n.contains(q) || (compactQ.isNotEmpty() && names.compact[i].contains(compactQ)) -> inside += i
            }
        }
        val out = IntArray((if (number != null) 1 else 0) + starts.size + words.size + inside.size)
        var k = 0
        if (number != null) out[k++] = number
        for (i in starts) out[k++] = i
        for (i in words) out[k++] = i
        for (i in inside) out[k++] = i
        return out
    }
}
