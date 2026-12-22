package com.fahadali.lumora.ui.home

import com.fahadali.lumora.ui.home.RowTitles.Heading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home's row headers (docs/DESIGN_CINEMATIC.md 5.2): the title / subtitle table, the catalog-name
 * split, the one featured row, the Continue-watching time chip and the time-left copy.
 */
class RowTitlesTest {

    private val words = RowTitles.Words(
        kinds = listOf("Movies", "Series", "Live TV"),
        liveTv = "Live TV",
        continueWatching = "Pick up where you left off",
        because = "Similar stories, cast and kind",
        top10 = "Most popular right now",
        newThisWeek = "Added this week",
        newRecently = "Recently added",
        titles = { n -> if (n == 1) "1 title" else "$n titles" },
        becauseYouWatched = { t -> "Because you watched $t" },
        pair = { a, b -> "$a · $b" },
        editorial = { _, kind -> kind.orEmpty() },
    )

    /** The same table in Arabic: the kind labels and the joiner are the app's own words. */
    private val arabic = RowTitles.Words(
        kinds = listOf("أفلام", "مسلسلات", "بث مباشر"),
        liveTv = "بث مباشر",
        continueWatching = "تابع من حيث توقفت",
        because = "قصص وطاقم ونوع مشابه",
        top10 = "الأكثر شعبية الآن",
        newThisWeek = "أضيف هذا الأسبوع",
        newRecently = "أضيف مؤخراً",
        titles = { n -> "$n عناوين" },
        becauseYouWatched = { t -> "لأنك شاهدت $t" },
        pair = { a, b -> "$a · $b" },
        editorial = { _, kind -> kind.orEmpty() },
    )

    // ── Catalog rows ──

    @Test fun providerPrefixAndKindGoToTheSubtitle() {
        assertEquals(Heading("Top Rated", "Series · TMDB"), RowTitles.catalog("TMDB Top Rated · Series", words))
    }

    @Test fun noKnownProviderTakesTheAddonsName() {
        assertEquals(Heading("Popular", "Movies · Cinemeta"), RowTitles.catalog("Popular · Movies", words, addon = "Cinemeta"))
    }

    @Test fun noProviderAndNoAddonLeavesTheKindAlone() {
        assertEquals(Heading("Popular", "Movies"), RowTitles.catalog("Popular · Movies", words))
    }

    @Test fun aProviderBeatsTheAddonsName() {
        assertEquals(
            Heading("Trending", "Series · Trakt"),
            RowTitles.catalog("Trakt Trending · Series", words, addon = "Trakt Lists Addon"),
        )
    }

    @Test fun theAddonInBracketsGoesToTheSubtitle() {
        // Two addons with a "Popular": the import says which is which in brackets.
        assertEquals(Heading("Popular", "Movies · Cinemeta"), RowTitles.catalog("Popular (Cinemeta) · Movies", words, addon = "Cinemeta"))
        assertEquals(
            Heading("Popular", "Series · TMDB"),
            RowTitles.catalog("Popular (TMDB) · Series", words, addon = "The Movie Database Addon"),
        )
    }

    @Test fun otherBracketsStayInTheTitle() {
        assertEquals(Heading("Best of (2024)", "Movies"), RowTitles.catalog("Best of (2024) · Movies", words))
    }

    @Test fun theAddonsCasingIsKeptAndTheBrandIsSpelledItsWay() {
        assertEquals(Heading("popular", "Movies · TMDB"), RowTitles.catalog("tmdb popular · Movies", words))
        assertEquals(Heading("Schedule", "Series · TVmaze"), RowTitles.catalog("TVMAZE Schedule · Series", words))
    }

    @Test fun separatorsAfterTheProviderGoToo() {
        assertEquals(Heading("Popular", "TMDB"), RowTitles.catalog("TMDB - Popular", words))
        assertEquals(Heading("Trending", "Trakt"), RowTitles.catalog("Trakt: Trending", words))
        assertEquals(Heading("Top Airing", "Series · MAL"), RowTitles.catalog("MAL | Top Airing · Series", words))
    }

    @Test fun onlyAWholeWordIsAProvider() {
        assertEquals(Heading("Malcolm Picks", "Movies"), RowTitles.catalog("Malcolm Picks · Movies", words))
        assertEquals(Heading("IMDb's Best", null), RowTitles.catalog("IMDb's Best", words))
        assertEquals(Heading("Kitsunebi", null), RowTitles.catalog("Kitsunebi", words))
    }

