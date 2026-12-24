@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.network.HttpException
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.CineType
import com.fahadali.lumora.ui.common.ChannelLogo
import com.fahadali.lumora.ui.common.GRID_COMPACT_DP
import com.fahadali.lumora.ui.common.LogoTone
import com.fahadali.lumora.ui.common.UrlLru
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.common.statusFitsBeside
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LocalPlaceholderPulse
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Lumora's ONE tile set (docs/M3E_MIGRATION.md "Shared kit", W1-KIT-TILES): every poster, wide card,
 * channel plate, Top 10 card, Continue card, thumb and loading slot a Compose page shows. Pages pass
 * their data and callbacks; they never draw a tile of their own.
 *
 * The recipe every tile follows ("Lumora light"):
 *  - The column (the picture and its name) is the touch target: combinedClickable(press,
 *    indication = null), a long-press with its haptic. The column is never clipped (that cut the
 *    halo off).
 *  - The picture takes lumoraGlow(shape, press, selected, key, the backdrop / poster it shows)
 *    BEFORE its clip, then the clip, then indication(press, ripple()).
 *  - State only in the one accent ([LumoraTileDefaults.stateColor], the title's accent as the theme
 *    seeds it): the watched tick, NEW EPISODE, My List, progress. The rest is ink on dark.
 *  - No titles under posters by default (Home's clean rows); a page that lists names asks for them.
 *
 * Art rules (CLAUDE.md "Artwork"): every picture goes through the app's Coil loader (LumoraApp's
 * imageLoader on its own OkHttp pool, imageHttp), title logos through ArtPrefetch (rememberLogo).
 * Nothing here prefetches: a tile asks for what it shows, when it is composed. First good artwork
 * wins (a chain tries the next picture only when one fails, and never swaps a shown one). No palette
 * on bind: the glow reads PaletteStore.cached at once and PaletteStore.of only when it first lights;
 * the Continue card's seed waits for its picture's success. Ticks and progress are the caller's,
 * read from the title's OWN playlist (per profile).
 *
 * Where pages differed before the set existed (Library's 16dp squishing tiles, Search's quiet
 * loading slots), the parameters keep each page's look; the defaults are the target look (8dp
 * posters, 10dp wide cards, no names) that wave 2 moves the pages onto.
 */

/** The tile set's shapes, sizes and the one state colour. */
object LumoraTileDefaults {
    /** Posters: 2:3 with 8dp corners (DESIGN_ONE_SYSTEM 2). */
    val PosterShape: Shape = RoundedCornerShape(8.dp)

    /** Landscape cards (backdrops, stills): 10dp corners. */
    val WideShape: Shape = RoundedCornerShape(10.dp)

    /** A channel's logo plate on its own (a list row's lead): 8dp, as ChannelLogo capped it. */
    val PlateShape: Shape = RoundedCornerShape(8.dp)

    /** Posters are decoded about this wide (a grid tile is 104 - 150dp). */
    val PosterDecode: Dp = 160.dp

    /** The Popular / link thumb: 36 x 54. */
    val ThumbSize: DpSize = DpSize(36.dp, 54.dp)

    /** Between a picture and the name under it. */
    val NameGap: Dp = 6.dp

    /**
     * The ONE accent, for state only (ticks, NEW EPISODE, My List, progress): the title's accent as
     * LumoraTheme seeds the scheme with it (Lumen.accent in M3 terms). Never a fill behind text,
     * never a button.
     */
    @Composable
    @ReadOnlyComposable
    fun stateColor(): Color = MaterialTheme.colorScheme.primary

    /**
     * [stateColor] as a line or a glyph ON a picture (a progress bar): pictures are dark at their
     * foot in both themes, so a light scheme gives its dark twin's accent (a deep brown line on a
     * dark still couldn't be seen, and the part not watched yet was the brighter one, 2026-12-22).
     */
    @Composable
    @ReadOnlyComposable
    fun onArtColor(): Color = MaterialTheme.colorScheme.let { if (it.surface.luminance() > 0.5f) it.inversePrimary else it.primary }

    /** Ink on [stateColor]. */
    @Composable
    @ReadOnlyComposable
    fun onStateColor(): Color = MaterialTheme.colorScheme.onPrimary
}

// ── Art ──

/** How a tile's picture loaded: still coming, a wide picture, a portrait poster, or none. */
sealed interface LumoraArt {
    data object Loading : LumoraArt
    data class Wide(val bitmap: ImageBitmap, val url: String) : LumoraArt
    data class Poster(val bitmap: ImageBitmap, val url: String) : LumoraArt
    data object None : LumoraArt
}

/**
 * A wide tile's pictures, one code path for every card: the wide pictures in order (the next when
 * one fails), then the portrait poster, then nothing (the caller shows the coloured title card).
 * Decoded at most [widthPx] x [heightPx].
 *
 * W5-TILES: a picture Coil's memory already holds is there in the FIRST composition, with no
 * coroutine ([peekChain]: the first wide picture; with none, the poster and its soft stand-in);
 * otherwise it loads as before. First good art wins: a later picture of the chain is never shown
 * from memory ahead of an earlier one that may still come.
 */
@Composable
fun rememberLumoraArtChain(wide: List<String>, poster: String?, widthPx: Int, heightPx: Int): LumoraArt {
    val ctx = LocalContext.current
    val hit = remember(wide, poster, widthPx, heightPx) { peekChain(ctx, wide, poster, widthPx, heightPx) }
    var state by remember(wide, poster) { mutableStateOf(hit ?: LumoraArt.Loading) }
    if (hit == null) {
        LaunchedEffect(wide, poster, widthPx, heightPx) {
            for (u in wide) {
                val b = loadTileArt(ctx, u, widthPx, heightPx)
                if (b != null) {
                    state = LumoraArt.Wide(b, u)
                    return@LaunchedEffect
                }
            }
            if (poster != null) {
                val b = loadTileArt(ctx, poster, heightPx * 2 / 3, heightPx)
                if (b != null) {
                    // Its soft stand-in with it (a tiny decode from disk): the card shows both at once.
                    PosterWash.load(ctx, poster)
                    state = LumoraArt.Poster(b, poster)
                    return@LaunchedEffect
                }
            }
            state = LumoraArt.None
        }
    }
    return hit ?: state
}

/** The chain's picture from Coil's memory now, or null (load it). See [rememberLumoraArtChain]. */
private fun peekChain(ctx: Context, wide: List<String>, poster: String?, widthPx: Int, heightPx: Int): LumoraArt? {
    val first = wide.firstOrNull()
    if (first != null) {
        return coilMemoryArt(ctx, first, widthPx, heightPx)?.let { LumoraArt.Wide(it.asImageBitmap(), first) }
    }
    poster ?: return null
    // The poster stage: only with its stand-in ready too (never the poster alone, its wash later).
    if (PosterWash.peek(poster) == null) return null
    return coilMemoryArt(ctx, poster, heightPx * 2 / 3, heightPx)?.let { LumoraArt.Poster(it.asImageBitmap(), poster) }
}

/**
 * A poster (2:3, decoded [widthPx] x [heightPx]): its picture, or [LumoraArt.None] once it is known
 * there is none. From Coil's memory in the first composition when it is there (W5-TILES).
 */
@Composable
fun rememberLumoraPoster(url: String?, widthPx: Int, heightPx: Int = widthPx * 3 / 2): LumoraArt {
    val ctx = LocalContext.current
    val u = url?.takeIf { it.isNotBlank() }
    val hit = remember(u, widthPx, heightPx) { u?.let { coilMemoryArt(ctx, it, widthPx, heightPx)?.let { b -> LumoraArt.Poster(b.asImageBitmap(), it) } } }
    var state by remember(url) { mutableStateOf(hit ?: if (u == null) LumoraArt.None else LumoraArt.Loading) }
    if (hit == null && u != null) {
        LaunchedEffect(u, widthPx) {
            val b = loadTileArt(ctx, u, widthPx, heightPx)
            state = if (b != null) LumoraArt.Poster(b, u) else LumoraArt.None
        }
    }
    return hit ?: state
}

