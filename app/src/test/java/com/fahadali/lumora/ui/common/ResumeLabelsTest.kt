package com.fahadali.lumora.ui.common

import com.fahadali.lumora.data.db.WatchProgressEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which resume points are episodes, and which one: Continue watching names the show and S·E. */
class ResumeLabelsTest {
    private fun p(url: String, title: String? = null, subtitle: String? = null, poster: String? = null) =
        WatchProgressEntity(url = url, positionMs = 60_000, durationMs = 1_200_000, title = title, subtitle = subtitle, poster = poster)

    @Test fun stremioEpisodes() {
        assertEquals(1 to 3, ResumeLabels.episode(p("stremio:series:tt0944947:1:3")))
        assertEquals(2 to 5, ResumeLabels.episode(p("stremio:series:tmdb:1399:2:5")))
        assertEquals("no season (anime)", 0 to 5, ResumeLabels.episode(p("stremio:series:kitsu:7442:5")))
    }

    @Test fun filmsAndWholeShowsAreNotEpisodes() {
        assertNull(ResumeLabels.episode(p("stremio:movie:tt0111161")))
        assertNull(ResumeLabels.episode(p("stremio:series:tt0944947")))
        assertNull(ResumeLabels.episode(p("stremio:series:tmdb:1399")))
        assertNull(ResumeLabels.episode(p("http://provider.example/movie/u/p/42.mkv", "Heat")))
    }

    @Test fun xtreamEpisodesFromTheirLabels() {
        val url = "http://provider.example/series/u/p/9001.mkv"
        assertEquals(2 to 3, ResumeLabels.episode(p(url, "3. The Ride", "Some Show · Season 2")))
        assertEquals(1 to 4, ResumeLabels.episode(p(url, "S1 · E4", "Some Show · Season 1")))
        assertNull("no labels to go by", ResumeLabels.episode(p(url, "The Ride", null)))
    }

    // P70: which pictures a Continue-watching card draws, and what it falls back on.

    @Test fun filmWithBackdropFallsBackToItsPoster() {
        val pics = ResumeLabels.pictures(p("stremio:movie:tt0111161", poster = "https://p/poster.jpg"), "https://b/backdrop.jpg")
        assertEquals("https://b/backdrop.jpg", pics.art)
        assertFalse(pics.artIsPoster)
        assertEquals("https://p/poster.jpg", pics.fallbackPoster)
    }

    @Test fun filmWithoutBackdropShowsItsPosterWhole() {
        val pics = ResumeLabels.pictures(p("http://provider.example/movie/u/p/42.mkv", "Heat", poster = "https://p/heat.jpg"), null)
        assertEquals("https://p/heat.jpg", pics.art)
        assertTrue(pics.artIsPoster)
        assertEquals("https://p/heat.jpg", pics.fallbackPoster)
    }

    @Test fun filmWithNoPictureAtAll() {
        val pics = ResumeLabels.pictures(p("http://provider.example/movie/u/p/42.mkv", "Heat", poster = " "), null)
        assertNull(pics.art)
        assertFalse(pics.artIsPoster)
        assertNull(pics.fallbackPoster)
    }

    @Test fun episodesUseTheirStillElseTheShowsBackdrop() {
        val still = ResumeLabels.pictures(p("stremio:series:tt0944947:1:3", poster = "https://e/still.jpg"), null)
        assertEquals("https://e/still.jpg", still.art)
        assertFalse(still.artIsPoster)
        assertNull("an episode's picture may be the show's poster or its still", still.fallbackPoster)
        val none = ResumeLabels.pictures(p("stremio:series:tt0944947:1:3"), null)
        assertEquals("https://images.metahub.space/background/medium/tt0944947/img", none.art)
        assertFalse(none.artIsPoster)
    }

    // R2-14 (P3, P9): "New episode" lines and spoiler-safe Up next pictures.

    private fun upNext(url: String, poster: String? = null) =
        WatchProgressEntity(url = url, positionMs = 0, durationMs = 0, title = "8. Title", subtitle = "Some Show · Season 2", poster = poster)

    private val words = ResumeLabels.Words(
        upNext = "Up next",
        newEpisode = "New episode",
        episode = { s, e -> "S$s · E$e" },
        episodeOnly = { e -> "E$e" },
        minutesLeft = { m -> "$m min left" },
    )

    @Test fun newEpisodeLeadsTheLine() {
        val ep = upNext("stremio:series:tt0944947:2:8")
        assertEquals("New episode  ·  S2 · E8", ResumeLabels.line(ep, newEpisode = true, words = words))
        assertEquals(ResumeLabels.Lead.NEW_EPISODE, ResumeLabels.lead(ep, newEpisode = true))
        assertEquals("not new: Up next as before", "Up next  ·  S2 · E8", ResumeLabels.line(ep, newEpisode = false, words = words))
        assertEquals(ResumeLabels.Lead.UP_NEXT, ResumeLabels.lead(ep, newEpisode = false))
    }

    @Test fun newEpisodeAlreadyStartedKeepsItsTimeLeft() {
        val started = p("stremio:series:tt0944947:2:8").copy(positionMs = 60_000, durationMs = 1_200_000)
        assertEquals("New episode  ·  S2 · E8  ·  19 min left", ResumeLabels.line(started, newEpisode = true, words = words))
        assertEquals("S2 · E8  ·  19 min left", ResumeLabels.line(started, newEpisode = false, words = words))
        assertNull(ResumeLabels.lead(started, newEpisode = false))
    }

