package com.fahadali.lumora.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Pausing a channel that comes as an HLS playlist ([LiveHold]). The player goes on asking for the list while it is paused; from
 * then on it is given one that forgets nothing ([HlsWindow]), and the pieces are fetched as they are named, before the provider
 * throws them away. Played on, only as much is kept as the viewer is behind. One list at a time in the same quality.
 */
@OptIn(UnstableApi::class)
internal class HlsHold(private val root: File, private val most: () -> Long) {
    private val windows = HashMap<String, HlsWindow>()
    private val files = ConcurrentHashMap<String, File>()
    private val wanted = HashSet<String>()
    private var worker: ExecutorService? = null
    private var several = false
    private var life = 0
    private var made = 0

    /** A plain live list came through, in one quality. */
    @Volatile var ready = false
        private set

    /** The viewer has paused, or is still behind: keep. */
    @Volatile private var keeping = false

    /** How much before the end of the list is still to be played, in seconds; null: all of it (paused). */
    @Volatile private var behindSeconds: Double? = null

    fun keep() = synchronized(this) {
        keeping = true
        behindSeconds = null
        windows.values.forEach { it.keeping = true }
    }

    /** Played on, [seconds] behind live. */
    fun playedOn(seconds: Double) = synchronized(this) { behindSeconds = seconds }

    /** Live again, or another channel. */
    fun forget() = synchronized(this) {
        life++
        keeping = false
        behindSeconds = null
        windows.values.forEach { it.forget() }
        windows.clear()
        wanted.clear()
        worker?.shutdownNow()
        worker = null
        files.clear()
        root.deleteRecursively()
    }

    fun newChannel() {
        forget()
        ready = false
        several = false
    }

    /** The list to give the player for the provider's [text]; [asked]: its address as asked for, [at]: where it was in the end. */
    fun list(text: String, asked: String, at: String, upstream: DataSource.Factory): String = synchronized(this) {
        if (HlsWindow.isMaster(text)) {
            several = HlsWindow.qualities(text) > 1
            return text
        }
        if (several || !HlsWindow.plainLive(text)) return text
        val w = windows.getOrPut(asked) { HlsWindow().also { it.keeping = keeping } }
        val given = w.merge(text, at)
        // Pieces cut out of one large file are asked for by their place in it: not kept.
        ready = w.all.none { it.range != null }
        if (!keeping || !ready) return given
        w.all.forEach { fetch(it.uri, upstream) }
        val stay = behindSeconds?.let { it + HlsWindow.read(text, at).sumOf { p -> p.seconds } + SPARE_S } ?: MOST_S
        w.trim(stay).forEach { gone -> wanted.remove(gone.uri); files.remove(gone.uri)?.delete() }
        // No more room: what is kept can't be kept up. The player finds itself out of the list and goes live, as it always did.
        if (files.values.sumOf { it.length() } > most()) { forget(); return text }
        given
    }

    /** [uri]'s piece when it is here. */
    fun piece(uri: String): File? = files[uri]?.takeIf { it.isFile }

    private fun fetch(uri: String, upstream: DataSource.Factory) {
        if (!wanted.add(uri)) return
        val mine = life
        val to = File(root, "piece-${made++}")
        (worker ?: Executors.newSingleThreadExecutor { r -> Thread(r, "live-hold-hls").apply { isDaemon = true } }.also { worker = it }).execute {
            val source = upstream.createDataSource()
            val ok = try {
                root.mkdirs()
                source.open(DataSpec(android.net.Uri.parse(uri)))
                to.outputStream().use { out ->
                    val b = ByteArray(64 shl 10)
                    while (true) { val n = source.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) break; out.write(b, 0, n) }
                }
                true
            } catch (_: Exception) {
                false
            } finally {
                runCatching { source.close() }
            }
            synchronized(this) {
                if (ok && mine == life && uri in wanted) files[uri] = to
                else { to.delete(); if (mine == life) wanted.remove(uri) }
            }
        }
    }

    companion object {
        /** Half an hour, as a stream's. */
        private const val MOST_S = 1_800.0
        /** Kept beyond what is needed: the player loads ahead and steps back a little. */
        private const val SPARE_S = 60.0

        fun readAll(source: DataSource): ByteArray {
            val out = ByteArrayOutputStream()
            val b = ByteArray(16 shl 10)
            while (true) { val n = source.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) return out.toByteArray(); out.write(b, 0, n) }
        }
    }
}
