package com.fahadali.lumora.data.stremio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** People names compared the way a person would, and always the WHOLE name (B3). */
class PeopleTest {

    @Test fun `accents, case, dots and spaces don't make two people`() {
        assertTrue(People.same("Timothée Chalamet", "Timothee Chalamet"))
        assertTrue(People.same("Benicio Del Toro", "Benicio del Toro"))
        assertTrue(People.same("Pedro Almodóvar", "pedro almodovar"))
        assertTrue(People.same("J.J. Abrams", "JJ Abrams"))
        assertTrue(People.same("  Denis   Villeneuve ", "Denis Villeneuve"))
        // Decomposed (NFD) and precomposed é are one letter.
        assertTrue(People.same("Timothée Chalamet", "Timothée Chalamet"))
        // Cinemeta's escaped apostrophe, and a curly one.
        assertTrue(People.same("Deirdre O&apos;Connell", "Deirdre O'Connell"))
        assertTrue(People.same("Josh O’Connor", "Josh O'Connor"))
        assertEquals("timothee chalamet", People.norm("Timothée  CHALAMET"))
    }

    @Test fun `a part of a name is never the person`() {
        assertFalse(People.same("Pedro Pascal", "Pedro Almodóvar"))
        assertFalse(People.same("Pedro Pascal", "Pascal Laugier"))
        assertFalse(People.same("Pedro Pascal", "Pascal Plante"))
        assertFalse(People.same("Pedro Pascal", "Pedro"))
        assertFalse(People.same("Chris Evans", "Chris Evans Jr"))
        assertFalse("two blanks are nobody", People.same("", " "))
    }

    @Test fun `the first year of a release line`() {
        assertEquals(2019, People.yearOf("2019–2023"))
        assertEquals(2026, People.yearOf("2026–"))
        assertEquals(2008, People.yearOf("2008-2013"))
        assertEquals(2021, People.yearOf("2021"))
        assertEquals(1999, People.yearOf("1999-03-31T00:00:00.000Z"))
        assertNull(People.yearOf(null))
        assertNull(People.yearOf(""))
        assertNull(People.yearOf("TBA"))
        assertNull("not a year inside a longer number", People.yearOf("123456"))
    }
}
