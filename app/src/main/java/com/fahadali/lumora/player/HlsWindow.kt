package com.fahadali.lumora.player

import java.net.URI
import java.util.TreeMap

/**
 * One live HLS playlist, remembered: a channel's list names its last few pieces only, so a viewer who pauses falls out of it.
 * While [keeping], the pieces it stops naming stay in the list the player is given. Text in, text out: no network, no files.
 */
internal class HlsWindow {
    /** One piece as the player must be told of it; its key and init part are said again with each (they were said once, long before). */
    class Piece(val sequence: Long, val seconds: Double, val uri: String, val range: String?, val key: String?, val map: String?, val tags: List<String>, val breaks: Long, val isBreak: Boolean)

    private val pieces = TreeMap<Long, Piece>()

    /** Pieces are kept beyond the channel's own list. */
    var keeping = false

    /** The first piece worth fetching ([HlsHold]); null: not said yet. */
    var from: Long? = null

    /** What the list names now, oldest first. */
    val all: List<Piece> get() = pieces.values.toList()

    /** The list to hand on for the provider's [text] at [url]. Untouched when nothing is kept, or when it isn't a plain live list. */
    fun merge(text: String, url: String): String {
        if (!plainLive(text)) return text
        val fresh = read(text, url)
        if (fresh.isEmpty()) return text
        val first = fresh.first().sequence
        if (pieces.isNotEmpty() && fresh.last().sequence < pieces.lastKey()) {
            // A little older than what is known: one of the provider's servers lags behind the others. Nothing new in it.
            val lags = pieces.lastKey() - fresh.last().sequence <= fresh.size && fresh.last().sequence >= pieces.firstKey()
            if (lags) return if (keeping) write(text) else text
            // Counted anew (the encoder restarted): what is known belongs to another life.
            restart()
        }
        // A hole between what is known and what comes: the player can't cross it by number.
        if (pieces.isNotEmpty() && first > pieces.lastKey() + 1) restart()
        if (!keeping) pieces.headMap(first).clear()
        // A known piece keeps the address it was fetched under: some providers sign every list anew.
        fresh.forEach { if (!keeping || it.sequence !in pieces) pieces[it.sequence] = it }
        return if (keeping) write(text) else text
    }

    /** Lets go of pieces older than [seconds] before the end. The ones dropped. */
    fun trim(seconds: Double): List<Piece> {
        var sum = 0.0
        val keep = pieces.descendingMap().values.takeWhile { p -> (sum < seconds).also { sum += p.seconds } }.lastOrNull()?.sequence ?: return emptyList()
        val old = pieces.headMap(keep)
        return old.values.toList().also { gone ->
            old.clear()
            gone.lastOrNull()?.let { last -> from = from?.coerceAtLeast(last.sequence + 1) }
        }
    }

    /** The first of the pieces that make up the last [seconds]. */
    fun tail(seconds: Double): Long {
        var sum = 0.0
        return pieces.descendingMap().values.takeWhile { p -> (sum < seconds).also { sum += p.seconds } }.lastOrNull()?.sequence ?: 0L
    }

    private fun restart() {
        pieces.clear()
        from = null
    }

    private fun write(text: String): String = buildString {
        // Wherever they stand: a tag we don't know before the target duration hid it, and the player asked without a pause.
        val head = text.lineSequence().map { it.trim() }.filter { l -> HEAD.any { l.startsWith(it) } && !l.startsWith(SEQUENCE) && !l.startsWith(BREAKS) }
        head.forEach { append(it).append('\n') }
        val oldest = pieces.firstEntry()!!.value
        append(SEQUENCE).append(oldest.sequence).append('\n')
        // The count before the first piece: its own break is said with it.
        append(BREAKS).append(oldest.breaks - if (oldest.isBreak) 1 else 0).append('\n')
        var key: String? = null
        var map: String? = null
        for (p in pieces.values) {
            if (p.isBreak) append(BREAK).append('\n')
            if (p.key != key) append(p.key ?: "$KEY:METHOD=NONE").append('\n')
            if (p.map != null && (p.map != map || p.isBreak)) append(p.map).append('\n')
            key = p.key
            map = p.map
            p.tags.forEach { append(it).append('\n') }
            p.range?.let { append(it).append('\n') }
            append(p.uri).append('\n')
        }
    }

