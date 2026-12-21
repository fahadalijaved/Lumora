@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LocalListScrolling
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The page's glow colour: the activity's LumenHost palette (`art.glow`; the neutral silver of the
 * system palette with Living art off), provided by LumoraTheme. Unspecified: no host (a preview).
 */
val LocalLumoraGlow = compositionLocalOf { Color.Unspecified }

/**
 * Where a haloed M3 button (Button, FilledTonalButton...) sits: lumoraGlow on a button's modifier
 * sees the button's 48dp touch-target box (M3 pads a 40dp button with
 * minimumInteractiveComponentSize INSIDE the modifier), so the halo hugged an outline a few px
 * outside the visible pill and left a dark band of page between them, above and below the straight
 * edge (the Play link dialog, round 2). Inside this box the button lays out at its visible size (the
 * glow fits the pill), the box keeps the 48dp layout around it, and Compose's own touch-target
 * expansion still takes a tap in the padding to the button.
 */
@Composable
fun HaloTarget(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) { content() }
    }
}

/** The glow's sizes and strengths (docs/M3E_MIGRATION.md "Lumora light"). */
object LumoraGlowDefaults {
    /** Posters and cards: the halo reaches this far out of the outline. */
    val Halo: Dp = 12.dp

    /** Episode stills, small thumbs, cast photos: inside a card, so a shorter reach. */
    val HaloSmall: Dp = 8.dp

    /** The main actions (Play / Resume). */
    val HaloAction: Dp = 16.dp

    /** The Play / Resume halo at rest (a share of the full halo): the main action is always lit. */
    const val ACTION_REST = 0.5f

    /**
     * A channel's card at rest (Home's channel rows, Library's Favorite channels / Recently watched,
     * Channels' favourites): a share of the full halo in the channel's colour, so the same card is lit
     * the same way on every tab, never a plain dark box.
     */
    const val CHANNEL_REST = 0.45f

    /**
     * How far a tile's halo reaches while it is lit only at rest (a share of its halo): close to the
     * tile, so neighbours in a grid or row never merge into one band. Pressed / selected: the full reach.
     */
    const val TILE_REST_REACH = 0.5f

    /**
     * Home's, Movies' and Series' row tiles at rest (posters, ranked posters, Continue watching):
     * a share of the halo lit in the title's colour (its cached palette, else the page's), as the
     * catalog grids' posters (LumoraGridDefaults.PosterGlowRest), so the rows under the lit hero
     * never read as bare flat posters (round 1 critics, Home). Kept close to each tile by
     * [TILE_REST_REACH]; pressed / selected still light it in full.
     */
    const val ROW_REST = 0.35f

    /**
     * The player's play / pause over the picture: lit in full at rest and reaching further. At
     * [ACTION_REST] its halo vanished over a bright picture (round 4), where the deck's, on its own
     * dark surface, read clearly.
     */
    const val ACTION_REST_OVER_ART = 1f

    /** The reach of that halo over the picture. */
    val HaloActionOverArt: Dp = 22.dp

    /**
     * The halo's alpha where it leaves the outline, at full strength (selected / focused). Low at the
     * edge and spread wide (GlowMasks.falloff): light coming off the picture, never a band that reads
     * as a stroke. At 0.5 with a fast falloff the bright first few px read as a coloured frame around
     * every poster and plate (round 1 and tiles round 2 critics).
     */
    const val PEAK = 0.4f

    /**
     * Kept for reference only: the stroked rim is gone (tiles round 2: even at 45% the 1.5dp rim
     * over the art read as an outlined box, "a blue ring on Inception, gold on Shawshank"). The
     * light is the halo alone; `rim` on [lumoraGlow] is accepted and ignored.
     */
    const val RIM_ALPHA = 0.45f

    /** An inner bloom (a clipped host: the Now card) is softer: it lies over the art. */
    const val PEAK_INNER = 0.42f

    /** Pressed lights the halo to this share (selected and focused take all of it). */
    const val PRESS_LEVEL = 0.75f

    /** The rim while pressed (dp; at least 2px). The View tiles' GlowEdge reads it from here. */
    const val PRESS_DP = 1f

    /** The rim while selected / focused / hovered (dp; at least 2px). GlowEdge reads it from here. */
    const val WIDE_DP = 1.5f

    /** White 70%: the glow before any palette is known (dark; Lumora is always dark). GlowEdge's too. */
    const val UNKNOWN_DARK = 0xB3FFFFFF.toInt()

