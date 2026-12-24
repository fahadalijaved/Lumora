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

    // ── any: "Any episode" ──

    private data class Any1(val season: Int, val n: Int, val date: Long? = null)

    @Test fun anyEpisodeHasEachRegularOneOnceAndNothingUnaired() {
        val eps = (1..3).flatMap { s -> (1..5).map { Any1(s, it) } }
        val extra = listOf(Any1(0, 1), Any1(4, 1, AirDates.parse("2199-10-26T00:00:00.000Z")))
        val got = EpisodeOrder.any(eps + extra, { it.season }, { it.date }, kotlin.random.Random(7))
        assertEquals(eps.toSet(), got.toSet())
        assertEquals(eps.size, got.size)
        org.junit.Assert.assertNotEquals(eps, got)
    }

    @Test fun anyEpisodeNeedsAFewToChooseFromAndStopsAtItsMost() {
        assertEquals(emptyList<Any1>(), EpisodeOrder.any((1 until EpisodeOrder.ANY_FROM).map { Any1(1, it) }, { it.season }, { it.date }))
        assertEquals(EpisodeOrder.ANY_MAX, EpisodeOrder.any((1..1100).map { Any1(1, it) }, { it.season }, { it.date }).toSet().size)
    }

    @Test fun aVeryLongShowIsQueuedAroundTheEpisode() {
        val all = (1..1100).toList()
        for (at in listOf(1, 40, 700, 1099, 1100)) {
            val q = EpisodeOrder.around(all, at)
            assertEquals(EpisodeOrder.ANY_MAX, q.size)
            org.junit.Assert.assertTrue(at in q)
            assertEquals(q.first()..q.last(), q.first()..(q.first() + EpisodeOrder.ANY_MAX - 1))
        }
        assertEquals(650, EpisodeOrder.around(all, 700).first())
        assertEquals((1..20).toList(), EpisodeOrder.around((1..20).toList(), 5))
    }

    @Test fun theNumberIsTheFirstOneWhateverItsDigits() {
        assertEquals(12, EpisodeOrder.numberIn("Season 12"))
        assertEquals(3, EpisodeOrder.numberIn("3. The 100"))
        assertEquals(2, EpisodeOrder.numberIn("الموسم ٢"))
        assertEquals(Int.MAX_VALUE, EpisodeOrder.numberIn("Special"))
    }

    @Test fun episodesWithoutADateAreKept() {
        assertEquals(listOf(playing, undated), EpisodeOrder.aired(listOf(playing, undated, future), playing, ::date))
    }
}
