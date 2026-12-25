@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class,
)

package com.fahadali.lumora.player

import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSheetTitle
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterIsInstance
import kotlin.math.roundToInt

/**
 * The player's panels (audio, subtitles, quality, speed, sleep timer, picture shape, More, Sources,
 * Episodes, …), Material 3 Expressive in Compose (M3E round 3). One panel at a time, in the player's
 * panel slot ([host], see [PanelHost]): a bottom sheet (one-handed reach), at most 640dp wide and
 * 60% of the slot's height (86% for Sources and Episodes; a drag up on its handle takes any page to
 * the full height); on a short screen (the folded phone on its side,
 * the picture's half on a table) it docks to the end edge at full height instead. The scheme is the
 * title's, dark ([PanelTheme]). Rows are M3E segmented list items (the current choice selected and
 * ticked), short choices a connected button group, speed a slider, toggles a switch. Picking a row
 * runs its action and closes the panel; a submenu takes the panel's place in it. Back / a tap
 * outside closes it, and [onClosed] always runs (the player brings its controls back).
 */
class PlayerSheet(
    private val host: FrameLayout,
    private val onOpened: () -> Unit = {},
    private val onClosed: () -> Unit = {},
) {
    private val ctx = host.context

    /**
     * Bumped every time the panel is given something new to show. An answer that comes in late (the
     * addons' subtitles) redraws only the content it was asked for, never a menu opened since.
     */
    var shownId = 0
        private set

    /** The app's look in its dark version (the player always is), for Views made over the player. */
    val darkContext: Context by lazy { dark(ctx) }

    // ── State (read by the panel's composition) ──

    /** Up (target) and how far its entrance / exit has got. */
    private val shown = MutableTransitionState(false)
    private var page by mutableStateOf<Page?>(null)
    /** Changes when new content makes its entrance (not for a redraw with what came in). */
    private var entrance by mutableIntStateOf(0)
    /** Docked to the end edge at full height (a short screen); decided when it opens. */
    private var docked by mutableStateOf(false)
    /**
     * The bottom sheet pulled up to the full height (a drag up on its handle, M3's expanded stop);
     * false: its usual cap. Every new page starts at the cap.
     */
    private var sheetExpanded by mutableStateOf(false)
    /** The bottom sheet's cap, its full height and its own height now (px, written by its layout; read by the handle's drag). */
    private var sheetCapPx = 0
    private var sheetFullPx = 0
    private var sheetCardPx = 0
    /** The live list's search field has a key's or the keyboard's focus (the keyboard goes on close). */
    private var typing by mutableStateOf(false)

    val isOpen: Boolean get() = shown.targetState

    /**
     * Where the picture's top edge is in the slot (px), when it is letterboxed inside it; null when
     * it fills the slot's height (Fill / Zoom, a portrait video, nothing playing). The bottom sheet
     * reads it so its top never stops just short of the picture: that left a thin stray band of art
     * over the sheet with black above it (round 2 critics, Episodes on the cover screen). Default: a
     * centred 16:9 picture (the player's usual shape); PlayerActivity gives the real frame.
     */
    var pictureTop: () -> Int? = {
        val w = host.width
        val h = host.height
        val pic = w * 9 / 16
        if (w > 0 && h > pic) (h - pic) / 2 else null
    }

    /** A page of the panel: its title, its filters (tabs / chips) and what's in it. */
    private class Page(
        val title: CharSequence,
        val filters: List<String>?,
        val filter: Int,
        val onFilter: ((Int) -> Unit)?,
        val body: Body,
    )

    private sealed interface Body
    private class ListBody(
        val rows: List<CharSequence>,
        val checked: Int,
        val dimmed: Set<Int>,
        val switches: Map<Int, Boolean>,
        val onPick: (Int) -> Unit,
    ) : Body
    private class MenuBody(val items: List<MenuItem>, val onPick: (Int) -> Unit) : Body
    private class ChoiceBody(val labels: List<CharSequence>, val checked: Int, val onPick: (Int) -> Unit) : Body
    private class SliderBody(
        val stops: List<String>,
        val index: Int,
        val onChange: (Int) -> Unit,
        val reset: Int?,
        val resetText: CharSequence?,
    ) : Body
    private class StepperBody(
        val value: () -> CharSequence,
        val hint: CharSequence,
        val steps: List<Pair<String, () -> Unit>>,
        val resetText: CharSequence,
        val onReset: () -> Unit,
    ) : Body
    private class MessageBody(val text: CharSequence) : Body
    private class LiveBody(val live: Live) : Body
    private class EpisodesBody(val list: EpisodeList) : Body
    private class DockBody(val content: @Composable () -> Unit) : Body

    /**
     * A list; [checked] >= 0 marks the current choice. Picking runs [onPick] and closes the panel.
     * [dimmed]: rows that only say something ("No subtitles in this video"): greyed, not pickable.
     * [switches]: rows that are a toggle (on / off), shown with a switch. A row "Label\nWhat it does"
     * shows its second line as supporting text. [animate] false: the same menu redrawn with what
     * came in (no second entrance, its scroll kept).
     */
    fun list(
        titleText: CharSequence,
        items: List<CharSequence>,
        checked: Int = -1,
        filters: List<String>? = null,
        filter: Int = 0,
        onFilter: ((Int) -> Unit)? = null,
        dimmed: Set<Int> = emptySet(),
        animate: Boolean = true,
        switches: Map<Int, Boolean> = emptyMap(),
        onPick: (Int) -> Unit,
    ) {
        show(titleText, filters, filter, onFilter, ListBody(items, checked, dimmed, switches) { i -> close(notify = false); onPick(i) }, animate)
    }

    // ── More (the actions that aren't in the row) ──

    /** One row of [menu]: its glyph (a Material Symbol), its name and, at its end, what's on ("30 min", "Fit"; null: nothing). */
    data class MenuItem(
        val icon: ImageVector,
        val label: CharSequence,
        val value: CharSequence? = null,
    )

    /**
     * The player's More: one row per action (its glyph, its name, its value at the end). Picking one
     * closes the panel and runs [onPick] with its place; what it opens takes the panel's place.
     */
    fun menu(titleText: CharSequence, items: List<MenuItem>, onPick: (Int) -> Unit) {
        show(titleText, null, 0, null, MenuBody(items) { i -> close(notify = false); onPick(i) })
    }

    /**
     * A few short choices side by side (Boost: Off / +15% / …): an M3E connected button group, the
     * current one checked. Picking one runs [onPick] and closes the panel.
     */
    fun choices(titleText: CharSequence, labels: List<CharSequence>, checked: Int, onPick: (Int) -> Unit) {
        show(titleText, null, 0, null, ChoiceBody(labels, checked) { i -> close(notify = false); onPick(i) })
    }

    /**
     * A value on a scale of [stops] (speed: 0.5× … 2×): an M3E slider that applies as it moves
     * ([onChange] with the stop), the value large above it. The panel stays until it's put away;
     * [reset] (with [resetText]) jumps back to the usual stop.
     */
    fun slider(
        titleText: CharSequence,
        stops: List<String>,
        index: Int,
        reset: Int? = null,
        resetText: CharSequence? = null,
        onChange: (Int) -> Unit,
    ) {
        show(titleText, null, 0, null, SliderBody(stops, index.coerceIn(0, (stops.size - 1).coerceAtLeast(0)), onChange, reset, resetText))
    }

    // ── Live lists (Sources: the addons answer one by one) ──

    /** One row of a [live] list. [key] is who it is across updates (a source: its StreamItem key). */
    data class LiveRow(
        val key: String,
        val text: CharSequence,
        val kind: RowKind = RowKind.ITEM,
        /** The one playing: selected, with the tick. */
        val checked: Boolean = false,
        /** A note's action, under it ("Try again"); null: the note only says something. */
        val action: CharSequence? = null,
        /** A source's words over its name, said as meta text ("4K · HDR · 5.1"); in priority order. */
        val badges: List<CharSequence> = emptyList(),
        val filename: String? = null,
    )

    enum class RowKind {
        /** A choice (a source). */
        ITEM,
        /** Does something to the list, in the accent ("3 more · Re-sort", "Show 4 hidden"). */
        ACTION,
        /** Says how it went, quietly ("2 addons didn't answer"), with an optional action. */
        NOTE,
        /** The shape of a row still on its way (nothing has answered yet). */
        PLACEHOLDER,
    }

    /** A chip of a [live] list: a filter, or an addon's state (asking, failed: tap to ask again). */
    data class LiveChip(
        val key: String,
        val label: CharSequence,
        val on: Boolean = false,
        val state: ChipState = ChipState.FILTER,
    )

    enum class ChipState {
        /** Narrows the list (an addon). */
        FILTER,
        /** Narrows the list another way (a quality): the same tonal chip, never outlined. */
        QUALITY,
        /** Still being asked: a loading indicator, not tappable. */
        ASKING,
        /** Didn't answer: a warning glyph; a tap asks it again. */
        FAILED,
        /** Answered with nothing: dimmed, not tappable. */
        EMPTY,
    }

    /** One way a [live] list can be ordered (its sort menu): a key and what it says. */
    data class SortChoice(val key: String, val label: CharSequence)

    /**
     * A [live] list's sort menu, the same one the title page's Sources sheet has at the end of its
     * search field: the [choices] (the one in use [current]), then [filtersLabel] (opens the filters).
     */
    class SortMenu(
        val description: CharSequence,
        val choices: List<SortChoice>,
        val current: () -> String,
        val onSort: (String) -> Unit,
        val filtersLabel: CharSequence? = null,
        val onFilters: (() -> Unit)? = null,
    )

    /** A list that fills in while it's open; see [live]. */
    inner class Live internal constructor(
        internal val onChip: (String) -> Unit,
        internal val onPick: (LiveRow) -> Boolean,
        internal val onQuery: (String) -> Unit,
        internal val onTouched: () -> Unit,
        internal val sort: SortMenu? = null,
    ) {
        /** Still the panel on screen (not closed, not replaced by another menu). */
        val isShowing get() = liveList === this && isOpen

        /** Closed without a pick (Back, a tap outside). */
        var onDismissed: (() -> Unit)? = null
        /** Off the screen, however it went (closed, picked, another menu in its place): stop asking. */
        var onGone: (() -> Unit)? = null

        internal var rows by mutableStateOf<List<LiveRow>>(emptyList())
        internal var status by mutableStateOf<CharSequence?>(null)
        internal var chips by mutableStateOf<List<LiveChip>>(emptyList())
        /** The search field is shown (once shown it stays). */
        internal var search by mutableStateOf(false)
        internal var query by mutableStateOf("")
        /** The last text handed to [onQuery]. */
        internal var sentQuery = ""
        /** A scroll the list owes: (row, a counter so the same row can be asked twice). */
        internal var scrollTo by mutableStateOf<Pair<Int, Int>?>(null)
        private var scrolls = 0
        private var scrolledToChecked = false
        private var ended = false
        internal var picked = false

        /**
         * [rows] in order (the host keeps their order while a finger is on them); [status] while
         * still filling ("Asking addons… (2 of 5)"); [chips] filters and addon states; [search]:
         * the search field above the list (once shown it stays); [toTop]: a new list, from its top.
         */
        fun update(
            rows: List<LiveRow>,
            status: CharSequence?,
            chips: List<LiveChip>,
            search: Boolean = false,
            toTop: Boolean = false,
        ) {
            if (liveList !== this) return
            this.status = status
            this.chips = chips
            if (search) this.search = true
            this.rows = rows
            if (toTop) scrollTo = 0 to ++scrolls
            // The one playing in view, once (later answers mustn't pull the list from under a thumb).
            val checked = rows.indexOfFirst { it.checked }
            if (!scrolledToChecked && checked > 0) {
                scrolledToChecked = true
                scrollTo = (checked - 1).coerceAtLeast(0) to ++scrolls
            }
        }

        internal fun pick(row: LiveRow) {
            if (row.kind == RowKind.PLACEHOLDER || (row.kind == RowKind.NOTE && row.action == null)) return
            if (liveList !== this || !isOpen) return
            if (onPick(row) && liveList === this) {
                picked = true
                close(notify = false)
            }
        }

        /** Once: [dismissed] when it closed with no pick. */
        internal fun end(dismissed: Boolean) {
            if (ended) return
            ended = true
            onGone?.invoke()
            if (dismissed) onDismissed?.invoke()
        }
    }

    private var liveList: Live? = null

    /** Another menu takes the live list's place: it's gone (not dismissed). */
    private fun leaveLive() {
        liveList?.end(dismissed = false)
        liveList = null
    }

    /**
     * Opens a [Live] list (empty until its first update). [onChip]: a chip's key was tapped;
     * [onPick]: a row was, it closes unless that returns false; [onQuery]: the search field's text
     * (after a short pause); [onTouched]: the first finger on the list (it should hold still);
     * [sort]: a sort / filters button at the end of the search field (the Sources sheet's layout).
     */
    fun live(
        titleText: CharSequence,
        onChip: (String) -> Unit,
        onPick: (LiveRow) -> Boolean,
        onQuery: (String) -> Unit = {},
        onTouched: () -> Unit = {},
        sort: SortMenu? = null,
    ): Live {
        leaveLive()
        val l = Live(onChip, onPick, onQuery, onTouched, sort)
        liveList = l
        show(titleText, null, 0, null, LiveBody(l))
        return l
    }

    // ── Episodes ──

    /** One row of [episodes]: "E3 · Title", what's been seen of it and when / how long, its still. */
    data class Episode(
        val title: CharSequence,
        /** "Watched · 42 min · 12 Oct", "12 min left · 12 Oct", "42 min · 12 Oct". */
        val detail: CharSequence?,
        val image: String?,
        /** How far in (0..1); 0 = not started. */
        val progress: Float,
        val watched: Boolean,
        /** Its synopsis (two lines), when known. */
        val synopsis: CharSequence? = null,
        /**
         * Hide spoilers: not seen yet, so its still is blurred (Android 12+; before that the host
         * passes the show's own art as [image]) and its synopsis isn't shown.
         */
        val secret: Boolean = false,
        /** The synopsis is on its way: its two lines are kept, so the row doesn't grow when it lands. */
        val pending: Boolean = false,
    )

    /** The episodes panel on screen: its rows can be filled in later ([update]). */
    inner class EpisodeList internal constructor(
        items: List<Episode>,
        internal val checked: Int,
        internal val longActions: ((Int) -> List<Pair<CharSequence, () -> Unit>>)?,
        internal val onPick: (Int) -> Unit,
    ) {
        internal var items by mutableStateOf(items)

        val isShowing get() = (page?.body as? EpisodesBody)?.list === this && isOpen

        /** The same rows with what came in (lengths, dates, synopses fade in; a tick changed). */
        fun update(items: List<Episode>) {
            this.items = items
        }
    }

    /**
     * A show's episodes, a season at a time ([filters]: its seasons, [filter] the one shown): each
     * episode's still, a watched tick or how far in, its length, air date and synopsis, the one
     * playing selected and scrolled into view. [longActions]: a long-press on a row offers these
     * (an M3 menu at the row).
     */
    fun episodes(
        titleText: CharSequence,
        items: List<Episode>,
        checked: Int,
        filters: List<String>?,
        filter: Int,
        onFilter: (Int) -> Unit,
        longActions: ((Int) -> List<Pair<CharSequence, () -> Unit>>)? = null,
        onPick: (Int) -> Unit,
    ): EpisodeList {
        val list = EpisodeList(items, checked, longActions) { i -> close(notify = false); onPick(i) }
        show(titleText, filters, filter, onFilter, EpisodesBody(list))
        return list
    }

    /**
     * A value nudged with buttons (subtitle sync): [value] shows it, [steps] change it (a connected
     * button group), the panel stays open while tapping; [hint] says which way is which.
     */
    fun stepper(
        titleText: CharSequence,
        value: () -> CharSequence,
        hint: CharSequence,
        steps: List<Pair<String, () -> Unit>>,
        resetText: CharSequence,
        onReset: () -> Unit,
    ) {
        show(titleText, null, 0, null, StepperBody(value, hint, steps, resetText, onReset))
    }

    /** Plain text (stream info, help), selectable. */
    /** How much of the film's foot a [dock] takes (px); 0: none is up (closed, or another page took its place). */
    var onDock: ((Int) -> Unit)? = null
    private var dockUp = false

    /** A dock along the film's foot that stays open until a tap over it or Back: nothing dims the film, so what it changes is seen on it. */
    fun dock(titleText: CharSequence, heightDp: Float? = null, content: @Composable () -> Unit) {
        dockFixedDp = heightDp
        show(titleText, null, 0, null, DockBody(content))
        dockUp = true
        onDock?.invoke(((dockHeightDp(slotHeightDp()) + DOCK_EDGE_DP) * ctx.resources.displayMetrics.density).toInt())
    }

    /** The dock's own height (dp); null: the usual share of the film. */
    private var dockFixedDp by mutableStateOf<Float?>(null)

    private fun dockHeightDp(slot: Float): Float = dockFixedDp ?: (slot * 0.6f).coerceIn(200f, 320f)

    private fun undock() {
        if (!dockUp) return
        dockUp = false
        onDock?.invoke(0)
    }

    fun message(titleText: CharSequence, text: CharSequence) {
        show(titleText, null, 0, null, MessageBody(text))
    }

    // ── Up and away ──

    private fun show(
        title: CharSequence,
        filters: List<String>?,
        filter: Int,
        onFilter: ((Int) -> Unit)?,
        body: Body,
        animate: Boolean = true,
    ) {
        if (body !is LiveBody) leaveLive()
        if (body !is DockBody) undock()
        shownId++
        if (animate) entrance++
        page = Page(title, filters?.takeIf { it.size > 1 }, filter, onFilter, body)
        // Up, or still going away (a pick that opens a submenu): it changes in place.
        val reuse = shown.targetState || shown.currentState
        // A new page (or a fresh open) starts at the sheet's usual cap; a redraw keeps it pulled up.
        if (animate || !reuse) sheetExpanded = false
        if (!reuse) {
            docked = slotHeightDp() < DOCK_BELOW_DP
            onOpened()
        }
        shown.targetState = true
        panel.open()
    }

    fun close(notify: Boolean = true) {
        if (!shown.targetState) return
        shown.targetState = false
        undock()
        if (typing) {
            typing = false
            ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(host.windowToken, 0)
        }
        panel.closing(restore = true)
        // A live list (Sources) is over: picked, or put away without a pick.
        liveList?.let { it.end(dismissed = !it.picked) }
        // Always tell the host (even after a pick): it brings the controls back unless another
        // panel opened straight away.
        onClosed()
    }

    private fun slotHeightDp(): Float {
        val dm = ctx.resources.displayMetrics
        return (host.height.takeIf { it > 0 } ?: dm.heightPixels) / dm.density
    }

    /** Made on the first open (it composes as soon as it's in the slot: after every field above). */
    private val panel: PanelHost by lazy { PanelHost(host) { Panel() } }

    // ── The panel ──

    @Composable
    private fun Panel() {
        val gone = shown.isIdle && !shown.currentState && !shown.targetState
        LaunchedEffect(gone) { if (gone) panel.gone() }
        val p = page ?: return
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(visibleState = shown, enter = EnterTransition.None, exit = ExitTransition.None) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .animateEnterExit(enter = fadeIn(motion.defaultEffectsSpec()), exit = fadeOut(motion.fastEffectsSpec()))
                        // The modal scrim: the picture behind a panel is dimmed clearly (the drawer's
                        // 40% left a bright picture fighting the sheet, round 3 critics).
                        .background(if (p.body is DockBody) Color.Transparent else SHEET_SCRIM)
                        .pointerInput(Unit) { detectTapGestures { close() } },
                )
                val density = LocalDensity.current
                val dir = LocalLayoutDirection.current
                val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                val top = with(density) { safe.getTop(density).toDp() }
                val end = with(density) {
                    (if (dir == LayoutDirection.Rtl) safe.getLeft(density, dir) else safe.getRight(density, dir)).toDp()
                }
                // The keyboard (the search field): the card moves up out of its way. The root's own
                // bottom padding (the tabletop deck) is already below the slot.
                val rootPad = (host.parent as? android.view.View)?.paddingBottom ?: 0
                val ime = WindowInsets.ime.getBottom(density) - rootPad
                val bottom = with(density) { maxOf(safe.getBottom(density), ime).toDp() }
                val w = maxWidth
                val h = maxHeight
                val dock = p.body as? DockBody
                if (dock != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 12.dp, end = 12.dp + end, bottom = DOCK_EDGE_DP.dp)
                            .fillMaxWidth()
                            .height(dockHeightDp(h.value).dp)
                            .animateEnterExit(
                                enter = slideInVertically(motion.defaultSpatialSpec()) { it * 2 },
                                exit = slideOutVertically(motion.fastSpatialSpec()) { it * 2 },
                            )
                            .panelFocusTrap(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = panelContainerColor(),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) { dock.content() }
                } else if (docked) {
                    // A short screen: the end edge, full height (60% of 384dp left room for three rows).
                    val width = minOf(PANEL_MAX_W, w / 2).coerceAtLeast(minOf(DOCK_MIN_W, w - 24.dp))
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 12.dp + top, bottom = 12.dp + bottom, end = 12.dp + end)
                            .animateEnterExit(
                                enter = slideInHorizontally(motion.defaultSpatialSpec()) { if (dir == LayoutDirection.Rtl) -it * 2 else it * 2 },
                                exit = slideOutHorizontally(motion.fastSpatialSpec()) { if (dir == LayoutDirection.Rtl) -it * 2 else it * 2 },
                            ),
                    ) { Card(p, width, (h - 24.dp - top - bottom).coerceAtLeast(120.dp), fill = true) }
                } else {
                    // An M3 bottom sheet: seated on the bottom edge, full width (at most the sheet's
                    // 640dp), opaque, a drag handle on top (a drag down closes it, a drag up pulls a
                    // long page to the full height: [SheetHandle]). The nav bar's
                    // inset pads its content; the keyboard lifts the whole sheet instead.
                    // The player is immersive (the bars hidden, so systemBars reads 0 at the bottom):
                    // the gesture bar's strip is still there, so its height ignoring visibility pads
                    // the last row clear of it (round 1 critics: "Picture shape" sat ~14dp from the edge).
                    val navStrip = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
                    val safeBottom = with(density) { maxOf(safe.getBottom(density), navStrip).toDp() }
                    val imeDp = with(density) { ime.coerceAtLeast(0).toDp() }
                    val lift = if (imeDp > safeBottom) imeDp else 0.dp
                    val inner = if (imeDp > safeBottom) 0.dp else safeBottom
                    val width = minOf(w, SHEET_MAX_W)
                    val ceiling = h - top - lift - 8.dp
                    // The long lists you pick from (Sources, Episodes) open tall: at 60% the handle,
                    // title, search field and chips left room for one source and a half unfolded,
                    // two and a half on the cover (round 4 critics). Short pages wrap their content
                    // either way; a drag up on the handle takes any page to the full height.
                    val share = if (p.body is LiveBody || p.body is EpisodesBody) SHEET_TALL_SHARE else SHEET_SHARE
                    var maxH = minOf(h * share + inner, ceiling).coerceAtLeast(180.dp)
                    // A letterboxed picture whose top would show only as a sliver over the sheet:
                    // the sheet (when its content is that tall) reaches the picture's top instead,
                    // so what's above it is one even dimmed player, not a stray band of art.
                    val picTop = pictureTop()?.let { with(density) { it.toDp() } }
                    if (picTop != null && picTop > top) {
                        val sliver = (h - lift - maxH) - picTop
                        if (sliver > 0.dp && sliver < PICTURE_SLIVER) maxH = minOf(h - lift - picTop, ceiling)
                    }
                    LaunchedEffect(shown.targetState) {
                        if (shown.targetState) {
                            sheetDrag.snapTo(0f)
                            sheetGrow.snapTo(if (sheetExpanded) 1f else 0f)
                        }
                    }
                    // Pulled up / back to the cap: the height follows on the motion scheme's spring
                    // (read in the card's layout: a relayout per frame, no recomposition).
                    val growSpec = motion.defaultSpatialSpec<Float>()
                    LaunchedEffect(sheetExpanded) { sheetGrow.animateTo(if (sheetExpanded) 1f else 0f, growSpec) }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = lift)
                            .offset { IntOffset(0, sheetDrag.value.roundToInt()) }
                            .animateEnterExit(
                                enter = slideInVertically(motion.defaultSpatialSpec()) { it },
                                exit = slideOutVertically(motion.fastSpatialSpec()) { it },
                            ),
                    ) { Card(p, width, maxH, fill = false, sheetInset = inner, fullHeight = ceiling.coerceAtLeast(maxH)) }
                }
            }
        }
    }

    /** How far a drag on the bottom sheet's handle has pulled it down (px); 0 at rest. */
    private val sheetDrag = Animatable(0f)

    /** How far the bottom sheet has grown from its cap to its full height (0..1, [sheetExpanded]'s spring). */
    private val sheetGrow = Animatable(0f)

    /** The bottom sheet holds more than its cap shows, and has room to grow: a drag up on the handle expands it. */
    private fun sheetCanGrow(): Boolean = sheetCardPx >= sheetCapPx - 1 && sheetFullPx > sheetCapPx + 1

    /**
     * The card: the title, its filters, then the page's own content. [sheetInset] non-null: it is
     * the bottom sheet (top corners only, the drag handle, its content padded by that much for the
     * nav bar); null: the docked side panel (round all over). The bottom sheet is at most
     * [maxHeight] (its cap), up to [fullHeight] while pulled up ([sheetGrow]).
     */
    @Composable
    private fun Card(p: Page, width: Dp, maxHeight: Dp, fill: Boolean, sheetInset: Dp? = null, fullHeight: Dp = maxHeight) {
        val sheet = sheetInset != null
        val large = MaterialTheme.shapes.extraLarge
        Surface(
            modifier = Modifier
                .width(width)
                .then(
                    if (sheet) {
                        Modifier.layout { m, c ->
                            val cap = maxHeight.roundToPx()
                            val full = fullHeight.roundToPx().coerceAtLeast(cap)
                            val grown = (cap + (full - cap) * sheetGrow.value).roundToInt()
                            val max = grown.coerceIn(c.minHeight, c.maxHeight)
                            val placeable = m.measure(c.copy(maxHeight = max))
                            sheetCapPx = cap
                            sheetFullPx = full
                            sheetCardPx = placeable.height
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                    } else {
                        Modifier.heightIn(max = maxHeight)
                    },
                )
                .then(if (fill) Modifier.fillMaxHeight() else Modifier)
                .panelFocusTrap(),
            shape = if (sheet) large.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize) else large,
            color = panelContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                Modifier
                    .padding(bottom = 10.dp + (sheetInset ?: 0.dp))
                    .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
            ) {
                if (sheet) SheetHandle()
                // The kit's sheet title (sheetTitle: headlineSmall on the header face, a heading,
                // two lines at most), as ChoiceSheet, the dialogs and the long-press sheets have it,
                // on the panel's one inset.
                val titleMod = Modifier.padding(start = PANEL_INSET, end = PANEL_INSET, top = if (sheet) 4.dp else 20.dp, bottom = 10.dp)
                val live = (p.body as? LiveBody)?.live
                if (live == null) {
                    LumoraSheetTitle(p.title.toString(), titleMod)
                } else if (docked) {
                    // Held sideways every line counts (one source and a sliver of the next fitted):
                    // the search sits on the title's line, how the asking goes under the list.
                    Row(
                        Modifier.fillMaxWidth().padding(start = PANEL_INSET, end = PANEL_INSET, top = 12.dp, bottom = 6.dp).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LumoraSheetTitle(p.title.toString())
                        Spacer(Modifier.width(16.dp))
                        LiveSearch(live, Modifier.weight(1f))
                    }
                } else {
                    // A live list says how the asking goes at the title's end ("Asking addons… (3
                    // of 5)"), not on a line of its own: that line cost the sources a third of a
                    // row, and the list jumped up when it went (round 4 critics).
                    Row(
                        titleMod.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LumoraSheetTitle(p.title.toString())
                        Spacer(Modifier.width(12.dp))
                        LiveStatus(live, Modifier.weight(1f, fill = false))
                    }
                }
                p.filters?.let { Filters(it, p.filter, p.onFilter) }
                val e = entrance
                when (val b = p.body) {
                    is ListBody -> ListRows(b, e)
                    is MenuBody -> MenuRows(b, e)
                    is ChoiceBody -> ChoiceRow(b, e)
                    is SliderBody -> key(e) { SliderRow(b) }
                    is StepperBody -> key(e) { StepperRows(b) }
                    is MessageBody -> MessageText(b)
                    is LiveBody -> key(b.live) { LiveList(b.live) }
                    is EpisodesBody -> key(b.list) { EpisodeRows(b.list, e) }
                    // Drawn on its own, over the foot of the film.
                    is DockBody -> Unit
                }
            }
        }
    }

    // ── Pieces ──

    /**
     * The bottom sheet's M3 drag handle, the full width of the sheet to grab, with M3's two stops:
     * a drag up (past [SHEET_EXPAND_PULL], or a fling up) pulls a sheet that holds more than its cap
     * shows up to the full height ([sheetExpanded]); a drag down moves the sheet with the finger, and
     * past [SHEET_DISMISS] (or a fling) takes a pulled-up sheet back to its cap, else (or after a long
     * drag) closes it; short of that it springs back.
     */
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    private fun SheetHandle() {
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val dismissPx = with(density) { SHEET_DISMISS.toPx() }
        val expandPx = with(density) { SHEET_EXPAND_PULL.toPx() }
        // The gesture's travel (px): down (> 0) is the sheet's offset under the finger; up (< 0)
        // pulls it to the full height once it passes expandPx (at once, while the finger moves).
        val travel = remember { floatArrayOf(0f) }
        val drag = rememberDraggableState { d ->
            travel[0] += d
            val t = travel[0]
            if (t < -expandPx && !sheetExpanded && sheetCanGrow()) sheetExpanded = true
            scope.launch { sheetDrag.snapTo(t.coerceAtLeast(0f)) }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .draggable(
                    state = drag,
                    orientation = Orientation.Vertical,
                    onDragStarted = { travel[0] = sheetDrag.value },
                    onDragStopped = { velocity ->
                        val down = sheetDrag.value
                        when {
                            velocity < -SHEET_FLING && down <= 0f -> if (!sheetExpanded && sheetCanGrow()) sheetExpanded = true
                            down > dismissPx || velocity > SHEET_FLING -> {
                                // Pulled up, it goes back to its cap first (when that is shorter);
                                // a drag past the cap's own edge closes it outright.
                                val step = sheetCardPx - sheetCapPx
                                if (sheetExpanded && step > 1 && down < step + dismissPx) {
                                    sheetExpanded = false
                                    sheetDrag.animateTo(0f, spring)
                                } else {
                                    close()
                                }
                            }
                            else -> sheetDrag.animateTo(0f, spring)
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) { BottomSheetDefaults.DragHandle() }
    }

    /**
     * The page's filters: two or three short ones are tabs (an M3E connected button group, the one
     * shown checked); more (a show's seasons) are a row of filter chips, the one shown in view.
     */
    @Composable
    private fun Filters(filters: List<String>, at: Int, onFilter: ((Int) -> Unit)?) {
        val tabs = filters.size <= 3 && filters.all { it.length <= TAB_MAX_CHARS }
        if (tabs) {
            Row(
                Modifier.fillMaxWidth().padding(start = PANEL_INSET, end = PANEL_INSET, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                filters.forEachIndexed { i, label ->
                    ToggleButton(
                        checked = i == at,
                        onCheckedChange = { onFilter?.invoke(i) },
                        shapes = connectedShapes(i, filters.size),
                        modifier = Modifier.weight(1f).semantics { role = Role.Tab },
                    ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        } else {
            val state = rememberLazyListState(initialFirstVisibleItemIndex = (at - 1).coerceAtLeast(0))
            LazyRow(
                state = state,
                contentPadding = PaddingValues(horizontal = PANEL_INSET),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                itemsIndexed(filters) { i, label ->
                    LumoraFilterChip(selected = i == at, onClick = { onFilter?.invoke(i) }, label = label)
                }
            }
        }
    }

    @Composable
    private fun connectedShapes(i: Int, count: Int): ToggleButtonShapes = when {
        count == 1 -> ToggleButtonDefaults.shapesFor(48.dp)
        i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        i == count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
    }

    /**
     * The rows' colours on the panel: a container a step up from it; the choice in use in the kit's
     * one checked fill ([panelSelected]), as the chip above it and the kit's ChoiceSheet rows.
     */
    @Composable
    private fun rowColors(): ListItemColors {
        val cs = MaterialTheme.colorScheme
        val (fill, ink) = panelSelected()
        return ListItemDefaults.segmentedColors(
            containerColor = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            supportingContentColor = cs.onSurfaceVariant,
            selectedContainerColor = fill,
            selectedContentColor = ink,
            // The chosen row's words at full strength (a muted ink on the container read poorly).
            selectedSupportingContentColor = ink,
            selectedTrailingContentColor = ink,
            selectedLeadingContentColor = ink,
            selectedOverlineContentColor = ink,
        )
    }

    /** The list's scroll: from its top for a new page, with the current choice in view; kept for a redraw. */
    @Composable
    private fun rememberPageList(entrance: Int, checked: Int): LazyListState {
        val state = remember(entrance) { LazyListState((checked - 1).coerceAtLeast(0)) }
        return state
    }

    /**
     * With keys in use, focus to [requester] once its row is laid out (a frame after the page is up);
     * never from inside a focus callback.
     */
    @Composable
    private fun FocusOnEntrance(entrance: Int, requester: FocusRequester) {
        val keys = keysInUse()
        LaunchedEffect(entrance, keys) {
            if (!keys) return@LaunchedEffect
            delay(FOCUS_AFTER_MS)
            runCatching { requester.requestFocus() }
        }
    }

    @Composable
    private fun ColumnScope.ListRows(b: ListBody, entrance: Int) {
        val state = rememberPageList(entrance, b.checked)
        val focus = remember(entrance) { FocusRequester() }
        val target = if (b.checked in b.rows.indices && b.checked !in b.dimmed) b.checked else b.rows.indices.firstOrNull { it !in b.dimmed } ?: -1
        FocusOnEntrance(entrance, focus)
        val risen = remember(entrance) { HashSet<Int>() }
        LazyColumn(
            state = state,
            // Rows cut by the header (the filters) or the panel's edge fade out (more this way).
            modifier = Modifier.weight(1f, fill = false).panelScrollEdges(state, panelContainerColor()),
            contentPadding = PaddingValues(start = PANEL_INSET, end = PANEL_INSET, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(b.rows) { i, label ->
                val (head, sub) = split(label)
                val enabled = i !in b.dimmed
                val sw = b.switches[i]
                // The kit's choice row (ChoiceSheet): the picked one rounded all over in the checked
                // fill, with the tick (round 4 critics: kept group corners and secondaryContainer
                // read as another system beside the guide's, the categories' and the groups' sheets).
                SegmentedListItem(
                    selected = i == b.checked,
                    onClick = { b.onPick(i) },
                    shapes = ListItemDefaults.segmentedShapes(index = i, count = b.rows.size),
                    enabled = enabled,
                    modifier = Modifier
                        .riseIn(i, risen)
                        .then(if (i == target) Modifier.focusRequester(focus) else Modifier),
                    supportingContent = sub?.let { s -> { Text(s) } },
                    trailingContent = when {
                        sw != null -> { { com.fahadali.lumora.ui.m3e.settings.SettingsSwitch(checked = sw) } }
                        i == b.checked -> { { Icon(LumoraIcons.check, contentDescription = null) } }
                        else -> null
                    },
                    colors = rowColors(),
                ) { Text(head, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            }
        }
    }

    @Composable
    private fun ColumnScope.MenuRows(b: MenuBody, entrance: Int) {
        val state = rememberPageList(entrance, 0)
        val focus = remember(entrance) { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        val risen = remember(entrance) { HashSet<Int>() }
        LazyColumn(
            state = state,
            // Rows cut by the header (the filters) or the panel's edge fade out (more this way).
            modifier = Modifier.weight(1f, fill = false).panelScrollEdges(state, panelContainerColor()),
            contentPadding = PaddingValues(start = PANEL_INSET, end = PANEL_INSET, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(b.items) { i, item ->
                SegmentedListItem(
                    onClick = { b.onPick(i) },
                    shapes = ListItemDefaults.segmentedShapes(index = i, count = b.items.size),
                    modifier = Modifier
                        .riseIn(i, risen)
                        .then(if (i == 0) Modifier.focusRequester(focus) else Modifier)
                        .semantics {
                            contentDescription = if (item.value.isNullOrEmpty()) item.label.toString() else "${item.label}, ${item.value}"
                        },
                    leadingContent = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(24.dp)) },
                    trailingContent = item.value?.takeIf { it.isNotEmpty() }?.let { v ->
                        {
                            Text(
                                v.toString(),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = MENU_VALUE_MAX),
                            )
                        }
                    },
                    colors = rowColors(),
                ) { Text(item.label.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }

    @Composable
    private fun ChoiceRow(b: ChoiceBody, entrance: Int) {
        val focus = remember(entrance) { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PANEL_INSET, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            b.labels.forEachIndexed { i, label ->
                ToggleButton(
                    checked = i == b.checked,
                    onCheckedChange = { b.onPick(i) },
                    shapes = connectedShapes(i, b.labels.size),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .then(if (i == b.checked.coerceAtLeast(0)) Modifier.focusRequester(focus) else Modifier),
                ) {
                    Text(
                        label.toString(),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    @Composable
    private fun SliderRow(b: SliderBody) {
        var at by remember { mutableIntStateOf(b.index) }
        val focus = remember { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        val last = (b.stops.size - 1).coerceAtLeast(1)
        Column(Modifier.fillMaxWidth().padding(horizontal = PANEL_INSET)) {
            Text(
                b.stops.getOrElse(at) { "" },
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            )
            Slider(
                value = at.toFloat(),
                onValueChange = { v ->
                    val n = v.roundToInt().coerceIn(0, last)
                    if (n != at) {
                        at = n
                        b.onChange(n)
                    }
                },
                valueRange = 0f..last.toFloat(),
                steps = (b.stops.size - 2).coerceAtLeast(0),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(b.stops.firstOrNull().orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(b.stops.lastOrNull().orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val reset = b.reset
            if (reset != null && b.resetText != null) {
                TextButton(
                    onClick = {
                        if (at != reset) {
                            at = reset
                            b.onChange(reset)
                        }
                    },
                    enabled = at != reset,
                    modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
                    shapes = ButtonDefaults.shapes(),
                ) { Text(b.resetText.toString()) }
            }
        }
    }

    @Composable
    private fun StepperRows(b: StepperBody) {
        var tick by remember { mutableIntStateOf(0) }
        val focus = remember { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        val shownValue = remember(tick) { b.value().toString() }
        Column(Modifier.fillMaxWidth()) {
            Text(
                shownValue,
                style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = PANEL_INSET, vertical = 4.dp),
            )
            Text(
                b.hint.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(start = PANEL_INSET, end = PANEL_INSET, top = 2.dp, bottom = 14.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PANEL_INSET),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                b.steps.forEachIndexed { i, (label, act) ->
                    ToggleButton(
                        checked = false,
                        onCheckedChange = {
                            act()
                            tick++
                        },
                        shapes = connectedShapes(i, b.steps.size),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .then(if (i == b.steps.size / 2) Modifier.focusRequester(focus) else Modifier),
                    ) { Text(label, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1) }
                }
            }
            SegmentedListItem(
                onClick = {
                    b.onReset()
                    tick++
                },
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                modifier = Modifier.padding(start = PANEL_INSET, end = PANEL_INSET, top = 12.dp),
                colors = rowColors(),
            ) { Text(b.resetText.toString()) }
        }
    }

    @Composable
    private fun ColumnScope.MessageText(b: MessageBody) {
        SelectionContainer(Modifier.weight(1f, fill = false)) {
            Text(
                b.text.toString(),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = PANEL_INSET, end = PANEL_INSET, top = 2.dp, bottom = 12.dp),
            )
        }
    }

    // ── The live list ──

    @Composable
    private fun ColumnScope.LiveList(l: Live) {
        val cs = MaterialTheme.colorScheme
        val state = rememberLazyListState()
        val req = l.scrollTo
        LaunchedEffect(req) { req?.let { (row, _) -> state.scrollToItem(row) } }
        // A finger on the list (about to tap a row, or dragging it): it holds still from now on.
        LaunchedEffect(state) {
            state.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().collect { touched(l) }
        }
        // Typing pauses this long before the list is filtered again.
        LaunchedEffect(l.query) {
            if (l.query == l.sentQuery) return@LaunchedEffect
            delay(SEARCH_DEBOUNCE_MS)
            l.sentQuery = l.query
            if (l.isShowing) l.onQuery(l.query)
        }
        val focus = remember(l) { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        // How the asking goes ("Asking addons… (3 of 5)") is at the title's end ([LiveStatus]).
        // The Sources sheet's order: the search field (sort / filters at its end), then the chips.
        AnimatedVisibility(
            !docked && (l.search || l.sort != null),
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(),
        ) {
            LiveSearch(l, Modifier.fillMaxWidth().padding(start = PANEL_INSET, end = PANEL_INSET, bottom = 8.dp))
        }
        AnimatedVisibility(
            // Sideways with the keyboard up, what is left goes to the results.
            l.chips.isNotEmpty() && !(docked && typing),
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(),
        ) { LiveChips(l) }
        // The list's own actions ("3 more · Re-sort", "Show 4 hidden") are pinned under the list,
        // always whole: as the list's last item the pill sat half cut by the list's end (round 4).
        val rows = l.rows.filter { it.kind != RowKind.ACTION }
        val actions = l.rows.filter { it.kind == RowKind.ACTION }
        val risen = remember(l) { HashSet<Int>() }
        val firstPick = rows.indexOfFirst { it.checked }.takeIf { it >= 0 } ?: rows.indexOfFirst { it.kind == RowKind.ITEM }
        LazyColumn(
            state = state,
            modifier = Modifier
                .weight(1f, fill = false)
                .panelScrollEdges(state, panelContainerColor())
                .pointerInput(l) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touched(l)
                    }
                },
            // The last row (or "Show 4 hidden") ends clear of the panel's foot, not on its edge.
            contentPadding = PaddingValues(start = PANEL_INSET, end = PANEL_INSET, bottom = 12.dp),
        ) {
            itemsIndexed(rows, key = { _, r -> r.key }, contentType = { _, r -> r.kind }) { i, r ->
                val grouped = r.kind == RowKind.ITEM || r.kind == RowKind.PLACEHOLDER
                val prevGrouped = rows.getOrNull(i - 1)?.let { it.kind == RowKind.ITEM || it.kind == RowKind.PLACEHOLDER } == true
                val nextGrouped = rows.getOrNull(i + 1)?.let { it.kind == RowKind.ITEM || it.kind == RowKind.PLACEHOLDER } == true
                val mod = Modifier
                    .animateItem()
                    .riseIn(i, risen)
                    .padding(top = if (grouped && prevGrouped) ListItemDefaults.SegmentedGap else 0.dp)
                    .then(if (i == firstPick) Modifier.focusRequester(focus) else Modifier)
                when (r.kind) {
                    RowKind.ITEM -> SourceRow(l, r, groupShapes(prevGrouped, nextGrouped), mod)
                    RowKind.PLACEHOLDER -> Box(
                        mod
                            .fillMaxWidth()
                            .clip(groupShapes(prevGrouped, nextGrouped).shape)
                            .background(cs.surfaceContainerHigh),
                    ) { PanelSkeletonRow() }
                    RowKind.ACTION -> Unit
                    // A note's words on the panel's edge (the title's), not inside a card.
                    RowKind.NOTE -> Column(mod.fillMaxWidth().padding(end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(r.text.toString(), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        r.action?.let { a ->
                            TextButton(onClick = { l.pick(r) }, contentPadding = PaddingValues(horizontal = 0.dp), shapes = ButtonDefaults.shapes()) { Text(a.toString()) }
                        }
                    }
                }
            }
        }
        if (!(docked && typing) && (actions.isNotEmpty() || (docked && l.status != null))) {
            // "3 more · Re-sort": an M3E tonal button of its own size (its shape squishes on press),
            // centred under the list. A TextButton in the palette's primary read as dim, disabled
            // text (round 3 critics).
            Row(
                // Clear of the list's last row and its edge fade (at 4dp the pill read as sitting on
                // the third source's stats, round 2 critics).
                Modifier.fillMaxWidth().padding(start = PANEL_INSET, end = PANEL_INSET, top = if (docked) 4.dp else 12.dp, bottom = if (docked) 0.dp else 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (docked) Box(Modifier.weight(1f)) { LiveStatus(l, Modifier) }
                actions.forEach { r ->
                    key(r.key) {
                        FilledTonalButton(
                            onClick = { l.pick(r) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 48.dp).weight(1f, fill = false),
                            contentPadding = PaddingValues(start = 16.dp, end = 20.dp),
                        ) {
                            Icon(LumoraIcons.sort, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                r.text.toString(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    /** The search field, and the sort / filters button at its end. */
    @Composable
    private fun LiveSearch(l: Live, modifier: Modifier) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (l.search) {
                PanelSearchField(
                    value = l.query,
                    onValueChange = { l.query = it },
                    placeholder = stringResource(R.string.w3pb_sources_search_hint),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { typing = it.isFocused },
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            l.sort?.let { menu ->
                Spacer(Modifier.width(8.dp))
                LiveSortButton(l, menu)
            }
        }
    }

    /**
     * A live list's status while it fills ("Asking addons… (3 of 5)"): the loading indicator and the
     * words at the end of the title's line, in onSurfaceVariant, one line (cut at its end when the
     * line is short). Fades in and out on the motion scheme (the line keeps the title's height).
     */
    @Composable
    private fun LiveStatus(l: Live, modifier: Modifier) {
        val status = l.status?.toString()
        // The last words shown, so the fade-out still says them (not read by composition as state).
        val last = remember(l) { arrayOf("") }
        if (status != null) last[0] = status
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            status != null,
            modifier = modifier,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(24.dp))
                Text(
                    status ?: last[0],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }

    /** Sort (the choices, the one in use marked) and the way to the filters: the Sources sheet's menu. */
    @Composable
    private fun LiveSortButton(l: Live, menu: SortMenu) {
        var open by remember { mutableStateOf(false) }
        Box {
            FilledTonalIconButton(onClick = { if (l.isShowing) open = true }, modifier = Modifier.size(48.dp), shapes = IconButtonDefaults.shapes()) {
                Icon(LumoraIcons.sort, contentDescription = menu.description.toString())
            }
            LumoraDropMenu(expanded = open && l.isShowing, onDismiss = { open = false }) {
                val now = menu.current()
                val rows = menu.choices.size + if (menu.onFilters != null && menu.filtersLabel != null) 1 else 0
                menu.choices.forEachIndexed { i, c ->
                    LumoraDropMenuItem(
                        label = c.label.toString(),
                        index = i, count = rows,
                        onClick = {
                            open = false
                            if (l.isShowing) menu.onSort(c.key)
                        },
                        checked = c.key == now,
                    )
                }
                val filters = menu.onFilters
                if (filters != null && menu.filtersLabel != null) {
                    LumoraDropMenuItem(
                        label = menu.filtersLabel.toString(),
                        index = rows - 1, count = rows,
                        onClick = {
                            open = false
                            if (l.isShowing) filters()
                        },
                        icon = LumoraIcons.configure,
                    )
                }
            }
        }
    }

    private fun touched(l: Live) {
        if (liveList === l) l.onTouched()
    }

    /** First / middle / last of a group of rows (a single row on its own: round all over). */
    @Composable
    private fun groupShapes(prev: Boolean, next: Boolean): androidx.compose.material3.ListItemShapes {
        val index = if (prev) 1 else 0
        val count = when {
            !prev && !next -> 1
            !prev -> 2
            !next -> 2
            else -> 3
        }
        return tallShapes(index, count)
    }

    /**
     * Segmented shapes for the tall rows (Sources, Episodes): the group's large outer corners and
     * inner corners that still read as rounded on a 3-line row. The More sheet's 4dp inner corners
     * looked square on rows this tall, an old View list rather than an M3E group (round 2 critics).
     * The chosen row (the source, the episode playing) is rounded all over at the group's outer
     * corners, as the kit's ChoiceSheet rounds its picked row (round 4 critics: kept group corners
     * read as another system).
     */
    @Composable
    private fun tallShapes(index: Int, count: Int): androidx.compose.material3.ListItemShapes {
        val first = index == 0
        val last = index == count - 1
        val shape = RoundedCornerShape(
            topStart = if (first) TALL_OUTER else TALL_INNER,
            topEnd = if (first) TALL_OUTER else TALL_INNER,
            bottomStart = if (last) TALL_OUTER else TALL_INNER,
            bottomEnd = if (last) TALL_OUTER else TALL_INNER,
        )
        // Focused keeps the row's own corners (the stock focused shape gave rounded top and square
        // bottom corners); selected wins over focused, so the playing row focused on the panel's
        // entrance stays round all over. Pressed still morphs (M3E).
        val stock = ListItemDefaults.segmentedShapes(index = index, count = count)
        return stock.copy(shape = shape, selectedShape = TALL_SELECTED, focusedShape = shape, hoveredShape = shape)
    }

    /** A source: its words as meta text over its name ("4K · HDR · 5.1 · Instant"), its grey stats, the tick when it plays. */
    @Composable
    private fun SourceRow(l: Live, r: LiveRow, shapes: androidx.compose.material3.ListItemShapes, modifier: Modifier) {
        val (head, sub) = split(r.text)
        val seedsWord = stringResource(R.string.lumora_player_seeds)
        val ink = selectedInk(r.checked)
        SegmentedListItem(
            selected = r.checked,
            onClick = { l.pick(r) },
            shapes = shapes,
            modifier = modifier.semantics {
                if (r.badges.isNotEmpty()) {
                    contentDescription = r.badges.joinToString(" ") + ", " + seedsMarked(r.text.toString()).replace(SEEDS_MARK, "$seedsWord ")
                }
            },
            overlineContent = if (r.badges.isEmpty()) null else {
                {
                    Text(
                        r.badges.joinToString(META_JOIN),
                        style = MaterialTheme.typography.labelMedium,
                        color = ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            },
            supportingContent = sub?.let { s -> { StatsText(s, ink) } },
            trailingContent = if (r.checked) {
                { PlayingMark(ink) }
            } else null,
            colors = rowColors(),
        ) {
            Column {
                Text(head, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                r.filename?.let { name ->
                    var expanded by remember(r.key, name) { mutableStateOf(false) }
                    TextButton(onClick = { expanded = !expanded }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(if (expanded) R.string.hide_source_filename else R.string.source_filename))
                    }
                    if (expanded) Text(name, color = ink, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    /** A source's stats line, the seeders' mark drawn as a Material Symbols person in the line's own ink. */
    @Composable
    private fun StatsText(raw: String, ink: Color = Color.Unspecified) {
        // An addon's own seeders emoji ("👤 120") is the same mark: never an emoji glyph in the row.
        val text = seedsMarked(raw)
        val at = text.indexOf(SEEDS_MARK)
        if (at < 0) {
            Text(text, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            return
        }
        val seeds = stringResource(R.string.lumora_player_seeds)
        val annotated = buildAnnotatedString {
            append(text.substring(0, at))
            appendInlineContent(SEEDS_ICON, seeds)
            append('\u2009')
            append(text.substring(at + SEEDS_MARK.length))
        }
        val inline = mapOf(
            SEEDS_ICON to InlineTextContent(Placeholder(1.15.em, 1.15.em, PlaceholderVerticalAlign.TextCenter)) {
                Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.fillMaxSize())
            },
        )
        Text(annotated, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis, inlineContent = inline)
    }

    /** Raw addon emoji in a stats line: the seeders' person as [SEEDS_MARK] (drawn as the Symbols glyph), the size's disk dropped. */
    private fun seedsMarked(text: String): String =
        if (text.indexOf('\uD83D') < 0) text else text.replace(RAW_SEEDS, SEEDS_MARK).replace(RAW_SIZE, "")

    /**
     * The selected row's ink: its container's own on-colour at full strength, set on each text so
     * nothing in the chosen row falls back to a primary-on-container tint (it read green on green).
     */
    @Composable
    private fun selectedInk(selected: Boolean): Color =
        if (selected) panelSelectedInk() else Color.Unspecified

    /**
     * What plays now: an equaliser glyph (never the tick, which means "watched" on an episode),
     * said as "Playing".
     */
    @Composable
    private fun PlayingMark(ink: Color) {
        Icon(
            Icons.Rounded.GraphicEq,
            contentDescription = stringResource(R.string.r3p_drawer_playing),
            tint = if (ink == Color.Unspecified) LocalContentColor.current else ink,
        )
    }

    @Composable
    private fun LiveChips(l: Live) {
        val cs = MaterialTheme.colorScheme
        // The row runs off the panel's end: a fade in the panel's own colour says there is more.
        // One cached brush over the row (drawn with it, no layer, nothing per frame of its own).
        val fadeTo = panelContainerColor()
        val fadeW = with(LocalDensity.current) { CHIP_FADE.toPx() }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        LazyRow(
            contentPadding = PaddingValues(start = PANEL_INSET, end = PANEL_INSET + CHIP_FADE / 2),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            // The filter chips carry a 48dp touch height; the state pills sit on their middle.
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .drawWithCache {
                    val startX = if (rtl) fadeW else size.width - fadeW
                    val endX = if (rtl) 0f else size.width
                    val brush = Brush.horizontalGradient(
                        0f to fadeTo.copy(alpha = 0f), 1f to fadeTo,
                        startX = startX, endX = endX,
                    )
                    val left = if (rtl) 0f else size.width - fadeW
                    onDrawWithContent {
                        drawContent()
                        drawRect(brush, topLeft = Offset(left, 0f), size = Size(fadeW, size.height))
                    }
                },
        ) {
            itemsIndexed(l.chips, key = { _, c -> c.key }) { _, c ->
                when (c.state) {
                    // An addon narrows by where from, a quality another way: both the kit's tonal chip.
                    ChipState.FILTER, ChipState.QUALITY -> LumoraFilterChip(
                        selected = c.on,
                        onClick = { if (l.isShowing) l.onChip(c.key) },
                        label = c.label.toString(),
                    )
                    // Didn't answer: the same tonal pill with the warning glyph; a tap asks it again.
                    ChipState.FAILED -> Surface(
                        onClick = { if (l.isShowing) l.onChip(c.key) },
                        shape = MaterialTheme.shapes.small,
                        color = cs.surfaceContainerHigh,
                        contentColor = cs.onSurfaceVariant,
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .semantics { contentDescription = ctx.getString(R.string.sources_retry_addon, c.label) },
                    ) {
                        Row(
                            Modifier.heightIn(min = 32.dp).padding(start = 12.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.label.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = cs.error,
                                modifier = Modifier.padding(start = 6.dp).size(18.dp),
                            )
                        }
                    }
                    ChipState.ASKING, ChipState.EMPTY -> {
                        val asking = c.state == ChipState.ASKING
                        Row(
                            Modifier
                                .height(32.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(cs.surfaceContainerHighest.copy(alpha = if (asking) 1f else 0.5f))
                                .padding(start = 12.dp, end = if (asking) 6.dp else 12.dp)
                                .semantics {
                                    if (asking) contentDescription = ctx.getString(R.string.r2p_sources_asking_addon, c.label)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                c.label.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = cs.onSurfaceVariant.copy(alpha = if (asking) 1f else 0.6f),
                                maxLines = 1,
                            )
                            if (asking) LoadingIndicator(Modifier.padding(start = 2.dp).size(24.dp))
                        }
                    }
                }
            }
        }
    }

    // ── Episodes ──

    @Composable
    private fun ColumnScope.EpisodeRows(list: EpisodeList, entrance: Int) {
        val items = list.items
        // The playing episode flush at the top, right under the season chips (round 4: a sliver of
        // the previous episode's still, progress bar and synopsis peeking above it read as broken).
        val state = remember(entrance) { LazyListState(list.checked.coerceAtLeast(0)) }
        // Near a season's end the list can't scroll the playing episode up to the top: it stops at
        // its end and the row above was hard-cut under the chips (round 1 critics, E3 of 6). Then the
        // cut row is shown whole instead (the list starts at its group's top edge or a full row), as
        // long as the playing episode stays fully in view; the bottom's edge fade takes the cut.
        LaunchedEffect(state) {
            val info = snapshotFlow { state.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
            if (state.firstVisibleItemScrollOffset <= 0 || state.canScrollForward) return@LaunchedEffect
            val first = info.visibleItemsInfo.first()
            val shift = info.viewportStartOffset - first.offset
            val playing = info.visibleItemsInfo.firstOrNull { it.index == list.checked.coerceAtLeast(0) }
            if (playing == null || playing.offset + playing.size + shift <= info.viewportEndOffset) {
                state.scrollToItem(first.index)
            }
        }
        val focus = remember(entrance) { FocusRequester() }
        FocusOnEntrance(entrance, focus)
        val risen = remember(entrance) { HashSet<Int>() }
        LazyColumn(
            state = state,
            // Rows cut by the header (the filters) or the panel's edge fade out (more this way).
            // The top fade only while a row is actually cut there (a row flush at the top needs none).
            modifier = Modifier
                .weight(1f, fill = false)
                .panelScrollEdges(state, panelContainerColor(), topCut = { state.firstVisibleItemScrollOffset > 0 }),
            contentPadding = PaddingValues(start = PANEL_INSET, end = PANEL_INSET, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(items) { i, e ->
                EpisodeRow(
                    list, i, e, tallShapes(i, items.size),
                    Modifier
                        .riseIn(i, risen)
                        .then(if (i == list.checked.coerceAtLeast(0)) Modifier.focusRequester(focus) else Modifier),
                )
            }
        }
    }

    @Composable
    private fun EpisodeRow(list: EpisodeList, i: Int, e: Episode, shapes: androidx.compose.material3.ListItemShapes, modifier: Modifier) {
        val cs = MaterialTheme.colorScheme
        val on = i == list.checked
        var menu by remember { mutableStateOf<List<Pair<CharSequence, () -> Unit>>?>(null) }
        val haptics = LocalHapticFeedback.current
        val long = list.longActions
        val text = e.synopsis?.toString()?.takeIf { !e.secret && it.isNotBlank() }
        val press = remember { MutableInteractionSource() }
        val ink = selectedInk(on)
        Box(modifier) {
            SegmentedListItem(
                selected = on,
                interactionSource = press,
                onClick = { list.onPick(i) },
                onLongClick = if (long != null) {
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = long(i).takeIf { it.isNotEmpty() }
                    }
                } else null,
                shapes = shapes,
                // Centred, with even padding: top-aligned, the row's minimum height all went under
                // the synopsis (twice the top's space, round 2 critics).
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.semantics {
                    contentDescription = listOfNotNull(e.title, e.detail, text).joinToString(", ")
                },
                leadingContent = { Still(e, press, on) },
                supportingContent = {
                    Column {
                        e.detail?.takeIf { it.isNotEmpty() }?.let { d ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (e.watched) Icon(Icons.Rounded.Check, contentDescription = null, tint = if (on) ink else LocalContentColor.current, modifier = Modifier.size(16.dp).padding(end = 2.dp))
                                Text(
                                    d.toString(),
                                    color = ink,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        // Its two lines held while it's on its way: nothing moves when it lands.
                        val keep = e.pending && !e.secret
                        if (text != null || keep) {
                            val a by animateFloatAsState(
                                if (text != null) 1f else 0f,
                                MaterialTheme.motionScheme.defaultEffectsSpec(),
                                label = "synopsis",
                            )
                            Text(
                                text.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ink,
                                maxLines = 2,
                                minLines = if (keep && text == null) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp).alpha(a),
                            )
                        }
                    }
                },
                trailingContent = if (on) {
                    { PlayingMark(ink) }
                } else null,
                colors = rowColors(),
            ) { Text(e.title.toString(), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            val actions = menu
            DropdownMenu(
                expanded = actions != null,
                onDismissRequest = { menu = null },
                shape = MaterialTheme.shapes.large,
                containerColor = cs.surfaceContainerHigh,
            ) {
                actions?.forEach { (label, run) ->
                    DropdownMenuItem(
                        text = { Text(label.toString()) },
                        onClick = {
                            menu = null
                            run()
                        },
                    )
                }
            }
        }
    }

    /**
     * An episode's still (blurred while it's a spoiler), how far in along its foot, with Lumora's
     * glow (8dp, a still inside a card): lit while its row is pressed, and for the one playing.
     */
    @Composable
    private fun Still(e: Episode, press: MutableInteractionSource, playing: Boolean) {
        val cs = MaterialTheme.colorScheme
        val d = LocalDensity.current
        val art = rememberArt(e.image, with(d) { STILL_W.roundToPx() }, with(d) { STILL_H.roundToPx() })
        val shape = MaterialTheme.shapes.small
        Box(
            Modifier
                .size(STILL_W, STILL_H)
                .lumoraGlow(shape, press, selected = playing, halo = LumoraGlowDefaults.HaloSmall)
                .clip(shape)
                .background(cs.surfaceContainerHighest),
        ) {
            if (art != null) {
                Image(
                    art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (e.secret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(SPOILER_BLUR) else Modifier),
                )
            }
            // Watched: the still dimmed and the bar full (seen to the end), as the title page shows it.
            if (e.watched) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = WATCHED_DIM)))
            if (e.watched || e.progress > 0.01f) {
                LinearProgressIndicator(
                    progress = { if (e.watched) 1f else e.progress.coerceIn(0f, 1f) },
                    color = cs.primary,
                    trackColor = Color.White.copy(alpha = 0.5f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 6.dp, end = 6.dp, bottom = 5.dp)
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
    }

    // ── Helpers ──

    /**
     * The first rows rise in when a page makes its entrance (once each: rows scrolled to later, or
     * back to, just appear). M3E spatial spring, a little stagger.
     */
    @Composable
    private fun Modifier.riseIn(index: Int, risen: MutableSet<Int>): Modifier {
        // Decided once per row: a row that has risen (and comes back on screen) just appears.
        val rise = remember { index < RISE_ROWS && index !in risen }
        if (!rise) return this
        val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val y = remember { Animatable(1f) }
        val a = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            risen += index
            delay(RISE_DELAY_MS + index * RISE_STAGGER_MS)
            coroutineScope {
                launch { a.animateTo(1f, fade) }
                launch { y.animateTo(0f, spec) }
            }
        }
        return this.graphicsLayer {
            alpha = a.value
            translationY = y.value * RISE_DP.toPx()
        }
    }

    companion object {
        /** What lies behind an open panel: 60% black, so the sheet reads as modal over any picture. */
        private val SHEET_SCRIM = Color(0x99000000)
        private val PANEL_MAX_W = 420.dp
        /** The bottom sheet's widest (M3: 640dp), centred on wider screens. */
        private val SHEET_MAX_W = 640.dp
        /** Less of the picture than this showing over the bottom sheet: the sheet covers it instead. */
        private val PICTURE_SLIVER = 72.dp
        /** A drag on the handle this far down closes the sheet (or a fling faster than [SHEET_FLING] px/s). */
        private val SHEET_DISMISS = 96.dp
        private const val SHEET_FLING = 1200f
        /** A drag up on the handle this far pulls the sheet to its full height. */
        private val SHEET_EXPAND_PULL = 24.dp
        /** The bottom sheet's usual cap: this share of the slot's height (plus the nav bar's strip). */
        private const val SHEET_SHARE = 0.6f
        /** The cap of the long lists you pick from (Sources, Episodes): room for four to five rows. */
        private const val SHEET_TALL_SHARE = 0.86f

        /**
         * Stands for the seeders' person glyph in a source's stats line (PlayerActivity.sourceLabel):
         * the row draws a Material Symbols person there, never an emoji.
         */
        private const val SEEDS_ICON = "seeds"

        const val SEEDS_MARK = "\u2060\u2063"

        /** An addon's raw seeders mark ("👤 120") and size disk ("💾 2.1 GB"), as some addons send them. */
        private val RAW_SEEDS = Regex("""\uD83D\uDC64\uFE0F?\s*""")
        private val RAW_SIZE = Regex("""\uD83D\uDCBE\uFE0F?\s*""")
        /** How a source's words are joined (meta text, never boxes). */
        private const val META_JOIN = " \u00B7 "
        private val DOCK_MIN_W = 300.dp
        private val MENU_VALUE_MAX = 160.dp
        private val STILL_W = 96.dp
        /** Tall rows' group corners ([tallShapes]): the group's outer and its inner ones. */
        private val TALL_OUTER = 20.dp
        private val TALL_INNER = 8.dp
        /** The chosen tall row: rounded all over at the group's outer corners. */
        private val TALL_SELECTED = RoundedCornerShape(TALL_OUTER)
        private val STILL_H = 54.dp
        /** How soft an unseen episode's still is with spoilers hidden. */
        private val SPOILER_BLUR = 14.dp

        /** A watched episode's still: dimmed by this much black. */
        private const val WATCHED_DIM = 0.5f

        /** The fade at the end of the Sources chip row. */
        private val CHIP_FADE = 40.dp

        private val RISE_DP = 14.dp
        /** Shorter than this (dp), panels dock to the side at full height. */
        private const val DOCK_EDGE_DP = 12f
        private const val DOCK_BELOW_DP = 480f
        /** Rows that rise in when a page first appears. */
        private const val RISE_ROWS = 10
        private const val RISE_DELAY_MS = 40L
        private const val RISE_STAGGER_MS = 28L
        private const val SEARCH_DEBOUNCE_MS = 150L
        /** Keys in use: focus goes to the current row this long after the page is up (laid out). */
        private const val FOCUS_AFTER_MS = 48L
        /** Filters at most this long (and at most three) are tabs; more, or longer, are chips. */
        private const val TAB_MAX_CHARS = 14

        /** A row's text: its first line the headline, the rest (what it does, its stats) the supporting line. */
        private fun split(text: CharSequence): Pair<String, String?> {
            val s = text.toString()
            val at = s.indexOf('\n')
            return if (at < 0) s to null else s.substring(0, at) to s.substring(at + 1).ifBlank { null }
        }

        /**
         * [base] in the app's theme, dark whatever the phone's: the resources are the night ones
         * (an override configuration, so the activity's window and services stay [base]'s).
         */
        fun dark(base: Context): Context =
            androidx.appcompat.view.ContextThemeWrapper(base, R.style.Theme_Lumora).apply {
                applyOverrideConfiguration(Configuration().apply {
                    uiMode = Configuration.UI_MODE_NIGHT_YES or
                        (base.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
                })
            }
    }
}

/**
 * The order a live list shows while a finger is on it (R2-08, P55; the Sources sheet's rule, W1-J):
 * once held, the rows on screen keep their places and anything that arrives later goes after them,
 * ranked among itself. [release] (a new filter, search or "Re-sort") ranks everything afresh.
 * Pure: unit-tested.
 */
class HeldOrder<K> {
    private var held: List<K>? = null

    val isHeld: Boolean get() = held != null

    /** Holds [shown] (the order on screen now); already held: unchanged. */
    fun hold(shown: List<K>) {
        if (held == null) held = shown.toList()
    }

    fun release() {
        held = null
    }

    /**
     * [ranked] (best first, everything there is now) as (kept, later): not held, everything is kept
     * in its rank; held, what was on screen keeps its order (minus what's gone) and the rest is later.
     */
    fun arrange(ranked: List<K>): Pair<List<K>, List<K>> {
        val h = held ?: return ranked to emptyList()
        val present = ranked.toHashSet()
        val kept = h.filter { it in present }
        val keptSet = kept.toHashSet()
        return kept to ranked.filter { it !in keptSet }
    }
}

/**
 * How a Sources search ended, in plain words (R2-08, P55). [total] stream addons, [answered] of
 * them so far, [failed] of those that didn't answer, [playable] sources found. Pure: unit-tested.
 */
data class SourcesEnd(
    /** Still asking. */
    val searching: Boolean,
    /** No stream addon serves this title: the one honest place for "Add addon". */
    val noAddons: Boolean,
    /** Every addon failed: offline, or the addons are down ("Couldn't reach your addons" + Retry). */
    val allFailed: Boolean,
    /** Done, and nothing to play (they answered with nothing). */
    val noneFound: Boolean,
    /** Some (not all) didn't answer: the quiet "2 addons didn't answer · Retry". */
    val someFailed: Int,
) {
    companion object {
        fun of(total: Int, answered: Int, failed: Int, playable: Int): SourcesEnd {
            val done = answered >= total
            val allFailed = total > 0 && done && failed >= total
            return SourcesEnd(
                searching = total > 0 && !done,
                noAddons = total == 0,
                allFailed = allFailed,
                noneFound = total > 0 && done && !allFailed && playable == 0,
                someFailed = if (allFailed || total == 0) 0 else failed.coerceIn(0, total),
            )
        }
    }
}

/**
 * What the Episodes panel says of an episode's length (R2-08, P58): "42 min" from whatever the
 * addon or the provider wrote. Pure: unit-tested.
 */
object EpisodeFacts {
    private val HMS = Regex("""^(\d{1,2}):(\d{2}):(\d{2})$""")
    private val HM = Regex("""^(\d{1,2}):(\d{2})$""")
    private val HOURS = Regex("""^(\d+)\s*h(?:ours?|rs?)?\.?\s*(?:(\d+)\s*m(?:in(?:ute)?s?)?\.?)?$""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""^(\d+)\s*(?:m|min|mins|minutes?)?\.?$""", RegexOption.IGNORE_CASE)
    private val ISO = Regex("""^PT(?:(\d+)H)?(?:(\d+)M)?(?:\d+S)?$""", RegexOption.IGNORE_CASE)

    /** Longer than this is a whole season's or a typo, not an episode's. */
    private const val MAX_MINUTES = 600

    /**
     * Minutes in [raw] ("59min", "42 min", "1:52:00", "1:05", "45:00", "1h 5m", "2 h", "PT45M", "45"); null
     * when there's nothing usable (blank, zero, words, absurdly long).
     */
    fun minutes(raw: String?): Int? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val m = HMS.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            // "1:05" is an hour and five; "45:00" (no episode runs ten hours) is minutes and seconds.
            ?: HM.matchEntire(s)?.groupValues?.let { if (it[1].toInt() < 10) it[1].toInt() * 60 + it[2].toInt() else it[1].toInt() }
            ?: HOURS.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + (it[2].toIntOrNull() ?: 0) }
            ?: ISO.matchEntire(s)?.groupValues?.takeIf { it[1].isNotEmpty() || it[2].isNotEmpty() }
                ?.let { (it[1].toIntOrNull() ?: 0) * 60 + (it[2].toIntOrNull() ?: 0) }
            ?: MINUTES.matchEntire(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        return m.takeIf { it in 1..MAX_MINUTES }
    }

    /**
     * An episode's length: its own ([own], e.g. the TMDB addon's "59min"), else the show's ([show],
     * Cinemeta's only one), except for the specials (season 0), whose lengths are all over the place.
     */
    fun runtime(own: String?, show: String?, season: Int): Int? =
        minutes(own) ?: if (season == 0) null else minutes(show)
}

/**
 * Soft scroll edges for a panel's list: where [state] can scroll further, the list's top [height] /
 * bottom [bottomHeight] fades into the panel's [color] (a cached brush drawn over the content, no
 * layer), so a row cut by the header or the panel's edge reads as "more this way", never as
 * clipped. Only the draw phase reads the scroll state: nothing per frame while the list is still.
 */
internal fun Modifier.panelScrollEdges(
    state: androidx.compose.foundation.gestures.ScrollableState,
    color: Color,
    height: Dp = PANEL_EDGE_FADE,
    /** Whether a row is cut at the top (read in the draw phase); null: whenever it can scroll back. */
    topCut: (() -> Boolean)? = null,
    /** The bottom's fade: a list whose top fade is kept small still needs a real one at its foot. */
    bottomHeight: Dp = height,
): Modifier = drawWithCache {
    val h = height.toPx().coerceAtMost(size.height / 3f)
    val hb = bottomHeight.toPx().coerceAtMost(size.height / 3f)
    val top = Brush.verticalGradient(0f to color, 1f to color.copy(alpha = 0f), startY = 0f, endY = h)
    val bottom = Brush.verticalGradient(0f to color.copy(alpha = 0f), 1f to color, startY = size.height - hb, endY = size.height)
    onDrawWithContent {
        drawContent()
        if (h > 0f && state.canScrollBackward && topCut?.invoke() != false) drawRect(top, topLeft = Offset.Zero, size = Size(size.width, h))
        if (hb > 0f && state.canScrollForward) drawRect(bottom, topLeft = Offset(0f, size.height - hb), size = Size(size.width, hb))
    }
}

/** How tall a panel list's scroll-edge fade is ([panelScrollEdges]). */
internal val PANEL_EDGE_FADE = 20.dp
