package com.fahadali.lumora.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubtitleZipTest {

    private fun zip(vararg names: String): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> names.forEach { z.putNextEntry(ZipEntry(it)); z.write(it.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun text(f: SubtitleZip.Found) = String(f.bytes)
    private val s1e2 = "stremio:series:tt0903747:1:2"

    @Test
    fun aSeasonPackGivesTheEpisodePlaying() {
        val pack = zip("Show/Show.S01E01.srt", "Show/Show.S01E02.srt", "Show/Show.S02E02.srt", "Show/Show.S01E12.srt", "read me.txt")
        assertEquals("Show/Show.S01E02.srt", text(SubtitleZip.open(pack, s1e2, "en")))
        assertEquals("a 1x02 b.srt", text(SubtitleZip.open(zip("a 1x01 b.srt", "a 1x02 b.srt"), s1e2, "en")))
        assertEquals("[G] Show - 05 [1080p].ass", text(SubtitleZip.open(zip("[G] Show - 04 [1080p].ass", "[G] Show - 05 [1080p].ass"), "stremio:anime:kitsu:7442:5", null)))
    }

    @Test
    fun aPackWithoutThisEpisodeGivesNone() {
        assertThrows(IOException::class.java) { SubtitleZip.open(zip("Show.S01E01.srt", "Show.S01E03.srt"), s1e2, "en") }
        assertThrows(IOException::class.java) { SubtitleZip.open(zip("first.srt", "second.srt"), s1e2, "en") }
        assertThrows(IOException::class.java) { SubtitleZip.open(zip("read me.txt"), null, "en") }
    }

    @Test
    fun aFilmTakesYourLanguageAndNotTheForcedOne() {
        val film = "stremio:movie:tt1375666"
        val pack = zip("Film.2010.spa.srt", "Film.2010.eng.srt", "Film.2010.eng.forced.and.longer.srt", "__MACOSX/Film.2010.eng.srt")
        assertEquals("Film.2010.eng.srt", text(SubtitleZip.open(pack, film, "en")))
        assertEquals("Film.2010.spa.srt", text(SubtitleZip.open(pack, film, "es")))
    }

    @Test
    fun theKindComesFromTheFileInside() {
        assertEquals(MimeTypes.TEXT_SSA, SubtitleZip.open(zip("Film.ass"), null, null).mime)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, SubtitleZip.open(zip("only one, unnamed.srt"), s1e2, null).mime)
    }

    @Test
    fun plainAndGzippedFilesAreReadAsTheyAre() {
        val plain = "1\n00:00:01,000 --> 00:00:02,000\nHi".toByteArray()
        assertEquals(String(plain), text(SubtitleZip.open(plain, s1e2, "en")))
        assertNull(SubtitleZip.open(plain, null, null).mime)
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(plain) } }.toByteArray()
        assertEquals(String(plain), text(SubtitleZip.open(gz, null, null)))
    }

    @Test
    fun theEpisodeOfAKey() {
        assertEquals(SubtitleZip.Episode(1, 2), SubtitleZip.episodeOf(s1e2))
        assertEquals(SubtitleZip.Episode(null, 5), SubtitleZip.episodeOf("stremio:anime:kitsu:7442:5"))
        assertNull(SubtitleZip.episodeOf("stremio:movie:tt1375666"))
        assertNull(SubtitleZip.episodeOf("http://host/film.mkv"))
    }
}
