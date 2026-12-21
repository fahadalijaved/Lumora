package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CatalogMergeTest {

    private val stride = 100_000

    private fun meta(id: String, name: String = "Title $id", year: String? = null, genres: List<String> = emptyList()) =
        MetaPreview(id, "movie", name, "https://img/$id.jpg", null, null, null, year, "7.1", genres)

    private fun row(id: String, position: Int, group: String) = ChannelEntity(
        id = position + 1L,
        playlistId = 5,
        position = position,
        name = "Old $id",
        groupTitle = group,
        url = Stremio.key("movie", id),
        kind = Kind.MOVIE,
    )

    private val toRow: (MetaPreview, String, Int) -> ChannelEntity = { m, group, position ->
        ChannelEntity(playlistId = 5, position = position, name = m.name, groupTitle = group, url = Stremio.key(m.type, m.id), kind = Kind.MOVIE)
    }

    // ── B8: a catalog that fails keeps its rows ──

    @Test
    fun `a failed catalog keeps its old rows at its new place and name`() {
        // "Featured" used to be the third catalog (positions 2 * stride + i), now it is the first.
        val old = listOf(row("tt1", 2 * stride, "Featured"), row("tt2", 2 * stride + 1, "Featured"))
        val rows = CatalogMerge.mergeCatalogRows(
            listOf(
                CatalogSlot("Featured (Cinemeta)", CatalogFetch.Failed("timeout"), old),
                CatalogSlot("Popular", CatalogFetch.Ok(listOf(meta("tt3"), meta("tt4")))),
            ),
            stride,
            unreachableMessage = "No catalog answered",
            toRow = toRow,
        )
        assertEquals(listOf(0, 1), rows[0].map { it.position })
        assertEquals(listOf("Featured (Cinemeta)", "Featured (Cinemeta)"), rows[0].map { it.groupTitle })
        assertEquals(listOf(0L, 0L), rows[0].map { it.id })
        assertEquals(listOf("stremio:movie:tt1", "stremio:movie:tt2"), rows[0].map { it.url })
        // The rest of each row stays as it was.
        assertEquals("Old tt1", rows[0][0].name)
        assertEquals(listOf(stride, stride + 1), rows[1].map { it.position })
        assertEquals(listOf("Popular", "Popular"), rows[1].map { it.groupTitle })
    }

    @Test
    fun `a catalog that answered empty has no rows`() {
        val old = listOf(row("tt1", 0, "New"))
        val rows = CatalogMerge.mergeCatalogRows(
            listOf(
                CatalogSlot("New", CatalogFetch.Ok(emptyList()), old),
                CatalogSlot("Popular", CatalogFetch.Ok(listOf(meta("tt3")))),
            ),
            stride,
            unreachableMessage = "No catalog answered",
            toRow = toRow,
        )
        assertTrue(rows[0].isEmpty())
        assertEquals(1, rows[1].size)
    }

    @Test
    fun `nothing answered throws so the refresh changes nothing`() {
        try {
            CatalogMerge.mergeCatalogRows(
                listOf(
                    CatalogSlot("Popular", CatalogFetch.Failed("Unable to resolve host"), listOf(row("tt1", 0, "Popular"))),
                    CatalogSlot("Featured", CatalogFetch.Failed("timeout")),
                ),
                stride,
                unreachableMessage = "Couldn't reach your addons",
                toRow = toRow,
            )
            fail("expected CatalogsFailedException")
        } catch (e: CatalogsFailedException) {
            assertEquals("Couldn't reach your addons", e.message)
            assertEquals(listOf("Unable to resolve host", "timeout"), e.failures)
        }
    }

    @Test
    fun `fresh titles are one per id, without placeholders, at index times stride`() {
        val rows = CatalogMerge.mergeCatalogRows(
            listOf(
                CatalogSlot("A", CatalogFetch.Ok(listOf(meta("tt1")))),
                CatalogSlot("B", CatalogFetch.Ok(listOf(meta("tt2"), meta("tt2"), meta("err", name = "Error loading catalog"), meta("tt3")))),
            ),
            stride,
            unreachableMessage = "No catalog answered",
            toRow = toRow,
        )
        assertEquals(listOf("stremio:movie:tt2", "stremio:movie:tt3"), rows[1].map { it.url })
        assertEquals(listOf(stride, stride + 1), rows[1].map { it.position })
    }

    // ── B2: "New" ──

    @Test
    fun `a year catalog keeps this year and last year only`() {
        val items = listOf(
            meta("a", year = "2026"),
            meta("b", year = "2025"),
            meta("c", year = "2019–2026"),
            meta("d", year = "2024-"),
            meta("e", year = null),
        )
        assertEquals(listOf("a", "b", "e"), CatalogMerge.recentOnly(items, 2026).map { it.id })
        assertEquals(2019, CatalogMerge.leadingYear("2019–2026"))
        assertEquals(null, CatalogMerge.leadingYear("soon"))
    }

    // ── B14: which genres get a row ──

    private val cinemeta = listOf(
        "Action", "Adventure", "Animation", "Biography", "Comedy", "Crime", "Documentary", "Drama", "Family",
        "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport", "Thriller", "War", "Western",
    )

    @Test
    fun `no taste yet gives the defaults, in their order`() {
        assertEquals(
            listOf("Action", "Comedy", "Crime", "Sci-Fi", "Horror", "Animation"),
            CatalogMerge.pickGenres(emptyMap(), cinemeta, CatalogMerge.MOVIE_GENRES),
        )
    }

    @Test
    fun `taste comes first, in the catalog's spelling, padded with defaults`() {
        val picked = CatalogMerge.pickGenres(
            mapOf("Science Fiction" to 3.0, "Thriller" to 2.0, "Not a genre" to 9.0),
            cinemeta, CatalogMerge.MOVIE_GENRES,
        )
        assertEquals(listOf("Sci-Fi", "Thriller", "Action", "Comedy", "Crime", "Horror"), picked)
    }

    @Test
    fun `the pick stays put between refreshes`() {
        val taste = mapOf("Thriller" to 4.0, "Crime" to 3.0, "Drama" to 3.0, "Mystery" to 2.0, "Romance" to 2.0, "War" to 2.0, "History" to 1.9)
        val first = CatalogMerge.pickGenres(taste, cinemeta, CatalogMerge.MOVIE_GENRES)
        assertEquals(6, first.size)
        // Same taste: the same rows, in the same order.
        assertEquals(first, CatalogMerge.pickGenres(taste, cinemeta, CatalogMerge.MOVIE_GENRES, previous = first))
        // History edges past War: a genre with taste just below the cut keeps its row.
        val shifted = taste + ("History" to 2.1)
        assertEquals(first, CatalogMerge.pickGenres(shifted, cinemeta, CatalogMerge.MOVIE_GENRES, previous = first))
        // A real new taste replaces a default pad; the others keep their places.
        val padded = CatalogMerge.pickGenres(emptyMap(), cinemeta, CatalogMerge.MOVIE_GENRES)
        val next = CatalogMerge.pickGenres(mapOf("Western" to 5.0), cinemeta, CatalogMerge.MOVIE_GENRES, previous = padded)
        assertEquals(padded.dropLast(1) + "Western", next)
    }

    @Test
    fun `nothing to pick from without genre options`() {
        assertTrue(CatalogMerge.pickGenres(mapOf("Drama" to 1.0), emptyList(), CatalogMerge.SERIES_GENRES).isEmpty())
    }

    // ── B13: My List and the account's Library ──

    private fun account(key: String, inLibrary: Boolean = false, removed: Boolean = false, mtime: Long? = null, ctime: Long? = null) =
        AccountTitle(key, inLibrary, removed, mtime, ctime)

    @Test
    fun `a removal elsewhere newer than the local add removes it here`() {
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 1_000L),
            account = listOf(account("stremio:movie:tt1", removed = true, mtime = 2_000L)),
            pending = emptyMap(),
            now = 9_000L,
        )
        assertEquals(listOf("stremio:movie:tt1"), plan.remove)
        assertTrue(plan.push.isEmpty())
    }

    @Test
    fun `a local add newer than the removal, or missing there, is pushed`() {
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 3_000L, "stremio:series:tt2" to 1_000L),
            account = listOf(account("stremio:movie:tt1", removed = true, mtime = 2_000L)),
            pending = emptyMap(),
            now = 9_000L,
        )
        assertTrue(plan.remove.isEmpty())
        assertEquals(setOf("stremio:movie:tt1", "stremio:series:tt2"), plan.push.toSet())
    }

    @Test
    fun `a Library title missing here is added with the account's date`() {
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 1_000L),
            account = listOf(
                account("stremio:movie:tt1", inLibrary = true, mtime = 5_000L),
                account("stremio:movie:tt3", inLibrary = true, mtime = 5_000L, ctime = 4_000L),
                account("stremio:movie:tt4", inLibrary = true, mtime = 6_000L),
                account("stremio:movie:tt5", inLibrary = true),
                // Only watched there (or a tombstone): never becomes a favourite here.
                account("stremio:movie:tt6", removed = true, mtime = 6_000L),
            ),
            pending = emptyMap(),
            now = 9_000L,
        )
        assertEquals(mapOf("stremio:movie:tt3" to 4_000L, "stremio:movie:tt4" to 6_000L, "stremio:movie:tt5" to 9_000L), plan.add)
        assertTrue(plan.remove.isEmpty())
        assertTrue(plan.push.isEmpty())
    }

    @Test
    fun `a change still waiting to be sent wins`() {
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 1_000L),
            account = listOf(
                // Added here, not sent yet; the account still has the old removal.
                account("stremio:movie:tt1", removed = true, mtime = 2_000L),
                // Removed here, not sent yet; the account still has it.
                account("stremio:movie:tt2", inLibrary = true, ctime = 500L),
            ),
            pending = mapOf("stremio:movie:tt1" to true, "stremio:movie:tt2" to false),
            now = 9_000L,
        )
        assertTrue(plan.remove.isEmpty())
        assertTrue(plan.push.isEmpty())
        assertTrue(plan.add.isEmpty())
    }

    @Test
    fun `never a removal from a title simply missing, or an undated tombstone`() {
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 1_000L, "stremio:movie:tt2" to 1_000L),
            account = listOf(account("stremio:movie:tt2", removed = true, mtime = null)),
            pending = emptyMap(),
            now = 9_000L,
        )
        assertTrue(plan.remove.isEmpty())
        assertEquals(listOf("stremio:movie:tt1"), plan.push)
    }

    @Test
    fun `a favourite the account never had is pushed, not removed`() {
        // Favourited here before signing in; the account only has it as watched (also "removed").
        val plan = LibraryMerge.plan(
            local = mapOf("stremio:movie:tt1" to 1_000L, "stremio:movie:tt2" to 1_000L),
            account = listOf(
                account("stremio:movie:tt1", removed = true, mtime = 2_000L),
                account("stremio:movie:tt2", removed = true, mtime = 2_000L),
            ),
            pending = emptyMap(),
            now = 9_000L,
            confirmed = setOf("stremio:movie:tt2"),
        )
        assertEquals(listOf("stremio:movie:tt1"), plan.push)
        assertEquals(listOf("stremio:movie:tt2"), plan.remove)
    }

    // ── B12: removed from Continue watching ──

    @Test
    fun `a removed title stays out until it is watched again`() {
        assertTrue(DismissLog.skips(lastWatched = 1_000L, dismissedAt = 5_000L))
        // The account's clock a little ahead of ours: still the same watch.
        assertTrue(DismissLog.skips(lastWatched = 5_000L + DismissLog.SLACK_MS, dismissedAt = 5_000L))
        assertFalse(DismissLog.skips(lastWatched = 5_000L + DismissLog.SLACK_MS + 1, dismissedAt = 5_000L))
        assertFalse(DismissLog.skips(lastWatched = 1_000L, dismissedAt = null))
    }

    @Test
    fun `the removal log keeps the newest 200 of the last year`() {
        val now = 400L * 24 * 60 * 60 * 1000
        val old = mapOf("stremio:movie:old" to 0L)
        val many = (0 until 250).associate { "stremio:movie:tt$it" to now - it }
        val pruned = DismissLog.prune(old + many, now)
        assertEquals(200, pruned.size)
        assertFalse("stremio:movie:old" in pruned)
        assertTrue("stremio:movie:tt0" in pruned)
        assertFalse("stremio:movie:tt249" in pruned)
    }

    // ── B12, the remote half: removed (or finished) on another device ──

    private fun resume(url: String, position: Long, updatedAt: Long, duration: Long = 3_000_000L) =
        WatchProgressEntity(url = url, positionMs = position, durationMs = duration, updatedAt = updatedAt, playlistId = 7)

    @Test
    fun `an account entry back at 0 00 and changed later is a removal elsewhere`() {
        assertTrue(DismissLog.remoteDismissed(offsetMs = 0, mtimeMs = 10_000L + DismissLog.SLACK_MS + 1, localUpdatedAt = 10_000L))
        // The clocks a little apart: the same moment, nothing to do.
        assertFalse(DismissLog.remoteDismissed(offsetMs = 0, mtimeMs = 10_000L + DismissLog.SLACK_MS, localUpdatedAt = 10_000L))
        // Still part way through there: not a removal (the pull's resume rules handle it).
        assertFalse(DismissLog.remoteDismissed(offsetMs = DismissLog.BARELY_STARTED_MS, mtimeMs = 99_000L, localUpdatedAt = 10_000L))
        // No _mtime: nothing to weigh.
        assertFalse(DismissLog.remoteDismissed(offsetMs = 0, mtimeMs = null, localUpdatedAt = 10_000L))
    }

    @Test
    fun `an older played row here goes when the title was dismissed elsewhere`() {
        // Watched here to 40:00 (pushed: the account's lastWatched is that moment), removed from
        // Continue watching on the phone's Stremio app a minute later.
        val film = resume("stremio:movie:tt1", position = 2_400_000, updatedAt = 1_000L)
        assertEquals(listOf("stremio:movie:tt1"), DismissLog.remoteDismissedRows(listOf(film), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 1_200L))
        // Watched there last (pulled here at the account's own lastWatched), then removed there.
        val pulled = resume("stremio:movie:tt1", position = 2_400_000, updatedAt = 1_000L)
        assertEquals(listOf("stremio:movie:tt1"), DismissLog.remoteDismissedRows(listOf(pulled), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 1_000L))
    }

    @Test
    fun `a row watched here since the removal elsewhere stays`() {
        val film = resume("stremio:movie:tt1", position = 2_400_000, updatedAt = 90_000L)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(film), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 90_100L))
        // One episode watched here since keeps the show's other resume points too.
        val older = resume("stremio:series:tt9:1:1", position = 600_000, updatedAt = 1_000L)
        val newer = resume("stremio:series:tt9:1:2", position = 600_000, updatedAt = 90_000L)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(older, newer), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 90_100L))
    }

    @Test
    fun `without the account's mtime nothing is removed`() {
        val film = resume("stremio:movie:tt1", position = 2_400_000, updatedAt = 1_000L)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(film), offsetMs = 0, mtimeMs = null, lastWatchedMs = 1_000L))
    }

    @Test
    fun `progress the account never heard of stays, whatever else changed there`() {
        // Watched here signed out (or with sync off, or offline): the account never got 40:00.
        // Adding the film to the Library later (here or elsewhere) moves its _mtime at 0:00.
        val film = resume("stremio:movie:tt1", position = 2_400_000, updatedAt = 50_000L)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(film), offsetMs = 0, mtimeMs = 120_000L, lastWatchedMs = 0L))
        // It knew of an older watch only (an episode here offline since): newer than it knows.
        val older = resume("stremio:series:tt9:1:1", position = 600_000, updatedAt = 1_000L)
        val offline = resume("stremio:series:tt9:1:2", position = 600_000, updatedAt = 50_000L)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(older, offline), offsetMs = 0, mtimeMs = 120_000L, lastWatchedMs = 1_000L))
        // The clocks a little apart still count as having heard of it.
        assertEquals(
            listOf("stremio:movie:tt1"),
            DismissLog.remoteDismissedRows(listOf(film), offsetMs = 0, mtimeMs = 120_000L, lastWatchedMs = 50_000L - DismissLog.SLACK_MS),
        )
    }

    @Test
    fun `an episode finished elsewhere takes the played rows and leaves Up next`() {
        // Here: episode 2 half watched, and episode 3 waiting in Up next (0:00, no duration).
        val played = resume("stremio:series:tt9:1:2", position = 1_200_000, updatedAt = 1_000L)
        val upNext = resume("stremio:series:tt9:1:3", position = 0, updatedAt = 2_000L, duration = 0)
        // Episode 2 finished on the TV: the account is back at 0:00, watched and changed later.
        assertEquals(
            listOf("stremio:series:tt9:1:2"),
            DismissLog.remoteDismissedRows(listOf(played, upNext), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 59_000L),
        )
    }

    @Test
    fun `an episode finished HERE never takes the show's other resume points`() {
        // Episode 1 half watched earlier; episode 2 finished here a moment ago, which pushed 0:00
        // (the account's mtime and lastWatched) and made episode 3's Up next row just after.
        val earlier = resume("stremio:series:tt9:1:1", position = 1_200_000, updatedAt = 1_000L)
        val upNext = resume("stremio:series:tt9:1:3", position = 0, updatedAt = 60_500L, duration = 0)
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(earlier, upNext), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 60_000L))
        // Only Up next rows: nothing played to remove.
        assertEquals(emptyList<String>(), DismissLog.remoteDismissedRows(listOf(upNext.copy(updatedAt = 1L)), offsetMs = 0, mtimeMs = 60_000L, lastWatchedMs = 60_000L))
    }
}
