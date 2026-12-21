package com.fahadali.lumora.ui.library

import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.cine.CineSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {

    // ── The column and the tile sizes ──

    @Test fun phoneUsesTheWholeWidth() {
        assertEquals(384, LibraryRules.columnDp(384))
        assertEquals(599, LibraryRules.columnDp(599))
        assertEquals(0, LibraryRules.sideDp(384))
    }

    @Test fun unfoldedIsACentredColumnCappedAt840() {
        assertEquals(644, LibraryRules.columnDp(644))
        assertEquals(840, LibraryRules.columnDp(1000))
        assertEquals(80, LibraryRules.sideDp(1000))
        assertEquals(0, LibraryRules.sideDp(700))
    }

    // Lumora Cinematic (D-06): the kit's sizes (CineSizes, docs 4.5): w = (column - inset) / visible - 8.

    @Test fun theGapIsTheKitsEight() {
        assertEquals(8, LibraryRules.GAP_DP)
        assertEquals(CineSizes.GAP_DP, LibraryRules.GAP_DP.toFloat(), 0f)
    }

    @Test fun tilesInViewFollowTheKitOnEveryTier() {
        // Cover / unfolded (the Boolean API) ...
        assertEquals(3.3f, LibraryRules.visibleTiles(LibraryRules.Shape.POSTER, wide = false), 0f)
        assertEquals(5.4f, LibraryRules.visibleTiles(LibraryRules.Shape.POSTER, wide = true), 0f)
        assertEquals(1.45f, LibraryRules.visibleTiles(LibraryRules.Shape.WIDE, wide = false), 0f)
        assertEquals(2.6f, LibraryRules.visibleTiles(LibraryRules.Shape.WIDE, wide = true), 0f)
        assertEquals(2.6f, LibraryRules.visibleTiles(LibraryRules.Shape.LOGO, wide = false), 0f)
        assertEquals(4.4f, LibraryRules.visibleTiles(LibraryRules.Shape.LOGO, wide = true), 0f)
        // ... and by the column, with the large tier (the 840dp column is LARGE).
        assertEquals(3.3f, LibraryRules.visibleTiles(LibraryRules.Shape.POSTER, 384), 0f)
        assertEquals(5.4f, LibraryRules.visibleTiles(LibraryRules.Shape.POSTER, 802), 0f)
        assertEquals(7.2f, LibraryRules.visibleTiles(LibraryRules.Shape.POSTER, 840), 0f)
        assertEquals(3.4f, LibraryRules.visibleTiles(LibraryRules.Shape.WIDE, 840), 0f)
        assertEquals(5.8f, LibraryRules.visibleTiles(LibraryRules.Shape.LOGO, 840), 0f)
    }

    @Test fun coverScreenShowsThreeAndAThirdPostersSoTheRowGoesOn() {
        val inset = 16
        val (w, h) = LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, 384, inset)
        assertEquals(104f, w, 0.5f)
        assertEquals(1.5f, h / w, 0.001f)
        val step = w + LibraryRules.GAP_DP
        val room = 384 - inset
        // Three whole posters fit, the fourth is cut: the row visibly goes on (never 3 exactly).
        assertTrue(3 * step < room)
        assertTrue(4 * step > room)
        assertEquals(3.3f, room / step, 0.01f)
    }

    @Test fun wideCardsAre16by9AndAboutOneAndAHalfPerScreen() {
        val (w, h) = LibraryRules.tileSizeDp(LibraryRules.Shape.WIDE, 384, 16)
        assertEquals(246f, w, 0.5f)
        assertEquals(138f, h, 0.5f)
        assertEquals(9f / 16f, h / w, 0.001f)
        val step = w + LibraryRules.GAP_DP
        assertTrue(step < 368 && 2 * step > 368)
        assertEquals(1.45f, 368 / step, 0.01f)
    }

    @Test fun logoPlatesAreComputedNotFixed() {
        val (w, h) = LibraryRules.tileSizeDp(LibraryRules.Shape.LOGO, 384, 16)
        assertEquals(134f, w, 0.5f)
        assertEquals(0.625f, h / w, 0.001f)
    }

    @Test fun sizesAreTheKitsOnTheFold() {
        for (shape in LibraryRules.Shape.values()) {
            for ((width, inset) in listOf(384 to 16, 802 to 24)) {
                val kit = CineSizes.tile(LibraryRules.tile(shape), width, inset)
                val (w, h) = LibraryRules.tileSizeDp(shape, width, inset)
                assertEquals("$shape at $width", kit.w, w, 0.01f)
                assertEquals("$shape at $width", kit.h, h, 0.01f)
            }
        }
        // Unfolded: 136 x 204 posters, 291 x 164 wide cards.
        assertEquals(136f, LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, 802, 24).first, 0.5f)
        assertEquals(291f, LibraryRules.tileSizeDp(LibraryRules.Shape.WIDE, 802, 24).first, 0.5f)
    }

    @Test fun unfoldedSizesComeFromTheCappedColumnNotTheScreen() {
        val capped = LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, LibraryRules.columnDp(1200), 32)
        val atCap = LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, 840, 32)
        assertEquals(atCap, capped)
        // 7.2 posters in the 840dp column (the large tier).
        assertEquals(7.2f, (840 - 32) / (capped.first + LibraryRules.GAP_DP), 0.01f)
    }

    @Test fun tilesNeverShrinkBelowTheMinimum() {
        val (w, h) = LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, 120, 16)
        assertEquals(LibraryRules.MIN_TILE_DP, w, 0.001f)
        assertEquals(LibraryRules.MIN_TILE_DP * 1.5f, h, 0.001f)
    }

    @Test fun theContinueCardIsFullWidthOnTheCoverAndCappedUnfolded() {
        val (w, h) = LibraryRules.cardSizeDp(384, 16)
        assertEquals(352f, w, 0.01f)
        assertEquals(198f, h, 0.01f)
        val (uw, uh) = LibraryRules.cardSizeDp(802, 24)
        assertEquals(560f, uw, 0.01f)
        assertEquals(315f, uh, 0.01f)
        // A tablet: the 840dp column, still at most 560dp.
        assertEquals(560f, LibraryRules.cardSizeDp(LibraryRules.columnDp(1200), 32).first, 0.01f)
    }

    // ── Sections ──

    @Test fun stremioOrderStartsWithTheContinueCardThenDownloadsThenNewEpisodesAndHasNoTvTools() {
        val order = LibraryRules.order(stremio = true)
        assertEquals(
            listOf(
                LibraryRules.Section.CARD, LibraryRules.Section.DOWNLOADS,
                LibraryRules.Section.CONTINUE, LibraryRules.Section.NEW,
                LibraryRules.Section.MY_LIST, LibraryRules.Section.COMING_UP, LibraryRules.Section.WATCHED,
            ),
            order.take(7),
        )
        assertFalse(LibraryRules.Section.TOOLS in order)
        assertFalse(LibraryRules.Section.RECENT in order)
    }

    @Test fun iptvOrderHasTheCardThenDownloadsThenChannelsAndEndsWithTheTools() {
        val order = LibraryRules.order(stremio = false)
        assertEquals("carrying on first (the owner, 2026-12-22)", LibraryRules.Section.CARD, order.first())
        assertEquals("downloads right under it", LibraryRules.Section.DOWNLOADS, order[1])
        assertEquals(LibraryRules.Section.CONTINUE, order[2])
        assertEquals(LibraryRules.Section.FAV_CHANNELS, order[3])
        assertEquals(LibraryRules.Section.TOOLS, order.last())
        assertFalse(LibraryRules.Section.NEW in order)
        assertFalse(LibraryRules.Section.COMING_UP in order)
    }

    @Test fun theCardAloneIsALibrary() {
        assertTrue(LibraryRules.hasContent(listOf(LibraryRules.Section.CARD, LibraryRules.Section.TOOLS)))
    }

    @Test fun theToolsAloneAreAnEmptyLibrary() {
        assertFalse(LibraryRules.hasContent(emptyList()))
        assertFalse(LibraryRules.hasContent(listOf(LibraryRules.Section.TOOLS)))
        // W6-DLVISIBLE: Downloads is always there (its "nothing yet" line too): with no download it
        // makes no library by itself...
        assertFalse(LibraryRules.hasContent(listOf(LibraryRules.Section.TOOLS, LibraryRules.Section.DOWNLOADS)))
        assertFalse(LibraryRules.hasContent(listOf(LibraryRules.Section.TOOLS, LibraryRules.Section.DOWNLOADS), hasDownloads = false))
        assertTrue(LibraryRules.hasContent(listOf(LibraryRules.Section.WATCHED)))
    }

    @Test fun downloadsAloneAreALibrary() {
        // ...but a profile with downloads and nothing else has a library (no "Your library is
        // empty" under its own Downloads rows), as when the Downloads card counted.
        assertTrue(LibraryRules.hasContent(listOf(LibraryRules.Section.DOWNLOADS), hasDownloads = true))
        assertTrue(LibraryRules.hasContent(listOf(LibraryRules.Section.DOWNLOADS, LibraryRules.Section.TOOLS), hasDownloads = true))
        assertFalse("downloads but no Downloads section: nothing shown of them", LibraryRules.hasContent(listOf(LibraryRules.Section.TOOLS), hasDownloads = true))
    }

    // ── New episodes and Coming up ──

    private fun ep(show: String, season: Int, episode: Int, released: Long) = FeedEpisode(
        showKey = "stremio:series:$show", showName = show, poster = null, logo = null,
        season = season, episode = episode, title = "E$episode", still = null,
        releasedMs = released, videoId = "$show:$season:$episode",
    )

    @Test fun oneNewEpisodesCardPerShowWithItsFirstEpisodeAndCount() {
        val bear = listOf(ep("tt1", 2, 7, 10), ep("tt1", 2, 8, 20))
        val horses = listOf(ep("tt2", 4, 1, 30))
        val cards = LibraryRules.newEpisodeCards(linkedMapOf("stremio:series:tt2" to horses, "stremio:series:tt1" to bear))
        // The feed's order (the show with the newest episode first) is kept.
        assertEquals(listOf("tt2:4:1" to 1, "tt1:2:7" to 2), cards.map { it.first.videoId to it.second })
    }

    @Test fun newEpisodesCardsAreCapped() {
        val many = (1..30).associate { "stremio:series:tt$it" to listOf(ep("tt$it", 1, 1, it.toLong())) }
        assertEquals(LibraryRules.NEW_MAX, LibraryRules.newEpisodeCards(many).size)
        assertEquals(3, LibraryRules.newEpisodeCards(many, max = 3).size)
    }

    @Test fun comingUpIsSoonestFirstOnePerShowFromToday() {
        val today = 1_000_000L
        val list = listOf(
            ep("tt1", 5, 2, today + 300),
            ep("tt1", 5, 1, today + 200), // tt1's next one
            ep("tt2", 1, 1, today + 100),
            ep("tt3", 2, 4, today - 50), // yesterday: the calendar's, not this row's
        )
        val up = LibraryRules.comingUp(list, notBeforeMs = today)
        assertEquals(listOf("tt2:1:1", "tt1:5:1"), up.map { it.videoId })
    }

    @Test fun comingUpLeavesOutWhatIsAlreadyANewEpisode() {
        val today = 0L
        val out = ep("tt1", 3, 1, 10)
        val next = ep("tt2", 1, 1, 20)
        val up = LibraryRules.comingUp(listOf(out, next), today, exclude = setOf(out.episodeKey))
        assertEquals(listOf(next), up)
    }

    @Test fun comingUpTakesAtMostEight() {
        val list = (1..20).map { ep("tt$it", 1, 1, it * 10L) }
        val up = LibraryRules.comingUp(list, 0L)
        assertEquals(LibraryRules.COMING_UP_MAX, up.size)
        assertEquals("tt1:1:1", up.first().videoId)
    }

    @Test fun sameDaySameShowIsOrderedBySeasonAndEpisode() {
        val list = listOf(ep("tt1", 2, 3, 100), ep("tt1", 2, 1, 100), ep("tt1", 2, 2, 100))
        assertEquals("tt1:2:1", LibraryRules.comingUp(list, 0L).single().videoId)
    }

    // ── Row subtitles ──

    @Test fun newEpisodesCountEveryEpisodeAndKnowWhetherAllAreFromThisWeek() {
        val weekStart = 1_000L
        val fresh = mapOf(
            "stremio:series:tt1" to listOf(ep("tt1", 2, 7, 1_500), ep("tt1", 2, 8, 2_000)),
            "stremio:series:tt2" to listOf(ep("tt2", 1, 1, 1_000)),
        )
        val all = LibraryRules.newCount(fresh, weekStart)
        assertEquals(3, all.total)
        assertTrue("3 new this week", all.allThisWeek)

        val older = fresh + ("stremio:series:tt3" to listOf(ep("tt3", 4, 2, 999)))
        val some = LibraryRules.newCount(older, weekStart)
        assertEquals(4, some.total)
        assertEquals(3, some.thisWeek)
        assertFalse("4 new episodes", some.allThisWeek)

        assertFalse(LibraryRules.newCount(emptyMap(), weekStart).allThisWeek)
    }

    @Test fun comingUpSaysNextSevenDaysOnlyWhenAllOfItIsWithinTheWeek() {
        val today = 10 * LibraryRules.DAY_MS
        val lastDay = today + 7 * LibraryRules.DAY_MS - 1
        assertTrue(LibraryRules.comingUpWithinWeek(listOf(ep("tt1", 1, 1, today), ep("tt2", 1, 1, lastDay)), today))
        assertFalse(LibraryRules.comingUpWithinWeek(listOf(ep("tt1", 1, 1, today + 7 * LibraryRules.DAY_MS)), today))
    }

    // ── The Continue card ──

    private fun resume(url: String, pos: Long, dur: Long, title: String? = null, subtitle: String? = null) =
        WatchProgressEntity(url = url, positionMs = pos, durationMs = dur, title = title, subtitle = subtitle)

    @Test fun aTitleBeingWatchedIsContinueWithTheTimeLeft() {
        val film = resume("stremio:movie:tt0111161", pos = 9 * 60_000L, dur = 120 * 60_000L, title = "Heat")
        assertEquals(LibraryRules.CardLead.CONTINUE, LibraryRules.cardLead(film, null))
        // R3-03: the time left goes to the phone's one copy (CineCopy) as ms: "1h 51m left".
        assertEquals(111 * 60_000L, LibraryRules.leftMs(film))
        assertEquals(1 to 51, CineCopy.parts(LibraryRules.leftMs(film)!!))
        // A few seconds left is still a minute ("1m left").
        val nearlyDone = resume("stremio:movie:tt1", pos = 119_990, dur = 120_000)
        assertEquals(10L, LibraryRules.leftMs(nearlyDone))
        assertEquals(0 to 1, CineCopy.parts(LibraryRules.leftMs(nearlyDone)!!))
        // A position past the end (a stale length) never goes negative.
        assertEquals(0L, LibraryRules.leftMs(resume("stremio:movie:tt1", pos = 130_000, dur = 120_000)))
    }

    @Test fun anEpisodeStartedThatIsNewIsStillContinue() {
        val p = resume("stremio:series:tt1:2:9", pos = 60_000, dur = 3_000_000)
        assertEquals(LibraryRules.CardLead.CONTINUE, LibraryRules.cardLead(p, listOf(ep("tt1", 2, 9, 0))))
    }

    @Test fun upNextIsNewEpisodeOnlyWhenItIsOneOfTheShowsNewOnes() {
        val upNext = resume("stremio:series:tt1:2:9", pos = 0, dur = 0)
        assertNull(LibraryRules.leftMs(upNext))
        assertEquals(LibraryRules.CardLead.UP_NEXT, LibraryRules.cardLead(upNext, null))
        assertEquals(LibraryRules.CardLead.NEW_EPISODE, LibraryRules.cardLead(upNext, listOf(ep("tt1", 2, 9, 0), ep("tt1", 2, 10, 0))))
        // The show has new episodes, but its Up next is an older one: the chip names what it plays.
        assertEquals(LibraryRules.CardLead.UP_NEXT, LibraryRules.cardLead(upNext, listOf(ep("tt1", 2, 11, 0))))
    }

    @Test fun anEpisodesOwnTitleComesFromItsLabel() {
        assertEquals("The Winter Line", LibraryRules.episodeTitle(resume("stremio:series:tt1:2:8", 1, 2, "8. The Winter Line", "The Show · Season 2")))
        assertEquals("The Ride", LibraryRules.episodeTitle(resume("http://provider.example/series/u/p/9001.mkv", 1, 2, "3. The Ride", "Some Show · Season 2")))
        // Labels with no title of their own.
        assertNull(LibraryRules.episodeTitle(resume("http://provider.example/series/u/p/9001.mkv", 1, 2, "S1 · E4", "Some Show · Season 1")))
        assertNull(LibraryRules.episodeTitle(resume("stremio:series:tt1:2:8", 1, 2, "8. E8")))
        assertNull(LibraryRules.episodeTitle(resume("stremio:series:tt1:2:8", 1, 2, "8. Episode 8")))
        assertNull(LibraryRules.episodeTitle(resume("stremio:series:tt1:2:8", 1, 2, null)))
        assertNull("the show's name again", LibraryRules.episodeTitle(resume("stremio:series:tt1:2:8", 1, 2, "The Show", "The Show · Season 2")))
        // A film has no episode title.
        assertNull(LibraryRules.episodeTitle(resume("stremio:movie:tt0111161", 1, 2, "8. Heat")))
    }

    // ── My List ──

    @Test fun myListKeepsTheChipAskedForWhileItHasTitles() {
        assertEquals(Kind.SERIES, LibraryRules.myListKind(Kind.SERIES, hasMovies = true, hasSeries = true))
        assertEquals(Kind.MOVIE, LibraryRules.myListKind(Kind.MOVIE, hasMovies = true, hasSeries = true))
    }

    @Test fun myListFallsBackToTheKindThatHasTitles() {
        assertEquals(Kind.MOVIE, LibraryRules.myListKind(null, hasMovies = true, hasSeries = true))
        assertEquals(Kind.MOVIE, LibraryRules.myListKind(Kind.SERIES, hasMovies = true, hasSeries = false))
        assertEquals(Kind.SERIES, LibraryRules.myListKind(Kind.MOVIE, hasMovies = false, hasSeries = true))
        assertNull(LibraryRules.myListKind(Kind.MOVIE, hasMovies = false, hasSeries = false))
    }

    // ── Watched ──

    @Test fun watchedIsNewestFinishFirstAndCapped() {
        val entries = listOf(
            HistoryEntry("a", "A", null, Kind.MOVIE, null, 10),
            HistoryEntry("b", "B", null, Kind.SERIES, "S1 · E2", 30),
            HistoryEntry("c", "C", null, Kind.MOVIE, null, 20),
        )
        assertEquals(listOf("b", "c", "a"), LibraryRules.watched(entries).map { it.key })
        assertEquals(listOf("b"), LibraryRules.watched(entries, max = 1).map { it.key })
        val many = (1..40).map { HistoryEntry("k$it", "T$it", null, Kind.MOVIE, null, it.toLong()) }
        assertEquals(LibraryRules.WATCHED_MAX, LibraryRules.watched(many).size)
    }

    // ── Downloads card ──

    private fun dl(
        id: String,
        state: DownloadItem.State,
        done: Long = 0,
        total: Long = 0,
        poster: String? = null,
        at: Long = 0,
    ) = DownloadItem(
        id = id, title = id, subtitle = null, poster = poster, url = "https://example.com/$id",
        total = total, done = done, state = state, createdAt = at,
    )

    @Test fun noDownloadsNoCard() {
        assertNull(LibraryRules.downloads(emptyList()))
    }

    @Test fun runningAndWaitingDownloadsShareOnePercent() {
        val s = LibraryRules.downloads(
            listOf(
                dl("a", DownloadItem.State.RUNNING, done = 50, total = 100),
                dl("b", DownloadItem.State.QUEUED, done = 0, total = 100),
                dl("c", DownloadItem.State.DONE, done = 70, total = 70),
            )
        )!!
        assertEquals(2, s.active)
        assertEquals(25, s.percent)
        assertEquals(1, s.done)
        assertEquals(3, s.total)
    }

    @Test fun unknownSizesSayZeroPercentNotACrash() {
        val s = LibraryRules.downloads(listOf(dl("a", DownloadItem.State.QUEUED)))!!
        assertEquals(1, s.active)
        assertEquals(0, s.percent)
    }

    @Test fun theCardShowsThreePostersNewestFirstNoRepeats() {
        val s = LibraryRules.downloads(
            listOf(
                dl("a", DownloadItem.State.DONE, poster = "p1", at = 1),
                dl("b", DownloadItem.State.DONE, poster = "p2", at = 4),
                dl("c", DownloadItem.State.DONE, poster = "p2", at = 3), // the same show's poster
                dl("d", DownloadItem.State.DONE, poster = " ", at = 5),
                dl("e", DownloadItem.State.DONE, poster = "p3", at = 2),
                dl("f", DownloadItem.State.FAILED, poster = "p4", at = 0),
            )
        )!!
        assertEquals(listOf("p2", "p3", "p1"), s.posters)
        assertEquals(0, s.active)
        assertEquals(5, s.done)
    }

    // R3-03 (R2-06's follow-up): downloads waiting for Wi-Fi aren't running.

    @Test fun downloadsWaitingForWifiAreNotRunning() {
        val waiting = dl("b", DownloadItem.State.QUEUED, done = 0, total = 100)
        val s = LibraryRules.downloads(
            listOf(
                dl("a", DownloadItem.State.RUNNING, done = 40, total = 100),
                waiting,
                dl("c", DownloadItem.State.DONE, done = 70, total = 70),
            ),
            waitsForWifi = { it.id == "b" },
        )!!
        assertEquals(1, s.active)
        assertEquals("the waiting one isn't in the percent", 40, s.percent)
        assertEquals(1, s.waiting)
        assertEquals(1, s.done)
        assertEquals(3, s.total)
    }

    @Test fun everythingWaitingSaysSoNotZeroPercent() {
        val s = LibraryRules.downloads(
            listOf(dl("a", DownloadItem.State.QUEUED, total = 100), dl("b", DownloadItem.State.QUEUED, total = 100)),
            waitsForWifi = { true },
        )!!
        assertEquals(0, s.active)
        assertEquals(2, s.waiting)
        assertEquals(listOf(LibraryRules.DownloadsPart.WAITING), LibraryRules.downloadsParts(s))
    }

    @Test fun onlyQueuedOnesWait() {
        // A running download isn't held back by Wi-Fi only (it was started on Wi-Fi or by Download now).
        val s = LibraryRules.downloads(listOf(dl("a", DownloadItem.State.RUNNING, done = 10, total = 100)), waitsForWifi = { true })!!
        assertEquals(1, s.active)
        assertEquals(0, s.waiting)
    }

    @Test fun withoutTheWifiRuleNothingWaits() {
        // Callers that don't pass it (and Wi-Fi): queued ones count as running, as before.
        val s = LibraryRules.downloads(listOf(dl("a", DownloadItem.State.QUEUED)))!!
        assertEquals(1, s.active)
        assertEquals(0, s.waiting)
    }

    @Test fun theDownloadsCardsLine() {
        fun parts(active: Int, waiting: Int, done: Int, total: Int) =
            LibraryRules.downloadsParts(LibraryRules.DownloadsSummary(active, 0, done, total, emptyList(), waiting))
        assertEquals(listOf(LibraryRules.DownloadsPart.ACTIVE), parts(active = 2, waiting = 0, done = 1, total = 3))
        assertEquals("running, then waiting", listOf(LibraryRules.DownloadsPart.ACTIVE, LibraryRules.DownloadsPart.WAITING), parts(1, 2, 0, 3))
        assertEquals("downloaded, then waiting", listOf(LibraryRules.DownloadsPart.DONE, LibraryRules.DownloadsPart.WAITING), parts(0, 1, 3, 4))
        assertEquals(listOf(LibraryRules.DownloadsPart.WAITING), parts(0, 1, 0, 1))
        assertEquals(listOf(LibraryRules.DownloadsPart.DONE), parts(0, 0, 3, 3))
        assertEquals("nothing but what is saved", listOf(LibraryRules.DownloadsPart.SAVED), parts(0, 0, 0, 2))
    }

    // ── W6-DLVISIBLE: Downloads first in Library, live ──

    @Test fun theLineSaysFailedThenPausedFirst() {
        fun parts(active: Int = 0, waiting: Int = 0, done: Int = 0, failed: Int = 0, paused: Int = 0) =
            LibraryRules.downloadsParts(LibraryRules.DownloadsSummary(active, 0, done, active + waiting + done + failed + paused, emptyList(), waiting, failed, paused))
        val p = LibraryRules.DownloadsPart.entries
        assertEquals(listOf(p[0], p[1], LibraryRules.DownloadsPart.ACTIVE), parts(active = 1, failed = 1, paused = 2))
        assertEquals(listOf(LibraryRules.DownloadsPart.FAILED, LibraryRules.DownloadsPart.DONE), parts(done = 3, failed = 1))
        assertEquals("only failed and paused: just those", listOf(LibraryRules.DownloadsPart.FAILED, LibraryRules.DownloadsPart.PAUSED), parts(failed = 1, paused = 1))
        assertEquals("only paused", listOf(LibraryRules.DownloadsPart.PAUSED), parts(paused = 2))
        assertEquals(listOf(LibraryRules.DownloadsPart.FAILED, LibraryRules.DownloadsPart.DONE, LibraryRules.DownloadsPart.WAITING), parts(waiting = 1, done = 2, failed = 1))
        // Never more than three parts (one line on the cover screen): what needs you, then what runs.
        assertEquals(
            "four kinds: the first three",
            listOf(LibraryRules.DownloadsPart.FAILED, LibraryRules.DownloadsPart.PAUSED, LibraryRules.DownloadsPart.ACTIVE),
            parts(active = 2, waiting = 1, failed = 2, paused = 1),
        )
    }

    @Test fun aDownloadWithNoTotalYetDoesNotPushThePercent() {
        // The shell's pill says 50% (DownloadSummary: known sizes only): the line says the same.
        val s = LibraryRules.downloads(
            listOf(dl("a", DownloadItem.State.RUNNING, done = 50, total = 100), dl("b", DownloadItem.State.RUNNING, done = 500)),
        )!!
        assertEquals(2, s.active)
        assertEquals(50, s.percent)
    }

    @Test fun theSummaryCountsFailedAndPaused() {
        val s = LibraryRules.downloads(
            listOf(
                dl("a", DownloadItem.State.FAILED), dl("b", DownloadItem.State.PAUSED), dl("c", DownloadItem.State.PAUSED),
                dl("d", DownloadItem.State.DONE, done = 5, total = 5),
            ),
        )!!
        assertEquals(1, s.failed)
        assertEquals(2, s.paused)
        assertEquals(1, s.done)
        assertEquals(4, s.total)
    }

    @Test fun theRowsAreWhatNeedsYouThenWhatMovesThenTheNewestDone() {
        val rows = LibraryRules.downloadRows(
            listOf(
                dl("done-old", DownloadItem.State.DONE, at = 1),
                dl("paused", DownloadItem.State.PAUSED, at = 2),
                dl("queued-new", DownloadItem.State.QUEUED, at = 9),
                dl("done-new", DownloadItem.State.DONE, at = 8),
                dl("failed", DownloadItem.State.FAILED, at = 3),
                dl("queued-old", DownloadItem.State.QUEUED, at = 4),
                dl("running", DownloadItem.State.RUNNING, at = 5),
            ),
            max = 10,
        )
        // The line's order: failed, paused (they need you), then running, queued, then the newest done.
        assertEquals(listOf("failed", "paused", "running", "queued-old", "queued-new", "done-new", "done-old"), rows.map { it.id })
        assertEquals("about four rows", LibraryRules.DOWNLOAD_ROWS, LibraryRules.downloadRows((1..9).map { dl("d$it", DownloadItem.State.DONE, at = it.toLong()) }).size)
        assertEquals("none: none", emptyList<DownloadItem>(), LibraryRules.downloadRows(emptyList()))
    }

    // R3-03 (R2-10's follow-up): an empty IPTV library keeps its tools card.

    @Test fun theToolsCardStaysUnderAnEmptyLibrary() {
        assertFalse(LibraryRules.hasContent(listOf(LibraryRules.Section.TOOLS)))
        assertTrue(LibraryRules.keptWhenEmpty(LibraryRules.Section.TOOLS))
        // W6-DLVISIBLE: Downloads stays too (always the first section), and with no download makes no library by itself.
        assertTrue(LibraryRules.keptWhenEmpty(LibraryRules.Section.DOWNLOADS))
        assertFalse(LibraryRules.hasContent(listOf(LibraryRules.Section.DOWNLOADS, LibraryRules.Section.TOOLS)))
        for (s in LibraryRules.Section.entries - LibraryRules.Section.TOOLS - LibraryRules.Section.DOWNLOADS) assertFalse(s.name, LibraryRules.keptWhenEmpty(s))
        // IPTV has the tools on its page; Stremio doesn't.
        assertTrue(LibraryRules.Section.TOOLS in LibraryRules.order(stremio = false))
        assertFalse(LibraryRules.Section.TOOLS in LibraryRules.order(stremio = true))
    }

    // R3-03 (14.6, 2): Watched's "S2 · E8" (the history's shared label) in the phone's one copy.

    @Test fun watchedLastEpisodeInThePhonesCopy() {
        val code = { s: Int, e: Int -> "S$s E$e" }
        assertEquals("S2 E8", LibraryRules.episodeLabel("S2 · E8", code))
        assertEquals("S12 E104", LibraryRules.episodeLabel(" S12 · E104 ", code))
        assertEquals("no season: as it is", "E8", LibraryRules.episodeLabel("E8", code))
        assertEquals("not a code: as it is", "Pilot", LibraryRules.episodeLabel("Pilot", code))
        assertEquals("too big to be a number: as it is", "S99999999999 · E1", LibraryRules.episodeLabel("S99999999999 · E1", code))
    }

    // ── The cover screen's numbers, and the unfolded screen's own (no desk: a page is the window's width) ──

    @Test fun theCoverScreenAndTheUnfoldedScreenKeepTheirOwnNumbers() {
        val cover = 384
        assertEquals(0, LibraryRules.sideDp(cover))
        val inset = CineSizes.insetDp(cover)
        assertEquals(16, inset)
        assertEquals(104f, LibraryRules.tileSizeDp(LibraryRules.Shape.POSTER, LibraryRules.columnDp(cover), inset).first, 0.5f)
        val (w, h) = LibraryRules.cardSizeDp(LibraryRules.columnDp(cover), inset)
        assertEquals(352f, w, 0.01f)
        assertEquals(198f, h, 0.01f)
        // Unfolded, the page is the whole window: its own (wider) numbers.
        assertEquals(560f, LibraryRules.cardSizeDp(LibraryRules.columnDp(802), CineSizes.insetDp(802)).first, 0.01f)
    }
}
