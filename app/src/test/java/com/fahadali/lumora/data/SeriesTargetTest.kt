package com.fahadali.lumora.data

import com.fahadali.lumora.data.SeriesTarget.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The show's one button: Continue, Play the next one, or Watch again (the phone's W1-I rules). */
class SeriesTargetTest {

    private data class Ep(val season: Int, val number: Int, val aired: Boolean = true)

    private fun show(vararg seasons: Int): List<Ep> =
        seasons.withIndex().flatMap { (i, count) -> (1..count).map { Ep(i + 1, it) } }

    private fun pick(
        episodes: List<Ep>,
        watched: Set<Ep> = emptySet(),
        progress: Map<Ep, Pair<Long, Long>> = emptyMap(),
    ): Pair<Ep, Kind>? = SeriesTarget.pick(
        // Shuffled: the order comes from the season and number, not from the list.
        episodes.reversed(),
        season = { it.season }, number = { it.number }, aired = { it.aired },
        watched = { it in watched }, progress = { progress[it] },
    )

    @Test fun halfWatchedEpisodeContinues() {
        val eps = show(10, 10, 10)
        val watched = eps.filter { it.season < 3 }.toSet() + Ep(3, 1) + Ep(3, 2) + Ep(3, 3) + Ep(3, 4)
        assertEquals(Ep(3, 5) to Kind.CONTINUE, pick(eps, watched, mapOf(Ep(3, 5) to (1_000L to 2_400_000L))))
    }

    @Test fun upNextRowPlaysNotContinues() {
        val eps = show(6)
        // S1E2 finished (ticked, its row cleared); the player left S1E3 as Up next (nothing played).
        val target = pick(eps, setOf(Ep(1, 1), Ep(1, 2)), mapOf(Ep(1, 3) to (5_000L to 0L)))
        assertEquals(Ep(1, 3) to Kind.PLAY, target)
    }

    @Test fun newestProgressRowWins() {
        val eps = show(8)
        val rows = mapOf(Ep(1, 2) to (1_000L to 2_400_000L), Ep(1, 6) to (9_000L to 2_400_000L))
        assertEquals(Ep(1, 6) to Kind.CONTINUE, pick(eps, progress = rows))
    }

    @Test fun finishedEpisodeWhoseRowWasClearedMovesOn() {
        val eps = show(5, 5)
        // Watched to the end: ticked, and saveProgress dropped its resume point. Not back to S1E1.
        val watched = setOf(Ep(1, 1), Ep(1, 2), Ep(1, 3), Ep(1, 4), Ep(1, 5))
        assertEquals(Ep(2, 1) to Kind.PLAY, pick(eps, watched))
    }

    @Test fun watchedEpisodeRowIsNotContinued() {
        val eps = show(4)
        // A row left on a ticked episode (marked watched by hand) is not where the user is.
        val target = pick(eps, setOf(Ep(1, 1), Ep(1, 2)), mapOf(Ep(1, 2) to (9_000L to 2_400_000L)))
        assertEquals(Ep(1, 3) to Kind.PLAY, target)
    }

    @Test fun ticksOnlyPlayTheOneAfterTheFurthest() {
        val eps = show(10)
        // "Mark watched up to" E4, and E7 ticked on its own: the next one is E8 (gaps don't count).
        val watched = setOf(Ep(1, 1), Ep(1, 2), Ep(1, 3), Ep(1, 4), Ep(1, 7))
        assertEquals(Ep(1, 8) to Kind.PLAY, pick(eps, watched))
    }

    @Test fun nothingWatchedPlaysTheFirst() {
        assertEquals(Ep(1, 1) to Kind.PLAY, pick(show(3, 3)))
    }

    @Test fun allWatchedWatchesAgain() {
        val eps = show(3, 2)
        assertEquals(Ep(1, 1) to Kind.WATCH_AGAIN, pick(eps, eps.toSet()))
    }

    @Test fun onlyTheFinaleTickedPlaysFromTheStart() {
        val eps = show(4)
        // The phone's rule: nothing after the furthest tick, not everything watched -> Play S1E1.
        assertEquals(Ep(1, 1) to Kind.PLAY, pick(eps, setOf(Ep(1, 4))))
    }

    @Test fun specialsAreNotTheOrder() {
        val eps = listOf(Ep(0, 1), Ep(0, 2)) + show(3)
        assertEquals(Ep(1, 1) to Kind.PLAY, pick(eps))
        // A special's resume point doesn't send the show to the specials.
        assertEquals(Ep(1, 2) to Kind.PLAY, pick(eps, setOf(Ep(1, 1)), mapOf(Ep(0, 2) to (9_000L to 600_000L))))
        // Everything in the seasons watched: Watch again from S1E1, not the specials.
        assertEquals(Ep(1, 1) to Kind.WATCH_AGAIN, pick(eps, show(3).toSet()))
    }

    @Test fun onlySpecialsUseThem() {
        val eps = listOf(Ep(0, 2), Ep(0, 1))
        assertEquals(Ep(0, 1) to Kind.PLAY, pick(eps))
        assertEquals(Ep(0, 2) to Kind.CONTINUE, pick(eps, progress = mapOf(Ep(0, 2) to (1L to 600_000L))))
    }

    @Test fun unairedEpisodesAreNeverTheTarget() {
        val eps = show(3) + Ep(1, 4, aired = false) + Ep(1, 5, aired = false)
        // Up to date with an airing show: not "Play S1 E4" for next week's episode.
        assertEquals(Ep(1, 1) to Kind.WATCH_AGAIN, pick(eps, show(3).toSet()))
        assertEquals(Ep(1, 3) to Kind.PLAY, pick(eps, setOf(Ep(1, 1), Ep(1, 2))))
        // An Up-next row on an unaired episode is ignored too.
        assertEquals(Ep(1, 3) to Kind.PLAY, pick(eps, setOf(Ep(1, 1), Ep(1, 2)), mapOf(Ep(1, 4) to (9_000L to 0L))))
    }

    @Test fun nothingAiredNoTarget() {
        assertNull(pick(listOf(Ep(1, 1, aired = false), Ep(1, 2, aired = false))))
        assertNull(pick(emptyList()))
    }
}