private suspend fun loadTileArt(ctx: Context, url: String, w: Int, h: Int): ImageBitmap? = try {
    val req = ImageRequest.Builder(ctx).data(url)
        .size(w.coerceAtLeast(1), h.coerceAtLeast(1))
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .build()
    (ctx.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

/**
 * A poster's soft stand-in behind it on a wide card (W5-TILES, in place of an 18dp blur modifier,
 * which was Android 12+ only and a blur layer per card): the poster decoded tiny ([WASH_W] x [WASH_H],
 * software, from Coil's disk cache), softened once on the CPU (two 3-tap box passes each way over
 * ~1,500 px, off the main thread) and drawn scaled up with filtering, as the breathing field is. The
 * same soft look on any API level, nothing per frame. Kept here (small: ~6 KB each), never in Coil's
 * memory cache, so a tiny decode never stands in for the poster itself.
 */
private object PosterWash {
    private val made = UrlLru<ImageBitmap>(WASH_KEEP)

    /** The stand-in if it is made already (synchronous). */
    fun peek(url: String): ImageBitmap? = made[url]

    suspend fun load(ctx: Context, url: String): ImageBitmap? {
        made[url]?.let { return it }
        return try {
            val req = ImageRequest.Builder(ctx).data(url)
                .size(WASH_W, WASH_H)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
            val src = (ctx.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap() ?: return null
            val soft = withContext(Dispatchers.Default) { soften(src) }
            soft.asImageBitmap().also { made[url] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** [src] (a few dozen px) blurred by two 3-tap box passes each way, edges clamped. */
    private fun soften(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val a = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        val b = IntArray(w * h)
        repeat(WASH_PASSES) {
            boxPass(a, b, w, h, horizontal = true)
            boxPass(b, a, w, h, horizontal = false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }
    }

    private fun boxPass(from: IntArray, to: IntArray, w: Int, h: Int, horizontal: Boolean) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val p = if (horizontal) from[y * w + max(0, x - 1)] else from[max(0, y - 1) * w + x]
            val n = if (horizontal) from[y * w + min(w - 1, x + 1)] else from[min(h - 1, y + 1) * w + x]
            val c = from[i]
            to[i] = mean3(p, c, n, 24) or mean3(p, c, n, 16) or mean3(p, c, n, 8) or mean3(p, c, n, 0)
        }
    }

    /** The mean of one channel ([shift]) of three colours, in place. */
    private fun mean3(p: Int, c: Int, n: Int, shift: Int): Int =
        (((p ushr shift and 0xFF) + (c ushr shift and 0xFF) + (n ushr shift and 0xFF) + 1) / 3) shl shift
}

/** The stand-in's decode: a poster's 2:3 at 32 px wide. */
private const val WASH_W = 32
private const val WASH_H = 48
private const val WASH_PASSES = 2
private const val WASH_KEEP = 64

/** A poster's stand-in for [url]: at once when made, else made now (the card shows it when it comes). */
@Composable
private fun rememberPosterWash(url: String): ImageBitmap? {
    val ctx = LocalContext.current
    val now = remember(url) { PosterWash.peek(url) }
    var wash by remember(url) { mutableStateOf(now) }
    if (now == null) {
        LaunchedEffect(url) { wash = PosterWash.load(ctx, url) }
    }
    return now ?: wash
}

/**
 * A picture's fade-in: once per picture, on the effects spring. Null: no fade at all (W5-TILES: no
 * Animatable, no coroutine) for a picture that is not shown yet, or that was there at once (Coil's
 * memory: shown in the tile's first composition, or within [AT_ONCE_MS] of it): it is simply there.
 * Read the value in a layer ([fadeLayer]), never in composition.
 */
@Composable
private fun rememberArtFade(shown: Boolean): Animatable<Float, AnimationVector1D>? {
    val born = remember { SystemClock.uptimeMillis() }
    if (!shown) return null
    val fade = remember { if (SystemClock.uptimeMillis() - born < AT_ONCE_MS) null else Animatable(0f) }
    if (fade != null) {
        val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        LaunchedEffect(fade) { fade.animateTo(1f, spec) }
    }
    return fade
}

/**
 * [fade] as the picture's alpha, applied to its own draw (ModulateAlpha: no offscreen layer); no layer
 * at all for a picture with no fade.
 */
private fun Modifier.fadeLayer(fade: Animatable<Float, AnimationVector1D>?): Modifier {
    fade ?: return this
    return graphicsLayer {
        alpha = fade.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/**
 * A wide card's picture from [load]: a wide picture cropped to fill; a poster whole over a soft,
 * darker copy of itself ([PosterWash]: a tiny decode scaled up with filtering, any API level); the
 * coloured title card when there is none. Fades in once (not at all when it was there at once).
 */
@Composable
fun BoxScope.LumoraWideArt(load: LumoraArt, name: String) {
    val fade = rememberArtFade(load is LumoraArt.Wide || load is LumoraArt.Poster)
    when (load) {
        is LumoraArt.Wide -> Image(
            load.bitmap, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().fadeLayer(fade),
        )
        is LumoraArt.Poster -> {
            val wash = rememberPosterWash(load.url)
            if (wash != null) {
                Image(
                    wash, contentDescription = null, contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Low,
                    modifier = Modifier.fillMaxSize().fadeLayer(fade),
                )
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
            Image(
                load.bitmap, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().fadeLayer(fade),
            )
        }
        LumoraArt.None -> Box(Modifier.fillMaxSize().background(lumoraTitleBrush(name)))
        LumoraArt.Loading -> Unit
    }
}

/**
 * A poster's picture from [load], or (none, or it failed) its name on its own colour. [showTitle]
 * false: the name is already under the tile (a caption), so the stand-in shows the film glyph
 * instead of saying the name a second time.
 */
@Composable
fun BoxScope.LumoraPosterArt(load: LumoraArt, name: String, showTitle: Boolean = true, plateWhileLoading: Boolean = false) {
    val fade = rememberArtFade(load is LumoraArt.Poster)
    when (load) {
        is LumoraArt.Poster -> {
            // The plate stays under the picture while it fades in (no grey flash between them): drawn
            // behind it, the fade read in DRAW (a frame redraws, nothing recomposes), and no more
            // once the picture is whole.
            val plate = if (plateWhileLoading && fade != null) remember(name) { lumoraTitleBrush(name) } else null
            Image(
                load.bitmap, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (plate != null) {
                            Modifier.drawBehind { if (fade!!.value < 1f) drawRect(plate) }
                        } else Modifier,
                    )
                    .fadeLayer(fade),
            )
        }
        is LumoraArt.Wide -> Image(load.bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        LumoraArt.None -> TitlePlate(name, showTitle)
        // [plateWhileLoading]: the title's own plate while its picture is on the way (the title page's
        // grids: a half-loaded grid read as broken grey slabs). Elsewhere: the tile's quiet surface.
        LumoraArt.Loading -> if (plateWhileLoading) TitlePlate(name, showTitle)
    }
}

/** A title with no picture: its name (or, [showTitle] false, the film glyph) on its own colour. */
@Composable
private fun BoxScope.TitlePlate(name: String, showTitle: Boolean) {
    if (showTitle) {
        Box(Modifier.fillMaxSize().background(lumoraTitleBrush(name)).padding(10.dp), contentAlignment = Alignment.BottomStart) {
            Text(
                name,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Box(Modifier.fillMaxSize().background(lumoraTitleBrush(name)), contentAlignment = Alignment.Center) {
            Icon(LumoraIcons.movie, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(32.dp))
        }
    }
}

/**
 * A title's own colour pair (its name's hash, as TitleArt.gradient), for a title with no picture:
 * deep and muted, never in the blue / violet / purple / magenta band (DESIGN_ONE_SYSTEM: no One UI
 * blue or purple; "Nothing to Show" landed on a blue-violet 228 / 246 when only 250..335 was out).
 */
fun lumoraTitleBrush(name: String): Brush {
    val (top, bottom) = titleColors(name)
    return Brush.linearGradient(listOf(Color(top), Color(bottom)))
}

/**
 * The glow of a title card with no picture: its card's hue ([lumoraTitleBrush]), bright, so it lights
 * like a poster in its palette's colour (never the page's, never One UI blue / purple).
 */
fun lumoraTitleGlow(name: String): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(titleColors(name).first, hsv)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], TITLE_GLOW_SAT, TITLE_GLOW_VAL)))
}

private const val TITLE_GLOW_SAT = 0.5f
private const val TITLE_GLOW_VAL = 0.95f

private fun titleColors(name: String): Pair<Int, Int> {
    // Hues 0..TITLE_HUES, then past the banned band: red, amber, olive, green, teal, cyan (both
    // stops under BANNED_FROM), and the band 200..335 (One UI blue, periwinkle, violet, purple,
    // magenta) is skipped; past it, rose to red. The second stop stays on the same side of it.
    val h = ((name.hashCode() and 0x7fffffff) % TITLE_HUES).toFloat()
    val hue = if (h < PURPLE_FROM - TITLE_SHIFT) h else h + (PURPLE_TO - PURPLE_FROM) + TITLE_SHIFT
    val hue2 = (hue + TITLE_SHIFT).let { if (it >= PURPLE_FROM && it < PURPLE_TO) PURPLE_TO else it } % 360f
    val top = android.graphics.Color.HSVToColor(floatArrayOf(hue % 360f, 0.42f, 0.52f))
    val bottom = android.graphics.Color.HSVToColor(floatArrayOf(hue2, 0.55f, 0.26f))
    return top to bottom
}

/** The banned hue band (HSV): blue from the edge of cyan, through violet and purple, to magenta. */
private const val PURPLE_FROM = 200f
private const val PURPLE_TO = 335f
private const val TITLE_SHIFT = 18f
/** The hues a title card may start on: the circle without the banned band and the second stop's shift. */
private const val TITLE_HUES = (360 - (PURPLE_TO - PURPLE_FROM) - TITLE_SHIFT).toInt()

// ── The press ──

/**
 * A tile's press (W4-MOTION): the picture squishes to [SQUISH] and its corners morph [MORPH] rounder,
 * both on the fast spatial spring (a small bounce back on release). Read only in the layer phase (no
 * recomposition per frame), still at rest. Null when the tile doesn't squish.
 *
 * W5-TILES: lighter at rest. One collector of the tile's presses (it was collectIsPressedAsState
 * plus animateFloatAsState: two effects, an Animatable and a channel per tile), and the Animatable
 * is made on the first press: a tile never pressed holds none ([value] is 0).
 */
@Stable
private class TilePress(base: Shape, private val morphPx: Float) {
    /** The tile's shape; a new one (another shape passed) drops the morph steps made for the old. */
    var base: Shape = base
        set(value) {
            if (value == field) return
            field = value
            shapes.fill(null)
        }

    /** Made on the first press; a state, so the layers that read [value] hear of it. */
    var anim by mutableStateOf<Animatable<Float, AnimationVector1D>?>(null)

    /** The press now, 0..1 (read in the layer phase). */
    val value: Float get() = anim?.value ?: 0f

    /** The fast spatial spring, as the theme has it (set from composition). */
    var spec: AnimationSpec<Float> = spring()

    /** The base shape with 0..[morphPx] px more corner, made once per px step (no allocation per frame after). */
    private val shapes = arrayOfNulls<Shape>(morphPx.roundToInt().coerceAtLeast(0) + 1)

    // Both the clip and the halo read this in their own draw/layer phase.
    val currentShape: () -> Shape = { shapeAt(value).let { s -> edge?.shape(s) ?: s } }

    /** Where the tile's row ends, when it narrows there. A state: the layers that read the shape hear of a new one. */
    var edge by mutableStateOf<RowEdge?>(null)

    private fun shapeAt(p: Float): Shape {
        val i = (p.coerceIn(0f, 1f) * morphPx).roundToInt().coerceIn(0, shapes.size - 1)
        if (i == 0) return base
        return shapes[i] ?: PressMorphShape(base, i.toFloat()).also { shapes[i] = it }
    }
}

@Composable
private fun rememberTilePress(press: InteractionSource, shape: Shape, on: Boolean): TilePress? {
    if (!on) return null
    val morph = with(LocalDensity.current) { MORPH.toPx() }
    // Kept across a new shape (the press and its Animatable survive a recomposition mid-press).
    val tp = remember(morph) { TilePress(shape, morph) }
    tp.base = shape
    tp.edge = LocalRowEdge.current
    tp.spec = MaterialTheme.motionScheme.fastSpatialSpec()
    LaunchedEffect(press, tp) {
        var presses = 0
        press.interactions.collect { i ->
            when (i) {
                is PressInteraction.Press -> presses++
                is PressInteraction.Release, is PressInteraction.Cancel -> presses = max(0, presses - 1)
                else -> return@collect
            }
            val target = if (presses > 0) 1f else 0f
            val a = tp.anim ?: if (target == 0f) return@collect else Animatable(0f).also { tp.anim = it }
            launch { a.animateTo(target, tp.spec) }
        }
    }
    return tp
}

/** What is written on a picture: at a row's edge it fades before the picture narrows through it. No layer where the row has no such edge. */
@Composable
private fun BoxScope.EdgeWords(edge: RowEdge?, words: @Composable BoxScope.() -> Unit) {
    if (edge == null) words() else Box(Modifier.matchParentSize().graphicsLayer { alpha = edge.words() }, content = words)
}

/** The squish: scale 1 -> [SQUISH] with the press. */
private fun Modifier.tileSquish(tp: TilePress?): Modifier {
    tp ?: return this
    return graphicsLayer {
        val s = 1f - (1f - SQUISH) * tp.value
        scaleX = s
        scaleY = s
    }
}

/** The picture's clip: [shape], its corners a step rounder while pressed ([tp]). */
private fun Modifier.tileClip(shape: Shape, tp: TilePress?): Modifier {
    tp ?: return clip(shape)
    return graphicsLayer {
        this.shape = tp.currentShape()
        clip = true
    }
}

/**
 * [base] with [extraPx] more radius on every corner (a pressed tile's morph), up to a pill. Any
 * other outline (a generic path) is left as it is.
 */
private class PressMorphShape(private val base: Shape, private val extraPx: Float) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val o = base.createOutline(size, layoutDirection, density)
        val half = min(size.width, size.height) / 2f
        fun more(r: androidx.compose.ui.geometry.CornerRadius) = androidx.compose.ui.geometry.CornerRadius(min(r.x + extraPx, half), min(r.y + extraPx, half))
        return when (o) {
            is androidx.compose.ui.graphics.Outline.Rounded -> {
                val rr = o.roundRect
                androidx.compose.ui.graphics.Outline.Rounded(
                    androidx.compose.ui.geometry.RoundRect(
                        rr.left, rr.top, rr.right, rr.bottom,
                        more(rr.topLeftCornerRadius), more(rr.topRightCornerRadius),
                        more(rr.bottomRightCornerRadius), more(rr.bottomLeftCornerRadius),
                    ),
                )
            }
            is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Outline.Rounded(
                androidx.compose.ui.geometry.RoundRect(o.rect, androidx.compose.ui.geometry.CornerRadius(min(extraPx, half))),
            )
            else -> o
        }
    }
}

/** The column's touch target: the whole tile, no indication of its own (the picture shows the press). */
@Composable
private fun Modifier.tileClick(
    press: MutableInteractionSource,
    label: String,
    selected: Boolean,
    description: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val stage = stringResource(R.string.lumora_tile_selected)
    return this
        .combinedClickable(
            interactionSource = press,
            indication = null,
            onClickLabel = label,
            role = Role.Button,
            onLongClick = onLongClick?.let { long ->
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    long()
                }
            },
            onClick = onClick,
        )
        .semantics {
            if (description != null) contentDescription = description
            if (selected) stateDescription = stage
        }
}

/** Text under a tile that a [description] already says: not read twice. */
private fun Modifier.quietWhen(described: Boolean): Modifier = if (described) clearAndSetSemantics { } else this

/**
 * A tile's [picture], with the tile's anchored [menu] beside it when [onPicture] (the menu drops
 * from the picture, not from the name under it: Library's tiles). Otherwise the caller composes the
 * menu over the whole tile.
 */
@Composable
private fun PictureMenu(onPicture: Boolean, menu: @Composable () -> Unit, picture: @Composable () -> Unit) {
    if (onPicture) {
        Box {
            picture()
            menu()
        }
    } else {
        picture()
    }
}

// ── Badges ──

/** A round state badge (the watched tick, My List) in a corner: 24dp in the accent. */
@Composable
private fun BoxScope.StateBadge(icon: ImageVector, at: Alignment, label: String) {
    StateDisc(icon, label, Modifier.align(at).padding(BADGE_INSET))
}

/** The badge's disc itself: 24dp in the accent, the icon 16dp in its ink. */
@Composable
private fun StateDisc(icon: ImageVector, label: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(LumoraTileDefaults.stateColor()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = LumoraTileDefaults.onStateColor(), modifier = Modifier.size(16.dp))
    }
}

/**
 * A poster's top edge: NEW EPISODE (or the rating) at the start, My List's bookmark at the end, 6dp
 * in. The rating lives up here, never at the foot: the foot is where posters print their own title
 * (it covered "The" of The Invite, "BRAND NEW DAY" of Spider-Man). With NEW EPISODE the rating
 * follows the pill when there is room, else gives way. When the pill and the bookmark can't both
 * fit (the cover screen's ~112dp grid tiles), the status wins and the bookmark gives way
 * (PosterGridRules' statusFitsBeside, as the View grid does): never a cut-off "NEW E…", never one
 * over the other. Tiles under [GRID_COMPACT_DP] (the cover screen's three-column grids) take the
 * compact pill (11sp, 4dp in), as the View grid's compactBadges does: the 12sp one ellipsized
 * "NEW EPISODE" there.
 */
@Composable
private fun BoxScope.TopBadges(newEpisode: Boolean, favorite: Boolean, rating: String?, status: String? = null) {
    val r = ratingLabel(rating)
    if (!newEpisode && !favorite && r == null && status == null) return
    val pill = if (newEpisode) stringResource(R.string.r2k_badge_new_episode) else status.orEmpty()
    val myList = stringResource(R.string.in_my_list)
    TopBadgesRow(newEpisode || status != null, favorite, r, pill, myList, accent = newEpisode, modifier = Modifier.align(Alignment.TopStart))
}

/**
 * The badges' row. W5-TILES: compact or not is decided HERE, in the row's own measure, from the
 * picture's width (under [GRID_COMPACT_DP], as a constraints box around the row decided it before:
 * a SubcomposeLayout on nearly every tile). The status pill is composed in both sizes (only on
 * tiles that have one, a few per row) and the row measures and places the one its width wants; the
 * other is never measured or drawn. The pill's words are read once, from the row (the two pills
 * are quiet).
 */
@Composable
private fun TopBadgesRow(newEpisode: Boolean, favorite: Boolean, rating: String?, pill: String, myList: String, accent: Boolean = true, modifier: Modifier = Modifier) {
    Layout(
        content = {
            if (newEpisode) {
                Box(Modifier.layoutId(BADGE_STATUS)) { LumoraStatusPill(pill, accent = accent, modifier = Modifier.clearAndSetSemantics { }, compact = false) }
                Box(Modifier.layoutId(BADGE_STATUS_COMPACT)) { LumoraStatusPill(pill, accent = accent, modifier = Modifier.clearAndSetSemantics { }, compact = true) }
            }
            if (rating != null) Box(Modifier.layoutId(BADGE_RATING)) { RatingPill(rating) }
            if (favorite) Box(Modifier.layoutId(BADGE_DISC)) { StateDisc(Icons.Rounded.Bookmark, myList) }
        },
        modifier = modifier
            .fillMaxWidth()
            .then(if (newEpisode) Modifier.semantics { text = AnnotatedString(pill) } else Modifier),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        // The old constraints box's test, in px: maxWidth (dp) < GRID_COMPACT_DP.
        val compact = width / density < GRID_COMPACT_DP
        val inset = (if (compact) BADGE_INSET_COMPACT else BADGE_INSET).roundToPx()
        val gap = BADGE_GAP.roundToPx()
        val room = Constraints(maxWidth = max(0, width - 2 * inset))
        val statusId = if (compact) BADGE_STATUS_COMPACT else BADGE_STATUS
        val status = measurables.firstOrNull { it.layoutId == statusId }?.measure(room)
        val rate = measurables.firstOrNull { it.layoutId == BADGE_RATING }?.measure(room)
        val disc = measurables.firstOrNull { it.layoutId == BADGE_DISC }?.measure(room)
        // The start: the status, then the rating if it fits after it (else the rating alone).
        val startW = status?.width ?: 0
        val showRate = rate != null && (status == null || inset + startW + gap + rate.width + inset <= width)
        val lead = (status?.width ?: 0) + (if (showRate) rate!!.width + (if (status != null) gap else 0) else 0)
        val showDisc = disc != null && (lead == 0 || statusFitsBeside(inset + lead, disc.width + inset, gap, width))
        val height = inset + maxOf(status?.height ?: 0, if (showRate) rate!!.height else 0, if (showDisc) disc!!.height else 0)
        layout(width, height) {
            var x = inset
            if (status != null) {
                status.placeRelative(x, inset)
                x += status.width + gap
            }
            if (showRate) rate!!.placeRelative(x, inset + ((status?.height ?: rate.height) - rate.height) / 2)
            if (showDisc) disc!!.placeRelative(width - inset - disc.width, inset)
        }
    }
}

private const val BADGE_STATUS = "status"
private const val BADGE_STATUS_COMPACT = "status_compact"
private const val BADGE_RATING = "rating"
private const val BADGE_DISC = "disc"

/**
 * The rating on the picture ([label] from ratingLabel): "★ 7.8" in white on a near-solid black pill
 * (RATING_SCRIM). At 60% the art showed through: over a dark poster the pill all but vanished, over a
 * red title it went red. At 85% white keeps at least ~12:1 over any art.
 */
@Composable
private fun RatingPill(label: String) {
    Text(
        label,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = RATING_SCRIM))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** The rating pill's black: near solid, so the art under it never changes how it reads. */
private const val RATING_SCRIM = 0.85f

/**
 * A pill on a picture: the state colour ([accent]: NEW EPISODE) or the quiet dark one ("Continue · 1h left").
 * [compact]: the small pill for tiles under [GRID_COMPACT_DP] (labelSmall, 4dp x 1.5dp, TileBadges' compact size).
 */
@Composable
fun LumoraStatusPill(text: String, accent: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    Text(
        text,
        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (accent) LumoraTileDefaults.onStateColor() else Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(CircleShape)
            .background(if (accent) LumoraTileDefaults.stateColor() else Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = if (compact) 4.dp else 8.dp, vertical = if (compact) 1.5.dp else 3.dp),
    )
}

/** How far through a title is, at the foot of its picture: [LumoraTileProgressBar]. */
@Composable
private fun BoxScope.TileProgress(progress: Float, horizontal: Dp, vertical: Dp, height: Dp) {
    LumoraTileProgressBar(
        progress,
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = horizontal, vertical = vertical)
            .height(height),
    )
}