    /**
     * Lighting up, the halo's reach starts at this share of [Halo] and springs out to all of it
     * (W4-MOTION: the light grows from the rim on press, focus and selection).
     */
    const val REACH_FROM = 0.3f

    /** The reach never springs past this share (the fast spatial spring's overshoot, clamped). */
    const val REACH_MAX = 1.12f
}

/**
 * Renders every glow at full strength (selected), for the screen renders only: one state read per
 * draw, false in the app.
 */
@VisibleForTesting
object LumoraGlowDebug {
    var lit by mutableStateOf(false)
}

/**
 * Lumora's glow edge in Compose (docs/M3E_MIGRATION.md "Lumora light"): the View tiles' GlowEdge
 * (docs/DESIGN_IDENTITY.md "As built" C) ported, plus a soft halo so M3E's flat surfaces read as lit.
 *
 * | state | halo (behind, outside the outline) |
 * |---|---|
 * | rest | none, or [rest] of it (the main actions, channel cards) |
 * | pressed | [LumoraGlowDefaults.PRESS_LEVEL] |
 * | [selected] / focused / hovered | all of it |
 *
 * No stroked rim (tiles round 2): a coloured line over the art's edge read as an outlined box, not
 * light coming from the picture. [rim] is kept for callers and ignored.
 *
 * In on the fast effects spring, out on the default one (GlowEdge's 90 / 240 ms); the colour
 * cross-fades on the fast one when a title's palette arrives (a real move: more than a few units
 * on a channel); a change of the page's colour or the theme's accent snaps (W5-TILES: a page
 * switching its scheme gave every tile on it a new Animatable and a coroutine). Lighting up from
 * dark, the halo also GROWS out of the
 * rim (W4-MOTION): its reach starts at [LumoraGlowDefaults.REACH_FROM] and springs out on the fast
 * spatial spring (a hair past full, then still); going out it keeps its reach and fades. Animations
 * off or power saver: it snaps.
 *
 * The colour: [color] when given (a mood's); else the tile's own title ([key]: PaletteStore.cached at
 * once, PaletteStore.of — Coil's cache only, never a fetch — the first time it lights up, never on
 * bind; [backdrop] / [poster] are the pictures it may read); else the page's ([LocalLumoraGlow], or
 * the theme's primary where no host palette is provided, or where the page's is grey). Without a
 * title colour the halo is a little softer (never grey: a grey ring read as an outlined box). The
 * halo starts at [LumoraGlowDefaults.PEAK] and spreads over its whole reach: light, not a stroke.
 *
 * W5-TILES, quiet while the list scrolls: resting glows HOLD (docs/M3E_MIGRATION.md "Performance
 * (W5)" rule 6). The halo lit at [rest] (ROW_REST, CHANNEL_REST, ACTION_REST) keeps its level the
 * whole time, so a scroll's start and end redraw nothing, and a colour that changes while the
 * page's list scrolls (a card's art landing as it scrolls in) snaps instead of cross-fading: a fling
 * starts no Animatable, coroutine or per-frame redraw per tile. [LocalListScrolling] is read only
 * there, when a colour would fade (never in draw). Pressed, selected and focused light as ever.
 *
 * [currentShape] lets a moving clip supply its actual shape at draw time. The halo follows
 * the outline's bounds as well as its corners, even for a narrow mask inside a larger item.
 *
 * Cheap: at rest it only reads two states and draws the content. Lit, the halo is ONE pre-built
 * alpha-8 mask per (radius, reach) for the whole app, drawn as nine slices (any size, so a button
 * that widens on press needs no new mask) with the paint's colour: no blur, RenderEffect, shader or
 * allocation per frame, no infinite animation. Place it BEFORE the element's `clip` (the halo lies
 * outside it); [inner] blooms inward instead, for a host that clips its own outline (the Now card).
 */
