package com.fahadali.lumora.data.torrent

/**
 * Streaming a film that is bigger than the room for it (2026-12-24; a TV with 5 GB free refused a 20 GB torrent that
 * Stremio plays): only the pieces around the player are asked for, and what is on disk is thrown away when it reaches
 * [budget] (libtorrent can't let go of single pieces, so the torrent starts again, empty, where the player is; the
 * player's own buffer covers that moment). Pure (TorrentWindowTest): pieces in, decisions out.
 */
class TorrentWindow internal constructor(private val first: Int, private val last: Int, private val pieceLength: Int, val budget: Long) {
    private val ahead = (AHEAD_BYTES / pieceLength).toInt().coerceAtLeast(4)
    private val behind = (BEHIND_BYTES / pieceLength).toInt().coerceAtLeast(1)
    private val head = (HEAD_BYTES / pieceLength).toInt() + 1

    /** The player's place the last [wanted] was for. */
    private var at = -1

    /** Whether the player has gone far enough for the pieces to be asked for again. */
    fun moved(piece: Int): Boolean = at < 0 || piece < at || piece - at >= ahead / 4

    /** What to have around [piece]: a little behind it, [AHEAD_BYTES] ahead, and the file's two ends (its index is at one of them). */
    fun wanted(piece: Int): (Int) -> Boolean {
        at = piece
        val near = (piece - behind).coerceAtLeast(first)..(piece + ahead).coerceAtMost(last)
        return { it in near || it in first until first + head || it in last - 1..last }
    }

    /** Time to let go of what was watched: the budget is used up, or the device is running out ([free]). */
    fun full(onDisk: Long, free: Long): Boolean = onDisk >= budget || (free in 0 until LOW_BYTES && onDisk >= WORTH_IT)

    companion object {
        private const val MB = 1024L * 1024
        private const val AHEAD_BYTES = 128 * MB
        private const val BEHIND_BYTES = 16 * MB
        private const val HEAD_BYTES = 6 * MB
        private const val LOW_BYTES = 250 * MB
        private const val WORTH_IT = 300 * MB
        private const val MAX_BUDGET = 3072 * MB

        /** Below this there is no room for a window worth the name. */
        const val MIN_BUDGET = 600 * MB

        /** The room a window may take of [free]; null: too little of it. */
        fun budget(free: Long): Long? = minOf(free * 6 / 10, MAX_BUDGET).takeIf { it >= MIN_BUDGET }

        /** The whole file fits, with a little left for the device: it is kept whole, as before. */
        fun fitsWhole(size: Long, free: Long): Boolean = size <= free * 9 / 10

        /** It can be played here at all: whole, or through a window. */
        fun plays(size: Long, free: Long): Boolean = fitsWhole(size, free) || budget(free) != null
    }
}
