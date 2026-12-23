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
    fun aFilePickedFromAnAddonIsStillThatFileOnceItIsATrack() {
        val added = film + Item("3:9:0", "Arabic", "SubDL", selected = true, file = "u3")
        val l = TvDockRules.languages(added, addons, null, "In the film")
        assertEquals("listed once", listOf("OpenSubtitles v3  1", "OpenSubtitles v3  2", "SubDL"), l.first { it.name == "Arabic" }.versions.map { it.label })
        assertEquals("a:u3", TvDockRules.idOf(added.last()))
        val own = TvDockRules.languages(film + Item("3:9:0", "Urdu", "Your file", file = "content://x"), addons, null, "In the film").first { it.name == "Urdu" }
        assertEquals(listOf("Your file"), own.versions.map { it.label })
        assertTrue(own.versions.single().file)
    }

    @Test
    fun tracksThatReadTheSameAreNumbered() {
        val l = TvDockRules.languages(listOf(Item("a", "English"), Item("b", "English"), Item("c", "English", "SDH")), null, null, "In the film").single()
        assertEquals(listOf("In the film  1", "In the film  2", "In the film"), l.versions.map { it.label })
    }

    @Test
    fun whileTheAddonsAreAskedTheFilmsAreThere() = assertEquals(2, languages(files = null).size)

    @Test
    fun aBluRaysOwnSubtitlesArePictures() {
        assertTrue(TvDockRules.isPicture("application/pgs", null))
        // Extracted while the file is read: what they were is in the codecs.
        assertTrue(TvDockRules.isPicture("application/x-media3-cues", "application/pgs"))
        assertTrue(TvDockRules.isPicture("application/x-media3-cues", "application/vobsub"))
        assertFalse(TvDockRules.isPicture("application/x-media3-cues", "application/x-subrip"))
        assertFalse(TvDockRules.isPicture("text/x-ssa", null))
    }
}
