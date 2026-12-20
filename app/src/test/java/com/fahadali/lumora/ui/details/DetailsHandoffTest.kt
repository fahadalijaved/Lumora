package com.fahadali.lumora.ui.details

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsHandoffTest {

    @Test
    fun theSectionOnScreenStaysWhenThePageHasIt() {
        val tabs = listOf("episodes", "more", "details")
        assertEquals("more", DetailsHandoff.ownSection(tabs, "more"))
        assertEquals("details", DetailsHandoff.ownSection(tabs, "details"))
    }

    @Test
    fun aSectionThePageLacksFallsBackToTheFirst() {
        val film = listOf("details", "more")
        assertEquals("a film has no Episodes", "details", DetailsHandoff.ownSection(film, "episodes"))
        assertEquals("nothing chosen yet", "details", DetailsHandoff.ownSection(film, null))
        assertNull(DetailsHandoff.ownSection(emptyList<String>(), "more"))
        assertNull(DetailsHandoff.ownSection(emptyList<String>(), null))
    }

    @Test
    fun seasonNumbers() {
        assertEquals(0, DetailsHandoff.seasonOrNull(0))
        assertEquals(3, DetailsHandoff.seasonOrNull(3))
        assertNull(DetailsHandoff.seasonOrNull(-1))
        assertNull(DetailsHandoff.seasonOrNull(null))
    }
}
