@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player.cards

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.player.UpNextCard
import com.fahadali.lumora.player.panelContainerColor
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.m3e.components.LumoraArt
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraWideArt
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberLumoraArtChain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * What the Up next card ([UpNextCard]) shows, as Compose state. The card
 * View writes it from the player's calls (bind, the width, the countdown); the content reads it.
 * [fill] is only read while drawing: the countdown's sweep redraws Play now, it never recomposes.
 */
@Stable
internal class UpNextUi {
    var image by mutableStateOf<String?>(null)
    var blur by mutableStateOf(false)
    var label by mutableStateOf("")
    var title by mutableStateOf("")

    /** The card's width (px) as the player worked it out; 0: [UpNextCard.DEFAULT_W_DP]. */
    var widthPx by mutableIntStateOf(0)

    /** No still (little height: tabletop, the folded phone with the controls up). */
    var compact by mutableStateOf(false)

    /** The title's glow (setPalette, every frame of a palette fade); unspecified: the page's. */
    var glow by mutableStateOf(Color.Unspecified)

    /** Up (the target), or on its way out. */
    val shown = MutableTransitionState(false)

    /** The next exit is instant (hide(animate = false)). */
    var instantExit by mutableStateOf(false)

    /** Play now's fill, 0..1 (1: full, no countdown running). */
    var fill by mutableFloatStateOf(1f)

    /** A sweep to run (from its fraction to full); null: [fill] is held where it is. */
    var sweep by mutableStateOf<UpNextSweep?>(null, referentialEqualityPolicy())

    /** A sweep is on its way (from [sweep] until it reaches full or is replaced). */
    var sweeping = false
}

/** One countdown sweep: [from] to full over [ms]. A new object for every sweep (identity keys it). */
internal class UpNextSweep(val from: Float, val ms: Long)

/**
 * Up next in Material 3 Expressive: an M3 card (the title's dark scheme, the panels' container) with
 * the next episode's 16:9 still (Lumora's glow, the small halo; blurred while Hide spoilers keeps it
 * to itself, Android 12+), "Up next · S1 E4" and its name, then Play now (a filled M3E button whose
 * fill IS the countdown, with the main action's halo) and Watch credits (a tonal icon button). A tap
 * on the card plays too. It slides in from the end edge on the motion scheme's springs; TalkBack
 * hears it arrive (a polite live region).
 */
@Composable
internal fun UpNextCardContent(
    ui: UpNextUi,
    onPlayNow: () -> Unit,
    onWatchCredits: () -> Unit,
    onExited: () -> Unit,
) {
    // The countdown's sweep, linear to full over what's left. The clock is PlayerCountdown's (a
    // handler): with animations off this finishes at once, as the View animator did.
    val sweep = ui.sweep
    LaunchedEffect(sweep) {
        if (sweep == null) return@LaunchedEffect
        try {
            animate(
                initialValue = sweep.from,
                targetValue = 1f,
                animationSpec = tween(sweep.ms.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(), easing = LinearEasing),
            ) { v, _ -> ui.fill = v }
        } finally {
            if (ui.sweep === sweep) ui.sweeping = false
        }
    }
    // The exit is over: the View goes (no touches, no focus, no layout).
    LaunchedEffect(Unit) {
        snapshotFlow { !ui.shown.targetState && !ui.shown.currentState && ui.shown.isIdle }.collect { done ->
            if (done) onExited()
        }
    }
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shift = with(density) { SLIDE.roundToPx() } * (if (rtl) -1 else 1)
    AnimatedVisibility(
        visibleState = ui.shown,
        enter = fadeIn(motion.defaultEffectsSpec()) + slideInHorizontally(motion.defaultSpatialSpec()) { shift },
        exit = if (ui.instantExit) ExitTransition.None
        else fadeOut(motion.fastEffectsSpec()) + slideOutHorizontally(motion.fastSpatialSpec()) { shift },
    ) {
        UpNextBody(ui, onPlayNow, onWatchCredits)
    }
}

