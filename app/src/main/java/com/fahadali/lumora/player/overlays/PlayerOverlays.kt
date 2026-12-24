@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player.overlays

import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.fahadali.lumora.R
import com.fahadali.lumora.player.controls.PlayerIcons
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.ArtPixels
import com.fahadali.lumora.ui.lumen.FieldBitmap
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The rest of the phone player's screen in Material 3 Expressive (W2-PLAYER-OVERLAYS), composed in
 * the controls' ComposeView (activity_player.xml `controls`) around PlayerControls, in the title's
 * dark scheme (LumoraTheme follows the player's LumenHost):
 *
 *  - [PlayerUnderlay], under the controls: the audio-only card, the double-tap ripple, the loading
 *    cover and the buffering LoadingIndicator. None of it takes a touch: taps fall through to the
 *    GestureLayer under the ComposeView (the controls and their Back still come up over the cover).
 *  - [PlayerOverlay], over them: the last lines said, the seek / zap indicator, the brightness /
 *    volume pill, the recap, "Still watching?" and "That's all for tonight" (the last three take
 *    every touch while they're up).
 *
 * Nothing animates while idle: the wavy fill and the equaliser run only while something loads or
 * plays, and the ripple only for a moment after a tap.
 */

/**
 * Under the controls: audio-only, the ripple, the loading cover, buffering. [busyNotice]: a busy
 * notice ("Reconnecting…", with its own LoadingIndicator) is up, and it replaces the centre
 * buffering indicator: one loading affordance per state (round 2 critics: two at once).
 */
@Composable
fun PlayerUnderlay(
    o: PlayerOverlaysState,
    modifier: Modifier = Modifier,
    busyNotice: Boolean = false,
    /** The title on show (the controls' heading): said under the indicator; empty: none. */
    title: String = "",
    /** Opening without a cover: the opening screen already shows the title at the top. */
    opening: Boolean = false,
) {
    Box(modifier.fillMaxSize()) {
        AudioOnlyLayer(o)
        RippleLayer(o)
        CoverLayer(o)
        if (o.buffering && !busyNotice) BufferingLayer(o, if (opening) "" else title)
    }
}

/**
 * Half-folded on a table: the deck below the hinge is there ([below]), so the cards that take the
 * whole screen (tonight's limit) carry on across the hinge, their choices on the deck
 * ([PlayerDeckOverlay]). PlayerActivity writes it.
 */
@Stable
class PlayerDeckSlot {
    var below by mutableStateOf(false)
}

/** Over the controls: the said card, the HUDs, the recap, "Still watching?", tonight's limit. */
@Composable
fun PlayerOverlay(
    o: PlayerOverlaysState,
    listener: PlayerOverlaysListener,
    modifier: Modifier = Modifier,
    deck: PlayerDeckSlot? = null,
) {
    Box(modifier.fillMaxSize()) {
        AgeLayer(o, Modifier.align(Alignment.TopEnd))
        SaidLayer(o, listener)
        IndicatorLayer(o)
        LevelLayer(o)
        RecapLayer(o, listener, deckBelow = deck?.below == true)
        StillWatchingLayer(o, listener)
        TonightLayer(o, listener, deckBelow = deck?.below == true)
    }
}

/**
 * Who the film is for, at the top as it begins (2026-12-23, asked for by the owner; the TV's is TvAgeCard): the age in the film's
 * colour, the board's own mark, what kind of film it is. It takes no touch, and steps aside for the controls.
 */
@Composable
private fun AgeLayer(o: PlayerOverlaysState, modifier: Modifier = Modifier) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val now = o.age
    var last by remember { mutableStateOf(now) }
    if (now != null) last = now
    AnimatedVisibility(
        visible = now != null && !o.controlsUp && !o.cover.shown,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.slowEffectsSpec()),
        modifier = modifier,
    ) {
        val a = last ?: return@AnimatedVisibility
        Row(
            Modifier
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(24.dp)
                .lumoraGlow(CircleShape, color = cs.primary, rest = 0.9f)
                .background(cs.surfaceContainer, CircleShape)
                .padding(start = 6.dp, top = 6.dp, end = 18.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                a.age, color = cs.onPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                modifier = Modifier.background(cs.primary, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(a.mark, color = cs.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                if (a.kinds.isNotEmpty()) Text(a.kinds, color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/**
 * The deck's half of the cards that take the whole screen (tonight's limit, the recap), composed
 * over the tabletop deck below the hinge: the same scrim and the title's pool carried across the
 * hinge, and the card's choices on the deck (Flex mode: words up top, hands below). Takes every
 * touch while it's up, so nothing on the deck (play, the channel list) works around the card.
 * Nothing composed (and no touch taken) otherwise.
 */
@Composable
fun PlayerDeckOverlay(o: PlayerOverlaysState, listener: PlayerOverlaysListener, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        RecapDeck(o, listener)
        TonightDeck(o, listener)
    }
}

/**
 * The recap's deck half: the pool from the hinge down, Replay and Play (the halo) and the reading
 * bar, in reach of the hands. A tap anywhere else plays, as on the picture's half.
 */
@Composable
private fun RecapDeck(o: PlayerOverlaysState, listener: PlayerOverlaysListener) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val recap = o.recap
    var last by remember { mutableStateOf(recap) }
    if (recap != null) last = recap
    AnimatedVisibility(
        visible = recap != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.fillMaxSize(),
    ) {
        val r = last ?: return@AnimatedVisibility
        Box(
            Modifier
                .fillMaxSize()
                .background(cs.surfaceContainerLowest)
                .titlePool(cs.surfaceContainerLowest, cs.primary, anchorY = 0f, top = 1f)
                .swallowTouches { listener.onRecapPlay() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(horizontal = 32.dp, vertical = 24.dp)
                    .widthIn(max = HOLD_W)
                    .fillMaxWidth(),
            ) {
                RecapChoices(r, listener)
                TimerLine(r.timer, Modifier.padding(top = 18.dp).fillMaxWidth(), drain = true)
            }
        }
    }
}

/** Tonight's deck half: the pool carried on from the hinge and the two choices. */
@Composable
private fun TonightDeck(o: PlayerOverlaysState, listener: PlayerOverlaysListener) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val t = o.tonight
    var last by remember { mutableStateOf(t) }
    if (t != null) last = t
    AnimatedVisibility(
        visible = t != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = ExitTransition.None,
        modifier = Modifier.fillMaxSize(),
    ) {
        val n = last ?: return@AnimatedVisibility
        Box(
            Modifier
                .fillMaxSize()
                .background(cs.surfaceContainerLowest)
                .titlePool(cs.surfaceContainerLowest, cs.primary, edge = TONIGHT_EDGE, anchorY = 0f)
                .swallowTouches(),
            contentAlignment = Alignment.Center,
        ) {
            TonightChoices(
                n, listener,
                Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(horizontal = 32.dp, vertical = 24.dp),
            )
        }
    }
}

/**
 * Buffering: the contained LoadingIndicator on a still pool of the title's colour (one cached
 * brush, nothing per frame), and under it the title and what's happening, in the cover's shaded
 * type, so a wait over a black screen still reads as this title (round 2 critics: a lone
 * indicator on black). The words step aside while the controls are up (they have the centre).
 */
@Composable
private fun BoxScope.BufferingLayer(o: PlayerOverlaysState, title: String) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val glow = cs.primary
    Box(
        Modifier.matchParentSize().drawWithCache {
            val mid = Offset(size.width / 2f, size.height / 2f)
            val r = minOf(size.width, size.height) * BUFFERING_POOL_RADIUS
            val pool = Brush.radialGradient(
                0f to glow.copy(alpha = BUFFERING_POOL_ALPHA),
                0.6f to glow.copy(alpha = BUFFERING_POOL_ALPHA * 0.35f),
                1f to Color.Transparent,
                center = mid,
                radius = r,
            )
            onDrawBehind { drawCircle(pool, r, mid) }
        },
    )
    LumoraLoading(Modifier.align(Alignment.Center), contained = true, size = BUFFERING)
    val words = !o.controlsUp
    val alpha by animateFloatAsState(if (words) 1f else 0f, motion.defaultEffectsSpec(), label = "bufferingWords")
    Column(
        Modifier
            .align(Alignment.Center)
            .padding(top = BUFFERING + 32.dp, start = 32.dp, end = 32.dp)
            .widthIn(max = SAID_MAX_W)
            .graphicsLayer { this.alpha = alpha }
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (title.isNotBlank()) Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(shadow = TextShade),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.player_buffering_status),
            style = MaterialTheme.typography.bodyMedium.copy(shadow = TextShade),
            color = White72,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = if (title.isNotBlank()) 4.dp else 0.dp),
        )
    }
}

