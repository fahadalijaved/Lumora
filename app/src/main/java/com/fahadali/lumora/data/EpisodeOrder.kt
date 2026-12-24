package com.fahadali.lumora.data

/**
 * A show's episodes in watching order: season 1, 2, 3… each by episode number, and the specials
 * (season 0) only when that's where you are (then they come first). The player builds its queue
 * from this, so autoplay carries on into the next season and Up next moves on to S2E1; a resumed
 * episode used to get only its own season, which stopped at the finale.
 */
object EpisodeOrder {
    fun <E> whole(seasons: Map<Int, List<E>>, currentSeason: Int, episodeNumber: (E) -> Int): List<E> =
        seasons.keys.filter { it > 0 || currentSeason == 0 }.sorted()
            .flatMap { seasons[it].orEmpty().sortedBy(episodeNumber) }

    /**
     * [list] without what hasn't aired yet ([AirDates.upcoming]: a date still to come), keeping
     * anything with no date and always [current] (the one playing, even if its date says it's
     * early). A queue built from this never offers, preloads or saves as Up next an episode that
     * isn't out (resuming an airing show offered next week's and failed with "No playable source").
     */
    fun <E> aired(list: List<E>, current: E, airDate: (E) -> Long?): List<E> {
        val now = System.currentTimeMillis()
        return list.filter { it == current || !AirDates.upcoming(airDate(it), now) }
    }

    /** "Any episode" is offered from this many episodes: below it there is nothing to choose between. */
    const val ANY_FROM = 6
    /** The most of them in one queue (it travels in an Intent: 1 MB at most). */
    const val ANY_MAX = 300

    /** "Any episode": the regular episodes that are out, in a random order, none twice; empty when there are too few. */
    fun <E> any(episodes: List<E>, season: (E) -> Int, airDate: (E) -> Long?, random: kotlin.random.Random = kotlin.random.Random.Default): List<E> {
        val now = System.currentTimeMillis()
        val out = episodes.filter { season(it) > 0 && !AirDates.upcoming(airDate(it), now) }
        return if (out.size < ANY_FROM) emptyList() else out.shuffled(random).take(ANY_MAX)
    }

    /** The first number in [text] ("Season 12", "3. The Fly"), in any digits: puts a random queue's list back in order. */
    fun numberIn(text: String): Int = text.dropWhile { !it.isDigit() }.takeWhile { it.isDigit() }.toIntOrNull() ?: Int.MAX_VALUE
}
