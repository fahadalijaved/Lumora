package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's queue for a resumed episode: the whole show, so autoplay crosses seasons. */
class EpisodeOrderTest {
    private val show = mapOf(
        2 to listOf("S2E2", "S2E1"),
        0 to listOf("Special 1"),
        1 to listOf("S1E3", "S1E1", "S1E2"),
    )
    private fun number(e: String) = e.substringAfterLast('E', "1").substringAfterLast(' ').toInt()

    @Test fun seasonsInOrderEachByEpisodeAndNoSpecials() {
        assertEquals(listOf("S1E1", "S1E2", "S1E3", "S2E1", "S2E2"), EpisodeOrder.whole(show, currentSeason = 2, episodeNumber = ::number))
    }

    @Test fun specialsOnlyWhenThatIsWhereYouAre() {
        assertEquals(listOf("Special 1", "S1E1", "S1E2", "S1E3", "S2E1", "S2E2"), EpisodeOrder.whole(show, currentSeason = 0, episodeNumber = ::number))
    }

    // ── aired: never queue what isn't out yet ──

    private data class Ep(val name: String, val released: String?)

    private val past = Ep("S38E2", "2001-01-07T00:00:00.000Z")
    private val playing = Ep("S38E3", "2002-01-14T00:00:00.000Z")
    private val future = Ep("S38E4", "2199-10-26T00:00:00.000Z")
    private val later = Ep("S38E5", "2199-11-02T00:00:00.000Z")
    private val undated = Ep("Special", null)

    private fun date(e: Ep) = AirDates.parse(e.released)

    @Test fun aFutureEpisodeIsDropped() {
        assertEquals(listOf(past, playing), EpisodeOrder.aired(listOf(past, playing, future, later), playing, ::date))
    }

    @Test fun theOnePlayingIsKeptEvenIfItsDateIsStillToCome() {
        assertEquals(listOf(past, future), EpisodeOrder.aired(listOf(past, future, later), future, ::date))
    }

    @Test fun episodesWithoutADateAreKept() {
        assertEquals(listOf(playing, undated), EpisodeOrder.aired(listOf(playing, undated, future), playing, ::date))
    }
}
