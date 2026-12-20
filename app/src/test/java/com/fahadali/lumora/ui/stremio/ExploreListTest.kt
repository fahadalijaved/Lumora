package com.fahadali.lumora.ui.stremio

import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.ExploreAddon
import com.fahadali.lumora.data.stremio.Manifest
import com.fahadali.lumora.ui.stremio.ExploreList.Action
import com.fahadali.lumora.ui.stremio.ExploreList.Filter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreListTest {

    private fun addon(
        id: String,
        name: String,
        description: String? = null,
        official: Boolean = false,
        kinds: Set<String> = setOf(ExploreAddon.KIND_SOURCES),
        configurationRequired: Boolean = false,
        url: String = "https://$id.example/manifest.json",
    ) = ExploreAddon(
        addon = Addon(
            url,
            Manifest(
                id = id, name = name, version = "1.0.0", description = description, logo = null,
                types = listOf("movie", "series"), idPrefixes = null, catalogs = emptyList(),
                resources = emptyList(), configurable = configurationRequired,
            ),
        ),
        official = official,
        installed = false,
        configurationRequired = configurationRequired,
        configurable = configurationRequired,
        kinds = kinds,
    )

    private val cinemeta = addon("com.linvo.cinemeta", "Cinemeta", "The official addon for movie and series catalogs",
        official = true, kinds = setOf(ExploreAddon.KIND_CATALOGS, ExploreAddon.KIND_METADATA))
    private val subs = addon("org.stremio.opensubtitlesv3", "OpenSubtitles v3", "OpenSubtitles v3 Addon for Stremio",
        official = true, kinds = setOf(ExploreAddon.KIND_SUBTITLES))
    private val torrentio = addon("com.stremio.torrentio.addon", "Torrentio", "Provides torrent streams from scraped torrent providers",
        configurationRequired = false)
    private val debrid = addon("debrid.search", "Débrid Search", "Streams from your debrid&nbsp;service", configurationRequired = true)
    private val arabic = addon("ar.cinema", "سينما", "أفلام عربية", kinds = setOf(ExploreAddon.KIND_CATALOGS))
    private val all = listOf(cinemeta, torrentio, subs, debrid, arabic)

    @Test fun theButtonSaysInstalledConfigureOrInstall() {
        assertEquals(Action.INSTALLED, ExploreList.action(torrentio, setOf("com.stremio.torrentio.addon")))
        // Installed wins over configure: it is already set up in this profile.
        assertEquals(Action.INSTALLED, ExploreList.action(debrid, setOf("debrid.search")))
        assertEquals(Action.CONFIGURE, ExploreList.action(debrid, emptySet()))
        assertEquals(Action.INSTALL, ExploreList.action(torrentio, setOf("other")))
    }

    @Test fun officialAndCommunityKeepStremiosOrder() {
        val split = ExploreList.split(all, Filter.ALL, "")
        assertEquals(listOf(cinemeta, subs), split.official)
        assertEquals(listOf(torrentio, debrid, arabic), split.community)
    }

    @Test fun filtersGoByWhatAnAddonDoes() {
        assertEquals(listOf(torrentio, debrid), ExploreList.split(all, Filter.SOURCES, "").community)
        assertTrue(ExploreList.split(all, Filter.SOURCES, "").official.isEmpty())
        assertEquals(listOf(cinemeta), ExploreList.split(all, Filter.CATALOGS, "").official)
        assertEquals(listOf(arabic), ExploreList.split(all, Filter.CATALOGS, "").community)
        assertEquals(listOf(subs), ExploreList.split(all, Filter.SUBTITLES, "").official)
        // Metadata alone isn't a tab: Cinemeta still shows under Catalogs and All.
        assertEquals(5, ExploreList.split(all, Filter.ALL, "").let { it.official.size + it.community.size })
    }

    @Test fun searchIgnoresCaseAccentsAndArabicFormsInNameAndDescription() {
        assertEquals(listOf(torrentio), ExploreList.split(all, Filter.ALL, "TORRENTIO").community)
        // "torrent" is also in Torrentio's description; every word has to be there.
        assertEquals(listOf(torrentio), ExploreList.split(all, Filter.ALL, "torrent scraped").community)
        assertEquals(listOf(debrid), ExploreList.split(all, Filter.ALL, "debrid").community)
        assertEquals(listOf(debrid), ExploreList.split(all, Filter.ALL, "Débrid").community)
        // An entity in the description is decoded before matching.
        assertEquals(listOf(debrid), ExploreList.split(all, Filter.ALL, "debrid service").community)
        // Hamza forms: أفلام matches افلام.
        assertEquals(listOf(arabic), ExploreList.split(all, Filter.ALL, "افلام").community)
        assertEquals(listOf(subs), ExploreList.split(all, Filter.ALL, "opensubtitles").official)
        assertTrue(ExploreList.split(all, Filter.ALL, "nothing like this").isEmpty)
        // The filter still applies while searching.
        assertTrue(ExploreList.split(all, Filter.SUBTITLES, "torrentio").isEmpty)
        // Blank: everything.
        assertEquals(2, ExploreList.split(all, Filter.ALL, "   ").official.size)
    }

    @Test fun descriptionsBecomePlainText() {
        assertNull(ExploreList.plainText(null, keepLines = false))
        assertNull(ExploreList.plainText("  ", keepLines = false))
        assertNull(ExploreList.plainText("<br/><b></b>", keepLines = false))
        assertEquals("Fast & Furious streams", ExploreList.plainText("<b>Fast &amp; Furious</b>\n   streams", keepLines = false))
        assertEquals("Line one\nLine two", ExploreList.plainText("Line one<br>Line   two", keepLines = true))
        assertEquals("Line one Line two", ExploreList.plainText("Line one<br>Line two", keepLines = false))
        assertEquals("A\n\nB", ExploreList.plainText("<p>A</p>\n\n\n\n<p>B</p>", keepLines = true))
        // An escaped tag is text, not markup: decoded after the real tags are gone.
        assertEquals("Use <debrid> key", ExploreList.plainText("Use &lt;debrid&gt; key", keepLines = false))
        // A lone "<" isn't a tag.
        assertEquals("1 < 2 and 3 > 2", ExploreList.plainText("1 < 2 and 3 > 2", keepLines = false))
    }

    @Test fun configurePageIsBesideTheManifest() {
        assertEquals("https://torrentio.strem.fun/configure", ExploreList.configureUrl("https://torrentio.strem.fun/manifest.json"))
        assertEquals("https://a.example/x/configure", ExploreList.configureUrl("https://a.example/x/manifest.json?lang=en"))
    }

    @Test fun pinPurposesCarryTheAddress() {
        val url = "https://torrentio.strem.fun/manifest.json"
        assertEquals(url, ExploreList.urlFrom(ExploreList.PIN_INSTALL + url, ExploreList.PIN_INSTALL))
        assertNull(ExploreList.urlFrom(ExploreList.PIN_INSTALL + url, ExploreList.PIN_CONFIGURE))
        assertEquals(url, ExploreList.urlFrom(ExploreList.PIN_CONFIGURE + url, ExploreList.PIN_CONFIGURE))
        assertNull(ExploreList.urlFrom(ExploreList.PIN_INSTALL, ExploreList.PIN_INSTALL))
        assertNull(ExploreList.urlFrom("addons:add", ExploreList.PIN_INSTALL))
    }
}
