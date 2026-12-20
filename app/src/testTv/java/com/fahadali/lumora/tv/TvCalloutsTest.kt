package com.fahadali.lumora.tv

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.ExtraDef
import com.fahadali.lumora.tv.TvCallouts.DAY_MS
import com.fahadali.lumora.tv.TvCallouts.Pick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * R3-12 (T16): the hero's callout line, which ONE thing it says (TvCallouts.pick): each rule, the
 * order between them, the date edges, and an Xtream title nobody opened (no meta).
 */
class TvCalloutsTest {

    private val now = 1_800_000_000_000L
    private val hour = 60L * 60 * 1000

    private fun pick(
        series: Boolean = false,
        progress: WatchProgressEntity? = null,
        next: Long? = null,
        last: Long? = null,
        status: String? = null,
        awards: String? = null,
        watched: Boolean = false,
        inMyList: Boolean = false,
        rank: Int? = null,
    ) = TvCallouts.pick(series, progress, next, last, status, awards, watched, inMyList, rank, now)

    private fun resumePoint(url: String, position: Long, duration: Long) =
        WatchProgressEntity(url = url, positionMs = position, durationMs = duration, updatedAt = now, playlistId = 7)

    // ── Where you are ──

    @Test
    fun aStartedEpisodeResumesWithItsTimeLeftAndBar() {
        val p = resumePoint("stremio:series:tt0944947:1:3", position = 20 * 60_000L, duration = 43 * 60_000L)
        val c = pick(series = true, progress = p) as Pick.Resume
        assertEquals(1 to 3, c.episode)
        assertEquals(23 * 60_000L, c.leftMs)
        assertEquals(20f / 43f, c.progress, 0.0001f)
    }

    @Test
    fun aStartedFilmResumesWithoutAnEpisode() {
        val p = resumePoint("stremio:movie:tt1375666", position = 60 * 60_000L, duration = 148 * 60_000L)
        val c = pick(progress = p) as Pick.Resume
        assertNull(c.episode)
        assertEquals(88 * 60_000L, c.leftMs)
    }

    @Test
    fun anUpNextEpisodeSaysUpNext() {
        // Up next: nothing of it played yet (no duration).
        val p = resumePoint("stremio:series:tt0944947:1:4", position = 0, duration = 0)
        assertEquals(Pick.UpNext(1 to 4), pick(series = true, progress = p))
    }

    @Test
    fun anAnimeEpisodeWithoutASeasonKeepsItsNumber() {
        val p = resumePoint("stremio:series:kitsu:7442:5", position = 0, duration = 0)
        assertEquals(Pick.UpNext(0 to 5), pick(series = true, progress = p))
    }

    @Test
    fun anXtreamTitleWithNoMetaStillResumes() {
        // An IPTV film nobody opened: no facts at all, only its resume point.
        val p = resumePoint("http://host/movie/u/p/123.mkv", position = 5 * 60_000L, duration = 100 * 60_000L)
        val c = pick(progress = p) as Pick.Resume
        assertNull(c.episode)
        assertEquals(95 * 60_000L, c.leftMs)
    }

    @Test
    fun anXtreamTitleWithNothingKnownHasNoLine() {
        assertNull(pick())
        assertNull(pick(series = true))
    }

    @Test
    fun minutesLeftRoundUpAndNeverSayZero() {
        assertEquals(23, TvCallouts.minutesLeft(22 * 60_000L + 1))
        assertEquals(23, TvCallouts.minutesLeft(23 * 60_000L))
        assertEquals(1, TvCallouts.minutesLeft(10_000L))
        assertEquals(1, TvCallouts.minutesLeft(0L))
    }

    // ── New episodes and premieres ──

    @Test
    fun anEpisodeOutYesterdayIsNew() {
        val aired = now - DAY_MS
        assertEquals(Pick.NewEpisode(aired), pick(series = true, last = aired))
    }

    @Test
    fun newMeansTheLastSevenDays() {
        assertEquals(Pick.NewEpisode(now - 7 * DAY_MS), pick(series = true, last = now - 7 * DAY_MS))
        assertNull(pick(series = true, last = now - 7 * DAY_MS - 1))
    }