/**
 * THE "time left" bar of every tile (posters, wide cards, the Continue card): the M3E wavy
 * indicator, still (no wave speed), in the accent on white 32%. One look for one meaning: the
 * Continue card's wave and the cards' flat bar differed (round 1 critics).
 */
@Composable
private fun LumoraTileProgressBar(progress: Float, modifier: Modifier, color: Color = LumoraTileDefaults.onArtColor()) {
    LinearWavyProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier,
        color = color,
        trackColor = Color.White.copy(alpha = 0.32f),
        wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
        waveSpeed = 0.dp,
    )
}

/**
 * The title on a wide picture: its logo (bottom-start, fitted into [logoBox] at [place]), else its
 * name in white, up to [nameMaxWidth] wide at [place]. The name never takes the logo's box: a logo
 * box of 0.55 x the card cut "The Shawshank Redemption" to "The Shaw..." with half the card empty
 * beside it (round 1 critics).
 */
@Composable
private fun TitleOnArt(logoUrl: String?, name: String, place: Modifier, logoBox: DpSize, nameMaxWidth: Dp) {
    // W5-TILES: drawn from a small hardware copy at the box's own size (rememberCardLogo), made from
    // the bounded software copy ArtPrefetch fetches and keeps for the hero and the title page.
    val density = LocalDensity.current
    val logo = rememberCardLogo(
        logoUrl?.takeIf { it.isNotBlank() },
        with(density) { logoBox.width.roundToPx() },
        with(density) { logoBox.height.roundToPx() },
    )
    val bitmap = logo.bitmap
    if (bitmap != null) {
        Box(place.size(logoBox), contentAlignment = Alignment.BottomStart) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.fillMaxSize())
        }
    } else if (logo.failed) {
        Box(place, contentAlignment = Alignment.BottomStart) {
            Text(
                name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = nameMaxWidth),
            )
        }
    }
}

