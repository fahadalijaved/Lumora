@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.compose.material3.toPath
import coil3.BitmapImage
import coil3.asImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.UrlLru
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A View [Drawable] (a profile avatar, a One UI menu icon that has no Material Symbol yet) as a
 * Compose [Painter]. Tints from `Icon(tint = …)` arrive as a colour filter on the drawable.
 */
class DrawablePainter(private val drawable: Drawable) : Painter() {
    override val intrinsicSize: Size
        get() = if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
            Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        } else Size.Unspecified

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        drawable.colorFilter = colorFilter?.asAndroidColorFilter()
        return true
    }

    override fun applyAlpha(alpha: Float): Boolean {
        drawable.alpha = (alpha * 255).roundToInt().coerceIn(0, 255)
        return true
    }

    override fun DrawScope.onDraw() {
        drawIntoCanvas { c ->
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            drawable.draw(c.nativeCanvas)
        }
    }
}

/**
 * A [Morph] between two Material shapes (MaterialShapes polygons, normalised to a unit square) at
 * [progress], as a Compose [Shape]: the pressed / selected morphs of M3E.
 */
class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

/**
 * The picture at [url] through the app's Coil loader (its own OkHttp pool for images.metahub.space,
 * CLAUDE.md "Artwork"), decoded at most [widthPx] x [heightPx] (inexact). Null until it arrives,
 * and when it fails. [tiny]: a poster's blurred stand-in, decoded 32 x 48 and scaled up.
 *
 * W5-TILES: a picture Coil's memory cache already holds (big enough for this request) is there in
 * the FIRST composition ([coilMemoryArt]): no frame without it, no coroutine. Otherwise it loads as
 * before.
 */