    @Test
    fun theNextEpisodeWithinTwoWeeksOfAShowThatAiredIsNew() {
        val next = now + 3 * DAY_MS
        assertEquals(Pick.NewEpisode(next), pick(series = true, last = now - 30 * DAY_MS, next = next))
        assertEquals(Pick.NewEpisode(now + 14 * DAY_MS), pick(series = true, last = now - 30 * DAY_MS, next = now + 14 * DAY_MS))
        assertNull(pick(series = true, last = now - 30 * DAY_MS, next = now + 14 * DAY_MS + 1))
    }

    @Test
    fun theEpisodeJustOutWinsOverTheNextOne() {
        val aired = now - 2 * DAY_MS
        assertEquals(Pick.NewEpisode(aired), pick(series = true, last = aired, next = now + 5 * DAY_MS))
    }

    @Test
    fun aShowWithNothingOutYetPremieres() {
        val next = now + 40 * DAY_MS
        assertEquals(Pick.Premieres(next), pick(series = true, next = next))
        // Even within two weeks: nothing aired before, so it isn't a "new episode".
        assertEquals(Pick.Premieres(now + DAY_MS), pick(series = true, next = now + DAY_MS))
    }

    @Test
    fun aFilmNotOutYetPremieresAndAFilmNeverHasNewEpisodes() {
        assertEquals(Pick.Premieres(now + 9 * DAY_MS), pick(next = now + 9 * DAY_MS))
        assertNull(pick(last = now - DAY_MS))
    }

    @Test
    fun aNextAirDateAlreadyPastCountsAsAired() {
        // A copy kept from before last night's episode aired: it is the newest out now.
        val passed = now - 10 * hour
        assertEquals(Pick.NewEpisode(passed), pick(series = true, last = now - 8 * DAY_MS, next = passed))
        // ...and it is no premiere any more.
        assertEquals(Pick.NewEpisode(passed), pick(series = true, next = passed))
    }

    @Test
    fun anAirDateExactlyNowHasAired() {
        assertEquals(Pick.NewEpisode(now), pick(series = true, next = now))
    }

    // ── Top 10, marks, status, awards ──

    @Test
    fun aTopTenPlace() {
        assertEquals(Pick.Rank(3), pick(rank = 3))
        assertNull(pick(rank = 0))
        assertNull(pick(rank = null))
    }

    @Test
    fun watchedThenMyList() {
        assertEquals(Pick.Watched, pick(watched = true, inMyList = true))
        assertEquals(Pick.InMyList, pick(inMyList = true))
    }

    @Test
    fun anEndedOrCancelledShow() {
        assertEquals(Pick.Ended(cancelled = false), pick(series = true, status = "Ended"))
        assertEquals(Pick.Ended(cancelled = true), pick(series = true, status = "Canceled"))
        assertEquals(Pick.Ended(cancelled = true), pick(series = true, status = " cancelled "))
        assertNull(pick(series = true, status = "Continuing"))
        assertNull(pick(series = true, status = "Returning Series"))
        // A film's status ("Released") is no callout.
        assertNull(pick(series = false, status = "Ended"))
    }

    @Test
    fun theAwardsFirstClauseWhenItNamesAnAward() {
        assertEquals(Pick.Award("Won 3 Oscars"), pick(awards = "Won 3 Oscars. 159 wins & 220 nominations total"))
        assertEquals(Pick.Award("Nominated for 1 Golden Globe"), pick(awards = "Nominated for 1 Golden Globe. Another 5 wins & 10 nominations."))
        assertEquals(Pick.Award("Won 1 Oscar"), pick(awards = "Won 1 Oscar."))
        assertNull(pick(awards = "4 wins & 12 nominations"))
        assertNull(pick(awards = "N/A"))
        assertNull(pick(awards = "  "))
        assertNull(TvCallouts.awardClause(null))
    }

    // ── The order ──

    @Test
    fun resumeBeatsEverything() {
        val p = resumePoint("stremio:series:tt1:2:1", position = 60_000L, duration = 600_000L)
        val c = pick(series = true, progress = p, last = now - DAY_MS, rank = 1, watched = true, inMyList = true, status = "Ended", awards = "Won 1 Oscar")
        assertTrue(c is Pick.Resume)
    }

    @Test
    fun aNewEpisodeBeatsATopTenPlace() {
        assertEquals(Pick.NewEpisode(now - DAY_MS), pick(series = true, last = now - DAY_MS, rank = 2, inMyList = true))
    }

    @Test
    fun aPremiereBeatsATopTenPlace() {
        assertEquals(Pick.Premieres(now + 30 * DAY_MS), pick(series = true, next = now + 30 * DAY_MS, rank = 2))
    }

