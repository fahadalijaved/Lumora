package com.fahadali.lumora.ui.details

import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.EnqueueResult
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.player.QueuePlay
import com.fahadali.lumora.ui.downloads.DownloadPlayback
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W6-POLISH: the title page's Download face (none, on its way, done, failed) and what a tap on it
 * does, the honest words of every Download (added, downloading again, already downloading,
 * already downloaded), a season's real count, and the player's key for a downloaded IPTV title.
 */
class DownloadFaceRulesTest {

    private val film = "stremio:movie:tt1375666"
    private val xtreamFilm = "http://iptv.example.com/movie/user/pass/4242.mkv"

    private fun item(
        key: String = film,
        state: DownloadItem.State,
        kind: DownloadItem.ErrorKind? = null,
        done: Long = 0,
        total: Long = 0,
    ) = DownloadItem(
        id = "$key|https://dl.example.com/x.mkv", title = "Inception", subtitle = null, poster = null,
        url = "https://dl.example.com/x.mkv", state = state, errorKind = kind?.name, done = done, total = total,
        progressKey = key, playlistId = 7,
    )

    // ── The face ──

    @Test fun noDownloadIsPlainDownload() {
        val f = DownloadFaceRules.face(null)
        assertEquals(DownloadFaceRules.NONE, f.state)
        assertEquals(R.string.download, f.label)
        assertFalse(f.reason)
        assertFalse(f.queued)
    }

    @Test fun runningQueuedAndPausedAreOnTheirWay() {
        val running = DownloadFaceRules.face(item(state = DownloadItem.State.RUNNING, done = 42, total = 100))
        assertEquals(DownloadFaceRules.ON_ITS_WAY, running.state)
        assertEquals(R.string.downloading, running.label)
        assertEquals(0.42f, running.progress, 0.001f)
        assertFalse(running.queued)
        val queued = DownloadFaceRules.face(item(state = DownloadItem.State.QUEUED))
        assertEquals(DownloadFaceRules.ON_ITS_WAY, queued.state)
        assertTrue(queued.queued)
        // No total yet: no made-up percent (the ring shows its track, or turns while it runs).
        assertEquals(DownloadFaceRules.UNKNOWN, queued.progress, 0f)
        val paused = DownloadFaceRules.face(item(state = DownloadItem.State.PAUSED, done = 10, total = 100))
        assertEquals(DownloadFaceRules.ON_ITS_WAY, paused.state)
        // Paused says so, and its ring lies still like a queued one's.
        assertEquals(R.string.dlr1_face_paused, paused.label)
        assertTrue(paused.queued)
        assertEquals(0.1f, paused.progress, 0.001f)
    }

    @Test fun doneIsDownloaded() {
        val f = DownloadFaceRules.face(item(state = DownloadItem.State.DONE, done = 100, total = 100))
        assertEquals(DownloadFaceRules.DONE, f.state)
        assertEquals(R.string.downloaded, f.label)
        assertFalse(f.reason)
    }

    @Test fun failedSaysWhatATapDoes() {
        for (kind in listOf(null) + DownloadItem.ErrorKind.entries) {
            val d = item(state = DownloadItem.State.FAILED, kind = kind)
            val f = DownloadFaceRules.face(d)
            assertEquals("$kind", DownloadFaceRules.FAILED, f.state)
            // Never plain "Download", never the status: what the tap does (the error glyph says it failed).
            assertEquals("$kind", if (d.needsNewSource) R.string.dlr1_face_new_source else R.string.download_retry, f.label)
            assertEquals("$kind", if (d.needsNewSource) DownloadFaceRules.Tap.NEW_SOURCE else DownloadFaceRules.Tap.RETRY, DownloadFaceRules.tap(d, canPick = true))
            // Its description is the reason (DownloadText.reason), not the label.
            assertTrue("$kind", f.reason)
        }
        // An IPTV film's failure is always a retry.
        val iptv = DownloadFaceRules.face(item(key = xtreamFilm, state = DownloadItem.State.FAILED, kind = DownloadItem.ErrorKind.LINK_EXPIRED))
        assertEquals(R.string.download_retry, iptv.label)
    }

