@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.dropShadow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * Rows of one card group dragged into a new order, in a settings page's list (Edit rows, Addons).
 *
 * The group's rows are list items of their own ([groupItemKey]); the one held follows the finger
 * above the others (a translation, no relayout of its own), and when its middle crosses a
 * neighbour's the page is told ([onMove]: the screen moves it in the order it shows, nothing is
 * saved yet). The others make way on the motion scheme's spatial spring ([itemModifier]). When the
 * finger lifts the row springs into its slot and [onDrop] saves the order once. Haptics: a threshold
 * buzz as it lifts, a tick per place passed, the gesture's end as it lands.
 *
 * Mid-drag the page must build the group from the order it was told ([onMove]), not the saved one.
 */
@Stable
class ReorderState internal constructor(
    val listState: LazyListState,
    private val scope: CoroutineScope,
    private val group: String,
) {
    /** The list key of the row being dragged (or settling into its slot), if any. */
    var draggingKey by mutableStateOf<String?>(null)
        private set

    /** How far the dragged row is drawn from its slot, px. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** The finger is down on a row (false while it settles after the lift). */
    var held by mutableStateOf(false)
        private set

    internal var onMove: (from: String, to: String) -> Unit = { _, _ -> }
    internal var onDrop: () -> Unit = {}
    internal var canMoveOver: (String) -> Boolean = { true }
    internal var settleSpec: AnimationSpec<Float>? = null
    internal var haptics: HapticFeedback? = null

    private var interaction: DragInteraction.Start? = null
    private var source: MutableInteractionSource? = null
    private var expectedIndex = -1
    private var settling: Job? = null

    /** A row of this group (its list key starts with the group's prefix). */
    fun owns(key: String): Boolean = key.startsWith("g:$group/")

    /** The item's modifier in the list: lifted and moved while dragged, else it makes way on a spring. */
    @Composable
    internal fun itemModifier(scope: LazyItemScope, key: String): Modifier {
        val spring = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
        // The lifted row's drop shadow (M3E dragged state: a raised surface over the others). The
        // row's own elevation shadow hardly shows on the dark Lumora page, so the held row also
        // casts a soft, wide drop shadow on the rows it passes over: it reads as lifted, and the
        // row half under it reads as underneath, not cut. It springs in as the row lifts and out
        // as it settles; read in the draw phase (a drag frame recomposes nothing).
        val lift = animateFloatAsState(
            if (key == draggingKey && held) 1f else 0f,
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "reorderShadow",
        )
        val shape = MaterialTheme.shapes.large
        return if (key == draggingKey) {
            Modifier
                .zIndex(1f)
                .graphicsLayer { translationY = this@ReorderState.offset }
                .dropShadow(shape) {
                    val l = lift.value.coerceIn(0f, 1f)
                    radius = 18.dp.toPx()
                    spread = 1.dp.toPx() * l
                    this.offset = Offset(0f, 8.dp.toPx() * l) // the shadow's, not the row's drag offset
                    color = Color.Black
                    alpha = 0.6f * l
                }
        } else with(scope) {
            Modifier.animateItem(fadeInSpec = null, placementSpec = spring, fadeOutSpec = null)
        }
    }

    private fun info(key: String?): LazyListItemInfo? = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    internal fun start(key: String, interactions: MutableInteractionSource?) {
        settling?.cancel()
        finishInteraction()
        draggingKey = key
        held = true
        offset = 0f
        expectedIndex = info(key)?.index ?: -1
        source = interactions
        interaction = DragInteraction.Start().also { start -> scope.launch { interactions?.emit(start) } }
        haptics?.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    internal fun drag(dy: Float) {
        val key = draggingKey ?: return
        if (!held) return
        offset += dy
        val item = info(key) ?: return
        // Near the top or bottom of the list: it scrolls along under the finger.
        val layout = listState.layoutInfo
        val top = item.offset + offset
        val bottom = top + item.size
        val edge = 48f * density
        val scrollBy = when {
            dy < 0 && top < layout.viewportStartOffset + layout.beforeContentPadding + edge -> dy
            dy > 0 && bottom > layout.viewportEndOffset - layout.afterContentPadding - edge -> dy
            else -> 0f
        }
        if (scrollBy != 0f) {
            val moved = listState.dispatchRawDelta(scrollBy)
            offset += moved
        }
        // The last move hasn't been laid out yet: wait for it (no double swaps).
        if (item.index != expectedIndex) return
        // The row's leading edge 60% into its neighbour (in the direction of travel): the neighbour
        // makes way while the lifted row has only begun to cover it, instead of once it is half
        // hidden under it (round 1 critics: a title cut under the lifted card). Over 50% keeps a
        // hysteresis: right after the swap the row is not yet far enough back to swap again.
        val drawnTop = item.offset + offset
        val drawnBottom = drawnTop + item.size
        val target = layout.visibleItemsInfo.firstOrNull { other ->
            other.key != key && other.key is String && owns(other.key as String) && canMoveOver(other.key as String) &&
                (other.index == item.index + 1 || other.index == item.index - 1) &&
                (if (other.index > item.index) drawnBottom > other.offset + other.size * SWAP_AT
                else drawnTop < other.offset + other.size * (1f - SWAP_AT))
        } ?: return
        // Where the row's slot will be once the move is laid out: the offset keeps it under the finger.
        val newOffset = if (target.index > item.index) target.offset + target.size - item.size else target.offset
        offset -= (newOffset - item.offset)
        expectedIndex = target.index
        onMove(key, target.key as String)
        haptics?.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    internal fun end() {
        val key = draggingKey ?: return
        if (!held) return
        held = false
        finishInteraction()
        haptics?.performHapticFeedback(HapticFeedbackType.GestureEnd)
        onDrop()
        val from = offset
        settling = scope.launch {
            try {
                val spec = settleSpec
                if (spec != null && from != 0f) animate(from, 0f, animationSpec = spec) { v, _ -> offset = v }
            } finally {
                if (draggingKey == key && !held) {
                    offset = 0f
                    draggingKey = null
                }
            }
        }
    }

    private fun finishInteraction() {
        val start = interaction ?: return
        val src = source
        interaction = null
        scope.launch { src?.emit(DragInteraction.Stop(start)) }
    }

    /** Pixels per dp (the edge where the list scrolls along). */
    internal var density: Float = 1f
}

/** How far into a neighbour the dragged row's leading edge goes before they swap (over 0.5: hysteresis). */
private const val SWAP_AT = 0.6f

/**
 * A [ReorderState] for the rows of group [group] on a page using [listState]. [onMove]: move the
 * row with list key `from` to where `to` is, in the order the page shows. [onDrop]: the finger
 * lifted, save. [canMoveOver]: false for rows of the group that keep their place.
 */
@Composable
fun rememberReorderState(
    listState: LazyListState,
    group: String,
    canMoveOver: (String) -> Boolean = { true },
    onMove: (from: String, to: String) -> Unit,
    onDrop: () -> Unit,
): ReorderState {
    val scope = rememberCoroutineScope()
    val state = remember(listState, scope, group) { ReorderState(listState, scope, group) }
    state.onMove = onMove
    state.onDrop = onDrop
    state.canMoveOver = canMoveOver
    state.settleSpec = MaterialTheme.motionScheme.fastSpatialSpec()
    state.haptics = LocalHapticFeedback.current
    state.density = androidx.compose.ui.platform.LocalDensity.current.density
    return state
}

/** The row's own part of a drag: a long-press anywhere on it lifts it (the handle drags at once). */
fun Modifier.longPressReorder(state: ReorderState?, key: String?, interactions: MutableInteractionSource): Modifier =
    if (state == null || key == null) this else pointerInput(state, key) {
        detectDragGesturesAfterLongPress(
            onDragStart = { state.start(key, interactions) },
            onDrag = { change, amount ->
                change.consume()
                state.drag(amount.y)
            },
            onDragEnd = { state.end() },
            onDragCancel = { state.end() },
        )
    }

/** The drag handle: a touch-and-move on it drags the row straight away. */
@Composable
fun DragHandle(state: ReorderState?, key: String?, interactions: MutableInteractionSource, enabled: Boolean = true) {
    val modifier = if (state == null || key == null || !enabled) Modifier else Modifier.pointerInput(state, key) {
        detectDragGestures(
            onDragStart = { state.start(key, interactions) },
            onDrag = { change, amount ->
                change.consume()
                state.drag(amount.y)
            },
            onDragEnd = { state.end() },
            onDragCancel = { state.end() },
        )
    }
    Box(modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.DragIndicator,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

/**
 * The room an item of the list makes for the lifted card, drawn as a translation on the motion
 * scheme's spring (no relayout, nothing saved). A row swaps places only once the card's middle is
 * past the neighbour's, so between two swaps the card would sit over the next row's title: instead
 * the rows ahead of the card (and what follows them) step aside by the card's distance from its slot,
 * the gap opening where the card is, and come back when it swaps, lands or is let go. Rows behind
 * the card stay put. Idle (no drag) it reads nothing but the drag's key: no per-frame work.
 *
 * Every item of a reorderable list takes it ([SettingsList], Edit categories): without it the lifted
 * card sat over the next row's title and its empty slot stayed behind it (Edit rows, round 3 critics).
 * With it the hole is always under the card, so the group's split at the slot ([groupRowShapes])
 * closes the rows right around the card.
 */
@Composable
fun Modifier.makeWay(reorder: ReorderState, key: String): Modifier {
    val shift = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(reorder, key) {
        snapshotFlow { wayFor(reorder, key) }.collectLatest { target ->
            if (shift.targetValue != target) shift.animateTo(target, spec)
        }
    }
    return graphicsLayer { translationY = shift.value }
}

/** Where item [key] should be drawn, from its slot, px, while a row is lifted (see [makeWay]). */
private fun wayFor(reorder: ReorderState, key: String): Float {
    val dragged = reorder.draggingKey ?: return 0f
    if (dragged == key) return 0f
    val items = reorder.listState.layoutInfo.visibleItemsInfo
    val d = items.firstOrNull { it.key == dragged } ?: return 0f
    val me = items.firstOrNull { it.key == key } ?: return 0f
    val off = reorder.offset
    val size = d.size
    val top = d.offset + off
    val bottom = top + size
    val others = items.filter { it.key != dragged }
    return if (off >= 0f) {
        // Going down: the list without the card's slot; what fits above the card stays, the rest
        // starts under it.
        fun compact(i: LazyListItemInfo) = (if (i.index > d.index) i.offset - size else i.offset).toFloat()
        val first = others.firstOrNull { compact(it) + it.size > top + 0.5f } ?: return 0f
        if (me.index < first.index) return compact(me) - me.offset
        val push = (bottom - compact(first)).coerceAtLeast(0f)
        compact(me) + push - me.offset
    } else {
        // Going up, the mirror: what fits under the card stays, the rest ends above it.
        fun compact(i: LazyListItemInfo) = (if (i.index < d.index) i.offset + size else i.offset).toFloat()
        val last = others.lastOrNull { compact(it) < bottom - 0.5f } ?: return 0f
        if (me.index > last.index) return compact(me) - me.offset
        val push = (compact(last) + last.size - top).coerceAtLeast(0f)
        compact(me) - push - me.offset
    }
}
