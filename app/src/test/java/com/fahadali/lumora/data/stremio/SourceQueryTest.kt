package com.fahadali.lumora.data.stremio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceQueryTest {
    private val remux = "Sample.2160p.BluRay.REMUX.HDR.DV.TrueHD.Atmos"
    private val web = "Sample.1080p.WEB-DL.DDP5.1.H.264"

    @Test fun emptyQueryMatchesEverything() = assertTrue(SourceQuery.matches("  ", web))

    @Test fun spellingsOfBluRayAllMatch() {
        for (q in listOf("bluray", "blu-ray", "blu ray", "BLURAY")) assertTrue(q, SourceQuery.matches(q, remux))
    }

    @Test fun everyWordMustMatch() {
        assertTrue(SourceQuery.matches("bluray 2160", remux))
        assertFalse(SourceQuery.matches("bluray 1080", remux))
    }

    @Test fun punctuationInsideTheReleaseNameIsIgnored() = assertTrue(SourceQuery.matches("webdl", web))

    @Test fun searchesAcrossAllFields() = assertTrue(SourceQuery.matches("comet 4k", "Some.Release", null, "Comet", "4K"))

    @Test fun pureSymbolsDontMatchEverything() = assertFalse(SourceQuery.matches("--", "abc"))
}
