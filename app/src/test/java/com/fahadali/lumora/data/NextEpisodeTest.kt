package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Mark as watched" on an episode: which one becomes Up next (P9). */
class NextEpisodeTest {
    private data class Ep(val season: Int, val number: Int, val aired: Long? = null)

    private val now = 1_800_000_000_000L
    private val past = now - 86_400_000L
    private val future = now + 86_400_000L

    private fun show(vararg eps: Ep): Map<Int, List<Ep>> = eps.groupBy { it.season }

    private fun next(seasons: Map<Int, List<Ep>>, season: Int, episode: Int): Ep? =
        NextEpisode.pick(seasons, season, episode, { it.number }, { it.aired }, now)

    @Test fun theNextOneInTheSameSeason() {
        val s = show(Ep(1, 1, past), Ep(1, 2, past), Ep(1, 3, past))
        assertEquals(Ep(1, 2, past), next(s, 1, 1))
        assertEquals(Ep(1, 3, past), next(s, 1, 2))
    }

    @Test fun rollsIntoTheNextSeason() {
        val s = show(Ep(1, 1, past), Ep(1, 2, past), Ep(2, 1, past), Ep(2, 2, past), Ep(4, 1, past))
        assertEquals(Ep(2, 1, past), next(s, 1, 2))
        assertEquals("a missing season is jumped", Ep(4, 1, past), next(s, 2, 2))
    }

    @Test fun whatHasNotAiredIsSkipped() {
        val s = show(Ep(1, 1, past), Ep(1, 2, past), Ep(1, 3, future), Ep(1, 4, future))
        assertNull("only next week's is left", next(s, 1, 2))
        // A date wrong in the addon (one episode "still to come", the one after it out): the player
        // queue leaves out only the one not out, and so does this.
        val odd = show(Ep(1, 1, past), Ep(1, 2, future), Ep(1, 3, past))
        assertEquals(Ep(1, 3, past), next(odd, 1, 1))
    }

    @Test fun anEpisodeWithoutADateCountsAsOut() {
        val s = show(Ep(1, 1), Ep(1, 2), Ep(2, 1))
        assertEquals(Ep(1, 2), next(s, 1, 1))
        assertEquals(Ep(2, 1), next(s, 1, 2))
    }

    @Test fun theLastEpisodeHasNothingAfterIt() {
        val s = show(Ep(1, 1, past), Ep(1, 2, past), Ep(2, 1, past))
        assertNull(next(s, 2, 1))
        assertNull("nothing at all", next(emptyMap(), 1, 1))
    }

    @Test fun specialsOnlyWhileInTheSpecials() {
        val s = show(Ep(0, 1, past), Ep(0, 2, past), Ep(1, 1, past), Ep(1, 2, past))
        assertNull("a regular season's finale never rolls back into the specials", next(s, 1, 2))
        assertEquals(Ep(1, 2, past), next(s, 1, 1))
        assertEquals(Ep(0, 2, past), next(s, 0, 1))
        assertEquals("after the last special: season 1", Ep(1, 1, past), next(s, 0, 2))
    }

    @Test fun episodesInAnyOrderAndACurrentOneNotListed() {
        val s = mapOf(1 to listOf(Ep(1, 3, past), Ep(1, 1, past), Ep(1, 2, past)))
        assertEquals(Ep(1, 2, past), next(s, 1, 1))
        val gap = show(Ep(1, 4, past), Ep(1, 6, past))
        assertEquals("E5 isn't in the list: the first one after it", Ep(1, 6, past), next(gap, 1, 5))
    }

    @Test fun aRepeatOfTheCurrentEpisodeIsNotNext() {
        val s = mapOf(1 to listOf(Ep(1, 1, past), Ep(1, 2, past), Ep(1, 2, past), Ep(1, 3, past)))
        assertEquals(Ep(1, 3, past), next(s, 1, 2))
    }

    @Test fun episodesAlreadySeenArePassedOver() {
        val s = show(Ep(1, 1, past), Ep(1, 2, past), Ep(1, 3, past), Ep(2, 1, past))
        val seen = setOf(Ep(1, 2, past), Ep(1, 3, past))
        assertEquals(Ep(2, 1, past), NextEpisode.pick(s, 1, 1, { it.number }, { it.aired }, now, skip = { it in seen }))
        assertNull(NextEpisode.pick(s, 1, 3, { it.number }, { it.aired }, now, skip = { true }))
    }

    @Test fun episodeIdsSplitIntoSeasonAndNumber() {
        assertEquals(1 to 3, NextEpisode.episodeOf("tt0944947:1:3"))
        assertEquals(2 to 5, NextEpisode.episodeOf("tmdb:1399:2:5"))
        assertEquals("anime ids have no season", 0 to 5, NextEpisode.episodeOf("kitsu:7442:5"))
        assertNull("a show's own id", NextEpisode.episodeOf("tt0944947"))
        assertNull(NextEpisode.episodeOf("tt0944947:x:3"))
    }
}
