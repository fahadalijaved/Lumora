package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Language codes as Settings keeps them (a player's subtitle pick is saved through this). */
class LangTest {
    @Test fun settingsCodeIsTwoLetters() {
        assertEquals("en", Lang.settingsCode("eng"))
        assertEquals("en", Lang.settingsCode("en-US"))
        assertEquals("en", Lang.settingsCode("EN"))
        assertEquals("fr", Lang.settingsCode("fre"))
        assertEquals("fr", Lang.settingsCode("fra"))
        assertEquals("de", Lang.settingsCode("ger"))
    }

    @Test fun nothingForNoLanguage() {
        assertNull(Lang.settingsCode(null))
        assertNull(Lang.settingsCode(""))
        assertNull(Lang.settingsCode("und"))
    }

    @Test fun savedCodesAreOnesSettingsOffers() {
        assertTrue(Lang.settingsCode("eng") in Lang.CHOICES)
        assertTrue(Lang.settingsCode("ara") in Lang.CHOICES)
    }
}