    @Test fun aNameThatIsOnlyAProviderStaysTheTitle() {
        assertEquals(Heading("TMDB", "Movies"), RowTitles.catalog("TMDB · Movies", words))
        assertEquals(Heading("Trakt", null), RowTitles.catalog("Trakt", words))
        // The addon's name isn't repeated under a title that is that name.
        assertEquals(Heading("Cinemeta", "Movies"), RowTitles.catalog("Cinemeta · Movies", words, addon = "Cinemeta"))
    }

    @Test fun onTheTabsTheNameHasNoKind() {
        // The Movies / Series tabs title catalogs by their name alone.
        assertEquals(Heading("Top Rated", "TMDB"), RowTitles.catalog("TMDB Top Rated", words))
        assertEquals(Heading("Popular", "Cinemeta"), RowTitles.catalog("Popular", words, addon = "Cinemeta"))
        assertEquals(Heading("EN | Action", null), RowTitles.catalog("EN | Action", words))
    }

    @Test fun genreAndLiveRows() {
        assertEquals(Heading("Popular in Sci-Fi", "Movies"), RowTitles.catalog("Popular in Sci-Fi · Movies", words))
        assertEquals(Heading("Sky News", "Live TV"), RowTitles.catalog("Sky News · Live TV", words))
    }

    @Test fun arabicNamesKeepTheirTextAndTheKindSplitsOff() {
        assertEquals(Heading("الأكثر شعبية", "أفلام"), RowTitles.catalog("الأكثر شعبية · أفلام", arabic))
        assertEquals(Heading("الأعلى تقييماً", "مسلسلات · TMDB"), RowTitles.catalog("TMDB الأعلى تقييماً · مسلسلات", arabic))
        assertEquals(Heading("الجزيرة", "بث مباشر"), RowTitles.catalog("الجزيرة · بث مباشر", arabic, addon = null))
    }

    @Test fun anEmptyNameStaysEmpty() {
        assertEquals(Heading("", null), RowTitles.catalog("", words))
        assertEquals("   ", RowTitles.catalog("   ", words, addon = "Cinemeta").title)
        assertNull(RowTitles.catalog("   ", words, addon = "Cinemeta").subtitle)
    }

    @Test fun theTitleIsNeverEmptyWhenTheNameWasnt() {
        val names = listOf(
            "TMDB Top Rated · Series", "TMDB · Movies", "TMDB", "(Cinemeta)", "Popular (Cinemeta)", "· Movies",
            "Movies", "MAL", "TMDB -", "Trakt: ", "x · Live TV",
        )
        for (n in names) {
            val h = RowTitles.catalog(n, words, addon = "Cinemeta")
            assertTrue("\"$n\" gave an empty title", h.title.isNotBlank())
        }
    }

    // ── Fixed rows ──

    @Test fun onlyRowsThatExplainThemselvesHaveASubtitle() {
        // One system (docs/DESIGN_ONE_SYSTEM.md 3): the fixed rows are their title alone.
        assertEquals(Heading("Continue watching", null), RowTitles.continueWatching("Continue watching", words))
        assertEquals(Heading("Because you watched Dune", "Similar stories, cast and kind"), RowTitles.because("Because you watched Dune", words))
        assertEquals(Heading("Top 10 movies", null), RowTitles.top10("Top 10 movies", words))
        assertEquals(Heading("Favorite channels", null), RowTitles.channels("Favorite channels", words))
        assertEquals(Heading("Popular", null), RowTitles.plain(RowTitles.catalog("Popular · Movies", words, addon = "Cinemeta")))
    }

    @Test fun becauseTitledByMood() {
        assertEquals(
            Heading("More tense thrillers like Sicario", "Similar stories, cast and kind"),
            RowTitles.because("Because you watched Sicario", words, moodTitle = "More tense thrillers like Sicario"),
        )
        // No phrase for the seed's genres (or a blank one): today's title.
        assertEquals(
            Heading("Because you watched Sicario", "Similar stories, cast and kind"),
            RowTitles.because("Because you watched Sicario", words, moodTitle = null),
        )
        assertEquals(
            Heading("Because you watched Sicario", "Similar stories, cast and kind"),
            RowTitles.because("Because you watched Sicario", words, moodTitle = "  "),
        )
    }

    @Test fun myListIsItsTitleAlone() {
        assertEquals(Heading("My List", null), RowTitles.myList("My List", 12, words))
        assertEquals(Heading("My List", null), RowTitles.myList("My List", 1, words))
        assertEquals(Heading("My List", null), RowTitles.myList("My List", 0, words))
        assertEquals(Heading("My List", null), RowTitles.myList("My List", null, words))
    }