    // ── The group's labels: one size, one line, never cut while the row has room ──

    @Test fun theGroupSharesItsRoomSoEveryLabelFits() {
        // Every face fits an equal share: equal shares (the group as it always was).
        assertArrayEquals(floatArrayOf(68f, 68f, 68f), ActionWidths.of(floatArrayOf(40f, 60f, 50f), 204f)!!, 0.001f)
        // "Downloading" on the cover screen (5 actions in 344dp): it takes what it needs, the others share the rest.
        val w = ActionWidths.of(floatArrayOf(46f, 55f, 42f, 82f, 37f), 344f)!!
        assertEquals(82f, w[3], 0.001f)
        for (i in listOf(0, 1, 2, 4)) assertEquals(65.5f, w[i], 0.001f)
        assertEquals(344f, w.sum(), 0.01f)
        // A second round: a face that fitted the first share but not the smaller one takes its own too.
        val w2 = ActionWidths.of(floatArrayOf(10f, 30f, 70f), 120f)!!
        assertEquals(70f, w2[2], 0.001f)
        assertEquals(30f, w2[1], 0.001f)
        assertEquals(20f, w2[0], 0.001f)
        // The other one keeps the rest, which still holds its face.
        assertArrayEquals(floatArrayOf(54f, 60f), ActionWidths.of(floatArrayOf(50f, 60f), 114f)!!, 0.001f)
        // Too much for the row: the labels must get smaller (the whole group, together).
        assertNull(ActionWidths.of(floatArrayOf(80f, 80f), 150f))
        assertEquals(0, ActionWidths.of(FloatArray(0), 100f)!!.size)
    }

    // ── A tap on it ──

    @Test fun tapsByState() {
        assertEquals(DownloadFaceRules.Tap.START, DownloadFaceRules.tap(null, canPick = true))
        assertEquals(DownloadFaceRules.Tap.MENU, DownloadFaceRules.tap(item(state = DownloadItem.State.DONE), canPick = true))
        for (s in listOf(DownloadItem.State.RUNNING, DownloadItem.State.QUEUED, DownloadItem.State.PAUSED)) {
            assertEquals("$s", DownloadFaceRules.Tap.OPEN_DOWNLOADS, DownloadFaceRules.tap(item(state = s), canPick = true))
        }
    }

    @Test fun failedStremioLinkPicksAnotherSource() {
        for (kind in listOf(DownloadItem.ErrorKind.LINK_EXPIRED, DownloadItem.ErrorKind.ERROR_CLIP, DownloadItem.ErrorKind.MISSING)) {
            val d = item(state = DownloadItem.State.FAILED, kind = kind)
            assertEquals("$kind", DownloadFaceRules.Tap.NEW_SOURCE, DownloadFaceRules.tap(d, canPick = true))
            // No sources list on this page: Downloads, at the item.
            assertEquals("$kind", DownloadFaceRules.Tap.OPEN_AT_ITEM, DownloadFaceRules.tap(d, canPick = false))
        }
    }

    @Test fun failedThatRetryMayFixGoesBackInTheQueue() {
        for (kind in listOf(DownloadItem.ErrorKind.NETWORK, DownloadItem.ErrorKind.NO_PEERS, DownloadItem.ErrorKind.STORAGE_FULL, null)) {
            assertEquals("$kind", DownloadFaceRules.Tap.RETRY, DownloadFaceRules.tap(item(state = DownloadItem.State.FAILED, kind = kind), canPick = true))
        }
        // An IPTV title has no other source: even a refused link is tried again.
        for (kind in DownloadItem.ErrorKind.entries) {
            val d = item(key = xtreamFilm, state = DownloadItem.State.FAILED, kind = kind)
            assertEquals("$kind", DownloadFaceRules.Tap.RETRY, DownloadFaceRules.tap(d, canPick = false))
        }
    }

    // ── The words ──