@Composable
fun Modifier.lumoraGlow(
    shape: Shape,
    interaction: InteractionSource? = null,
    selected: Boolean = false,
    key: String? = null,
    backdrop: String? = null,
    poster: String? = null,
    color: Color = Color.Unspecified,
    rest: Float = 0f,
    halo: Dp = LumoraGlowDefaults.Halo,
    rim: Boolean = true,
    inner: Boolean = false,
    currentShape: (() -> Shape)? = null,
): Modifier {
    if (!LumoraPrefs.glow(LocalContext.current)) return this
    val motion = MaterialTheme.motionScheme
    // The page's glow; with no host palette (a sheet's own window, a preview), the theme's primary,
    // which is the same seed's colour: never a plain white frame.
    val page = LocalLumoraGlow.current.takeIf { it.isSpecified } ?: MaterialTheme.colorScheme.primary
    return this then LumoraGlowElement(
        shape = shape,
        currentShape = currentShape,
        interaction = interaction,
        selected = selected,
        key = key,
        backdrop = backdrop,
        poster = poster,
        fixed = if (color.isSpecified) color.toArgb() else 0,
        page = if (page.isSpecified) page.toArgb() else 0,
        accent = MaterialTheme.colorScheme.primary.toArgb(),
        rest = rest.coerceIn(0f, 1f),
        halo = halo,
        rim = rim,
        inner = inner,
        inSpec = motion.fastEffectsSpec(),
        outSpec = motion.defaultEffectsSpec(),
        growSpec = motion.fastSpatialSpec(),
    )
}

private data class LumoraGlowElement(
    val shape: Shape,
    val currentShape: (() -> Shape)?,
    val interaction: InteractionSource?,
    val selected: Boolean,
    val key: String?,
    val backdrop: String?,
    val poster: String?,
    val fixed: Int,
    val page: Int,
    val accent: Int,
    val rest: Float,
    val halo: Dp,
    val rim: Boolean,
    val inner: Boolean,
    val inSpec: AnimationSpec<Float>,
    val outSpec: AnimationSpec<Float>,
    val growSpec: AnimationSpec<Float>,
) : ModifierNodeElement<LumoraGlowNode>() {
    override fun create() = LumoraGlowNode(this)

    override fun update(node: LumoraGlowNode) = node.update(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "lumoraGlow"
        properties["selected"] = selected
        properties["key"] = key
    }
}

