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

    /**
     * Whether [url] is a link frames may be read from while the timeline is dragged: a film's own file on the web. Not a playlist
     * of pieces (HLS, DASH), and not our own torrent server, where a look ahead would pull the download away from the player.
     */
    fun framesFrom(url: String): Boolean {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        val host = url.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()
        if (host == "localhost" || host.startsWith("127.") || host.startsWith("[")) return false
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return listOf(".m3u8", ".m3u", ".mpd", ".ism", "/manifest").none { path.endsWith(it) }
    }

    /** Of [have], the slot nearest to [wanted]; null: none. */
    fun nearest(wanted: Long, have: Collection<Long>): Long? = have.minByOrNull { kotlin.math.abs(it - wanted) }

    /**
     * [n] slots spread evenly over a film of [durationMs], in an order that covers all of it early: the middle, the quarters, the
     * eighths. Its very start and end are left out (black, logos, credits).
     */
    fun spread(durationMs: Long, n: Int): List<Long> {
        val out = LinkedHashSet<Long>()
        var parts = 2
        while (out.size < n && parts <= 4 * n) {
            for (i in 1 until parts step 2) if (out.size < n) out += bucket(durationMs * i / parts)
            parts *= 2
        }
        return out.toList()
    }

    /** The cache slot of [positionMs]. */
    fun bucket(positionMs: Long): Long = positionMs.coerceAtLeast(0) / FRAME_STEP_MS
}

/**
 * Frames for the scrub bubble: of a file on the phone (Downloads), and since 2026-12-24 of a film's direct link
 * ([ScrubText.framesFrom]) while [linksAllowed] (never on mobile data). A link is only read from while the timeline is dragged,
 * its connection is closed [LINK_IDLE_MS] after the last frame, and one that answers slowly or can't be read is left alone
 * for the rest of the title: the bubble then says the time, as before. MediaMetadataRetriever on IO, one
 * frame asked at a time (the drag's latest spot wins), small (~160px wide) and cached per 10 s of
 * the film ([ScrubText.FRAME_STEP_MS]). [release] when the title changes or the player goes.
 */
