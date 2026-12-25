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

    /** The viewer left the app: nothing more is taken in, whatever is kept (the stream waits), until it is played again. */
    @Volatile var frozen = false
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
            // (An empty queue takes anything: a piece larger than its room would wait for ever.)
            if (!frozen && onDisk == 0L && (inMemory == 0L || inMemory + n <= memoryBytes)) {
                parts.addLast(Memory(bytes.copyOf(n), n))
                inMemory += n
                lock.notifyAll()
                return true
            }
            if (!frozen && (holding || onDisk > 0L) && onDisk + n <= mostBytes()) {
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
 * played from a [LiveQueue], so it can go on coming while the viewer has paused. One that comes as an HLS playlist has its own way
 * ([HlsHold]). DASH and anything with a length are left alone. One per player; [hold] and [release] from the main thread.
 */
@OptIn(UnstableApi::class)
class LiveHold(
    private val root: File,
    /** It may take one part in this many of what is free. */
    private val share: Int = 4,
    /** Not on mobile data. */
    private val unmetered: () -> Boolean = { true },
) {
    @Volatile private var queue: LiveQueue? = null
    private var heldAt = 0L
    private val hls = HlsHold(root, unmetered) { room() }
    @Volatile private var hlsHeld = false

    /** Which channel's streams these are; one that is still closing says nothing about the next. */
    @Volatile private var turn = 0

    /** This channel comes as a playlist: its pieces are never the endless stream, whatever they say of their length. */
    @Volatile private var listed = false

    /** This stream can be held: it is one endless piece, or a plain live playlist. */
    val possible: Boolean get() = queue != null || hls.ready

    /** Paused, and still coming in. */
    val held: Boolean get() = queue?.holding == true || hlsHeld

    /** How long it has been held since the last time it was live. */
    @Volatile var behindMs = 0L
        private set

    fun hold() {
        if (held) return
        val q = queue
        if (q != null) q.holding = true
        else if (hls.ready) { hlsHeld = true; hls.keep() }
        else return
        heldAt = SystemClock.elapsedRealtime()
    }

    /** Playing on from where it was paused, that much behind. */
    fun release() {
        queue?.frozen = false
        if (!held) return
        behindMs += SystemClock.elapsedRealtime() - heldAt
        // It stays: what comes in while the rest is played has to wait its turn as well.
        queue?.holding = false
        if (hlsHeld) { hlsHeld = false; hls.playedOn(behindMs / 1000.0) }
    }

    /** The viewer left the app: nothing goes on coming in with nobody there. Back again a channel starts live. */
    fun leave() {
        queue?.let { it.holding = false; it.frozen = true }
        toLive()
    }

    /** The viewer goes to live: nothing kept is needed any more. (A stream is opened anew by the player's seek.) */
    fun toLive() {
        hlsHeld = false
        hls.forget()
        behindMs = 0
    }

    /** One channel's streams, made anew for every channel. */
    fun factory(upstream: DataSource.Factory): DataSource.Factory {
        val mine = ++turn
        listed = false
        // The channel before was paused: it is over, and its time behind isn't this one's.
        queue?.holding = false
        queue = null
        hlsHeld = false
        hls.newChannel()
        behindMs = 0
        return DataSource.Factory { Source(upstream.createDataSource(), upstream, mine) }
    }

    /** Left over from a time the app was ended by the system. */
    fun clean() {
        val old = root.listFiles().orEmpty()
        if (queue == null && old.isNotEmpty()) Thread({ old.forEach { it.deleteRecursively() } }, "live-hold-clean").apply { isDaemon = true }.start()
    }

    private fun room(): Long = minOf(MOST_BYTES, (root.parentFile?.usableSpace ?: 0L) / share)

    private inner class Source(private val from: DataSource, private val upstream: DataSource.Factory, private val turnOf: Int) : DataSource {
        /** A list of ours, or a piece kept: read from here instead. */
        private var kept: java.io.InputStream? = null
        private var keptUri: Uri? = null

        private var mine: LiveQueue? = null
        private var thread: Thread? = null

        override fun addTransferListener(listener: TransferListener) = from.addTransferListener(listener)

        override fun open(spec: DataSpec): Long {
            if (turnOf != turn) return from.open(spec)
            hls.piece(spec.uri.toString())?.let { file ->
                val stream = file.inputStream()
                stream.skip(spec.position)
                kept = stream
                keptUri = spec.uri
                val left = file.length() - spec.position
                com.fahadali.lumora.data.PerfLog.log("live hold: ${spec.uri.lastPathSegment} from what was kept")
                return if (spec.length == C.LENGTH_UNSET.toLong()) left else minOf(left, spec.length)
            }
            val length = from.open(spec)
            if (turnOf != turn) return length
            if (isPlaylist(from.uri, from.responseHeaders)) listed = true
            if (spec.position == 0L && isHls(from.uri, from.responseHeaders)) {
                val at = from.uri ?: spec.uri
                val given = try { hls.list(String(HlsHold.readAll(from)), spec.uri.toString(), at.toString(), upstream).toByteArray() } finally { from.close() }
                kept = given.inputStream()
                keptUri = at
                return given.size.toLong()
            }
            if (length != C.LENGTH_UNSET.toLong() || spec.position != 0L || listed) return length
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

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            kept?.read(buffer, offset, length)?.let { if (it < 0) C.RESULT_END_OF_INPUT else it } ?: mine?.take(buffer, offset, length) ?: from.read(buffer, offset, length)

        override fun getUri(): Uri? = keptUri ?: from.uri

        override fun getResponseHeaders(): Map<String, List<String>> = from.responseHeaders

        override fun close() {
            kept?.let {
                kept = null
                keptUri = null
                it.close()
                return
            }
            val q = mine
            if (q == null) return from.close()
            mine = null
            if (queue === q) queue = null
            q.close()
            // Its thread closes the connection: it may be waiting in it right now. Waited for a moment, so the old one is closed
            // before the player opens the next: many IPTV accounts allow only one. (The player's loading thread, never the main one.)
            val reader = thread
            thread = null
            reader?.interrupt()
            var told = Thread.interrupted()
            try { reader?.join(CLOSE_MS) } catch (_: InterruptedException) { told = true }
            if (told) Thread.currentThread().interrupt()
        }
    }

    internal companion object {
        /** Half an hour of a good channel (8 Mbit/s); never more than its share of what is free. */
        const val MOST_BYTES = 1_900L shl 20
        private const val CLOSE_MS = 600L

        fun isHls(uri: Uri?, headers: Map<String, List<String>>): Boolean =
            uri?.lastPathSegment.orEmpty().lowercase().endsWith(".m3u8") || "mpegurl" in headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull().orEmpty().lowercase()

        fun isPlaylist(uri: Uri?, headers: Map<String, List<String>>): Boolean {
            val path = uri?.lastPathSegment.orEmpty().lowercase()
            val type = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull().orEmpty().lowercase()
            return path.endsWith(".m3u8") || path.endsWith(".mpd") || "mpegurl" in type || "dash" in type || "xml" in type || "text/" in type
        }
    }
}