private val White72 = Color.White.copy(alpha = 0.72f)
private val White85 = Color.White.copy(alpha = 0.85f)
private val Tabular = TextStyle(fontFeatureSettings = "tnum")

/** A soft shade under words that sit on artwork (the cover's episode and status lines). */
private val TextShade = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 1f), 8f)

/** Takes every touch (a card over the whole player), with no ripple of its own. */
private fun Modifier.swallowTouches(onTap: (() -> Unit)? = null): Modifier =
    pointerInput(onTap) { detectTapGestures(onTap = { onTap?.invoke() }) }

// ── (1) The loading cover ──

/**
 * The cover: a STILL field of the title's colours (Living art off: black), the backdrop at 38% over
 * it (first good art wins; the poster, blurred on Android 12+, stands in until the backdrop is in
 * and leaves from under it), the logo (or the name), the episode line, the wavy fill (the torrent's
 * share, then the buffer up to 95%; READY completes it) and the status line, invisible when empty
 * so nothing moves when a message arrives. Its words step aside while the controls are up (the top bar says the same), and for the
 * recap and the error card. Down: a 300 ms fade once the stream is ready, else at once. Sized from
 * the screen it is on (a fold re-lays it out).
 */
@Composable
private fun CoverLayer(o: PlayerOverlaysState) {
    val c = o.cover
    // Kept OUTSIDE the AnimatedVisibility, which drops its content when the cover goes down: the
    // same title coming back (next episode, another source) keeps its art put and its field as
    // built, no flash and no second fade (the field changes once, AB D.2).
    val art = remember { CoverArtAnim() }
    val field = remember { FieldPicture() }
    AnimatedVisibility(
        visible = c.shown,
        enter = EnterTransition.None,
        exit = if (c.fadeOut) fadeOut(tween(COVER_FADE_MS, delayMillis = COVER_FADE_DELAY_MS)) else ExitTransition.None,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            c.field?.let { StillField(it, field, Modifier.fillMaxSize()) }
            CoverArt(c, art)
            CoverContent(o)
        }
    }
}

/** The cover art's fades, outliving the cover's visibility. [settled]: the backdrop already shown. */
private class CoverArtAnim {
    val backA = Animatable(0f)
    val posterA = Animatable(POSTER_REST)
    var settled: ImageBitmap? = null
}

/** The blurred poster's resting alpha (no blur before Android 12: dimmer instead). */
private val POSTER_REST: Float
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) COVER_ART_ALPHA else POSTER_ALPHA_NO_BLUR

/** The still field's picture and the recipe / size it was built for, outliving the cover's visibility. */
private class FieldPicture {
    var picture by mutableStateOf<ImageBitmap?>(null)
    var builtFor: Triple<CoverField, Int, Int>? = null
}

@Composable
private fun CoverArt(c: LoadingCoverState, anim: CoverArtAnim) {
    val motion = MaterialTheme.motionScheme
    val back = c.backdrop
    val poster = c.poster
    val posterRest = POSTER_REST
    val backA = anim.backA
    val posterA = anim.posterA
    LaunchedEffect(back) {
        if (back == null) {
            anim.settled = null
            backA.snapTo(0f)
            posterA.snapTo(posterRest)
            return@LaunchedEffect
        }
        // Same title as before (next episode, another source): its art stays put, no flash.
        if (c.backdropInstant || back === anim.settled) {
            anim.settled = back
            backA.snapTo(COVER_ART_ALPHA)
            posterA.snapTo(0f)
            return@LaunchedEffect
        }
        // A new backdrop fades in (a cover dropped mid-fade snaps it when it comes back).
        anim.settled = back
        coroutineScope {
            launch { backA.animateTo(COVER_ART_ALPHA, motion.slowEffectsSpec()) }
            // The poster leaves a little later, from under it: the picture never dips to black.
            launch {
                delay(POSTER_LAG_MS)
                posterA.animateTo(0f, motion.slowEffectsSpec())
            }
        }
    }
    if (poster != null && (back == null || posterA.value > 0f)) {
        Image(
            poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = posterA.value }
                // RenderEffect on Android 12+ (Modifier.blur is a no-op before: dimmer instead).
                .blur(POSTER_BLUR, BlurredEdgeTreatment.Rectangle),
        )
    }
    if (back != null) {
        Image(
            back,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = backA.value },
        )
    }
}

