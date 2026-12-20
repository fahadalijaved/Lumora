package com.fahadali.lumora.tv.kit

import android.os.SystemClock
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

/*
 * The TV kit's focus engine (TV wave 1, W1-FOCUS): focus asks that survive a late layout
 * ([FocusAsk]), traps that hold on every edge AND consume the arrow ([tvFocusTrap]), per-edge rules
 * for strips ([tvEdges]), the page under an overlay ([tvBlockEnter]), focus memory that never falls
 * to item 0 ([TvFocusMemory]) and the state-only focus callback ([tvFocusState]).
 *
 * THE RULE (CLAUDE.md "never move focus inside a focus callback", in Compose): never requestFocus /
 * moveFocus from onFocusChanged / onFocusEvent. Redirect only in onEnter / onExit, from a key
 * handler, or from a LaunchedEffect / snapshotFlow ([FocusAsk.request] from an effect). A focus move
 * inside a focus callback left two rail items drawn as focused on the View TV app.
 *
 * Key order in Compose 1.13 (what the trap and the edges are built on): an arrow goes first to
 * onPreviewKeyEvent from the root down, then to onKeyEvent from the focused node UP, and only at the
 * very end of that bubble does the root move focus (AndroidComposeView's root node). So a group's
 * onKeyEvent sees an arrow nobody inside used BEFORE focus has moved: [tvEdges] / [tvFocusTrap]
 * make the move themselves (FocusManager.moveFocus, onExit deciding what may leave) and consume the
 * key, so it never reaches ViewRootImpl's own focus search, which would carry View focus out of the
 * ComposeView to a sibling view (the player's tv_overlay; critic 14).
 *
 * What cancelFocusChange alone does with the key (asserted in TvFocusKitScreenTest, the shell bridge
 * TvShellKeys.composeRoute relies on it): a group with only onExit = cancelFocusChange (the phone's
 * panelFocusTrap) at its edge with a Compose candidate outside it reports the arrow CONSUMED (the
 * root counts a cancelled search as handled), so a Compose page's Left at a row start that cancels
 * never opens the rail; with NO candidate anywhere that way (a screen edge) Compose reports it
 * UNCONSUMED, and ViewRootImpl's focus search then moves View focus to the nearest view (the sibling,
 * the rail). Pages that want the rail on Left leave that edge [TvEdge.Pass]: the arrow comes back
 * unconsumed at the screen edge and the bridge opens the rail.
 */

// ── Focus asks ──

/**
 * A focus request that lands even when its target isn't laid out yet: [request] asks at once if the
 * target is placed, else at its first placement, and retries over the next [frames] frames (an
 * unattached FocusRequester in 1.13 only logs "FocusRequester is not initialized" and returns
 * false). A target composed late (a row that arrives with the data) gets focus when it arrives,
 * until [cancel]. Attach with [focusAsk] BEFORE the target's focusable (tvClickable). One target per
 * ask. Main thread only; call [request] from an effect or a key handler, never a focus callback.
 */
@Stable
class FocusAsk(private val frames: Int = RETRY_FRAMES) {
    /** The requester [focusAsk] attaches (callers may use it directly too). */
    val requester = FocusRequester()

    internal var node: FocusAskNode? = null

    /** A request is waiting for its target. */
    var pending: Boolean = false
        private set

    /** The target is in the composition. */
    val attached: Boolean get() = node != null

    /**
     * Focus onto the target: true if it landed now. False: it waits for the target's placement (or
     * retries over the next frames when it is placed but refused).
     */
    fun request(): Boolean {
        pending = true
        if (tryNow()) return true
        node?.retry()
        return false
    }

    /** Drop a waiting request. */
    fun cancel() {
        pending = false
        node?.stop()
    }

    internal fun tryNow(): Boolean {
        if (!pending) return false
        val n = node ?: return false
        if (!n.placed) return false
        val ok = try {
            requester.requestFocus(FocusDirection.Enter)
        } catch (_: IllegalStateException) {
            false
        }
        if (ok) pending = false
        return ok
    }

    internal fun framesToTry() = frames

