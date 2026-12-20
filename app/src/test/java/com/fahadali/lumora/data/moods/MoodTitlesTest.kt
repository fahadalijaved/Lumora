package com.fahadali.lumora.data.moods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodTitlesTest {

    private fun key(vararg g: String, series: Boolean = false) = MoodTitles.phraseKey(g.toList(), series)

    @Test
    fun eachRowOfTheTable() {
        assertEquals("thriller", key("Thriller"))
        assertEquals("horror", key("Horror"))
        assertEquals("scifi_mystery", key("Sci-Fi", "Mystery"))
        assertEquals("crime", key("Crime"))
        assertEquals("scifi", key("Science Fiction"))
        assertEquals("romcom", key("Comedy", "Romance"))
        assertEquals("comedy", key("Comedy"))
        assertEquals("romance", key("Romance"))
        assertEquals("fantasy", key("Fantasy"))
        assertEquals("war", key("War & Politics", series = true))
        assertEquals("adventure", key("Adventure"))
        assertEquals("animation", key("Animation"))
        assertEquals("family", key("Family"))
        assertEquals("documentary", key("Documentary"))
        assertEquals("mystery", key("Mystery"))
        assertEquals("drama", key("Drama"))
        assertEquals("action", key("Action"))
        assertEquals(17, MoodTitles.KEYS.size)
    }

    @Test
    fun theFirstRuleWins() {
        assertEquals("thriller", key("Crime", "Drama", "Thriller"))
        assertEquals("thriller", key("Horror", "Thriller"))
        assertEquals("scifi_mystery", key("Mystery", "Sci-Fi"))
        assertEquals("crime", key("Crime", "Sci-Fi"))
        assertEquals("romcom", key("Drama", "Romance", "Comedy"))
        assertEquals("comedy", key("Comedy", "Family"))
        assertEquals("drama", key("Drama", "Action"))
        // "Sci-Fi & Fantasy" is Sci-Fi first.
        assertEquals("scifi", key("Sci-Fi & Fantasy", series = true))
    }

    @Test
    fun noRuleIsNull() {
        assertNull(key("Reality-TV"))
        assertNull(key("Talk-Show", "News"))
        assertNull(MoodTitles.phraseKey(emptyList(), false))
    }

    /** One unit per character. */
    private val measure: (String) -> Float = { it.length.toFloat() }

    @Test
    fun onlyTheTitleIsEllipsized() {
        val before = "More tense thrillers like "
        val title = "The Girl with the Dragon Tattoo"
        // Fits: untouched.
        assertEquals(before + title, MoodTitles.fit(before, title, "", 200f, measure))
        // Ten units for the title: nine characters (trailing space dropped) and the ellipsis.
        val cut = MoodTitles.fit(before, title, "", (before.length + 10).toFloat(), measure)
        assertTrue(cut.startsWith(before))
        assertTrue(cut.endsWith("…"))
        assertTrue(cut.length <= before.length + 10)
        assertEquals(before + "The Girl…", cut)
        // Nothing of the title fits: the phrase stays whole.
        assertEquals(before + "…", MoodTitles.fit(before, title, "", before.length.toFloat(), measure))
        // A template with text after the title keeps it too.
        assertEquals("Like Sicar…, more", MoodTitles.fit("Like ", "Sicario", ", more", 17f, measure))
    }
}
