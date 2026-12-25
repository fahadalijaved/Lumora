package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.stremio.SubtitleMatch.Fit
import com.fahadali.lumora.player.FileSubtitles
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The subtitles made for the very file that plays come first (names as OpenSubtitles v3 sent them, 2026-12-24). */
class SubtitleMatchTest {
    private fun sub(release: String?, group: String? = null, format: String? = null, fps: Int? = 23976, exact: Boolean = false) =
        SubtitleItem(release ?: "x", "https://s/$release/$exact", "eng", "OpenSubtitles v3", release, group, format, fps, exact)

    private val file = VideoFile("The.Matrix.1999.1080p.BluRay.x264-WiKi.mkv")

    /** An open panel asks at every tap: the same question is answered from memory, a new list is put in order again. */
    @Test fun theOrderIsWorkedOutOnce() {
        val files = FileSubtitles(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job()), OkHttpClient()) { error("not asked") }
        val list = List(300) { sub("The.Film.2024.1080p.WEB-DL.x264-G$it") } + sub("The.Film.2024.1080p.BluRay.x264-WiKi")
        val first = files.ranked(list)
        org.junit.Assert.assertSame(first, files.ranked(list))
        assertEquals(list.toSet(), first.toSet())
        assertEquals(SubtitleMatch.rank(list, null), first)
        assertEquals(2, files.ranked(list.takeLast(2)).size)
    }

    @Test fun howWellEachFits() {
        assertEquals(Fit.EXACT, SubtitleMatch.fit(sub(null, exact = true), null))
        assertEquals(Fit.RELEASE, SubtitleMatch.fit(sub("BluRay.1080p.x264.DTS-WiKi", "WiKi", "BluRay"), file))
        assertEquals(Fit.RELEASE, SubtitleMatch.fit(sub("The.Matrix.1999.1080p.BluRay.x264-WiKi"), file))
        assertEquals(Fit.CUT, SubtitleMatch.fit(sub("720p.HDDVD.DTS.x264-ESiR", "ESiR", "HD-DVD"), file))
        assertEquals(Fit.OTHER_CUT, SubtitleMatch.fit(sub("The.Matrix.1999.720p.HDTV.x264-THOR", "THOR", "HDTV"), file))
        assertEquals(Fit.OTHER_CUT, SubtitleMatch.fit(sub("The.Matrix.1999.UMC.DVDRip.XviD-UnSeeN", "UnSeeN", "DVD"), file))
        assertEquals(Fit.UNKNOWN, SubtitleMatch.fit(sub(null), file))
        assertEquals(Fit.UNKNOWN, SubtitleMatch.fit(sub("BluRay.1080p.x264.DTS-WiKi"), null))
    }

    @Test fun aLongerCutIsNeverTheSame() {
        assertEquals(Fit.OTHER_CUT, SubtitleMatch.fit(sub("Aliens.1986.Extended.BluRay.x264-WiKi", "WiKi"), VideoFile("Aliens.1986.BluRay.x264-WiKi.mkv")))
        assertEquals(Fit.RELEASE, SubtitleMatch.fit(sub("Aliens.1986.Directors.Cut.BluRay-WiKi", "WiKi"), VideoFile("Aliens.1986.Extended.1080p.BluRay-WiKi.mkv")))
    }

    @Test fun theBestComesFirstAndTheRestKeepsItsOrder() {
        val tv = sub("a.HDTV-THOR")
        val disc = sub("b.BluRay-CtrlHD")
        val pal = sub("c.BluRay-FGT", fps = 25000)
        val same = sub("d.BluRay-WiKi")
        val exact = sub("e", exact = true)
        assertEquals(listOf(exact, same, disc, pal, tv), SubtitleMatch.rank(listOf(tv, pal, disc, same, exact), file))
        // An addon that says nothing about releases: its own order.
        val plain = listOf(SubtitleItem("1", "u1", "eng"), SubtitleItem("2", "u2", "eng"))
        assertEquals(plain, SubtitleMatch.rank(plain, file))
    }

    @Test fun groupsAreReadFromTheEndOfTheName() {
        assertEquals("ctrlhd", SubtitleMatch.group("The.Matrix.1999.1080p.BluRay.x264-CtrlHD.mkv"))
        assertEquals("esir", SubtitleMatch.group("The.Matrix.1999.720p.HDDVD.DTS.x264-ESiR.ENG.srt"))
        assertEquals("ntb", SubtitleMatch.group("Show.S01E02.1080p.WEB-DL.H.264-NTb[eztv].mkv"))
        assertNull(SubtitleMatch.group("Movie.2020.1080p.WEB-DL.mkv"))
        assertNull(SubtitleMatch.group("Some film"))
    }

    @Test fun theFingerprintIsSizePlusBothEnds() {
        val zero = ByteArray(VideoHash.BLOCK)
        assertEquals("0000000000020000", VideoHash.of(131_072, zero, zero))
        val one = ByteArray(VideoHash.BLOCK).also { it[0] = 1; it[15] = 0x80.toByte() }
        // 1 (little-endian) + 0x8000000000000000, twice: the top bit runs over and is gone.
        assertEquals("0000000000020002", VideoHash.of(131_072, one, one))
        assertEquals("8000000000020001", VideoHash.of(131_072, one, zero))
    }

    @Test fun theFingerprintOverTheWebTakesTwoSmallReads() {
        val film = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/whole") return MockResponse().setBody("the whole film")
                val (from, to) = request.getHeader("Range")!!.removePrefix("bytes=").split("-").map { it.toInt() }
                assertEquals("me", request.getHeader("X-Who"))
                return MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $from-$to/${film.size}")
                    .setBody(Buffer().write(film, from, to - from + 1))
            }
        }
        server.start()
        try {
            val got = VideoHash.ofUrl(OkHttpClient(), server.url("/film.mkv").toString(), mapOf("X-Who" to "me"))
            val want = VideoHash.of(300_000, film.copyOfRange(0, VideoHash.BLOCK), film.copyOfRange(300_000 - VideoHash.BLOCK, 300_000))
            assertEquals(300_000L to want, got)
            assertEquals(2, server.requestCount)
            // A server that can't send parts: no fingerprint, and nothing breaks.
            assertNull(VideoHash.ofUrl(OkHttpClient(), server.url("/whole").toString(), emptyMap()))
        } finally {
            server.shutdown()
        }
    }

    @Test fun inFewWords() {
        assertEquals("HD-DVD · ESiR", SubtitleMatch.short(sub("720p.HDDVD.DTS.x264-ESiR", "ESiR", "HD-DVD")))
        assertEquals("BluRay · CtrlHD", SubtitleMatch.short(sub("The.Matrix.1999.BluRay.x264-CtrlHD")))
        assertEquals("the matrix 1cd", SubtitleMatch.short(sub("the matrix 1cd")))
        assertNull(SubtitleMatch.short(sub(null)))
    }

    @Test fun theFilesName() {
        val s = StreamItem("A", "4K", "\nFilm.2020.WEB-DL-GRP\n👤 5", null, null, null, null, emptyMap(), null, null)
        assertEquals("Film.2020.WEB-DL-GRP", FileSubtitles.nameOf("https://x/abc?t=1", s))
        assertEquals("My Film+1.mkv", FileSubtitles.nameOf("https://x/d/My%20Film+1.mkv?t=1", s))
        assertEquals("real.mkv", FileSubtitles.nameOf("https://x/a.mkv", s.copy(filename = "real.mkv")))
        assertNull(FileSubtitles.nameOf("https://x/abc", null))
    }
}