/**
 * A poster's 2:3 picture whose height is snapped to [POSTER_HEIGHT_STEP] px: a grid's columns can
 * differ by a pixel (the remainder goes to the first ones), and a plain aspectRatio then put one
 * column's captions a pixel or two higher than its neighbours'. Snapped, a row's pictures are one
 * height, so its captions share a baseline.
 */
private fun Modifier.posterHeight(): Modifier = layout { m, c ->
    val w = c.maxWidth.takeIf { it != androidx.compose.ui.unit.Constraints.Infinity } ?: c.minWidth
    val raw = w * 3f / 2f
    val h = ((raw / POSTER_HEIGHT_STEP).toInt() * POSTER_HEIGHT_STEP).coerceAtLeast(1).coerceIn(c.minHeight, c.maxHeight)
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
    layout(p.width, p.height) { p.place(0, 0) }
}

private const val POSTER_HEIGHT_STEP = 4

// ── Posters ──

/**
 * A poster tile: 2:3 art ([shape], 8dp by default), NEW EPISODE and the rating top-start (never
 * over the title a poster prints at its foot), My List top-end, the watched tick bottom-end; with [progress] the bar runs along the foot in
 * place of the rating and the tick (they don't share a tile). [showName]: the name under it (one
 * line), and [line] under that ("2021 · Sci-Fi"; [reserveLine] keeps its room when there is none,
 * so every tile of a grid is one height). Lumora's glow in the title's own colour ([glowKey], read
 * from the [backdrop] / [poster] it may find in Coil's cache) while pressed or focused, and while
 * [selected]. [squish]: the press squishes the picture and rounds its corners a step (every tile
 * since W4-MOTION; false keeps it still). [menu]: the tile's anchored menu,
 * composed over the whole tile ([menuOnPicture]: over the picture only).
 */
@Composable
fun LumoraPosterTile(
    name: String,
    poster: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    glowKey: String? = null,
    backdrop: String? = null,
    selected: Boolean = false,
    rating: String? = null,
    favorite: Boolean = false,
    ticked: Boolean = false,
    newEpisode: Boolean = false,
    progress: Float? = null,
    showName: Boolean = false,
    line: String? = null,
    reserveLine: Boolean = false,
    titleLines: Int = 1,
    shape: Shape = LumoraTileDefaults.PosterShape,
    decodeWidth: Dp = LumoraTileDefaults.PosterDecode,
    squish: Boolean = true,
    description: String? = null,
    /**
     * W2-HOME (additive): a quiet status pill top-start ("TOP 10", "NEW"), one badge vocabulary with
     * the rest (P69); NEW EPISODE ([newEpisode]) wins over it. Null: none (every caller before Home).
     */
    statusPill: String? = null,
    menuOnPicture: Boolean = false,
    /** A share of the halo lit at rest (0: none, the default; the Channels grid lights its posters softly). */
    glowRest: Float = 0f,
    /**
     * W3-POLISH-A (additive): the picture's height for every tile of a grid (its spec's
     * `tileWidth * 1.5`), so a row's pictures are one height whatever pixel its column got and the
     * captions share a baseline. Unspecified: 2:3 of the tile's width, snapped ([posterHeight]).
     */
    pictureHeight: Dp = Dp.Unspecified,
    /** Additive: the title's plate ([LumoraPosterArt]'s no-art card) while the poster loads (the title page's grids). */
    plateWhileLoading: Boolean = false,
    /** Additive (W4-MOTION): the tile's own press source, for a caller (or a test) that follows it. */
    interactionSource: MutableInteractionSource? = null,
    menu: @Composable () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val press = interactionSource ?: remember { MutableInteractionSource() }
    val tp = rememberTilePress(press, shape, squish)
    val url = poster?.takeIf { it.isNotBlank() }
    val wPx = with(density) { decodeWidth.roundToPx() }
    val load = rememberLumoraPoster(url, wPx)
    // No picture (none, or it failed): the title card lights in its own colour, as a poster lights
    // in its palette's, at the same strength (in the page's colour it lit unlike the posters beside it).
    val cardGlow = if (load == LumoraArt.None) lumoraTitleGlow(name) else Color.Unspecified
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .tileClick(press, name, selected, description, onClick, onLongClick),
        ) {
            PictureMenu(menuOnPicture, menu) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .then(if (pictureHeight.isSpecified) Modifier.height(pictureHeight) else Modifier.posterHeight())
                        .tileLaunch(press)
                        .tileSquish(tp)
                        .lumoraGlow(shape, press, selected = selected, key = glowKey, backdrop = backdrop, poster = url, color = cardGlow, rest = glowRest, currentShape = tp?.currentShape)
                        .tileClip(shape, tp)
                        .background(cs.surfaceContainerHighest)
                        .indication(press, ripple()),
                ) {
                    LumoraPosterArt(load, name, showTitle = !showName, plateWhileLoading = plateWhileLoading)
                    EdgeWords(tp?.edge) { TopBadges(newEpisode, favorite, if (progress == null) rating else null, statusPill) }
                    if (progress == null && ticked) StateBadge(Icons.Rounded.Check, Alignment.BottomEnd, stringResource(R.string.watched))
                    if (progress != null) TileProgress(progress, horizontal = 8.dp, vertical = 6.dp, height = 6.dp)
                }
            }
            if (showName) {
                Text(
                    name,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    minLines = titleLines,
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = LumoraTileDefaults.NameGap, start = 2.dp, end = 2.dp)
                        .quietWhen(description != null),
                )
                // A named poster always keeps its meta line's room (W3-POLISH-A): in a grid where
                // only some titles have one, every caption of a row still shares one baseline.
                if (line != null || reserveLine || showName) {
                    Text(
                        line ?: " ",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(start = 2.dp, end = 2.dp)
                            .quietWhen(description != null),
                    )
                }
            }
        }
        if (!menuOnPicture) menu()
    }
}