    @Test
    fun aTopTenPlaceBeatsTheMarks() {
        assertEquals(Pick.Rank(5), pick(rank = 5, watched = true, inMyList = true, awards = "Won 2 Oscars"))
    }

    @Test
    fun myListBeatsEndedAndEndedBeatsAwards() {
        assertEquals(Pick.InMyList, pick(series = true, inMyList = true, status = "Ended"))
        assertEquals(Pick.Ended(false), pick(series = true, status = "Ended", awards = "Won 4 Primetime Emmys"))
    }

    @Test
    fun anOldShowWithAnEpisodeLongAgoFallsThroughToItsMarks() {
        assertEquals(Pick.Watched, pick(series = true, last = now - 90 * DAY_MS, watched = true))
    }

    // ── Days ──

    @Test
    fun dayOffsetsFollowTheLocalCalendarNotTwentyFourHours() {
        val zone = ZoneId.of("Asia/Riyadh")
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
        val lateEvening = at(2026, 10, 30, 23, 30)
        // An hour later is tomorrow; most of a day earlier is still today.
        assertEquals(1L, TvCallouts.dayOffset(at(2026, 10, 31, 0, 30), lateEvening, zone))
        assertEquals(0L, TvCallouts.dayOffset(at(2026, 10, 30, 0, 5), lateEvening, zone))
        assertEquals(-1L, TvCallouts.dayOffset(at(2026, 10, 29, 23, 59), lateEvening, zone))
        assertEquals(8L, TvCallouts.dayOffset(at(2026, 11, 7, 12, 0), lateEvening, zone))
    }

    @Test
    fun aShowIsASeriesRowOrAStremioSeriesKey() {
        fun row(url: String, kind: String) = ChannelEntity(playlistId = 1, position = 0, name = "x", groupTitle = "", url = url, kind = kind)
        assertTrue(TvCallouts.isSeries(row("", Kind.SERIES)))
        assertTrue(TvCallouts.isSeries(row("stremio:series:tt0944947", Kind.MOVIE)))
        assertFalse(TvCallouts.isSeries(row("stremio:movie:tt1375666", Kind.MOVIE)))
        assertFalse(TvCallouts.isSeries(row("http://host/movie/u/p/1.mkv", Kind.MOVIE)))
    }
}

/** R3-12 (T8): the genre grid's orders, which catalog gives Popular, Top rated and New (TvGenreGrid). */
class TvGenreGridTest {

    private val cinemetaGenres = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Drama", "Sci-Fi", "Thriller")
    private val years = listOf("2026", "2025", "2024")

    private fun genre(options: List<String>, required: Boolean = false) = ExtraDef("genre", required, options)
    private val skip = ExtraDef("skip", false, emptyList())

    /** Cinemeta's movie catalogs as Discover sees them: Popular, New (a year list) and Featured. */
    private val cinemeta = listOf(
        TvGenreGrid.Catalog("top", "Popular", listOf(genre(cinemetaGenres), skip)),
        TvGenreGrid.Catalog("year", "New", listOf(genre(years, required = true), skip), defaults = mapOf("genre" to "2026")),
        TvGenreGrid.Catalog("imdbRating", "Featured", listOf(genre(cinemetaGenres), skip)),
    )

    @Test
    fun catalogsTellTheirOrderByIdAndName() {
        assertEquals(TvGenreGrid.Order.POPULAR, TvGenreGrid.orderOf("top", "Popular"))
        assertEquals(TvGenreGrid.Order.TOP_RATED, TvGenreGrid.orderOf("imdbRating", "Featured"))
        assertEquals(TvGenreGrid.Order.NEW, TvGenreGrid.orderOf("year", "New"))
        assertEquals(TvGenreGrid.Order.POPULAR, TvGenreGrid.orderOf("tmdb.top", "Popular"))
        assertEquals(TvGenreGrid.Order.TOP_RATED, TvGenreGrid.orderOf("tmdb.top_rated", "Top Rated"))
        assertEquals(TvGenreGrid.Order.NEW, TvGenreGrid.orderOf("latest_movies", "Latest"))
        assertNull(TvGenreGrid.orderOf("tmdb.trending", "Trending"))
        assertNull(TvGenreGrid.orderOf("anime", "Anime"))
        // "news" isn't "new".
        assertNull(TvGenreGrid.orderOf("world_news", "World News"))
    }

