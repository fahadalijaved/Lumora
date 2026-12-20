package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.ui.cine.CineSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R2-15 / D-04: the title page's episode rows (runtime, columns, stills, find, spoilers), its downloads and its genre chips. */
class EpisodeRowsTest {

    // ── Runtimes (P26) ──

    @Test fun runtimesAsAddonsWriteThem() {
        assertEquals(59, EpisodeRows.minutes("59min"))
        assertEquals(49, EpisodeRows.minutes("49 min"))
        assertEquals(49, EpisodeRows.minutes("49 min."))
        assertEquals(62, EpisodeRows.minutes("1h 2m"))
        assertEquals(62, EpisodeRows.minutes("1h2m"))
        assertEquals(90, EpisodeRows.minutes("1 hr 30 min"))
        assertEquals(120, EpisodeRows.minutes("2 hours"))
        assertEquals(45, EpisodeRows.minutes("45 minutes"))
        assertEquals(62, EpisodeRows.minutes("01:02:00"))
        assertEquals(112, EpisodeRows.minutes("1:52"))
        assertEquals(49, EpisodeRows.minutes("PT49M"))
        assertEquals(62, EpisodeRows.minutes("62"))
    }

    @Test fun notRuntimes() {
        assertNull(EpisodeRows.minutes(null))
        assertNull(EpisodeRows.minutes(""))
        assertNull(EpisodeRows.minutes("N/A"))
        assertNull(EpisodeRows.minutes("0"))
        assertNull(EpisodeRows.minutes("0 min"))
        assertNull(EpisodeRows.minutes("PT"))
        assertNull(EpisodeRows.minutes("about an hour"))
    }

    @Test fun runtimeLabelLikeTheAboutCard() {
        assertEquals("49m", EpisodeRows.label(49))
        assertEquals("1h 2m", EpisodeRows.label(62))
        assertEquals("1h 0m", EpisodeRows.label(60))
    }

    @Test fun episodeRuntimeFallsBackToTheShowsButNotForSpecials() {
        assertEquals(59 * 60L, EpisodeRows.runtimeSecs("59min", "49 min", 1))
        assertEquals("Cinemeta: the show's runtime", 49 * 60L, EpisodeRows.runtimeSecs(null, "49 min", 3))
        assertEquals("a special's own runtime", 4 * 60L, EpisodeRows.runtimeSecs("4min", "49 min", 0))
        assertNull("specials never take the show's", EpisodeRows.runtimeSecs(null, "49 min", 0))
        assertNull(EpisodeRows.runtimeSecs(null, null, 2))
    }

    // ── Episode columns, where the synopsis goes and the still (P26, D-04) ──

    /** The list's width inside its padding: the page inset (16 / 24 / 32dp) less a row's own 8dp, a side. */
    private fun listDp(screenDp: Int) = screenDp - 2 * (CineSizes.insetDp(screenDp) - EpisodeRows.ROW_PAD_DP)

    @Test fun coverScreenOneColumnSynopsisUnder() {
        // 384dp: the list 8dp in a side, the rows' content at the page's 16dp.
        assertEquals(368, listDp(384))
        assertEquals(1, EpisodeRows.columns(listDp(384)))
        assertTrue(EpisodeRows.plotBelow(listDp(384), 1))
    }

    @Test fun unfoldedFoldTwoCoverCards() {
        // The Fold unfolded (802 / 890dp; 773dp on an older one): two columns of cover-screen cards
        // (the synopsis under the row), not one card stretched across the page (round 1 critics).
        for (w in listOf(773, 802, 890)) {
            assertEquals("$w dp", 2, EpisodeRows.columns(listDp(w)))
            assertTrue("$w dp", EpisodeRows.plotBelow(listDp(w), 2))
        }
        // The first Fold (644dp): one column, the synopsis beside the still.
        assertEquals(1, EpisodeRows.columns(listDp(644)))
        assertFalse(EpisodeRows.plotBelow(listDp(644), 1))
    }

    @Test fun tabletTwoColumns() {
        assertEquals(2, EpisodeRows.columns(listDp(1280)))
        assertFalse(EpisodeRows.plotBelow(listDp(1280), 2))
        assertTrue("narrow columns put it under", EpisodeRows.plotBelow(700, 2))
        assertTrue("never divides by zero", EpisodeRows.plotBelow(300, 0))
    }

    @Test fun rowContentIsTheColumnLessTheRowsPadding() {
        assertEquals(352f, EpisodeRows.rowContentDp(368, 1), 0.001f)
        assertEquals(600f, EpisodeRows.rowContentDp(1232, 2), 0.001f)
        assertEquals("never divides by zero", 352f, EpisodeRows.rowContentDp(368, 0), 0.001f)
        assertEquals("never negative", 0f, EpisodeRows.rowContentDp(10, 1), 0.001f)
    }

