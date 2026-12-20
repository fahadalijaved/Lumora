package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.download.DownloadItem.State
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.Video
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R2-06: the queue's order and limits, smart downloads' rules, and old saved items reading back. */
class DownloadQueueTest {

    private val hour = 60 * 60 * 1000L
    private val day = 24 * hour
    private val now = 1_800_000_000_000L

    private fun item(
        id: String,
        state: State = State.QUEUED,
        createdAt: Long = 0,
        connections: Int? = null,
        playlistId: Long? = 1,
        wifiOverride: Boolean? = null,
        key: String = "stremio:movie:$id",
        watchedAt: Long? = null,
        nextChecked: Boolean? = null,
    ) = DownloadItem(
        id = "$key|https://debrid.example/$id.mkv", title = id, subtitle = null, poster = null,
        url = "https://debrid.example/$id.mkv", state = state, createdAt = createdAt, connections = connections,
        playlistId = playlistId, wifiOverride = wifiOverride, progressKey = key, watchedAt = watchedAt, nextChecked = nextChecked,
    )

    private fun ids(list: List<String>) = list.map { it.substringBefore('|').substringAfterLast(':') }

    // ── The queue (P24) ──

    @Test fun oldestFirst() {
        // Today's list order is newest first (enqueue used to add at the head): E3, E2, E1.
        val list = listOf(item("e3", createdAt = 30), item("e2", createdAt = 20), item("e1", createdAt = 10))
        assertEquals(listOf("e1", "e2"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
    }

    @Test fun sameMomentKeepsListOrder() {
        val list = listOf(item("e1", createdAt = 5), item("e2", createdAt = 5), item("e3", createdAt = 5))
        assertEquals(listOf("e1"), ids(Downloads.nextToRun(list, max = 1, metered = false)))
        assertEquals(listOf("e1", "e2"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
    }

    @Test fun maxActiveCountsWhatRuns() {
        val list = listOf(item("a", State.RUNNING, 1), item("b", createdAt = 2), item("c", createdAt = 3))
        assertEquals(listOf("b"), ids(Downloads.nextToRun(list, max = Downloads.MAX_ACTIVE, metered = false)))
        val full = listOf(item("a", State.RUNNING, 1), item("b", State.RUNNING, 2), item("c", createdAt = 3))
        assertTrue(Downloads.nextToRun(full, max = Downloads.MAX_ACTIVE, metered = false).isEmpty())
    }

    @Test fun onlyQueuedOnesStart() {
        val list = listOf(
            item("p", State.PAUSED, 1), item("f", State.FAILED, 2), item("d", State.DONE, 3), item("q", createdAt = 4),
        )
        assertEquals(listOf("q"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
    }

    @Test fun oneConnectionPerXtreamAccount() {
        // An Xtream episode of account 7 runs: the next one of account 7 waits, others go past it.
        val list = listOf(
            item("x1", State.RUNNING, 1, connections = 1, playlistId = 7),
            item("x2", createdAt = 2, connections = 1, playlistId = 7),
            item("s1", createdAt = 3, connections = null, playlistId = 7),
        )
        assertEquals(listOf("s1"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
        val other = listOf(
            item("x1", State.RUNNING, 1, connections = 1, playlistId = 7),
            item("y1", createdAt = 2, connections = 1, playlistId = 8),
        )
        assertEquals(listOf("y1"), ids(Downloads.nextToRun(other, max = 2, metered = false)))
    }

    @Test fun twoQueuedOfOneAccountNeverStartTogether() {
        val list = listOf(
            item("x1", createdAt = 1, connections = 1, playlistId = 7),
            item("x2", createdAt = 2, connections = 1, playlistId = 7),
        )
        assertEquals(listOf("x1"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
        // Older items had no playlist: they count as one unknown account.
        val legacy = listOf(
            item("x1", createdAt = 1, connections = 1, playlistId = null),
            item("x2", createdAt = 2, connections = 1, playlistId = null),
        )
        assertEquals(listOf("x1"), ids(Downloads.nextToRun(legacy, max = 2, metered = false)))
    }

    @Test fun meteredWaitsUnlessDownloadNow() {
        val list = listOf(item("a", createdAt = 1), item("b", createdAt = 2, wifiOverride = true), item("c", createdAt = 3))
        assertEquals(listOf("b"), ids(Downloads.nextToRun(list, max = 2, metered = true)))
        assertEquals(listOf("a", "b"), ids(Downloads.nextToRun(list, max = 2, metered = false)))
        assertTrue(Downloads.nextToRun(listOf(item("a")), max = 2, metered = true).isEmpty())
    }

    // ── One download per torrent at a time (W6-DLFIX) ──

    private fun torrent(id: String, hash: String, idx: Int, state: State = State.QUEUED, createdAt: Long = 0) = DownloadItem(
        id = "stremio:series:tt1:1:$idx|$hash:$idx", title = id, subtitle = null, poster = null, url = null,
        infoHash = hash, fileIdx = idx, state = state, createdAt = createdAt, playlistId = 1, progressKey = "stremio:series:tt1:1:$idx",
    )

    @Test fun aPacksEpisodesDownloadOneAfterAnother() {
        val list = listOf(torrent("e1", "AAAA", 0, createdAt = 1), torrent("e2", "aaaa", 1, createdAt = 2), item("film", createdAt = 3))
        assertEquals(listOf(list[0].id, list[2].id), Downloads.nextToRun(list, max = 2, metered = false))
        val running = listOf(torrent("e1", "aaaa", 0, State.RUNNING, 1), torrent("e2", "aaaa", 1, createdAt = 2))
        assertTrue(Downloads.nextToRun(running, max = 2, metered = false).isEmpty())
        // The hash the player streams from the cache: its download waits.
        assertTrue(Downloads.nextToRun(listOf(torrent("e1", "aaaa", 0)), max = 2, metered = false, busyHashes = setOf("AAAA")).isEmpty())
        assertEquals(1, Downloads.nextToRun(listOf(torrent("e1", "bbbb", 0)), max = 2, metered = false, busyHashes = setOf("aaaa")).size)
    }

    // ── Enqueue (W6-DLFIX root cause 3) ──

    @Test fun aFailedDownloadOfTheSameSourceIsRetriedInPlace() {
        val failed = item("a", State.FAILED, createdAt = 5).copy(
            errorKind = DownloadItem.ErrorKind.NETWORK.name, error = "HTTP 500", path = "/m/a.mkv",
            segments = listOf(longArrayOf(10, 99)), total = 100, done = 10, etag = "\"x\"",
        )
        val other = item("b", createdAt = 9)
        val again = item("a", createdAt = 1).copy(headers = null, subtitle = "1080p · 2.1 GB", expectedBytes = 2_100_000_000)
        val plan = Downloads.planEnqueue(listOf(failed, other), again)
        assertEquals(EnqueueResult.RETRIED, plan.result)
        val row = plan.items.single { it.id == failed.id }
        assertEquals(State.QUEUED, row.state)
        assertNull(row.errorKind)
        assertNull(row.error)
        assertTrue("at the end of the queue", row.createdAt > 9)
        assertEquals("1080p · 2.1 GB", row.subtitle)
        assertEquals(2_100_000_000L, row.expectedBytes)
        // The same link: what was fetched is kept (the next run checks it against the server).
        assertEquals(10L, row.done)
        assertEquals("/m/a.mkv", row.path)
        assertEquals("\"x\"", row.etag)
        assertNull(plan.discarded)
        assertTrue(Downloads.planEnqueue(listOf(failed), again).changed)
    }

    @Test fun aRetriedErrorClipStartsFromNothing() {
        val clip = item("a", State.FAILED).copy(errorKind = DownloadItem.ErrorKind.ERROR_CLIP.name, path = "/m/a.mkv", total = 5, done = 5)
        val plan = Downloads.planEnqueue(listOf(clip), item("a"))
        assertEquals(EnqueueResult.RETRIED, plan.result)
        val row = plan.items.single()
        assertNull(row.path)
        assertEquals(0L, row.done)
        assertNull(row.segments)
        assertEquals(clip.id, plan.discarded?.id)
    }

    @Test fun aFailedCopyFromAnotherSourceIsReplaced() {
        val old = item("a", State.FAILED).copy(errorKind = DownloadItem.ErrorKind.LINK_EXPIRED.name, path = "/m/a.mkv")
        val fresh = old.copy(id = old.key + "|https://debrid.example/new.mkv", url = "https://debrid.example/new.mkv", state = State.QUEUED, errorKind = null)
        val plan = Downloads.planEnqueue(listOf(old), fresh)
        assertEquals(EnqueueResult.ADDED, plan.result)
        assertEquals(listOf(old.id), plan.replaced.map { it.id })
        assertEquals(listOf(fresh.id), plan.items.map { it.id })
    }

    @Test fun aCopyOnItsWayOrDoneIsRefusedInTheSameProfileOnly() {
        for (s in listOf(State.QUEUED, State.RUNNING, State.PAUSED)) {
            assertEquals(EnqueueResult.ON_ITS_WAY, Downloads.planEnqueue(listOf(item("a", s)), item("a")).result)
        }
        val done = item("a", State.DONE)
        assertEquals(EnqueueResult.ALREADY_HERE, Downloads.planEnqueue(listOf(done), item("a")).result)
        // Another source of the same title: still this profile's copy.
        val other = item("a").copy(id = "stremio:movie:a|https://other/a.mkv", url = "https://other/a.mkv")
        assertEquals(EnqueueResult.ALREADY_HERE, Downloads.planEnqueue(listOf(done), other).result)
        // Another profile: its own download, under its own id.
        val plan = Downloads.planEnqueue(listOf(done), item("a", playlistId = 2))
        assertEquals(EnqueueResult.ADDED, plan.result)
        assertEquals(2, plan.items.map { it.id }.distinct().size)
        // A copy from before profiles (no playlist) is everyone's.
        assertEquals(EnqueueResult.ALREADY_HERE, Downloads.planEnqueue(listOf(item("a", State.DONE, playlistId = null)), item("a", playlistId = 2)).result)
    }

    // ── Files gone, resume (W6-DLFIX root cause 10) ──

    @Test fun aDoneRowWhoseFileIsGoneIsMissingAndNoLongerBlocks() {
        val done = item("a", State.DONE).copy(path = "/m/a.mkv", total = 2_000, done = 2_000, downloaded = true)
        val kept = item("b", State.DONE).copy(path = "/m/b.mkv", downloaded = true)
        val unknown = item("c", State.DONE).copy(path = "/sd/c.mkv", downloaded = true)
        val gone = Downloads.missingPlan(listOf(done, kept, unknown)) { d ->
            when (d.path) { "/m/a.mkv" -> false; "/m/b.mkv" -> true; else -> null }
        }
        // Can't tell (the card isn't mounted): left alone.
        assertEquals(listOf(done.id), gone)
        // A row that names no file: nothing to look for, left alone.
        assertTrue(Downloads.missingPlan(listOf(item("n", State.DONE).copy(downloaded = true))) { false }.isEmpty())
        val missing = Downloads.markMissing(done)
        assertEquals(State.FAILED, missing.state)
        assertEquals(DownloadItem.ErrorKind.MISSING, missing.kind)
        assertFalse(missing.downloaded)
        assertNull(missing.path)
        // A Stremio title's file gone: another source (its old link has long expired).
        assertTrue(missing.needsNewSource)
        assertFalse(missing.canRetry)
        assertTrue(Downloads.markMissing(item("x", State.DONE, key = "http://host/movie/u/p/1.mkv")).canRetry)
        // ...and it doesn't block a new download of the title any more.
        assertEquals(EnqueueResult.ALREADY_HERE, Downloads.planEnqueue(listOf(done), item("a")).result)
        assertEquals(EnqueueResult.RETRIED, Downloads.planEnqueue(listOf(missing), item("a")).result)
    }

    @Test fun resumeLeavesDoneAlone() {
        val done = item("a", State.DONE).copy(downloaded = true)
        assertEquals(done, Downloads.resumed(done))
        assertEquals(State.RUNNING, Downloads.resumed(item("r", State.RUNNING)).state)
        assertEquals(State.QUEUED, Downloads.resumed(item("p", State.PAUSED)).state)
        val f = Downloads.resumed(item("f", State.FAILED).copy(errorKind = "NETWORK", error = "x"))
        assertEquals(State.QUEUED, f.state)
        assertNull(f.errorKind)
    }

    @Test fun badFileRetriesAndAClipAsksForAnotherSource() {
        assertTrue(item("a", State.FAILED).copy(errorKind = "BAD_FILE").canRetry)
        assertTrue(item("a", State.FAILED).copy(errorKind = "ERROR_CLIP").needsNewSource)
        assertTrue(item("a", State.FAILED).copy(errorKind = "LINK_EXPIRED").needsNewSource)
        assertFalse(item("a", State.DONE).canRetry)
        // An IPTV title has no other source to choose: a refused link is retried.
        val iptv = item("x", State.FAILED, key = "http://host/movie/u/p/1.mkv").copy(errorKind = "LINK_EXPIRED")
        assertFalse(iptv.needsNewSource)
        assertTrue(iptv.canRetry)
    }

    // ── Two profiles, one torrent file (review: one profile's Delete took the other's film) ──

    @Test fun aFileAnotherRowNamesIsNeverDeletedWithIt() {
        val path = "/m/Lumora/torrents/Pack/Show.S01E01.mkv"
        val a = torrent("e1", "aaaa", 0, State.DONE).copy(path = path)
        // Profile 2's copy of the same source: its own id, the same file on disk.
        val b = a.copy(id = a.id + "#2", playlistId = 2)
        assertTrue(Downloads.sharesFile(listOf(a, b), b))
        assertTrue(Downloads.sharesFile(listOf(a, b), a))
        // Alone, it goes with its row.
        assertFalse(Downloads.sharesFile(listOf(b), b))
        // Another episode of the pack is another file.
        assertFalse(Downloads.sharesFile(listOf(a, torrent("e2", "aaaa", 1, State.DONE).copy(path = "/m/Lumora/torrents/Pack/Show.S01E02.mkv")), a))
        // A copy moved to the chosen folder is its own; a row with no file yet holds nothing...
        assertFalse(Downloads.sharesFile(listOf(a.copy(id = "x", path = "content://tree/doc/1"), b), b))
        assertFalse(Downloads.sharesFile(listOf(a.copy(id = "x", path = null, state = State.FAILED), b), b))
        // ...unless it is starting on that very file right now.
        assertTrue(Downloads.sharesFile(listOf(a.copy(id = "x", path = null, state = State.RUNNING), b), b))
        // A direct link's file is reserved per row: the same name never comes up, but the same path does count.
        val d = item("f", State.DONE).copy(path = "/m/Lumora/Film.mkv")
        assertTrue(Downloads.sharesFile(listOf(d, d.copy(id = "y")), d))
        assertFalse(Downloads.sharesFile(listOf(d, d.copy(id = "y", path = "/m/Lumora/Film (2).mkv")), d))
    }

    // ── The network (W6-DLFIX root cause 7) ──

    @Test fun noNetworkIsIgnoredAndTheHoldWaitsOutTheGrace() {
        val hold = WifiHold(graceMs = 12_000, initial = false)
        // Wi-Fi drops: no network is unknown, not metered.
        assertFalse(hold.report(null, 0).changed)
        assertFalse(hold.metered)
        // Mobile data: metered, but what runs is held only after the grace period.
        assertTrue(hold.report(true, 1_000).changed)
        assertTrue(hold.metered)
        assertFalse(hold.holdDue(6_000))
        assertTrue(hold.settling(6_000))
        assertTrue(hold.holdDue(13_000))
        assertFalse(hold.settling(13_000))
        // No network again: still metered (the last value), nothing changes.
        assertFalse(hold.report(null, 14_000).changed)
        assertTrue(hold.metered)
        // Wi-Fi is back: the waiting notice goes, the hold is off.
        val back = hold.report(false, 15_000)
        assertTrue(back.changed)
        assertTrue(back.cancelWaiting)
        assertFalse(hold.holdDue(40_000))
        // Back within the grace: never held.
        assertTrue(hold.report(true, 50_000).changed)
        assertTrue(hold.report(false, 55_000).cancelWaiting)
        assertFalse(hold.holdDue(70_000))
    }

    @Test fun aVpnIsJudgedByTheNetworkUnderIt() {
        assertFalse(Downloads.meteredBehindVpn(own = true, underlying = listOf(false)))
        assertTrue(Downloads.meteredBehindVpn(own = false, underlying = listOf(true)))
        assertFalse(Downloads.meteredBehindVpn(own = true, underlying = listOf(true, false)))
        assertTrue(Downloads.meteredBehindVpn(own = true, underlying = emptyList()))
    }

    // ── An old link picked again (W6-DLFIX root cause 9) ──

    @Test fun anOldOrElsewherePickedStremioLinkIsPickedAgain() {
        val picked = item("a").copy(pickedAt = now, pickedOn = "cellular")
        assertFalse(Downloads.pickIsStale(picked, now + 10 * 60_000L, "cellular"))
        assertTrue("on another network", Downloads.pickIsStale(picked, now + 60_000L, "wifi"))
        assertTrue("long ago", Downloads.pickIsStale(picked, now + Downloads.REPICK_AFTER_MS + 1, "cellular"))
        // Unknown now (no network): only the age counts.
        assertFalse(Downloads.pickIsStale(picked, now + 60_000L, null))
        // Never: an Xtream link, a torrent, a finished one, an old row with no pick time.
        assertFalse(Downloads.pickIsStale(item("x", key = "http://host/movie/u/p/1.mkv").copy(pickedAt = 0), now, "wifi"))
        assertFalse(Downloads.pickIsStale(torrent("t", "aaaa", 0).copy(pickedAt = 0), now, "wifi"))
        assertFalse(Downloads.pickIsStale(picked.copy(downloaded = true), now + Downloads.REPICK_AFTER_MS + 1, "wifi"))
        assertFalse(Downloads.pickIsStale(item("old"), now, "wifi"))
    }

    @Test fun aLinkPickedAgainIsTheSameRelease() {
        fun stream(addon: String, group: String?, title: String, url: String = "https://debrid.example/new.mkv") = StreamItem(
            addonName = addon, name = null, title = title, url = url, infoHash = null, ytId = null,
            externalUrl = null, headers = emptyMap(), bingeGroup = group, filename = null,
        )
        val ep = item("e").copy(addonName = "Torrentio", bingeGroup = "torrentio|1080p|pack", expectedBytes = 2_100_000_000)
        assertTrue(Downloads.sameFamily(ep, stream("Torrentio", "torrentio|1080p|pack", "x 💾 2.1 GB")))
        assertFalse("another pack", Downloads.sameFamily(ep, stream("Torrentio", "torrentio|2160p|pack", "x 💾 2.1 GB")))
        assertFalse("another addon", Downloads.sameFamily(ep, stream("Comet", "torrentio|1080p|pack", "x 💾 2.1 GB")))
        // No binge group: the advertised size decides (within 15%).
        val film = item("f").copy(addonName = "Torrentio", expectedBytes = 2_100_000_000)
        assertTrue(Downloads.sameFamily(film, stream("Torrentio", null, "x 💾 2.2 GB")))
        assertFalse(Downloads.sameFamily(film, stream("Torrentio", null, "x 💾 19.8 GB")))
        assertFalse("nothing to compare", Downloads.sameFamily(film.copy(expectedBytes = null), stream("Torrentio", null, "x 💾 2.1 GB")))
        assertFalse("a torrent", Downloads.sameFamily(ep, stream("Torrentio", "torrentio|1080p|pack", "x", url = "magnet:?xt=urn:btih:aa")))
    }

    // ── The summary for the UI (W6-DLFIX) ──

    @Test fun theSummaryCountsPerProfileAndGivesTheFraction() {
        val list = listOf(
            item("r", State.RUNNING, createdAt = 1).copy(total = 3_000, done = 1_000),
            item("q", State.QUEUED, createdAt = 2).copy(total = 0),
            item("p", State.PAUSED, createdAt = 3),
            item("f", State.FAILED, createdAt = 4),
            item("d", State.DONE, createdAt = 5),
            item("old", State.DONE, createdAt = 6, playlistId = null),
            item("other", State.RUNNING, createdAt = 7, playlistId = 2).copy(total = 100, done = 99),
        )
        val s = DownloadSummary.of(list, playlistId = 1, holdsForWifi = false)
        assertEquals(2, s.active)
        assertEquals(0, s.waitingForWifi)
        assertEquals(1, s.paused)
        assertEquals(1, s.failed)
        assertEquals(2, s.done)
        assertEquals(3_000L, s.bytesTotal)
        assertEquals(0.33f, s.fraction!!, 0.0001f)
        assertEquals("old", s.newest?.title)
        assertTrue(s.hasAny)
        // On mobile data with Wi-Fi only: the queued one waits.
        val held = DownloadSummary.of(list, 1, holdsForWifi = true)
        assertEquals(1, held.active)
        assertEquals(1, held.waitingForWifi)
        // A few bytes more is the same summary (it moves in whole percents).
        val moved = list.map { if (it.title == "r") it.copy(done = 1_001) else it }
        assertEquals(s, DownloadSummary.of(moved, 1, false))
        assertTrue(DownloadSummary.of(list, 1, false) != DownloadSummary.of(list.map { if (it.title == "r") it.copy(done = 2_000) else it }, 1, false))
        // No total known: no fraction. Nothing: empty.
        assertNull(DownloadSummary.of(listOf(item("q", State.QUEUED)), 1, false).fraction)
        assertEquals(DownloadSummary.EMPTY, DownloadSummary.of(emptyList(), 1, false))
        assertFalse(DownloadSummary.of(listOf(item("x", playlistId = 2)), 1, false).hasAny)
    }

    // ── Delete watched downloads (P45) ──

    @Test fun deletedADayAfterTheTick() {
        assertFalse(Downloads.watchedLongEnough(seenAt = now - 23 * hour, since = null, now = now))
        assertTrue(Downloads.watchedLongEnough(seenAt = now - day, since = null, now = now))
        // Ticked long ago, the setting turned on an hour ago: a day from the setting.
        assertFalse(Downloads.watchedLongEnough(seenAt = now - 30 * day, since = now - hour, now = now))
        assertTrue(Downloads.watchedLongEnough(seenAt = now - 30 * day, since = now - 25 * hour, now = now))
    }

    @Test fun tickPlanNotesTicksAndDeletes() {
        val ticked = setOf("stremio:movie:new", "stremio:movie:old", "stremio:movie:pre")
        val list = listOf(
            item("new", State.DONE),
            item("old", State.DONE, watchedAt = now - 2 * day, nextChecked = true),
            item("pre", State.DONE, watchedAt = Downloads.PRE_WATCHED, nextChecked = true),
            item("unticked", State.DONE, watchedAt = now - hour, nextChecked = true),
            // Not finished: nothing to do with it.
            item("running", State.RUNNING),
        )
        val plan = Downloads.tickPlan(list, { it.key in ticked }, now, deleteWatched = true, deleteSince = now - 3 * day, nextEpisode = false)
        assertEquals(listOf("new"), ids(plan.seen))
        assertEquals(listOf("unticked"), ids(plan.cleared))
        // Watched two days ago: goes. Just seen: not yet. Ticked before it was downloaded: never.
        assertEquals(listOf("old"), ids(plan.delete))
        // A film has no next episode: looked at once, never again.
        assertEquals(listOf("new"), ids(plan.looked))
        assertTrue(plan.next.isEmpty())
    }

    @Test fun tickPlanKeepsEverythingWithDeleteOff() {
        val list = listOf(item("old", State.DONE, watchedAt = now - 10 * day, nextChecked = true))
        val plan = Downloads.tickPlan(list, { true }, now, deleteWatched = false, deleteSince = null, nextEpisode = false)
        assertTrue(plan.delete.isEmpty())
        assertTrue(plan.isEmpty)
    }

    @Test fun tickPlanNextEpisodeOnlyForStremioEpisodes() {
        val ep = item("ep", State.DONE, key = "stremio:series:tt1:1:3")
        val iptv = item("iptv", State.DONE, key = "http://host/series/u/p/55.mkv").copy(showKey = "http://host/s", season = 1, episode = 3)
        val film = item("film", State.DONE)
        val done = item("done", State.DONE, key = "stremio:series:tt1:1:2", watchedAt = now - hour, nextChecked = true)
        val list = listOf(ep, iptv, film, done)
        val on = Downloads.tickPlan(list, { true }, now, deleteWatched = false, deleteSince = null, nextEpisode = true)
        assertEquals(listOf(ep.id), on.next)
        assertEquals(listOf(iptv.id, film.id), on.looked)
        // Off: looked at, so turning it on later doesn't fetch the next of old ticks.
        val off = Downloads.tickPlan(list, { true }, now, deleteWatched = false, deleteSince = null, nextEpisode = false)
        assertTrue(off.next.isEmpty())
        assertEquals(listOf(ep.id, iptv.id, film.id), off.looked)
    }

    // ── Download the next episode (P45) ──

    private fun video(s: Int, e: Int, released: String? = "2020-01-01T00:00:00.000Z") =
        Video(id = "tt1:$s:$e", title = "Episode $e", season = s, episode = e, released = released, thumbnail = "https://episodes.example/$s/$e.jpg", overview = null)

    private fun key(s: Int, e: Int) = "stremio:series:tt1:$s:$e"

    @Test fun nextEpisodeSkipsWatchedCopiesAndUnaired() {
        val videos = listOf(video(1, 4), video(1, 1), video(1, 2), video(1, 3), video(1, 5, released = "2099-01-01T00:00:00.000Z"))
        val watched = setOf(key(1, 2))
        val copies = setOf(key(1, 3))
        val next = Downloads.nextEpisodeToFetch(videos, season = 1, episode = 1, watched = { it in watched }, copies = copies, now = now)
        assertEquals("tt1:1:4", next?.id)
        // After E4 only E5 is left, and it hasn't aired.
        assertNull(Downloads.nextEpisodeToFetch(videos, 1, 4, { false }, emptySet(), now))
    }

    @Test fun nextEpisodeRollsIntoTheNextSeasonNotTheSpecials() {
        val videos = listOf(video(0, 1), video(1, 9), video(1, 10), video(2, 1))
        assertEquals("tt1:2:1", Downloads.nextEpisodeToFetch(videos, 1, 10, { false }, emptySet(), now)?.id)
        // In the specials, the specials come first.
        val specials = listOf(video(0, 1), video(0, 2), video(1, 1))
        assertEquals("tt1:0:2", Downloads.nextEpisodeToFetch(specials, 0, 1, { false }, emptySet(), now)?.id)
    }

    @Test fun aheadCountsUnwatchedCopiesAfterTheTickedOne() {
        val show = "stremio:series:tt1"
        val list = listOf(
            item("a", State.DONE, key = key(1, 1)),
            item("b", State.DONE, key = key(1, 2)),
            item("c", State.QUEUED, key = key(1, 3)),
            item("d", State.FAILED, key = key(1, 4)),
            item("e", State.DONE, key = key(2, 1)),
            item("other", State.DONE, key = "stremio:series:tt2:1:5"),
        )
        // E2 is watched, E4 failed (no copy): E3 and S2E1 wait.
        assertEquals(2, Downloads.aheadOf(list, show, 1, 1, { it == key(1, 2) }))
        assertEquals(0, Downloads.aheadOf(list, show, 2, 1, { false }))
    }

    @Test fun episodeKeysOfEveryIdShape() {
        assertEquals(Triple("stremio:series:tt1", 1, 3), Downloads.episodeKey("stremio:series:tt1:1:3"))
        assertEquals(Triple("stremio:series:tmdb:1399", 2, 5), Downloads.episodeKey("stremio:series:tmdb:1399:2:5"))
        // Anime ids have no season: each anime is its own show, the episode under season 0.
        assertEquals(Triple("stremio:series:kitsu:7442", 0, 5), Downloads.episodeKey("stremio:series:kitsu:7442:5"))
        assertEquals(Triple("stremio:series:kitsu:11", 0, 2), Downloads.episodeKey("stremio:series:kitsu:11:2"))
        assertTrue(Downloads.seasonless("stremio:series:kitsu:7442:5"))
        assertFalse(Downloads.seasonless("stremio:series:tt1:0:3"))
        // A show's own key and a film: no episode.
        assertNull(Downloads.episodeKey("stremio:series:kitsu:7442"))
        assertNull(Downloads.episodeKey("stremio:series:tt1"))
        assertNull(Downloads.episodeKey("stremio:movie:tt1"))
    }

    @Test fun aKitsuDownloadSavedWithTheOldFieldsReadsFromItsKey() {
        val d = item("e5", State.DONE, key = "stremio:series:kitsu:7442:5")
            .copy(showKey = "stremio:series:kitsu", season = 7442, episode = 5)
        assertEquals(Triple("stremio:series:kitsu:7442", 0, 5), Downloads.episodeOf(d))
    }

    // ── Saved items ──

    @Test fun anOldSavedItemReadsBackWithoutTheNewFields() {
        val json = """[{"id":"stremio:series:tt1:1:3|https://x/e3.mkv","title":"Show · S1 · E3","subtitle":"Pilot · 1080p",
            |"url":"https://x/e3.mkv","total":2000000000,"done":2000000000,"state":"DONE","createdAt":5,"downloaded":true,
            |"progressKey":"stremio:series:tt1:1:3","playlistId":3,"showKey":"stremio:series:tt1","season":1,"episode":3}]""".trimMargin()
        val list = Gson().fromJson<List<DownloadItem>>(json, object : TypeToken<List<DownloadItem>>() {}.type)
        val d = list.single()
        assertNull(d.addonName)
        assertNull(d.bingeGroup)
        assertNull(d.still)
        assertNull(d.wifiOverride)
        assertNull(d.watchedAt)
        assertNull(d.nextChecked)
        // W6-DLFIX's fields too.
        assertNull(d.expectedBytes)
        assertNull(d.finalUrl)
        assertNull(d.etag)
        assertNull(d.contentType)
        assertNull(d.pickedAt)
        assertNull(d.repicked)
        assertEquals(State.DONE, d.state)
        assertEquals("stremio:series:tt1:1:3", d.key)
        assertEquals(Triple("stremio:series:tt1", 1, 3), Downloads.episodeOf(d))
        // It takes part in the queue's rules like a new one.
        assertTrue(Downloads.nextToRun(listOf(d.copy(state = State.QUEUED)), 2, metered = true).isEmpty())
    }

    @Test fun newFieldsSurviveARoundTrip() {
        val d = item("a", State.DONE, wifiOverride = true, watchedAt = 42, nextChecked = true)
            .copy(addonName = "Torrentio", bingeGroup = "torrentio|pack", still = "https://still.example/a.jpg")
        val back = Gson().fromJson<List<DownloadItem>>(Gson().toJson(listOf(d)), object : TypeToken<List<DownloadItem>>() {}.type).single()
        assertEquals("Torrentio", back.addonName)
        assertEquals("torrentio|pack", back.bingeGroup)
        assertEquals("https://still.example/a.jpg", back.still)
        assertEquals(true, back.wifiOverride)
        assertEquals(42L, back.watchedAt)
        assertEquals(true, back.nextChecked)
    }

    @Test fun ofKeepsTheSourcesAddonPackAndStill() {
        val s = StreamItem(
            addonName = "Torrentio", name = "Torrentio\n1080p", title = "Show.S01E03.1080p.WEB 💾 1.2 GB", url = "https://debrid.example/e3.mkv",
            infoHash = null, ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = "torrentio|1080p|pack", filename = null,
        )
        val d = DownloadItem.of(s, "Show · S1 · E3", "Pilot", "https://poster", "stremio:series:tt1:1:3", 3, 9, still = "https://still")
        assertEquals("Torrentio", d.addonName)
        assertEquals("torrentio|1080p|pack", d.bingeGroup)
        assertEquals("https://still", d.still)
        assertEquals("stremio:series:tt1", d.showKey)
        assertEquals("Show", d.showTitle)
        assertEquals(1, d.season)
        assertEquals(3, d.episode)
        // Called as before (no still): none.
        assertNull(DownloadItem.of(s, "Film", null, null, "stremio:movie:tt9", 3, 9).still)
        // The advertised size (W6-DLFIX): behaviorHints.videoSize, else the title's.
        assertEquals(1_200_000_000L, d.expectedBytes)
        val hinted = s.copy(title = "Show.S01E03.1080p.WEB", videoSize = 1_234_567_890L)
        assertEquals(1_234_567_890L, DownloadItem.of(hinted, "Film", null, null, "stremio:movie:tt9", 3, 9).expectedBytes)
        assertNull(DownloadItem.of(s.copy(title = "no size"), "Film", null, null, "stremio:movie:tt9", 3, 9).expectedBytes)
        // An episode of a pack whose text gives the pack's size: the file's own size wins (the
        // gate measured a 2 GB episode against 45 GB and refused it before a byte was fetched).
        val pack = s.copy(title = "Show.S01.1080p.WEB pack 💾 45 GB", videoSize = 2_000_000_000L)
        val ep = DownloadItem.of(pack, "Show · S1 · E3", null, null, "stremio:series:tt1:1:3", 3, 9)
        assertEquals(2_000_000_000L, ep.expectedBytes)
        assertFalse(DownloadGate.tooSmallFor(2_000_000_000L, ep.expectedBytes))
    }
}