/**
 * A Top 10 card (W2-HOME): the rank's numeral in ink in a slot beside the poster, the poster at the
 * card's end. The numeral is WHOLE (it ends a hair before the poster's edge): a slot of a fixed share
 * of the poster hid half of rank 1 and turned rank 10 into "1(" (round 2 critics). The slot is
 * [RANK_SLOT_ONE] of a poster for one digit and [RANK_SLOT_TWO] for two, so 10 is about as tall as 1. No
 * accent band, no outline: ink on the page, fading toward its foot. Right-to-left mirrors it (the
 * poster on the left). [posterSize] is the poster's own size; the rest is [LumoraPosterTile]'s.
 */
@Composable
fun LumoraRankedTile(
    rank: Int,
    name: String,
    poster: String?,
    posterSize: DpSize,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    glowKey: String? = null,
    backdrop: String? = null,
    selected: Boolean = false,
    rating: String? = null,
    favorite: Boolean = false,
    ticked: Boolean = false,
    newEpisode: Boolean = false,
    progress: Float? = null,
    shape: Shape = LumoraTileDefaults.PosterShape,
    /** Additive: a share of the halo lit at rest (0: none; Home's rows light theirs, LumoraGlowDefaults.ROW_REST). */
    glowRest: Float = 0f,
    menu: @Composable () -> Unit = {},
) {
    val description = stringResource(R.string.lumora_tile_rank, rank, name)
    val ink = MaterialTheme.colorScheme.onSurface
    val slot = posterSize.width * rankSlotShare(rank)
    Box(modifier.width(posterSize.width + slot).height(posterSize.height)) {
        RankNumeral(
            rank, ink,
            Modifier
                .align(Alignment.CenterStart)
                .width(slot)
                .height(posterSize.height),
        )
        LumoraPosterTile(
            name = name,
            poster = poster,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.align(Alignment.CenterEnd).width(posterSize.width),
            glowKey = glowKey,
            backdrop = backdrop,
            selected = selected,
            rating = rating,
            favorite = favorite,
            ticked = ticked,
            newEpisode = newEpisode,
            progress = progress,
            shape = shape,
            decodeWidth = posterSize.width,
            description = description,
            glowRest = glowRest,
            menu = menu,
        )
    }
}

/**
 * The numeral: a heavy sans glyph 72% of the poster's height, its baseline 4dp over the poster's
 * foot, its INK's end [RANK_EDGE_GAP_DP] short of the poster's edge (never under it), condensed first
 * and then made smaller when its ink is too wide for its slot. Ink at its top, ink 30% at its foot.
 * Measured and shaded once per size, rank and colour (drawWithCache); nothing is allocated per frame.
 *
 * Placed by its ink, never by its advance (measureText): the heavy face's figures are tabular, so its
 * "1" carries a wide empty side, and right-aligned on the advance it ended ~21dp short of its poster
 * while the "2" touched its own (round 4 critics). On the ink, every rank keeps one tuck.
 */
@Composable
private fun RankNumeral(rank: Int, ink: Color, modifier: Modifier) {
    val text = if (rank > 0) rank.toString() else ""
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier
            .clearAndSetSemantics { }
            .drawWithCache {
                val paint = android.graphics.Paint()
                paint.isAntiAlias = true
                paint.typeface = RankFace.heavy
                val glyphH = size.height * RANK_GLYPH_SHARE
                val probe = text.ifEmpty { "0" }
                val bounds = android.graphics.Rect()
                paint.textSize = 100f
                paint.getTextBounds(probe, 0, probe.length, bounds)
                val inkPerSize = bounds.height().coerceAtLeast(1) / 100f
                paint.textSize = glyphH / inkPerSize
                // The ink at its drawn size: x relative to the pen (left may be > 0, right < advance).
                paint.getTextBounds(probe, 0, probe.length, bounds)
                // The whole slot, short of the poster's edge: the numeral is never under the poster.
                val room = (size.width - RANK_EDGE_GAP_DP.dp.toPx()).coerceAtLeast(1f)
                // Too wide: condensed by the canvas (so the ink's bounds scale exactly with it), then smaller.
                var condense = 1f
                val inkW = bounds.width().coerceAtLeast(1).toFloat()
                if (inkW > room) {
                    condense = max(RANK_MIN_CONDENSE, room / inkW)
                    if (inkW * condense > room) {
                        paint.textSize *= room / (inkW * condense)
                        paint.getTextBounds(probe, 0, probe.length, bounds)
                    }
                }
                val baseline = size.height - RANK_BASELINE_DP.dp.toPx()
                // The ink's end at the poster's side: its right edge at [room]; right-to-left (the
                // poster on the left), its left edge [RANK_EDGE_GAP_DP] in from the slot's left.
                val penX = if (rtl) (size.width - room) - bounds.left * condense else room - bounds.right * condense
                val top = baseline + bounds.top
                paint.shader = LinearGradientShader(
                    from = Offset(0f, top),
                    to = Offset(0f, baseline),
                    colors = listOf(ink, ink.copy(alpha = ink.alpha * RANK_FOOT_ALPHA)),
                )
                onDrawBehind {
                    if (text.isEmpty()) return@onDrawBehind
                    drawIntoCanvas { c ->
                        val nc = c.nativeCanvas
                        if (condense == 1f) {
                            nc.drawText(text, penX, baseline, paint)
                        } else {
                            val saved = nc.save()
                            nc.translate(penX, 0f)
                            nc.scale(condense, 1f)
                            nc.drawText(text, 0f, baseline, paint)
                            nc.restoreToCount(saved)
                        }
                    }
                }
            },
    )
}

/** The numeral's face: Lumora's type at its heaviest (CineType; never Samsung's "sec"). */
private object RankFace {
    val heavy: Typeface get() = CineType.typeface(900)
}

/**
 * A small poster thumb (Popular right now's 36 x 54, a link's lead): 8dp corners. With a row's
 * [interaction] (and its title's [glowKey]) it glows while the row is pressed or focused.
 */
