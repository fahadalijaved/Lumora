package com.fahadali.lumora.tv.player

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.fahadali.lumora.player.Chapters
import com.fahadali.lumora.player.ScrubText
import com.fahadali.lumora.player.StreamSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** The film's own chapters on the TV: where they may be read from, and the timeline's cuts. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object TvChapters {
    /** A torrent's chapters are only looked for this close to its start (bytes): that part is there already. */
    private const val TORRENT_HEAD = 4L * 1024 * 1024

    /** What to read [url]'s chapters with; null: not from there (a playlist, or an IPTV account's link: it may allow one connection). */
    fun bytes(url: String, stremio: Boolean, sources: StreamSourceFactory, headers: Map<String, String>): Chapters.Bytes? {
        val local = url.startsWith("/") || url.startsWith("file:") || url.startsWith("content:")
        if (local) return sources.bytesOf(url, emptyMap())
        if (!stremio) return null
        if (url.startsWith("http://127.") || url.startsWith("http://localhost")) return sources.bytesOf(url, headers, TORRENT_HEAD)
        return if (ScrubText.framesFrom(url)) sources.bytesOf(url, headers) else null
    }

    suspend fun read(bytes: Chapters.Bytes): List<com.fahadali.lumora.player.Chapter> = try {
        withTimeoutOrNull(12_000) { runInterruptible(Dispatchers.IO) { Chapters.read(bytes) } }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    /** Dark lines across a [trackPx] tall track, where the chapters start ([fractions]). */
    class Cuts(private val fractions: List<Float>, private val widthPx: Float, private val trackPx: Float) : Drawable() {
        private val paint = Paint()

        override fun draw(canvas: Canvas) {
            val b = bounds
            paint.reset()
            paint.color = LINE
            val cy = b.exactCenterY()
            for (x in places(fractions, b.width().toFloat(), widthPx)) canvas.drawRect(b.left + x, cy - trackPx / 2f, b.left + x + widthPx, cy + trackPx / 2f, paint)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The cuts' left edges on a track [width] long: none so close to another (or an end) that a sliver would be left. */
    fun places(fractions: List<Float>, width: Float, cut: Float): List<Float> {
        val out = ArrayList<Float>()
        var last = 0f
        for (f in fractions) {
            val x = f * width - cut / 2f
            if (x - last < cut * 3 || width - (x + cut) < cut * 3) continue
            out += x
            last = x + cut
        }
        return out
    }

    const val LINE = 0xF2101014.toInt()
}
