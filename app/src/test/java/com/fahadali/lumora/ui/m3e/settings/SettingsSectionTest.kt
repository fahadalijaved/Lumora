package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.m3e.wcagContrast
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sections' colours come from the film being watched: whatever film, their words can be read. */
class SettingsSectionTest {
    private val films = (0 until 360 step 15).flatMap { h -> listOf(4.0, 30.0, 80.0).map { Color(Hct.from(h.toDouble(), it, 80.0).toInt()) } }

    @Test fun wordsReadOnEveryFilmsColours() {
        for (film in films) for (dark in listOf(true, false)) for (s in SettingsSection.entries) {
            val c = s.colours(film, dark)
            fun on(ink: Color) = wcagContrast(ink.toArgb(), c.card.toArgb())
            val what = "$s on ${Integer.toHexString(film.toArgb())} dark=$dark"
            assertTrue("$what title ${on(c.ink)}", on(c.ink) >= 7.0)
            assertTrue("$what line ${on(c.quiet)}", on(c.quiet) >= 4.5)
            assertTrue("$what mark ${on(c.mark)}", on(c.mark) >= 3.0)
        }
    }

    @Test fun anotherFilmIsAnotherPageAndTheSectionsDiffer() {
        val warm = SettingsSection.entries.map { it.colours(films[7], true).card }
        val cold = SettingsSection.entries.map { it.colours(films[43], true).card }
        assertTrue(warm.zip(cold).all { (a, b) -> a != b })
        assertEquals(SettingsSection.entries.size, warm.toSet().size)
    }
}
