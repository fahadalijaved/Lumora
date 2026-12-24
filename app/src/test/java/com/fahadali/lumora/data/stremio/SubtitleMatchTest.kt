package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.stremio.SubtitleMatch.Fit
import com.fahadali.lumora.player.FileSubtitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The subtitles made for the very file that plays come first (names as OpenSubtitles v3 sent them, 2026-12-24). */
class SubtitleMatchTest {
    private fun sub(release: String?, group: String? = null, format: String? = null, fps: Int? = 23976, exact: Boolean = false) =
        SubtitleItem(release ?: "x", "https://s/$release/$exact", "eng", "OpenSubtitles v3", release, group, format, fps, exact)

    private val file = VideoFile("The.Matrix.1999.1080p.BluRay.x264-WiKi.mkv")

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

    @Test fun theFilesName() {
        val s = StreamItem("A", "4K", "\nFilm.2020.WEB-DL-GRP\n👤 5", null, null, null, null, emptyMap(), null, null)
        assertEquals("Film.2020.WEB-DL-GRP", FileSubtitles.nameOf("https://x/abc?t=1", s))
        assertEquals("My Film+1.mkv", FileSubtitles.nameOf("https://x/d/My%20Film+1.mkv?t=1", s))
        assertEquals("real.mkv", FileSubtitles.nameOf("https://x/a.mkv", s.copy(filename = "real.mkv")))
        assertNull(FileSubtitles.nameOf("https://x/abc", null))
    }
}
