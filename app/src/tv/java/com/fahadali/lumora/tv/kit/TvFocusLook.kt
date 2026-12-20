@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * The TV's glow sizes (TV wave 1, W1-LOOK): how far a halo reaches out of its outline. The TV's own,
 * beside LumoraGlowDefaults' phone sizes (12 / 8 / 16 / 22dp): seen from three metres, a focused
 * halo has to read at a glance. The rest levels are the phone's ([LumoraGlowDefaults]).
 *
 * Halos are focus-only on rows and grids (rest = 0); ONE resting halo per screen, on its main action
 * (TvPlayButton). Perf: a focused poster's halo is about 2% of a 1080p frame (the ring around a
 * 124 x 186dp lifted poster, the middle skipped), ~0.2 ms on the TCL; one app-wide alpha-8 mask per
 * (radius, reach) drawn as nine slices, no per-frame allocation, no blur.
 */
object TvGlow {
    /** Posters, wide cards, logo plates. */
    val CARD: Dp = 18.dp

    /** Episode stills and thumbs inside a panel or a card. */
    val STILL: Dp = 10.dp

    /** Full-width rows (settings, sources, menus, channels): a small halo around the lit row. */
    val ROW: Dp = 10.dp

    /** Buttons, icon buttons, chips. */
    val PILL: Dp = 14.dp

    /** The main action (Play / Resume / Continue): lit at rest too. */
    val ACTION: Dp = 20.dp

    /** The main action's halo at rest (a share of the full halo). */
    const val ACTION_REST: Float = LumoraGlowDefaults.ACTION_REST

    /** The main action over the moving picture (the player's play / pause): lit in full at rest. */
    const val ACTION_REST_OVER_ART: Float = LumoraGlowDefaults.ACTION_REST_OVER_ART

    /** A channel's card at rest. */
    const val CHANNEL_REST: Float = LumoraGlowDefaults.CHANNEL_REST
}

/**
 * THE focus look of a TV card (poster, wide card, still, logo plate): [tvLift] (up and a little
 * bigger, its z-order raised), then the Lumora glow ([lumoraGlow] with rest = 0 and a [TvGlow.CARD]
 * halo, lit by [interaction]'s focus / press), then the [shape] clip. The glow goes BEFORE the clip
 * (the halo lies outside it). No stroke, ever: lumoraGlow draws no rim (a coloured line over the art
 * read as an outlined box), and the TV never draws one of its own. No white outline, no white fill.
 *
 * The colour is lumoraGlow's own rule: the tile's title ([key], PaletteStore.keyFor(url): an episode
 * is its show; cached at once, else read from Coil's cache the first time it lights up, never on
 * bind; [backdrop] / [poster] are the pictures it may read), else the page glow (Lumora light's on
 * browse pages), else the scheme's primary.
 *
 * [interaction] must be the source the card's clickable / focusable uses (Modifier.tvClickable).
 * Use a RoundedCornerShape for clipped images: no MaterialShapes clip below API 33 (the Mi TV is 30).
 * [rest] above 0 only for the one card a screen celebrates (the playing episode's still).
 */
@Composable
fun Modifier.tvCardFocus(
    shape: Shape,
    interaction: InteractionSource,
    key: String? = null,
    backdrop: String? = null,
    poster: String? = null,
    selected: Boolean = false,
    rest: Float = 0f,
    halo: Dp = TvGlow.CARD,
    lift: TvLiftKind = TvLiftKind.CARD,
): Modifier = this
    .tvLift(lift, interaction)
    .lumoraGlow(shape, interaction, selected = selected, key = key, backdrop = backdrop, poster = poster, rest = rest, halo = halo)
    .clip(shape)

/**
 * THE focus look of a full-width TV row (a settings row, a source, a menu item, a channel): it lights
 * up and never moves. Focused, its fill fades from [rest] to [focused] (surfaceContainerHighest: a
 * tonal step of the page, never a white slab) on the fast effects spring, a small [TvGlow.ROW] halo
 * lights around it, and its z-order rises so the neighbours never cover the halo. No scale (its list
 * never clips it), no stroke.
 *
 * The fill is drawn in [shape] behind the row's content: give the row itself no container colour of
 * its own (pass it as [rest]). [interaction]: the row's clickable source.
 */
