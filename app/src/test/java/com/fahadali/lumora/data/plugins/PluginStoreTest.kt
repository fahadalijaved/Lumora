package com.fahadali.lumora.data.plugins

import com.fahadali.lumora.data.plugins.Plugins.toItem
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress

/** Repositories: the manifest shapes, what is refused, what is kept, and how a scraper's stream reads. */
class PluginStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private val repoUrl = "https://raw.githubusercontent.com/someone/providers/HEAD/manifest.json"

    private val manifest = """
        {
          "name": "Someone's providers", "version": "1.2.0",
          "scrapers": [
            { "id": "alpha", "name": "Alpha", "filename": "providers/alpha.js", "supportedTypes": ["movie", "tv"] },
            { "id": "beta", "name": "Beta", "filename": "providers/beta.js", "supportedTypes": ["movie"], "enabled": false },
            { "id": "ios-only", "name": "iOS", "filename": "providers/i.js", "supportedPlatforms": ["ios"] },
            { "id": "no-android", "name": "No", "filename": "providers/n.js", "disabledPlatforms": ["android"] },
            { "id": "../escape", "name": "Bad id", "filename": "providers/x.js" },
            { "id": "climb", "name": "Bad file", "filename": "../../x.js" }
          ]
        }
    """.trimIndent()

    /** An OkHttp that answers from a map, never the network. */
    private fun web(files: Map<String, String>) = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        val body = files[url]
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(if (body == null) 404 else 200)
            .message(if (body == null) "Not Found" else "OK")
            .body((body ?: "").toResponseBody("text/plain".toMediaType()))
            .build()
    }.build()

    private val files = mapOf(
        repoUrl to manifest,
        "https://raw.githubusercontent.com/someone/providers/HEAD/providers/alpha.js" to "module.exports.getStreams = async () => [];",
        "https://raw.githubusercontent.com/someone/providers/HEAD/providers/beta.js" to "// beta",
    )

    @Test fun aManifestKeepsOnlyWhatCanRunHere() {
        val repo = PluginManifests.parse(repoUrl, manifest)
        assertEquals("Someone's providers", repo.name)
        assertEquals(listOf("alpha", "beta"), repo.scrapers.map { it.id })
        assertFalse(repo.scrapers[1].defaultOn)
        assertTrue(repo.scrapers[0].supports("series"))
        assertFalse(repo.scrapers[1].supports("series"))
    }

    @Test fun aBareListIsAManifestToo() {
        val repo = PluginManifests.parse(repoUrl, """[{ "id": "a", "name": "A", "filename": "a.js" }]""")
        assertEquals(listOf("a"), repo.scrapers.map { it.id })
        assertEquals(listOf("movie", "tv"), repo.scrapers[0].types)
    }

    @Test fun addressesPeoplePasteAreUnderstood() {
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/HEAD/manifest.json",
            PluginManifests.normalizeUrl("https://github.com/owner/repo"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/main/sub/manifest.json",
            PluginManifests.normalizeUrl("github.com/owner/repo/tree/main/sub"),
        )
        assertEquals("https://example.com/repo/manifest.json", PluginManifests.normalizeUrl("https://example.com/repo/"))
        assertEquals("https://example.com/m.json", PluginManifests.normalizeUrl("https://example.com/m.json"))
        assertNull(PluginManifests.normalizeUrl("file:///sdcard/manifest.json"))
        assertNull(PluginManifests.normalizeUrl("   "))
    }

    @Test fun aRepositoryIsNamedTheWayAPersonWouldSayIt() {
        assertEquals("mkv9903/NuvioProviders",
            PluginManifests.label("https://raw.githubusercontent.com/mkv9903/NuvioProviders/HEAD/manifest.json"))
        assertEquals("owner/repo", PluginManifests.label("https://github.com/owner/repo/blob/main/manifest.json"))
        assertEquals("example.com", PluginManifests.label("https://www.example.com/repo/manifest.json"))
    }

    @Test fun aScraperFileNeverClimbsOutOfItsRepository() {
        assertNull(PluginManifests.fileUrl(repoUrl, "../secret.js"))
        assertNull(PluginManifests.fileUrl(repoUrl, "https://elsewhere.example/x.js"))
        assertEquals(
            "https://raw.githubusercontent.com/someone/providers/HEAD/providers/a.js",
            PluginManifests.fileUrl(repoUrl, "./providers/a.js"),
        )
    }

    @Test fun addingSwitchingAndRemovingSurviveARestart() = runBlocking {
        val dir = tmp.newFolder("plugins")
        val store = PluginStore(dir, web(files), now = { 1_000L })
        val added = store.add("https://github.com/someone/providers").getOrThrow()
        assertEquals(2, added.scrapers.size)
        assertNull(added.error)
        val alpha = added.scrapers[0]
        assertEquals("module.exports.getStreams = async () => [];", store.code(alpha))
        // Beta is off by default: only alpha answers.
        assertEquals(listOf("alpha"), store.state.value.active("movie").map { it.id })
        store.setOn(alpha, false)
        store.setOn(added.scrapers[1], true)

        val again = PluginStore(dir, web(emptyMap()))
        again.ensureLoaded()
        assertEquals(listOf("beta"), again.state.value.active("movie").map { it.id })
        assertTrue(again.state.value.active("series").isEmpty())

        again.remove(added.url)
        assertTrue(again.state.value.repos.isEmpty())
        assertNull(again.code(alpha))
    }

    @Test fun aRepositoryThatCannotBeReadIsNotAdded() = runBlocking {
        val store = PluginStore(tmp.newFolder("p2"), web(emptyMap()))
        val result = store.add("https://example.com/nothing/manifest.json")
        assertTrue(result.isFailure)
        assertTrue(store.state.value.repos.isEmpty())
    }

    @Test fun theMasterSwitchSilencesEveryScraper() = runBlocking {
        val store = PluginStore(tmp.newFolder("p3"), web(files))
        store.add(repoUrl).getOrThrow()
        store.setEnabled(false)
        assertTrue(store.state.value.active("movie").isEmpty())
    }

    @Test fun stremioIdsBecomeTargets() {
        assertEquals(Plugins.Target(null, "tt0903747", 1, 2), Plugins.targetOf("tt0903747:1:2"))
        assertEquals(Plugins.Target("1396", null, 1, 2), Plugins.targetOf("tmdb:1396:1:2"))
        assertEquals(Plugins.Target(null, "tt1375666", null, null), Plugins.targetOf("tt1375666"))
        assertNull(Plugins.targetOf("kitsu:1:2"))
    }

    @Test fun aScraperStreamReadsLikeAnAddonsOne() {
        val direct = PluginStream("https://cdn.example/a.m3u8", "Server 1", "Inception 2010", "1080p", "2.1 GB", "en", mapOf("Referer" to "r"), null, null)
            .toItem("Alpha")!!
        assertEquals("Alpha\n1080p", direct.name)
        assertEquals("Inception 2010\n2.1 GB · en", direct.title)
        assertEquals("https://cdn.example/a.m3u8", direct.url)
        assertTrue(direct.direct)
        val magnet = PluginStream("magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567", null, "T", null, null, null, emptyMap(), null, 3)
            .toItem("Alpha")!!
        assertNull(magnet.url)
        assertEquals("0123456789abcdef0123456789abcdef01234567", magnet.infoHash?.lowercase())
        assertTrue(magnet.torrent)
    }

    @Test fun pluginsCannotReachThisPhonesNetwork() {
        for (ip in listOf("127.0.0.1", "10.0.0.5", "192.168.1.1", "172.16.0.1", "169.254.1.1", "100.64.0.1", "::1", "fc00::1", "fe80::1")) {
            assertTrue(ip, PluginHost.isPrivate(InetAddress.getByName(ip)))
        }
        for (ip in listOf("8.8.8.8", "1.1.1.1", "2606:4700:4700::1111")) {
            assertFalse(ip, PluginHost.isPrivate(InetAddress.getByName(ip)))
        }
    }
}
