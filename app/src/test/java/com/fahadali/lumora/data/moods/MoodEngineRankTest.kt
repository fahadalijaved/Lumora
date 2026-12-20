package com.fahadali.lumora.data.moods

import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class MoodEngineRankTest {

    private fun p(id: String, type: String = Stremio.TYPE_MOVIE, imdb: String? = null) = MetaPreview(
        id = id, type = type, name = id, poster = "https://example.org/$id.jpg", background = null, logo = null,
        description = null, releaseInfo = "2020", imdbRating = "7.5", genres = listOf("Comedy"), imdbId = imdb,
    )

    private fun films(n: Int) = (1..n).map { p("f$it") }
    private fun series(n: Int) = (1..n).map { p("s$it", Stremio.TYPE_SERIES) }
    private fun ids(l: List<MetaPreview>) = l.map { it.id }

    @Test
    fun interleaveTwoFilmsToOneSeries() {
        assertEquals(listOf("f1", "f2", "s1", "f3", "f4", "s2", "f5", "s3"), ids(MoodRank.interleave(films(5), series(3))))
        // One kind runs out: the rest of the other.
        assertEquals(listOf("f1", "s1", "s2", "s3"), ids(MoodRank.interleave(films(1), series(3))))
        assertEquals(listOf("f1", "f2", "s1", "f3", "f4", "f5"), ids(MoodRank.interleave(films(5), series(1))))
        assertEquals(listOf("s1", "s2"), ids(MoodRank.interleave(emptyList(), series(2))))
    }

    @Test
    fun rankSortsByScoreThenInterleaves() {
        val scored = listOf(
            MoodRank.Scored(p("fLow"), 1.2),
            MoodRank.Scored(p("sTop", Stremio.TYPE_SERIES), 3.0),
            MoodRank.Scored(p("fTop"), 2.9),
            MoodRank.Scored(p("fMid"), 2.0),
            MoodRank.Scored(p("sLow", Stremio.TYPE_SERIES), 1.1),
        )
        // Under KEEP_TOP + 2 titles: no shuffle at all.
        assertEquals(listOf("fTop", "fMid", "sTop", "fLow", "sLow"), ids(MoodRank.rank(scored, single = false, seed = 1L)))
        // One type asked: best first, no interleave.
        assertEquals(listOf("sTop", "fTop", "fMid", "fLow", "sLow"), ids(MoodRank.rank(scored, single = true, seed = 1L)))
        // Equal scores keep their order.
        val ties = listOf(MoodRank.Scored(p("a"), 2.0), MoodRank.Scored(p("b"), 2.0), MoodRank.Scored(p("c"), 2.0))
        assertEquals(listOf("a", "b", "c"), ids(MoodRank.rank(ties, single = true, seed = 7L)))
    }

    @Test
    fun dailyShuffleKeepsTheTopFiveTheTypesAndTheTail() {
        val row = MoodRank.interleave(films(30), series(15))
        val a = MoodRank.dailyShuffle(row, 42L)
        // The same seed, the same row (all day).
        assertEquals(ids(a), ids(MoodRank.dailyShuffle(row, 42L)))
        // Another day, another order.
        assertNotEquals(ids(a), ids(MoodRank.dailyShuffle(row, 43L)))
        // The top 5 stay.
        assertEquals(ids(row.take(5)), ids(a.take(5)))
        // Within the window only the order changes, and each slot keeps its type (the 2:1 rhythm).
        assertEquals(ids(row.subList(5, 30)).toSet(), ids(a.subList(5, 30)).toSet())
        for (i in row.indices) assertEquals("slot $i", row[i].type, a[i].type)
        // Past the window nothing moves.
        assertEquals(ids(row.drop(30)), ids(a.drop(30)))
        // Twenty returned.
        val scored = row.mapIndexed { i, m -> MoodRank.Scored(m, 100.0 - i) }
        assertEquals(MoodRank.LIMIT, MoodRank.rank(scored, single = false, seed = 3L).size)
    }

    @Test
    fun seedIsTheDayTheMoodAndTheProfile() {
        val zone = TimeZone.getTimeZone("Asia/Riyadh")
        val lateEvening = java.util.Calendar.getInstance(zone).apply { clear(); set(2026, java.util.Calendar.OCTOBER, 27, 23, 59, 0) }.timeInMillis
        assertEquals("2026-10-27", MoodRank.dayKey(lateEvening, zone))
        assertEquals("2026-10-28", MoodRank.dayKey(lateEvening + 60_000L, zone))
        val s = MoodRank.seed("2026-10-27", Mood.TENSE, 3L)
        assertEquals(s, MoodRank.seed("2026-10-27", Mood.TENSE, 3L))
        assertNotEquals(s, MoodRank.seed("2026-10-28", Mood.TENSE, 3L))
        assertNotEquals(s, MoodRank.seed("2026-10-27", Mood.COSY, 3L))
        assertNotEquals(s, MoodRank.seed("2026-10-27", Mood.TENSE, 4L))
    }

    @Test
    fun mergeKeepsEachTitleOnce() {
        val merged = MoodRank.merge(
            listOf(
                listOf(p("tt1"), p("tt2")),
                listOf(p("tmdb:9", imdb = "tt2"), p("tt3"), p("tt1")),
                listOf(p("tt1", Stremio.TYPE_SERIES)),
            ),
        )
        assertEquals(listOf("tt1", "tt2", "tt3", "tt1"), ids(merged))
        assertEquals(Stremio.TYPE_SERIES, merged.last().type)
    }

    @Test
    fun genresToAsk() {
        val tense = MoodRecipes.of(Mood.TENSE)
        assertEquals(listOf("Thriller", "Crime", "Mystery"), MoodRank.genresFor(tense, Stremio.TYPE_MOVIE, false) { true })
        assertEquals(listOf("Thriller"), MoodRank.genresFor(tense, Stremio.TYPE_MOVIE, true) { true })
        // Only the genres a catalog knows, in the recipe's order.
        assertEquals(listOf("Crime", "Horror"), MoodRank.genresFor(tense, Stremio.TYPE_SERIES, false) { it == "Crime" || it == "Horror" })
        // Short & sweet on mobile data: the half-hour genres only.
        val short = MoodRecipes.of(Mood.SHORT)
        assertEquals(listOf("Animation"), MoodRank.genresFor(short, Stremio.TYPE_SERIES, true) { it != "Comedy" })
        assertEquals(emptyList<String>(), MoodRank.genresFor(short, Stremio.TYPE_SERIES, true) { it == "Family" })
        // Cinemeta's lists know every recipe genre.
        for (m in Mood.entries) for (g in MoodRecipes.of(m).genres) {
            assertTrue(g, g in MoodRank.cinemetaGenres(Stremio.TYPE_MOVIE))
            assertTrue(g, g in MoodRank.cinemetaGenres(Stremio.TYPE_SERIES))
        }
    }

    @Test
    fun savedCopyRoundTrip() {
        val items = listOf(p("tt1", imdb = "tt1"), p("tt2", Stremio.TYPE_SERIES, imdb = "tt2"))
        val text = com.google.gson.JsonObject().apply {
            addProperty("v", 1)
            addProperty("mood", "cosy")
            addProperty("type", "all")
            addProperty("savedAt", 1_000L)
            add("items", com.google.gson.JsonArray().also { a -> items.forEach { a.add(MoodRank.previewJson(it)) } })
        }.toString()
        val back = MoodRank.parseSaved(text, Mood.COSY, null, 1_000L + 60_000L, MoodEngine.DISK_TTL_MS)!!
        assertEquals(1_000L, back.first)
        assertEquals(items, back.second)
        // Too old, another mood, another type: not this copy.
        assertNull(MoodRank.parseSaved(text, Mood.COSY, null, 1_000L + MoodEngine.DISK_TTL_MS + 1, MoodEngine.DISK_TTL_MS))
        assertNull(MoodRank.parseSaved(text, Mood.TENSE, null, 2_000L, MoodEngine.DISK_TTL_MS))
        assertNull(MoodRank.parseSaved(text, Mood.COSY, Stremio.TYPE_MOVIE, 2_000L, MoodEngine.DISK_TTL_MS))
    }
}
