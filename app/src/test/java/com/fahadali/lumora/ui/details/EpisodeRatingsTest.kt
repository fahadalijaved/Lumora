package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.stremio.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeRatingsTest {
    private fun video(season: Int, episode: Int, rating: String?) =
        Video(id = "tt1:$season:$episode", title = "E$episode", season = season, episode = episode, released = null, thumbnail = null, overview = null, rating = rating)

    @Test
    fun onlyRatedEpisodesAndNoSpecials() {
        val list = EpisodeRatings.of(listOf(video(2, 1, "8,4"), video(1, 2, "7.1"), video(1, 1, "9"), video(0, 1, "9.9"), video(1, 3, null), video(1, 4, "0"), video(1, 5, "6.4")))
        assertEquals(listOf(1 to 1, 1 to 2, 1 to 5, 2 to 1), list.map { it.season to it.number })
        assertEquals(8.4f, list.last().rating)
    }

    @Test
    fun tooFewSayNothing() {
        assertTrue(EpisodeRatings.of(listOf(video(1, 1, "9"), video(1, 2, "8"), video(1, 3, "7"))).isEmpty())
    }

    @Test
    fun theBestFirstAndTheEarlierOfTwoAlike() {
        val list = EpisodeRatings.of(listOf(video(1, 1, "8"), video(1, 2, "9.5"), video(1, 3, "7"), video(2, 1, "9.5"), video(2, 2, "9.9")))
        assertEquals(listOf(2 to 2, 1 to 2, 2 to 1), EpisodeRatings.best(list).map { it.season to it.number })
    }

    @Test
    fun whatTvMazeSends() {
        fun ep(season: Int, number: String, rating: String) = "{\"season\":$season,\"number\":$number,\"name\":\"N\",\"rating\":{\"average\":$rating}}"
        val list = EpisodeRatings.parse("[" + listOf(ep(1, "1", "8.2"), ep(1, "2", "8"), ep(1, "null", "9"), ep(1, "3", "null"), ep(2, "1", "7.5"), ep(2, "2", "6.1")).joinToString(",") + "]")
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2), list.map { it.season to it.number })
        assertTrue(EpisodeRatings.parse("").isEmpty())
    }

    @Test
    fun levels() {
        assertEquals(listOf(0, 1, 2, 3), listOf(6.4f, 7.4f, 8.4f, 8.5f).map(EpisodeRatings::level))
    }
}