private class LumoraGlowNode(e: LumoraGlowElement) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var shape = e.shape
    private var currentShape = e.currentShape
    private var interaction = e.interaction
    private var selected = e.selected
    private var key = e.key
    private var backdrop = e.backdrop
    private var poster = e.poster
    private var fixed = e.fixed
    private var page = e.page
    private var accent = e.accent
    private var rest = e.rest
    private var halo = e.halo
    private var rim = e.rim
    private var inner = e.inner
    private var inSpec = e.inSpec
    private var outSpec = e.outSpec
    private var growSpec = e.growSpec

    /**
     * 0 at rest, 1 lit (pressed / selected / focused): an Animatable only once the light has moved
     * (a tile at rest holds none, W5-TILES); while null the light is still at [litAt].
     */
    private var lit: Animatable<Float, AnimationVector1D>? = null
    private var litAt = 0f

    /** The halo's reach, a share of [halo]: grows from the rim when it lights up from dark. Null: all of it (1). */
    private var reach: Animatable<Float, AnimationVector1D>? = null

    /** Selected, focused or hovered: the 1.5dp rim and the full halo. */
    private var wide = false
    private var presses = 0
    private var focuses = 0
    private var hovers = 0
    private var watching: Job? = null

    // The colour: from -> to over colorT (a cross-fade when a palette arrives).
    private var colorFrom = LumoraGlowDefaults.UNKNOWN_DARK
    private var colorTo = LumoraGlowDefaults.UNKNOWN_DARK
    /** The colour's cross-fade (0 -> 1); null when settled on [colorTo] (no Animatable at rest). */
    private var colorT: Animatable<Float, AnimationVector1D>? = null
    private var askedFor: String? = null
    private var living = true

    /**
     * The colour is a title's (its palette, or a fixed one). Without one (the page's colour, the
     * theme's accent; never grey) the rim and the halo light at [UNTITLED_LEVEL].
     */
    private var titled = false

    // Geometry, cached per size / shape (never per frame).
    private var geoSize = Size.Unspecified
    private var geoDir: LayoutDirection? = null
    private var geoShape: Shape? = null
    private var geoBounds: ComposeRect? = null
    private var radius = 0f
    private var mask: GlowMask? = null
    private var maskKey = Long.MIN_VALUE

    private val paint = Paint()
    private val dst = RectF()

    override fun onAttach() {
        val ctx = currentValueOf(LocalContext)
        living = LumoraPrefs.livingArt(ctx)
        presses = 0
        focuses = 0
        hovers = 0
        askedFor = null
        val c = baseColor()
        colorFrom = c
        colorTo = c
        colorT = null
        // Shown as it is now (a selected tile is lit on its first frame), animated from here on.
        // Reused for another lazy item, these fields may still be the LAST item's (Compose reattaches
        // a reused node before it hands it the new element): seeded from them anyway, because when the
        // new element equals the old one no update follows and they are right; when one follows,
        // update() sets the new item's state at once (setLit), never through a launched animation.
        wide = selected
        lit = null
        litAt = if (selected) 1f else 0f
        reach = null
        if (selected) resolve()
        watch()
        invalidateDraw()
    }

    /**
     * Reused for another item of a lazy list (onReset) and not drawn since: an [update] in that
     * window is the new item's first state and SETS it (no animation, no launched snap). It ends at
     * the first draw after the reuse, so a skipped update (the new element equal to the old one)
     * never leaves it set for a later, unrelated update. The bug it closes: the last item's
     * selection carried onto the new one (S23 E4's still lit like Play's S1 E1, W3-POLISH-A):
     * onAttach seeded `lit` from the old item's [selected] and the correcting snap was a coroutine
     * launched on the node's scope, which a reuse inside a lazy list's prefetch / reattach could
     * leave unrun.
     */
    private var reused = false

    override fun onReset() {
        // Reused for another item of a lazy list: nothing of the last one carries over (the
        // counters too: an Unfocus / Exit / Release of the last item never comes to this one).
        lit = null
        litAt = 0f
        reach = null
        wide = false
        presses = 0
        focuses = 0
        hovers = 0
        askedFor = null
        reused = true
    }

    fun update(e: LumoraGlowElement) {
        val keyChanged = e.key != key
        val sourceChanged = e.interaction != interaction
        val colorChanged = e.fixed != fixed || e.page != page || e.accent != accent
        shape = e.shape
        currentShape = e.currentShape
        interaction = e.interaction
        selected = e.selected
        key = e.key
        backdrop = e.backdrop
        poster = e.poster
        fixed = e.fixed
        page = e.page
        accent = e.accent
        rest = e.rest
        halo = e.halo
        rim = e.rim
        inner = e.inner
        inSpec = e.inSpec
        outSpec = e.outSpec
        growSpec = e.growSpec
        if (!isAttached) {
            // Detached (a reuse handing over the new element before onAttach): onAttach seeds
            // from these fields, so nothing of the last item is left to correct.
            return
        }
        if (sourceChanged) {
            watching?.cancel()
            presses = 0
            focuses = 0
            hovers = 0
            watch()
        }
        if (keyChanged) {
            // Another title in this place: its colour (or the page's) at once, never the last one's.
            askedFor = null
            val c = baseColor()
            colorFrom = c
            colorTo = c
            colorT = null
            invalidateDraw()
        } else if (colorChanged) {
            // Only a title's colour cross-fades (the tile's own palette, now cached, or a fixed one
            // that arrived). The page's colour and the theme's accent (also when a caller passes the
            // accent as its fixed colour) snap: a page switching its scheme, or the shell's chrome
            // following a fade frame by frame, starts nothing per tile.
            val c = baseColor()
            setColor(c, animate = titled && !(fixed != 0 && fixed == accent))
        }
        target(animate = !keyChanged && !reused)
        reused = false
    }

    private fun watch() {
        val src = interaction ?: return
        watching = coroutineScope.launch {
            src.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = max(0, presses - 1)
                    is FocusInteraction.Focus -> focuses++
                    is FocusInteraction.Unfocus -> focuses = max(0, focuses - 1)
                    is HoverInteraction.Enter -> hovers++
                    is HoverInteraction.Exit -> hovers = max(0, hovers - 1)
                    else -> return@collect
                }
                target(animate = true)
            }
        }
    }

    private fun target(animate: Boolean) {
        val w = selected || focuses > 0 || hovers > 0
        val on = w || presses > 0
        if (w != wide) {
            wide = w
            invalidateDraw()
        }
        if (on) resolve()
        val t = if (on) 1f else 0f
        if ((lit?.targetValue ?: litAt) == t) return
        if (!animate || snapNow()) {
            setLit(t)
            return
        }
        if (on && rest <= EPS && litValue() < GROW_BELOW) {
            // From (near) dark: the halo grows out of the rim on the spatial spring while it fades in.
            // A tile lit at rest (channel plates, main actions, glowRest tiles) already shows its halo
            // at full reach: it only brightens (shrinking it to the rim read as a pop on every press).
            // A fresh one, at the rim in this very frame (a press, not a frame: never per frame).
            val r = Animatable(LumoraGlowDefaults.REACH_FROM)
            reach = r
            coroutineScope.launch {
                r.animateTo(1f, growSpec)
                // Out in full: back to holding nothing.
                if (reach === r) reach = null
            }
        }
        // Made on the first change of light (a tile at rest holds none); drawn from the next frame.
        val a = lit ?: Animatable(litAt).also {
            lit = it
            invalidateDraw()
        }
        coroutineScope.launch {
            a.animateTo(t, if (on) inSpec else outSpec)
            // Settled: the value stays, the Animatable goes (a tile back at rest holds none).
            if (lit === a) {
                litAt = t
                lit = null
            }
        }
    }

    private fun litValue(): Float = lit?.value ?: litAt

    /**
     * The light at [t] now, synchronously: a fresh Animatable (an animation still running on the old
     * one moves only that one) and a redraw. A launched snapTo could be left unrun on a reuse.
     */
    private fun setLit(t: Float) {
        lit = null
        litAt = t
        reach = null
        invalidateDraw()
    }

    /** Animations off, or power saver: changes snap. */
    private fun snapNow(): Boolean =
        !ValueAnimator.areAnimatorsEnabled() || (isAttached && GlowPower.saver(currentValueOf(LocalContext)))

    /** The colour before any extraction: the given one, the title's cached palette, the page's, or "not known". */
    private fun baseColor(): Int {
        titled = true
        if (fixed != 0) return fixed
        val k = key
        if (living && k != null) {
            PaletteStore.cached(k)?.let {
                askedFor = k
                return it.art.glow
            }
        }
        // No title colour: the page's when it is a colour, else the theme's accent (never the grey
        // and white "not known"), and no rim.
        titled = false
        if (k != null) return LumoraGlowDefaults.UNKNOWN_DARK
        if (page != 0 && chroma(page) >= MIN_CHROMA) return page
        if (accent != 0) return accent
        return if (page != 0) page else LumoraGlowDefaults.UNKNOWN_DARK
    }

    /** First light: the tile's own palette (memory, disk, then a small decode of the art Coil already holds). */
    private fun resolve() {
        if (fixed != 0 || !living || !isAttached) return
        val k = key ?: return
        if (askedFor == k) return
        askedFor = k
        PaletteStore.cached(k)?.let {
            titled = true
            setColor(it.art.glow, animate = true)
            return
        }
        val ctx = currentValueOf(LocalContext)
        val bd = backdrop
        val ps = poster
        coroutineScope.launch {
            val p = try {
                PaletteStore.of(ctx, k, bd, ps)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (key != k) return@launch
            if (p == null) {
                // Not in Coil's cache yet: ask again the next time it lights up.
                askedFor = null
                return@launch
            }
            titled = true
            setColor(p.art.glow, animate = true)
        }
    }

    /**
     * The colour to [c]: cross-faded when [animate] and it is a real move (more than [COLOR_STEP] on
     * a channel) on a glow that shows; a fade already running takes the new end as it is (no new
     * Animatable or coroutine for a colour that moves again mid-fade). Otherwise it snaps, allocating
     * nothing, and redraws only a glow that shows. While the page's list scrolls it always snaps
     * (and ends a fade that was running): the tile is moving, and a fling starts nothing per tile.
     */
    private fun setColor(c: Int, animate: Boolean) {
        if (c == colorTo) return
        val shown = litValue() > 0f || rest > 0f || LumoraGlowDebug.lit
        val now = currentColor()
        val running = colorT?.isRunning == true
        when {
            !animate || !shown || !isAttached || !realMove(now, c) || snapNow() || listScrolling() -> {
                colorFrom = c
                colorTo = c
                colorT = null
            }
            running -> colorTo = c
            else -> {
                colorFrom = now
                colorTo = c
                val t = Animatable(0f)
                colorT = t
                coroutineScope.launch {
                    t.animateTo(1f, inSpec)
                    if (colorT === t) colorT = null
                }
            }
        }
        if (shown) invalidateDraw()
    }

    private fun currentColor(): Int {
        val t = colorT?.value ?: return colorTo
        return if (t >= 1f) colorTo else lerpArgb(colorFrom, colorTo, t)
    }

    /**
     * Whether the page's list is scrolling right now ([LocalListScrolling]), read only when a colour
     * would cross-fade: a plain read outside draw and composition, so a scroll's start and end
     * invalidate nothing here.
     */
    private fun listScrolling(): Boolean = isAttached && currentValueOf(LocalListScrolling).value

    override fun ContentDrawScope.draw() {
        // Drawn: the reuse's first state is in place, later updates animate again.
        reused = false
        val forced = LumoraGlowDebug.lit
        // Renders light every glow without a press: the tile's own colour is looked up as a press
        // would (once per key), so they show the title's colour, not the page's.
        if (forced && key != null && askedFor != key) afterDraw { resolve() }
        val l = if (forced) 1f else litValue()
        val w = forced || wide
        // The resting halo is drawn at [rest] whether or not the list scrolls (it holds: rule 6).
        val level = max(rest, l * (if (w) 1f else LumoraGlowDefaults.PRESS_LEVEL)) * (if (titled) 1f else UNTITLED_LEVEL)
        // A tile with no title colour (a poster-less placeholder) lights the same way in the page's
        // colour, a little softer: a grid where only some tiles had a rim looked uneven.
        if (level <= EPS) {
            drawContent()
            return
        }
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) {
            drawContent()
            return
        }
        measureShape()
        val color = currentColor()
        val reachNow = if (forced) 1f else (reach?.value ?: 1f).coerceIn(LumoraGlowDefaults.REACH_FROM, LumoraGlowDefaults.REACH_MAX)
        // A tile lit at rest (glowRest posters, channel plates) keeps its halo close to its own edge
        // and reaches out in full only as it lights: at full reach the halos of a grid's neighbours
        // met in the gutters and read as one boxed band around each row (round 1 critics, Discover
        // unfolded). The main actions (rim = false) keep their full resting halo.
        val grow = if (!forced && rim && !inner && rest > EPS) {
            reachNow * (LumoraGlowDefaults.TILE_REST_REACH + (1f - LumoraGlowDefaults.TILE_REST_REACH) * l.coerceIn(0f, 1f))
        } else reachNow
        if (!inner) drawHalo(level, color, grow)
        drawContent()
        if (inner) drawHalo(level, color, grow)
    }

    /** Runs [block] after this draw (never state changes inside draw). Renders only. */
    private fun afterDraw(block: () -> Unit) {
        if (isAttached) coroutineScope.launch { block() }
    }

    /** The outline's corner radius, read again only when the size, direction or shape changes. */
    private fun ContentDrawScope.measureShape() {
        val s = currentShape?.invoke() ?: shape
        if (s is CornerBasedShape) {
            geoShape = null
            geoBounds = null
            // No outline object: the corner size alone (a button that widens on press allocates nothing).
            radius = s.topStart.toPx(size, this)
            return
        }
        if (size == geoSize && layoutDirection == geoDir && s === geoShape) return
        geoSize = size
        geoDir = layoutDirection
        geoShape = s
        val o = s.createOutline(size, layoutDirection, this)
        geoBounds = o.bounds
        radius = when (o) {
            is Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
            is Outline.Rectangle -> 0f
            is Outline.Generic -> min(size.width, size.height) / 4f
        }
    }

    private fun ContentDrawScope.drawHalo(level: Float, color: Int, grow: Float) {
        val bounds = geoBounds
        if (bounds != null && bounds.isEmpty) return
        val w = bounds?.width ?: size.width
        val h = bounds?.height ?: size.height
        val half = min(w, h) / 2f
        // Floored: rounded up, a pill's two corner slices overlapped by a pixel row and that row
        // was drawn twice (a bright hairline across the halo at the pill's middle).
        val r = floor(min(radius, half)).toInt()
        val s = halo.toPx().roundToInt().coerceAtLeast(2)
        val p = if (inner) min(max(r, s), half.toInt()) else r
        val k = GlowMasks.packKey(r, s, p, inner)
        val m = if (k == maskKey) mask else GlowMasks.get(k, r, s, p, inner).also {
            mask = it
            maskKey = k
        }
        m ?: return
        val peak = if (inner) LumoraGlowDefaults.PEAK_INNER else LumoraGlowDefaults.PEAK
        val a = ((color ushr 24) * level * peak).roundToInt().coerceIn(0, 255)
        if (a == 0) return
        paint.reset()
        paint.isFilterBitmap = true
        paint.color = color
        paint.alpha = a
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            if (bounds == null || (bounds.left == 0f && bounds.top == 0f)) {
                m.draw(canvas, w, h, paint, dst, grow)
            } else {
                canvas.save()
                canvas.translate(bounds.left, bounds.top)
                m.draw(canvas, w, h, paint, dst, grow)
                canvas.restore()
            }
        }
    }

    private companion object {
        const val EPS = 0.004f

        /** Lighting up from under this, the halo grows from the rim (else it is already out). */
        const val GROW_BELOW = 0.5f

        /**
         * A colour move worth a cross-fade: more than this on a channel (0..255). Smaller steps (a
         * colour that follows a fade frame by frame, a rounding) snap.
         */
        const val COLOR_STEP = 6

        fun realMove(a: Int, b: Int): Boolean =
            channelMove(a, b, 24) || channelMove(a, b, 16) || channelMove(a, b, 8) || channelMove(a, b, 0)

        private fun channelMove(a: Int, b: Int, shift: Int): Boolean =
            abs((a ushr shift and 0xFF) - (b ushr shift and 0xFF)) > COLOR_STEP

        /** The halo without a title colour: a little softer (it is the page's light, not the title's). */
        const val UNTITLED_LEVEL = 0.8f

        /** Below this (max - min channel, 0..255) a colour is grey: the accent stands in for it. */
        const val MIN_CHROMA = 40

        fun chroma(c: Int): Int {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return maxOf(r, g, b) - minOf(r, g, b)
        }
        const val MIN_RIM_PX = 2f

        /** A per-channel blend (no allocation: it runs in draw during the colour's cross-fade). */
        fun lerpArgb(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int): Int {
                val x = a ushr shift and 0xFF
                val y = b ushr shift and 0xFF
                return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            }
            return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}