@Composable
fun Modifier.tvRowFocus(
    shape: Shape,
    interaction: InteractionSource,
    rest: Color = Color.Transparent,
    focused: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    halo: Dp = TvGlow.ROW,
): Modifier = this
    .tvLift(TvLiftKind.ROW, interaction)
    .lumoraGlow(shape, interaction, halo = halo)
    .tvFocusFill(shape, interaction, rest, focused)

/**
 * A fill in [shape] that fades from [rest] to [focused] while this element (or a focus target under
 * this modifier, or [interaction]) has focus. Drawn behind the content; the fade runs in draw only
 * (no recomposition). Animations off or power saver: it snaps. [tvRowFocus] and TvTextButton use it.
 */
@Composable
fun Modifier.tvFocusFill(
    shape: Shape,
    interaction: InteractionSource? = null,
    rest: Color = Color.Transparent,
    focused: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
): Modifier = this then TvFocusFillElement(shape, interaction, rest, focused, MaterialTheme.motionScheme.fastEffectsSpec())

private data class TvFocusFillElement(
    val shape: Shape,
    val interaction: InteractionSource?,
    val rest: Color,
    val focused: Color,
    val spec: AnimationSpec<Float>,
) : ModifierNodeElement<TvFocusFillNode>() {
    override fun create() = TvFocusFillNode(this)

    override fun update(node: TvFocusFillNode) = node.update(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocusFill"
    }
}

private class TvFocusFillNode(e: TvFocusFillElement) :
    Modifier.Node(), DrawModifierNode, FocusEventModifierNode, CompositionLocalConsumerModifierNode {

    private var shape = e.shape
    private var interaction = e.interaction
    private var rest = e.rest
    private var focused = e.focused
    private var spec = e.spec

    private var focusEvent = false
    private var focuses = 0
    private var lit = false

    /** 0 at rest, 1 focused: read in draw only. */
    private val level = mutableFloatStateOf(0f)
    private var running: Job? = null
    private var watching: Job? = null

    // The outline, made again only when the size, direction or shape changes (never per frame).
    private var outline: Outline? = null
    private var outlineSize = Size.Unspecified
    private var outlineDir: LayoutDirection? = null
    private var outlineShape: Shape? = null

    override fun onAttach() {
        focuses = 0
        focusEvent = false
        watch()
        target()
    }

    override fun onReset() {
        running?.cancel()
        running = null
        focuses = 0
        focusEvent = false
        lit = false
        level.floatValue = 0f
    }

    fun update(e: TvFocusFillElement) {
        val sourceChanged = e.interaction != interaction
        shape = e.shape
        interaction = e.interaction
        rest = e.rest
        focused = e.focused
        spec = e.spec
        if (sourceChanged && isAttached) {
            watching?.cancel()
            focuses = 0
            watch()
            target()
        }
        invalidateDraw()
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
        if (want == lit) return
        lit = want
        val to = if (want) 1f else 0f
        running?.cancel()
        if (!isAttached || TvMotion.still(currentValueOf(LocalContext))) {
            running = null
            level.floatValue = to
            return
        }
        val from = level.floatValue
        running = coroutineScope.launch { animate(from, to, 0f, spec) { v, _ -> level.floatValue = v } }
    }

    override fun ContentDrawScope.draw() {
        val l = level.floatValue.coerceIn(0f, 1f)
        val showRest = rest.isSpecified && rest.alpha > 0f
        val showFocus = focused.isSpecified && l > 0f
        if (showRest || showFocus) {
            if (size != outlineSize || layoutDirection != outlineDir || shape !== outlineShape || outline == null) {
                outline = shape.createOutline(size, layoutDirection, this)
                outlineSize = size
                outlineDir = layoutDirection
                outlineShape = shape
            }
            val o = outline!!
            // Two plain fills (the focused one at its share over the rest): no colour maths per frame.
            if (showRest) drawOutline(o, rest)
            if (showFocus) drawOutline(o, focused, alpha = l)
        }
        drawContent()
    }
}