    @Test
    fun aGenreGetsPopularAndTopRatedFromCinemetaButNoYearList() {
        val picks = TvGenreGrid.picks(cinemeta, "Sci-Fi")
        assertEquals(listOf(TvGenreGrid.Order.POPULAR, TvGenreGrid.Order.TOP_RATED), picks.keys.toList())
        assertEquals(TvGenreGrid.Pick(0, mapOf("genre" to "Sci-Fi"), "Sci-Fi"), picks[TvGenreGrid.Order.POPULAR])
        assertEquals(2, picks.getValue(TvGenreGrid.Order.TOP_RATED).index)
    }

    @Test
    fun anotherAddonsSpellingFindsTheCatalogsOwn() {
        // A title page's TMDB genre opens Cinemeta's "Sci-Fi".
        val picks = TvGenreGrid.picks(cinemeta, "Science Fiction")
        assertEquals("Sci-Fi", picks.getValue(TvGenreGrid.Order.POPULAR).recheck)
        assertEquals(mapOf("genre" to "Sci-Fi"), picks.getValue(TvGenreGrid.Order.POPULAR).extras)
    }

    @Test
    fun aGenreNoCatalogListsHasNoOrders() {
        assertTrue(TvGenreGrid.picks(cinemeta, "Reality-TV").isEmpty())
    }

    @Test
    fun allGenresTakesEveryOrderWithItsDefaults() {
        val picks = TvGenreGrid.picks(cinemeta, null)
        assertEquals(listOf(TvGenreGrid.Order.POPULAR, TvGenreGrid.Order.TOP_RATED, TvGenreGrid.Order.NEW), picks.keys.toList())
        // Cinemeta's New is this year's titles.
        assertEquals(mapOf("genre" to "2026"), picks.getValue(TvGenreGrid.Order.NEW).extras)
        assertNull(picks.getValue(TvGenreGrid.Order.POPULAR).recheck)
    }

    @Test
    fun theFirstCatalogOfAnOrderThatKnowsTheGenreWins() {
        val catalogs = listOf(
            TvGenreGrid.Catalog("popular_anime", "Popular Anime", listOf(genre(listOf("Shounen", "Mecha")))),
            TvGenreGrid.Catalog("top", "Popular", listOf(genre(cinemetaGenres))),
            TvGenreGrid.Catalog("new_releases", "New releases", listOf(genre(cinemetaGenres))),
        )
        val picks = TvGenreGrid.picks(catalogs, "Crime")
        assertEquals(1, picks.getValue(TvGenreGrid.Order.POPULAR).index)
        assertEquals(2, picks.getValue(TvGenreGrid.Order.NEW).index)
    }

    @Test
    fun aCatalogThatNeedsSomethingElseWithoutADefaultIsLeftOut() {
        val catalogs = listOf(
            TvGenreGrid.Catalog("top", "Popular", listOf(genre(cinemetaGenres), ExtraDef("region", true, listOf("US", "UK")))),
        )
        assertTrue(TvGenreGrid.picks(catalogs, "Drama").isEmpty())
        val withDefault = listOf(catalogs[0].copy(defaults = mapOf("region" to "US")))
        assertEquals(mapOf("region" to "US", "genre" to "Drama"), TvGenreGrid.picks(withDefault, "Drama").getValue(TvGenreGrid.Order.POPULAR).extras)
    }

    @Test
    fun anEmptyListOffersTopRatedThenPopular() {
        val all = setOf(TvGenreGrid.Order.POPULAR, TvGenreGrid.Order.TOP_RATED, TvGenreGrid.Order.NEW)
        assertEquals(TvGenreGrid.Order.TOP_RATED, TvGenreGrid.tryInstead(TvGenreGrid.Order.POPULAR, all))
        assertEquals(TvGenreGrid.Order.POPULAR, TvGenreGrid.tryInstead(TvGenreGrid.Order.TOP_RATED, all))
        assertEquals(TvGenreGrid.Order.NEW, TvGenreGrid.tryInstead(TvGenreGrid.Order.POPULAR, setOf(TvGenreGrid.Order.POPULAR, TvGenreGrid.Order.NEW)))
        assertNull(TvGenreGrid.tryInstead(TvGenreGrid.Order.POPULAR, setOf(TvGenreGrid.Order.POPULAR)))
    }
}
