package com.fahadali.lumora.tv

import android.graphics.PorterDuff
import android.widget.ImageView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch

/**
 * Artwork at the size a TV row's card draws it (R1-08). A card is 256 x 144 dp at most, so it never
 * asks for the full-screen picture: MetaHub's SMALL background is 480 x 270 (~20 KB), its MEDIUM one
 * (the backdrop behind the hero) is ~700 KB. Logos are bounded; a TMDB "original" decodes to ~19 MB.
 *
 * Nothing here prefetches: a card loads its own picture when it is bound (CLAUDE.md: never bulk-
 * prefetch backdrops; only the focused card's wide picture loads, after the dwell).
 */
object TvArt {
    private const val METAHUB = "https://images.metahub.space"

    /** Card logos are decoded at most this big (px). */
    private const val LOGO_W = 400
    private const val LOGO_H = 150

    /** A poster decoded this small, then drawn back up with filtering: a soft wash of its colours. */
    private const val WASH_W = 8
    private const val WASH_H = 12

    /** Darkens the wash so the poster over it, and the caption, stand out. */
    private const val WASH_SHADE = 0x73000000

    /**
     * A title's backdrop at card size: MetaHub's small background for IMDb ids (an episode key gives
     * its show's), else what [TitleArt.backdrop] knows (a TMDB-keyed title's catalog backdrop).
     * Null for IPTV, which only has a backdrop once its provider's info was read.
     */
    fun backdropSmall(url: String?): String? =
        TitleArt.imdbId(url)?.let { "$METAHUB/background/small/$it/img" } ?: TitleArt.backdrop(url)

    /** A title's clear logo (MetaHub for IMDb ids, else the one its catalog gave). Null for IPTV. */
    fun logo(url: String?): String? = TitleArt.logo(url)

    /**
     * [url]'s logo into [view], bounded and fitted. At once when the hero or the neighbours' warm-up
     * already decoded it ([ArtPrefetch.memoryBitmap]); otherwise from the image loader (its disk
     * cache, usually). [done] says whether a logo is up: false means show the name instead. It runs
     * synchronously for a logo that is in memory.
     */
    fun loadLogo(view: ImageView, url: String?, done: (Boolean) -> Unit) {
        view.dispose()
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            done(false)
            return
        }
        ArtPrefetch.memoryBitmap(view.context, url)?.let {
            view.setImageBitmap(it)
            done(true)
            return
        }
        view.setImageDrawable(null)
        view.load(url) {
            size(LOGO_W, LOGO_H)
            scale(Scale.FIT)
            precision(Precision.INEXACT)
            crossfade(false)
            listener(
                onSuccess = { _, _ -> done(true) },
                onError = { _, _ -> done(false) },
            )
        }
    }

    /** [src] cut to what can be seen of it; null: nothing to cut (or nothing there). */
    fun ink(src: android.graphics.Bitmap): android.graphics.Bitmap? {
        val b = if (src.config == android.graphics.Bitmap.Config.HARDWARE) src.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null else src
        val row = IntArray(b.width)
        var left = b.width; var right = -1; var top = -1; var bottom = -1
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            val first = row.indexOfFirst { it ushr 24 > INK_ALPHA }
            if (first < 0) continue
            if (top < 0) top = y
            bottom = y
            left = minOf(left, first)
            right = maxOf(right, row.indexOfLast { it ushr 24 > INK_ALPHA })
        }
        if (top < 0 || (left == 0 && top == 0 && right == b.width - 1 && bottom == b.height - 1)) return null
        return android.graphics.Bitmap.createBitmap(b, left, top, right - left + 1, bottom - top + 1)
    }

    /** Fainter than this is a logo's haze, not the logo: it stood off the margin by it. */
    private const val INK_ALPHA = 72

    /**
     * Behind a poster fitted whole on a wide card: the poster's own colours as a soft, darkened wash
     * (decoded [WASH_W] x [WASH_H] and stretched with filtering), so the card is never a blank tile
     * with a portrait picture in the middle. The poster is usually in the disk cache already.
     */
    fun loadWash(view: ImageView, poster: String?) {
        view.dispose()
        view.setImageDrawable(null)
        if (poster.isNullOrBlank()) return
        view.load(poster) {
            size(WASH_W, WASH_H)
            precision(Precision.EXACT)
            scale(Scale.FILL)
            crossfade(false)
        }
    }

    /** An ImageView set up to show a wash ([loadWash]): stretched, filtered, shaded. */
    fun washView(view: ImageView) {
        view.scaleType = ImageView.ScaleType.FIT_XY
        view.setColorFilter(WASH_SHADE, PorterDuff.Mode.SRC_ATOP)
    }
}