@Composable
private fun UpNextBody(ui: UpNextUi, onPlayNow: () -> Unit, onWatchCredits: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val view = LocalView.current
    val width = if (ui.widthPx > 0) with(density) { ui.widthPx.toDp() } else UpNextCard.DEFAULT_W_DP.dp
    // The card's press and focus light the still (the card is the touch target).
    val press = remember { MutableInteractionSource() }
    Card(
        onClick = {
            Motion.confirm(view)
            onPlayNow()
        },
        modifier = Modifier
            .width(width)
            // TalkBack says what's coming when the card turns up (and when it changes).
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = panelContainerColor(), contentColor = cs.onSurface),
        interactionSource = press,
    ) {
        Column(Modifier.padding(PAD)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!ui.compact) {
                    // A narrow card (the folded phone): a smaller still, so the name keeps its room.
                    Still(ui, press, Modifier.width(if (width < NARROW) STILL_NARROW else STILL_W).aspectRatio(16f / 9f))
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        ui.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ui.title.isNotBlank()) {
                        Text(
                            ui.title,
                            modifier = Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayNow(ui, onPlayNow, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                // Watch credits: the card goes, the credits play on.
                FilledTonalIconButton(
                    onClick = {
                        Motion.tick(view)
                        onWatchCredits()
                    },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(BUTTON_H),
                ) {
                    Icon(LumoraIcons.close, contentDescription = stringResource(R.string.r1_player_watch_credits))
                }
            }
        }
    }
}

/**
 * The next episode's still in 10dp corners: Lumora's glow (the small halo, a still inside a card),
 * lit softly at rest ([STILL_GLOW_REST], like the Episodes panel's stills) and in full while the
 * card is pressed or focused, in the title's colour. Decoded once at the large still's
 * size (a narrow card shows the same picture smaller). Under Hide spoilers the sharp picture is
 * never decoded: a tiny copy scaled up soft, and on Android 12+ blurred on top (before that the
 * player passes the show's poster instead).
 */
@Composable
private fun Still(ui: UpNextUi, press: InteractionSource, modifier: Modifier) {
    val density = LocalDensity.current
    val shape = LumoraTileDefaults.WideShape
    val image = ui.image?.takeIf { it.isNotBlank() }
    Box(
        modifier
            .lumoraGlow(shape, press, color = ui.glow, rest = STILL_GLOW_REST, halo = LumoraGlowDefaults.HaloSmall)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        when {
            image == null -> Unit
            ui.blur -> {
                val tiny = rememberSpoilerStill(image)
                if (tiny != null) {
                    Image(
                        tiny,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Modifier.blur(SPOILER_BLUR, BlurredEdgeTreatment(shape))
                                } else Modifier,
                            ),
                    )
                }
            }
            else -> {
                val wide = remember(image) { listOf(image) }
                val wPx = with(density) { STILL_W.roundToPx() }
                val art = rememberLumoraArtChain(wide, null, wPx, wPx * 9 / 16)
                // No picture (it failed): the plain still slot, never another title's colours.
                if (art !is LumoraArt.None) LumoraWideArt(art, ui.title)
            }
        }
    }
}

/**
 * Hide spoilers' still: [url] decoded EXACTLY [SPOILER_DECODE_W] pixels wide through the app's Coil
 * loader (its own image pool), so a sharp copy already in memory (the title page's) is never what
 * shows. Null until it's in, and when it fails.
 */
