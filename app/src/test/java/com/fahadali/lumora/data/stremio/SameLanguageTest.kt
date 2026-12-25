package com.fahadali.lumora.data.stremio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringReader

/** A Hindi film goes with Hindi films (the owner, 2026-12-25, on Chalte Chalte), in answers shaped as Wikidata's. */
class SameLanguageTest {
    private fun ids(p: String, vararg v: String) = "\"$p\":[" + v.joinToString(",") { "{\"mainsnak\":{\"datavalue\":{\"value\":{\"id\":\"$it\"}}}}" } + "]"
    private fun film(q: String, name: String, imdb: String, year: Int, languages: List<String>, cast: List<String>, genre: String = "G1", kind: String = "Q11424") =
        "\"$q\":{\"labels\":{\"en\":{\"value\":\"$name\"}},\"claims\":{\"P345\":[{\"mainsnak\":{\"datavalue\":{\"value\":\"$imdb\"}}}]," +
            "\"P577\":[{\"mainsnak\":{\"datavalue\":{\"value\":{\"time\":\"+$year-01-01T00:00:00Z\"}}}}]," +
            listOf(ids("P31", kind), ids("P364", *languages.toTypedArray()), ids("P161", *cast.toTypedArray()), ids("P136", genre)).joinToString(",") + "}}"

    private val hindi = listOf("Q1568")
    private val films = mapOf(
        "Q1" to film("Q1", "Chalte Chalte", "tt0346723", 2003, hindi, listOf("SRK", "RANI")),
        "Q2" to film("Q2", "Sholay", "tt2", 1975, hindi, listOf("AB"), "G2"),
        "Q3" to film("Q3", "Hum Tum", "tt3", 2004, hindi, listOf("RANI")),
        "Q4" to film("Q4", "Kuch Kuch Hota Hai", "tt4", 1998, hindi, listOf("SRK", "RANI")),
        "Q5" to film("Q5", "Close Encounters", "tt5", 1977, listOf("Q1860", "Q1568"), listOf("X")),
        "Q6" to film("Q6", "Not Out Yet", "tt6", 2027, hindi, listOf("SRK"), kind = "Q18011172"),
        "Q9" to film("Q9", "The Matrix", "tt0133093", 1999, listOf("Q1860"), listOf("KR")),
    )
    private val asked = ArrayList<String>()
    private val same = SameLanguage { url, read ->
        val u = java.net.URLDecoder.decode(url, "UTF-8")
        asked += u
        fun found(vararg q: String) = "{\"query\":{\"search\":[" + q.joinToString(",") { "{\"title\":\"$it\"}" } + "]}}"
        read(StringReader(when {
            "P345=tt0346723" in u -> found("Q1")
            "P345=tt0133093" in u -> found("Q9")
            "P345=tt" in u -> found()
            "P161=SRK" in u -> found("Q1", "Q4", "Q6", "Q3")
            "list=search" in u -> found("Q2", "Q5", "Q1", "Q4")
            else -> "{\"entities\":{" + u.substringAfter("ids=").substringBefore("&").split("|").mapNotNull(films::get).joinToString(",") + "}}"
        }))
    }

    @Test fun aHindiFilmGetsHindiFilmsItsOwnPeopleFirst() = runBlocking {
        assertEquals(listOf("Kuch Kuch Hota Hai", "Hum Tum", "Sholay"), same.like("tt0346723", series = false).map { it.name })
        assertTrue("only its language is asked for", asked.filter { "P31=" in it }.all { "P364=Q1568" in it })
    }

    @Test fun anEnglishOneOrAnUnknownOneIsLeftToTheUsualWay() = runBlocking {
        assertTrue(same.like("tt0133093", series = false).isEmpty())
        assertEquals("the title and what it is, nothing more", 2, asked.size)
        assertTrue(same.like("tt77", series = false).isEmpty())
    }

    @Test fun whereEnglishIsSpokenNothingIsAsked() {
        assertTrue(SameLanguage.surelyEnglish("United States, India"))
        assertTrue(SameLanguage.surelyEnglish("USA"))
        assertFalse(SameLanguage.surelyEnglish("India"))
        assertFalse(SameLanguage.surelyEnglish(null))
    }

    // ── In the engine ──

    private val seed = Meta(
        MetaPreview("tt0346723", "movie", "Chalte Chalte", "p", null, null, null, "2003", null, listOf("Drama", "Romance"), imdbId = "tt0346723"),
        null, emptyList(), emptyList(), emptyList(), imdbId = "tt0346723", country = "India",
    )

    private fun engine(find: suspend (String, Boolean, Boolean) -> List<SameLanguage.Title>) = RelatedEngine(1L, { emptyList() }, fetchText = { url: String ->
        val id = url.substringAfterLast('/').removeSuffix(".json")
        when {
            "/meta/movie/tt10" in url -> "{\"meta\":{\"id\":\"$id\",\"type\":\"movie\",\"name\":\"Kabhi Khushi Kabhie Gham\",\"poster\":\"p\",\"releaseInfo\":\"2025\",\"genres\":[\"Drama\"]}}"
            "/meta/movie/tt11" in url -> "{\"meta\":{\"id\":\"$id\",\"type\":\"movie\",\"name\":\"A Cartoon\",\"poster\":\"p\",\"genres\":[\"Animation\",\"Drama\"]}}"
            else -> null
        }
    }, dir = null, pageTimeoutMs = 300L, sameLanguage = find)

    @Test fun theRowIsMadeOfThemUnderTheNamesPeopleKnow() = runBlocking {
        val e = engine { _, _, _ -> listOf("tt10", "tt11", "tt12", "tt13", "tt14", "tt15").map { SameLanguage.Title(it, "Wikidata's $it", 2001) } }
        val got = e.forTitleResult(seed, setOf("stremio:movie:tt13"))
        assertEquals(RelatedVia.LANGUAGE, got.via)
        assertEquals("no cartoon, nothing watched", listOf("tt10", "tt12", "tt14", "tt15"), got.items.map { it.id })
        assertEquals(listOf("Kabhi Khushi Kabhie Gham", "Wikidata's tt12"), got.items.take(2).map { it.name })
        assertEquals("the year it came out, not when it was shown again", "2001", got.items.first().releaseInfo)
        assertEquals("kept", got.items, e.cached("stremio:movie:tt0346723"))
    }

    @Test fun withoutAnAnswerTheRowIsNotKept() = runBlocking {
        val e = engine { _, _, _ -> throw IOException("429") }
        e.forTitleResult(seed, emptySet())
        assertEquals(null, e.cached("stremio:movie:tt0346723"))
    }
}