    @Test fun fourResultsFourWordings() {
        assertEquals(DownloadFaceRules.Notice(R.string.download_added, view = false), DownloadFaceRules.notice(EnqueueResult.ADDED))
        assertEquals(DownloadFaceRules.Notice(R.string.dlfix_downloading_again, view = false), DownloadFaceRules.notice(EnqueueResult.RETRIED))
        assertEquals(DownloadFaceRules.Notice(R.string.dlfix_already_downloading, view = true), DownloadFaceRules.notice(EnqueueResult.ON_ITS_WAY))
        assertEquals(DownloadFaceRules.Notice(R.string.download_already, view = true), DownloadFaceRules.notice(EnqueueResult.ALREADY_HERE))
        assertTrue(DownloadFaceRules.queued(EnqueueResult.ADDED))
        assertTrue(DownloadFaceRules.queued(EnqueueResult.RETRIED))
        assertFalse(DownloadFaceRules.queued(EnqueueResult.ON_ITS_WAY))
        assertFalse(DownloadFaceRules.queued(EnqueueResult.ALREADY_HERE))
    }

    @Test fun aSeasonCountsWhatWasReallyQueued() {
        val s = DownloadFaceRules.season(
            listOf(EnqueueResult.ADDED, EnqueueResult.RETRIED, EnqueueResult.ON_ITS_WAY, EnqueueResult.ALREADY_HERE, EnqueueResult.ADDED),
        )
        assertEquals(3, s.count)
        assertNull(s.why)
    }

    @Test fun aSeasonWithNothingQueuedSaysWhy() {
        val onItsWay = DownloadFaceRules.season(listOf(EnqueueResult.ALREADY_HERE, EnqueueResult.ON_ITS_WAY))
        assertEquals(0, onItsWay.count)
        assertEquals(R.string.dlfix_already_downloading, onItsWay.why?.text)
        val here = DownloadFaceRules.season(listOf(EnqueueResult.ALREADY_HERE, EnqueueResult.ALREADY_HERE))
        assertEquals(R.string.download_already, here.why?.text)
        val nothingAsked = DownloadFaceRules.season(emptyList())
        assertEquals(0, nothingAsked.count)
        assertNull(nothingAsked.why)
    }

    @Test fun aSeasonSaysAtOnceWhatTheFirstDidWithView() {
        for (r in EnqueueResult.entries) {
            val n = DownloadFaceRules.seasonStart(r)
            assertEquals("$r", DownloadFaceRules.notice(r).text, n.text)
            assertTrue("$r", n.view)
        }
    }

    // ── The player's key for a downloaded IPTV title (10e) ──