    companion object {
        /** Frames a placed target is retried for (~0.2 s at 60 fps). */
        const val RETRY_FRAMES = 12
    }
}

/** Makes this element [ask]'s target. Put it before the element's focusable / tvClickable. */
fun Modifier.focusAsk(ask: FocusAsk): Modifier = this then FocusAskElement(ask) then Modifier.focusRequester(ask.requester)

private data class FocusAskElement(val ask: FocusAsk) : ModifierNodeElement<FocusAskNode>() {
    override fun create() = FocusAskNode(ask)

    override fun update(node: FocusAskNode) = node.update(ask)

    override fun InspectorInfo.inspectableProperties() {
        name = "focusAsk"
    }
}

internal class FocusAskNode(private var ask: FocusAsk) : Modifier.Node(), LayoutAwareModifierNode {
    var placed = false
        private set
    private var job: Job? = null

    fun update(next: FocusAsk) {
        if (next === ask) return
        if (ask.node === this) ask.node = null
        ask = next
        if (isAttached) {
            ask.node = this
            if (placed && ask.pending) retry()
        }
    }

    override fun onAttach() {
        ask.node = this
    }

    override fun onDetach() {
        stop()
        placed = false
        if (ask.node === this) ask.node = null
    }

    override fun onReset() {
        stop()
        placed = false
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        if (placed) return
        placed = true
        if (ask.pending) retry()
    }