    @Test fun stillsFollowTheRowsColumn() {
        // Cover screen: about 134 x 75dp (docs 5.3).
        val cover = CineSizes.tile(CineSizes.Tile.STILL, 384, columnDp = EpisodeRows.rowContentDp(listDp(384), 1))
        assertEquals(134f, cover.w, 0.5f)
        assertEquals(75f, cover.h, 0.5f)
        // Unfolded: two cover-sized cards, each with about the cover screen's still.
        val unfolded = CineSizes.tile(CineSizes.Tile.STILL, 802, columnDp = EpisodeRows.rowContentDp(listDp(802), EpisodeRows.columns(listDp(802))))
        assertTrue("${unfolded.w}", unfolded.w in 128f..150f)
        // A tablet: the widest still (220dp), the synopsis beside it.
        val tablet = CineSizes.tile(CineSizes.Tile.STILL, 1280, columnDp = EpisodeRows.rowContentDp(listDp(1280), EpisodeRows.columns(listDp(1280))))
        assertEquals(220f, tablet.w, 0.001f)
    }

    // ── Find an episode (P26) ──

    private data class Ep(val number: Int, val title: String)

    private val talkShow = (1..208).map { n ->
        Ep(n, when (n) {
            57 -> "Beyoncé, Tom Hanks"
            12 -> "Zendaya, Paul Mescal"
            157 -> "Tom Holland, Musical Guest 57"
            else -> "Guest $n"
        })
    }

    private fun find(q: String) = EpisodeRows.find(talkShow, q, { it.number }, { it.title }).map { it.number }

    @Test fun numberFindsTheEpisodeFirst() {
        assertEquals(57, find("57").first())
        assertEquals(57, find("E57").first())
        assertEquals(57, find("e 57").first())
        assertEquals(57, find("Episode 57").first())
        assertEquals(57, find("S12E57").first())
        // Then a title holding the number as a word ("Guest 57", "Musical Guest 57").
        assertEquals(listOf(57, 157), find("57").take(2))
        assertFalse("1957 is not 57", EpisodeRows.find(listOf(Ep(3, "Live from 1957")), "57", { it.number }, { it.title }).isNotEmpty())
    }

    @Test fun wordsFindTitlesIgnoringCaseAndAccents() {
        assertEquals(listOf(57), find("beyonce"))
        assertEquals(listOf(57, 157), find("TOM"))
        assertEquals(listOf(57), find("hanks tom"))
        assertEquals(listOf(12), find("zendaya"))
        assertEquals(emptyList<Int>(), find("nobody here"))
    }

    @Test fun blankQueryIsTheWholeSeason() {
        assertEquals(208, find("").size)
        assertEquals(208, find("   ").size)
        assertEquals(emptyList<Int>(), find("!!!"))
    }

    @Test fun longSeasonsOnly() {
        assertFalse(EpisodeRows.needsFind(40))
        assertTrue(EpisodeRows.needsFind(41))
    }

    // ── Hide spoilers (P9) ──

    private fun progress(durationMs: Long) = WatchProgressEntity(url = "k", positionMs = if (durationMs > 0) 60_000L else 0L, durationMs = durationMs)

    @Test fun upNextIsStillASecret() {
        assertTrue("unwatched", EpisodeRows.spoilerHidden(true, done = false, progress = null, upcoming = false))
        assertTrue("an Up next row: nothing played", EpisodeRows.spoilerHidden(true, done = false, progress = progress(0), upcoming = false))
        assertFalse("part-played", EpisodeRows.spoilerHidden(true, done = false, progress = progress(1_800_000), upcoming = false))
        assertFalse("watched", EpisodeRows.spoilerHidden(true, done = true, progress = null, upcoming = false))
        assertFalse("not out yet", EpisodeRows.spoilerHidden(true, done = false, progress = null, upcoming = true))
        assertFalse("setting off", EpisodeRows.spoilerHidden(false, done = false, progress = null, upcoming = false))
    }

    // ── Downloads (P24) ──

    private fun dl(key: String, state: DownloadItem.State, done: Long = 0, total: Long = 100, id: String = "$key|$state") =
        DownloadItem(id = id, title = key, subtitle = null, poster = null, url = "https://x/$key", total = total, done = done, state = state, progressKey = key)

    @Test fun theCopyThatMattersMost() {
        val m = EpisodeRows.byKey(listOf(
            dl("e1", DownloadItem.State.FAILED),
            dl("e1", DownloadItem.State.DONE, done = 100),
            dl("e2", DownloadItem.State.PAUSED, done = 10),
            dl("e2", DownloadItem.State.RUNNING, done = 40),
        ))
        assertEquals(DownloadItem.State.DONE, m["e1"]?.state)
        assertEquals(DownloadItem.State.RUNNING, m["e2"]?.state)
        assertNull(m["e3"])
    }

