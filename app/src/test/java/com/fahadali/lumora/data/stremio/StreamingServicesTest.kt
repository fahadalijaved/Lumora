package com.fahadali.lumora.data.stremio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class StreamingServicesTest {

    private fun config(link: String) = String(Base64.getUrlDecoder().decode(link.removeSuffix("/manifest.json").substringAfterLast('/')))

    @Test fun theLinkSaysTheServicesAndNothingElse() {
        assertEquals("nfx,atp::::1:0:", config(StreamingServices.link(listOf("atp", "nfx", "bogus"))))
        assertEquals("no Netflix, no Netflix Top 10", "amp::::0:0:", config(StreamingServices.link(listOf("amp"))))
        assertFalse("a path part of its own", StreamingServices.link(StreamingServices.ALL.map { it.code }).substringAfter("://").substringAfter('/').removeSuffix("/manifest.json").contains('/'))
    }

    @Test fun whatIsInstalledIsReadFromItsCatalogs() {
        fun addon(id: String, vararg catalogs: String) = Addon(
            "https://x/manifest.json",
            Manifest(id, id, "1", null, null, emptyList(), null, catalogs.map { CatalogDef("movie", it, it, emptyList(), emptyList()) }, emptyList(), false),
        )
        assertEquals(setOf("nfx", "dnp"), StreamingServices.picked(listOf(addon("other", "amp"), addon(StreamingServices.ADDON_ID, "nfx", "dnp", "netflix-top10-global"))))
        assertEquals(emptySet<String>(), StreamingServices.picked(emptyList()))
    }

    @Test fun homeInvitesUntilOneIsPickedOrTheCardIsClosed() {
        fun addon(id: String, vararg catalogs: String) = Addon(
            "https://x/manifest.json",
            Manifest(id, id, "1", null, null, emptyList(), null, catalogs.map { CatalogDef("movie", it, it, emptyList(), emptyList()) }, emptyList(), false),
        )
        val plain = listOf(addon("com.linvo.cinemeta", "top"))
        org.junit.Assert.assertTrue(StreamingServices.invites(plain, closed = false))
        assertFalse("closed", StreamingServices.invites(plain, closed = true))
        assertFalse("picked", StreamingServices.invites(plain + addon(StreamingServices.ADDON_ID, "nfx"), closed = false))
        assertFalse("the addons aren't known yet: it never flashes by", StreamingServices.invites(emptyList(), closed = false))
    }

    @Test fun aServicesRowIsKnownByItsName() {
        assertEquals("Prime Video", StreamingServices.serviceOf("Prime  Video"))
        assertEquals("Netflix Top 10", StreamingServices.serviceOf("Netflix Top 10 Movies (Global)"))
        assertEquals("Shahid", StreamingServices.serviceOf("Shahid VIP"))
        assertEquals("Sony LIV", StreamingServices.serviceOf("Sony Liv"))
        assertNull(StreamingServices.serviceOf("Popular"))
    }
}
