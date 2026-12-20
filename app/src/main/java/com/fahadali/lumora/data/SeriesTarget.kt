package com.fahadali.lumora.data

/**
 * Where a show's one big button takes you, by the phone's rules (DetailsActivity.updateSeriesButton,
 * W1-I), as a pure helper both title pages can use:
 *  - only episodes that are out count ([aired]); the specials (season 0) only when the show has
 *    nothing else, because they are not its watching order;
 *  - the newest progress row of an episode not yet watched: [Kind.CONTINUE] when part of it was
 *    played, [Kind.PLAY] when it is only an Up-next row (nothing played: duration 0);
 *  - else the first unwatched episode after the furthest watched one: [Kind.PLAY];
 *  - else the first episode: [Kind.WATCH_AGAIN] when everything is watched, [Kind.PLAY] when the
 *    only ticks are past the episodes still unwatched (the finale ticked on its own).
 *
 * A finished episode's resume point is cleared (PlaylistRepository.saveProgress), so "the newest
 * progress row" alone sent a show back to its first episode, and an Up-next row said "Continue"
 * with nothing played. Null when nothing has aired (no button to offer).
 */
object SeriesTarget {

    enum class Kind { CONTINUE, PLAY, WATCH_AGAIN }

    /**
     * [progress]: the episode's resume point as (updatedAt, durationMs), null when it has none.
     */
    fun <E> pick(
        episodes: List<E>,
        season: (E) -> Int,
        number: (E) -> Int,
        aired: (E) -> Boolean,
        watched: (E) -> Boolean,
        progress: (E) -> Pair<Long, Long>?,
    ): Pair<E, Kind>? {
        val out = episodes.filter(aired)
        val inOrder = compareBy<E>({ season(it) }, { number(it) })
        val order = out.filter { season(it) != 0 }.sortedWith(inOrder).ifEmpty { out.sortedWith(inOrder) }
        if (order.isEmpty()) return null
        // Each episode's tick read once (a long anime asks for a thousand of them).
        val done = BooleanArray(order.size) { watched(order[it]) }

        var newest = -1
        var newestAt = Long.MIN_VALUE
        var newestDuration = 0L
        order.forEachIndexed { i, ep ->
            if (done[i]) return@forEachIndexed
            val (at, duration) = progress(ep) ?: return@forEachIndexed
            // The first of equally new rows wins (as maxByOrNull does on the phone).
            if (newest < 0 || at > newestAt) {
                newest = i
                newestAt = at
                newestDuration = duration
            }
        }
        if (newest >= 0) return order[newest] to if (newestDuration > 0) Kind.CONTINUE else Kind.PLAY

        val furthest = done.lastIndexOf(true)
        for (i in furthest + 1 until order.size) if (!done[i]) return order[i] to Kind.PLAY
        return order.first() to if (done.all { it }) Kind.WATCH_AGAIN else Kind.PLAY
    }
}
