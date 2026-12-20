package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.PlaylistRepository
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * W6-DLFIX reproductions at the downloader's own level (MockWebServer). Written against the
 * downloader as it was (its old API), so they ran on the old code first; see the report for which
 * of them failed there.
 */
class HttpDownloaderTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val dir = File(System.getProperty("java.io.tmpdir"), "w6dl-" + System.nanoTime()).apply { mkdirs() }
    private val body = ByteArray(1000) { (it * 7 + 0x1A).toByte() }
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(ArrayList())

    @Before fun up() { server = MockWebServer(); server.start() }
    @After fun down() { server.shutdown(); dir.deleteRecursively() }

    private fun ranged(req: RecordedRequest, of: ByteArray = body): MockResponse {
        val r = req.getHeader("Range")?.removePrefix("bytes=")
            ?: return MockResponse().setHeader("Content-Type", "video/x-matroska").setBody(Buffer().write(of))
        val a = r.substringBefore('-').toLong()
        val b = r.substringAfter('-').toLongOrNull() ?: (of.size - 1L)
        return MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $a-$b/${of.size}")
            .setHeader("Content-Type", "video/x-matroska").setBody(Buffer().write(of.copyOfRange(a.toInt(), b.toInt() + 1)))
    }

    private fun serve(answer: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { requests += request; return answer(request) }
        }
    }

    private fun url() = server.url("/f.mkv").toString()

    private fun downloader(part: File, total: Long) = HttpDownloader(http, url(), emptyMap(), part, total)

    @Test fun userAgentIsTheAppsOwn() = runBlocking {
        serve { ranged(it) }
        HttpDownloader.probe(http, url(), emptyMap())
        assertEquals(PlaylistRepository.DEFAULT_USER_AGENT, requests.single().getHeader("User-Agent"))
    }

    @Test fun aUserAgentInTheHeadersWins() = runBlocking {
        serve { ranged(it) }
        HttpDownloader.probe(http, url(), mapOf("User-Agent" to "IPTV Smarters"))
        assertEquals("IPTV Smarters", requests.single().getHeader("User-Agent"))
    }

    @Test fun aWrongContentRangeStartIsNeverSplicedIn() = runBlocking {
        serve { request ->
            // The second half answered with the FIRST half's bytes.
            if (request.getHeader("Range") == "bytes=500-999") {
                MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-499/1000")
                    .setBody(Buffer().write(body.copyOfRange(0, 500)))
            } else ranged(request)
        }
        val part = File(dir, "a.part")
        val thrown = runCatching { downloader(part, 1000).run(HttpDownloader.split(1000, 2)) { _, _, _ -> } }.exceptionOrNull()
        assertEquals("SourceChanged", thrown?.javaClass?.simpleName)
    }

    @Test fun aWrongContentRangeTotalIsNeverSplicedIn() = runBlocking {
        val other = ByteArray(2000) { 0x55 }
        serve { request ->
            // The link now answers for another (bigger) file.
            if (request.getHeader("Range") == "bytes=500-999") ranged(request, other) else ranged(request)
        }
        val part = File(dir, "a2.part")
        val thrown = runCatching { downloader(part, 1000).run(HttpDownloader.split(1000, 2)) { _, _, _ -> } }.exceptionOrNull()
        assertEquals("SourceChanged", thrown?.javaClass?.simpleName)
    }

    @Test fun a416IsASourceChange() = runBlocking {
        serve { MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */400") }
        val e = runCatching { downloader(File(dir, "b.part"), 1000).run(HttpDownloader.split(1000, 1)) { _, _, _ -> } }.exceptionOrNull()
        assertEquals("SourceChanged", e?.javaClass?.simpleName)
    }

    @Test fun oneSegmentsFailureLeavesTheOthersRunning() = runBlocking {
        serve { request ->
            if (request.getHeader("Range") == "bytes=500-999") MockResponse().setResponseCode(403)
            else ranged(request).throttleBody(100, 50, TimeUnit.MILLISECONDS)
        }
        var left: List<LongArray> = emptyList()
        val e = runCatching {
            downloader(File(dir, "c.part"), 1000).run(HttpDownloader.split(1000, 2)) { r, _, _ -> left = r }
        }.exceptionOrNull()
        // The healthy first half finished; only the refused one is left, and the refusal is reported.
        assertEquals(listOf(500L), left.map { it[0] })
        assertTrue("$e", e?.message?.contains("403") == true)
    }

    @Test fun aServerWithoutRangesStartsAgainFromZero() = runBlocking {
        serve { MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(body)) }
        // The first half was fetched before the drop (and some junk where the second half goes).
        val part = File(dir, "d.part").apply { writeBytes(body.copyOfRange(0, 500) + ByteArray(500) { 7 }) }
        val ok = runCatching { downloader(part, 1000).run(listOf(longArrayOf(500, 999))) { _, _, _ -> } }
        assertTrue("resume refused: ${ok.exceptionOrNull()}", ok.isSuccess)
        assertArrayEquals(body, part.readBytes())
    }

    @Test fun anHtmlPageIsNeverWrittenAsTheFile() = runBlocking {
        val page = ("<html><body>IP doesn't match</body></html>" + " ".repeat(1000)).toByteArray().copyOf(1000)
        serve { MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(Buffer().write(page)) }
        val e = runCatching { downloader(File(dir, "e.part"), 1000).run(HttpDownloader.split(1000, 1)) { _, _, _ -> } }.exceptionOrNull()
        assertEquals("BadContent", e?.javaClass?.simpleName)
    }

    @Test fun aJsonAnswerIsNotAVideo() = runBlocking {
        serve { MockResponse().setHeader("Content-Type", "application/json").setBody("""{"error":"not found"}""") }
        val e = runCatching { HttpDownloader.probe(http, url(), emptyMap()) }.exceptionOrNull()
        assertEquals("BadContent", e?.javaClass?.simpleName)
    }

    @Test fun aPlaylistSniffedFromItsFirstBytesIsNotAVideo() = runBlocking {
        val m3u = "#EXTM3U\n#EXTINF:-1,Film\nhttp://x/1.ts\n".toByteArray()
        serve { MockResponse().setHeader("Content-Type", "application/octet-stream").setBody(Buffer().write(m3u)) }
        val e = runCatching { downloader(File(dir, "e2.part"), m3u.size.toLong()).run(HttpDownloader.split(m3u.size.toLong(), 1)) { _, _, _ -> } }.exceptionOrNull()
        assertEquals("BadContent", e?.javaClass?.simpleName)
    }

    @Test fun theFileIsExactlyTheTotal() = runBlocking {
        serve { ranged(it) }
        val part = File(dir, "f.part").apply { writeBytes(ByteArray(1500) { 9 }) }
        downloader(part, 1000).run(HttpDownloader.split(1000, 1)) { _, _, _ -> }
        assertEquals(1000L, part.length())
        assertArrayEquals(body, part.readBytes())
    }

    @Test fun aMissingPartIsNeverZeroFilled() = runBlocking {
        serve { ranged(it) }
        val part = File(dir, "g.part")
        // Half was fetched before; the .part is gone (cleared, moved): resuming would leave zeros.
        val e = runCatching { downloader(part, 1000).run(listOf(longArrayOf(500, 999))) { _, _, _ -> } }.exceptionOrNull()
        assertNotNull("resumed into a new, zero-filled file", e)
    }

    @Test fun aShortPartIsNeverZeroFilled() = runBlocking {
        serve { ranged(it) }
        val part = File(dir, "h.part").apply { writeBytes(body.copyOfRange(0, 200)) }
        val e = runCatching { downloader(part, 1000).run(listOf(longArrayOf(500, 999))) { _, _, _ -> } }.exceptionOrNull()
        assertNotNull("resumed past a short .part", e)
    }

    @Test fun aMidSegmentDropResumesWithTheExactRange() = runBlocking {
        val first = AtomicInteger()
        serve { request ->
            val r = ranged(request)
            if (first.getAndIncrement() == 0) r.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else r
        }
        val part = File(dir, "i.part")
        var left: List<LongArray> = HttpDownloader.split(1000, 1)
        // As the queue does: what is left is fetched again (twice at most here).
        for (i in 0 until 2) {
            if (left.isEmpty()) break
            runCatching { downloader(part, 1000).run(left) { r, _, _ -> left = r } }
        }
        assertTrue("not finished: ${left.map { it.toList() }}", left.isEmpty())
        val ranges = requests.map { it.getHeader("Range") }
        val resumedAt = ranges[1]!!.removePrefix("bytes=").substringBefore('-').toLong()
        assertTrue("resumed at $resumedAt", resumedAt in 1..999)
        assertEquals("bytes=$resumedAt-999", ranges[1])
        assertArrayEquals(body, part.readBytes())
    }

    @Test fun anUnknownLengthAsksForRangesWithoutCompression() = runBlocking {
        serve { MockResponse().setHeader("Content-Type", "video/mp4").setChunkedBody(Buffer().write(body), 128) }
        val part = File(dir, "j.part")
        downloader(part, -1).run(HttpDownloader.split(-1, 1)) { _, _, _ -> }
        val req = requests.single()
        assertEquals("bytes=0-", req.getHeader("Range"))
        assertEquals("identity", req.getHeader("Accept-Encoding"))
        assertArrayEquals(body, part.readBytes())
    }

    @Test fun anUnknownLengthTakesTheTotalFromTheGetAndResumes() = runBlocking {
        val first = AtomicInteger()
        serve { request ->
            val r = ranged(request)
            if (first.getAndIncrement() == 0) r.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else r
        }
        val part = File(dir, "k.part")
        var left: List<LongArray> = HttpDownloader.split(-1, 1)
        for (i in 0 until 2) {
            if (left.isEmpty()) break
            runCatching { downloader(part, -1).run(left) { r, _, _ -> left = r } }
        }
        assertTrue("not finished: ${left.map { it.toList() }}", left.isEmpty())
        // After the drop it asked for the rest as a CLOSED range (the total came from the first GET).
        assertTrue(requests.map { it.getHeader("Range") }.toString(), requests.drop(1).any { it.getHeader("Range")!!.endsWith("-999") })
        assertArrayEquals(body, part.readBytes())
    }
}
