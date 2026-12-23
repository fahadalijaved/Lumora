package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The English name of what was said ([SpokenNames]), on Wikidata's own answers of 2026-12-23. */
class SpokenNamesTest {
    private fun answer(vararg found: Pair<String, String>) = """{"search":[${found.joinToString { (l, d) -> """{"label":"$l","description":"$d"}""" }}]}"""

    @Test
    fun onlyWordsInOtherScriptsAreAskedAbout() {
        assertTrue(SpokenNames.needed("जॉन विक"))
        assertTrue(SpokenNames.needed("جان وک 4"))
        assertFalse(SpokenNames.needed("Amélie 2"))
    }

    @Test
    fun theFilmBeforeTheVillageOfTheSameName() {
        val r = SpokenNames.read(answer("Cholet" to "commune in Maine-et-Loire, France", "Sholay" to "1975 Indian Hindi-language action film", "Aag" to "2007 film directed by Ram Gopal Varma"))
        assertEquals(listOf("Sholay", "Aag"), r.map { it.text })
    }

    @Test
    fun aPersonIsToldFromATitle() {
        val r = SpokenNames.read(answer("Shah Rukh Khan" to "Indian actor, producer and television personality", "Shahrukh Khan" to "Indian cricketer", "Shahrukh Khan filmography" to "filmography of Indian actor Shah Rukh Khan"))
        assertEquals("Shah Rukh Khan", r.first().text)
        assertTrue(r.first().person)
        assertFalse(SpokenNames.read(answer("John Wick" to "2014 film directed by Chad Stahelski")).first().person)
    }

    @Test
    fun theLanguageOfTheScript() {
        assertEquals("hi", SpokenNames.languages("शोले", null).first())
        assertEquals("ur", SpokenNames.languages("مولا جٹ", "ar-SA").first())
        assertEquals("ar", SpokenNames.languages("الجوكر", null).first())
        assertEquals("what was spoken goes first where the letters allow it", "ur", SpokenNames.languages("جان وک", "ur-PK").first())
    }
}