    @Test fun aFilmIsNeverANewEpisode() {
        val film = p("stremio:movie:tt0111161")
        assertNull(ResumeLabels.lead(film, newEpisode = true))
        assertEquals("19 min left", ResumeLabels.line(film, newEpisode = true, words = words))
    }

    @Test fun hideSpoilersShowsTheShowsBackdropForUpNext() {
        val still = "https://episodes.metahub.space/tt0944947/2/8/w780.jpg"
        val ep = upNext("stremio:series:tt0944947:2:8", poster = still)
        val shown = ResumeLabels.pictures(ep, null, hideSpoilers = false)
        assertEquals("spoilers allowed: the episode's still", still, shown.art)
        val safe = ResumeLabels.pictures(ep, null, hideSpoilers = true)
        assertEquals("https://images.metahub.space/background/medium/tt0944947/img", safe.art)
        assertFalse(safe.artIsPoster)
        assertNull(safe.fallbackPoster)
    }

    @Test fun hideSpoilersLeavesAStartedEpisodeAlone() {
        val still = "https://episodes.metahub.space/tt0944947/2/8/w780.jpg"
        val started = p("stremio:series:tt0944947:2:8", poster = still)
        assertEquals("already watching it: not a spoiler", still, ResumeLabels.pictures(started, null, hideSpoilers = true).art)
    }

    @Test fun hideSpoilersWithoutABackdropKeepsOnlyTheShowsPoster() {
        // An Xtream episode has no MetaHub backdrop: its still is left out, the show's poster stays.
        val url = "http://provider.example/series/u/p/9001.mkv"
        val still = ResumeLabels.pictures(upNext(url, poster = "https://provider.example/stills/9001.jpg"), null, hideSpoilers = true)
        assertNull("no still on a spoiler-safe card", still.art)
        val poster = "https://images.metahub.space/poster/medium/tt0944947/img"
        assertEquals(poster, ResumeLabels.pictures(upNext(url, poster = poster), null, hideSpoilers = true).art)
    }

    // R3-03 (P13): which Continue-watching entries are a series' (the Series tab) and which a film's.

    @Test fun stremioKeysSayTheirKind() {
        assertTrue("an IMDb episode", ResumeLabels.isSeries(p("stremio:series:tt0944947:1:3")))
        assertTrue("a TMDB episode", ResumeLabels.isSeries(p("stremio:series:tmdb:1399:2:5")))
        assertTrue("a kitsu episode (no season)", ResumeLabels.isSeries(p("stremio:series:kitsu:7442:5")))
        assertTrue("a whole show", ResumeLabels.isSeries(p("stremio:series:tt0944947")))
        assertTrue("an Up next", ResumeLabels.isSeries(upNext("stremio:series:tt0944947:2:8")))
        assertFalse("a film", ResumeLabels.isSeries(p("stremio:movie:tt0111161")))
        assertFalse("a film whose title looks like an episode", ResumeLabels.isSeries(p("stremio:movie:tt1", title = "S1 · E3")))
    }

    @Test fun xtreamAndM3uLinksByTheirPath() {
        assertTrue(ResumeLabels.isSeries(p("http://provider.example/series/u/p/9001.mkv", "3. The Ride", "Some Show · Season 2")))
        assertTrue("a /series/ link with no labels", ResumeLabels.isSeries(p("http://provider.example/series/u/p/9001.mkv")))
        assertFalse(ResumeLabels.isSeries(p("http://provider.example/movie/u/p/42.mkv", "Heat")))
        assertFalse("a plain M3U film", ResumeLabels.isSeries(p("http://cdn.example/vod/heat-1995.mp4", "Heat (1995)")))
    }

    // R3-03 (14.6, 2): the phone's own words for the line ("S2 E8  ·  23m left"); the TV keeps its own.

    private val phoneWords = ResumeLabels.Words(
        upNext = "Up next",
        newEpisode = "New episode",
        episode = { s, e -> "S$s E$e" },
        episodeOnly = { e -> "E$e" },
        minutesLeft = { m -> "$m min left" },
        timeLeft = { ms -> "${(ms + 59_999) / 60_000}m left" },
    )

    @Test fun thePhoneWritesItsOwnCodeAndTimeLeft() {
        val started = p("stremio:series:tt0944947:2:8").copy(positionMs = 60_000, durationMs = 1_200_000)
        assertEquals("S2 E8  ·  19m left", ResumeLabels.line(started, newEpisode = false, words = phoneWords))
        assertEquals("Up next  ·  S2 E8", ResumeLabels.line(upNext("stremio:series:tt0944947:2:8"), newEpisode = false, words = phoneWords))
        assertEquals("a film", "19m left", ResumeLabels.line(p("stremio:movie:tt0111161"), newEpisode = false, words = phoneWords))
        assertEquals("no season", "E5  ·  19m left", ResumeLabels.line(p("stremio:series:kitsu:7442:5"), newEpisode = false, words = phoneWords))
    }

    @Test fun withoutThePhonesWordsTheLineIsAsBefore() {
        // The TV's pages pass nothing: "S2 · E8" and "19 min left", unchanged.
        val started = p("stremio:series:tt0944947:2:8").copy(positionMs = 60_000, durationMs = 1_200_000)
        assertEquals("S2 · E8  ·  19 min left", ResumeLabels.line(started, newEpisode = false, words = words))
    }
}
