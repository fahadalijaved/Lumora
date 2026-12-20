package com.fahadali.lumora.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A new profile's setup and "Copy from another profile" (R2-12, P42). */
class ProfileSetupRulesTest {

    private val basics = listOf(
        "https://v3-cinemeta.strem.io/manifest.json",
        "https://opensubtitles-v3.strem.io/manifest.json",
    )

    private fun src(id: Long, extras: Int, streams: Int, addons: Int = extras + 2, locked: Boolean = false) =
        CopySource(id, "P$id", addons, extras, streams, locked)

    @Test fun theBasicsAreKnownWhateverTheirSpelling() {
        assertTrue(ProfileSetupRules.isBasic("https://v3-cinemeta.strem.io/manifest.json", basics))
        assertTrue(ProfileSetupRules.isBasic("  HTTPS://V3-Cinemeta.strem.io/manifest.json ", basics))
        assertTrue(ProfileSetupRules.isBasic("http://opensubtitles-v3.strem.io/manifest.json?x=1", basics))
        assertFalse(ProfileSetupRules.isBasic("https://torrentio.strem.fun/realdebrid=KEY/manifest.json", basics))
        assertFalse(ProfileSetupRules.isBasic("https://aiometadata.example/abc/manifest.json", basics))
    }

    @Test fun theAppsOwnBasicsAreTheDefaultAddons() {
        // The default list the app installs is the one checked against.
        assertTrue(ProfileSetupRules.isBasic("https://v3-cinemeta.strem.io/manifest.json"))
        assertTrue(ProfileSetupRules.isBasic("https://opensubtitles-v3.strem.io/manifest.json"))
    }

    @Test fun setupOffersOthersWithMoreThanTheBasics() {
        val all = listOf(src(1, extras = 4, streams = 2), src(2, extras = 0, streams = 0), src(3, extras = 1, streams = 0), src(9, extras = 5, streams = 5))
        // Never the new profile itself; a profile with only Cinemeta + subtitles is "Start with the basics" again.
        assertEquals(listOf(1L, 3L), ProfileSetupRules.forSetup(9, all).map { it.id })
    }

    @Test fun theSourcesSheetOffersOnlyProfilesWithStreams() {
        val all = listOf(src(1, extras = 4, streams = 2), src(3, extras = 1, streams = 0), src(5, extras = 2, streams = 1))
        // Not the profile asking (5), not one without stream addons (3).
        assertEquals(listOf(1L), ProfileSetupRules.forStreams(5, all).map { it.id })
        assertEquals(listOf(1L, 5L), ProfileSetupRules.forStreams(3, all).map { it.id })
        assertTrue(ProfileSetupRules.forStreams(1, listOf(src(1, 3, 3))).isEmpty())
    }

    @Test fun theCopyRowNamesItsOneSource() {
        assertEquals("P1", ProfileSetupRules.singleName(listOf(src(1, 2, 1))))
        assertNull(ProfileSetupRules.singleName(listOf(src(1, 2, 1), src(2, 3, 1))))
        assertNull(ProfileSetupRules.singleName(emptyList()))
    }

    @Test fun profileOrderIsKept() {
        val all = listOf(src(7, 1, 1), src(2, 1, 1), src(4, 1, 1))
        assertEquals(listOf(7L, 2L, 4L), ProfileSetupRules.forSetup(99, all).map { it.id })
        assertEquals(listOf(7L, 2L, 4L), ProfileSetupRules.forStreams(99, all).map { it.id })
    }
}
