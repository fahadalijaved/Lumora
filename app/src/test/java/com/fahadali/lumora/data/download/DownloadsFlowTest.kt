package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.download.DirectFetch.Outcome
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * W6-DLFIX: a direct download from its first request to DONE or FAILED ([DirectFetch], the
 * pipeline [Downloads.runOne] runs), against a real local HTTP server and a fake row store. On the
 * plain JVM (Robolectric needs the -Pscreens JVM flags on JDK 25): the MediaMetadataRetriever
 * read and the player's last run are faked through [DirectFetch.Host].
 */
class DownloadsFlowTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val dir = File(System.getProperty("java.io.tmpdir"), "w6flow-" + System.nanoTime()).apply { mkdirs() }
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(ArrayList())

    /** A "film": 2.4 MB that reads 100 s long (192 kbps), so the gate passes it. */
    private val film = ByteArray(2_400_000) { ((it * 31) xor (it ushr 7)).toByte() }.also { it[0] = 0x1A }

    @Before fun up() { server = MockWebServer(); server.start() }
    @After fun down() { server.shutdown(); dir.deleteRecursively() }

    private class Host(row: DownloadItem, val duration: (File) -> Long? = { 100_000L }, val lastRun: Long? = null) : DirectFetch.Host {
        val rows = ConcurrentHashMap<String, DownloadItem>().apply { put(row.id, row) }
        val id = row.id
        val row get() = rows[id]!!
        override fun get(id: String) = rows[id]
        override fun update(id: String, change: (DownloadItem) -> DownloadItem) { synchronized(this) { rows[id]?.let { rows[id] = change(it) } } }
        override fun saveNow() = Unit
        override fun speed(id: String, bytesPerSecond: Long) = Unit
        override suspend fun durationOf(file: File) = duration(file)
        override suspend fun lastRunOf(item: DownloadItem) = lastRun
        override suspend fun pause(ms: Long) = Unit
    }

    private fun stremio(expected: Long? = null) = DownloadItem(
        id = "stremio:movie:tt1|${server.url("/film.mkv")}", title = "Film", subtitle = null, poster = null,
        url = server.url("/film.mkv").toString(), state = DownloadItem.State.RUNNING, progressKey = "stremio:movie:tt1",
        playlistId = 3, expectedBytes = expected,
    )

    private fun xtream(expected: Long? = null) = DownloadItem(
        id = "http://iptv.example/movie/u/p/7.mkv|${server.url("/7.mkv")}", title = "Xtream film", subtitle = null, poster = null,
        url = server.url("/7.mkv").toString(), state = DownloadItem.State.RUNNING, progressKey = "http://iptv.example/movie/u/p/7.mkv",
        playlistId = 4, connections = 1, expectedBytes = expected,
    )

    private fun serve(answer: (RecordedRequest, Int) -> MockResponse) {
        val n = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return answer(request, n.getAndIncrement())
            }
        }
    }

    /** A server with ranges, as a debrid CDN answers. */
    private fun ranged(req: RecordedRequest, of: ByteArray = film, type: String = "video/x-matroska"): MockResponse {
        val r = req.getHeader("Range")?.removePrefix("bytes=")
            ?: return MockResponse().setHeader("Content-Type", type).setBody(Buffer().write(of))
        val a = r.substringBefore('-').toLong()
        val b = minOf(r.substringAfter('-').toLongOrNull() ?: (of.size - 1L), of.size - 1L)
        return MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $a-$b/${of.size}")
            .setHeader("Content-Type", type).setBody(Buffer().write(of.copyOfRange(a.toInt(), b.toInt() + 1)))
    }

    private fun fetch(host: Host, minSplit: Long = DirectFetch.MIN_SPLIT_BYTES, attempts: Int = DirectFetch.MAX_ATTEMPTS) =
        DirectFetch(http, { dir }, host, minSplitBytes = minSplit, maxAttempts = attempts)

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun assertTheFilm(o: Outcome) {
        assertTrue("$o", o is Outcome.Done)
        assertEquals(sha(film), sha((o as Outcome.Done).file.readBytes()))
    }

    private fun ranges() = requests.map { it.getHeader("Range") }

    // ── The gate (root cause 1) ──

    @Test fun aFiveMegabyteAnswerForATwoGigabyteSourceIsAnErrorClipBeforeTheBody() = runBlocking {
        val small = ByteArray(5_000_000) { 1 }
        serve { r, _ -> ranged(r, small) }
        val host = Host(stremio(expected = 2_100_000_000))
        val o = fetch(host).run(host.id)
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.ERROR_CLIP, null), o)
        // Only the probe: nothing of the body was fetched.
        assertEquals(listOf("bytes=0-0"), ranges())
        assertNull(host.row.path)
        assertFalse(host.row.downloaded)
    }

    @Test fun aFiveMegabyteXtreamAnswerForATwoGigabyteSourceIsNeverDone() = runBlocking {
        val small = ByteArray(5_000_000) { 1 }
        serve { r, _ -> ranged(r, small) }
        val host = Host(xtream(expected = 2_100_000_000))
        val o = fetch(host).run(host.id)
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.BAD_FILE, null), o)
        assertTrue(dir.listFiles().orEmpty().none { it.length() > 0 })
    }

    @Test fun anUnknownLengthBodyThatEndsAtFiveMegabytesWhileItReadsTwoHoursIsNeverDone() = runBlocking {
        val head = ByteArray(5_000_000) { (it % 251).toByte() }.also { it[0] = 0x1A }
        // No length anywhere (chunked), no ranges: it simply ends after ~5 MB.
        serve { _, _ -> MockResponse().setHeader("Content-Type", "video/x-matroska").setChunkedBody(Buffer().write(head), 64 * 1024) }
        val host = Host(stremio(), duration = { 2 * 3_600_000L })
        val o = fetch(host).run(host.id)
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.ERROR_CLIP, null), o)
        // The GET asked for the whole file without compression.
        assertEquals("bytes=0-", ranges().last())
        assertEquals("identity", requests.last().getHeader("Accept-Encoding"))
        assertTrue("the clip's file goes", dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun aThirtySecondClipIsNotDoneXtreamIncluded() = runBlocking {
        serve { r, _ -> ranged(r) }
        val s = Host(stremio(), duration = { 30_000L })
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.ERROR_CLIP, null), fetch(s).run(s.id))
        // Xtream has no other source: BAD_FILE, with Retry.
        val x = Host(xtream(), duration = { 30_000L })
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.BAD_FILE, null), fetch(x).run(x.id))
        assertTrue(x.row.copy(state = DownloadItem.State.FAILED, errorKind = "BAD_FILE").canRetry)
    }

    @Test fun htmlAndJsonAnswersAreNeverDone() = runBlocking {
        val page = "<html><body>Account expired</body></html>".toByteArray()
        serve { _, _ -> MockResponse().setHeader("Content-Type", "text/html").setBody(Buffer().write(page)) }
        val x = Host(xtream())
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.BAD_FILE, null), fetch(x).run(x.id))
        serve { _, _ -> MockResponse().setHeader("Content-Type", "application/json").setBody("""{"error":"not cached"}""") }
        val s = Host(stremio())
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.ERROR_CLIP, null), fetch(s).run(s.id))
    }

    // ── HTTP (root causes 2 and 6) ──

    @Test fun aWrongContentRangeIsNeverSplicedInTheFileIsTruncatedAndProbedAgain() = runBlocking {
        val wrongOnce = AtomicInteger()
        serve { r, _ ->
            val range = r.getHeader("Range")!!
            if (range.startsWith("bytes=1200000-") && wrongOnce.getAndIncrement() == 0) {
                // The second half answered with the first half's bytes.
                MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-1199999/2400000")
                    .setBody(Buffer().write(film.copyOfRange(0, 1_200_000)))
            } else ranged(r)
        }
        val host = Host(stremio())
        val o = fetch(host, minSplit = 1_000_000).run(host.id)
        assertTheFilm(o)
        assertEquals("probed again after the change", 2, ranges().count { it == "bytes=0-0" })
    }

    @Test fun aWrongTotalIsASourceChangeAndATwiceChangedStremioLinkIsTheAddonsClip() = runBlocking {
        val other = ByteArray(3_000_000) { 7 }
        serve { r, n -> if (r.getHeader("Range") == "bytes=0-0") ranged(r) else ranged(r, if (n >= 0) other else film) }
        val host = Host(stremio())
        val o = fetch(host).run(host.id)
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.ERROR_CLIP, null), o)
        assertEquals(2, ranges().count { it == "bytes=0-0" })
    }

    @Test fun a416CountsAsASourceChange() = runBlocking {
        val once = AtomicInteger()
        serve { r, _ ->
            if (r.getHeader("Range") != "bytes=0-0" && once.getAndIncrement() == 0) MockResponse().setResponseCode(416)
            else ranged(r)
        }
        val host = Host(stremio())
        assertTheFilm(fetch(host).run(host.id))
        assertEquals(2, ranges().count { it == "bytes=0-0" })
    }

    @Test fun aMidSegmentDropResumesWithTheExactRange() = runBlocking {
        val once = AtomicInteger()
        serve { r, _ ->
            val res = ranged(r)
            if (r.getHeader("Range") != "bytes=0-0" && once.getAndIncrement() == 0) res.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else res
        }
        val host = Host(stremio())
        assertTheFilm(fetch(host).run(host.id))
        val gets = ranges().filter { it != "bytes=0-0" }
        assertEquals("bytes=0-2399999", gets[0])
        val from = gets[1]!!.removePrefix("bytes=").substringBefore('-').toLong()
        assertTrue("resumed at $from", from in 1 until 2_400_000)
        assertEquals("bytes=$from-2399999", gets[1])
    }

    @Test fun aServerWithoutRangesStartsAgainFromZeroAndTheFileIsTheSame() = runBlocking {
        val once = AtomicInteger()
        serve { r, _ ->
            val res = MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(film))
            if (r.getHeader("Range") != "bytes=0-0" && once.getAndIncrement() == 0) res.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else res
        }
        val host = Host(stremio())
        assertTheFilm(fetch(host).run(host.id))
        // After the drop it asked to resume, got the whole file again, and wrote it from byte 0.
        assertTrue(ranges().toString(), ranges().drop(2).any { !it!!.startsWith("bytes=0-") })
    }

    @Test fun oneSegmentRefusedAfterAGoodProbeDropsToOneConnectionAndTheOthersGoOn() = runBlocking {
        val refused = AtomicInteger()
        serve { r, _ ->
            if (r.getHeader("Range") == "bytes=600000-1199999" && refused.getAndIncrement() == 0) MockResponse().setResponseCode(403)
            else ranged(r).throttleBody(256 * 1024, 20, TimeUnit.MILLISECONDS)
        }
        val host = Host(stremio())
        assertTheFilm(fetch(host, minSplit = 1_000_000).run(host.id))
        assertEquals(1, host.row.connections)
        // The healthy segments were each asked once (never cancelled and fetched again).
        for (seg in listOf("bytes=0-599999", "bytes=1200000-1799999", "bytes=1800000-2399999")) {
            assertEquals(seg, 1, ranges().count { it == seg })
        }
        assertEquals(2, ranges().count { it == "bytes=600000-1199999" })
    }

    @Test fun aRefusedRedirectGoesBackToTheAddonsLinkWithAFreshProbe() = runBlocking {
        val refused = AtomicInteger()
        serve { r, _ ->
            when {
                // The addon's link redirects to the CDN, which refuses the first GET (the redirect expired).
                r.path == "/film.mkv" -> MockResponse().setResponseCode(302).setHeader("Location", "/cdn/film.mkv")
                r.getHeader("Range") != "bytes=0-0" && refused.getAndIncrement() == 0 -> MockResponse().setResponseCode(403)
                else -> ranged(r)
            }
        }
        val host = Host(stremio())
        assertTheFilm(fetch(host).run(host.id))
        // The addon's link was probed again (not dropped to one connection without a probe).
        assertEquals(2, requests.count { it.path == "/film.mkv" && it.getHeader("Range") == "bytes=0-0" })
        assertNull(host.row.connections)
        assertEquals(server.url("/cdn/film.mkv").toString(), host.row.finalUrl)
    }

    // ── An old redirect target (review: Xtream runs kept requesting an expired redirect) ──

    /** Half of the film on disk: the row resumes from 1.2 MB. */
    private fun halfDone(row: DownloadItem, finalUrl: String): DownloadItem {
        val target = File(dir, row.title + ".mkv")
        File(target.path + ".part").writeBytes(film.copyOf().also { it.fill(0, 1_200_000, film.size) })
        return row.copy(
            path = target.path, total = film.size.toLong(), done = 1_200_000,
            segments = listOf(longArrayOf(1_200_000, film.size - 1L)), finalUrl = finalUrl,
        )
    }

    @Test fun anXtreamRunAsksThePanelsOwnLinkNotAnOldRedirect() = runBlocking {
        serve { r, _ ->
            when (r.path) {
                "/7.mkv" -> MockResponse().setResponseCode(302).setHeader("Location", "/lb2/7.mkv?token=new")
                "/lb2/7.mkv?token=new" -> ranged(r)
                // The load-balancer node the first run was sent to: its token has expired.
                else -> MockResponse().setResponseCode(404)
            }
        }
        val host = Host(halfDone(xtream(), server.url("/lb1/7.mkv?token=old").toString()))
        assertTheFilm(fetch(host, attempts = 1).run(host.id))
        assertTrue(requests.map { it.path }.toString(), requests.none { it.path!!.startsWith("/lb1/") })
        // Resumed where it was, through a fresh redirect.
        assertEquals("bytes=1200000-2399999", requests.first().getHeader("Range"))
    }

    @Test fun aDeadRedirectTargetGoesBackToTheLinkBeforeAnythingCounts() = runBlocking {
        val deadAnswers = listOf(
            { MockResponse().setResponseCode(404) },
            { MockResponse().setResponseCode(503) },
            { MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Link expired</html>") },
        )
        for ((i, dead) in deadAnswers.withIndex()) {
            requests.clear()
            serve { r, _ ->
                when {
                    r.path!!.startsWith("/old/") -> dead()
                    r.path == "/film.mkv" -> MockResponse().setResponseCode(302).setHeader("Location", "/cdn/film.mkv")
                    else -> ranged(r)
                }
            }
            val row = stremio().let { it.copy(id = it.id + "#$i", title = "Film $i") }
            val host = Host(halfDone(row, server.url("/old/film.mkv").toString()))
            // One attempt only: going back to the link must not be counted (nor touch the .part).
            assertTheFilm(fetch(host, attempts = 1).run(host.id))
            assertEquals(1, requests.count { it.path!!.startsWith("/old/") })
            assertEquals("a fresh probe of the link", 1, requests.count { it.path == "/film.mkv" && it.getHeader("Range") == "bytes=0-0" })
            assertTrue("resumed, not started over", requests.none { it.getHeader("Range") == "bytes=0-2399999" })
            assertNull(host.row.connections)
            assertEquals(server.url("/cdn/film.mkv").toString(), host.row.finalUrl)
        }
    }

    @Test fun goingBackToTheLinkIsOncePerStretchOfProgress() = runBlocking {
        // The old target and the link's fresh one both refuse: one go-back, then it counts.
        serve { r, _ ->
            when (r.path) {
                "/film.mkv" -> MockResponse().setResponseCode(302).setHeader("Location", "/cdn2/film.mkv")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val host = Host(halfDone(stremio(), server.url("/old/film.mkv").toString()))
        val o = fetch(host, attempts = 3).run(host.id)
        assertEquals(Outcome.Failed(DownloadItem.ErrorKind.LINK_EXPIRED, "HTTP 404"), o)
        assertEquals(1, requests.count { it.path == "/old/film.mkv" })
        assertEquals(1, requests.count { it.path == "/film.mkv" })
    }

    @Test fun theAttemptCounterStartsAgainAfterProgress() = runBlocking {
        // An Xtream server that gives 256 KB, then a 503, then 256 KB more... With two attempts
        // and no reset it failed on the second 503.
        val chunk = 256 * 1024
        serve { r, n ->
            if (n % 2 == 1) return@serve MockResponse().setResponseCode(503)
            val a = r.getHeader("Range")!!.removePrefix("bytes=").substringBefore('-').toInt()
            val b = minOf(a + chunk, film.size) - 1
            MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $a-$b/${film.size}")
                .setHeader("Content-Type", "video/x-matroska").setBody(Buffer().write(film.copyOfRange(a, b + 1)))
        }
        val host = Host(xtream())
        assertTheFilm(fetch(host, attempts = 2).run(host.id))
        assertTrue(requests.size > 10)
    }

    @Test fun theUserAgentIsTheAppsOwnUnlessTheHeadersSetOne() = runBlocking {
        serve { r, _ -> ranged(r) }
        val host = Host(stremio())
        assertTheFilm(fetch(host).run(host.id))
        assertTrue(requests.all { it.getHeader("User-Agent") == com.fahadali.lumora.data.PlaylistRepository.DEFAULT_USER_AGENT })
        requests.clear()
        val x = Host(xtream().copy(headers = mapOf("User-Agent" to "IPTVSmartersPro")))
        assertTheFilm(fetch(x).run(x.id))
        assertTrue(requests.all { it.getHeader("User-Agent") == "IPTVSmartersPro" })
    }

    // ── Resume integrity (root cause 8) ──

    @Test fun aMissingPartIsProbedAgainAndNeverAZeroFilledDone() = runBlocking {
        serve { r, _ -> ranged(r) }
        val target = File(dir, "Film.mkv")
        val host = Host(stremio().copy(path = target.path, total = 2_400_000, done = 1_200_000, segments = listOf(longArrayOf(1_200_000, 2_399_999))))
        assertTheFilm(fetch(host).run(host.id))
        assertEquals("bytes=0-0", ranges().first())
        assertEquals("bytes=0-2399999", ranges()[1])
    }

    @Test fun aShortPartIsProbedAgainAndNeverAZeroFilledDone() = runBlocking {
        serve { r, _ -> ranged(r) }
        val target = File(dir, "Film.mkv")
        File(target.path + ".part").writeBytes(film.copyOfRange(0, 1_000))
        val host = Host(stremio().copy(path = target.path, total = 2_400_000, done = 1_200_000, segments = listOf(longArrayOf(1_200_000, 2_399_999))))
        assertTheFilm(fetch(host).run(host.id))
        assertEquals("bytes=0-0", ranges().first())
    }

    @Test fun aTargetWithNoPartIsDoneUntouched() = runBlocking {
        serve { r, _ -> ranged(r) }
        val target = File(dir, "Film.mkv").apply { writeBytes(film) }
        val host = Host(stremio().copy(path = target.path, total = 2_400_000, done = 2_400_000, segments = emptyList(), downloaded = true))
        assertTheFilm(fetch(host).run(host.id))
        assertEquals(0, requests.size)
        assertTrue(host.row.downloaded)
    }

    @Test fun twoDownloadsOfOneTitleNeverShareAPart() {
        val a = DirectFetch.reserveName(dir, "Film", "https://x/a.mkv")
        val b = DirectFetch.reserveName(dir, "Film", "https://x/b.mkv?token=1")
        assertFalse(a == b)
        assertTrue(File(a.path + ".part").exists())
        assertTrue(File(b.path + ".part").exists())
        assertEquals("Film (2).mkv", b.name)
    }
}