    @Test fun newRowsAreTheirTitleAlone() {
        assertEquals(Heading("New movies", null), RowTitles.newTitles("New movies", allThisWeek = true, words))
        assertEquals(Heading("New series", null), RowTitles.newTitles("New series", allThisWeek = false, words))
    }

    @Test fun topRatedIsItsTitleAlone() {
        assertEquals(Heading("Top rated movies", null), RowTitles.topRated("Top rated movies", " My IPTV "))
        assertEquals(Heading("Top rated", null), RowTitles.topRated("Top rated", "  "))
        assertEquals(Heading("Top rated", null), RowTitles.topRated("Top rated", null))
    }

    @Test fun moreFromSaysWhatItWasPickedFor() {
        assertEquals(
            Heading("More from Action", "Because you watched John Wick"),
            RowTitles.moreFrom("More from Action", "John Wick", words),
        )
        assertEquals(Heading("More from Action", null), RowTitles.moreFrom("More from Action", " ", words))
    }

    // ── The featured row ──

    @Test fun theFirstCatalogAfterTheTop10IsFeatured() {
        // Continue watching, My List, Top 10, channels, catalog, catalog.
        val ranked = listOf(false, false, true, false, false, false)
        val catalog = listOf(false, false, false, false, true, true)
        assertEquals(4, HomeRowLayout.featuredIndex(ranked, catalog))
    }

    @Test fun twoTop10RowsStillFeatureTheFirstCatalogAfterThem() {
        val ranked = listOf(false, true, true, false)
        val catalog = listOf(false, false, false, true)
        assertEquals(3, HomeRowLayout.featuredIndex(ranked, catalog))
    }

    @Test fun withoutATop10TheFirstCatalogIsFeatured() {
        assertEquals(1, HomeRowLayout.featuredIndex(listOf(false, false, false), listOf(false, true, true)))
    }

    @Test fun aTop10MovedToTheEndFallsBackToTheFirstCatalog() {
        assertEquals(1, HomeRowLayout.featuredIndex(listOf(false, false, false, true), listOf(false, true, true, false)))
    }

    @Test fun noCatalogNoFeaturedRow() {
        assertEquals(-1, HomeRowLayout.featuredIndex(listOf(false, true), listOf(false, false)))
        assertEquals(-1, HomeRowLayout.featuredIndex(emptyList(), emptyList()))
    }

    // ── The Continue-watching time chip ──