    /** Try now and over the next frames (after this layout: never inside it). */
    fun retry() {
        if (!isAttached || job?.isActive == true) return
        job = coroutineScope.launch {
            repeat(ask.framesToTry()) {
                if (!ask.pending || ask.tryNow()) return@launch
                withFrameNanos { }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

// ── Focus state ──

/**
 * A focus callback that ONLY writes state (a remembered key, a Boolean for a draw lambda). Never
 * requestFocus / moveFocus from it (the file's rule): redirect in onEnter / onExit or from an effect.
 */
fun Modifier.tvFocusState(onChange: (FocusState) -> Unit): Modifier = onFocusChanged(onChange)

// ── Edges and traps ──

/** What an arrow at a [tvEdges] group's edge does. */
sealed interface TvEdge {
    /** Focus may leave that way as usual; with nothing that way the arrow stays unconsumed (the shell's). */
    data object Pass : TvEdge

    /** Focus never leaves that way; the arrow is consumed (nothing outside moves, the rail doesn't open). */
    data object Cancel : TvEdge

    /** Leaving that way lands on [to] (a strip's Up to its page's chips); consumed. */
    class Redirect(val to: FocusRequester) : TvEdge
}

/**
 * A focus group whose arrows at each edge follow a rule ([TvEdge]): [left] / [right] / [up] /
 * [down]. Inside the group arrows move focus as usual. A Cancel or Redirect edge consumes its
 * arrow whatever happens (focus moved inside, was held, or redirected), so it never reaches the
 * activity's shell bridge or ViewRootImpl. Only arrows are ruled: a requestFocus from outside
 * (an overlay closing onto its opener) always passes. Strips use it; panels use [tvFocusTrap].
 */
fun Modifier.tvEdges(
    left: TvEdge = TvEdge.Pass,
    right: TvEdge = TvEdge.Pass,
    up: TvEdge = TvEdge.Pass,
    down: TvEdge = TvEdge.Pass,
    enabled: Boolean = true,
): Modifier = this then TvEdgesElement(left, right, up, down, enabled) then Modifier.focusGroup()

/**
 * A panel's focus trap: a focus group no arrow leaves (onExit = cancelFocusChange on the four
 * arrows, the phone's panelFocusTrap) PLUS every arrow that reaches the group unconsumed is
 * consumed here after the group made the move itself, so a focusable view beside the ComposeView
 * never gets View focus (cancelFocusChange alone can leave the key unconsumed, and then ViewRootImpl
 * searches: critic 14). Note: focusProperties { canFocus = false } on a group does NOT block its
 * children; this does. A requestFocus from outside (closing onto the opener) still passes.
 */
fun Modifier.tvFocusTrap(enabled: Boolean = true): Modifier =
    tvEdges(TvEdge.Cancel, TvEdge.Cancel, TvEdge.Cancel, TvEdge.Cancel, enabled)

private data class TvEdgesElement(
    val left: TvEdge,
    val right: TvEdge,
    val up: TvEdge,
    val down: TvEdge,
    val enabled: Boolean,
) : ModifierNodeElement<TvEdgesNode>() {
    override fun create() = TvEdgesNode(this)

    override fun update(node: TvEdgesNode) {
        node.e = this
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvEdges"
    }
}

private class TvEdgesNode(var e: TvEdgesElement) :
    Modifier.Node(), KeyInputModifierNode, FocusPropertiesModifierNode, CompositionLocalConsumerModifierNode {

    /** An arrow's move tried to leave the group and onExit held it (set during moveFocus). */
    private var exitHeld = false

    private fun edge(d: FocusDirection): TvEdge = when (d) {
        FocusDirection.Left -> e.left
        FocusDirection.Right -> e.right
        FocusDirection.Up -> e.up
        FocusDirection.Down -> e.down
        else -> TvEdge.Pass
    }

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.onExit = {
            if (e.enabled && edge(requestedFocusDirection) != TvEdge.Pass) {
                exitHeld = true
                cancelFocusChange()
            }
        }
    }

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean = false

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean {
        if (!e.enabled) return false
        val k = event.nativeKeyEvent
        val d = TvKeys.direction(k.keyCode) ?: return false
        val edge = edge(d)
        if (edge == TvEdge.Pass) return false
        // Only the press moves; its release is consumed with it.
        if (k.action != KeyEvent.ACTION_DOWN) return true
        exitHeld = false
        val moved = currentValueOf(LocalFocusManager).moveFocus(d)
        val held = exitHeld
        exitHeld = false
        if (edge is TvEdge.Redirect && (held || !moved)) {
            try {
                edge.to.requestFocus(FocusDirection.Enter)
            } catch (_: IllegalStateException) {
                // Its target isn't composed: stay.
            }
        } else if (moved && !held) {
            // What the root does after a key move: the navigation sound (when the TV's sounds are on).
            sound(currentValueOf(LocalView), d, k.repeatCount > 0)
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun sound(view: View, d: FocusDirection, repeating: Boolean) {
        if (repeating) return
        val dir = when (d) {
            FocusDirection.Left -> View.FOCUS_LEFT
            FocusDirection.Right -> View.FOCUS_RIGHT
            FocusDirection.Up -> View.FOCUS_UP
            else -> View.FOCUS_DOWN
        }
        view.playSoundEffect(SoundEffectConstants.getContantForFocusDirection(dir))
    }
}

/**
 * The page under an overlay: while [blocked], focus can't enter this group (onEnter cancels), from
 * a key or a requestFocus. What already has focus inside keeps it (the overlay takes it).
 */
fun Modifier.tvBlockEnter(blocked: Boolean): Modifier = this
    .focusProperties { onEnter = { if (blocked) cancelFocusChange() } }
    .focusGroup()

// ── Focus memory ──

/**
 * A list's focus memory: the focused item's key and index ([tvFocusMemory] on each item, state
 * only). After a change where the focused key vanished (a refresh dropped it, a watched title left
 * Continue watching) focus goes to its nearest surviving neighbour ([neighbour]: the one that slid
 * into its place, else the one before), never item 0 unless that IS the nearest (CLAUDE.md: focus
 * fell to item 0). Follow a list with [TvFocusFollow]; [restore] puts focus back where it was
 * (Right from the rail). Main thread only.
 */
@Stable
class TvFocusMemory {
    /** The key focused last (null: none yet). */
    var key: Any? = null
        private set

    /** Its index in the list it was focused in. */
    var index: Int = -1
        private set

    /** The keys [key] / [index] refer to (the list as last followed). */
    private var keys: List<Any>? = null

    /** An item of this list has focus now. */
    var hasFocus: Boolean = false
        private set

    /** The key whose item left the composition while focused (or in the same frame it lost focus). */
    private var lostKey: Any? = null

    private val requesters = HashMap<Any, FocusRequester>()

    /** The requester of [key]'s item ([tvFocusMemory] attaches it). */
    fun requesterFor(key: Any): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    internal fun focused(key: Any, index: Int) {
        this.key = key
        this.index = index
        hasFocus = true
        lostKey = null
    }

    internal fun unfocused(key: Any) {
        if (this.key == key) hasFocus = false
    }

    internal fun removedWhileFocused(key: Any) {
        if (this.key == key) {
            hasFocus = false
            lostKey = key
        }
    }

    /** Where focus belongs in [newKeys]: [key]'s index, else its nearest surviving neighbour; null: nothing remembered or empty. */
    fun target(newKeys: List<Any>): Int? = neighbour(keys, key, index, newKeys)

    /**
     * Takes [newKeys] as the list now (index re-read, requesters of vanished keys dropped). True when
     * focus must be put back: the focused key vanished while the list had focus.
     */
    internal fun sync(newKeys: List<Any>): Boolean {
        val k = key
        val at = if (k != null) newKeys.indexOf(k) else -1
        if (at >= 0) index = at
        val restore = k != null && at < 0 && (hasFocus || lostKey == k)
        if (!restore) {
            keys = newKeys
            if (requesters.size > newKeys.size) {
                val live = HashSet<Any>(newKeys)
                requesters.keys.retainAll(live)
            }
        }
        return restore
    }

    /** After a restore: [newKeys] is the list now, focus at [at]. */
    internal fun settled(newKeys: List<Any>, at: Int?) {
        keys = newKeys
        lostKey = null
        if (at != null) {
            key = newKeys[at]
            index = at
        }
        val live = HashSet<Any>(newKeys)
        requesters.keys.retainAll(live)
    }

    /**
     * Focus onto the remembered item of [keys] (or its nearest neighbour): scrolled into view first
     * when [isVisible] says it isn't ([scrollTo]), then asked over the next frames. True if it landed.
     */
    suspend fun restore(keys: List<Any>, isVisible: (Int) -> Boolean, scrollTo: suspend (Int) -> Unit): Boolean {
        val at = target(keys) ?: return false
        val ok = focusItem(keys, at, isVisible, scrollTo)
        settled(keys, at)
        return ok
    }

    internal suspend fun focusItem(keys: List<Any>, at: Int, isVisible: (Int) -> Boolean, scrollTo: suspend (Int) -> Unit): Boolean {
        val k = keys[at]
        // Composed already (the usual case: the neighbour is on screen): at once, before the old
        // item's layout goes, so focus never falls anywhere in between.
        if (ask(k)) return true
        if (!isVisible(at)) scrollTo(at)
        repeat(FocusAsk.RETRY_FRAMES) {
            withFrameNanos { }
            if (ask(k)) return true
        }
        return false
    }

    private fun ask(k: Any): Boolean {
        val r = requesters[k] ?: return false
        return try {
            r.requestFocus(FocusDirection.Enter)
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
            false
        }
    }

    companion object {
        /**
         * Where focus belongs in [newKeys] when [key] (at [index] of [oldKeys]) was focused: its own
         * index if it is still there; else the nearest of its old neighbours that survived, the next
         * one first (it slid into the gap), then the one before, then further out; else [index]
         * clamped to the new list. Null: an empty list, or nothing was focused.
         */
        fun neighbour(oldKeys: List<Any>?, key: Any?, index: Int, newKeys: List<Any>): Int? {
            if (newKeys.isEmpty() || (key == null && index < 0)) return null
            if (key != null) {
                val at = newKeys.indexOf(key)
                if (at >= 0) return at
            }
            // Its old neighbours, when the old list still had it (else the item now at its index
            // is the one that slid into its place).
            val from = if (key != null && oldKeys != null) oldKeys.indexOf(key) else -1
            if (oldKeys != null && from >= 0) {
                val where = HashMap<Any, Int>(newKeys.size * 2)
                newKeys.forEachIndexed { i, k -> where[k] = i }
                var d = 1
                while (from - d >= 0 || from + d < oldKeys.size) {
                    if (from + d < oldKeys.size) where[oldKeys[from + d]]?.let { return it }
                    if (from - d >= 0) where[oldKeys[from - d]]?.let { return it }
                    d++
                }
            }
            return index.coerceIn(0, newKeys.size - 1)
        }
    }
}

/**
 * Makes this element item [index] (key [key]) of [memory]'s list: its focus is remembered (state
 * only) and [memory] can focus it again. Put it before the item's focusable / tvClickable.
 */
fun Modifier.tvFocusMemory(memory: TvFocusMemory, key: Any, index: Int): Modifier =
    this then TvMemoryItemElement(memory, key, index) then Modifier.focusRequester(memory.requesterFor(key))

private data class TvMemoryItemElement(val memory: TvFocusMemory, val key: Any, val index: Int) : ModifierNodeElement<TvMemoryItemNode>() {
    override fun create() = TvMemoryItemNode(memory, key, index)

    override fun update(node: TvMemoryItemNode) {
        if (node.memory !== memory || node.key != key) node.reset()
        node.memory = memory
        node.key = key
        node.index = index
        if (node.focusedNow) memory.focused(key, index)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocusMemory"
        properties["key"] = key
    }
}

private class TvMemoryItemNode(var memory: TvFocusMemory, var key: Any, var index: Int) : Modifier.Node(), FocusEventModifierNode {
    var focusedNow = false
        private set

    /** Lost focus in this frame: a detach now means the item went away while focused. */
    private var leftAt = Long.MIN_VALUE

    override fun onFocusEvent(focusState: FocusState) {
        val f = focusState.isFocused
        if (f == focusedNow) return
        focusedNow = f
        if (f) {
            memory.focused(key, index)
        } else {
            memory.unfocused(key)
            leftAt = SystemClock.uptimeMillis()
        }
    }

    private fun gone() {
        // The focus target under this node detaches first and clears focus, so the unfocus event
        // comes just before this: the same frame counts as "removed while focused".
        if (focusedNow || SystemClock.uptimeMillis() - leftAt <= SAME_FRAME_MS) memory.removedWhileFocused(key)
        focusedNow = false
        leftAt = Long.MIN_VALUE
    }

    fun reset() {
        focusedNow = false
        leftAt = Long.MIN_VALUE
    }

    override fun onDetach() = gone()

    override fun onReset() = gone()

    private companion object {
        const val SAME_FRAME_MS = 16L
    }
}

/**
 * Follows [keys] for [memory]: when the focused key vanishes while the list has focus, focus goes
 * to its nearest surviving neighbour (scrolled into view first when it isn't), never item 0. Call
 * it next to the list with the same keys the items use.
 */
@Composable
fun TvFocusFollow(memory: TvFocusMemory, keys: List<Any>, isVisible: (Int) -> Boolean, scrollTo: suspend (Int) -> Unit) {
    LaunchedEffect(memory, keys) {
        if (!memory.sync(keys)) return@LaunchedEffect
        val at = memory.target(keys)
        if (at != null) memory.focusItem(keys, at, isVisible, scrollTo)
        memory.settled(keys, at)
    }
}

/** [TvFocusFollow] for a LazyRow / LazyColumn. */
@Composable
fun TvFocusFollow(memory: TvFocusMemory, keys: List<Any>, state: LazyListState) = TvFocusFollow(
    memory,
    keys,
    isVisible = { i -> state.layoutInfo.visibleItemsInfo.any { it.index == i } },
    scrollTo = { i -> state.scrollToItem(i) },
)

/** [TvFocusFollow] for a LazyVerticalGrid. */
@Composable
fun TvFocusFollow(memory: TvFocusMemory, keys: List<Any>, state: LazyGridState) = TvFocusFollow(
    memory,
    keys,
    isVisible = { i -> state.layoutInfo.visibleItemsInfo.any { it.index == i } },
    scrollTo = { i -> state.scrollToItem(i) },
)
