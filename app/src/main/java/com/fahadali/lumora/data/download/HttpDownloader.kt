package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.PlaylistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Segmented, resumable HTTP download into one file. Each segment is a byte range fetched on its own
 * connection and written at its offset; segments report how far they got, so a retry (or the next
 * app launch) only fetches what's missing. Short read timeouts turn a stalled connection into a
 * retry instead of a hang.
 *
 * W6-DLFIX: every answer is checked against the file being built BEFORE a byte is written (a
 * 206's Content-Range start and total, a 200's offset and length, the ETag, the type and the first
 * bytes): a different file, a page or a playlist is never spliced in ([SourceChanged],
 * [BadContent]). An unknown length asks with `Range: bytes=0-` and takes the total from the GET's
 * own headers. A server that ignores ranges starts again from 0 (the .part truncated). Segments
 * retry on their own, under a supervisor, so one refused segment never cancels the healthy ones.
 */
class HttpDownloader(
    base: OkHttpClient,
    private val url: String,
    private val headers: Map<String, String>,
    private val file: File,
    total: Long,
    /** The ETag the probe saw: an answer with another one is another file. */
    private val etag: String? = null,
    /** At most this many segments at once (1: one connection, e.g. an Xtream account). */
    private val parallel: Int = Downloads.PARALLEL,
    /**
     * The answer for byte 0, before anything of it is written: the caller checks the size and keeps
     * the final URL, type and validators. Throwing stops the whole download (the error is rethrown).
     */
    private val onMeta: (Meta) -> Unit = {},
    /** How a segment waits before its own retry (tests make it instant). */
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val http = base.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** The size: as given, or adopted from the first GET when it wasn't known. */
    @Volatile private var total: Long = total
    val adoptedTotal: Long get() = total

    private val lock = Any()

    /** What the probe learned. [finalUrl]: after redirects (segments go there). */
    data class Probe(
        val length: Long,
        val ranges: Boolean,
        val finalUrl: String? = null,
        val contentType: String? = null,
        val etag: String? = null,
        val lastModified: String? = null,
    )

    /** The headers of the answer for byte 0 ([onMeta]). [total]: known now, or 0 or less. */
    data class Meta(
        val code: Int,
        val finalUrl: String,
        val contentType: String?,
        val etag: String?,
        val lastModified: String?,
        val total: Long,
    )

    /** An HTTP error status (the message keeps the old "HTTP 403" form). */
    class HttpStatus(val code: Int) : IOException("HTTP $code")

    /** The link now answers for another file (or 416): start the file again from a fresh probe. */
    class SourceChanged(why: String) : IOException("The file at this link changed ($why)")

    /** A page, a JSON error or a playlist, not a video. */
    class BadContent(val contentType: String?) : IOException("Not a video (${contentType ?: "unknown type"})")

    /** The server ignores ranges and other segments are still open: start again from byte 0, one connection. */
    class RestartFromZero : IOException("The server can't resume: starting again from the beginning")

    /** The .part is missing or isn't the size it should be: resuming would leave zeros in it. */
    class PartLost(why: String) : IOException("The partly downloaded file is gone ($why)")

    /** Remaining segments, bytes done overall, bytes per second. */
    fun interface Progress { fun on(remaining: List<LongArray>, done: Long, speed: Long) }

    suspend fun run(segments: List<LongArray>, progress: Progress) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val live = segments.map { it.copyOf() } // [next byte, end] per segment, advanced as we go
        val already = doneIn(live, total)
        // Never resume into a missing or short file: the bytes counted as done would be zeros.
        if (already > 0) {
            if (!file.exists()) throw PartLost("no .part")
            val t = total
            if (t > 0 && file.length() != t) throw PartLost("${file.length()} of $t bytes")
            if (t <= 0 && file.length() < already) throw PartLost("${file.length()} of $already bytes")
        }
        RandomAccessFile(file, "rw").use { raf -> if (total > 0 && raf.length() != total) raf.setLength(total) }
        val written = AtomicLong(already)
        var lastTick = System.currentTimeMillis()
        var lastBytes = written.get()
        fun tick(force: Boolean = false) {
            val now = System.currentTimeMillis()
            synchronized(lock) {
                if (!force && now - lastTick < 700) return
                val speed = ((written.get() - lastBytes) * 1000 / (now - lastTick).coerceAtLeast(1))
                lastTick = now
                lastBytes = written.get()
                progress.on(live.filter(::pending).map { it.copyOf() }, written.get(), speed)
            }
        }
        val errors = ConcurrentLinkedQueue<Throwable>()
        val permits = Semaphore(parallel.coerceAtLeast(1))
        try {
            coroutineScope {
                // A supervisor: a segment that fails (a 403 on one connection) leaves the others
                // running. Only a different file / page stops all of them.
                val group = SupervisorJob(coroutineContext[Job])
                val segScope = CoroutineScope(coroutineContext + group)
                for (seg in live.filter(::pending)) segScope.launch {
                    permits.withPermit {
                        val e = segment(seg, live, written) { tick() }
                        if (e != null) {
                            errors += e
                            if (stopsAll(e)) group.cancelChildren()
                        }
                    }
                }
                group.complete()
                group.join()
            }
        } finally {
            // Also after a failure: the caller saves exactly what is left (a retry asks for it).
            tick(force = true)
        }
        errors.minByOrNull(::rank)?.let { throw it }
    }

    /** One segment until it is complete, retrying network drops on its own. Null: done; else why it stopped. */
    private suspend fun segment(seg: LongArray, live: List<LongArray>, written: AtomicLong, onBytes: () -> Unit): Throwable? {
        var tries = 0
        while (pending(seg)) {
            currentCoroutineContext().ensureActive()
            val before = seg[0]
            try {
                fetch(seg, live, written, onBytes)
                // An unknown length read to its end: this segment is complete.
                if (seg[1] < 0) seg[1] = seg[0] - 1
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: HttpStatus) {
                return e
            } catch (e: SourceChanged) {
                return e
            } catch (e: BadContent) {
                return e
            } catch (e: RestartFromZero) {
                return e
            } catch (e: PartLost) {
                return e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (seg[0] > before) tries = 0
                if (++tries > SEGMENT_TRIES) return e
                DlLog.i("segment ${seg[0]}-${seg[1]}: ${e.message}; again (${tries}/$SEGMENT_TRIES)")
                pause(SEGMENT_RETRY_MS * tries)
            } catch (e: Exception) {
                // The caller's own check of the first answer ([onMeta]): stop everything.
                return e
            }
        }
        return null
    }

    private suspend fun fetch(seg: LongArray, live: List<LongArray>, written: AtomicLong, onBytes: () -> Unit) {
        val open = seg[1] < 0
        val call = http.newCall(request(url, headers, if (open) "bytes=${seg[0]}-" else "bytes=${seg[0]}-${seg[1]}"))
        // Cancelling (pause, Wi-Fi hold) closes the socket instead of waiting for the read timeout.
        val cancel = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { res ->
                log("segment", res)
                if (res.code == 416) throw SourceChanged("HTTP 416")
                if (!res.isSuccessful) throw HttpStatus(res.code)
                val type = res.header("Content-Type")
                if (refusedType(type)) throw BadContent(type)
                if (etag != null) res.header("ETag")?.let { if (it != etag) throw SourceChanged("ETag $it, not $etag") }
                val body = res.body ?: throw IOException("Empty response")
                if (res.code == 206) {
                    val cr = ContentRange.parse(res.header("Content-Range")) ?: throw SourceChanged("206 without Content-Range")
                    if (cr.start != seg[0]) throw SourceChanged("starts at ${cr.start}, not ${seg[0]}")
                    val t = total
                    if (t > 0 && cr.total != null && cr.total != t) throw SourceChanged("${cr.total} bytes, not $t")
                    if (t <= 0 && cr.total != null && cr.total > 0) adopt(seg, cr.total)
                } else {
                    val len = body.contentLength()
                    if (seg[0] > 0) restartAtZero(seg, live, written, len)
                    val t = total
                    if (t > 0 && len >= 0 && len != t) throw SourceChanged("$len bytes, not $t")
                    if (t <= 0 && len > 0) adopt(seg, len)
                }
                val source = body.source()
                if (seg[0] == 0L) {
                    source.request(SNIFF_BYTES)
                    val head = source.peek().readByteArray(minOf(SNIFF_BYTES, source.buffer.size))
                    if (looksLikeText(head, type)) throw BadContent(type)
                    onMeta(Meta(res.code, res.request.url.toString(), type, res.header("ETag"), res.header("Last-Modified"), total))
                }
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(seg[0])
                    val buf = ByteArray(256 * 1024)
                    val input = source.inputStream()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val max = if (seg[1] < 0) buf.size.toLong() else minOf(buf.size.toLong(), seg[1] - seg[0] + 1)
                        if (max <= 0) break
                        val n = input.read(buf, 0, max.toInt())
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        seg[0] += n
                        written.addAndGet(n.toLong())
                        onBytes()
                    }
                }
                if (seg[1] >= 0 && seg[0] <= seg[1]) throw IOException("Connection closed early")
            }
        } finally {
            cancel?.dispose()
        }
    }

    /** The total, learned from a GET's own headers: the open segment becomes a closed one. */
    private fun adopt(seg: LongArray, length: Long) = synchronized(lock) {
        if (total > 0) return@synchronized
        total = length
        seg[1] = length - 1
        RandomAccessFile(file, "rw").use { it.setLength(length) }
        DlLog.i("length from the GET: $length")
    }

    /**
     * A 200 for a resume: the server ignores ranges. The only segment left starts again at 0 in a
     * truncated file (the whole body is the file); with others open, the caller starts over.
     */
    private fun restartAtZero(seg: LongArray, live: List<LongArray>, written: AtomicLong, len: Long) = synchronized(lock) {
        if (live.any { it !== seg && pending(it) }) throw RestartFromZero()
        val t = total
        if (t > 0 && len >= 0 && len != t) throw SourceChanged("$len bytes, not $t")
        RandomAccessFile(file, "rw").use { raf -> raf.setLength(0); if (t > 0) raf.setLength(t) }
        written.set(0)
        seg[0] = 0
        if (t > 0) seg[1] = t - 1
        DlLog.i("the server ignores ranges: from byte 0 again")
    }

    private fun log(what: String, res: Response) = DlLog.i(
        "$what ${res.request.header("Range")}: ${res.code} host=${res.request.url.host} type=${res.header("Content-Type")} " +
            "length=${res.header("Content-Length")} range=${res.header("Content-Range")}",
    )

    /** "bytes a-b/total" (total null for "*"). */
    internal data class ContentRange(val start: Long, val end: Long, val total: Long?) {
        companion object {
            private val RE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
            fun parse(h: String?): ContentRange? {
                val m = RE.find(h ?: return null) ?: return null
                return ContentRange(m.groupValues[1].toLong(), m.groupValues[2].toLong(), m.groupValues[3].toLongOrNull())
            }
        }
    }

    companion object {
        /** A segment retries a network drop this many times on its own (progress resets the count). */
        private const val SEGMENT_TRIES = 3
        private const val SEGMENT_RETRY_MS = 1_000L
        private const val SNIFF_BYTES = 16L

        /** Size and whether the server takes byte ranges (needed to split and to resume). */
        suspend fun probe(base: OkHttpClient, url: String, headers: Map<String, String>): Probe = withContext(Dispatchers.IO) {
            base.newCall(request(url, headers, "bytes=0-0")).execute().use { res ->
                DlLog.i(
                    "probe: ${res.code} host=${res.request.url.host} type=${res.header("Content-Type")} " +
                        "length=${res.header("Content-Length")} range=${res.header("Content-Range")}",
                )
                if (res.code == 416) throw BadContent("an empty file")
                if (!res.isSuccessful) throw HttpStatus(res.code)
                val type = res.header("Content-Type")
                if (refusedType(type)) throw BadContent(type)
                if (looksLikeText(res.peekBody(SNIFF_BYTES).bytes(), null)) throw BadContent(type)
                val ranged = res.code == 206
                val length = if (ranged) ContentRange.parse(res.header("Content-Range"))?.total ?: -1L
                else res.header("Content-Length")?.toLongOrNull() ?: -1L
                Probe(
                    length = length, ranges = ranged && length > 0, finalUrl = res.request.url.toString(),
                    contentType = type, etag = res.header("ETag"), lastModified = res.header("Last-Modified"),
                )
            }
        }

        /** [n] equal byte ranges covering [length] bytes (one open-ended range when the size is unknown). */
        fun split(length: Long, n: Int): List<LongArray> {
            if (length <= 0) return listOf(longArrayOf(0, -1))
            val size = length / n
            return (0 until n).map { i ->
                val start = i * size
                val end = if (i == n - 1) length - 1 else start + size - 1
                longArrayOf(start, end)
            }
        }

        /** Bytes already fetched, by the segments still to do (an open one: everything before it). */
        fun doneIn(segments: List<LongArray>, total: Long): Long =
            if (total > 0) total - segments.sumOf { if (it[1] < 0) total - it[0] else (it[1] - it[0] + 1).coerceAtLeast(0) }
            else segments.firstOrNull { it[1] < 0 }?.get(0) ?: 0L

        internal fun pending(seg: LongArray) = seg[1] < 0 || seg[0] <= seg[1]

        /** Every request: the item's headers, the app's own User-Agent unless they set one, no compression, a range. */
        internal fun request(url: String, headers: Map<String, String>, range: String): Request = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) header("User-Agent", PlaylistRepository.DEFAULT_USER_AGENT)
            header("Accept-Encoding", "identity")
            header("Range", range)
        }.build()

        /** A type that is never the video: a page, JSON, XML, a playlist (text/plain is judged by its bytes). */
        internal fun refusedType(type: String?): Boolean {
            val t = type?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
            return (t.startsWith("text/") && t != "text/plain") || "json" in t || "xml" in t || t.endsWith("mpegurl")
        }

        /** The first bytes of a page ('<'), JSON ('{') or a playlist (#EXTM3U); text/plain that is all text. */
        internal fun looksLikeText(head: ByteArray, type: String?): Boolean {
            var i = 0
            if (head.size >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) i = 3
            while (i < head.size && head[i].toInt().toChar() in " \t\r\n") i++
            if (i >= head.size) return false
            val c = head[i].toInt().toChar()
            if (c == '<' || c == '{') return true
            if (String(head, i, head.size - i, Charsets.ISO_8859_1).startsWith("#EXTM3U")) return true
            val plain = type?.substringBefore(';')?.trim()?.lowercase() == "text/plain"
            return plain && head.size - i >= 8 && (i until head.size).all { head[it].toInt().let { b -> b in 0x20..0x7E || b in 0x09..0x0D } }
        }

        /** Which error a failed run reports first: the file / source ones before a status or a drop. */
        private fun rank(e: Throwable): Int = when (e) {
            is SourceChanged -> 0
            is BadContent -> 1
            is PartLost -> 2
            is RestartFromZero -> 3
            is HttpStatus -> 5
            is IOException -> 6
            else -> 4 // the caller's own check ([onMeta])
        }

        private fun stopsAll(e: Throwable): Boolean = e !is HttpStatus && (e !is IOException || e is SourceChanged ||
            e is BadContent || e is RestartFromZero || e is PartLost)
    }
}

/** The downloads' log tag, safe on the plain JVM (unit tests have no android.util.Log). */
internal object DlLog {
    const val TAG = "Lumora-Download"
    fun i(msg: String) { try { android.util.Log.i(TAG, msg) } catch (_: Throwable) { } }
    fun w(msg: String, t: Throwable? = null) { try { android.util.Log.w(TAG, msg, t) } catch (_: Throwable) { } }
}