    @Test fun beingWatchedShowsTheTimeLeft() {
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.TIME, 23), ResumeChip.of(23, newEpisode = false, pillSaysNew = false))
    }

    @Test fun aNewEpisodeBeingWatchedShowsTheTimeBesideThePill() {
        // The NEW EPISODE pill says it already: the chip says the time left instead.
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.TIME, 111), ResumeChip.of(111, newEpisode = true, pillSaysNew = true))
    }

    @Test fun upNextSaysUpNext() {
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.UP_NEXT), ResumeChip.of(null, newEpisode = false, pillSaysNew = false))
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.UP_NEXT), ResumeChip.of(0, newEpisode = false, pillSaysNew = false))
    }

    @Test fun aNewUpNextIsSaidOnce() {
        // The pill says NEW EPISODE: the chip doesn't repeat it.
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.UP_NEXT), ResumeChip.of(null, newEpisode = true, pillSaysNew = true))
        // No pill: the chip carries it, in the accent.
        assertEquals(ResumeChip.Chip(ResumeChip.Kind.NEW_EPISODE), ResumeChip.of(null, newEpisode = true, pillSaysNew = false))
    }

    // ── Time left ──

    @Test fun minutesLeftRoundUpAndNeverSayZero() {
        assertEquals(111, TimeLeft.minutes(durationMs = 120 * 60_000L, positionMs = 9 * 60_000L))
        assertEquals(112, TimeLeft.minutes(durationMs = 120 * 60_000L, positionMs = 9 * 60_000L - 1))
        assertEquals(1, TimeLeft.minutes(durationMs = 10_000L, positionMs = 9_500L))
        assertNull(TimeLeft.minutes(durationMs = 10_000L, positionMs = 10_000L))
        assertNull(TimeLeft.minutes(durationMs = 0L, positionMs = 0L))
        assertNull(TimeLeft.minutes(durationMs = -1L, positionMs = 0L))
        assertEquals(2, TimeLeft.minutes(durationMs = 90_000L, positionMs = -5L))
    }

    @Test fun hoursFromAnHourUp() {
        assertEquals(0 to 23, TimeLeft.split(23))
        assertEquals(0 to 59, TimeLeft.split(59))
        assertEquals(1 to 0, TimeLeft.split(60))
        assertEquals(1 to 51, TimeLeft.split(111))
        assertEquals(2 to 0, TimeLeft.split(120))
        assertEquals(0 to 0, TimeLeft.split(-3))
    }

    @Test fun shortTimeLeft() {
        assertEquals("23m", TimeLeft.short(23))
        assertEquals("1h 51m", TimeLeft.short(111))
        assertEquals("2h", TimeLeft.short(120))
    }

    // ── R3-03: a catalog that couldn't update (R1-10, B8) ──

    private fun stale(h: Heading) = RowTitles.stale(h, withLine = { "Couldn't update · $it" }, alone = "Couldn't update")

    @Test fun aStaleCatalogSaysSoBeforeItsLine() {
        val h = RowTitles.catalog("Popular · Movies", words, addon = "Cinemeta")
        assertEquals(Heading("Popular", "Couldn't update · Movies · Cinemeta"), stale(h))
    }

    @Test fun aStaleCatalogWithNoLineSaysItAlone() {
        assertEquals(Heading("Popular", "Couldn't update"), stale(Heading("Popular", null)))
        assertEquals(Heading("Popular", "Couldn't update"), stale(Heading("Popular", " ")))
    }

    @Test fun aStaleTop10KeepsItsTitle() {
        val h = RowTitles.top10("Top 10 movies", words)
        assertEquals(Heading("Top 10 movies", "Couldn't update"), stale(h))
    }

    // ── R3-03: one Top 10 per page (docs 5.2) ──

    @Test fun homeRanksMoviesWhenItCan() {
        assertEquals("movie", HomeRowLayout.top10Kind(null, setOf("movie", "series")))
        assertEquals("movie", HomeRowLayout.top10Kind(null, setOf("movie")))
    }

    @Test fun homeRanksSeriesWithoutAMovieChart() {
        assertEquals("series", HomeRowLayout.top10Kind(null, setOf("series")))
        assertNull(HomeRowLayout.top10Kind(null, emptySet()))
    }

    @Test fun eachTabRanksItsOwnKind() {
        assertEquals("movie", HomeRowLayout.top10Kind("movie", setOf("movie", "series")))
        assertEquals("series", HomeRowLayout.top10Kind("series", setOf("movie", "series")))
        assertNull("the Series tab never ranks films", HomeRowLayout.top10Kind("series", setOf("movie")))
    }

    // ── R3-03: the first row 24dp under the hero (docs 3.2, 14.6, 4) ──

    @Test fun theFirstHeaderTextStarts24UnderTheHero() {
        // A title and a subtitle (24 + 2 + 18 = 44 of the 48dp header): 2dp above the text.
        assertEquals(22f, HomeRowLayout.firstGap(textGap = 24f, headerMin = 48f, block = 44f), 0.001f)
        // The title alone (24 of 48): 12dp above it.
        assertEquals(12f, HomeRowLayout.firstGap(textGap = 24f, headerMin = 48f, block = 24f), 0.001f)
    }

    @Test fun aBigFontFillsTheHeaderAndTheGapIsWhole() {
        assertEquals(24f, HomeRowLayout.firstGap(textGap = 24f, headerMin = 48f, block = 48f), 0.001f)
        assertEquals(24f, HomeRowLayout.firstGap(textGap = 24f, headerMin = 48f, block = 62f), 0.001f)
        assertEquals("never negative", 0f, HomeRowLayout.firstGap(textGap = 4f, headerMin = 48f, block = 10f), 0.001f)
    }

    @Test fun theChipSaysTheSameMinutesAsTheHero() {
        // TimeLeft.split is CineCopy's: 111 minutes is 1h 51m on the chip and in the hero alike.
        assertEquals(com.fahadali.lumora.ui.cine.CineCopy.parts(111 * 60_000L), TimeLeft.split(111))
        assertEquals(com.fahadali.lumora.ui.cine.CineCopy.parts(23 * 60_000L), TimeLeft.split(23))
    }

    @Test fun aKindInsideALineKeepsItsCapitalInGermanOnly() {
        assertEquals("movies", RowTitles.midLine("Movies", java.util.Locale.ENGLISH))
        assertEquals("Filme", RowTitles.midLine("Filme", java.util.Locale.GERMAN))
        // Turkish has two i's: the language decides, not English.
        assertEquals("ilk", RowTitles.midLine("İlk", java.util.Locale.forLanguageTag("tr")))
    }
}