@Composable
private fun CoverContent(o: PlayerOverlaysState) {
    val c = o.cover
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val target = when {
        c.contentHidden -> 0f
        o.controlsUp -> 0f
        else -> 1f
    }
    val alpha by animateFloatAsState(target, motion.defaultEffectsSpec(), label = "coverContent")
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // A soft dark pool behind the centre block: the words stay readable over a bright
            // backdrop (a yellow sky read as grey on yellow). One radial gradient, drawn only when
            // the cover draws (its alpha follows the words'), no layer, nothing per frame at rest.
            .drawWithCache {
                val w = size.width
                val h = size.height
                val r = minOf(w, h) * COVER_POOL_RADIUS
                val mid = Offset(w / 2f, h / 2f)
                val brush = Brush.radialGradient(
                    0f to Color.Black.copy(alpha = COVER_POOL_ALPHA),
                    0.55f to Color.Black.copy(alpha = COVER_POOL_ALPHA * 0.6f),
                    1f to Color.Transparent,
                    center = mid,
                    radius = r,
                )
                // An ellipse along the long side (the block is wider than tall in landscape).
                val sx = if (w > h) (w / h).coerceAtMost(COVER_POOL_STRETCH) else 1f
                val sy = if (h > w) (h / w).coerceAtMost(COVER_POOL_STRETCH) else 1f
                onDrawBehind {
                    if (alpha > 0f) scale(sx, sy, pivot = mid) { drawCircle(brush, r, mid, alpha = alpha) }
                }
            },
    ) {
        val logoW = min(maxWidth * 0.55f, LOGO_MAX_W)
        val logoH = min(maxHeight * 0.3f, LOGO_MAX_H)
        val titleW = maxWidth * 0.7f
        Column(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .graphicsLayer { this.alpha = alpha },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The logo once it's in (a fade), else the name; the same title keeps its logo.
            Crossfade(c.logo, animationSpec = motion.defaultEffectsSpec(), label = "coverLogo") { logo ->
                if (logo != null) {
                    Image(
                        logo,
                        contentDescription = c.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .sizeIn(maxWidth = logoW, maxHeight = logoH)
                            .aspectRatio(logo.width.toFloat() / logo.height.coerceAtLeast(1)),
                    )
                } else {
                    Text(
                        c.title,
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = titleW),
                    )
                }
            }
            c.episode?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge.copy(shadow = TextShade),
                    color = White85,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            // The fill: nothing to go by yet = the wave runs on its own; then the share so far.
            val p = c.progress
            val fill by animateFloatAsState(p, motion.slowEffectsSpec(), label = "coverFill")
            if (p <= 0f) {
                LinearWavyProgressIndicator(
                    modifier = Modifier.padding(top = 20.dp).width(FILL_W),
                    color = cs.primary,
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            } else {
                LinearWavyProgressIndicator(
                    progress = { fill },
                    modifier = Modifier.padding(top = 20.dp).width(FILL_W),
                    color = cs.primary,
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
            // Invisible (never gone) when empty: the logo doesn't jump when a message arrives.
            val status = c.status
            Text(
                status.ifEmpty { " " },
                style = MaterialTheme.typography.labelLarge.merge(Tabular).copy(shadow = TextShade),
                color = White85,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .graphicsLayer { this.alpha = if (status.isEmpty()) 0f else 1f }
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/**
 * The cover's light: ONE still field picture (FieldBitmap: the art in Coil's cache, toned dark,
 * blurred once) drawn scaled up with filtering, over the palette's flat deep colour until it's
 * built. No drift, no per-frame work, never a fetch (ArtPixels reads the cache only). A new recipe
 * cross-fades in once built; the old picture stays until then.
 */
@Composable
private fun StillField(spec: CoverField, held: FieldPicture, modifier: Modifier) {
    val ctx = LocalContext.current
    val motion = MaterialTheme.motionScheme
    val palette = spec.palette ?: remember(ctx) { ArtPalette.system(ctx) }
    val base = Color(palette.page(true).deep)
    BoxWithConstraints(modifier.background(base)) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val h = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        LaunchedEffect(spec, w, h) {
            val key = Triple(spec, w, h)
            // Built already for this recipe and size (the cover came back): keep it, no rebuild.
            if (held.builtFor == key && held.picture != null) return@LaunchedEffect
            held.picture = try {
                buildField(ctx, spec, palette, w, h)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            held.builtFor = key
        }
        Crossfade(held.picture, animationSpec = motion.slowEffectsSpec(), label = "field") { bmp ->
            if (bmp != null) {
                Image(
                    bmp,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.Low,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize())
            }
        }
    }
}

private suspend fun buildField(ctx: android.content.Context, spec: CoverField, palette: ArtPalette, w: Int, h: Int): ImageBitmap? {
    val app = ctx.applicationContext
    val px = ArtPixels.cached(app, spec.backdrop, 24, 14) ?: ArtPixels.cached(app, spec.poster, 16, 24) ?: return null
    val accentHue = Oklch.hue(Oklch.toLab(ArtPalette.system(app).art.accent))
    val tint = palette.page(true).mid
    return withContext(Dispatchers.Default) {
        FieldBitmap.build(
            px.argb, px.width, px.height, w, h, dark = true, neutral = palette.neutral, accentHue = accentHue, tint = tint,
            pureBlack = com.fahadali.lumora.data.ThemePrefs.pureBlack,
        )
            ?.let { f -> android.graphics.Bitmap.createBitmap(f.argb, f.width, f.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }
    }
}

// ── (4) Audio only ──

/**
 * Sound but no picture (radio, an audio-only file): the art in a 150dp rounded frame with Lumora's
 * glow, the name, and a little equaliser that moves while it plays ("Audio only"), over the title's
 * pool like its sibling overlays. The card steps back while the controls are up (they share the centre).
 */
@Composable
private fun AudioOnlyLayer(o: PlayerOverlaysState) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val a = o.audio
    var last by remember { mutableStateOf(a) }
    if (a != null) last = a
    AnimatedVisibility(
        visible = a != null,
        enter = fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f),
        exit = ExitTransition.None,
        modifier = Modifier.fillMaxSize(),
    ) {
        val card = last ?: return@AnimatedVisibility
        val dim by animateFloatAsState(if (o.controlsUp) AUDIO_DIM else 1f, motion.defaultEffectsSpec(), label = "audioDim")
        // The family's look (Still watching, Tonight, the recap): the title's darkest surface and a
        // still pool of its primary behind the card (one cached brush, nothing per frame). There is no
        // picture to show through, so the scrim is solid; only the card steps back under the controls.
        Box(
            Modifier.fillMaxSize().titlePool(cs.surfaceContainerLowest, cs.primary, edge = 1f),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp).graphicsLayer { alpha = dim },
            ) {
                val density = LocalDensity.current
                val px = with(density) { AUDIO_ART.roundToPx() }
                val art = rememberArt(card.art, px, px)
                val shape = RoundedCornerShape(28.dp)
                Box(
                    Modifier
                        .lumoraGlow(shape, rest = AUDIO_GLOW_REST, rim = false)
                        .size(AUDIO_ART)
                        .clip(shape)
                        .background(cs.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (art != null) {
                        // Station logos and radio art are mostly wide or transparent: fitted inside
                        // the tile with room around them (like the drawer's logo tiles), never cropped.
                        Image(art, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(AUDIO_ART_PAD))
                    } else {
                        Icon(LumoraIcons.audio, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(64.dp))
                    }
                }
                Text(
                    card.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 20.dp),
                )
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Equalizer(o.audioPlaying, Modifier.size(18.dp, 14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.audio_only), style = MaterialTheme.typography.bodyMedium, color = White72)
                }
            }
        }
    }
}

/** Three bars that move while sound plays and rest low when paused (no frames while paused). */
@Composable
private fun Equalizer(playing: Boolean, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    if (!playing) {
        Canvas(modifier) { bars(color) { 0.35f } }
        return
    }
    val t by rememberInfiniteTransition(label = "eq").animateFloat(
        0f, 1f, infiniteRepeatable(tween(EQ_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart), label = "eqT",
    )
    Canvas(modifier) {
        bars(color) { i ->
            val phase = (t * 2 * Math.PI + i * 2.1).toFloat()
            0.35f + 0.65f * ((kotlin.math.sin(phase) + 1f) / 2f)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.bars(color: Color, height: (Int) -> Float) {
    val n = 3
    val gap = size.width / (n * 2f - 1)
    for (i in 0 until n) {
        val h = size.height * height(i)
        drawRoundRect(color, Offset(i * gap * 2, size.height - h), Size(gap, h), CornerRadius(gap / 2, gap / 2))
    }
}

// ── (3) The double-tap ripple ──

/**
 * A double tap on a side (or a seek from the centre's buttons, the deck, a remote): a soft arc on
 * that side, three chevrons marching, the running total ("+30s") and a wave from the tap. Quick
 * taps the same way add up (the activity counts). Composed only for a moment after a tap.
 */
@Composable
private fun RippleLayer(o: PlayerOverlaysState) {
    val r = o.ripple ?: return
    val motion = MaterialTheme.motionScheme
    val shown = remember { Animatable(0f) }
    val wave = remember { Animatable(0f) }
    val march = remember { Animatable(1f) }
    LaunchedEffect(r.seq) {
        coroutineScope {
            launch { shown.animateTo(1f, motion.fastEffectsSpec()) }
            launch {
                wave.snapTo(0f)
                wave.animateTo(1f, motion.slowEffectsSpec())
            }
            launch {
                march.snapTo(0f)
                march.animateTo(1f, motion.slowEffectsSpec())
            }
            delay(RIPPLE_HOLD_MS)
            shown.animateTo(0f, motion.fastEffectsSpec())
        }
        if (o.ripple === r) o.ripple = null
    }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleMedium.merge(Tabular).copy(
        color = Color.White,
        fontWeight = FontWeight.Bold,
        shadow = Shadow(Color(0x66000000), blurRadius = 12f),
    )
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val a = shown.value
        if (a <= 0f || size.width == 0f) return@Canvas
        val w = size.width
        val h = size.height
        val fwd = r.forward
        // The arc: a big circle centred beyond the edge, covering ~40% of the width.
        val radius = h * 0.95f
        val cx = if (fwd) w + radius - w * 0.40f else -radius + w * 0.40f
        clipRect(left = if (fwd) w * 0.55f else 0f, right = if (fwd) w else w * 0.45f) {
            drawCircle(Color.White.copy(alpha = 0.18f * a), radius, Offset(cx, h / 2))
            val f = wave.value
            if (f < 1f) {
                drawCircle(Color.White.copy(alpha = 0.25f * (1f - f) * a), (40 + 140 * f).dp.toPx(), Offset(r.x, r.y))
            }
        }
        // The chevrons, lit one after another, and the total under them.
        val mx = if (fwd) w * 0.80f else w * 0.20f
        val my = h / 2 - 14.dp.toPx()
        val s = 7.dp.toPx()
        val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (i in 0 until 3) {
            val phase = (march.value * 3 - i).coerceIn(0f, 1f)
            val lit = 0.35f + 0.65f * (1f - abs(phase - 0.5f) * 2)
            val ox = (i - 1) * (s * 1.6f) * (if (fwd) 1 else -1)
            val path = Path().apply {
                if (fwd) {
                    moveTo(mx + ox - s / 2, my - s); lineTo(mx + ox + s / 2, my); lineTo(mx + ox - s / 2, my + s)
                } else {
                    moveTo(mx + ox + s / 2, my - s); lineTo(mx + ox - s / 2, my); lineTo(mx + ox + s / 2, my + s)
                }
            }
            drawPath(path, Color.White.copy(alpha = a * lit), style = stroke)
        }
        val text = measurer.measure(r.label, style)
        drawText(
            text,
            topLeft = Offset(mx - text.size.width / 2f, my + 14.dp.toPx() + 8.dp.toPx()),
            alpha = a,
        )
    }
}

// ── (3) HUDs ──

/**
 * Brightness / volume while a finger drags: an upright level in the shape of M3E's thick slider, lit as Lumora's hero cards
 * are (the owner, 2026-12-24, on M3E's own in its grey box: "Doesnt go well with whole glow and all"): the title's colour
 * fills it, its rim and halo are the title's light, the value stands over it. On the side that is dragged: brightness on
 * the left, volume on the right. It only shows: the drag is the gesture layer's.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LevelLayer(o: PlayerOverlaysState) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val level = o.level
    var last by remember { mutableStateOf(level) }
    if (level != null) last = level
    val left = last?.kind == PlayerOverlaysState.LevelKind.BRIGHTNESS
    AnimatedVisibility(
        visible = o.levelShown && level != null,
        enter = fadeIn(motion.fastEffectsSpec()) + scaleIn(motion.fastSpatialSpec(), initialScale = 0.92f),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier
            .align(if (left) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        val l = last ?: return@AnimatedVisibility
        val icon = when (l.kind) {
            PlayerOverlaysState.LevelKind.BRIGHTNESS -> PlayerIcons.brightness
            PlayerOverlaysState.LevelKind.VOLUME -> LumoraIcons.volume
            PlayerOverlaysState.LevelKind.MUTE -> LumoraIcons.mute
        }
        val what = stringResource(if (l.kind == PlayerOverlaysState.LevelKind.BRIGHTNESS) R.string.m3po_brightness else R.string.m3po_volume)
        val said = stringResource(R.string.m3po_level, what, l.percent)
        // The volume has some fifteen steps: the light glides between them. Read while drawing.
        val fill = animateFloatAsState(l.percent / 100f, motion.fastEffectsSpec(), label = "level")
        val ink by animateColorAsState(if (l.percent >= LEVEL_ICON_LIT) cs.onPrimary else cs.primary, motion.fastEffectsSpec(), label = "levelIcon")
        // Room for the halo inside what fades and grows, or its layer cuts it.
        Column(
            Modifier.padding(LEVEL_ROOM).clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = said
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // One width for 7 and 100: nothing moves while the number changes.
            Text(
                l.percent.toString(),
                style = MaterialTheme.typography.headlineSmall.merge(Tabular)
                    .copy(shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 12f)),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 12.dp).width(LEVEL_W),
            )
            Box(
                Modifier
                    .size(LEVEL_W, LEVEL_LONG)
                    .lumoraGlow(CircleShape, selected = true)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerLowest.copy(alpha = 0.92f))
                    .drawBehind {
                        val h = size.height * fill.value
                        drawRect(cs.primary, topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
                    }
                    // The lit edge, as a hero card's: also where the level hasn't come.
                    .border(1.5.dp, cs.primary, CircleShape),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.padding(bottom = 16.dp).size(24.dp))
            }
        }
    }
}

/** The seek preview ("42:10" over "+1:20") and the zap ("Next channel"): a tonal pill in the centre. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.IndicatorLayer(o: PlayerOverlaysState) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val ind = o.indicator
    var last by remember { mutableStateOf(ind) }
    if (ind != null) last = ind
    AnimatedVisibility(
        visible = ind != null,
        enter = fadeIn(motion.fastEffectsSpec()) + scaleIn(motion.fastSpatialSpec(), initialScale = 0.92f),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.align(Alignment.Center),
    ) {
        val i = last ?: return@AnimatedVisibility
        val icon = when (i.kind) {
            PlayerOverlaysState.IndicatorKind.SEEK_BACK -> LumoraIcons.skipBack
            PlayerOverlaysState.IndicatorKind.SEEK_FORWARD -> LumoraIcons.skipForward
            PlayerOverlaysState.IndicatorKind.PREVIOUS -> LumoraIcons.previous
            PlayerOverlaysState.IndicatorKind.NEXT -> LumoraIcons.next
        }
        Column(
            Modifier
                .widthIn(min = INDICATOR_MIN_W)
                .clip(MaterialTheme.shapes.large)
                .background(cs.surfaceContainerHigh)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        // Where the swipe would land, as the timeline's bubble shows it.
        o.indicatorFrame?.takeIf { i.kind == PlayerOverlaysState.IndicatorKind.SEEK_BACK || i.kind == PlayerOverlaysState.IndicatorKind.SEEK_FORWARD }?.let {
            androidx.compose.foundation.Image(
                it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = if (o.indicatorFrameExact) 1f else 0.6f,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp).size(INDICATOR_FRAME_W, INDICATOR_FRAME_W * 9f / 16f).clip(MaterialTheme.shapes.medium),
            )
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            // Centred: the min width keeps the pill steady while the time changes, never lopsided.
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            // A seek reads "42:10  (+80s)": shown like the scrub tooltip, the time over the jump.
            val split = remember(i.text) { SEEK_TEXT.matchEntire(i.text) }
            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    split?.groupValues?.get(1) ?: i.text,
                    style = MaterialTheme.typography.titleSmall.merge(Tabular),
                    color = Color.White,
                    maxLines = 1,
                )
                split?.let { m ->
                    Text(
                        m.groupValues[2],
                        style = MaterialTheme.typography.labelMedium.merge(Tabular),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
                i.percent?.let { p ->
                    LinearProgressIndicator(
                        progress = { p / 100f },
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp),
                        color = cs.primary,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        }
        }
    }
}

// ── (8) The last lines said ──

/**
 * Paused with the controls up: the last lines said, just above the controls' seek row, on a tonal
 * surface in the title's scheme; a tap on one plays from it (its words too, subtitles off).
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.SaidLayer(o: PlayerOverlaysState, listener: PlayerOverlaysListener) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // Held sideways there is no room between the centre row and the seek bar: over them the card hid
    // Play, and a tap replayed a line instead of resuming (2026-12-22). There it stands at the
    // start, beside the row.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val beside = PlayerOverlaysState.saidBesideDp(config.screenWidthDp, config.screenHeightDp)
    val lines = o.said
    var last by remember { mutableStateOf(lines) }
    if (lines.isNotEmpty()) last = lines
    AnimatedVisibility(
        visible = lines.isNotEmpty(),
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier
            .align(if (beside > 0) Alignment.BottomStart else Alignment.BottomCenter)
            .then(if (beside > 0) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start)) else Modifier)
            .padding(start = 24.dp, end = 24.dp, bottom = with(density) { o.saidBottomPx.toDp() }),
    ) {
        DisposableEffect(Unit) { onDispose { o.saidMeasured(0) } }
        Column(
            Modifier
                .onSizeChanged { o.saidMeasured(it.height) }
                .clip(MaterialTheme.shapes.large)
                .background(cs.surfaceContainerHigh)
                .padding(vertical = 4.dp),
        ) {
            last.forEach { l ->
                Text(
                    l.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = if (beside > 0) beside.dp else SAID_MAX_W)
                        .clickable { listener.onSaidLine(l) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                )
            }
        }
    }
}

// ── (5) The recap ──

/**
 * Back after a few days, before it plays: when and where it stopped, the title, its synopsis and
 * the last lines said, "Replay 2 min" (tonal) and Play (the main action, Lumora's halo),
 * and a bar for the time it takes to read, draining over its track (it starts once the stream is
 * ready and restarts as more text arrives). A tap anywhere plays at once too. It lies over the
 * loading cover (the title's still field and backdrop: the start is held, so the cover is up) with
 * a scrim in the title's darkest surface that lets the art show above and below the words.
 */
@Composable
private fun RecapLayer(o: PlayerOverlaysState, listener: PlayerOverlaysListener, deckBelow: Boolean = false) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val recap = o.recap
    var last by remember { mutableStateOf(recap) }
    if (recap != null) last = recap
    AnimatedVisibility(
        visible = recap != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.fillMaxSize(),
    ) {
        val r = last ?: return@AnimatedVisibility
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                // With the deck below (tabletop) the pool sits on the hinge and the scrim ends solid
                // there, so both carry on across it into [RecapDeck], which holds the choices.
                .titlePool(cs.surfaceContainerLowest, cs.primary, anchorY = if (deckBelow) 1f else 0.5f, bottom = if (deckBelow) 1f else null)
                .swallowTouches { listener.onRecapPlay() },
        ) {
            val short = maxHeight < SHORT_SCREEN
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp)
                    .widthIn(max = HOLD_W)
                    .fillMaxWidth(),
                // The holds' one layout (the recap, Still watching, tonight): centred, in one
                // column, the two choices as equal halves of its width (round 1 critics).
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(r.whenText, style = MaterialTheme.typography.labelLarge, color = White72, textAlign = TextAlign.Center)
                Text(
                    r.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                r.synopsis?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                        maxLines = if (short) 3 else 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                if (r.lines.isNotEmpty()) {
                    Column(Modifier.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        r.lines.forEach { l ->
                            Text(
                                "“$l”",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = White72,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                        }
                    }
                }
                if (!deckBelow) {
                    RecapChoices(r, listener, Modifier.padding(top = 18.dp))
                    // The reading time left drains in the primary, as Still watching's minute does (one rule for both).
                    TimerLine(r.timer, Modifier.padding(top = 18.dp).fillMaxWidth(), drain = true)
                }
            }
        }
    }
}

/** The recap's choices: Replay (tonal, when there is something to replay) on the left, Play (the halo) on the right. */
@Composable
private fun RecapChoices(r: RecapUi, listener: PlayerOverlaysListener, modifier: Modifier = Modifier) {
    HoldChoices(
        modifier,
        tonal = if (!r.replay) null else { m ->
            // The short label ("Replay 2 min") fits one line beside Play on the cover screen (the
            // long one wrapped onto two in a one-line pill); TalkBack still hears the whole choice.
            val said = stringResource(R.string.recap_replay)
            FilledTonalButton(
                onClick = { listener.onRecapReplay() },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = m,
            ) {
                Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.recap_replay_short),
                    modifier = Modifier.padding(start = 8.dp).semantics { contentDescription = said },
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        main = { m -> MainAction(stringResource(R.string.play), { listener.onRecapPlay() }, m) },
    )
}

/**
 * The holds' choices row (the recap, Still watching, tonight: one layout for all three): the tonal
 * choice on the left, the main action with the halo on the right, two equal halves of the content
 * column's width. The row is as tall as its taller button and both fill it, so a label that wraps
 * (a large font scale) still lines up edge to edge. Without a tonal choice the main action takes
 * the whole row.
 */
@Composable
private fun HoldChoices(
    modifier: Modifier,
    tonal: (@Composable (Modifier) -> Unit)?,
    main: @Composable (Modifier) -> Unit,
) {
    Row(
        modifier.widthIn(max = HOLD_W).fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tonal?.invoke(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp))
        main(Modifier.weight(1f).fillMaxHeight())
    }
}

/**
 * A [TimerBar]'s line: still at 0 until it runs, then linearly to full over its duration. [drain]:
 * shown as the time LEFT (full, emptying into its track), for a wait that ends on its own (the
 * recap's reading time, "Still watching?"'s minute: both drain, one rule for both).
 *
 * Driven by the clock, never by a Compose tween (round 3 critics): a tween is scaled by the
 * animator duration scale, so with Remove animations on (scale 0, the renders too) it jumped to its
 * end and the bar read "time's up" for the whole wait. Each [TimerBar] keeps the moment it first
 * showed ([timerProgress]), so the recap's bar moving between the picture and the tabletop deck
 * carries on instead of restarting. It steps about once per pixel of the bar while animations run
 * (a redraw only: the progress is read in the draw phase, nothing recomposes) and once a second
 * with animations off (no gliding, still the true time left). Nothing runs once it's full or gone.
 */
@Composable
private fun TimerLine(timer: TimerBar?, modifier: Modifier, drain: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val p = remember(timer) { mutableFloatStateOf(timer?.let { timerProgress(it) } ?: 0f) }
    val widthPx = remember { IntArray(1) }
    LaunchedEffect(timer) {
        val t = timer ?: return@LaunchedEffect
        while (true) {
            val v = timerProgress(t)
            p.floatValue = v
            if (v >= 1f) break
            val step = if (ValueAnimator.areAnimatorsEnabled()) {
                (t.durationMs / widthPx[0].coerceAtLeast(1)).coerceIn(TIMER_STEP_MIN_MS, TIMER_STEP_MAX_MS)
            } else {
                TIMER_STEP_STILL_MS
            }
            delay(step)
        }
    }
    LinearProgressIndicator(
        progress = { if (drain) 1f - p.floatValue else p.floatValue },
        modifier = modifier.height(TIMER_H).onSizeChanged { widthPx[0] = it.width },
        color = cs.primary,
        trackColor = Color.White.copy(alpha = TIMER_TRACK),
        gapSize = if (drain) TIMER_GAP else 0.dp,
        drawStopIndicator = {},
    )
}

/** When each [TimerBar] first showed (uptime ms): one clock per instance, wherever it's drawn. Main thread only. */
private val timerStarts = WeakHashMap<TimerBar, Long>()

/** How far [t] has run (0..1): from its [TimerBar.from] at its first showing, linearly to full. */
private fun timerProgress(t: TimerBar): Float {
    val now = SystemClock.uptimeMillis()
    val start = timerStarts.getOrPut(t) { now }
    if (t.durationMs <= 0L) return 1f
    val from = t.from.coerceIn(0f, 1f)
    val f = ((now - start).toFloat() / t.durationMs).coerceIn(0f, 1f)
    return from + (1f - from) * f
}

// ── (6) "Still watching?" ──

/**
 * "Still watching <Show>?" with the next episode, Stop (tonal) and Continue (filled, Lumora's halo),
 * and a minute's bar. Everything is paused while it's up; keys go to Continue. Takes every touch.
 * The recap's family: the title's darkest surface over the paused picture (lighter at the edges, so
 * the frame shows there), a still pool of the title's primary behind the words, the bedtime glyph
 * in the primary, and the next episode on a tonal pill. Drawn once (no per-frame work).
 */
@Composable
private fun StillWatchingLayer(o: PlayerOverlaysState, listener: PlayerOverlaysListener) {
    val motion = MaterialTheme.motionScheme
    val sw = o.stillWatching
    var last by remember { mutableStateOf(sw) }
    if (sw != null) last = sw
    AnimatedVisibility(
        visible = sw != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.fillMaxSize(),
    ) {
        val s = last ?: return@AnimatedVisibility
        val focus = remember { FocusRequester() }
        LaunchedEffect(o.continueAsk) {
            if (o.continueAsk > 0) runCatching { focus.requestFocus() }
        }
        val cs = MaterialTheme.colorScheme
        val glow = cs.primary
        Box(
            Modifier
                .fillMaxSize()
                .titlePool(cs.surfaceContainerLowest, glow)
                .swallowTouches(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.padding(horizontal = 32.dp).widthIn(max = HOLD_W).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(LumoraIcons.sleep, contentDescription = null, tint = cs.primary, modifier = Modifier.size(44.dp))
                Text(
                    s.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 14.dp),
                )
                s.next?.let {
                    Row(
                        Modifier
                            .padding(top = 12.dp)
                            // The column's width, like the choices under it (never wider than them).
                            .fillMaxWidth()
                            .background(cs.surfaceContainerHigh, RoundedCornerShape(28.dp))
                            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(LumoraIcons.next, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            // The next title may take a second line: it reads whole on the cover screen.
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                HoldChoices(
                    Modifier
                        .padding(top = 22.dp)
                        .onFocusChanged { o.stillWatchingFocused = it.hasFocus },
                    tonal = { m ->
                        FilledTonalButton(
                            onClick = { listener.onStillWatchingStop() },
                            shapes = ButtonDefaults.shapes(),
                            modifier = m,
                        ) {
                            Text(
                                stringResource(R.string.r1_player_still_watching_stop),
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    main = { m ->
                        MainAction(
                            stringResource(R.string.r1_player_still_watching_continue),
                            { listener.onStillWatchingContinue() },
                            m.focusRequester(focus),
                        )
                    },
                )
                // The column's width, as the recap's reading bar; the minute left, draining.
                TimerLine(s.timer, Modifier.padding(top = 20.dp).fillMaxWidth(), drain = true)
            }
        }
    }
}

/** The card's one main action: a filled M3E button in the title's primary with Lumora's halo at rest. */
@Composable
private fun MainAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    val shapes = ButtonDefaults.shapes()
    Button(
        onClick = onClick,
        shapes = shapes,
        interactionSource = press,
        modifier = modifier
            .lumoraGlow(shapes.shape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false)
            .widthIn(min = CHOICE_MIN_W)
            .heightIn(min = 48.dp),
    ) { Text(text, maxLines = 1, fontWeight = FontWeight.SemiBold) }
}

// ── (7) "That's all for tonight" ──

/**
 * A kids' profile's episodes a night are used up: a calm screen over everything in the title's
 * dark surface, the bedtime glyph in its primary, Close (the main action) and the PIN to watch on
 * ("Watch anyway" when no PIN is set). Takes every touch.
 */
@Composable
private fun TonightLayer(o: PlayerOverlaysState, listener: PlayerOverlaysListener, deckBelow: Boolean = false) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val t = o.tonight
    var last by remember { mutableStateOf(t) }
    if (t != null) last = t
    AnimatedVisibility(
        visible = t != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = ExitTransition.None,
        modifier = Modifier.fillMaxSize(),
    ) {
        val n = last ?: return@AnimatedVisibility
        Box(
            // The family's look (Still watching, the recap): the edge scrim and the title's pool.
            // With the deck below (tabletop) the pool sits on the hinge and carries on across it
            // ([PlayerDeckOverlay] draws its other half and holds the choices).
            Modifier.fillMaxSize()
                .titlePool(cs.surfaceContainerLowest, cs.primary, edge = TONIGHT_EDGE, anchorY = if (deckBelow) 1f else 0.5f)
                .swallowTouches(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.padding(horizontal = 32.dp, vertical = 24.dp).widthIn(max = HOLD_W).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(LumoraIcons.sleep, contentDescription = null, tint = cs.primary, modifier = Modifier.size(56.dp))
                Text(
                    stringResource(R.string.tonight_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                )
                Text(
                    pluralStringResource(R.plurals.tonight_text, n.limit, n.limit),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (!deckBelow) TonightChoices(n, listener, Modifier.padding(top = 22.dp))
            }
        }
    }
}

/** Tonight's two choices, in the holds' one layout ([HoldChoices]). */
@Composable
private fun TonightChoices(n: TonightUi, listener: PlayerOverlaysListener, modifier: Modifier = Modifier) {
    HoldChoices(
        modifier,
        tonal = { m ->
            FilledTonalButton(
                onClick = { listener.onTonightWatch() },
                shapes = ButtonDefaults.shapes(),
                modifier = m,
            ) {
                Text(
                    stringResource(if (n.pinSet) R.string.tonight_pin else R.string.tonight_anyway),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        main = { m -> MainAction(stringResource(R.string.tonight_close), { listener.onTonightClose() }, m) },
    )
}

// ── Sizes ──

private val BUFFERING = 56.dp

/** Buffering's still pool of the title's colour behind the indicator (alpha, radius x the short side). */
private const val BUFFERING_POOL_ALPHA = 0.2f
private const val BUFFERING_POOL_RADIUS = 0.45f

/**
 * The holds' content column (the recap, Still watching, tonight) and their two equal choices: at
 * most this wide (the cover screen fills its width).
 */
private val HOLD_W = 480.dp

/** The cover: the logo at most 280 x 80dp (55% / 30% of a small screen), the fill's width. */
private val LOGO_MAX_W = 280.dp
private val LOGO_MAX_H = 80.dp
private val FILL_W = 160.dp

/** The cover's backdrop (and blurred poster) over the field: 38% (the old 62% dim's inverse). */
private const val COVER_ART_ALPHA = 0.38f

/** Before Android 12 the poster can't be blurred: dimmer instead. */
private const val POSTER_ALPHA_NO_BLUR = 0.28f
private val POSTER_BLUR = 24.dp
private const val POSTER_LAG_MS = 200L

/** The dark pool behind the cover's words: its centre's alpha, radius (x the short side), stretch. */
private const val COVER_POOL_ALPHA = 0.6f
private const val COVER_POOL_RADIUS = 0.62f
private const val COVER_POOL_STRETCH = 1.8f


/** READY: the fill completes, then the cover fades (300 ms, after 200 ms). */
private const val COVER_FADE_MS = 300
private const val COVER_FADE_DELAY_MS = 200

private val AUDIO_ART = 150.dp

/** Room around the fitted station art inside its tile. */
private val AUDIO_ART_PAD = 16.dp
private const val AUDIO_DIM = 0.18f
private const val AUDIO_GLOW_REST = 0.6f
private const val EQ_PERIOD_MS = 900

/** The ripple stays this long after the last tap before it fades. */
private const val RIPPLE_HOLD_MS = 650L

private val LEVEL_ROOM = 28.dp
private val LEVEL_W = 56.dp
private val LEVEL_LONG = 196.dp
/** From this many percent the light is behind the icon. */
private const val LEVEL_ICON_LIT = 15
private val INDICATOR_MIN_W = 180.dp
private val INDICATOR_FRAME_W = 160.dp

/** "42:10  (+80s)" -> the time, the jump. */
private val SEEK_TEXT = Regex("""^(.*?)\s+\(([+\-\u2212][^)]*)\)$""")
private val SAID_MAX_W = 520.dp

/** "Still watching?": the still pool of the title's primary behind the words (alpha, radius x the short side). */
private const val STILL_GLOW_ALPHA = 0.22f
private const val STILL_GLOW_RADIUS = 0.75f

/**
 * The recap's scrim: the title's darkest surface, lighter at the top and bottom edges (the cover's
 * field and backdrop show there) and full behind the words in the middle.
 */
private fun recapScrim(surface: Color, edge: Float = 0f, top: Float? = null, bottom: Float? = null): Brush = Brush.verticalGradient(
    0f to surface.copy(alpha = top ?: maxOf(0.55f, edge)),
    0.28f to surface.copy(alpha = maxOf(0.86f, edge)),
    0.72f to surface.copy(alpha = maxOf(0.86f, edge)),
    1f to surface.copy(alpha = bottom ?: maxOf(0.62f, edge)),
)

/**
 * The overlays' family look (Still watching, the recap, tonight): [recapScrim] in the title's
 * darkest surface (its edges at least [edge]) and a still radial pool of the title's [glow] behind
 * the words. One cached brush each, drawn once: no animation, nothing per frame.
 */
private fun Modifier.titlePool(
    surface: Color,
    glow: Color,
    edge: Float = 0f,
    anchorY: Float = 0.5f,
    /** The scrim's alpha at its top / bottom edge instead of the family's (1: solid, at a hinge). */
    top: Float? = null,
    bottom: Float? = null,
): Modifier = drawWithCache {
    val scrim = recapScrim(surface, edge, top, bottom)
    val mid = Offset(size.width / 2f, size.height * anchorY)
    val r = minOf(size.width, size.height) * STILL_GLOW_RADIUS
    val pool = Brush.radialGradient(
        0f to glow.copy(alpha = STILL_GLOW_ALPHA),
        0.6f to glow.copy(alpha = STILL_GLOW_ALPHA * 0.35f),
        1f to Color.Transparent,
        center = mid,
        radius = r,
    )
    onDrawBehind {
        drawRect(scrim)
        drawCircle(pool, r, mid)
    }
}

/** Tonight hides the picture more than the recap: its scrim's edges are at least this dark. */
private const val TONIGHT_EDGE = 0.9f

/** The timer lines: 6dp, a visible track, a gap where a draining bar meets it. */
private val TIMER_H = 6.dp
private const val TIMER_TRACK = 0.24f
private val TIMER_GAP = 4.dp

/** The timer lines' steps: about a pixel while animations run (within these), a second without. */
private const val TIMER_STEP_MIN_MS = 16L
private const val TIMER_STEP_MAX_MS = 250L
private const val TIMER_STEP_STILL_MS = 1_000L
private val SHORT_SCREEN: Dp = 480.dp
private val CHOICE_MIN_W = 112.dp