@Composable
fun rememberArt(url: String?, widthPx: Int, heightPx: Int, tiny: Boolean = false): ImageBitmap? {
    val ctx = LocalContext.current
    val w = if (tiny) TINY_W else widthPx.coerceAtLeast(1)
    val h = if (tiny) TINY_H else heightPx.coerceAtLeast(1)
    val hit = remember(url, w, h) { url?.takeIf { it.isNotBlank() }?.let { coilMemoryArt(ctx, it, w, h)?.asImageBitmap() } }
    var bmp by remember(url, tiny) { mutableStateOf(hit) }
    if (hit == null) {
        LaunchedEffect(url, tiny) {
            if (url.isNullOrBlank()) return@LaunchedEffect
            val req = ImageRequest.Builder(ctx).data(url)
                .size(w, h)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .build()
            try {
                val r = ctx.imageLoader.execute(req)
                (r as? SuccessResult)?.image?.let { bmp = it.toBitmap().asImageBitmap() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // No picture: the placeholder stays.
            }
        }
    }
    return hit ?: bmp
}

private const val TINY_W = 32
private const val TINY_H = 48

/**
 * What Coil's memory cache holds for [url] when it is good for a [widthPx] x [heightPx] request
 * ([scale], inexact, no transformations, hardware allowed): the very bitmap `execute` would answer
 * with from memory, read synchronously (usable in a remember block, before the first frame).
 *
 * Coil 3.3's key for such a request is the plain url (UriKeyer: the url string; MemoryCacheService
 * adds the size to the key only when there are transformations), unless the request names its own
 * [key]. A cached bitmap is good when it was decoded whole (not sampled down), or, sampled, when it
 * is at least as big as asked ([fitsRequest], MemoryCacheService.isCacheValueValidForSize's rule).
 * Null: not in memory, or too small (the caller loads it as before).
 */
internal fun coilMemoryArt(
    ctx: Context,
    url: String,
    widthPx: Int,
    heightPx: Int,
    scale: Scale = Scale.FILL,
    key: MemoryCache.Key = MemoryCache.Key(url),
): Bitmap? = try {
    val v = ctx.imageLoader.memoryCache?.get(key)
    val bmp = (v?.image as? BitmapImage)?.bitmap
    if (v == null || bmp == null || bmp.isRecycled) {
        null
    } else if (fitsRequest(bmp.width, bmp.height, v.extras[EXTRA_IS_SAMPLED] == true, widthPx, heightPx, scale)) {
        bmp
    } else null
} catch (_: Throwable) {
    null
}

/** Coil's memory-cache value extra: the bitmap was decoded smaller than its source. */
private const val EXTRA_IS_SAMPLED = "coil#is_sampled"

/** Coil's largest bitmap (ImageRequest.maxBitmapSize's default). */
private const val MAX_BITMAP_PX = 4096

/**
 * Whether a cached [srcW] x [srcH] bitmap answers an inexact [dstW] x [dstH] request at [scale]
 * (Coil 3.3, MemoryCacheService.isCacheValueValidForSize, without transformations): a bitmap that
 * was not [sampled] is the whole picture and answers any inexact size; a sampled one must be at
 * least as big as asked on the side that decides the scale (a pixel short is fine: rounding).
 */
@VisibleForTesting
internal fun fitsRequest(srcW: Int, srcH: Int, sampled: Boolean, dstW: Int, dstH: Int, scale: Scale): Boolean {
    if (!sampled) return true
    if (srcW <= 0 || srcH <= 0) return false
    val w = min(dstW.coerceAtLeast(1), MAX_BITMAP_PX)
    val h = min(dstH.coerceAtLeast(1), MAX_BITMAP_PX)
    val wp = w / srcW.toDouble()
    val hp = h / srcH.toDouble()
    val byWidth = if (scale == Scale.FILL) wp > hp else wp < hp
    val multiplier = if (byWidth) wp else hp
    val difference = if (byWidth) abs(w - srcW) else abs(h - srcH)
    return difference <= 1 || multiplier <= 1.0
}

/**
 * A title's logo through [ArtPrefetch] (the same bounded decode and in-memory copy the rest of the
 * app uses: one fetch per logo). [failed] is true once it is known there is none.
 */
class LogoState(val bitmap: ImageBitmap?, val failed: Boolean)

@Composable
fun rememberLogo(url: String?): LogoState {
    val ctx = LocalContext.current
    val now = remember(url) { ArtPrefetch.memoryBitmap(ctx, url)?.asImageBitmap() }
    var state by remember(url) { mutableStateOf(LogoState(now, url.isNullOrBlank())) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank() || state.bitmap != null) return@LaunchedEffect
        val b = try {
            ArtPrefetch.awaitLogo(ctx, url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        state = LogoState(b?.asImageBitmap(), b == null)
    }
    return state
}

/**
 * A title's logo for a CARD (W5-TILES: wide cards, the Continue card), drawn from a HARDWARE copy at
 * the logo box's own pixel size ([widthPx] x [heightPx], fitted): small, already on the GPU, nothing
 * to upload while a row scrolls. [rememberLogo] (the bounded software copy, readable pixels) stays
 * for the hero's ink and the title page.
 *
 * The logo itself comes through [ArtPrefetch] like every other logo (CLAUDE.md "Artwork": one fetch
 * per title), via [ArtPrefetch.awaitLogo]: a title it knows has no logo answers at once (no 404 per
 * card), a fetch already running (the hero's or Continue watching's warm-up, a tap) is JOINED rather
 * than started twice, and the decoded copy stays in ArtPrefetch's memory, so the title page opened
 * from the card has it ready. The card copy is then scaled from it off the main thread and kept in
 * Coil's memory cache under its own key ([CARD_LOGO_EXTRA], so it never stands in for another
 * request's copy of the same url).
 *
 * Synchronous on the first composition when it can be: the card copy from Coil's memory cache (big
 * enough for this box), else ArtPrefetch's decoded copy when it is in memory already (the hero's and
 * Continue watching's logos: shown at once, and nothing decoded twice). A logo that wasn't there last
 * time shows the name at once ([CardLogoMisses]) and is still asked for (instant when ArtPrefetch
 * knows it is missing; a logo that was only offline arrives). [LogoState.failed]: show the name.
 */
@Composable
fun rememberCardLogo(url: String?, widthPx: Int, heightPx: Int): LogoState {
    val ctx = LocalContext.current
    val u = url?.takeIf { it.isNotBlank() }
    val w = widthPx.coerceAtLeast(1)
    val h = heightPx.coerceAtLeast(1)
    val now = remember(u, w, h) {
        if (u == null) {
            LogoState(null, true)
        } else {
            (coilMemoryArt(ctx, u, w, h, Scale.FIT, cardLogoKey(u)) ?: ArtPrefetch.memoryBitmap(ctx, u))
                ?.let { LogoState(it.asImageBitmap(), false) }
        }
    }
    var state by remember(u) { mutableStateOf(now ?: LogoState(null, u != null && CardLogoMisses.missed(u))) }
    if (now == null) {
        LaunchedEffect(u, w, h) {
            val target = u ?: return@LaunchedEffect
            val logo = try {
                ArtPrefetch.awaitLogo(ctx, target)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (logo == null) {
                CardLogoMisses.remember(target)
                state = LogoState(null, true)
                return@LaunchedEffect
            }
            CardLogoMisses.forget(target)
            val card = cardLogoCopy(ctx, target, logo, w, h)
            state = LogoState((card ?: logo).asImageBitmap(), false)
        }
    }
    return now ?: state
}

/**
 * [logo] (ArtPrefetch's bounded software decode) fitted into [w] x [h] as a HARDWARE bitmap, put in
 * Coil's memory cache under [cardLogoKey] for the next composition. Off the main thread. Marked
 * sampled when it was scaled down, so a bigger box (unfolded) never takes it ([fitsRequest]). Null
 * when no hardware copy can be made (the caller draws [logo] itself).
 */
private suspend fun cardLogoCopy(ctx: Context, url: String, logo: Bitmap, w: Int, h: Int): Bitmap? =
    withContext(Dispatchers.Default) {
        try {
            val f = min(w / logo.width.toFloat(), h / logo.height.toFloat())
            val scaled = if (f < 1f) {
                Bitmap.createScaledBitmap(
                    logo,
                    (logo.width * f).roundToInt().coerceAtLeast(1),
                    (logo.height * f).roundToInt().coerceAtLeast(1),
                    true,
                )
            } else logo
            val hw = scaled.copy(Bitmap.Config.HARDWARE, false) ?: return@withContext null
            ctx.imageLoader.memoryCache?.set(
                cardLogoKey(url),
                MemoryCache.Value(hw.asImage(), mapOf(EXTRA_IS_SAMPLED to (scaled !== logo))),
            )
            hw
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

/** A card logo's own memory-cache key: the url, marked, so it never stands in for another size's copy. */
private fun cardLogoKey(url: String) = MemoryCache.Key(url, CARD_LOGO_EXTRA)

private val CARD_LOGO_EXTRA = mapOf("lumora#card_logo" to "1")

/**
 * Card logos that weren't there last time (none, or not reachable): the name on the first frame
 * when the card comes back, and still asked for (ArtPrefetch knows the ones that are gone for good).
 */
private object CardLogoMisses {
    private val missed = UrlLru<Boolean>(256)

    fun missed(url: String): Boolean = missed[url] == true

    fun remember(url: String) {
        missed[url] = true
    }

    fun forget(url: String) {
        if (missed[url] == true) missed[url] = false
    }
}