    companion object {
        private const val SEQUENCE = "#EXT-X-MEDIA-SEQUENCE:"
        private const val BREAKS = "#EXT-X-DISCONTINUITY-SEQUENCE:"
        private const val BREAK = "#EXT-X-DISCONTINUITY"
        private const val KEY = "#EXT-X-KEY"
        private const val MAP = "#EXT-X-MAP"
        private const val RANGE = "#EXT-X-BYTERANGE:"
        private const val INF = "#EXTINF:"
        private val HEAD = listOf("#EXTM3U", "#EXT-X-VERSION", "#EXT-X-TARGETDURATION", SEQUENCE, BREAKS, "#EXT-X-INDEPENDENT-SEGMENTS", "#EXT-X-ALLOW-CACHE", "#EXT-X-START")

        /** About the provider's own list, not about a piece. */
        private val LEFT_OUT = listOf("#EXT-X-SERVER-CONTROL", "#EXT-X-RENDITION-REPORT", "##")

        /** The address in a key's or an init part's tag. */
        fun address(tag: String): String? = Regex("URI=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)

        fun isMaster(text: String) = "#EXT-X-STREAM-INF" in text

        /** Several qualities: only the one playing is kept up, and a change of quality while behind would fall out of the list. */
        fun qualities(text: String) = Regex("#EXT-X-STREAM-INF").findAll(text).count()

        /** A list that grows at its end and forgets at its start, without low-latency parts (those are asked for in a way of their own). */
        fun plainLive(text: String): Boolean = text.trimStart().startsWith("#EXTM3U") && !isMaster(text) && "#EXT-X-ENDLIST" !in text &&
            "#EXT-X-PART" !in text && "#EXT-X-SKIP" !in text && "#EXT-X-PRELOAD-HINT" !in text && "#EXT-X-PLAYLIST-TYPE" !in text

        /** The pieces [text] names, with full addresses. */
        fun read(text: String, url: String): List<Piece> {
            val base = runCatching { URI(url) }.getOrNull()
            fun full(u: String) = runCatching { base?.resolve(u)?.toString() }.getOrNull() ?: u
            fun fullIn(tag: String) = Regex("URI=\"([^\"]*)\"").replace(tag) { "URI=\"${full(it.groupValues[1])}\"" }
            var sequence = 0L
            var breaks = 0L
            var key: String? = null
            var map: String? = null
            var range: String? = null
            var seconds = 0.0
            var isBreak = false
            val tags = ArrayList<String>()
            val out = ArrayList<Piece>()
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                when {
                    l.isEmpty() -> Unit
                    l.startsWith(SEQUENCE) -> sequence = l.substringAfter(':').trim().toLongOrNull() ?: 0
                    l.startsWith(BREAKS) -> breaks = l.substringAfter(':').trim().toLongOrNull() ?: 0
                    l == BREAK -> { isBreak = true; breaks++ }
                    // An own number for each piece's key is counted from its sequence when none is said: that stays right, the sequence stays.
                    l.startsWith(KEY) -> key = if ("METHOD=NONE" in l) null else fullIn(l)
                    l.startsWith(MAP) -> map = fullIn(l)
                    l.startsWith(RANGE) -> range = l
                    l.startsWith(INF) -> { seconds = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0; tags += l }
                    l.startsWith("#") -> if ((HEAD + LEFT_OUT).none { l.startsWith(it) }) tags += l
                    else -> {
                        out += Piece(sequence++, seconds, full(l), range, key, map, tags.toList(), breaks, isBreak)
                        tags.clear()
                        range = null
                        isBreak = false
                    }
                }
            }
            return out
        }
    }
}