    @Test fun seasonState() {
        val keys = listOf("e1", "e2", "e3", "e4")
        val none = EpisodeRows.season(keys, emptyMap())
        assertEquals(keys, none.missing)
        assertEquals(0f, none.fraction, 0.0001f)
        assertFalse(none.allDone)

        val some = EpisodeRows.season(keys, EpisodeRows.byKey(listOf(
            dl("e1", DownloadItem.State.DONE, done = 100),
            dl("e2", DownloadItem.State.RUNNING, done = 50),
            dl("e3", DownloadItem.State.FAILED),
        )))
        assertEquals("a failed one is missing again", listOf("e3", "e4"), some.missing)
        assertEquals(1, some.inFlight)
        assertEquals(1, some.done)
        assertEquals(0.75f, some.fraction, 0.0001f)
        assertFalse(some.allDone)

        val all = EpisodeRows.season(keys, EpisodeRows.byKey(keys.map { dl(it, DownloadItem.State.DONE, done = 100) }))
        assertTrue(all.allDone)
        assertEquals(1f, all.fraction, 0.0001f)
        assertFalse("nothing aired: nothing done", EpisodeRows.season(emptyList(), emptyMap()).allDone)
    }

    // ── The page's episode rows: keys (W5) ──

    private fun ep(id: Long, season: Int, number: Int) =
        com.fahadali.lumora.data.xtream.Episode(id, season, number, "E$number", "", null, null, null)

    private val season = (1..208).map { ep(it.toLong(), 3, it) }

    @Test fun everyEpisodeRowHasItsOwnKey() {
        for (columns in listOf(1, 2, 3)) {
            val rows = episodeRows(season, columns)
            assertEquals("$columns columns", (season.size + columns - 1) / columns, rows.size)
            assertEquals("$columns columns: unique", rows.size, rows.map { it.key }.toSet().size)
            assertEquals("every episode once", season, rows.flatMap { it.eps })
        }
    }

    @Test fun anEpisodeRowIsKeyedByItsFirstEpisode() {
        val rows = episodeRows(season, 2)
        assertEquals("ep:3:1:1", rows[0].key)
        assertEquals("ep:3:3:3", rows[1].key)
        // The same chunk keeps its key when the rows are worked out again (a tick, a download).
        assertEquals(rows.map { it.key }, episodeRows(season.map { it.copy(title = "x") }, 2).map { it.key })
        // Never a join of every episode in the chunk: short, whatever the chunk holds.
        assertTrue(rows.all { it.key.length < 32 })
    }

    @Test fun seasonsNeverShareARowKey() {
        val one = episodeRows((1..10).map { ep(it.toLong(), 1, it) }, 1).map { it.key }
        val two = episodeRows((1..10).map { ep(100L + it, 2, it) }, 1).map { it.key }
        assertTrue(one.intersect(two.toSet()).isEmpty())
    }

    @Test fun aRepeatedEpisodeStillGetsItsOwnKey() {
        // A provider listing an episode twice (same season, number and id): the lazy list refuses
        // a repeated key, so the second row's key is made unique.
        val dup = listOf(ep(7, 1, 1), ep(8, 1, 2), ep(7, 1, 1), ep(9, 1, 3), ep(7, 1, 1))
        for (columns in listOf(1, 2)) {
            val keys = episodeRows(dup, columns).map { it.key }
            assertEquals("$columns columns: $keys", keys.size, keys.toSet().size)
        }
        assertTrue(episodeRows(emptyList(), 2).isEmpty())
    }

    // ── Genre pills (P17) ──

    @Test fun pillGenres() {
        assertEquals(listOf("Action", "Sci-Fi"), EpisodeRows.pillGenres(listOf(" Action ", "Sci-Fi", "action", "")))
        assertEquals(4, EpisodeRows.pillGenres(listOf("A", "B", "C", "D", "E", "F")).size)
    }

    @Test fun genreListingTakesTheCatalogsSpelling() {
        val cinemeta = listOf("Action", "Comedy", "Sci-Fi")
        val years = listOf("2026", "2025")
        assertEquals(1 to "Sci-Fi", EpisodeRows.genreListing("Science Fiction", listOf(years, cinemeta)))
        assertEquals(1 to "Action", EpisodeRows.genreListing("action", listOf(emptyList(), cinemeta)))
        assertNull("no catalog lists it", EpisodeRows.genreListing("Biography", listOf(years, cinemeta)))
        assertNull("any-value catalogs prove nothing", EpisodeRows.genreListing("Action", listOf(emptyList())))
    }
}
