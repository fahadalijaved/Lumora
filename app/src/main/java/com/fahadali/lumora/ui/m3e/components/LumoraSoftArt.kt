package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A picture that must read as blurred (a poster's stand-in under a title's hero, a still under Hide
 * spoilers), without a blur pass (docs/M3E_MIGRATION.md "Performance (W5)" 4): decoded TINY and
 * EXACTLY that size through the app's Coil loader (its own image pool, CLAUDE.md "Artwork"), so a
 * sharp copy already in memory is never what shows, then made soft once, off the main thread: a step
 * down to colour fields, then filtered 2x steps up to about [SOFT_W] wide. Drawn scaled up with
 * filtering (FilterQuality.Low), it looks blurred on every API level, and nothing runs per frame.
 * The breathing field's recipe; the soft copies are kept here (by bytes) so a list scrolled back
 * shows them at once. The tiny decode stays out of Coil's memory cache (LumoraTiles' PosterWash
 * does the same), so it never stands in for the sharp poster or still under the same url.
 */
object LumoraSoftArt {
    /** A poster's tiny decode (2:3). */
    const val POSTER_W = 32
    const val POSTER_H = 48

    /** A still's tiny decode (16:9). */
    const val STILL_W = 32
    const val STILL_H = 18

    /** The soft copy's width: wide enough that the last filtered scale-up never shows a block. */
    const val SOFT_W = 256

    private const val CACHE_BYTES = 6 * 1024 * 1024

    private val soft = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private fun key(url: String, w: Int, h: Int) = "$url@${w}x$h"

    /** The soft copy of [url] at [w] x [h] made earlier this run, or null. */
    fun cached(url: String?, w: Int, h: Int): ImageBitmap? =
        url?.takeIf { it.isNotBlank() }?.let { soft.get(key(it, w, h)) }

    /**
     * [url] decoded exactly [w] x [h] (software) and made soft; null when it can't be had. Cancellation
     * passes through.
     */
    suspend fun load(context: Context, url: String, w: Int, h: Int): ImageBitmap? {
        cached(url, w, h)?.let { return it }
        val req = ImageRequest.Builder(context).data(url)
            .size(w.coerceAtLeast(1), h.coerceAtLeast(1))
            .scale(Scale.FILL)
            .precision(Precision.EXACT)
            // Never in Coil's memory cache: without transformations the size is not in the key, so
            // this tiny decode would replace the sharp Home poster / still under the plain url (an
            // EXACT request rejects the larger entry and decodes again from disk), and the tiles'
            // first-frame peek would then miss it. Our own LRU keeps the soft copy.
            .memoryCachePolicy(CachePolicy.DISABLED)
            // Software: the soft copy is drawn from it.
            .allowHardware(false)
            .build()
        val tiny = try {
            (context.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        val made = withContext(Dispatchers.Default) {
            try {
                soften(tiny).asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        } ?: return null
        soft.put(key(url, w, h), made)
        return made
    }

    /**
     * [tiny] made soft: a step down first (what is left is colour fields, not detail), then filtered
     * 2x steps up to at least [softW] wide. Pure bitmap work, once per picture.
     */
    fun soften(tiny: Bitmap, softW: Int = SOFT_W): Bitmap {
        val src = if (tiny.config == Bitmap.Config.HARDWARE) tiny.copy(Bitmap.Config.ARGB_8888, false) else tiny
        var b = Bitmap.createScaledBitmap(src, (src.width / 2).coerceAtLeast(1), (src.height / 2).coerceAtLeast(1), true)
        while (b.width < softW) {
            b = Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
        }
        return b
    }
}

/**
 * [url]'s soft copy ([LumoraSoftArt]) decoded exactly [w] x [h]: the one made earlier this run at
 * once, else null until it is made (and when it fails).
 */
@Composable
fun rememberSoftArt(url: String?, w: Int = LumoraSoftArt.STILL_W, h: Int = LumoraSoftArt.STILL_H): ImageBitmap? {
    val ctx = LocalContext.current
    var bmp by remember(url, w, h) { mutableStateOf(LumoraSoftArt.cached(url, w, h)) }
    LaunchedEffect(url, w, h) {
        if (url.isNullOrBlank() || bmp != null) return@LaunchedEffect
        bmp = LumoraSoftArt.load(ctx, url, w, h)
    }
    return bmp
}
