package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.player.TvTracksPanel.Group
import com.fahadali.lumora.tv.player.TvTracksPanel.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dock's languages and versions ([TvDockRules]). */
class TvDockRulesTest {
    private val film = listOf(Item("3:0:0", "English", "Forced"), Item("3:1:0", "English", null), Item("3:2:0", "French", "SDH"))
    private val addons = listOf(
        Group("ar", "Arabic", listOf(Item("u1", "Arabic 1", "OpenSubtitles v3"), Item("u2", "Arabic 2", "OpenSubtitles v3"), Item("u3", "Arabic 3", "SubDL"))),
        Group("en", "English", listOf(Item("u4", "English", "SubDL"))),
    )

    private fun languages(want: String? = null, files: List<Group>? = addons) = TvDockRules.languages(film, files, want, "In the film")

    @Test
    fun theFilmsTracksAndTheAddonsFilesAreOneLanguage() {
        val l = languages()
        assertEquals(listOf("English", "French", "Arabic"), l.map { it.name })
        assertEquals(listOf("In the film", "In the film", "SubDL"), l[0].versions.map { it.label })
        assertFalse(l[0].versions[0].file)
        assertTrue(l[0].versions[2].file)
    }

    @Test
    fun theUsersLanguageLeads() = assertEquals("Arabic", languages(want = "arabic").first().name)

    @Test
    fun filesOfOneAddonAreNumberedOnlyWhenThereAreSeveral() {
        assertEquals(listOf("OpenSubtitles v3  1", "OpenSubtitles v3  2", "SubDL"), languages().last().versions.map { it.label })
    }

    @Test
    fun okOnALanguageTakesTheFilmsOwnFullTrack() {
        val english = languages().first()
        assertEquals("not the one with only the forced lines", "t:3:1:0", TvDockRules.best(english, "Forced").id)
        assertEquals("a:u1", TvDockRules.best(languages().last(), "Forced").id)
    }

    @Test
    fun whileTheAddonsAreAskedTheFilmsAreThere() = assertEquals(2, languages(files = null).size)
}
