package com.fahadali.lumora.data.torrent

import com.fahadali.lumora.data.torrent.TorrentOwners.DownloadJoin
import com.fahadali.lumora.data.torrent.TorrentOwners.PackFile
import com.fahadali.lumora.data.torrent.TorrentOwners.Pause
import com.fahadali.lumora.data.torrent.TorrentOwners.Release
import com.fahadali.lumora.data.torrent.TorrentOwners.StreamJoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W6-DLFIX root cause 4: one handle per infohash, shared by the stream and the downloads of a
 * pack's files. Before, leaving the player removed a download's torrent WITH its files, and the
 * episodes of a pack shared one download (E1's path and size).
 */
class TorrentOwnersTest {
    private val cache = "/data/user/0/com.fahadali.lumora/cache/torrents"
    private val movies = "/storage/emulated/0/Android/data/com.fahadali.lumora/files/Movies/Lumora/torrents"
    private val h = "abcdef0123456789abcdef0123456789abcdef01"

    @Test fun aStreamJoiningADownloadsHashIsNotOwnedAndStopKeepsTheHandle() {
        val o = TorrentOwners()
        assertEquals(DownloadJoin.MADE, o.downloadStarts(h, movies))
        o.downloadFile(h, 2)
        assertEquals(StreamJoin.JOINED, o.streamStarts(h, cache))
        o.streamFile(h, 2)
        assertEquals(Release.Keep, o.streamLeaves(h, cache))
        // The download still holds it; when it leaves, the handle goes, its files stay.
        assertEquals(Release.Remove(deleteFiles = false), o.downloadLeaves(h, 2, cache))
    }

    @Test fun aSecondFileOfAPackGetsItsOwnPathAndSize() {
        val o = TorrentOwners()
        val pack = listOf(
            PackFile(0, "$movies/Show S01/Show.S01E01.mkv", 1_400_000_000),
            PackFile(1, "$movies/Show S01/Show.S01E02.mkv", 1_300_000_000),
            PackFile(2, "$movies/Show S01/sample.txt", 1_000),
        )
        assertEquals(DownloadJoin.MADE, o.downloadStarts(h, movies))
        val e1 = TorrentOwners.pick(pack, 0)!!
        o.downloadFile(h, e1.index)
        assertEquals(DownloadJoin.SHARED, o.downloadStarts(h, movies))
        val e2 = TorrentOwners.pick(pack, 1)!!
        o.downloadFile(h, e2.index)
        assertNotEquals(e1.path, e2.path)
        assertEquals(1_300_000_000L, e2.size)
        assertEquals(mapOf(0 to false, 1 to false), o.downloadFiles(h))
        // No index given: the largest video, never the text file.
        assertEquals(0, TorrentOwners.pick(pack, null)!!.index)
        assertNull(TorrentOwners.pick(listOf(pack[2]), null))
        assertEquals(2, TorrentOwners.pick(listOf(pack[2]), null, anyFile = true)!!.index)
    }

    @Test fun theLastOwnerLeavingRemovesWithoutDeleteFiles() {
        val o = TorrentOwners()
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        o.downloadStarts(h, movies); o.downloadFile(h, 1)
        // E1 finished: only its file stops; E2 keeps the handle.
        assertEquals(Release.Keep, o.downloadLeaves(h, 0, cache))
        assertEquals(Release.Remove(deleteFiles = false), o.downloadLeaves(h, 1, cache))
        assertFalse(o.hasDownloads(h))
    }

    @Test fun deleteFilesOnlyForAStreamOwnedCacheHandle() {
        val o = TorrentOwners()
        assertEquals(StreamJoin.MADE, o.streamStarts(h, cache))
        assertEquals(Release.Remove(deleteFiles = true), o.streamLeaves(h, cache))
        // A download's handle, even one saved in the cache folder: never with its files.
        val p = TorrentOwners()
        p.downloadStarts(h, cache); p.downloadFile(h, 0)
        assertEquals(Release.Remove(deleteFiles = false), p.downloadLeaves(h, 0, cache))
        // A stream handle somewhere else: not deleted either.
        val q = TorrentOwners()
        q.streamStarts(h, movies)
        assertEquals(Release.Remove(deleteFiles = false), q.streamLeaves(h, cache))
    }

    @Test fun aDownloadWaitsWhileTheStreamHoldsTheHashInTheCache() {
        val o = TorrentOwners()
        o.streamStarts(h, cache)
        assertEquals(h, o.streamingFromCache(cache))
        assertEquals(DownloadJoin.STREAMING, o.downloadStarts(h, movies))
        assertEquals(Release.Remove(deleteFiles = true), o.streamLeaves(h, cache))
        assertNull(o.streamingFromCache(cache))
        assertEquals(DownloadJoin.MADE, o.downloadStarts(h, movies))
    }

    @Test fun aFailedStartLeavesNoRecord() {
        val o = TorrentOwners()
        assertEquals(DownloadJoin.MADE, o.downloadStarts(h, movies))
        assertTrue(o.hasDownloads(h))
        assertEquals(Release.Remove(deleteFiles = false), o.downloadFailed(h, cache))
        assertFalse(o.hasDownloads(h))
    }

    @Test fun pausingPausesTheHandleOnlyWhenNothingElseRunsOnIt() {
        val o = TorrentOwners()
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        o.downloadStarts(h, movies); o.downloadFile(h, 1)
        assertEquals(Pause.FILE, o.pause(h, 0))
        assertFalse(o.allPaused(h))
        assertEquals(Pause.HANDLE, o.pause(h, 1))
        assertTrue(o.allPaused(h))
        // The stream on it: a paused download only stops its own file.
        o.resume(h, 1)
        o.streamStarts(h, cache)
        assertEquals(Pause.FILE, o.pause(h, 1))
        assertFalse("the stream runs on it", o.allPaused(h))
        o.streamLeaves(h, cache)
        assertTrue(o.allPaused(h))
        assertEquals(Pause.NONE, o.pause(h, 9))
    }

    // ── A stream joining a download's handle (review: leftovers and paused episodes) ──

    @Test fun aFileTheStreamCreatedOnADownloadsHandleGoesWithTheHandle() {
        val noted = ArrayList<List<String>>()
        val o = TorrentOwners(onLeftovers = { noted += it })
        val e2 = "$movies/Show S01/Show.S01E02.mkv"
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        assertEquals(StreamJoin.JOINED, o.streamStarts(h, cache))
        o.streamFile(h, 1, created = e2)
        assertEquals(listOf(e2), o.leftoverPaths())
        assertEquals(listOf(e2), noted.last())
        // The stream leaves: the download still runs on the handle, the file waits for it to go.
        assertEquals(Release.Keep, o.streamLeaves(h, cache))
        assertEquals(Release.Remove(deleteFiles = false, leftovers = listOf(e2)), o.downloadLeaves(h, 0, cache))
        assertTrue(o.leftoverPaths().isEmpty())
        assertEquals(emptyList<String>(), noted.last())
    }

    @Test fun aFileThatWasThereOrIsADownloadsIsNeverALeftover() {
        val o = TorrentOwners()
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        o.streamStarts(h, cache)
        // Already on disk (a finished episode): not the stream's to delete.
        o.streamFile(h, 1, created = null)
        // The download's own file: never.
        o.streamFile(h, 0, created = "$movies/E1.mkv")
        assertTrue(o.leftoverPaths().isEmpty())
        o.streamLeaves(h, cache)
        assertEquals(Release.Remove(deleteFiles = false), o.downloadLeaves(h, 0, cache))
        // A handle the stream made in the cache: everything goes with DELETE_FILES anyway.
        val c = TorrentOwners()
        c.streamStarts(h, cache)
        c.streamFile(h, 0, created = "$cache/x/E1.mkv")
        assertEquals(Release.Remove(deleteFiles = true), c.streamLeaves(h, cache))
    }

    @Test fun aDownloadOfTheStreamedFileKeepsIt() {
        val o = TorrentOwners()
        val e2 = "$movies/Show S01/Show.S01E02.mkv"
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        o.streamStarts(h, cache)
        o.streamFile(h, 1, created = e2)
        // The user downloads the episode they are watching: what the stream fetched is the download's.
        assertEquals(DownloadJoin.SHARED, o.downloadStarts(h, movies))
        o.downloadFile(h, 1)
        assertTrue(o.leftoverPaths().isEmpty())
        o.streamLeaves(h, cache)
        assertEquals(Release.Keep, o.downloadLeaves(h, 0, cache))
        assertEquals(Release.Remove(deleteFiles = false), o.downloadLeaves(h, 1, cache))
    }

    @Test fun pausedEpisodesAreTheOnesTheStreamQuiets() {
        val o = TorrentOwners()
        o.downloadStarts(h, movies); o.downloadFile(h, 0)
        o.downloadStarts(h, movies); o.downloadFile(h, 1)
        o.downloadStarts(h, movies); o.downloadFile(h, 2)
        o.pause(h, 0)
        assertEquals(Pause.HANDLE, run { o.pause(h, 1); o.pause(h, 2) })
        o.resume(h, 2)
        // Paused (or held for Wi-Fi): 0 and 1. The stream plays 1: only 0 is quieted for it.
        assertEquals(listOf(0, 1), o.pausedFiles(h, except = null))
        assertEquals(listOf(0), o.pausedFiles(h, except = 1))
        assertTrue(o.pausedFiles("ffff", except = null).isEmpty())
    }
}
