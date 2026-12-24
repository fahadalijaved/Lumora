@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.common.BarHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The numbers of [LumoraSwipeAway], pure (SwipeAwayRulesTest). All in one unit, the row's place below 0 while it is pulled. */
internal object SwipeAwayRules {
    /** The row must come this far before letting go means something. */
    val ENOUGH: Dp = 128.dp

    /** The gap between the row and the capsule. */
    val GAP: Dp = 6.dp

    /** From here the capsule has room for its words. */
    val WORDS: Dp = 92.dp

    /** Only towards the start, never past the row's own width. */
    fun pulled(at: Float, by: Float, width: Float): Float = (at + by).coerceIn(-width, 0f)

    /** Far enough: a narrow row asks for half of itself at most. */
    fun armed(at: Float, enough: Float, width: Float): Boolean = width > 0f && -at >= minOf(enough, width / 2)

    /** The capsule fills what the row left free, but for the gap. */
    fun capsule(at: Float, gap: Float): Float = (-at - gap).coerceAtLeast(0f)
}

/**
 * A row that is pulled towards the start to be put away (the owner's yes, 2026-12-24): a capsule in the page's light grows
 * where the row was, and at [SwipeAwayRules.ENOUGH] it lights up with one click under the finger. Let go there and the row
 * leaves, its room closes and [onAway] runs; before that it springs back. [onAway] shows its own Undo.
 * [content] draws the row with the shapes and the modifier it is given.
 */
@Composable
fun LumoraSwipeAway(
    label: String,
    icon: ImageVector,
    shapes: ListItemShapes,
    onAway: () -> Unit,
    content: @Composable (Modifier, ListItemShapes) -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val away by rememberUpdatedState(onAway)
    val at = remember { Animatable(0f) }
    val room = remember { Animatable(1f) }
    var width by remember { mutableIntStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    val enough = with(density) { SwipeAwayRules.ENOUGH.toPx() }
    val gap = with(density) { SwipeAwayRules.GAP.toPx() }
    val words = with(density) { SwipeAwayRules.WORDS.toPx() }
    val moved by remember { derivedStateOf { at.value < 0f } }
    val armed by remember(enough) { derivedStateOf { SwipeAwayRules.armed(at.value, enough, width.toFloat()) } }
    val roomy by remember(gap, words) { derivedStateOf { SwipeAwayRules.capsule(at.value, gap) >= words } }

    // The list may let go of the row while it is still on its way out (a scroll, the page closing): it was put away all the same.
    val pending = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (pending[0]) {
                pending[0] = false
                away()
            }
        }
    }

    fun letGo() {
        if (leaving) return
        if (!SwipeAwayRules.armed(at.value, enough, width.toFloat())) {
            scope.launch { at.animateTo(0f, motion.defaultSpatialSpec()) }
            return
        }
        leaving = true
        pending[0] = true
        scope.launch {
            at.animateTo(-width.toFloat(), motion.fastEffectsSpec())
            room.animateTo(0f, motion.fastEffectsSpec())
            pending[0] = false
            away()
            // Still here: it couldn't be put away. The row comes back instead of leaving a hole.
            delay(STILL_HERE_MS)
            room.snapTo(1f)
            at.snapTo(0f)
            leaving = false
        }
    }

    val drag = rememberDraggableState { by ->
        if (!leaving) {
            val was = SwipeAwayRules.armed(at.value, enough, width.toFloat())
            val to = SwipeAwayRules.pulled(at.value, by, width.toFloat())
            if (!was && SwipeAwayRules.armed(to, enough, width.toFloat())) BarHaptics.opened(view)
            scope.launch { at.snapTo(to) }
        }
    }
    Box(
        Modifier
            .onSizeChanged { width = it.width }
            .then(if (leaving) Modifier.clipToBounds() else Modifier)
            .layout { m, c ->
                val p = m.measure(c)
                layout(p.width, (p.height * room.value.coerceIn(0f, 1f)).roundToInt()) { p.place(0, 0) }
            }
            .draggable(
                drag, Orientation.Horizontal,
                enabled = !leaving,
                reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                onDragStopped = { letGo() },
            ),
    ) {
        if (moved) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            val fill by animateColorAsState(if (armed) cs.primary else cs.primaryContainer, motion.fastEffectsSpec(), label = "swipe fill")
            val ink by animateColorAsState(if (armed) cs.onPrimary else cs.onPrimaryContainer, motion.fastEffectsSpec(), label = "swipe ink")
            val grown by animateFloatAsState(if (armed) 1.15f else 1f, motion.fastSpatialSpec(), label = "swipe icon")
            Box(
                Modifier
                    .layout { m, c ->
                        val w = SwipeAwayRules.capsule(at.value, gap).roundToInt().coerceAtMost(c.maxWidth)
                        val p = m.measure(c.copy(minWidth = w, maxWidth = w, minHeight = c.maxHeight, maxHeight = c.maxHeight))
                        layout(p.width, p.height) { p.place(0, 0) }
                    }
                    .lumoraGlow(CircleShape, selected = armed)
                    .clip(CircleShape)
                    .background(fill),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.padding(horizontal = if (roomy) 12.dp else 0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    Icon(icon, contentDescription = null, Modifier.size(24.dp).graphicsLayer { scaleX = grown; scaleY = grown }, tint = ink)
                    if (roomy) Text(
                        label, color = ink, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // Lifted out of its group: large corners all round while it is off its place.
        Box(Modifier.offset { IntOffset(at.value.roundToInt(), 0) }) {
            content(
                // The same for whoever can't swipe: an action of the row in TalkBack's menu.
                Modifier.semantics { customActions = listOf(CustomAccessibilityAction(label) { away(); true }) },
                if (moved) ListItemDefaults.segmentedShapes(index = 0, count = 1) else shapes,
            )
        }
    }
}

private const val STILL_HERE_MS = 1_500L
