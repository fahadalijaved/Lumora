@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * How far a focused element lifts (TV wave 1, W1-LOOK): [rise] up and [scale] around its centre.
 * Focus on the TV is lift + Lumora glow (TvFocusLook), never a white outline or a white fill.
 */
enum class TvLiftKind(val rise: Dp, val scale: Float) {
    /** Posters, stills, wide cards, logo plates: up 6dp and 1.05. */
    CARD(6.dp, 1.05f),

    /** Buttons, icon buttons, chips: up 4dp and 1.04. */
    BUTTON(4.dp, 1.04f),

    /**
     * Full-width rows (settings, sources, menus, channels): they light up (TvFocusLook.tvRowFocus)
     * but never move or scale, so their list never clips them. Only the z-order rises.
     */
    ROW(0.dp, 1f),
}

/**
 * The TV's focus lift: while this element (or anything inside it) has focus it rises [kind]'s
 * [TvLiftKind.rise] and scales to [TvLiftKind.scale], and its z-order goes up so the next card never
 * covers its halo. Put it BEFORE the element's glow and clip (TvFocusLook does).
 *
 * Focus is read two ways, either is enough: the focus state of the focus target(s) under this
 * modifier (a focusable / clickable later in the same chain, or a child), and [interaction]'s
 * FocusInteraction (the source the element's clickable uses), for a caller whose focus target is
 * not under the modifier.
 *
 * Cheap (TV GPU rules): a Modifier.Node; the lift is a layer's translation and scale only, so a
 * frame of it is a RenderNode property change on the RenderThread (no recomposition, no relayout,
 * no redraw of the content). The z-order is set in placement. [TvLiftKind.ROW] places with no layer
 * at all. In on the theme's fast spatial spring (M3E expressive: ~200 ms, a hair of overshoot, no
 * long bounce: a held D-pad steps every 85 ms and each step re-targets the running spring from where
 * it is). Animations off (animator duration scale 0) or power saver: it snaps.
 */
@Composable
fun Modifier.tvLift(kind: TvLiftKind = TvLiftKind.CARD, interaction: InteractionSource? = null): Modifier =
    tvLift(kind.rise, kind.scale, interaction)

/** [tvLift] with an explicit [rise] and [scale] (a hero-sized card, a tile with its own numbers). */
@Composable
fun Modifier.tvLift(rise: Dp, scale: Float, interaction: InteractionSource? = null): Modifier =
    this then TvLiftElement(rise, scale, interaction, MaterialTheme.motionScheme.fastSpatialSpec())

private data class TvLiftElement(
    val rise: Dp,
    val scale: Float,
    val interaction: InteractionSource?,
    val spec: AnimationSpec<Float>,
) : ModifierNodeElement<TvLiftNode>() {
    override fun create() = TvLiftNode(rise, scale, interaction, spec)

    override fun update(node: TvLiftNode) = node.update(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvLift"
        properties["rise"] = rise
        properties["scale"] = scale
    }
}

