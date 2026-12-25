package com.fahadali.lumora.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * What came in and hasn't been played yet, in order: a small part in memory and, only while [holding], the rest on disk. Played
 * is gone: nothing is kept to go back to. Without [holding] it is no more than a buffer: full, the stream waits, as it always did.
 */
@OptIn(UnstableApi::class)
internal class LiveQueue(
    private val dir: File,
    private val memoryBytes: Int = 4 shl 20,
    private val chunkBytes: Int = 8 shl 20,
    private val mostBytes: () -> Long,
) {
    private sealed interface Part { var at: Int; val size: Int }
    private class Memory(val bytes: ByteArray, override val size: Int) : Part { override var at = 0 }
    private class Disk(val file: File) : Part {
        override var at = 0
        override var size = 0
        val io = RandomAccessFile(file, "rw")
    }

    private val lock = Object()
    private val parts = ArrayDeque<Part>()
    private var inMemory = 0L
    private var onDisk = 0L
    private var failure: IOException? = null
    private var ended = false
    private var closed = false
    private var made = 0

    /** The viewer paused: keep what comes in. Off again it plays out what it has; new parts go to memory once the disk is empty. */
    @Volatile var holding = false
        set(value) {
            field = value
            synchronized(lock) { lock.notifyAll() }
        }

    /** Not played yet. */
    val waiting: Long get() = synchronized(lock) { inMemory + onDisk }

    /** Adds [n] bytes; waits while there is no room. False: closed. */
    fun put(bytes: ByteArray, n: Int): Boolean = synchronized(lock) {
        while (!closed) {
            // In order: behind parts on disk everything goes to disk too.
            if (onDisk == 0L && inMemory + n <= memoryBytes) {
                parts.addLast(Memory(bytes.copyOf(n), n))
                inMemory += n
                lock.notifyAll()
                return true
            }
            if ((holding || onDisk > 0L) && onDisk + n <= mostBytes()) {
                toDisk(bytes, n)
                lock.notifyAll()
                return true
            }
            pause()
        }
        false
    }

    private fun toDisk(bytes: ByteArray, n: Int) {
        var last = parts.lastOrNull() as? Disk
        if (last == null || last.size + n > chunkBytes) {
            dir.mkdirs()
            last = Disk(File(dir, "part-${made++}"))
            parts.addLast(last)
        }
        last.io.seek(last.size.toLong())
        last.io.write(bytes, 0, n)
        last.size += n
        onDisk += n
    }

    /** Up to [n] bytes into [into]; waits for some. [C.RESULT_END_OF_INPUT] at the stream's end; its failure once all before it is read. */
    fun take(into: ByteArray, offset: Int, n: Int): Int = synchronized(lock) {
        if (n == 0) return 0
        while (true) {
            if (closed) return C.RESULT_END_OF_INPUT
            val p = parts.firstOrNull()
            // A finished disk part goes; the last one is still written to while there is nothing after it.
            if (p != null && p.at == p.size && (parts.size > 1 || onDisk == 0L)) {
                parts.removeFirst()
                (p as? Disk)?.drop()
                continue
            }
            if (p != null && p.at < p.size) {
                val got = minOf(n, p.size - p.at)
                when (p) {
                    is Memory -> { p.bytes.copyInto(into, offset, p.at, p.at + got); inMemory -= got }
                    is Disk -> { p.io.seek(p.at.toLong()); p.io.readFully(into, offset, got); onDisk -= got }
                }
                p.at += got
                lock.notifyAll()
                return got
            }
            failure?.let { throw it }
            if (ended) return C.RESULT_END_OF_INPUT
            pause()
        }
        @Suppress("UNREACHABLE_CODE") 0
    }

    /** Inside [lock]. A thread told to stop while it waits says so the way a stream does: the player's loader expects that. */
    private fun pause() {
        try {
            lock.wait(1_000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
    }

    fun end(error: IOException?) = synchronized(lock) {
        failure = error
        ended = true
        lock.notifyAll()
    }

    fun close() = synchronized(lock) {
        closed = true
        parts.forEach { (it as? Disk)?.drop() }
        parts.clear()
        inMemory = 0
        onDisk = 0
        lock.notifyAll()
    }

    private fun Disk.drop() {
        runCatching { io.close() }
        file.delete()
    }
}

/**
 * Pausing live TV: a channel that comes as one endless stream (an IPTV provider's .ts) is taken in by a thread of its own and
 * played from a [LiveQueue], so it can go on coming while the viewer has paused. Playlists (HLS, DASH) and anything with a
 * length are left alone. One per player; [hold] and [release] from the main thread.
 */
@OptIn(UnstableApi::class)
class LiveHold(
    private val root: File,
    /** It may take one part in this many of what is free. */
    private val share: Int = 4,
) {
    @Volatile private var queue: LiveQueue? = null
    private var heldAt = 0L

    /** This stream can be held: it is one endless piece. */
    val possible: Boolean get() = queue != null

    /** Paused, and still coming in. */
    val held: Boolean get() = queue?.holding == true

    /** How long it has been held since the last time it was live. */
    @Volatile var behindMs = 0L
        private set

    fun hold() {
        val q = queue ?: return
        if (q.holding) return
        q.holding = true
        heldAt = SystemClock.elapsedRealtime()
    }

    /** Playing on from where it was paused, that much behind. */
    fun release() {
        val q = queue ?: return
        if (!q.holding) return
        behindMs += SystemClock.elapsedRealtime() - heldAt
        // It stays: what comes in while the rest is played has to wait its turn as well.
        q.holding = false
    }

    fun factory(upstream: DataSource.Factory): DataSource.Factory = DataSource.Factory { Source(upstream.createDataSource()) }

    /** Left over from a time the app was ended by the system. */
    fun clean() {
        if (queue == null) root.deleteRecursively()
    }

    private fun room(): Long = minOf(MOST_BYTES, (root.parentFile?.usableSpace ?: 0L) / share)

    private inner class Source(private val from: DataSource) : DataSource {
        private var mine: LiveQueue? = null
        private var thread: Thread? = null

        override fun addTransferListener(listener: TransferListener) = from.addTransferListener(listener)

        override fun open(spec: DataSpec): Long {
            val length = from.open(spec)
            if (length != C.LENGTH_UNSET.toLong() || spec.position != 0L || isPlaylist(from.uri, from.responseHeaders)) return length
            val dir = File(root, System.nanoTime().toString())
            val q = LiveQueue(dir) { room() }
            mine = q
            queue = q
            behindMs = 0
            thread = Thread({
                val buffer = ByteArray(64 shl 10)
                try {
                    while (true) {
                        val n = from.read(buffer, 0, buffer.size)
                        if (n == C.RESULT_END_OF_INPUT) { q.end(null); break }
                        if (n > 0 && !q.put(buffer, n)) break
                    }
                } catch (e: IOException) {
                    q.end(e)
                } catch (e: RuntimeException) {
                    q.end(IOException(e))
                } finally {
                    runCatching { from.close() }
                    dir.delete()
                }
            }, "live-hold").apply { isDaemon = true; start() }
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = mine?.take(buffer, offset, length) ?: from.read(buffer, offset, length)

        override fun getUri(): Uri? = from.uri

        override fun getResponseHeaders(): Map<String, List<String>> = from.responseHeaders

        override fun close() {
            val q = mine
            if (q == null) return from.close()
            mine = null
            if (queue === q) queue = null
            q.close()
            // Its thread closes the connection: it may be waiting in it right now.
            thread?.interrupt()
            thread = null
        }
    }

    internal companion object {
        /** Half an hour of a good channel (8 Mbit/s); never more than its share of what is free. */
        const val MOST_BYTES = 1_900L shl 20

        fun isPlaylist(uri: Uri?, headers: Map<String, List<String>>): Boolean {
            val path = uri?.lastPathSegment.orEmpty().lowercase()
            val type = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull().orEmpty().lowercase()
            return path.endsWith(".m3u8") || path.endsWith(".mpd") || "mpegurl" in type || "dash" in type || "xml" in type || "text/" in type
        }
    }
}