@Composable
fun LumoraPosterThumb(
    url: String?,
    modifier: Modifier = Modifier,
    interaction: InteractionSource? = null,
    glowKey: String? = null,
    size: DpSize = LumoraTileDefaults.ThumbSize,
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val u = url?.takeIf { it.isNotBlank() }
    val art = rememberArt(u, with(density) { size.width.roundToPx() }, with(density) { size.height.roundToPx() })
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .size(size.width, size.height)
            .lumoraGlow(shape, interaction, key = glowKey, poster = u, halo = LumoraGlowDefaults.HaloSmall)
            .clip(shape)
            .background(cs.surfaceContainerHighest),
    ) {
        if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

// ── Wide cards ──

/**
 * A wide card (Continue watching's others, New episodes, Coming up; a backdrop or a still): its
 * picture ([wide] in order, then the [poster] whole over a soft copy of itself, then the title
 * card), the [logo] (or the name) over the scrim (never over the poster stand-in, which prints its
 * own title), a [pill] top-start, the [bell] top-end, the
 * [progress] bar, and with [showLine] one [line] under it (its room kept when there is none).
 */
@Composable
fun LumoraWideTile(
    size: DpSize,
    wide: List<String>,
    poster: String?,
    name: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    logo: String? = null,
    glowKey: String? = null,
    selected: Boolean = false,
    pill: String? = null,
    pillAccent: Boolean = false,
    bell: Boolean = false,
    progress: Float? = null,
    showLine: Boolean = false,
    line: String? = null,
    shape: Shape = LumoraTileDefaults.WideShape,
    squish: Boolean = true,
    description: String? = null,
    menuOnPicture: Boolean = false,
    /** Additive (W4-MOTION): the tile's own press source, for a caller (or a test) that follows it. */
    interactionSource: MutableInteractionSource? = null,
    /** Additive: a share of the halo lit at rest (0: none; Home's rows light theirs, LumoraGlowDefaults.ROW_REST). */
    glowRest: Float = 0f,
    menu: @Composable () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val wPx = with(density) { size.width.roundToPx() }
    val hPx = with(density) { size.height.roundToPx() }
    val posterUrl = poster?.takeIf { it.isNotBlank() }
    val art = rememberLumoraArtChain(wide, posterUrl, wPx, hPx)
    val press = interactionSource ?: remember { MutableInteractionSource() }
    val tp = rememberTilePress(press, shape, squish)
    Box(modifier) {
        Column(
            Modifier
                .width(size.width)
                .tileClick(press, name, selected, description, onClick, onLongClick),
        ) {
            PictureMenu(menuOnPicture, menu) {
                Box(
                    Modifier
                        .size(size)
                        .tileLaunch(press)
                        .tileSquish(tp)
                        .lumoraGlow(shape, press, selected = selected, key = glowKey, backdrop = (art as? LumoraArt.Wide)?.url, poster = posterUrl, rest = glowRest, currentShape = tp?.currentShape)
                        .tileClip(shape, tp)
                        .background(cs.surfaceContainerHighest)
                        .indication(press, ripple()),
                ) {
                    LumoraWideArt(art, name)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(0.4f to Color.Transparent, 0.7f to Color(0x33000000), 1f to Color(0x9E000000))),
                    )
                    // A poster stand-in prints its own title (CLAUDE.md: a poster is not a backdrop):
                    // no logo or name across it (round 4 critics: "Pulp Fiction" ran half over the wash,
                    // half over the poster, under the poster's own "PULP FICTION"). Faded out, not
                    // removed: a name that was up while the art loaded leaves softly, and it still
                    // reads to TalkBack. The fade is read in the layer (no recomposition per frame).
                    val overPoster = art is LumoraArt.Poster
                    val titleShown = animateFloatAsState(
                        if (overPoster) 0f else 1f,
                        MaterialTheme.motionScheme.defaultEffectsSpec(),
                        label = "wideTitle",
                    )
                    TitleOnArt(
                        logo, name,
                        place = Modifier
                            .align(Alignment.BottomStart)
                            .then(
                                if (overPoster) {
                                    Modifier.graphicsLayer {
                                        alpha = titleShown.value
                                        compositingStrategy = CompositingStrategy.ModulateAlpha
                                    }
                                } else Modifier,
                            )
                            .padding(start = 10.dp, bottom = if (progress != null) 18.dp else 10.dp),
                        logoBox = DpSize(size.width * 0.55f, size.height * 0.35f),
                        // The name: the card's width less its 10dp sides (the pill and bell sit at the top).
                        nameMaxWidth = size.width - 20.dp,
                    )
                    if (!pill.isNullOrBlank()) {
                        LumoraStatusPill(pill, pillAccent, Modifier.align(Alignment.TopStart).padding(8.dp))
                    }
                    if (bell) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                    if (progress != null) TileProgress(progress, horizontal = 10.dp, vertical = 6.dp, height = 8.dp)
                }
            }
            if (showLine) {
                Text(
                    line ?: " ",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = LumoraTileDefaults.NameGap, start = 2.dp, end = 2.dp)
                        .quietWhen(description != null),
                )
            }
        }
        if (!menuOnPicture) menu()
    }
}

/**
 * The Continue card (docs 5.5): the most recent Continue-watching entry as one wide card, in its
 * own title's colours (Lumora E: a nested theme seeded from its palette once known; the palette is
 * read from the art that just loaded, never on bind). The [chip] ("Continue · 1h 51m left", "Up
 * next · S2 E9", the accent "New episode · S2 E9"), the logo or the name, the [line], the white play
 * disc and the wavy progress. Always under its own theme (the page's palette until the card's is
 * known), so nothing of the card is composed again when its palette arrives: only the colours
 * cross-fade. [menu] is composed under that theme, over the card.
 */
@Composable
fun LumoraContinueCard(
    size: DpSize,
    wide: List<String>,
    poster: String?,
    paletteKey: String,
    name: String,
    chip: String,
    chipAccent: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    logo: String? = null,
    line: String? = null,
    progress: Float? = null,
    description: String? = null,
    selected: Boolean = false,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    squish: Boolean = true,
    menu: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val posterUrl = poster?.takeIf { it.isNotBlank() }
    val art = rememberLumoraArtChain(wide, posterUrl, with(density) { size.width.roundToPx() }, with(density) { size.height.roundToPx() })
    val living = remember { LumoraPrefs.livingArt(context) }
    var seed by remember(paletteKey) { mutableStateOf(if (living) PaletteStore.cached(paletteKey)?.art?.accent else null) }
    LaunchedEffect(art, paletteKey) {
        // The picture is in Coil's cache now: its palette (once per title), faded in by the theme.
        if (!living || seed != null) return@LaunchedEffect
        val shown = when (art) {
            is LumoraArt.Wide -> art.url to posterUrl
            is LumoraArt.Poster -> null to art.url
            else -> return@LaunchedEffect
        }
        val p = try {
            PaletteStore.of(context, paletteKey, shown.first, shown.second)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (p != null) seed = p.art.accent
    }
    LumoraTheme(seed = seed?.let { Color(it) }) {
        val cs = MaterialTheme.colorScheme
        val press = remember { MutableInteractionSource() }
        // The card squishes; its 28dp corners stay (a step rounder reads as nothing on a card this big).
        val tp = rememberTilePress(press, shape, squish)
        Box(modifier) {
            Box(
                Modifier
                    .size(size)
                    .tileLaunch(press)
                    .tileSquish(tp)
                    .lumoraGlow(
                        shape, press, selected = selected, key = paletteKey,
                        backdrop = (art as? LumoraArt.Wide)?.url ?: wide.firstOrNull(),
                        poster = (art as? LumoraArt.Poster)?.url ?: posterUrl,
                        // Light, not a stroke: on a card this wide the rim read as a neon border
                        // (and the card squishes on press, the kit's rule for rim = false).
                        rim = false,
                    )
                    .clip(shape)
                    .tileClick(press, name, selected, description ?: name, onClick, onLongClick)
                    .background(cs.surfaceContainerHighest)
                    .indication(press, ripple()),
            ) {
                LumoraWideArt(art, name)
                // The card's dim and its scrim as one gradient (25% at the top, 92% at the foot), and
                // the words' own dark field from the start edge under them: the episode line is white
                // on whatever the art is (bright sky and yellow cartoon art too, round 1 critics).
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0x40000000), 0.3f to Color(0x40000000), 0.55f to Color(0x99000000), 0.75f to Color(0xC7000000), 1f to Color(0xEB000000),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(0f to Color(0x66000000), 0.65f to Color(0x33000000), 1f to Color.Transparent),
                        ),
                )
                LumoraStatusPill(chip, chipAccent, Modifier.align(Alignment.TopStart).padding(14.dp))
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 14.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // The words and the progress in one column: the wave ends before the play disc.
                    Column(Modifier.weight(1f)) {
                        TitleOnArt(
                            logo, name,
                            place = Modifier,
                            logoBox = DpSize(size.width * CONTINUE_LOGO_SHARE, 56.dp),
                            // The column (beside the play disc) bounds it.
                            nameMaxWidth = size.width,
                        )
                        if (!line.isNullOrEmpty()) {
                            Text(
                                line,
                                style = MaterialTheme.typography.bodyMedium.copy(shadow = TextShadow),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        if (progress != null) {
                            LumoraTileProgressBar(
                                progress,
                                Modifier
                                    .padding(top = 10.dp)
                                    .fillMaxWidth()
                                    .height(8.dp),
                                color = cs.primary,
                            )
                        }
                    }
                    Box(
                        Modifier
                            .padding(start = CONTINUE_DISC_GAP)
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(30.dp))
                    }
                }
            }
            menu()
        }
    }
}

// ── Channels ──

/** How a channel tile looks: a strip's (Search's recently watched: a toned plate, its name centred under it) or a card's (Library: a tonal plate, its name at the start). */
enum class LumoraChannelStyle { STRIP, CARD }

/**
 * A live channel's logo on the plate that suits it (P71, ChannelLogo's rule in Compose): a LIGHT
 * logo on a dark plate, a DARK one on a light plate, MIXED on the tonal colour ([LogoTone], read off
 * the decoded logo once per url). No logo, or one that failed (a dead link is remembered for the
 * run): the channel's initials ([ChannelLogo.initials]) in white on its own colour. [toned] false:
 * the M3 tonal plate whatever the logo, the initials in the tonal container's ink (Library's card).
 * The logo fits inside with ~10% padding (3..14dp: a wide logo on a small list plate stays
 * readable; [toned] false: 14dp). Decoded at the plate's size, software (its tone is read), through
 * the app's Coil loader. [glow]: the plate carries Lumora's glow (small halo), lit by [interaction]
 * (its row's press / focus) in the channel's [glowKey] colour, lit at [rest] (a share of the halo,
 * [LumoraGlowDefaults.CHANNEL_REST] like every channel card; 0 = only as state); false when its host
 * glows it (a tile). The plates are the theme's tonal surfaces (warm with the title palette's seed),
 * never the old cool One UI greys.
 */