private class TvLiftNode(
    private var rise: Dp,
    private var scale: Float,
    private var interaction: InteractionSource?,
    private var spec: AnimationSpec<Float>,
) : Modifier.Node(), LayoutModifierNode, FocusEventModifierNode, CompositionLocalConsumerModifierNode {

    /** A focus target under this modifier has focus. */
    private var focusEvent = false

    /** FocusInteraction.Focus seen on [interaction] and not yet unfocused. */
    private var focuses = 0

    /** Lifted (the target): drives the z-order at once and the layer through [progress]. */
    private var lifted = false

    /** 0 at rest, 1 lifted. Read in the layer block only: a change re-runs that block, nothing else. */
    private val progress = mutableFloatStateOf(0f)
    private var velocity = 0f
    private var running: Job? = null
    private var watching: Job? = null
    private var risePx = 0f

    /**
     * The layer: built once per node (and again only when [rise] or [scale] change: a new block makes
     * the placement re-run it), never per frame.
     */
    private var layer: GraphicsLayerScope.() -> Unit = newLayer()

    private fun newLayer(): GraphicsLayerScope.() -> Unit = {
        val p = progress.floatValue
        val s = 1f + (scale - 1f) * p
        translationY = -risePx * p
        scaleX = s
        scaleY = s
        TvLiftDebug.sink?.invoke(TvLiftSample(this@TvLiftNode, -risePx * p, s, zIndex()))
    }

    private fun zIndex(): Float = if (lifted) LIFTED_Z else 0f

    private fun moves(): Boolean = rise != 0.dp || scale != 1f

    override fun onAttach() {
        // Focus is re-reported to a node that is attached again; counts from before are stale.
        focuses = 0
        focusEvent = false
        watch()
        target()
    }

    override fun onDetach() {
        watching = null
        running = null
    }

    override fun onReset() {
        // Reused for another item of a lazy list: nothing of the last one carries over, at once.
        running?.cancel()
        running = null
        focusEvent = false
        focuses = 0
        lifted = false
        velocity = 0f
        progress.floatValue = 0f
    }

    fun update(e: TvLiftElement) {
        val sourceChanged = e.interaction != interaction
        val movesBefore = moves()
        val shapeChanged = e.rise != rise || e.scale != scale
        rise = e.rise
        scale = e.scale
        interaction = e.interaction
        spec = e.spec
        if (shapeChanged) layer = newLayer()
        if (sourceChanged && isAttached) {
            watching?.cancel()
            focuses = 0
            watch()
            target()
        }
        if (movesBefore != moves() && isAttached) invalidatePlacement()
    }

    private fun watch() {
        val src = interaction ?: return
        watching = coroutineScope.launch {
            src.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> focuses++
                    is FocusInteraction.Unfocus -> focuses = max(0, focuses - 1)
                    else -> return@collect
                }
                target()
            }
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus == focusEvent) return
        focusEvent = focusState.hasFocus
        target()
    }

    private fun target() {
        val want = focusEvent || focuses > 0
        if (want == lifted) return
        lifted = want
        if (!isAttached) {
            progress.floatValue = if (want) 1f else 0f
            return
        }
        // The z-order first, in placement (so the halo is on top from the first lifted frame).
        invalidatePlacement()
        if (!moves()) {
            progress.floatValue = if (want) 1f else 0f
            return
        }
        val to = if (want) 1f else 0f
        running?.cancel()
        if (TvMotion.still(currentValueOf(LocalContext))) {
            velocity = 0f
            running = null
            progress.floatValue = to
            return
        }
        val from = progress.floatValue
        val v0 = velocity
        running = coroutineScope.launch {
            animate(from, to, v0, spec) { value, v ->
                progress.floatValue = value
                velocity = v
            }
            velocity = 0f
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        risePx = rise.toPx()
        return layout(placeable.width, placeable.height) {
            if (moves()) {
                placeable.placeWithLayer(0, 0, zIndex(), layer)
            } else {
                // Rows: no layer at all, only the z-order.
                placeable.place(0, 0, zIndex())
            }
            if (TvLiftDebug.sink != null) report()
        }
    }

    /**
     * Tests: the z-order as placement just set it, with the layer's values now. Read without
     * observation, so the placement never follows the lift's frames (in the app the sink is null).
     */
    private fun report() {
        val p = Snapshot.withoutReadObservation { progress.floatValue }
        val m = if (moves()) p else 0f
        TvLiftDebug.sink?.invoke(TvLiftSample(this, -risePx * m, 1f + (scale - 1f) * m, zIndex()))
    }

    private companion object {
        /** A lifted element's z-order among its siblings (they sit at 0). */
        const val LIFTED_Z = 1f
    }
}

/**
 * The TV kit's motion rule: animations snap with the animator duration scale at 0 (Settings ›
 * Developer options, or an accessibility "remove animations") or in power saver. Power saver is a
 * binder call: read at most every 2 s, and only when something is about to animate.
 */
internal object TvMotion {
    private var at = 0L
    private var saver = false

    /** True: jump to the end state, no frames in between. */
    fun still(context: Context): Boolean = !ValueAnimator.areAnimatorsEnabled() || powerSaver(context)

    private fun powerSaver(context: Context): Boolean {
        val now = SystemClock.uptimeMillis()
        if (at == 0L || now - at > POWER_READ_MS) {
            at = now
            saver = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }
        return saver
    }

    /** Tests: read power saver again on the next ask. */
    @VisibleForTesting
    internal fun forget() {
        at = 0L
    }

    private const val POWER_READ_MS = 2_000L
}

/** One lift as its layer (or placement) took it: [translationY] px (negative is up), [scale], [zIndex]. */
@VisibleForTesting
internal data class TvLiftSample(val node: Any, val translationY: Float, val scale: Float, val zIndex: Float)

/**
 * Tests only: every lift reports its values here as its layer / placement takes them. Null in the
 * app (one null check per layer update; nothing is allocated).
 */
@VisibleForTesting
internal object TvLiftDebug {
    @Volatile
    var sink: ((TvLiftSample) -> Unit)? = null
}
