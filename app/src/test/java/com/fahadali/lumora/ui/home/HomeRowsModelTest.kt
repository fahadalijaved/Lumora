package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.ui.home.HomeRowsModel.Companion.toCards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Home's data rules out of the fragment (W2-HOME): the lazy rows' cache and per-profile Continue watching. */
class HomeRowsModelTest {

    private fun cache() = RowCache<String>(onError = {})

    // ── loadRow: only real results are cached (CLAUDE.md "Coroutines") ──

    @Test fun aRealResultIsCached() = runBlocking {
        val c = cache()
        assertEquals(listOf("a", "b"), c.load("k") { listOf("a", "b") })
        assertEquals(listOf("a", "b"), c["k"])
    }

    @Test fun anEmptyResultIsCachedSoTheRowCollapses() = runBlocking {
        val c = cache()
        assertEquals(emptyList<String>(), c.load("k") { emptyList() })
        assertEquals(emptyList<String>(), c["k"])
    }

    @Test fun aCancelledLoadRethrowsAndCachesNothing() = runBlocking {
        val c = cache()
        try {
            c.load("k") { throw CancellationException("page went") }
            fail("cancellation must propagate")
        } catch (_: CancellationException) {
        }
        assertNull(c["k"])
        assertFalse("not stuck as loading", c.isLoading("k"))
        // Asked again later, it loads.
        assertEquals(listOf("x"), c.load("k") { listOf("x") })
    }

    @Test fun aFailedLoadIsNotCachedAndIsAskedAgain() = runBlocking {
        val c = cache()
        assertNull(c.load("k") { throw java.io.IOException("offline") })
        assertNull(c["k"])
        assertNull(c.load("k") { null })
        assertNull(c["k"])
        assertEquals(listOf("y"), c.load("k") { listOf("y") })
    }

    @Test fun loadRowRethrowsCancellationAndSwallowsFailures() = runBlocking {
        var errors = 0
        assertNull(RowCache.loadRow<String>({ throw IllegalStateException() }) { errors++ })
        assertEquals(1, errors)
        try {
            RowCache.loadRow<String>({ throw CancellationException() }) { errors++ }
            fail("cancellation must propagate")
        } catch (_: CancellationException) {
        }
        assertEquals("cancellation is not an error", 1, errors)
    }

    @Test fun retainAndForgetDropOldKeys() = runBlocking {
        val c = cache()
        c.load("1:100:a") { listOf("a") }
        c.load("1:100:b") { listOf("b") }
        c.load("2:5:a") { listOf("c") }
        c.retain(setOf("1:100:a", "2:5:a"))
        assertNull(c["1:100:b"])
        c.forget("1:100:")
        assertEquals(listOf("a"), c["1:100:a"])
        assertNull("another profile's rows go", c["2:5:a"])
    }

    // ── Per profile ──

    private fun ch(playlist: Long, url: String, kind: String = Kind.MOVIE) = ChannelEntity(
        id = 1L, playlistId = playlist, position = 0, name = "T", groupTitle = "", logo = null, url = url, kind = kind,
    )

    @Test fun aTickIsReadFromTheCardsOwnPlaylist() {
        val url = "stremio:movie:tt0133093"
        // Dad (1) watched it, Kids (2) didn't: the same title's key is the same in every profile.
        val watched = mapOf(1L to setOf(url), 2L to emptySet())
        val ticks: (Long) -> (String) -> Boolean = { pid -> { u -> u in watched[pid].orEmpty() } }
        assertTrue(HomeRowsModel.ticked(ch(1, url), ticks))
        assertFalse(HomeRowsModel.ticked(ch(2, url), ticks))
        assertFalse("live channels have no tick", HomeRowsModel.ticked(ch(1, url, Kind.LIVE), ticks))
    }

    @Test fun aResumePointBelongsToItsOwnPlaylist() {
        val kids = WatchProgressEntity("stremio:movie:tt1", 10L, 100L, playlistId = 2L)
        val old = WatchProgressEntity("stremio:movie:tt1", 10L, 100L, playlistId = 0L)
        assertEquals(2L, HomeRowsModel.ownerOf(kids, activeId = 1L))
        assertEquals("not known: the profile on show", 1L, HomeRowsModel.ownerOf(old, activeId = 1L))
    }

    @Test fun aTabsContinueWatchingIsItsKindOnlyCutAfterThePick() {
        val films = (1..30).map { WatchProgressEntity("stremio:movie:tt$it", 1L, 100L, playlistId = 1L) }
        val episodes = (1..5).map { WatchProgressEntity("stremio:series:tt9:1:$it", 1L, 100L, playlistId = 1L) }
        val all = episodes + films
        val series = HomeRowsModel.forTab(all, series = true)
        assertEquals(5, series.size)
        assertTrue(series.all { it.url.startsWith("stremio:series:") })
        val movies = HomeRowsModel.forTab(all, series = false)
        assertEquals(HomeRowsModel.TAB_RESUME_MAX, movies.size)
        assertTrue(movies.all { it.url.startsWith("stremio:movie:") })
    }

    @Test fun cardsAreKeyedByTitleWithDuplicatesApart() {
        val cards = listOf(ch(1, "u1"), ch(1, "u1"), ch(1, "u2")).toCards()
        assertEquals(listOf("1|u1", "1|u1#1", "1|u2"), cards.map { it.key })
    }

    @Test fun addedThisWeekNeedsEveryTitleNew() {
        val now = 1_000_000_000_000L
        val fresh = ch(1, "a").copy(addedAt = now - 1000L)
        val old = ch(1, "b").copy(addedAt = now - HomeRowsModel.NEW_WINDOW_MS - 1)
        assertTrue(HomeRowsModel.addedThisWeek(listOf(fresh), now))
        assertFalse(HomeRowsModel.addedThisWeek(listOf(fresh, old), now))
        assertFalse(HomeRowsModel.addedThisWeek(emptyList(), now))
    }
}
