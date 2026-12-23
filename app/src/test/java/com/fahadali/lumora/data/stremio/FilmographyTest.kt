package com.fahadali.lumora.data.stremio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringReader

/** What a person is known for ([Filmography]), from answers shaped as Wikidata's. */
class FilmographyTest {
    private val asked = ArrayList<String>()

    private fun claim(prop: String, value: String) = "\"$prop\":[{\"mainsnak\":{\"snaktype\":\"value\",\"datavalue\":{\"value\":$value,\"type\":\"x\"}},\"rank\":\"normal\"}]"
    private fun item(q: String) = "{\"entity-type\":\"item\",\"id\":\"$q\"}"
    private fun title(q: String, name: String, imdb: String, kind: String, year: Int, vararg roles: String) =
        "\"$q\":{\"type\":\"item\",\"labels\":{\"mul\":{\"language\":\"mul\",\"value\":\"$name\"}},\"claims\":{" + (listOf(
            claim("P345", "\"$imdb\""), claim("P31", item(kind)), claim("P577", "{\"time\":\"+$year-03-31T00:00:00Z\",\"precision\":11}"), claim("P999", "{\"deep\":[1,{\"a\":2}]}"),
        ) + roles.map { claim(it, item("Q1")) }).joinToString(",") + "}}"

    private fun answers(people: String, known: Set<String> = emptySet()) = Filmography { url, read ->
        val u = java.net.URLDecoder.decode(url, "UTF-8")
        asked += u
        read(StringReader(when {
            "wbsearchentities" in u -> "{\"search\":[$people]}"
            "list=search" in u && "P345=tt" in u -> "{\"query\":{\"search\":[" + (if (known.any { "=$it" in u }) "{\"title\":\"Q9\"}" else "") + "]}}"
            "list=search" in u -> "{\"query\":{\"search\":[{\"title\":\"Q10\"},{\"title\":\"Q11\"},{\"title\":\"Q12\"},{\"title\":\"Q13\"}]}}"
            else -> "{\"success\":1,\"entities\":{" + listOf(
                title("Q12", "Growing Pains", "tt0088527", "Q5398426", 1985, "P161"),
                title("Q10", "Titanic", "tt0120338", "Q11424", 1997, "P161"),
                title("Q13", "Titanic: The Game", "tt0999999", "Q7889", 1998, "P161"),
                title("Q11", "Before the Flood", "tt5929776", "Q11424", 2016, "P161", "P57"),
            ).joinToString(",") + "}}"
        }))
    }

    @Test
    fun theBestKnownFirstAndEachUnderWhatTheyDid() = runBlocking {
        val found = answers("{\"id\":\"Q1\",\"label\":\"Leonardo DiCaprio\",\"description\":\"American actor\"}").of("Leonardo DiCaprio", null)!!
        assertEquals(listOf("Titanic", "Before the Flood", "Growing Pains"), found.starring.map { it.name })
        assertEquals(listOf("Before the Flood"), found.directed.map { it.name })
        assertEquals("a series is one", listOf("movie", "movie", "series"), found.starring.map { it.type })
        assertEquals("1997", found.starring.first().releaseInfo)
        assertEquals("tt0120338", found.starring.first().id)
        assertTrue(found.wiki)
    }

    @Test
    fun namesakesAreToldApartByTheTitleTheyWerePickedOn() = runBlocking {
        val two = "{\"id\":\"Q2\",\"label\":\"Chris Evans\",\"description\":\"English presenter\"},{\"id\":\"Q1\",\"label\":\"Chris Evans\",\"description\":\"American actor\"}"
        assertEquals("Q1 is in it", 3, answers(two, known = setOf("Q1")).of("Chris Evans", "tt0848228")!!.starring.size)
        assertTrue(asked.last { "list=search" in it }.contains("P161=Q1|"))
    }

    @Test
    fun noAnswerIsNoList() = runBlocking {
        assertNull(answers("").of("Nobody At All", null))
        assertNull(Filmography { _, _ -> throw IOException("down") }.of("Keanu Reeves", null))
    }
}
