package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chapters out of real files (ffmpeg's, two minutes of black), and out of broken ones. */
class ChaptersTest {
    private fun file(name: String) = javaClass.classLoader!!.getResourceAsStream("chapters/$name")!!.use { it.readBytes() }

    private fun of(b: ByteArray) = Chapters.Bytes { at, count ->
        if (at >= b.size) ByteArray(0) else b.copyOfRange(at.toInt(), minOf(b.size.toLong(), at + count).toInt())
    }

    private val expected = listOf(Chapter(0, "Opening"), Chapter(20_000, null), Chapter(65_500, "Le café à Paris"))

    @Test fun matroska() = assertEquals(expected, Chapters.read(of(file("chapters.mkv"))))

    @Test fun mp4() = assertEquals(expected, Chapters.read(of(file("chapters.mp4"))))

    @Test fun aFileWithoutAnyHasNone() = assertTrue(Chapters.read(of(file("none.mkv"))).isEmpty())

    /** The chapters behind the film (the SeekHead points there): only the head and that place are read. */
    @Test fun matroskaChaptersAtTheEnd() {
        fun el(id: Long, vararg data: ByteArray): ByteArray {
            val body = data.fold(ByteArray(0)) { a, b -> a + b }
            var i = byteArrayOf()
            for (s in 24 downTo 0 step 8) if (id shr s != 0L) i += (id shr s).toByte()
            return i + byteArrayOf(0x08, 0, 0, 0, 0).also { for (k in 1..4) it[k] = (body.size shr (8 * (4 - k))).toByte() } + body
        }
        fun n(v: Long) = ByteArray(8) { (v shr (8 * (7 - it))).toByte() }
        val atoms = listOf(0L to "One", 90L to "Two").map { (s, t) -> el(0xB6, el(0x91, n(s * 1_000_000_000)), el(0x80, el(0x85, t.toByteArray()))) }
        val chapters = el(0x1043A770, el(0x45B9, *atoms.toTypedArray()))
        val film = el(0x1F43B675, ByteArray(300_000))
        fun seek(pos: Long) = el(0x114D9B74, el(0x4DBB, el(0x53AB, n(0x1043A770)), el(0x53AC, n(pos))))
        val body = seek((seek(0).size + film.size).toLong()) + film + chapters
        val all = el(0x1A45DFA3, ByteArray(20)) + el(0x18538067, body)
        var read = 0
        val counted = Chapters.Bytes { at, count -> of(all).read(at, count).also { read += it.size } }
        assertEquals(listOf(Chapter(0, "One"), Chapter(90_000, "Two")), Chapters.read(counted))
        assertTrue("read $read", read < Chapters.HEAD + 20_000)
        // A torrent's far end is not asked for.
        assertTrue(Chapters.read { at, count -> if (at > 100_000) ByteArray(0) else of(all).read(at, count) }.isEmpty())
    }

    /** Cut short or with a byte wrong anywhere: fewer chapters or none, never a crash or a hang. */
    @Test(timeout = 30_000) fun brokenFiles() {
        for (name in listOf("chapters.mkv", "chapters.mp4")) {
            val b = file(name)
            for (n in b.indices) Chapters.read(of(b.copyOf(n)))
            for (n in b.indices) for (v in intArrayOf(0, 1, 0x7F, 0xFF)) Chapters.read(of(b.copyOf().also { it[n] = v.toByte() }))
        }
    }

    @Test fun namesThatOnlyCountAreNone() {
        for (s in listOf("Chapter 07", "chapter 1", "12", "00:12:31.500", " ", "Kapitel 3", null)) assertEquals(s, null, Chapters.nameOf(s))
        for (s in listOf("Chapter 1: The Boy", "1917", "Opening")) assertEquals(s, Chapters.nameOf(s))
    }

    @Test fun whichOneAndWhereTheCutsAre() {
        assertEquals(listOf(0, 0, 1, 2), listOf(0L, 19_999L, 20_000L, 119_000L).map { Chapters.at(expected, it) })
        assertEquals(-1, Chapters.at(emptyList(), 5))
        assertEquals(listOf(20_000f / 120_000, 65_500f / 120_000), Chapters.cuts(expected, 120_000))
        assertTrue(Chapters.tidy(expected.take(1)).isEmpty())
    }
}
