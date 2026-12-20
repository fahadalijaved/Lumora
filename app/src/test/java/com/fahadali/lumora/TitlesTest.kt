package com.fahadali.lumora

import com.fahadali.lumora.ui.common.Titles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitlesTest {
    @Test fun stripsLanguagePrefix() {
        assertEquals("Last Reckoning", Titles.clean("EN: Last Reckoning (2026)"))
        assertEquals("CUDAK", Titles.clean("PL: CUDAK (2021)"))
        assertEquals("The Great Indian Kapil Show", Titles.clean("IN: The Great Indian Kapil Show (2024)"))
    }

    @Test fun stripsBracketAndPipeTags() {
        assertEquals("Dune", Titles.clean("[4K] Dune (2021)"))
        assertEquals("Hustle", Titles.clean("|IN| Hustle"))
        assertEquals("Movie", Titles.clean("4K | EN: Movie"))
        assertEquals("Movie", Titles.clean("EN - Movie"))
    }

    @Test fun leavesRealTitlesAlone() {
        assertEquals("WALL-E", Titles.clean("WALL-E"))
        assertEquals("Mission: Impossible", Titles.clean("Mission: Impossible"))
        assertEquals("M3GAN", Titles.clean("M3GAN (2022)"))
        assertEquals("1917", Titles.clean("1917 (2019)"))
        assertEquals("Disney Plus 5 FHD", Titles.clean("Disney Plus 5 FHD"))
    }

    @Test fun neverReturnsBlank() {
        assertEquals("EN:", Titles.clean("EN:"))
        assertEquals("(2021)", Titles.clean("(2021)"))
    }

    @Test fun year() {
        assertEquals("2026", Titles.year("EN: Last Reckoning (2026)"))
        assertNull(Titles.year("WALL-E"))
    }
}