    private fun stream(addon: String, url: String) = StreamItem(
        addonName = addon, name = "Inception", title = null, url = url, infoHash = null, ytId = null,
        externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    @Test fun aDownloadedIptvTitlePlaysItsFileUnderItsOwnKey() {
        val file = "file:///storage/emulated/0/Android/data/com.fahadali.lumora/files/Movies/Lumora/Inception.mkv"
        val t = QueuePlay.target(queueMode = true, url = xtreamFilm, playlistId = 7, pick = stream("Downloads", file))
        assertEquals(file, t.plays)
        assertEquals(xtreamFilm, t.key)
        assertEquals(7L, t.playlistId)
        // A file kept in the user's own folder (content://) the same.
        val content = "content://com.android.externalstorage.documents/document/primary%3AMovies%2FInception.mkv"
        assertEquals(content, QueuePlay.target(true, xtreamFilm, 7, stream("Downloads", content)).plays)
    }

    @Test fun everythingElsePlaysItsOwnUrl() {
        val file = "file:///x/Inception.mkv"
        // Online IPTV: no pick.
        assertEquals(xtreamFilm, QueuePlay.target(true, xtreamFilm, 7, null).plays)
        // A pick that isn't a file on the phone.
        assertEquals(xtreamFilm, QueuePlay.target(true, xtreamFilm, 7, stream("Torrentio", "https://debrid.example.com/x.mkv")).plays)
        // Not a queue (live channels, links).
        assertEquals(xtreamFilm, QueuePlay.target(false, xtreamFilm, 7, stream("Downloads", file)).plays)
        // Stremio items resolve their pick themselves.
        assertNull(QueuePlay.localFile(true, film, stream("Downloads", file)))
        assertTrue(QueuePlay.isLocal(stream("Downloads", "file:///y.mkv")))
        assertTrue(QueuePlay.isLocal(stream("Other", "/sdcard/y.mkv")))
        assertFalse(QueuePlay.isLocal(stream("Other", "https://y.example.com/y.mkv")))
    }

    // ── A subtitle rebuild of a downloaded IPTV title plays its file, not the online url ──

    private fun channel(url: String) = ChannelEntity(playlistId = 7, position = 0, name = "Inception", groupTitle = "", url = url, kind = Kind.MOVIE)

    @Test fun aRebuildOfADownloadedIptvTitleUsesItsFile() {
        val file = "file:///x/Inception.mkv"
        val pick = stream("Downloads", file)
        val ch = channel(xtreamFilm)
        val playing = ch.copy(url = file)
        assertEquals(file, QueuePlay.rebuildSource(true, ch, playing, pick).url)
        // Before the player's resolved copy is in (or a stale one of another item): still the file.
        assertEquals(file, QueuePlay.rebuildSource(true, ch, null, pick).url)
        assertEquals(file, QueuePlay.rebuildSource(true, ch, channel("http://iptv.example.com/movie/user/pass/1.mkv"), pick).url)
        // Online IPTV and live channels: the item itself.
        assertEquals(ch, QueuePlay.rebuildSource(true, ch, playing, null))
        assertEquals(ch, QueuePlay.rebuildSource(false, ch, playing, pick))
    }

    @Test fun aRebuildOfAStremioTitleUsesItsResolvedStream() {
        val ch = channel(film)
        val resolved = ch.copy(url = "https://debrid.example.com/x.mkv")
        assertEquals(resolved, QueuePlay.rebuildSource(true, ch, resolved, stream("Torrentio", resolved.url)))
        assertEquals(ch, QueuePlay.rebuildSource(true, ch, null, null))
    }

    // ── A downloaded IPTV episode never grows into the show's online urls ──

    private val xtreamShow = "http://iptv.example.com/series/77"
    private fun xtreamEpisode(n: Int, state: DownloadItem.State = DownloadItem.State.DONE, pid: Long = 7): DownloadItem {
        val url = "http://iptv.example.com/series/user/pass/90$n.mkv"
        return DownloadItem(
            id = "$url|$url", title = "Show · S1 E$n", subtitle = "Episode $n", poster = null, url = url, state = state,
            progressKey = url, playlistId = pid, path = "/x/E$n.mkv", showKey = xtreamShow, season = 1, episode = n,
        )
    }

    @Test fun aDownloadedIptvEpisodeNeverGrowsOnline() {
        val e1 = xtreamEpisode(1)
        // Its pick is its file: it plays alone (or in the run it was handed).
        assertFalse(QueuePlay.mayGrowOnline(true, e1.key, stream("Downloads", "file:///x/E1.mkv")))
        assertFalse(QueuePlay.mayGrowOnline(true, e1.key, stream("Downloads", "content://com.android.externalstorage.documents/document/E1")))
        // Streamed: it grows into the whole show, as before.
        assertTrue(QueuePlay.mayGrowOnline(true, e1.key, null))
        assertTrue(QueuePlay.mayGrowOnline(true, e1.key, stream("Provider", "https://cdn.example.com/E1.mkv")))
        // Stremio episodes keep their own rule (their pick is resolved by the player).
        assertTrue(QueuePlay.mayGrowOnline(true, "stremio:series:tt0903747:1:1", stream("Downloads", "file:///x/E1.mkv")))
    }

    @Test fun aDownloadedEpisodesRunIsTheShowsOtherDownloadsInOrder() {
        val e1 = xtreamEpisode(1)
        val e2 = xtreamEpisode(2)
        val e3 = xtreamEpisode(3, DownloadItem.State.RUNNING)
        val e4 = xtreamEpisode(4, pid = 8)
        val run = DownloadPlayback.episodesWith(listOf(e2, e4, e3, e1), e2)
        // Only what is on the phone, this profile's, by episode: the queue never reaches the provider.
        assertEquals(listOf(e1.key, e2.key), run.map { it.key })
    }
}