/** Power saver, read at most every 2 s (a binder call), only when a glow is about to animate. */
private object GlowPower {
    private var at = 0L
    private var saver = false

    fun saver(c: Context): Boolean {
        val now = SystemClock.uptimeMillis()
        if (at == 0L || now - at > 2_000L) {
            at = now
            saver = c.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }
        return saver
    }
}

/**
 * The halos' masks, app-wide: one alpha-8 bitmap per (radius, reach, inner extent, inner), a rounded
 * square whose straight edges are one mask pixel long, so it draws any size as nine slices. Built
 * the first time something of that shape lights up (well under a millisecond), at most [MAX] kept.
 * Main thread only.
 */
private object GlowMasks {
    private const val MAX = 24

    private val cache = object : LinkedHashMap<Long, GlowMask>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, GlowMask>?) = size > MAX
    }

    fun get(key: Long, r: Int, s: Int, p: Int, inner: Boolean): GlowMask =
        cache[key] ?: build(r.toFloat(), s.toFloat(), p.toFloat(), inner).also { cache[key] = it }

    fun packKey(r: Int, s: Int, p: Int, inner: Boolean): Long =
        (r.toLong() and 0xFFFFF shl 42) or (p.toLong() and 0xFFFFF shl 22) or (s.toLong() and 0x1FFFFF shl 1) or (if (inner) 1L else 0L)

    /**
     * The falloff from the edge (t = 0) to the reach (t = 1): it eases from the edge and tails off
     * softly over the whole reach (an exponential bloom, 0 at the end). A Gaussian held its full
     * strength over the first third of the reach, and that flat band read as a hard outline; a
     * steep exponential (3.2) packed the light into the first few px, which read as a coloured
     * frame (tiles round 2). 1.8 spreads it out: a glow around the picture, not a ring.
     */
    private fun falloff(t: Float): Float {
        if (t >= 1f) return 0f
        val e = exp(-FALL * t)
        return ((e - EF) / (1f - EF)).coerceIn(0f, 1f)
    }

    private const val FALL = 1.8f
    private val EF = exp(-FALL)

    /** Signed distance (px) to a rounded rect centred at 0 with half-sizes [hx] x [hy] and radius [r]: > 0 outside. */
    private fun sdf(x: Float, y: Float, hx: Float, hy: Float, r: Float): Float {
        val qx = abs(x) - (hx - r)
        val qy = abs(y) - (hy - r)
        val ox = max(qx, 0f)
        val oy = max(qy, 0f)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - r
    }

    private fun build(r: Float, s: Float, p: Float, inner: Boolean): GlowMask {
        // One mask pixel per k screen pixels: about 12 across the reach.
        val k = max(1f, floor(s / 12f))
        val ext = if (inner) 0f else s
        val cm = ceil((p + ext) / k).toInt().coerceAtLeast(1)
        val n = 2 * cm + 1
        // The shape's edge lies p inside the corner slice's inner side (the middle pixel is the straight part).
        val half = p + k / 2f
        val rr = min(r, half)
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8)
        val row = bmp.rowBytes
        val bytes = ByteArray(row * n)
        // Outward halos are hollow past a few pixels inside the edge: under a see-through surface
        // nothing is tinted, and the element's own anti-aliased edge never shows a dark seam.
        val hollow = 1.5f * k
        val c0 = n / 2f
        for (j in 0 until n) {
            val y = (j + 0.5f - c0) * k
            for (i in 0 until n) {
                val x = (i + 0.5f - c0) * k
                val d = sdf(x, y, half, half, rr)
                val a = if (inner) {
                    if (d >= 0f) 0f else falloff(-d / s)
                } else when {
                    d >= 0f -> falloff(d / s)
                    d > -hollow -> 1f
                    else -> 0f
                }
                bytes[j * row + i] = (a * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        bmp.prepareToDraw()
        return GlowMask(bmp, cm, n, p, cm * k - p)
    }
}

/**
 * One mask and its nine slices: [cm] mask pixels of corner, one middle pixel (stretched along the
 * edges), [cm] of corner again. The corners take [p] px inside the outline and [e] px outside it.
 */
private class GlowMask(val bitmap: Bitmap, cm: Int, n: Int, private val p: Float, private val e: Float) {
    private val cuts = intArrayOf(0, cm, cm + 1, n)
    private val src = Rect()

    private fun edge(i: Int, size: Float, out: Float): Float = when (i) {
        0 -> -out
        1 -> p
        2 -> size - p
        else -> size + out
    }

    /**
     * Draws the halo around a [w] x [h] outline at 0,0 with [paint]'s colour (an alpha mask takes it).
     * [grow]: the outer reach's share (the halo growing out of the rim; 1 = as built).
     */
    fun draw(canvas: android.graphics.Canvas, w: Float, h: Float, paint: Paint, dst: RectF, grow: Float = 1f) {
        val out = e * grow
        for (row in 0..2) {
            val top = edge(row, h, out)
            val bottom = edge(row + 1, h, out)
            if (bottom - top <= 0f) continue
            for (col in 0..2) {
                // The middle is empty (inside the outline, past the hollow / the inner reach).
                if (row == 1 && col == 1) continue
                val left = edge(col, w, out)
                val right = edge(col + 1, w, out)
                if (right - left <= 0f) continue
                src.set(cuts[col], cuts[row], cuts[col + 1], cuts[row + 1])
                dst.set(left, top, right, bottom)
                canvas.drawBitmap(bitmap, src, dst, paint)
            }
        }
    }
}

/**
 * The glow's halo drawn on its own (W4-MOTION: the hero's bloom): the same app-wide nine-slice mask
 * as [lumoraGlow], around a [w] x [h] rounded outline ([radiusPx]) at 0,0, reaching [reachPx] out,
 * in [color] at [level] of [LumoraGlowDefaults.PEAK]. [paint] and [dst] are the caller's (reused:
 * nothing is allocated per frame). Main thread only.
 */
internal fun drawLumoraHalo(
    canvas: android.graphics.Canvas,
    w: Float,
    h: Float,
    radiusPx: Float,
    reachPx: Float,
    color: Int,
    level: Float,
    paint: Paint,
    dst: RectF,
) {
    if (w <= 0f || h <= 0f || level <= 0f) return
    val half = min(w, h) / 2f
    val r = floor(min(radiusPx, half)).toInt().coerceAtLeast(0)
    val s = reachPx.roundToInt().coerceAtLeast(2)
    val m = GlowMasks.get(GlowMasks.packKey(r, s, r, false), r, s, r, false)
    val a = ((color ushr 24) * level.coerceIn(0f, 1f) * LumoraGlowDefaults.PEAK).roundToInt().coerceIn(0, 255)
    if (a == 0) return
    paint.reset()
    paint.isFilterBitmap = true
    paint.color = color
    paint.alpha = a
    m.draw(canvas, w, h, paint, dst)
}
