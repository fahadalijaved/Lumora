package com.fahadali.lumora.data.stremio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringReader
import java.nio.file.Files

/** A film's series in order, out of answers shaped as Wikidata gave them (2026-12-25). */
class FilmSeriesTest {
    private fun claim(p: String, v: String) = "\"$p\":[{\"mainsnak\":{\"datavalue\":{\"value\":$v}}}]"
    private fun film(q: String, name: String, imdb: String, kind: String, year: Int?, vararg series: String) =
        "\"$q\":{\"labels\":{\"mul\":{\"value\":\"$name\"}},\"claims\":{" + listOfNotNull(
            claim("P345", "\"$imdb\""), claim("P31", "{\"id\":\"$kind\"}"), year?.let { claim("P577", "{\"time\":\"+$it-01-01T00:00:00Z\"}") },
            series.takeIf { it.isNotEmpty() }?.let { s -> "\"P179\":[" + s.joinToString(",") { "{\"mainsnak\":{\"datavalue\":{\"value\":{\"id\":\"$it\"}}}}" } + "]" },
        ).joinToString(",") + "}}"

    private val films = mapOf(
        "Q1" to film("Q1", "The Fellowship", "tt1", "Q11424", 2001, "S1", "S2"),
        "Q3" to film("Q3", "The Return", "tt3", "Q11424", 2003, "S1", "S2"),
        "Q2" to film("Q2", "The Two Towers", "tt2", "Q11424", 2002, "S1", "S2"),
        "Q4" to film("Q4", "The Hobbit", "tt4", "Q11424", 2012, "S2"),
        "Q5" to film("Q5", "The Hunt", "tt5", "Q18011172", 2027, "S1"),
        "Q6" to film("Q6", "A Show", "tt6", "Q5398426", 2022, "S1", "S2"),
        "Q7" to film("Q7", "Next Year", "tt7", "Q11424", 2099, "S1"),
        "Q8" to film("Q8", "Alone", "tt8", "Q11424", 2010),
    )
    private var asked = 0
    private val series = FilmSeries({ url, read ->
        asked++
        val u = java.net.URLDecoder.decode(url, "UTF-8")
        fun found(vararg q: String) = "{\"query\":{\"search\":[" + q.joinToString(",") { "{\"title\":\"$it\"}" } + "]}}"
        read(StringReader(when {
            "P179=S1" in u -> found("Q3", "Q1", "Q5", "Q2", "Q6", "Q7")
            "P179=S2" in u -> found("Q4", "Q3", "Q1", "Q2", "Q6")
            "P345=tt" in u -> u.substringAfter("P345=tt").take(1).let { n -> if ("Q$n" in films) found("Q$n") else found() }
            else -> "{\"entities\":{" + films.filterKeys { "=$it&" in u || "=$it|" in u || "|$it|" in u || "|$it&" in u }.values.joinToString(",") + "}}"
        }))
    }, thisYear = { 2026 })

    @Test fun theClosestSeriesInOrderOnlyWhatIsOut() = runBlocking {
        val l = series.of("tt2")!!
        assertEquals(listOf("The Fellowship", "The Two Towers", "The Return"), l.map { it.name })
        assertEquals(listOf("tt1", "tt2", "tt3"), l.map { it.id })
        assertEquals("2002", l[1].releaseInfo)
    }

    @Test fun aFilmAloneOrUnknownHasNone() = runBlocking {
        assertTrue(series.of("tt8")!!.isEmpty())
        assertTrue(series.of("tt9")!!.isEmpty())
    }

    @Test fun noAnswerIsNotKept() = runBlocking {
        assertNull(FilmSeries({ _, _ -> throw IOException("429") }).of("tt1"))
        val dir = Files.createTempDirectory("series").toFile()
        var up = false
        val shelf = SeriesShelf(dir) { if (up) series.of(it) else null }
        assertTrue(shelf.of("tt1", online = true).isEmpty())
        up = true
        assertTrue("not on mobile data", shelf.of("tt1", online = false).isEmpty())
        val first = shelf.of("tt1", online = true)
        assertEquals(3, first.size)
        asked = 0
        assertEquals(first, shelf.of("tt1", online = true))
        assertEquals(first, shelf.of("tt1", online = false))
        assertEquals("kept", 0, asked)
        dir.deleteRecursively()
        Unit
    }
}
