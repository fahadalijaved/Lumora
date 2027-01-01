package com.fahadali.lumora.data.trakt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackerSyncTest {

    @Test fun stremioKeysBecomeImdbItems() {
        assertEquals(Watched("tt0133093"), TrackerSync.watchedOf("stremio:movie:tt0133093"))
        assertEquals(Watched("tt0903747", 2, 5), TrackerSync.watchedOf("stremio:series:tt0903747:2:5"))
        // Not by IMDb id (Kitsu, TMDB): nothing to send.
        assertNull(TrackerSync.watchedOf("stremio:series:kitsu:1234:5"))
        assertNull(TrackerSync.watchedOf("https://example.com/film.mkv"))
    }

    @Test fun ratingsGoByTheTitle() {
        assertEquals("tt0133093" to true, TrackerSync.ratedOf("stremio:movie:tt0133093"))
        assertEquals("tt0903747" to false, TrackerSync.ratedOf("stremio:series:tt0903747"))
        assertNull(TrackerSync.ratedOf("stremio:series:kitsu:1234"))
        assertEquals("{\"movies\":[{\"rating\":9,\"ids\":{\"imdb\":\"tt1\"}}]}", ratingBody("tt1", film = true, rating = 9).toString())
        assertEquals("{\"shows\":[{\"ids\":{\"imdb\":\"tt2\"}}]}", ratingBody("tt2", film = false, rating = null).toString())
    }

    @Test fun historyGroupsEpisodesUnderTheirShow() {
        val body = historyBody(listOf(Watched("tt1"), Watched("tt2", 1, 1), Watched("tt2", 1, 2), Watched("tt2", 2, 1)))
        assertEquals("tt1", body.getAsJsonArray("movies")[0].asJsonObject.getAsJsonObject("ids").get("imdb").asString)
        val show = body.getAsJsonArray("shows")[0].asJsonObject
        assertEquals("tt2", show.getAsJsonObject("ids").get("imdb").asString)
        val seasons = show.getAsJsonArray("seasons")
        assertEquals(2, seasons.size())
        assertEquals(2, seasons[0].asJsonObject.getAsJsonArray("episodes").size())
    }
}
