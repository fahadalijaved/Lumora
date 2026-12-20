package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WatchHistoryTest {

    private val dir: File = Files.createTempDirectory("history").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val file = File(File(dir, "history"), "7.json")

    @After fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    /** Unconfined: reads and writes happen at once, on the test's thread. */
    private fun history(seed: List<HistoryEntry> = emptyList()) = WatchHistory(file, scope, Dispatchers.Unconfined) { seed }

    private fun film(key: String, at: Long, name: String = key) = HistoryEntry(key, name, "p_$key", Kind.MOVIE, null, at)

    @Test fun anEpisodeCollapsesToItsShow() {
        assertEquals("stremio:series:tt0944947", WatchHistory.showKey("stremio:series:tt0944947:2:8", null))
        assertEquals("stremio:series:tmdb:1399", WatchHistory.showKey("stremio:series:tmdb:1399:1:2", null))
        assertEquals("stremio:series:kitsu:7442", WatchHistory.showKey("stremio:series:kitsu:7442:5", null))
        // The show row it opens wins (its key is what the title page and Continue watching use).
        assertEquals("stremio:series:tt1", WatchHistory.showKey("stremio:series:tmdb:9:1:1", "stremio:series:tt1"))
        // Xtream: the show's row url; unknown without it.
        assertEquals("xtream-series:42", WatchHistory.showKey("http://h/series/u/p/1001.mkv", "xtream-series:42"))
        assertNull(WatchHistory.showKey("http://h/series/u/p/1001.mkv", null))
        assertNull(WatchHistory.showKey("stremio:movie:tt2", null))

        assertEquals("S2 · E8", WatchHistory.episodeLabel("stremio:series:tt0944947:2:8", null, null))
        assertEquals("S1 · E2", WatchHistory.episodeLabel("stremio:series:tmdb:1399:1:2", null, null))
        assertEquals("E5", WatchHistory.episodeLabel("stremio:series:kitsu:7442:5", null, null))
        assertEquals("S1 · E3", WatchHistory.episodeLabel("http://h/series/u/p/1.mkv", "S1 · E3", null))
        assertEquals("S2 · E4", WatchHistory.episodeLabel("http://h/series/u/p/1.mkv", "4. The One", "Show · Season 2"))
        assertNull(WatchHistory.episodeLabel("http://h/series/u/p/1.mkv", "Pilot", "Show"))

        // Two episodes of one show: one entry, with the newest episode.
        val h = history()
        h.record(HistoryEntry("stremio:series:tt1", "Show", "poster", Kind.SERIES, "S1 · E1", 1_000))
        h.record(film("stremio:movie:tt9", 2_000))
        h.record(HistoryEntry("stremio:series:tt1", "Show", null, Kind.SERIES, "S1 · E2", 3_000))
        assertEquals(listOf("stremio:series:tt1", "stremio:movie:tt9"), h.entries.value.map { it.key })
        assertEquals("S1 · E2", h.entries.value[0].lastEpisode)
        // A finish that knows no poster keeps the one it had.
        assertEquals("poster", h.entries.value[0].poster)
    }

    @Test fun dedupeMovesToTheFrontAndPersists() {
        val h = history()
        h.record(film("a", 1_000))
        h.record(film("b", 2_000))
        h.record(film("c", 3_000))
        h.record(film("a", 3_000 + WatchHistory.RESAVE_MS))
        assertEquals(listOf("a", "c", "b"), h.entries.value.map { it.key })
        assertEquals(listOf("a", "c"), h.latest(2).map { it.key })
        assertTrue(file.exists())
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())

        // Read back by the next run.
        val again = history(seed = listOf(film("seed", 9_999)))
        assertTrue(again.ready.value)
        assertEquals(listOf("a", "c", "b"), again.entries.value.map { it.key })
        assertEquals("p_a", again.entries.value[0].poster)
        assertEquals(Kind.MOVIE, again.entries.value[0].kind)
    }

    @Test fun theCreditsSavingAgainChangeNothing() {
        val h = history()
        h.record(film("a", 1_000))
        h.record(film("b", 2_000))
        val before = h.entries.value
        h.record(film("b", 2_000 + 30_000))
        assertTrue(before === h.entries.value)
        // Not the front one: it moves.
        h.record(film("a", 2_500))
        assertEquals(listOf("a", "b"), h.entries.value.map { it.key })
    }

    @Test fun theCap() {
        val h = history()
        for (i in 1..WatchHistory.CAP + 25) h.record(film("t$i", i * WatchHistory.RESAVE_MS))
        assertEquals(WatchHistory.CAP, h.entries.value.size)
        assertEquals("t${WatchHistory.CAP + 25}", h.entries.value.first().key)
        assertEquals("t26", h.entries.value.last().key)
        assertEquals(WatchHistory.CAP, history().entries.value.size)
    }

    @Test fun removeAndClear() {
        val h = history()
        h.record(film("a", 1_000))
        h.record(film("b", 2_000))
        h.remove("a")
        assertEquals(listOf("b"), h.entries.value.map { it.key })
        h.clear()
        assertTrue(h.entries.value.isEmpty())
        // Cleared stays cleared: the next run doesn't seed it again.
        assertTrue(history(seed = listOf(film("seed", 1))).entries.value.isEmpty())
    }

    @Test fun theLastFinishedSeed() {
        val last = LastFinished(
            movie = FinishedTitle("stremio:movie:tt2", "Film", "fp", 5_000),
            series = FinishedTitle("stremio:series:tt3", "Show", "sp", 9_000),
        )
        val seed = WatchHistory.seedFrom(last)
        assertEquals(listOf("stremio:series:tt3", "stremio:movie:tt2"), seed.map { it.key })
        assertEquals(Kind.SERIES, seed[0].kind)
        assertTrue(WatchHistory.seedFrom(LastFinished(null, null)).isEmpty())

        // A profile without a file starts from it, once; it is written, so it is never seeded twice.
        val h = history(seed)
        assertEquals(seed, h.entries.value)
        h.record(film("stremio:movie:tt4", 10_000))
        val again = history(seed = listOf(film("other", 1)))
        assertEquals(listOf("stremio:movie:tt4", "stremio:series:tt3", "stremio:movie:tt2"), again.entries.value.map { it.key })
    }

    @Test fun anUnreadableFileIsAnEmptyHistory() {
        file.parentFile!!.mkdirs()
        file.writeText("{not json")
        val h = history(seed = listOf(film("seed", 1)))
        assertTrue(h.ready.value)
        assertTrue(h.entries.value.isEmpty())
        h.record(film("a", 1_000))
        assertEquals(listOf("a"), history().entries.value.map { it.key })
    }

    @Test fun deleteForgetsAndRemovesTheFile() = runBlocking {
        val h = history()
        h.record(film("a", 1_000))
        assertTrue(file.exists())
        h.delete()
        assertFalse(file.exists())
        assertTrue(h.entries.value.isEmpty())
        h.record(film("b", 2_000))
        assertTrue(h.entries.value.isEmpty())
        assertFalse(file.exists())
    }

    @Test fun parseSkipsBrokenEntries() {
        val json = """[{"key":"a","name":"A","kind":"movie","finishedAt":5},{"key":"b","finishedAt":4},""" +
            """{"key":"c","name":"C","finishedAt":"x"},{"key":"a","name":"Old A","finishedAt":1},7]"""
        val list = WatchHistory.parse(json)
        assertEquals(listOf("a"), list.map { it.key })
        assertEquals("A", list[0].name)
        assertEquals(list, WatchHistory.parse(WatchHistory.toJson(list)))
    }
}
