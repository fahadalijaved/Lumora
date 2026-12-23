package com.fahadali.lumora.data.stremio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgeRatingTest {
    @Test
    fun aBoardsWordsAsAnAge() {
        assertEquals(AgeRating.Rating(17, "R"), AgeRating.read("R"))
        assertEquals(AgeRating.Rating(13, "PG-13"), AgeRating.read("PG-13"))
        assertEquals(16, AgeRating.read("FSK 16")?.age)
        assertEquals(15, AgeRating.read("15 certificate")?.age)
        assertEquals(15, AgeRating.read("MA15+")?.age)
        assertEquals(0, AgeRating.read("G")?.age)
        assertEquals(0, AgeRating.read("FSK 0")?.age)
        assertNull(AgeRating.read("unrated"))
        assertNull("a year is no age", AgeRating.read("rating of 1999"))
        assertNull(AgeRating.read(null))
    }
}