@Composable
fun LumoraLogoPlate(
    url: String?,
    name: String,
    size: DpSize,
    modifier: Modifier = Modifier,
    shape: Shape = LumoraTileDefaults.PlateShape,
    toned: Boolean = true,
    glow: Boolean = true,
    interaction: InteractionSource? = null,
    glowKey: String? = null,
    rest: Float = LumoraGlowDefaults.CHANNEL_REST,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val u = url?.trim()?.takeIf { it.isNotEmpty() }
    var logo by remember(u) { mutableStateOf<PlateLogo>(if (u == null || PlateFailures.failed(u)) PlateLogo.Failed else PlateLogo.Loading(LogoTone.cached(u))) }
    val wPx = with(density) { size.width.roundToPx() }
    val hPx = with(density) { size.height.roundToPx() }
    LaunchedEffect(u) {
        if (u == null || logo == PlateLogo.Failed) return@LaunchedEffect
        logo = loadPlateLogo(ctx, u, wPx, hPx)
    }
    val plates = plateColors(MaterialTheme.colorScheme)
    val plateTarget = when {
        !toned -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> when (val l = logo) {
            is PlateLogo.Loading -> plateColor(l.tone, plates)
            is PlateLogo.Shown -> plateColor(l.tone, plates)
            PlateLogo.Failed -> Color.Transparent
        }
    }
    val plate by animateColorAsState(plateTarget, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "plate")
    val failed = logo == PlateLogo.Failed
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .size(size)
            .then(if (glow) Modifier.lumoraGlow(shape, interaction, key = glowKey, poster = u, rest = rest, halo = LumoraGlowDefaults.HaloSmall) else Modifier)
            .clip(shape)
            .then(
                when {
                    failed && toned -> Modifier.background(lumoraTitleBrush(name))
                    failed -> Modifier.background(cs.secondaryContainer)
                    else -> Modifier.background(plate)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val l = logo) {
            is PlateLogo.Shown -> {
                val fade = rememberArtFade(true)
                Image(
                    l.bitmap, contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (toned) Modifier.sharePadding() else Modifier.padding(14.dp))
                        .fadeLayer(fade),
                )
            }
            PlateLogo.Failed -> if (toned) {
                Initials(ChannelLogo.initials(name), Modifier.fillMaxSize())
            } else {
                Text(
                    ChannelLogo.initials(name).ifEmpty { "#" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSecondaryContainer,
                    maxLines = 1,
                )
            }
            is PlateLogo.Loading -> Unit
        }
    }
}

/** White initials centred on the plate, about a third of its smaller side (ChannelLogo's sizes), never wider than 80% of it. */
@Composable
private fun Initials(text: String, modifier: Modifier) {
    Box(
        modifier.drawWithCache {
            val paint = android.graphics.Paint()
            paint.isAntiAlias = true
            paint.color = android.graphics.Color.WHITE
            paint.typeface = CineType.typeface(700)
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.textSize = min(size.width, size.height) * (if (text.length > 2) 0.30f else 0.36f)
            val widest = size.width * 0.8f
            val w = paint.measureText(text)
            if (w > widest) paint.textSize = paint.textSize * widest / w
            val fm = paint.fontMetrics
            val y = size.height / 2f - (fm.ascent + fm.descent) / 2f
            onDrawBehind {
                if (text.isEmpty()) return@onDrawBehind
                drawIntoCanvas { c -> c.nativeCanvas.drawText(text, size.width / 2f, y, paint) }
            }
        },
    )
}

/**
 * The logo inside its plate: ~10% of the plate's smaller side (3..14dp) above and below, about half
 * that at the sides (2..8dp). Most logos are wide and fit by width: an even 10% left a wordmark
 * (Breaking Bad's) a thin line in the middle of a small plate (round 1 critics).
 */