class FramePreviews(
    private val context: Context, private val scope: CoroutineScope, private val releaseScope: CoroutineScope,
    private val linksAllowed: () -> Boolean = { false },
) {
    @Volatile private var source: String? = null
    /** [source] is a link, what it is asked with, and what is known of it. */
    private var link = false
    private var headers: Map<String, String> = emptyMap()
    @Volatile private var failures = 0
    private var gotOne = false
    private var closing: Job? = null
    /** The retriever and its file: only touched under [lock], on IO. */
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverFor: String? = null
    private val lock = Mutex()
    private val cache = LruCache<Long, Bitmap>(CACHED)
    private var job: Job? = null
    @Volatile private var wanted = -1L

    /** Previews come for this file from now on; null (not a file on the phone): none. */
    fun open(url: String?, headers: Map<String, String> = emptyMap()) {
        if (url == source) return
        release()
        source = url
        link = url != null && ScrubText.framesFrom(url)
        this.headers = headers
        failures = 0
        gotOne = false
    }

    /** Frames may be asked for now. */
    val available: Boolean get() = source != null && (!link || (failures < LINK_TRIES && linksAllowed()))

    /** The bubble keeps a place for the frame: at once for a file, for a link once it has shown that it can. */
    val shows: Boolean get() = available && (!link || gotOne)

    /**
     * The picture for [positionMs]: the nearest there is at once ([onFrame]'s exact = false when it is of another spot), then the
     * spot's own when it's read. Whatever arrives counts, also when the finger has moved on: it may be the nearest now (a frame
     * was only shown to a finger still on its very spot, and a slow link looked "hit and miss", 2026-12-24).
     */
    fun request(positionMs: Long, onFrame: (Bitmap, exact: Boolean) -> Unit) {
        if (source == null) return
        val bucket = ScrubText.bucket(positionMs)
        closing?.cancel()
        wanted = bucket
        show = onFrame
        tell()
        if (cache.get(bucket) == null) read()
    }

    /** The drag is over: nothing more is shown, what is being read still goes into the cache. */
    fun done() {
        show = null
        if (link) closeLater()
    }

    /**
     * A link's film of [durationMs] is likely to be dragged through (its controls are up): a few frames spread over it are read
     * ahead, one at a time and only while [quiet] says the film itself has enough, so that a drag has something near everywhere.
     */
    fun warm(durationMs: Long, quiet: () -> Boolean) {
        if (!link || !available || durationMs < WARM_FROM_MS) return
        this.quiet = quiet
        if (warmedFor != source) {
            warmedFor = source
            ahead.clear()
            ahead.addAll(ScrubText.spread(durationMs, WARM_FRAMES))
        }
        // Left over from last time (the film needed the line itself): on with it.
        if (ahead.isEmpty()) return
        closing?.cancel()
        read()
    }

    private var show: ((Bitmap, Boolean) -> Unit)? = null
    private var warmedFor: String? = null
    private var quiet: () -> Boolean = { true }
    /** What [warm] still wants read. */
    private val ahead = ArrayDeque<Long>()

    private fun tell() {
        val to = show ?: return
        val near = ScrubText.nearest(wanted, cache.snapshot().keys) ?: return
        cache.get(near)?.let { to(it, near == wanted) }
    }

    /** The finger's spot first, then what is wanted ahead; ends when there is nothing left. */
    private fun next(): Long? {
        if (show != null && wanted >= 0 && cache.get(wanted) == null && wanted != missed) return wanted
        while (ahead.isNotEmpty()) {
            if (!quiet()) return null
            val b = ahead.removeFirst()
            if (cache.get(b) == null) return b
        }
        return null
    }

    /** The spot asked for last that had no frame: not asked for again and again while the finger rests there. */
    private var missed = -1L

    private fun read() {
        val url = source ?: return
        if (job?.isActive == true) return
        job = scope.launch {
            while (available) {
                val b = next() ?: break
                val asked = android.os.SystemClock.elapsedRealtime()
                val bmp = try {
                    withContext(Dispatchers.IO) { lock.withLock { frameAt(url, b * ScrubText.FRAME_STEP_MS + ScrubText.FRAME_STEP_MS / 2) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (source != url) return@launch
                missed = if (bmp == null) b else -1L
                if (bmp != null) {
                    gotOne = true
                    cache.put(b, bmp)
                    tell()
                }
                // In a row: one slow answer says nothing about the next.
                if (link) failures = if (bmp == null || android.os.SystemClock.elapsedRealtime() - asked > LINK_SLOW_MS) failures + 1 else 0
            }
            if (link) closeLater()
        }
    }

    /** A link's connection isn't kept open for a next drag that may never come (it reads ahead while it is). The frames stay. */
    private fun closeLater() {
        closing?.cancel()
        closing = scope.launch {
            kotlinx.coroutines.delay(LINK_IDLE_MS)
            withContext(Dispatchers.IO) {
                lock.withLock {
                    retriever?.let { runCatching { it.release() } }
                    retriever = null
                    retrieverFor = null
                }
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
                if (url.startsWith("/")) m.setDataSource(url)
                else if (ScrubText.framesFrom(url)) m.setDataSource(url, headers)
                else m.setDataSource(context, Uri.parse(url))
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
        closing?.cancel()
        val had = source != null
        source = null
        wanted = -1L
        missed = -1L
        show = null
        warmedFor = null
        ahead.clear()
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
        const val CACHED = 60
        /** How many frames [warm] reads, and how long a film must be for it. */
        const val WARM_FRAMES = 16
        const val WARM_FROM_MS = 5 * 60_000L
        /** A link that failed, or took longer than [LINK_SLOW_MS], this often in a row is left alone. */
        const val LINK_TRIES = 4
        const val LINK_SLOW_MS = 15_000L
        const val LINK_IDLE_MS = 8_000L
        const val FRAME_W_PX = 160
        const val FRAME_H_PX = 90
    }
}
