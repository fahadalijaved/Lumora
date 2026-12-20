package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PaletteStoreFormatTest {

    private fun record(key: String, at: Long, poster: Boolean = false) = PaletteRecord(
        key = key,
        urlHash = PaletteLine.hashOf("https://images.metahub.space/background/medium/$key/img"),
        fromPoster = poster,
        dominant = floatArrayOf(0.31f, -0.0123f, 0.0456f),
        dominantShare = 0.61f,
        vivid = floatArrayOf(0.7f, 0.15f, -0.08f),
        vividShare = 0.07f,
        neutral = false,
        savedAt = at,
    )

    @Test
    fun lineRoundTrip() {
        val r = record("movie:tt0111161", 1_761_000_000_000L, poster = true)
        val line = PaletteLine.encode(r)
        assertEquals(12, line.count { it == '\t' })
        assertEquals(r, PaletteLine.decode(line))
        // The palette it derives is the same as from the original swatches.
        assertEquals(r.palette().art, PaletteLine.decode(line)!!.palette().art)
        assertEquals(ArtPalette.Source.POSTER, r.palette().source)
    }

    @Test
    fun corruptLinesAreRejected() {
        val good = PaletteLine.encode(record("series:tt1", 5L))
        assertNull(PaletteLine.decode(""))
        assertNull(PaletteLine.decode("garbage"))
        assertNull(PaletteLine.decode(good.replace("0.61", "x")))
        assertNull(PaletteLine.decode(good + "\textra"))
        assertNull(PaletteLine.decode(good.replaceAfterLast('\t', "soon")))
        assertNull(PaletteLine.decode(good.replace("0.31", "NaN")))
    }

    @Test
    fun capKeepsTheNewest2000() {
        val many = (0 until 2_100).map { record("movie:tt$it", it.toLong()) }.shuffled(java.util.Random(1))
        val kept = PaletteLine.cap(many)
        assertEquals(2_000, kept.size)
        assertEquals(100L, kept.first().savedAt)
        assertEquals(2_099L, kept.last().savedAt)
    }

    @Test
    fun readSkipsCorruptLinesAndWriteReplacesAtomically() {
        val dir = Files.createTempDirectory("lumen").toFile()
        try {
            val file = File(dir, "lumen/palettes-v1.tsv")
            file.parentFile!!.mkdirs()
            file.writeText(
                PaletteLine.encode(record("movie:tt1", 1L)) + "\n" +
                    "not a palette line\n" +
                    PaletteLine.encode(record("movie:tt2", 2L)) + "\n",
            )
            val read = PaletteLine.readAll(file)
            assertEquals(listOf("movie:tt1", "movie:tt2"), read.map { it.key })

            // Replacing an existing file (Files.move REPLACE_EXISTING: works on Windows too).
            PaletteLine.writeAtomic(file, listOf(record("movie:tt3", 3L)))
            assertEquals(listOf("movie:tt3"), PaletteLine.readAll(file).map { it.key })
            // No temp file left behind.
            assertEquals(listOf("palettes-v1.tsv"), file.parentFile!!.list()!!.toList())

            // The folder is made when missing.
            val fresh = File(dir, "new/palettes-v1.tsv")
            PaletteLine.writeAtomic(fresh, listOf(record("movie:tt4", 4L)))
            assertTrue(fresh.isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aLaterLineForTheSameKeyWins() {
        val dir = Files.createTempDirectory("lumen").toFile()
        try {
            val file = File(dir, "p.tsv")
            file.writeText(PaletteLine.encode(record("movie:tt1", 1L)) + "\n" + PaletteLine.encode(record("movie:tt1", 9L)) + "\n")
            val read = PaletteLine.readAll(file)
            assertEquals(1, read.size)
            assertEquals(9L, read[0].savedAt)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun keysTheLineCanHold() {
        assertTrue(PaletteLine.storable("movie:tt1"))
        assertFalse(PaletteLine.storable("a\tb"))
        assertFalse(PaletteLine.storable("a\nb"))
        assertFalse(PaletteLine.storable(""))
    }

    @Test
    fun keyForCutsEpisodesToTheirShow() {
        assertEquals("series:tt0944947", PaletteKeys.keyFor("stremio:series:tt0944947:1:3"))
        assertEquals("series:tt0944947", PaletteKeys.keyFor("stremio:series:tt0944947"))
        assertEquals("movie:tt0111161", PaletteKeys.keyFor("stremio:movie:tt0111161"))
        assertEquals("series:tmdb:1399", PaletteKeys.keyFor("stremio:series:tmdb:1399:1:2"))
        assertEquals("series:kitsu:7442", PaletteKeys.keyFor("stremio:series:kitsu:7442:5"))
        assertEquals("http://host/live/1.ts", PaletteKeys.keyFor("http://host/live/1.ts"))
    }
}