@Composable
private fun rememberSpoilerStill(url: String): ImageBitmap? {
    val ctx = LocalContext.current
    var bmp by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        val req = ImageRequest.Builder(ctx).data(url)
            .size(SPOILER_DECODE_W, SPOILER_DECODE_W * 9 / 16)
            .scale(Scale.FILL)
            .precision(Precision.EXACT)
            // Software: the soft copy below is drawn from it.
            .allowHardware(false)
            .build()
        bmp = try {
            val tiny = (ctx.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap()
            tiny?.let { withContext(Dispatchers.Default) { softStill(it) } }?.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    return bmp
}

/**
 * The tiny spoiler still made soft once (off the main thread): scaled up in filtered 2x steps to
 * [SOFT_STILL_W], so it never shows as blocks where the RenderEffect blur doesn't run (Android 11
 * and older, a screen render) and the blur on top has a smooth start. Done once per still, never
 * per frame.
 */
private fun softStill(tiny: android.graphics.Bitmap): android.graphics.Bitmap {
    var b = tiny
    // A step down first: what is left is colour fields, not detail.
    val half = android.graphics.Bitmap.createScaledBitmap(b, (b.width / 2).coerceAtLeast(1), (b.height / 2).coerceAtLeast(1), true)
    b = half
    while (b.width < SOFT_STILL_W) {
        b = android.graphics.Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
    }
    return b
}

/**
 * Play now: a filled M3E button (it squishes on press) whose fill is the countdown. Under it is the
 * tonal button (secondaryContainer, as Watch credits beside it) and the primary fill sweeps across
 * it from the start; the label is drawn twice, each copy clipped to its part (onPrimary on the fill,
 * onSecondaryContainer on the rest), so it reads all the way through. Full with no countdown: the
 * plain filled button. The main action's halo at rest (ACTION_REST), in the title's glow; no rim
 * (its corners squish).
 */
@Composable
private fun PlayNow(ui: UpNextUi, onPlayNow: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fillColor = cs.primary
    val h = haloSafeHeight(BUTTON_H)
    Button(
        onClick = {
            Motion.confirm(view)
            onPlayNow()
        },
        shapes = shapes,
        // The halo before the height: it lies around the 40dp pill, not the 48dp touch target.
        modifier = modifier
            .lumoraGlow(
                shapes.shape, press, color = ui.glow,
                rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false,
            )
            .height(h),
        colors = ButtonDefaults.buttonColors(containerColor = cs.secondaryContainer, contentColor = cs.onPrimary),
        contentPadding = PaddingValues(0.dp),
        interactionSource = press,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val w = size.width * ui.fill.coerceIn(0f, 1f)
                    if (w > 0f) {
                        drawRect(fillColor, topLeft = Offset(if (rtl) size.width - w else 0f, 0f), size = Size(w, size.height))
                    }
                },
        ) {
            // On the part still to fill.
            PlayNowLabel(
                cs.onSecondaryContainer,
                Modifier
                    .matchParentSize()
                    .drawWithContent {
                        val w = size.width * ui.fill.coerceIn(0f, 1f)
                        if (w >= size.width) return@drawWithContent
                        clipRect(left = if (rtl) 0f else w, right = if (rtl) size.width - w else size.width) {
                            this@drawWithContent.drawContent()
                        }
                    },
            )
            // On the fill (read once: TalkBack hears "Play now" one time).
            PlayNowLabel(
                cs.onPrimary,
                Modifier
                    .matchParentSize()
                    .clearAndSetSemantics { }
                    .drawWithContent {
                        val w = size.width * ui.fill.coerceIn(0f, 1f)
                        if (w <= 0f) return@drawWithContent
                        clipRect(left = if (rtl) size.width - w else 0f, right = if (rtl) size.width else w) {
                            this@drawWithContent.drawContent()
                        }
                    },
            )
        }
    }
}

@Composable
private fun PlayNowLabel(color: Color, modifier: Modifier) {
    Row(
        modifier.padding(ButtonDefaults.contentPaddingFor(BUTTON_H, hasStartIcon = true)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LumoraIcons.play, contentDescription = null, tint = color, modifier = Modifier.size(ButtonDefaults.iconSizeFor(BUTTON_H)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(BUTTON_H)))
        Text(
            stringResource(R.string.r1_player_play_now),
            color = color,
            style = ButtonDefaults.textStyleFor(BUTTON_H),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val PAD = 16.dp
/** The still's halo at rest (a share of it): a Lumora still, never a pasted thumbnail. */
private const val STILL_GLOW_REST = 0.5f
/** Play now and Watch credits: M3E's small buttons (40dp; 48dp to touch). */
private val BUTTON_H = 40.dp
private val STILL_W = 112.dp
private val STILL_NARROW = 96.dp
/** Narrower than this, the still gets smaller. */
private val NARROW = 300.dp
private val SPOILER_BLUR = 14.dp
/** Hide spoilers' still is decoded this many pixels wide (a 14dp blur's worth of detail on a 112dp still). */
private const val SPOILER_DECODE_W = 32

/** The soft spoiler still's width in pixels (a 112dp still at ~2.8x is ~315). */
private const val SOFT_STILL_W = 256
/** How far the card slides in from (and out to) the end edge. */
private val SLIDE = 24.dp
