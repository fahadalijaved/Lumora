package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.stremio.Stremio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * One direct download (a debrid / https link, an Xtream film or episode) from its first byte to
 * a file that is really the title (W6-DLFIX). Pure of Android: [Downloads] hands it its rows
 * through [Host], so the JVM tests drive it against MockWebServer.
 *
 * - Retries: the attempt counter starts again whenever the download got further than ever before;
 *   a 403 / 429 / 503 / 509 from a segment after a good probe drops it to one connection; an
 *   Xtream account that answers 403 / 509 is busy, not expired.
 * - Integrity: a target with no .part (or no segments left) is downloaded; a missing or short
 *   .part is never resumed (its bytes would be zeros); a changed source ([HttpDownloader.SourceChanged])
 *   truncates the .part and probes again, once for a Stremio link (then it is the addon's clip).
 * - The gate ([DownloadGate]) on every finished file: never DONE unless it is the whole title.
 * - Redirects: an attempt that went to the saved redirect target ([DownloadItem.finalUrl]) and
 *   failed there in any way (an expired load-balancer node or token answers 404, a 5xx, a page,
 *   another file, or nothing) goes back to the link itself before anything counts or the .part is
 *   touched ([backToLink]). An Xtream run always starts from the panel's own link.
 */
internal class DirectFetch(
    private val http: OkHttpClient,
    private val dir: () -> File,
    private val host: Host,
    private val minSplitBytes: Long = MIN_SPLIT_BYTES,
    private val parallel: Int = Downloads.PARALLEL,
    private val maxAttempts: Int = MAX_ATTEMPTS,
) {
    /** The rows and the device, as [Downloads] has them. */
    interface Host {
        fun get(id: String): DownloadItem?
        fun update(id: String, change: (DownloadItem) -> DownloadItem)
        /** Writes the list now (after downloaded = true: a kill right after must not fetch it again). */
        fun saveNow()
        fun speed(id: String, bytesPerSecond: Long)
        /** The file's length by MediaMetadataRetriever (null: unreadable). */
        suspend fun durationOf(file: File): Long?
        /** How long the title ran last time in its own profile (the player's resume row). */
        suspend fun lastRunOf(item: DownloadItem): Long?
        /** Waits before the next attempt (tests make it instant). */
        suspend fun pause(ms: Long)
    }

    sealed interface Outcome {
        /** The whole title is at [file] ([bytes] on disk). */
        data class Done(val file: File, val bytes: Long) : Outcome
        data class Failed(val kind: DownloadItem.ErrorKind?, val message: String?) : Outcome
        /** Paused, deleted or held meanwhile: nothing to write. */
        data object Stopped : Outcome
    }

    /** The probe (or the first answer) says this can't be the title: the file is never fetched. */
    class NotTheTitle(why: String) : Exception(why)

    /** Where one attempt's GETs went: the saved redirect target, or null (the link itself). */
    private class Attempt {
        @Volatile var target: String? = null
    }

    suspend fun run(id: String): Outcome {
        var attempt = 0
        var best = host.get(id)?.done ?: 0L
        var sourceChanges = 0
        var truncations = 0
        // The bytes done when the link itself was last asked again: again only after progress.
        var wentBackAt = -1L
        val tried = Attempt()
        // Xtream: every run asks the panel's own link, as HEAD did (its redirect target carries a
        // token or a load-balancer node that expires). A Stremio link keeps its target for the
        // segments (Downloads.freshLink drops one picked long ago or on another network).
        host.get(id)?.let { first -> if (first.finalUrl != null && !isStremio(first)) host.update(id) { it.copy(finalUrl = null) } }
        while (true) {
            val item = host.get(id) ?: return Outcome.Stopped
            if (item.state != DownloadItem.State.RUNNING) return Outcome.Stopped
            if (item.url.isNullOrBlank()) return Outcome.Failed(null, "No link to download")
            val stremio = isStremio(item)
            val notTheTitle = if (stremio) DownloadItem.ErrorKind.ERROR_CLIP else DownloadItem.ErrorKind.BAD_FILE
            try {
                val file = fetch(id, tried)
                val now = host.get(id) ?: return Outcome.Stopped
                val bytes = file.length()
                val verdict = DownloadGate.judge(
                    bytesOnDisk = bytes, total = now.total, expectedBytes = now.expectedBytes,
                    durationMs = host.durationOf(file), lastRunMs = host.lastRunOf(now), stremio = stremio,
                )
                DlLog.i("download $id: $bytes bytes, gate $verdict")
                when (verdict) {
                    DownloadGate.Verdict.OK -> return Outcome.Done(file, bytes)
                    DownloadGate.Verdict.TRUNCATED -> {
                        if (++truncations >= MAX_TRUNCATIONS) {
                            discard(id)
                            return Outcome.Failed(DownloadItem.ErrorKind.NETWORK, "The file kept arriving incomplete")
                        }
                        reset(id, deleteTarget = true)
                    }
                    else -> {
                        discard(id)
                        return Outcome.Failed(notTheTitle, null)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The saved redirect target answered wrong: the link itself first, nothing counted.
                val mark = backToLink(id, e, tried, wentBackAt)
                if (mark != null) {
                    wentBackAt = mark
                    continue
                }
                when (e) {
                    is NotTheTitle -> {
                        DlLog.w("download $id: not the title (${e.message})")
                        discard(id)
                        return Outcome.Failed(notTheTitle, null)
                    }
                    is HttpDownloader.BadContent -> {
                        DlLog.w("download $id: ${e.message}")
                        discard(id)
                        return Outcome.Failed(notTheTitle, null)
                    }
                    is HttpDownloader.SourceChanged -> {
                        sourceChanges++
                        DlLog.w("download $id: ${e.message} (change $sourceChanges)")
                        // A Stremio link re-resolved once and still another file: the addon's answer, not the title.
                        if ((stremio && sourceChanges > 1) || sourceChanges > MAX_SOURCE_CHANGES) {
                            discard(id)
                            return Outcome.Failed(notTheTitle, null)
                        }
                        reset(id, deleteTarget = true)
                    }
                    else -> {
                        val got = host.get(id)?.done ?: 0L
                        if (got > best) {
                            best = got
                            attempt = 0
                        }
                        val cur = host.get(id) ?: return Outcome.Stopped
                        val single = cur.connections == 1 || !stremio
                        // What the error asks for before it counts as a failed attempt.
                        when (e) {
                            is HttpDownloader.PartLost -> {
                                DlLog.w("download $id: ${e.message}")
                                reset(id, deleteTarget = false)
                            }
                            is HttpDownloader.RestartFromZero -> {
                                DlLog.w("download $id: ${e.message}")
                                restartFromZero(id)
                            }
                            is HttpDownloader.HttpStatus -> {
                                // A good probe, then a segment refused: too many connections. One, and again.
                                if (e.code in DROP_CODES && !single && cur.total > 0) {
                                    DlLog.w("download $id: HTTP ${e.code} from a segment; one connection from now")
                                    host.update(id) { it.copy(connections = 1) }
                                    continue
                                }
                            }
                        }
                        attempt++
                        DlLog.w("download $id failed (attempt $attempt): ${e.message}")
                        val kind = kindOf(e)
                        val busy = e is HttpDownloader.HttpStatus && ((!stremio && e.code in BUSY_CODES) || e.code in RETRY_CODES)
                        val restart = e is HttpDownloader.PartLost || e is HttpDownloader.RestartFromZero
                        // An expired link or a full phone won't get better by trying the same thing again.
                        val hopeless = !busy && (kind == DownloadItem.ErrorKind.LINK_EXPIRED || kind == DownloadItem.ErrorKind.STORAGE_FULL)
                        if (attempt >= maxAttempts || hopeless) return Outcome.Failed(kind, e.message ?: e.javaClass.simpleName)
                        if (!restart) host.pause(backoff(attempt))
                    }
                }
            }
        }
    }

    /**
     * The attempt's GETs went to the saved redirect target ([Attempt.target]) and failed there:
     * an expired load-balancer node or token answers 404 (it became a hopeless "link expired"), a
     * 5xx (retried 8 times against the dead target), a 200 page or another file (the whole .part
     * discarded or truncated), or doesn't answer. Back to the link itself (a fresh redirect, and
     * for a Stremio link a fresh probe) before the failure counts or the .part is touched; once
     * per stretch of progress ([wentBackAt]: the bytes done the last time). The new mark, or null
     * (not the target's answer: count it as before).
     */
    private fun backToLink(id: String, e: Exception, tried: Attempt, wentBackAt: Long): Long? {
        if (e is HttpDownloader.PartLost || e is HttpDownloader.RestartFromZero) return null
        val target = tried.target ?: return null
        val cur = host.get(id) ?: return null
        if (cur.state != DownloadItem.State.RUNNING || cur.done <= wentBackAt) return null
        DlLog.w("download $id: ${e.message} from the redirect target (${target.substringBefore('?')}); asking the link itself again")
        host.update(id) { it.copy(finalUrl = null) }
        return cur.done
    }

    /** One attempt: the finished target, or an exception. [tried]: where its GETs went. */
    private suspend fun fetch(id: String, tried: Attempt): File = withContext(Dispatchers.IO) {
        tried.target = null
        var item = host.get(id) ?: throw CancellationException("gone")
        val url = item.url!!
        val target = item.path?.let(::File) ?: reserveName(dir(), item.title, url).also { f ->
            host.update(id) { it.copy(path = f.path) }
            host.saveNow()
        }
        val part = File(target.path + ".part")
        // Already complete (a later step failed, not the download): never fetch it again.
        if (target.exists() && !part.exists()) {
            markDownloaded(id)
            return@withContext target
        }
        if (item.segments?.isEmpty() == true) {
            if (part.exists()) {
                moveIn(part, target)
                markDownloaded(id)
                return@withContext target
            }
            reset(id, deleteTarget = false)
        }
        // Resume integrity: a missing or short .part is never resumed (the bytes counted done would be zeros).
        item = host.get(id) ?: throw CancellationException("gone")
        val resumeFrom = item.segments?.takeIf { it.isNotEmpty() }?.let { HttpDownloader.doneIn(it, item.total) } ?: 0L
        if (resumeFrom > 0) {
            val intact = part.exists() && (if (item.total > 0) part.length() == item.total else part.length() >= resumeFrom)
            if (!intact) {
                DlLog.w("download $id: the .part is ${if (part.exists()) "${part.length()} bytes" else "gone"}; from the start")
                reset(id, deleteTarget = false)
            }
        }
        item = host.get(id) ?: throw CancellationException("gone")
        val stremio = isStremio(item)
        // Xtream (one account, often one connection) and one-connection links: the first GET's own
        // headers give the size; a separate probe would be one more connection.
        val single = item.connections == 1 || !stremio
        var segs = item.segments
        var total = item.total
        if (!single && (segs == null || item.finalUrl == null)) {
            val p = HttpDownloader.probe(http, url, item.headers.orEmpty())
            // A 5 MB answer for a 2 GB source fails here, before anything is fetched.
            if (DownloadGate.tooSmallFor(p.length, item.expectedBytes)) throw NotTheTitle("${p.length} bytes for a ${item.expectedBytes}-byte source")
            if (segs != null) {
                // Resuming after the link was asked again: the same file, or start over.
                val same = p.length == total &&
                    (item.etag == null || p.etag == null || item.etag == p.etag) &&
                    (item.lastModified == null || p.lastModified == null || item.lastModified == p.lastModified)
                if (!same) throw HttpDownloader.SourceChanged("${p.length} bytes / ${p.etag}, was $total / ${item.etag}")
                host.update(id) { it.copy(finalUrl = p.finalUrl, contentType = p.contentType, etag = p.etag ?: it.etag, lastModified = p.lastModified ?: it.lastModified) }
            } else {
                total = p.length
                val most = (item.connections ?: parallel).coerceIn(1, parallel)
                val newSegs = HttpDownloader.split(total, if (p.ranges && total > minSplitBytes) most else 1)
                segs = newSegs
                truncate(part)
                host.update(id) {
                    it.copy(
                        total = total, segments = newSegs, done = 0, finalUrl = p.finalUrl, contentType = p.contentType,
                        etag = p.etag, lastModified = p.lastModified,
                    )
                }
            }
        } else if (segs == null) {
            val open = HttpDownloader.split(-1, 1)
            segs = open
            total = 0
            truncate(part)
            host.update(id) { it.copy(total = 0, segments = open, done = 0, finalUrl = null, contentType = null, etag = null, lastModified = null) }
        }
        item = host.get(id) ?: throw CancellationException("gone")
        val expected = item.expectedBytes
        val conns = if (item.connections == 1) 1 else parallel
        // A failure from here on is the target's answer when the GETs go to a saved redirect target.
        tried.target = item.finalUrl?.takeIf { it != url }
        val dl = HttpDownloader(
            http, item.finalUrl ?: url, item.headers.orEmpty(), part, total, etag = item.etag, parallel = conns,
            onMeta = { meta ->
                if (meta.total > 0 && DownloadGate.tooSmallFor(meta.total, expected)) {
                    throw NotTheTitle("${meta.total} bytes for a $expected-byte source")
                }
                host.update(id) {
                    it.copy(
                        finalUrl = meta.finalUrl, contentType = meta.contentType ?: it.contentType,
                        etag = meta.etag ?: it.etag, lastModified = meta.lastModified ?: it.lastModified,
                        total = if (meta.total > 0) meta.total else it.total,
                    )
                }
            },
            pause = { host.pause(it) },
        )
        dl.run(segs!!) { remaining, done, speed ->
            val t = dl.adoptedTotal
            host.update(id) { it.copy(segments = remaining, done = done, total = if (t > 0) t else it.total) }
            host.speed(id, speed)
        }
        moveIn(part, target)
        markDownloaded(id)
        target
    }

    private fun markDownloaded(id: String) {
        host.update(id) { it.copy(downloaded = true, segments = emptyList()) }
        // At once: a kill before the throttled save would fetch it again into a zero-filled .part.
        host.saveNow()
    }

    private fun moveIn(part: File, target: File) {
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw IOException("Couldn't save the file")
    }

    /** From the start: segments, done and the source's validators go, the .part is truncated (the name stays reserved). */
    private fun reset(id: String, deleteTarget: Boolean) {
        val item = host.get(id) ?: return
        item.path?.takeIf { !it.startsWith("content://") }?.let { p ->
            if (deleteTarget) File(p).delete()
            truncate(File("$p.part"))
        }
        host.update(id) {
            it.copy(
                segments = null, total = 0, done = 0, downloaded = false,
                finalUrl = null, contentType = null, etag = null, lastModified = null,
            )
        }
        host.saveNow()
    }

    /** The server ignores ranges: one segment from byte 0, one connection, the .part truncated. */
    private fun restartFromZero(id: String) {
        val item = host.get(id) ?: return
        item.path?.takeIf { !it.startsWith("content://") }?.let { truncate(File("$it.part")) }
        val t = item.total
        host.update(id) { it.copy(segments = HttpDownloader.split(t, 1), done = 0, connections = 1) }
        host.saveNow()
    }

    /** Not the title: the file goes (nothing of it counts), the row keeps no trace of it. */
    private fun discard(id: String) {
        val item = host.get(id) ?: return
        item.path?.takeIf { !it.startsWith("content://") }?.let { File(it).delete(); File("$it.part").delete() }
        host.update(id) {
            it.copy(
                path = null, total = 0, done = 0, segments = null, downloaded = false,
                finalUrl = null, contentType = null, etag = null, lastModified = null,
            )
        }
        host.saveNow()
    }

    private fun truncate(part: File) {
        part.parentFile?.mkdirs()
        RandomAccessFile(part, "rw").use { it.setLength(0) }
    }

    companion object {
        const val MAX_ATTEMPTS = 8
        const val MIN_SPLIT_BYTES = 16L * 1024 * 1024
        private const val MAX_TRUNCATIONS = 3
        /** An Xtream source that changed more than this many times in a row is sent back. */
        private const val MAX_SOURCE_CHANGES = 2
        /** From a segment after a good probe: too many connections. */
        private val DROP_CODES = setOf(403, 429, 503, 509)
        /** An Xtream account answering these is busy (another connection), not expired. */
        private val BUSY_CODES = setOf(403, 509)
        /** Try again later. */
        private val RETRY_CODES = setOf(429, 503)

        fun backoff(attempt: Int): Long = minOf(30_000L, 2_000L * attempt * attempt)

        fun isStremio(item: DownloadItem): Boolean = Stremio.parseKey(item.key) != null

        private val NAME_LOCK = Any()

        /**
         * A file name in [dir] for [title], reserved at once: its .part is created under a lock, so
         * two downloads of the same title never share one .part.
         */
        fun reserveName(dir: File, title: String, url: String): File = synchronized(NAME_LOCK) {
            dir.mkdirs()
            val ext = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "mkv").take(5).lowercase()
                .takeIf { it.matches(Regex("[a-z0-9]{2,5}")) && it != "m3u8" } ?: "mkv"
            val base = title.replace(Regex("""[\\/:*?"<>|]"""), " ").trim().take(80).ifEmpty { "video" }
            var f = File(dir, "$base.$ext")
            var n = 2
            while (f.exists() || !File(f.path + ".part").createNewFile()) f = File(dir, "$base ($n).$ext").also { n++ }
            f
        }

        /** What went wrong, in kinds the row can put in words (see [DownloadItem.ErrorKind]). */
        fun kindOf(e: Throwable): DownloadItem.ErrorKind? {
            val msg = e.message.orEmpty()
            val http = (e as? HttpDownloader.HttpStatus)?.code ?: Regex("""HTTP (\d{3})""").find(msg)?.groupValues?.get(1)?.toIntOrNull()
            val errno = generateSequence(e) { it.cause }.mapNotNull { errnoOf(it) }.firstOrNull()
            return when {
                http in setOf(401, 403, 404, 410) -> DownloadItem.ErrorKind.LINK_EXPIRED
                errno == ENOSPC || "ENOSPC" in msg || "No space left" in msg -> DownloadItem.ErrorKind.STORAGE_FULL
                "No peers" in msg -> DownloadItem.ErrorKind.NO_PEERS
                e is IOException -> DownloadItem.ErrorKind.NETWORK
                else -> null
            }
        }

        /** Linux's ENOSPC (android.system.OsConstants needs the device; the value is the kernel's). */
        private const val ENOSPC = 28

        private fun errnoOf(t: Throwable): Int? =
            if (t.javaClass.name == "android.system.ErrnoException") runCatching { t.javaClass.getField("errno").getInt(t) }.getOrNull() else null
    }
}