private fun Modifier.sharePadding(): Modifier = layout { measurable, c ->
    val side = min(c.maxWidth, c.maxHeight)
    val pad = (side * 0.10f).coerceIn(3.dp.toPx(), 14.dp.toPx()).roundToInt()
    val padX = (side * 0.05f).coerceIn(2.dp.toPx(), 8.dp.toPx()).roundToInt()
    val p = measurable.measure(c.copy(minWidth = 0, minHeight = 0, maxWidth = max(0, c.maxWidth - 2 * padX), maxHeight = max(0, c.maxHeight - 2 * pad)))
    layout(c.maxWidth, c.maxHeight) { p.place((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) }
}

private sealed interface PlateLogo {
    data class Loading(val tone: LogoTone.Tone?) : PlateLogo
    data class Shown(val bitmap: ImageBitmap, val tone: LogoTone.Tone) : PlateLogo
    data object Failed : PlateLogo
}

/** A logo plate's three tones from the theme: dark (a light logo), tonal (a mixed one), light (a dark one). */
internal class PlateColors(val dark: Color, val tonal: Color, val light: Color)

/**
 * The plates by the theme: a light scheme's containers are pale and its inverse surface dark, the
 * other way round from a dark one's (a white logo sat on a cream plate in light mode, 2026-12-22).
 */
internal fun plateColors(cs: androidx.compose.material3.ColorScheme): PlateColors {
    val tonal = lerp(cs.surfaceContainerHighest, cs.onSurfaceVariant, 0.14f)
    return if (cs.surface.luminance() > 0.5f) PlateColors(cs.inverseSurface, tonal, cs.surfaceContainerLowest)
    else PlateColors(cs.surfaceContainerHigh, tonal, cs.inverseSurface)
}

private fun plateColor(tone: LogoTone.Tone?, c: PlateColors): Color = when (tone) {
    LogoTone.Tone.LIGHT -> c.dark
    LogoTone.Tone.DARK -> c.light
    else -> c.tonal
}

private suspend fun loadPlateLogo(ctx: android.content.Context, url: String, w: Int, h: Int): PlateLogo = try {
    val req = ImageRequest.Builder(ctx).data(url)
        // Read on a software canvas (LogoTone); logos are small.
        .allowHardware(false)
        .size(w.coerceAtLeast(1), h.coerceAtLeast(1))
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .build()
    when (val r = ctx.imageLoader.execute(req)) {
        is SuccessResult -> {
            val bmp = r.image.toBitmap()
            PlateLogo.Shown(bmp.asImageBitmap(), LogoTone.of(url, bmp))
        }
        is ErrorResult -> {
            if (!PlateFailures.retryable(r.throwable)) PlateFailures.remember(url)
            PlateLogo.Failed
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    PlateLogo.Failed
}

/** Logos that failed this run (a dead link): straight to the initials next time. */
private object PlateFailures {
    private val failed = UrlLru<Boolean>(256)

    fun failed(url: String): Boolean = failed[url] == true

    fun remember(url: String) {
        failed[url] = true
    }

    /** No connection, a timeout, a server hiccup: worth asking again next time (a 404 isn't). */
    fun retryable(e: Throwable): Boolean =
        e is java.io.IOException || (e is HttpException && e.response.code.let { it >= 500 || it == 408 || it == 429 })
}

/**
 * A live channel's tile: its logo plate ([LumoraLogoPlate], [plate] big) and its name; a tap plays,
 * a long-press is its menu. [style]: STRIP (a sideways strip: the toned plate in 20dp corners, the
 * small halo, the name centred and quiet) or CARD (a row of cards: the tonal plate in the M3 large
 * shape, the full halo, the press squish, the name at the start). The column is the touch target.
 * [fillWidth]: the plate takes the tile's whole width (the width [modifier] gives it, e.g. a column
 * of [LumoraTileRow]) at [plate]'s aspect ratio, so a row of tiles fills the page edge to edge
 * instead of fixed-size plates sitting left-heavy in wider slots (CLAUDE.md "Sizing").
 */
@Composable
fun LumoraChannelTile(
    name: String,
    logo: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    plate: DpSize = DpSize(72.dp, 72.dp),
    style: LumoraChannelStyle = LumoraChannelStyle.STRIP,
    glowKey: String? = null,
    selected: Boolean = false,
    shape: Shape? = null,
    menuOnPicture: Boolean = false,
    fillWidth: Boolean = false,
    /** Additive (W4-MOTION): the tile's own press source, for a caller (or a test) that follows it. */
    interactionSource: MutableInteractionSource? = null,
    /**
     * Additive: the plate's glow at rest (a share of the halo); 0 = only as state. Lit at
     * [LumoraGlowDefaults.CHANNEL_REST] by default, like every channel card and plate: unlit tiles
     * beside glowing posters read as a different kit (round 1 critics, tiles).
     */
    rest: Float = LumoraGlowDefaults.CHANNEL_REST,
    menu: @Composable () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val press = interactionSource ?: remember { MutableInteractionSource() }
    val strip = style == LumoraChannelStyle.STRIP
    val plateShape = shape ?: if (strip) RoundedCornerShape(STRIP_PLATE_RADIUS) else MaterialTheme.shapes.large
    // Both styles squish now (W4-MOTION; the strip's plates did not before).
    val tp = rememberTilePress(press, plateShape, true)
    val logoUrl = logo?.takeIf { it.isNotBlank() }
    Box {
        Column(
            modifier
                .tileClick(press, name, selected, name, onClick, onLongClick)
                .then(if (strip) Modifier.padding(vertical = 4.dp) else Modifier),
            // Names at the start in both styles, as every other tile's caption (centred strip names
            // stood out from the cards beside them).
            horizontalAlignment = Alignment.Start,
        ) {
            PictureMenu(menuOnPicture, menu) {
                Box(
                    Modifier
                        .then(if (fillWidth) Modifier.fillMaxWidth().aspectRatio(plate.width / plate.height) else Modifier)
                        .tileLaunch(press)
                        .tileSquish(tp)
                        .lumoraGlow(
                            plateShape, press, selected = selected, key = glowKey, poster = logoUrl, rest = rest,
                            currentShape = tp?.currentShape,
                            halo = if (strip) LumoraGlowDefaults.HaloSmall else LumoraGlowDefaults.Halo,
                        )
                        .tileClip(plateShape, tp)
                        .indication(press, ripple()),
                ) {
                    LumoraLogoPlate(
                        logoUrl, name, plate,
                        modifier = if (fillWidth) Modifier.fillMaxSize() else Modifier,
                        shape = plateShape, toned = strip, glow = false,
                    )
                }
            }
            Text(
                name,
                style = if (strip) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = if (strip) cs.onSurfaceVariant else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .then(if (strip) Modifier.fillMaxWidth() else Modifier)
                    .padding(top = LumoraTileDefaults.NameGap, start = 2.dp, end = 2.dp)
                    .clearAndSetSemantics { },
            )
        }
        if (!menuOnPicture) menu()
    }
}

/**
 * A live channel as a row tile (W2-HOME, the LOGO style Home's channel rows use; additive): its logo
 * on the plate that suits it ([LumoraLogoPlate], toned) at [size] in [shape] (10dp: a landscape
 * card), Lumora's glow in the channel's own colour, lit at [rest] like Library's channel cards (full on press), the LIVE pill top-start when
 * nothing is known to be on ([live]), what's on as a bar along the plate's foot ([progress]), the
 * name under it and the programme's title under that ([programme]; [reserveLine] keeps its room so
 * every tile of a row is one height). The column is the touch target; [description] what TalkBack
 * reads ("BBC One, now: EastEnders").
 */
@Composable
fun LumoraLiveTile(
    name: String,
    logo: String?,
    size: DpSize,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    glowKey: String? = null,
    selected: Boolean = false,
    live: Boolean = false,
    programme: String? = null,
    progress: Float? = null,
    reserveLine: Boolean = false,
    shape: Shape = LumoraTileDefaults.WideShape,
    description: String? = null,
    rest: Float = LumoraGlowDefaults.CHANNEL_REST,
    menu: @Composable () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val tp = rememberTilePress(press, shape, true)
    val logoUrl = logo?.takeIf { it.isNotBlank() }
    Box(modifier) {
        Column(
            Modifier
                .width(size.width)
                .tileClick(press, name, selected, description, onClick, onLongClick),
        ) {
            Box(
                Modifier
                    .size(size)
                    .tileLaunch(press)
                    .tileSquish(tp)
                    .lumoraGlow(shape, press, selected = selected, key = glowKey, poster = logoUrl, rest = rest, currentShape = tp?.currentShape)
                    .tileClip(shape, tp)
                    .indication(press, ripple()),
            ) {
                LumoraLogoPlate(logoUrl, name, size, shape = shape, toned = true, glow = false)
                if (live) LumoraStatusPill(stringResource(R.string.r2k_badge_live), accent = false, modifier = Modifier.align(Alignment.TopStart).padding(6.dp), compact = true)
                if (progress != null) TileProgress(progress, horizontal = 8.dp, vertical = 6.dp, height = 4.dp)
            }
            Text(
                name,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = LumoraTileDefaults.NameGap, start = 2.dp, end = 2.dp)
                    .quietWhen(description != null),
            )
            if (programme != null || reserveLine) {
                Text(
                    programme ?: " ",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(start = 2.dp, end = 2.dp)
                        .quietWhen(description != null),
                )
            }
        }
        menu()
    }
}

// ── Loading ──

/**
 * A loading block in the shape of what comes ([shape]); [pulse]: it breathes softly (no shimmer
 * sweep) on surfaceContainerHighest, else it is still on surfaceContainerHigh. Only while loading:
 * nothing animates once the content is there.
 *
 * W5-TILES: a page that provides [LocalPlaceholderPulse] (its ONE pulse, rememberPagePulse) drives
 * every block from it (0..1 mapped to the same 55..100% breath); with none provided (Discover,
 * Channels, the sheets) the block keeps its own breath as before. Either way the alpha is read in
 * the block's layer (ModulateAlpha: no offscreen layer), and the shape is drawn by the background
 * (no clip layer).
 */
@Composable
fun LumoraPlaceholder(modifier: Modifier, shape: Shape, pulse: Boolean = true) {
    if (!pulse) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, shape))
        return
    }
    val page = LocalPlaceholderPulse.current
    val fill = MaterialTheme.colorScheme.surfaceContainerHighest
    if (page != null) {
        Box(
            modifier
                .graphicsLayer {
                    alpha = PULSE_LOW + (1f - PULSE_LOW) * page.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .background(fill, shape),
        )
        return
    }
    val breath = rememberInfiniteTransition(label = "pulse")
    val a = breath.animateFloat(
        initialValue = PULSE_LOW,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
        label = "alpha",
    )
    Box(
        modifier
            .graphicsLayer {
                alpha = a.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .background(fill, shape),
    )
}

/**
 * A tile still on its way: the picture's shape ([pictureHeight], else 2:3 of the width [modifier]
 * gives) in [shape], and [lines] text bars under it at their places. [pulse]: the breathing blocks
 * with a name bar of [nameShare] (Library's rows); else the quiet still slot (Search's grids:
 * bars at 78% and 42%). Read out as nothing.
 */
@Composable
fun LumoraTileSlot(
    modifier: Modifier = Modifier,
    pictureHeight: Dp? = null,
    shape: Shape = LumoraTileDefaults.PosterShape,
    lines: Int = 2,
    pulse: Boolean = false,
    nameShare: Float = 0.8f,
) {
    Column(modifier.clearAndSetSemantics { }) {
        val picture = Modifier.fillMaxWidth().then(if (pictureHeight != null) Modifier.height(pictureHeight) else Modifier.aspectRatio(2f / 3f))
        LumoraPlaceholder(picture, shape, pulse)
        if (pulse) {
            if (lines >= 1) LumoraPlaceholder(Modifier.padding(top = 8.dp).fillMaxWidth(nameShare).height(12.dp), RoundedCornerShape(6.dp))
            if (lines >= 2) LumoraPlaceholder(Modifier.padding(top = 6.dp).fillMaxWidth(0.5f).height(10.dp), RoundedCornerShape(5.dp))
        } else {
            if (lines >= 1) LumoraPlaceholder(Modifier.padding(top = 8.dp, start = 2.dp).fillMaxWidth(0.78f).height(10.dp), CircleShape, pulse = false)
            if (lines >= 2) LumoraPlaceholder(Modifier.padding(top = 6.dp, start = 2.dp, bottom = 4.dp).fillMaxWidth(0.42f).height(8.dp), CircleShape, pulse = false)
        }
    }
}

/** A badge's distance from the picture's edges. */
private val BADGE_INSET = 6.dp
/** The same on a compact tile (under GRID_COMPACT_DP), as TileBadges' compact edge. */
private val BADGE_INSET_COMPACT = 4.dp
/** The least room between NEW EPISODE and the bookmark beside it. */
private val BADGE_GAP = 4.dp

/** A shadow under white words on art (the Continue card's line): dark and close, it holds on bright art. */
private val TextShadow = Shadow(Color(0xCC000000), Offset(0f, 1f), 8f)
/** Between the Continue card's words / wave and its play disc: the line never runs up to it. */
private val CONTINUE_DISC_GAP = 20.dp
private val STRIP_PLATE_RADIUS = 20.dp
private const val SQUISH = 0.95f
/** A pressed tile's corners: this much rounder (W4-MOTION). */
private val MORPH = 4.dp
/** A picture that came this soon after its tile was first composed was in memory: no fade. */
private const val AT_ONCE_MS = 64L
private const val PULSE_MS = 900
/** A pulsing block's faintest (LumoraPlaceholder's breath: 55% to 100%). */
private const val PULSE_LOW = 0.55f
private const val CONTINUE_LOGO_SHARE = 0.6f
/** The numeral's slot beside the poster, in posters: one digit, two digits (10). */
private const val RANK_SLOT_ONE = 0.46f
private const val RANK_SLOT_TWO = 0.88f
/** Between the numeral's ink (not its advance) and the poster's edge. */
private const val RANK_EDGE_GAP_DP = 2

private fun rankSlotShare(rank: Int): Float = if (rank >= 10) RANK_SLOT_TWO else RANK_SLOT_ONE
private const val RANK_GLYPH_SHARE = 0.52f
private const val RANK_BASELINE_DP = 4
private const val RANK_MIN_CONDENSE = 0.78f
private const val RANK_FOOT_ALPHA = 0.3f
