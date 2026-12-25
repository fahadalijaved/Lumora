package com.fahadali.lumora.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Pausing a channel that comes as an HLS playlist ([LiveHold]). The player goes on asking for the list while it is paused; from
 * then on it is given one that forgets nothing ([HlsWindow]), and the pieces (with their keys) are fetched as they are named,
 * before the provider throws them away. Played on, only as much is kept as the viewer is behind. Everything is fetched once:
 * the player waits for a piece that is on its way instead of asking for it again. One list at a time in the same quality.
 */
@OptIn(UnstableApi::class)
internal class HlsHold(
    private val root: File,
    /** Not on mobile data: a paused channel would eat it unseen. */
    private val unmetered: () -> Boolean,
    private val most: () -> Long,
) {
    private enum class State { QUEUED, RUNNING, DONE, TAKEN }

    private class Job(val uri: String) {
        var state = State.QUEUED
        @Volatile var file: File? = null
        val done = CountDownLatch(1)
    }

    private val windows = HashMap<String, HlsWindow>()
    private val jobs = HashMap<String, Job>()
    private var worker: ExecutorService? = null
    private var dir: File? = null
    private var several = false
    private var made = 0

    /** A plain live list came through, in one quality. */
    @Volatile var ready = false
        private set

    /** The viewer has paused, or is still behind: keep. */
    private var keeping = false

    /** How far behind live it is played, in seconds; null: paused. */
    private var behindSeconds: Double? = null

    fun keep() = synchronized(this) {
        keeping = true
        behindSeconds = null
        windows.values.forEach { it.keeping = true }
    }

    /** Played on, [seconds] behind live. */
    fun playedOn(seconds: Double) = synchronized(this) { behindSeconds = seconds }

    /** Live again, or another channel. */
    fun forget() {
        val old = synchronized(this) {
            keeping = false
            behindSeconds = null
            windows.clear()
            jobs.values.forEach { it.state = State.TAKEN }
            jobs.clear()
            worker?.shutdownNow()
            worker = null
            dir.also { dir = null }
        } ?: return
        // Not on the caller's thread: it may be the main one, and this can be a good many files.
        Thread({ old.deleteRecursively() }, "live-hold-clean").apply { isDaemon = true }.start()
    }

    fun newChannel() {
        forget()
        synchronized(this) {
            ready = false
            several = false
        }
    }

    /** The list to give the player for the provider's [text]; [asked]: its address as asked for, [at]: where it was in the end. */
    fun list(text: String, asked: String, at: String, upstream: DataSource.Factory): String {
        // Asked outside the lock: it goes to a system service.
        val free = unmetered()
        val given = synchronized(this) { given(text, asked, at, upstream, free) }
        if (given != null) return given
        forget()
        return text
    }

    /** Null: what is kept has to be given up. The player finds itself out of the list and goes live, as it always did. */
    private fun given(text: String, asked: String, at: String, upstream: DataSource.Factory, free: Boolean): String? {
        if (HlsWindow.isMaster(text)) {
            several = HlsWindow.qualities(text) > 1
            return text
        }
        if (several || !HlsWindow.plainLive(text)) return text
        // Mobile data came while it was paused. Played on it may go on: each piece is fetched once, as for anybody watching.
        if (keeping && behindSeconds == null && !free) return null
        val w = windows.getOrPut(asked) { HlsWindow().also { it.keeping = keeping } }
        val given = w.merge(text, at)
        // Pieces cut out of one large file are asked for by their place in it: not kept.
        ready = w.all.none { it.range != null }
        if (!keeping || !ready) return given
        val provider = HlsWindow.read(text, at).sumOf { it.seconds }
        w.trim(behindSeconds?.let { it + provider + SPARE_S } ?: MOST_S)
        // From about where it was paused: a channel with a long list of its own names hours that nobody asked for.
        val from = w.from ?: w.tail(TAIL_S).also { w.from = it }
        w.all.filter { it.sequence >= from }.forEach { p ->
            listOfNotNull(p.key, p.map).mapNotNull(HlsWindow::address).forEach { fetch(it, upstream) }
            fetch(p.uri, upstream)
        }
        sweep()
        return given.takeIf { jobs.values.sumOf { it.file?.length() ?: 0L } <= most() }
    }

    /** What no list names any more goes, whatever the reason it left. */
    private fun sweep() {
        val named = HashSet<String>()
        windows.values.forEach { w -> w.all.forEach { p -> named += p.uri; listOfNotNull(p.key, p.map).mapNotNullTo(named, HlsWindow::address) } }
        jobs.values.removeAll { job ->
            (job.uri !in named).also { gone ->
                if (gone) {
                    if (job.state == State.QUEUED) job.state = State.TAKEN
                    job.file?.delete()
                }
            }
        }
    }

    /** What was kept for [uri]; waits for it while it is on its way. Null: ask the provider. */
    fun piece(uri: String): File? {
        val job = synchronized(this) {
            val j = jobs[uri] ?: return null
            // Not begun: the player fetches it itself, and nobody else does.
            if (j.state == State.QUEUED) j.state = State.TAKEN
            if (j.state == State.TAKEN) return null
            j
        }
        try {
            job.done.await(WAIT_S, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
        return job.file?.takeIf { it.isFile }
    }

    /** Inside the lock. */
    private fun fetch(uri: String, upstream: DataSource.Factory) {
        if (!uri.startsWith("http") || uri in jobs) return
        val job = Job(uri)
        jobs[uri] = job
        val into = dir ?: File(root, "hls-" + System.nanoTime()).also { dir = it }
        val to = File(into, "piece-${made++}")
        (worker ?: Executors.newSingleThreadExecutor { r -> Thread(r, "live-hold-hls").apply { isDaemon = true } }.also { worker = it })
            .execute { run(job, to, upstream) }
    }

    private fun run(job: Job, to: File, upstream: DataSource.Factory) {
        synchronized(this) {
            if (job.state != State.QUEUED) return
            job.state = State.RUNNING
        }
        val source = upstream.createDataSource()
        val whole = try {
            to.parentFile?.mkdirs()
            source.open(DataSpec(Uri.parse(job.uri)))
            to.outputStream().use { out ->
                val b = ByteArray(64 shl 10)
                while (true) {
                    if (synchronized(this) { jobs[job.uri] !== job }) throw InterruptedIOException()
                    val n = source.read(b, 0, b.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(b, 0, n)
                }
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { source.close() }
        }
        synchronized(this) {
            if (whole && jobs[job.uri] === job) {
                job.file = to
                job.state = State.DONE
            } else {
                to.delete()
                // It failed: asked for again with the next list, while it is still named.
                if (jobs[job.uri] === job) jobs.remove(job.uri)
            }
        }
        job.done.countDown()
    }

    companion object {
        /** Half an hour, as a stream's. */
        private const val MOST_S = 1_800.0
        /** Kept beyond what is needed: the player loads ahead and steps back a little. */
        private const val SPARE_S = 60.0
        /** The place it was paused at is no further than this from the end of the list. */
        private const val TAIL_S = 90.0
        /** For a piece on its way; then the player asks for it itself. */
        private const val WAIT_S = 12L

        fun readAll(source: DataSource): ByteArray {
            val out = ByteArrayOutputStream()
            val b = ByteArray(16 shl 10)
            while (true) { val n = source.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) return out.toByteArray(); out.write(b, 0, n) }
        }
    }
}
