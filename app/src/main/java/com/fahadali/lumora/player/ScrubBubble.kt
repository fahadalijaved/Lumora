package com.fahadali.lumora.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** The bubble's words (R2-08, P60). Pure: unit-tested. */
object ScrubText {
    /** "1:12:40", "05:09" (the player's own labels' style); "--:--" for no time. */
    fun clock(ms: Long): String {
        if (ms < 0) return "--:--"
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** How far a drag goes: "+2:15", "−0:40", "+1:02:03"; "0:00" for none. */
    fun jump(deltaMs: Long): String {
        val s = kotlin.math.abs(deltaMs) / 1000
        val body = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        return when {
            s == 0L -> body
            deltaMs > 0 -> "+$body"
            else -> "−$body"
        }
    }

    /** Time left as the right-hand label shows it: "−38:12". */
    fun left(ms: Long): String = "−" + clock(ms.coerceAtLeast(0))

    /**
     * When it ends at this pace: [nowMs] plus what's left ([durationMs] − [positionMs]) at [speed].
     * Null when there's nothing to say (no length, or it's over).
     */
    fun endsAt(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long? =
        endsAtMs(nowMs, positionMs, durationMs, speed).takeIf { it >= 0 }

    /** [endsAt] without boxing (the player asks on every progress tick): -1 for nothing to say. */
    fun endsAtMs(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long {
        if (durationMs <= 0 || positionMs >= durationMs) return -1L
        val pace = if (speed > 0f) speed else 1f
        return nowMs + ((durationMs - positionMs.coerceAtLeast(0)) / pace).toLong()
    }

    /** Frame previews are cached per this much of the film. */
    const val FRAME_STEP_MS = 10_000L

    /** The cache slot of [positionMs]. */
    fun bucket(positionMs: Long): Long = positionMs.coerceAtLeast(0) / FRAME_STEP_MS
}

/**
 * Frames for the scrub bubble, for a file on the phone only (Downloads): network streams get the
 * time alone, no extra traffic on a debrid link or a torrent. MediaMetadataRetriever on IO, one
 * frame asked at a time (the drag's latest spot wins), small (~160px wide) and cached per 10 s of
 * the film ([ScrubText.FRAME_STEP_MS]). [release] when the title changes or the player goes.
 */
class FramePreviews(private val context: Context, private val scope: CoroutineScope, private val releaseScope: CoroutineScope) {
    @Volatile private var source: String? = null
    /** The retriever and its file: only touched under [lock], on IO. */
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverFor: String? = null
    private val lock = Mutex()
    private val cache = LruCache<Long, Bitmap>(CACHED)
    private var job: Job? = null
    @Volatile private var wanted = -1L

    /** Previews come for this file from now on; null (not a file on the phone): none. */
    fun open(url: String?) {
        if (url == source) return
        release()
        source = url
    }

    val available: Boolean get() = source != null

    /** The frame for [positionMs]: from the cache at once, else when it's read ([onFrame] with its slot). */
    fun request(positionMs: Long, onFrame: (Long, Bitmap) -> Unit) {
        val url = source ?: return
        val bucket = ScrubText.bucket(positionMs)
        cache.get(bucket)?.let { onFrame(bucket, it); return }
        wanted = bucket
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                val b = wanted
                val bmp = try {
                    withContext(Dispatchers.IO) { lock.withLock { frameAt(url, b * ScrubText.FRAME_STEP_MS + ScrubText.FRAME_STEP_MS / 2) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (source != url) return@launch
                if (bmp != null) {
                    cache.put(b, bmp)
                    onFrame(b, bmp)
                }
                // Nothing newer asked for while it was read: done.
                if (wanted == b) return@launch
            }
        }
    }

    /** Called under [lock], on IO. Null: no frame there (or it can't be read, or the file changed). */
    private fun frameAt(url: String, atMs: Long): Bitmap? {
        if (source != url) return null
        val r = retriever?.takeIf { retrieverFor == url } ?: run {
            retriever?.let { old -> runCatching { old.release() } }
            retriever = null
            retrieverFor = null
            val m = MediaMetadataRetriever()
            try {
                if (url.startsWith("/")) m.setDataSource(url) else m.setDataSource(context, Uri.parse(url))
            } catch (e: Exception) {
                runCatching { m.release() }
                throw e
            }
            retriever = m
            retrieverFor = url
            m
        }
        val us = atMs * 1000
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FRAME_W_PX, FRAME_H_PX)
        } else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        if (raw == null || raw.width <= 0 || raw.height <= 0) return null
        if (raw.width <= FRAME_W_PX) return raw
        val scaled = Bitmap.createScaledBitmap(raw, FRAME_W_PX, (FRAME_W_PX.toLong() * raw.height / raw.width).toInt().coerceAtLeast(1), true)
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    /** Forgets the file: no more previews until [open] again. */
    fun release() {
        job?.cancel()
        job = null
        val had = source != null
        source = null
        wanted = -1L
        cache.evictAll()
        if (!had) return
        // Off the main thread, after a frame being read (release can take a moment).
        releaseScope.launch(Dispatchers.IO) {
            lock.withLock {
                retriever?.let { runCatching { it.release() } }
                retriever = null
                retrieverFor = null
            }
        }
    }

    private companion object {
        const val CACHED = 30
        const val FRAME_W_PX = 160
        const val FRAME_H_PX = 90
    }
}
