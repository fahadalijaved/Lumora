package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.FakePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The real [StremioRepository] against a fake HTTP layer (an OkHttp interceptor) and in-memory prefs.
 *
 * Pins two things that broke silently:
 *  - `streams()` must answer ONCE PER ADDON, a failure as an empty list. The sources sheet and
 *    src/tv's TvSources count answers to know when the search is over; dropping the failed ones left
 *    "Searching... 2 of 3" on screen for good.
 *  - `autoPick` with a remembered TORRENT must return that exact torrent. Torrents have no url, and
 *    `url == hint.url` (null == null) used to hand back whichever torrent ranked first.
 *
 * And the metas kept on disk: a saved copy may answer the details page at once, but the players'
 * episode queues still get the addons' answer (last night's episode isn't in an older copy).
 *
 * Round 1 (R1-01): catalog extras and their defaults, Discover sources, paged catalogs, the HTTP
 * cache (against a real local server: OkHttp's cache sits below the fake interceptors), search
 * that retries and owns up to failures, the account library (rewind, removals, pending pushes)
 * and the bounded meta memory.
 *
 * Round 2 (R2-02): a person's titles by role (whole names only, never a cached failure), the
 * pick's outcome (failed vs empty addons), Cinemeta's Popular as the Top 10 group, "similar"
 * catalogs kept out of rows / Discover / search, Explore addons' cleaning, and a profile copied
 * from another without its account.
 */
class StremioRepositoryTest {

    private companion object {
        const val TYPES_MS = """["movie","series"]"""
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() = scope.cancel()

    private val manifest = """{"id":"%s","name":"%s","version":"1.0.0","types":["movie"],"idPrefixes":["tt"],"resources":["stream"]}"""

    private fun json(body: String, code: Int = 200) = { req: okhttp3.Request ->
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }

    /** host -> (path -> response). */
    private fun client(routes: Map<String, (okhttp3.Request) -> Response>): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            val key = req.url.host + req.url.encodedPath
            val route = routes.entries.firstOrNull { key.startsWith(it.key) }?.value
                ?: return@Interceptor json("{}", 404)(req)
            route(req)
        }).build()

    private fun repo(http: OkHttpClient, prefs: FakePrefs = FakePrefs()) = StremioRepository(http, prefs, scope, profileId = 1)

    private val metaManifest = """{"id":"meta","name":"Meta","version":"1.0.0","types":["series"],"idPrefixes":["tt"],"resources":["meta"]}"""

    /** A show with [episodes] episodes in season 1. */
    private fun show(episodes: Int) = """{"meta":{"id":"tt1","type":"series","name":"Show","videos":[""" +
        (1..episodes).joinToString(",") { """{"id":"tt1:1:$it","title":"Episode $it","season":1,"episode":$it}""" } + "]}}"

    private fun metaRepo(dir: java.io.File, meta: (okhttp3.Request) -> Response) = StremioRepository(
        client(mapOf("meta.example/manifest.json" to json(metaManifest), "meta.example/meta/" to meta)),
        FakePrefs(), scope, profileId = 1, metaDir = dir,
    )

    private fun savedEpisodes(dir: java.io.File, episode: String) =
        dir.listFiles().orEmpty().any { it.name.endsWith(".json") && episode in it.readText() }

    @Test fun aSavedMetaAnswersAtOnceAndItsRefreshBringsTheNewEpisode() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("metas").toFile()
        try {
            // A first run: the addon's answer, kept on disk.
            val first = metaRepo(dir, json(show(2)))
            first.install("https://meta.example/manifest.json")
            assertEquals(2, first.meta("series", "tt1")?.videos?.size)
            first.flushMetaWrites()
            assertTrue("the copy on disk", savedEpisodes(dir, "tt1:1:2"))

            // The next run: an episode has aired since, and the addon is slow.
            val next = metaRepo(dir) { req -> Thread.sleep(300); json(show(3))(req) }
            next.install("https://meta.example/manifest.json")
            val shown = next.meta("series", "tt1", saved = true)
            assertEquals("the saved copy, without waiting for the addon", 2, shown?.videos?.size)
            assertEquals("its refresh brings the new episode", 3, next.refreshedMeta("series", "tt1", shown!!)?.videos?.size)
            assertEquals(3, next.meta("series", "tt1")?.videos?.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun withoutSavedTheAddonsAnswerWinsAndTheCopyIsOnlyTheOfflineFallback() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("metas").toFile()
        try {
            val first = metaRepo(dir, json(show(2)))
            first.install("https://meta.example/manifest.json")
            first.meta("series", "tt1")
            first.flushMetaWrites()
            assertTrue("the copy on disk", savedEpisodes(dir, "tt1:1:2"))

            // A player building its episode queue: the addon's answer (3), not the older copy (2).
            val player = metaRepo(dir, json(show(3)))
            player.install("https://meta.example/manifest.json")
            assertEquals(3, player.meta("series", "tt1")?.videos?.size)
            player.flushMetaWrites()
            assertTrue("the player's copy on disk", savedEpisodes(dir, "tt1:1:3"))
            // A saved copy the details page showed doesn't stand in for that answer either.
            val details = metaRepo(dir) { req -> Thread.sleep(200); json(show(4))(req) }
            details.install("https://meta.example/manifest.json")
            assertEquals(3, details.meta("series", "tt1", saved = true)?.videos?.size)
            assertEquals(4, details.meta("series", "tt1")?.videos?.size)
            details.flushMetaWrites()
            assertTrue("the newest copy on disk", savedEpisodes(dir, "tt1:1:4"))

            // Offline: the saved copy rather than nothing.
            val offline = metaRepo(dir, json("oops", code = 500))
            offline.install("https://meta.example/manifest.json")
            assertEquals(4, offline.meta("series", "tt1")?.videos?.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun streamsAnswersOncePerAddonEvenWhenOneFails() = runBlocking {
        val http = client(mapOf(
            "good.example/manifest.json" to json(manifest.format("good", "Good")),
            "good.example/stream/" to json("""{"streams":[{"name":"Good","title":"Film.1080p.WEB-DL","url":"https://good.example/1.mkv"}]}"""),
            "bad.example/manifest.json" to json(manifest.format("bad", "Bad")),
            "bad.example/stream/" to json("oops", code = 500),
        ))
        val repo = repo(http)
        repo.install("https://good.example/manifest.json")
        repo.install("https://bad.example/manifest.json")
        assertEquals(2, repo.streamAddonCount("movie", "tt0111161"))

        val answers = repo.streams("movie", "tt0111161").toList()

        assertEquals("one answer per addon, or the sheet waits for ever", 2, answers.size)
        assertEquals(1, answers.first { it.first.manifest.name == "Good" }.second.size)
        assertTrue("a failed addon is an empty answer", answers.first { it.first.manifest.name == "Bad" }.second.isEmpty())
    }

    @Test fun streamResultsTellsAFailureFromNothingFound() = runBlocking {
        val http = client(mapOf(
            "bad.example/manifest.json" to json(manifest.format("bad", "Bad")),
            "bad.example/stream/" to json("oops", code = 500),
        ))
        val repo = repo(http)
        repo.install("https://bad.example/manifest.json")

        val results = repo.streamResults("movie", "tt0111161").toList()

        assertEquals(1, results.size)
        assertTrue(results.single() is StremioRepository.AddonResult.Failed)
    }

    @Test fun autoPickReturnsTheExactRememberedTorrentNotTheBestRankedOne() = runBlocking {
        // Two torrents, neither has a url. The 4K one ranks first; the user watched the 1080p one.
        val http = client(mapOf(
            "tor.example/manifest.json" to json(manifest.format("tor", "Torrentio")),
            "tor.example/stream/" to json(
                """{"streams":[
                    {"name":"Torrentio 4K","title":"Film.2160p.REMUX","infoHash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","fileIdx":0},
                    {"name":"Torrentio 1080p","title":"Film.1080p.WEB-DL","infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":0}
                ]}""",
            ),
        ))
        // Torrents on (the phone's default; off by default in the TV app, where this hint is skipped).
        val repo = repo(http, FakePrefs().apply { edit().putBoolean(SourcePrefs.KEY_TORRENTS, true).apply() })
        repo.install("https://tor.example/manifest.json")
        val watched = StreamItem(
            addonName = "Torrentio", name = "Torrentio 1080p", title = "Film.1080p.WEB-DL", url = null,
            infoHash = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", ytId = null, externalUrl = null,
            headers = emptyMap(), bingeGroup = null, filename = null, fileIdx = 0,
        )

        val picked = repo.autoPick("movie", "tt0111161", hint = watched)

        assertNotNull(picked)
        assertEquals("the torrent that was watched, not the 4K one", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", picked!!.infoHash?.lowercase())
    }

    @Test fun autoPickNeverTakesARememberedTorrentWhenTorrentsAreOff() = runBlocking {
        // The TV: torrents off (they download to the device). Last time's torrent isn't taken again,
        // and with only torrents answering there is nothing to pick on its own.
        val http = client(mapOf(
            "tor.example/manifest.json" to json(manifest.format("tor", "Torrentio")),
            "tor.example/stream/" to json(
                """{"streams":[
                    {"name":"Torrentio 1080p","title":"Film.1080p.WEB-DL","infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":0}
                ]}""",
            ),
        ))
        val repo = repo(http, FakePrefs().apply { edit().putBoolean(SourcePrefs.KEY_TORRENTS, false).apply() })
        repo.install("https://tor.example/manifest.json")
        val watched = StreamItem(
            addonName = "Torrentio", name = "Torrentio 1080p", title = "Film.1080p.WEB-DL", url = null,
            infoHash = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", ytId = null, externalUrl = null,
            headers = emptyMap(), bingeGroup = null, filename = null, fileIdx = 0,
        )

        assertNull("no torrent is started with torrents off", repo.autoPick("movie", "tt0111161", hint = watched))
    }

    @Test fun autoPickDoesNotWaitForASlowAddonOnceTheRememberedSourceArrived() = runBlocking {
        val http = client(mapOf(
            "fast.example/manifest.json" to json(manifest.format("fast", "Fast")),
            "fast.example/stream/" to json("""{"streams":[{"name":"Fast","title":"Film.1080p","url":"https://fast.example/1.mkv"}]}"""),
            "slow.example/manifest.json" to json(manifest.format("slow", "Slow")),
            // An addon that takes ages (it would hold the next episode back for 15 s).
            "slow.example/stream/" to { req -> Thread.sleep(15_000); json("""{"streams":[]}""")(req) },
        ))
        val repo = repo(http)
        repo.install("https://fast.example/manifest.json")
        repo.install("https://slow.example/manifest.json")
        val watched = StreamItem(
            addonName = "Fast", name = "Fast", title = "Film.1080p", url = "https://fast.example/1.mkv",
            infoHash = null, ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
        )

        val started = System.nanoTime()
        val picked = repo.autoPick("movie", "tt0111161", hint = watched)
        val tookMs = (System.nanoTime() - started) / 1_000_000

        assertEquals("https://fast.example/1.mkv", picked?.url)
        assertTrue("took $tookMs ms: it waited for the slow addon", tookMs < 5_000)
    }

    // ── Catalog extras, defaults and Discover (B2) ──

    private val cinemeta = """
        {"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.14","types":["movie","series"],"idPrefixes":["tt"],
         "resources":["catalog","meta"],
         "catalogs":[
           {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Comedy"]},{"name":"search"},{"name":"skip"}]},
           {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","isRequired":true,"options":["2025","2024"]},{"name":"skip"}]},
           {"type":"series","id":"last-videos","name":"Last videos","extra":[{"name":"lastVideosIds","isRequired":true,"optionsLimit":100}]},
           {"type":"series","id":"calendar-videos","name":"Calendar videos","extra":[{"name":"calendarVideosIds","isRequired":true}]},
           {"type":"movie","id":"by-genre","name":"By genre","extra":[{"name":"genre","isRequired":true,"options":["Drama","Horror"]}]},
           {"type":"movie","id":"find","name":"Search","extra":[{"name":"search","isRequired":true}]},
           {"type":"movie","id":"by-ids","name":"By ids","extra":[{"name":"ids","isRequired":true}]}
         ]}
    """.trimIndent()

    @Test fun browsableCatalogsWithDefaultsAddsTheOnesWhoseRequiredExtrasHaveOptions() = runBlocking {
        val repo = repo(client(mapOf("cinemeta.example/manifest.json" to json(cinemeta))))
        repo.install("https://cinemeta.example/manifest.json")

        val browsable = repo.browsableCatalogsWithDefaults()

        assertEquals("no search-only, no id lists", listOf("top", "year", "by-genre"), browsable.map { it.catalog.id })
        assertEquals(emptyMap<String, String>(), browsable[0].defaults)
        // "New" is asked for THIS year, not the first option of a manifest that can be a year old.
        assertEquals(mapOf("genre" to java.time.Year.now().value.toString()), browsable[1].defaults)
        assertEquals(mapOf("genre" to "Drama"), browsable[2].defaults)
        assertEquals("the old list is untouched", listOf("top"), repo.browsableCatalogs().map { it.second.id })
    }

    @Test fun discoverSourcesAreNamedLikeTheirHomeRows() = runBlocking {
        val other = """{"id":"other","name":"Other","version":"1.0.0","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"pop","name":"Popular","extra":[{"name":"skip"}]}]}"""
        val repo = repo(client(mapOf(
            "cinemeta.example/manifest.json" to json(cinemeta),
            "other.example/manifest.json" to json(other),
        )))
        repo.install("https://cinemeta.example/manifest.json")
        repo.install("https://other.example/manifest.json")

        val movies = repo.discoverSources("movie")

        assertEquals(listOf("Popular (Cinemeta)", "New", "By genre", "Popular (Other)"), movies.map { it.label })
        assertEquals(listOf("Action", "Comedy"), movies[0].extraDefs.first { it.name == "genre" }.options)
        assertEquals(java.time.Year.now().value.toString(), movies[1].defaults["genre"])
        assertEquals("pop", repo.catalogFor("movie", "Popular (Other)")?.catalog?.id)
        assertEquals("year", repo.catalogFor("movie", "New")?.catalog?.id)
        assertNull(repo.catalogFor("movie", "Popular"))
        assertTrue("last videos / calendar aren't browsable", repo.discoverSources("series").isEmpty())
    }

    @Test fun anAddonSavedBeforeExtraOptionsGetsThemFromItsRawManifest() {
        val prefs = FakePrefs()
        // What an older Lumora saved: Gson's copy of the parsed manifest (no extraDefs), and the raw one.
        val stored = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("url", "https://cinemeta.example/manifest.json")
                add("manifest", JsonParser.parseString(
                    """{"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.14","types":["movie","series"],
                        "catalogs":[{"type":"movie","id":"top","name":"Popular","extras":["genre","search","skip"],"required":[]},
                                    {"type":"movie","id":"year","name":"New","extras":["genre","skip"],"required":["genre"]}],
                        "resources":[{"name":"catalog"},{"name":"meta"}],"configurable":false}"""
                ))
                addProperty("raw", cinemeta)
            })
        }.toString()
        prefs.edit().putString("stremio_addons_1", stored).apply()

        val repo = repo(client(emptyMap()), prefs)

        val year = repo.addons.value.single().manifest.catalogs.first { it.id == "year" }
        assertEquals(listOf("2025", "2024"), year.extraDefs?.first { it.name == "genre" }?.options)
        assertTrue("New can be browsed now", repo.browsableCatalogsWithDefaults().any { it.catalog.id == "year" })
        // Saved again with the options, so the next start reads them straight back.
        assertTrue(prefs.getString("stremio_addons_1", null).orEmpty().contains("extraDefs"))
        assertEquals(year, repo(client(emptyMap()), prefs).addons.value.single().manifest.catalogs.first { it.id == "year" })
    }

    @Test fun catalogPageReadsHasMoreAndTheRawCount() = runBlocking {
        val repo = repo(client(mapOf(
            "cinemeta.example/manifest.json" to json(cinemeta),
            "cinemeta.example/catalog/movie/top/skip=" to json("""{"metas":[{"id":"tt3","type":"movie","name":"Three"}]}"""),
            "cinemeta.example/catalog/movie/top" to json(
                """{"metas":[
                    {"id":"tt1","type":"movie","name":"One"},
                    {"id":"no-name"},
                    {"id":"tmdb:2","type":"movie","name":"Two","imdb_id":"tt2"}
                ],"hasMore":true}"""
            ),
        )))
        repo.install("https://cinemeta.example/manifest.json")
        val addon = repo.addons.value.single()
        val top = addon.manifest.catalogs.first { it.id == "top" }

        val page = repo.client.catalogPage(addon, top)

        assertEquals(listOf("tt1", "tmdb:2"), page.items.map { it.id })
        assertEquals("the unusable item still counts for the next skip", 3, page.rawCount)
        assertEquals(true, page.hasMore)
        assertEquals("tt2", page.items[1].imdbId)
        val next = repo.client.catalogPage(addon, top, mapOf("skip" to "3"))
        assertNull("the addon didn't say", next.hasMore)
        assertEquals(listOf("tt3"), repo.client.catalog(addon, top, mapOf("skip" to "3")).map { it.id })
    }

    // ── The HTTP cache (B6): catalog pages only ──

    /**
     * A real HTTP server on this machine. OkHttp's cache sits after the application interceptors
     * the other tests fake the network with, so only real calls reach it. [answer]: path ->
     * (Cache-Control, body). [requests]: each request's path and headers (lower-case names).
     */
    private class TinyServer(private val answer: (path: String) -> Pair<String, String>) : AutoCloseable {
        private val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        val base = "http://127.0.0.1:${server.localPort}"
        val requests = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()

        init {
            Thread {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                    Thread { serve(socket) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        private fun serve(socket: java.net.Socket) = socket.use { s ->
            val input = s.getInputStream().bufferedReader()
            val out = s.getOutputStream()
            while (true) {
                val line = input.readLine() ?: return@use
                if (line.isBlank()) continue
                val path = line.split(' ')[1]
                val headers = HashMap<String, String>()
                while (true) {
                    val h = input.readLine() ?: return@use
                    if (h.isEmpty()) break
                    headers[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':').trim()
                }
                requests += path to headers
                val (cacheControl, body) = answer(path)
                val bytes = body.toByteArray()
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nCache-Control: $cacheControl\r\n" +
                        "Content-Length: ${bytes.size}\r\n\r\n").toByteArray()
                )
                out.write(bytes)
                out.flush()
            }
        }

        override fun close() = server.close()
    }

    @Test fun catalogPagesComeFromTheCacheAndARefreshAsksTheAddon() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("addon-http").toFile()
        val cache = okhttp3.Cache(dir, 1024L * 1024)
        val version = AtomicInteger(1)
        try {
            TinyServer { path ->
                val v = version.get()
                when {
                    path.startsWith("/catalog/") -> "public, max-age=3600" to """{"metas":[{"id":"tt$v","type":"movie","name":"Film $v"}]}"""
                    else -> "public, max-age=3600" to """{"meta":{"id":"tt1","type":"movie","name":"Film $v"}}"""
                }
            }.use { server ->
                val client = StremioClient(OkHttpClient(), cache)
                val manifest = StremioClient.parseManifest(JsonParser.parseString(
                    """{"id":"c","name":"C","version":"1","types":["movie"],"resources":["catalog","meta"],
                        "catalogs":[{"type":"movie","id":"top","name":"Popular"}]}"""
                ).asJsonObject)
                val addon = Addon("${server.base}/manifest.json", manifest)
                val top = manifest.catalogs.single()
                fun catalogAsks() = server.requests.count { it.first.startsWith("/catalog/") }

                assertEquals("tt1", client.catalog(addon, top).single().id)
                version.set(2)
                assertEquals("the kept page, no second trip", "tt1", client.catalog(addon, top).single().id)
                assertEquals(1, catalogAsks())

                assertEquals("a refresh asks the addon", "tt2", client.catalog(addon, top, fresh = true).single().id)
                assertEquals(2, catalogAsks())
                assertNull("without telling its CDN to skip its own copy", server.requests.last().second["cache-control"])
                assertEquals("the refreshed page is the one kept", "tt2", client.catalogPage(addon, top).items.single().id)
                assertEquals(2, catalogAsks())

                // Metas never come from the cache: the players need the addon's own answer.
                client.meta(addon, "movie", "tt1")
                client.meta(addon, "movie", "tt1")
                assertEquals(2, server.requests.count { it.first.startsWith("/meta/") })
            }
        } finally {
            cache.close()
            dir.deleteRecursively()
        }
    }

    // ── Search (B7) ──

    private fun searchManifest(id: String, name: String, catalogId: String, required: Boolean) =
        """{"id":"$id","name":"$name","version":"1.0.0","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"$catalogId","name":"Search","extra":[{"name":"search","isRequired":$required}]}]}"""

    @Test fun searchAsksAgainAfterA504MergesDuplicatesAndCountsFailures() = runBlocking {
        val cinemetaAsks = AtomicInteger()
        val brokenAsks = AtomicInteger()
        val http = client(mapOf(
            "a.example/manifest.json" to json(searchManifest("a", "Cinemeta", "top", false)),
            // Cold: a 504 first, the answer a moment later (Cinemeta, 2026-10-24).
            "a.example/catalog/movie/top/" to { req: okhttp3.Request ->
                if (cinemetaAsks.incrementAndGet() == 1) json("", 504)(req)
                else json("""{"metas":[{"id":"tt0001","type":"movie","name":"The Holdovers"},{"id":"tt0002","type":"movie","name":"Other"}]}""")(req)
            },
            "b.example/manifest.json" to json(searchManifest("b", "TMDB", "tmdb.search", true)),
            "b.example/catalog/movie/tmdb.search/" to json(
                """{"metas":[
                    {"id":"tmdb:111","type":"movie","name":"The Holdovers","imdb_id":"tt0001","poster":"https://img.example/p.jpg"},
                    {"id":"tmdb:222","type":"movie","name":"Only on TMDB","logo":"https://img.example/l222.png"}
                ]}"""
            ),
            "c.example/manifest.json" to json(searchManifest("c", "Broken", "search", true)),
            "c.example/catalog/movie/search/" to { req: okhttp3.Request -> brokenAsks.incrementAndGet(); json("{}", 404)(req) },
        ))
        val repo = repo(http)
        repo.install("https://a.example/manifest.json")
        repo.install("https://b.example/manifest.json")
        repo.install("https://c.example/manifest.json")

        val outcome = repo.searchOutcome("the holdovers")

        assertEquals(3, outcome.asked)
        assertEquals("only the addon that never answered", 1, outcome.failed)
        assertEquals("asked again after the 504", 2, cinemetaAsks.get())
        assertEquals("a 404 isn't asked again", 1, brokenAsks.get())
        assertEquals("one Holdovers, under its IMDb id, in addon order", listOf("tt0001", "tt0002", "tmdb:222"), outcome.items.map { it.id })
        assertEquals("the merged copy keeps what only the other had", "https://img.example/p.jpg", outcome.items[0].poster)
        assertEquals("a TMDB-keyed result's logo is known before its page opens", "https://img.example/l222.png", TitleLogos.get("stremio:movie:tmdb:222"))
    }

    @Test fun searchResultsSaysWhichAddonFailed() = runBlocking {
        val http = client(mapOf(
            "b.example/manifest.json" to json(searchManifest("b", "TMDB", "tmdb.search", true)),
            "b.example/catalog/movie/tmdb.search/" to json("""{"metas":[{"id":"tt9","type":"movie","name":"Found"}]}"""),
            "c.example/manifest.json" to json(searchManifest("c", "Broken", "search", true)),
            "c.example/catalog/movie/search/" to json("{}", 404),
        ))
        val repo = repo(http)
        repo.install("https://b.example/manifest.json")
        repo.install("https://c.example/manifest.json")

        val answers = repo.searchResults("found").toList()

        assertEquals(2, answers.size)
        assertEquals(listOf("tt9"), (answers.single { it is SearchAnswer.Ok } as SearchAnswer.Ok).items.map { it.id })
        assertEquals(SearchAnswer.Failed("Broken"), answers.single { it is SearchAnswer.Failed })
        assertEquals("search() keeps its old shape", listOf("tt9"), repo.search("found").map { it.id })
    }

    // ── The Stremio account's library (B12, B13) ──

    private fun bodyOf(req: okhttp3.Request): String = okio.Buffer().also { req.body?.writeTo(it) }.readUtf8()

    private fun signedIn() = FakePrefs().apply { edit().putString("stremio_auth_key_1", "auth").apply() }

    /** A fake api.strem.io library: [library] by _id; every item written lands in [puts]. [down]: it fails. */
    private inner class Account(vararg items: String) {
        val library = ConcurrentHashMap<String, JsonObject>()
        val puts = CopyOnWriteArrayList<JsonObject>()
        @Volatile var down = false

        init {
            for (item in items) JsonParser.parseString(item).asJsonObject.let { library[it.get("_id").asString] = it }
        }

        val routes: Map<String, (okhttp3.Request) -> Response> = mapOf(
            "api.strem.io/api/datastoreGet" to { req: okhttp3.Request ->
                if (down) json("<html>down</html>", 503)(req)
                else {
                    val ids = JsonParser.parseString(bodyOf(req)).asJsonObject.getAsJsonArray("ids").map { it.asString }
                    val found = if (ids.isEmpty()) library.values.toList() else ids.mapNotNull { library[it] }
                    json(JsonObject().apply { add("result", JsonArray().also { a -> found.forEach { a.add(it.deepCopy()) } }) }.toString())(req)
                }
            },
            "api.strem.io/api/datastorePut" to { req: okhttp3.Request ->
                if (down) json("<html>down</html>", 503)(req)
                else {
                    JsonParser.parseString(bodyOf(req)).asJsonObject.getAsJsonArray("changes").forEach { c ->
                        val o = c.asJsonObject
                        puts += o
                        library[o.get("_id").asString] = o
                    }
                    json("""{"result":{"success":true}}""")(req)
                }
            },
        )
    }

    @Test fun rewindDoesNothingWhenTheAccountHasNoSuchItem() = runBlocking {
        val account = Account()
        val repo = repo(client(account.routes), signedIn())

        repo.rewind("movie", "tt0111161")
        repo.flushLibraryWrites()

        assertTrue("nothing written", account.puts.isEmpty())
        assertTrue("nothing made", account.library.isEmpty())
    }

    @Test fun rewindOnlyTakesTheResumePointBackToTheStart() = runBlocking {
        val account = Account(
            """{"_id":"tt0903747","type":"series","name":"Breaking Bad","removed":false,"temp":false,"_mtime":"2026-10-01T00:00:00.000Z",
                "state":{"timeOffset":1200000,"duration":2820000,"lastWatched":"2026-10-01T00:00:00.000Z","video_id":"tt0903747:1:2"}}"""
        )
        val repo = repo(client(account.routes), signedIn())

        repo.rewind("series", "tt0903747")
        repo.flushLibraryWrites()

        val put = account.puts.single()
        val state = put.getAsJsonObject("state")
        assertEquals(0L, state.get("timeOffset").asLong)
        assertEquals("lastWatched untouched", "2026-10-01T00:00:00.000Z", state.get("lastWatched").asString)
        assertEquals("tt0903747:1:2", state.get("video_id").asString)
        assertFalse("still in the Library", put.get("removed").asBoolean)
        assertFalse(put.get("temp").asBoolean)
        assertNotEquals("2026-10-01T00:00:00.000Z", put.get("_mtime").asString)
    }

    @Test fun pushProgressNeverPutsAWatchedTitleInTheLibrary() = runBlocking {
        val account = Account(
            // Taken out of the Library on another device.
            """{"_id":"tt2","type":"movie","name":"Removed","removed":true,"temp":false,"state":{}}""",
            // In the Library.
            """{"_id":"tt3","type":"movie","name":"Kept","removed":false,"temp":false,"state":{}}""",
        )
        val repo = repo(client(account.routes), signedIn())

        repo.pushProgress("movie", "tt1", "Never added", null, null, 600_000, 6_000_000)
        repo.pushProgress("movie", "tt2", "Removed", null, null, 600_000, 6_000_000)
        repo.pushProgress("movie", "tt3", "Kept", null, null, 600_000, 6_000_000)
        repo.flushLibraryWrites()

        for (id in listOf("tt1", "tt2")) {
            val item = account.library.getValue(id)
            assertTrue("$id: Continue watching only (removed stays true)", item.get("removed").asBoolean)
            assertTrue(item.get("temp").asBoolean)
            assertEquals(600_000L, item.getAsJsonObject("state").get("timeOffset").asLong)
        }
        assertFalse("a Library title stays in the Library", account.library.getValue("tt3").get("removed").asBoolean)
        assertFalse(account.library.getValue("tt3").get("temp").asBoolean)
    }

    @Test fun pullLibraryKeepsRemovalsAndTheirTimes() = runBlocking {
        val account = Account(
            """{"_id":"tt1","type":"movie","name":"Gone","removed":true,"temp":false,
                "_ctime":"2026-01-01T00:00:00.000Z","_mtime":"2026-10-20T10:00:00.000Z","state":{"timeOffset":0}}""",
            """{"_id":"tt2","type":"movie","name":"Mine","removed":false,"temp":false,"_mtime":"2026-10-21T10:00:00.000Z","state":{}}""",
        )
        val repo = repo(client(account.routes), signedIn())

        val entries = repo.pullLibrary().associateBy { it.id }

        val gone = entries.getValue("tt1")
        assertTrue(gone.removed)
        assertFalse(gone.inLibrary)
        assertEquals(0L, gone.offsetMs)
        assertEquals(java.time.Instant.parse("2026-10-20T10:00:00.000Z").toEpochMilli(), gone.mtimeMs)
        assertEquals(java.time.Instant.parse("2026-01-01T00:00:00.000Z").toEpochMilli(), gone.ctimeMs)
        val mine = entries.getValue("tt2")
        assertTrue(mine.inLibrary)
        assertFalse(mine.removed)
        assertNull("no _ctime", mine.ctimeMs)
    }

    @Test fun aLibraryChangeThatFailedWaitsAndIsSentAgain() = runBlocking {
        val account = Account().apply { down = true }
        val repo = repo(client(account.routes), signedIn())

        repo.pushLibrary("movie", "tt7", "Added offline", "https://img.example/p7.jpg", inLibrary = true)
        repo.flushLibraryWrites()
        assertEquals(mapOf("stremio:movie:tt7" to true), repo.pendingLibrary())

        repo.replayPendingLibrary()
        assertEquals("still down: it keeps waiting", mapOf("stremio:movie:tt7" to true), repo.pendingLibrary())

        account.down = false
        repo.replayPendingLibrary()
        assertTrue(repo.pendingLibrary().isEmpty())
        val item = account.library.getValue("tt7")
        assertFalse(item.get("removed").asBoolean)
        assertEquals("Added offline", item.get("name").asString)
    }

    // ── Metas in memory (T3) ──

    private fun bigShow(id: String, episodes: Int) = """{"meta":{"id":"$id","type":"series","name":"Show $id","videos":[""" +
        (1..episodes).joinToString(",") { """{"id":"$id:1:$it","title":"Episode $it","season":1,"episode":$it}""" } + "]}}"

    @Test fun metasInMemoryAreBoundedByTheirEpisodes() = runBlocking {
        val asks = ConcurrentHashMap<String, AtomicInteger>()
        val repo = repo(client(mapOf(
            "meta.example/manifest.json" to json(metaManifest),
            "meta.example/meta/" to { req: okhttp3.Request ->
                val id = req.url.encodedPath.substringAfterLast('/').removeSuffix(".json")
                asks.getOrPut(id) { AtomicInteger() }.incrementAndGet()
                json(bigShow(id, 10_000))(req)
            },
        )))
        repo.install("https://meta.example/manifest.json")

        for (id in listOf("tt1", "tt2", "tt3")) assertEquals(10_000, repo.meta("series", id)?.videos?.size)
        // Three shows weigh 30 003, over the 25 000 kept: the one used longest ago went.
        repo.meta("series", "tt3")
        repo.meta("series", "tt2")
        assertEquals("still in memory", 1, asks.getValue("tt3").get())
        assertEquals("still in memory", 1, asks.getValue("tt2").get())
        repo.meta("series", "tt1")
        assertEquals("dropped, so asked again", 2, asks.getValue("tt1").get())
    }

    // ── R2-02: people (B3) ──

    /** Cinemeta's shape: a movie and a series "top" catalog that also take a search. */
    private val peopleManifest = """{"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3","types":["movie","series"],
        "idPrefixes":["tt"],"resources":["catalog","meta"],
        "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"search"},{"name":"skip"}]},
                    {"type":"series","id":"top","name":"Popular","extra":[{"name":"search"},{"name":"skip"}]}]}"""

    @Test fun titlesWithGroupsByRoleNewestFirstAndOnlyTheWholeName() = runBlocking {
        val http = client(mapOf(
            "people.example/manifest.json" to json(peopleManifest),
            "people.example/catalog/movie/top/" to json(
                """{"metas":[
                    {"id":"tt0000008","type":"movie","name":"Martyrs","releaseInfo":"2008","director":["Pascal Laugier"]},
                    {"id":"tt0000001","type":"movie","name":"Gladiator II","releaseInfo":"2024","cast":["Paul Mescal","Denzel Washington","Pedro Pascal"]},
                    {"id":"tt0000002","type":"movie","name":"Pain and Glory","releaseInfo":"2019","director":["Pedro Almodóvar"],"cast":["Antonio Banderas"]},
                    {"id":"tt0000004","type":"movie","name":"Own Film","releaseInfo":"2021","director":["Pedro Pascal"],"writer":["Pedro Pascal","Someone Else"]},
                    {"id":"tt0000005","type":"movie","name":"Wonder Woman 1984","releaseInfo":"2020","links":[{"name":"Pedro Pascal","category":"Cast"}]},
                    {"id":"error","type":"movie","name":"Error","cast":["Pedro Pascal"]},
                    {"id":"tt0000009","type":"movie","name":"The Title Tapped On","releaseInfo":"2023","cast":["Pedro Pascal"]}
                ]}"""
            ),
            "people.example/catalog/series/top/" to json(
                """{"metas":[
                    {"id":"tt0000011","type":"series","name":"Narcos","releaseInfo":"2015–2017","cast":["Wagner Moura","Boyd Holbrook","Pedro Pascal"]},
                    {"id":"tt0000010","type":"series","name":"The Mandalorian","releaseInfo":"2019–","cast":["Pedro Pascal"]}
                ]}"""
            ),
            "tmdb.example/manifest.json" to json(
                """{"id":"tmdb","name":"TMDB","version":"1","types":["series"],"resources":["catalog"],
                    "catalogs":[{"type":"series","id":"tmdb.search","name":"Search","extra":[{"name":"search","isRequired":true}]}]}"""
            ),
            "tmdb.example/catalog/series/tmdb.search/" to json(
                """{"metas":[{"id":"tmdb:82856","type":"series","name":"The Mandalorian","imdb_id":"tt0000010",
                    "poster":"https://img.example/mando.jpg","cast":["Pedro Pascal"]}]}"""
            ),
        ))
        val repo = repo(http)
        repo.install("https://people.example/manifest.json")
        repo.install("https://tmdb.example/manifest.json")

        val found = repo.titlesWith("Pedro Pascal", excludeKey = "stremio:movie:tt0000009")!!

        assertEquals(3, found.asked)
        assertEquals(0, found.failed)
        assertEquals(
            "newest first; the tapped title, the placeholder, Almodóvar and Laugier left out",
            listOf("Gladiator II", "Wonder Woman 1984", "The Mandalorian", "Narcos"),
            found.starring.map { it.name },
        )
        assertEquals("one title in two lists", listOf("Own Film"), found.directed.map { it.name })
        assertEquals(listOf("Own Film"), found.written.map { it.name })
        val mando = found.starring.single { it.name == "The Mandalorian" }
        assertEquals("two addons' copies merged under the IMDb id", "tt0000010", mando.id)
        assertEquals("https://img.example/mando.jpg", mando.poster)
        assertFalse(found.isEmpty)
        // The name written another way is the same person (kept from the first ask), and with no
        // title to leave out, the tapped one is in it.
        assertEquals(
            listOf("tt0000001", "tt0000009", "tt0000005", "tt0000010", "tt0000011"),
            repo.titlesWith("pedro  PASCAL")!!.starring.map { it.id },
        )
    }

    /** Cinemeta since December 2026: the search finds an actor's films and doesn't say who is in them. */
    @Test fun someonePickedIsLookedUpInTitlesThatNameNobody() = runBlocking {
        val repo = repo(client(mapOf(
            "bare.example/manifest.json" to json("""{"id":"b","name":"B","version":"1","types":["movie"],"resources":["catalog","meta"],"idPrefixes":["tt"],
                "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"search"}]}]}"""),
            "bare.example/catalog/movie/top/" to json("""{"metas":[
                {"id":"tt21","type":"movie","name":"A Film About Keanu Reeves","releaseInfo":"2024"},
                {"id":"tt22","type":"movie","name":"John Wick","releaseInfo":"2014"},
                {"id":"tt23","type":"movie","name":"Side by Side","releaseInfo":"2012","director":["Christopher Kenneally"]}
            ]}"""),
            "bare.example/meta/movie/tt21" to json("""{"meta":{"id":"tt21","type":"movie","name":"A Film About Keanu Reeves","cast":["A Narrator"]}}"""),
            "bare.example/meta/movie/tt22" to json("""{"meta":{"id":"tt22","type":"movie","name":"John Wick","cast":["Keanu Reeves"],"director":["Chad Stahelski"]}}"""),
        )))
        repo.install("https://bare.example/manifest.json")
        assertTrue("a page's own row doesn't look", repo.titlesWith("Keanu Reeves")!!.isEmpty)
        assertEquals(listOf("John Wick"), repo.titlesWith("Keanu Reeves", look = true)!!.starring.map { it.name })
        assertEquals("kept", listOf("John Wick"), repo.titlesWith("keanu reeves", look = true)!!.starring.map { it.name })
        assertEquals(listOf("John Wick"), repo.titlesWith("Chad Stahelski", look = true)!!.directed.map { it.name })
    }

    @Test fun titlesWithIsNullWhenNothingAnsweredAndEmptyWhenAllAnsweredWithNothing() = runBlocking {
        val down = repo(client(mapOf(
            "people.example/manifest.json" to json(peopleManifest),
            // A 404 isn't asked again: quick.
            "people.example/catalog/" to json("{}", 404),
        )))
        down.install("https://people.example/manifest.json")
        assertNull("no catalog answered: couldn't reach, not 'nobody'", down.titlesWith("Pedro Pascal"))

        val answered = repo(client(mapOf(
            "people.example/manifest.json" to json(peopleManifest),
            "people.example/catalog/" to json("""{"metas":[{"id":"tt1","type":"movie","name":"Pascal's Film","director":["Pascal Plante"]}]}"""),
        )))
        answered.install("https://people.example/manifest.json")
        val none = answered.titlesWith("Pedro Pascal")
        assertNotNull(none)
        assertTrue(none!!.isEmpty)
        assertEquals(2, none.asked)
        assertEquals(0, none.failed)

        assertNull("no search catalog at all", repo(client(emptyMap())).titlesWith("Pedro Pascal"))
        assertNull("no name", answered.titlesWith("  "))
    }

    @Test fun titlesWithNeverKeepsAFailureOrANothing() = runBlocking {
        val asks = AtomicInteger()
        val up = AtomicBoolean(false)
        val oneCatalog = """{"id":"c","name":"C","version":"1","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"search"}]}]}"""
        val repo = repo(client(mapOf(
            "c.example/manifest.json" to json(oneCatalog),
            "c.example/catalog/movie/top/" to { req: okhttp3.Request ->
                asks.incrementAndGet()
                if (!up.get()) json("{}", 404)(req)
                else json("""{"metas":[{"id":"tt7","type":"movie","name":"Arrival","releaseInfo":"2016","director":["Denis Villeneuve"]}]}""")(req)
            },
        )))
        repo.install("https://c.example/manifest.json")

        assertNull(repo.titlesWith("Denis Villeneuve"))
        assertEquals(1, asks.get())
        up.set(true)
        assertEquals("the failure wasn't kept", listOf("tt7"), repo.titlesWith("Denis Villeneuve")?.directed?.map { it.id })
        assertEquals(2, asks.get())
        assertEquals("a real answer is kept", listOf("tt7"), repo.titlesWith("Denis Villeneuve")?.directed?.map { it.id })
        assertEquals(2, asks.get())
        assertTrue("the kept answer still leaves the tapped title out", repo.titlesWith("Denis Villeneuve", "stremio:movie:tt7")!!.isEmpty)
        assertEquals(2, asks.get())
        // "Nobody" is asked again each time (a new film may name them tomorrow).
        assertTrue(repo.titlesWith("Someone Else")!!.isEmpty)
        assertTrue(repo.titlesWith("Someone Else")!!.isEmpty)
        assertEquals(4, asks.get())
    }

    // ── R2-02: the pick's outcome (P56) ──

    @Test fun autoPickOutcomeCountsFailedAndEmptyAddonsAndAutoPickStillPicksTheSame() = runBlocking {
        val http = client(mapOf(
            "good.example/manifest.json" to json(manifest.format("good", "Good")),
            "good.example/stream/" to json("""{"streams":[{"name":"Good","title":"Film.1080p.WEB-DL","url":"https://good.example/1.mkv"}]}"""),
            "empty.example/manifest.json" to json(manifest.format("empty", "Empty")),
            "empty.example/stream/" to json("""{"streams":[]}"""),
            "bad.example/manifest.json" to json(manifest.format("bad", "Bad")),
            "bad.example/stream/" to json("oops", code = 500),
        ))
        val repo = repo(http)
        repo.install("https://good.example/manifest.json")
        repo.install("https://empty.example/manifest.json")
        repo.install("https://bad.example/manifest.json")

        val outcome = repo.autoPickOutcome("movie", "tt0111161")

        assertEquals("https://good.example/1.mkv", outcome.stream?.url)
        assertEquals(3, outcome.addons)
        assertEquals("asked twice, never answered", 1, outcome.failed)
        assertEquals("answered with nothing", 1, outcome.empty)
        assertFalse(outcome.allFailed)
        assertEquals("autoPick is the same pick", outcome.stream, repo.autoPick("movie", "tt0111161"))
    }

    @Test fun autoPickOutcomeTellsNoAddonFromEveryAddonDown() = runBlocking {
        val none = repo(client(mapOf("meta.example/manifest.json" to json(metaManifest))))
        none.install("https://meta.example/manifest.json")
        assertEquals(PickOutcome(null, addons = 0, failed = 0, empty = 0), none.autoPickOutcome("movie", "tt0111161"))
        assertNull(none.autoPick("movie", "tt0111161"))

        val down = repo(client(mapOf(
            "bad.example/manifest.json" to json(manifest.format("bad", "Bad")),
            "bad.example/stream/" to json("oops", code = 500),
        )))
        down.install("https://bad.example/manifest.json")
        val outcome = down.autoPickOutcome("movie", "tt0111161")
        assertNull(outcome.stream)
        assertTrue("offline / down, not 'no sources'", outcome.allFailed)
        assertEquals(1, outcome.addons)
        assertEquals(0, outcome.empty)
    }

    // ── R2-02: Top 10 (P2) ──

    @Test fun rankedGroupIsCinemetasPopularNamedLikeItsHomeRow() = runBlocking {
        val other = """{"id":"other","name":"Other","version":"1.0.0","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"top","name":"Popular"}]}"""
        val routes = mapOf(
            "cinemeta.example/manifest.json" to json(cinemeta),
            "other.example/manifest.json" to json(other),
        )

        val alone = repo(client(routes))
        alone.install("https://cinemeta.example/manifest.json")
        assertEquals("Popular", alone.rankedGroup("movie"))
        assertNull("no series Popular in this Cinemeta", alone.rankedGroup("series"))

        val both = repo(client(routes))
        both.install("https://cinemeta.example/manifest.json")
        both.install("https://other.example/manifest.json")
        assertEquals("Popular (Cinemeta)", both.rankedGroup("movie"))
        val ranked = both.rankedGroup("movie")
        assertTrue("the very name its Home row / Discover source has", both.discoverSources("movie").any { it.label == ranked })

        val noCinemeta = repo(client(routes))
        noCinemeta.install("https://other.example/manifest.json")
        assertNull("another addon's \"top\" is never called Top 10", noCinemeta.rankedGroup("movie"))
    }

    // ── R2-02: similar catalogs are never browsed (MLT2) ──

    @Test fun similarCatalogsAreNeverRowsDiscoverSourcesOrSearchCatalogs() = runBlocking {
        val similarAsks = AtomicInteger()
        // AIOMetadata's shape (2026-10-25). The similar catalog here also lists an optional search,
        // so only the "similar" rule keeps it out of search.
        val aiom = """{"id":"aiometadata","name":"AIOMetadata","version":"1.0.0","types":["movie","series"],
            "resources":["catalog","meta"],
            "catalogs":[
              {"type":"movie","id":"aiom.similar","name":"More Like This","extra":[{"name":"similar","isRequired":true},{"name":"search"}],
               "showInHome":false,"idPrefixes":["tt","tmdb:"]},
              {"type":"series","id":"aiom.similar","name":"More Like This","extra":[{"name":"similar","isRequired":true}]},
              {"type":"movie","id":"aiom.trending","name":"Trending","extra":[{"name":"skip"}]},
              {"type":"movie","id":"aiom.search","name":"Search","extra":[{"name":"search","isRequired":true}]}
            ]}"""
        val repo = repo(client(mapOf(
            "aiom.example/manifest.json" to json(aiom),
            "aiom.example/catalog/movie/aiom.similar/" to { req: okhttp3.Request -> similarAsks.incrementAndGet(); json("""{"metas":[]}""")(req) },
            "aiom.example/catalog/movie/aiom.search/" to json("""{"metas":[{"id":"tt1","type":"movie","name":"Found"}]}"""),
        )))
        repo.install("https://aiom.example/manifest.json")

        assertEquals(listOf("aiom.trending"), repo.browsableCatalogs().map { it.second.id })
        assertEquals(listOf("aiom.trending"), repo.browsableCatalogsWithDefaults().map { it.catalog.id })
        assertEquals(listOf("Trending"), repo.discoverSources("movie").map { it.label })
        assertTrue(repo.discoverSources("series").isEmpty())
        val search = repo.searchOutcome("found")
        assertEquals("only the search catalog is asked", 1, search.asked)
        assertEquals(0, search.failed)
        assertEquals(listOf("tt1"), search.items.map { it.id })
        assertEquals(0, similarAsks.get())
        assertTrue(repo.canSearch())
    }

    // ── R2-02: Explore addons (P35) ──

    /** One entry of an addon_catalog answer. */
    private fun entry(url: String, manifest: String, flags: String = "{}") =
        "{\"transportUrl\":\"$url\",\"transportName\":\"http\",\"manifest\":$manifest,\"flags\":$flags}"

    /** A manifest with [resources] (JSON), [types] (JSON) and [extra] fields (",\"catalogs\":[…]"). */
    private fun addonManifest(id: String, resources: String, types: String = TYPES_MS, extra: String = "") =
        "{\"id\":\"$id\",\"name\":\"$id\",\"version\":\"1.0.0\",\"types\":$types,\"resources\":$resources$extra}"

    private fun addonList(vararg entries: String) = "{\"addons\":[" + entries.joinToString(",") + "]}"

    @Test fun exploreAddonsCleansTheListsAndMarksWhatIsInstalled() = runBlocking {
        val asks = AtomicInteger()
        val movieTop = ""","catalogs":[{"type":"movie","id":"top","name":"Popular"}]"""
        val official = addonList(
            entry(
                "https://v3-cinemeta.strem.io/manifest.json",
                addonManifest("com.linvo.cinemeta", """["catalog","meta","addon_catalog"]""", extra = movieTop),
                flags = """{"official":true,"protected":true}""",
            ),
            entry("https://opensubtitles-v3.strem.io/manifest.json", addonManifest("org.stremio.opensubtitlesv3", """["subtitles"]""")),
            // The desktop app's own server: no phone can reach it.
            entry("http://127.0.0.1:11470/local-addon/manifest.json", addonManifest("org.stremio.local", """["meta","stream"]""")),
            entry("https://watchhub.strem.io/manifest.json", addonManifest("org.stremio.watchhub", """[{"name":"stream","types":["movie"]}]""")),
        )
        val community = addonList(
            entry(
                "https://torrentio.strem.fun/manifest.json",
                addonManifest("com.stremio.torrentio.addon", """["stream"]""", extra = ""","behaviorHints":{"configurable":true}"""),
            ),
            // Someone's configuration in the address.
            entry("https://torrentio.strem.fun/providers=yts,eztv|qualityfilter=480p/manifest.json", addonManifest("com.stremio.torrentio.addon", """["stream"]""")),
            // A stranger's access token (base64 JSON) in the address.
            entry(
                "https://trakt.example/eyJhY2Nlc3NUb2tlbiI6IjEyMyJ9/manifest.json",
                addonManifest("trakt.with.token", """["catalog"]""", extra = ""","catalogs":[{"type":"movie","id":"watchlist","name":"Watchlist"}]"""),
            ),
            entry("http://dup.example/manifest.json", addonManifest("dup.addon", """["stream"]""")),
            entry("https://dup2.example/stremio/manifest.json", addonManifest("dup2.addon", """["meta"]""")),
            entry("https://dup.example/manifest.json", addonManifest("dup.addon", """["stream"]""")),
            entry("https://dup2.example/manifest.json", addonManifest("dup2.addon", """["meta"]""")),
            entry("http://localhost:7000/manifest.json", addonManifest("local.dev", """["stream"]""")),
            entry("stremio://foo.example/manifest.json", addonManifest("not.http", """["stream"]""")),
            entry("https://q.example/manifest.json?token=abc", addonManifest("query.token", """["stream"]""")),
            // Nothing for this app.
            entry(
                "https://other.example/manifest.json",
                addonManifest("other.only", """["catalog"]""", types = """["other"]""", extra = ""","catalogs":[{"type":"other","id":"x","name":"X"}]"""),
            ),
            entry(
                "https://needs.example/manifest.json",
                addonManifest("needs.config", """["stream"]""", extra = ""","behaviorHints":{"configurable":true,"configurationRequired":true}"""),
            ),
            // Also on the official list: stays official, where it was.
            entry("https://opensubtitles-v3.strem.io/manifest.json", addonManifest("org.stremio.opensubtitlesv3", """["subtitles"]""")),
            """{"transportUrl":"https://nomanifest.example/manifest.json"}""",
        )
        val repo = repo(client(mapOf(
            "tor.example/manifest.json" to json(manifest.format("com.stremio.torrentio.addon", "Torrentio")),
            "v3-cinemeta.strem.io/addon_catalog/all/official.json" to { req: okhttp3.Request -> asks.incrementAndGet(); json(official)(req) },
            "v3-cinemeta.strem.io/addon_catalog/all/community.json" to { req: okhttp3.Request -> asks.incrementAndGet(); json(community)(req) },
        )))
        // Installed already (it has no addon catalog of its own: the public Cinemeta is asked).
        repo.install("https://tor.example/manifest.json")

        val list = repo.exploreAddons()!!

        assertEquals(
            listOf(
                "com.linvo.cinemeta", "org.stremio.opensubtitlesv3", "org.stremio.watchhub",
                "com.stremio.torrentio.addon", "dup.addon", "dup2.addon", "needs.config",
            ),
            list.map { it.addon.manifest.id },
        )
        val byId = list.associateBy { it.addon.manifest.id }
        assertEquals(listOf(true, true, true, false, false, false, false), list.map { it.official })
        assertEquals("the plain address, never the configured one", "https://torrentio.strem.fun/manifest.json", byId.getValue("com.stremio.torrentio.addon").addon.manifestUrl)
        assertEquals("https over http", "https://dup.example/manifest.json", byId.getValue("dup.addon").addon.manifestUrl)
        assertEquals("no folder over a folder", "https://dup2.example/manifest.json", byId.getValue("dup2.addon").addon.manifestUrl)
        assertTrue("installed in this profile", byId.getValue("com.stremio.torrentio.addon").installed)
        assertEquals(1, list.count { it.installed })
        assertTrue(byId.getValue("com.stremio.torrentio.addon").configurable)
        assertFalse(byId.getValue("com.stremio.torrentio.addon").configurationRequired)
        assertTrue(byId.getValue("needs.config").configurationRequired)
        assertEquals(setOf(ExploreAddon.KIND_CATALOGS, ExploreAddon.KIND_METADATA), byId.getValue("com.linvo.cinemeta").kinds)
        assertEquals(setOf(ExploreAddon.KIND_SUBTITLES), byId.getValue("org.stremio.opensubtitlesv3").kinds)
        assertEquals(setOf(ExploreAddon.KIND_SOURCES), byId.getValue("org.stremio.watchhub").kinds)
        assertTrue("the manifest and flags as sent are kept, to install it as it is", byId.getValue("com.linvo.cinemeta").addon.isProtected)
        assertEquals(2, asks.get())

        // Kept for the session; "installed" follows the profile's own list.
        assertTrue(repo.remove(repo.addons.value.single()))
        val again = repo.exploreAddons()!!
        assertEquals(2, asks.get())
        assertEquals(0, again.count { it.installed })
    }

    @Test fun exploreAddonsIsNullWhenUnreachableAndNeverKeepsThat() = runBlocking {
        val up = AtomicBoolean(false)
        val torrentio = addonList(entry("https://torrentio.strem.fun/manifest.json", addonManifest("com.stremio.torrentio.addon", """["stream"]""")))
        val repo = repo(client(mapOf(
            "v3-cinemeta.strem.io/addon_catalog/" to { req: okhttp3.Request ->
                if (!up.get()) json("<html>down</html>", 503)(req) else json(torrentio)(req)
            },
        )))

        assertNull("couldn't reach: not an empty list", repo.exploreAddons())
        up.set(true)
        val list = repo.exploreAddons()
        assertEquals(listOf("com.stremio.torrentio.addon"), list?.map { it.addon.manifest.id })
        assertTrue("on both lists: official wins", list!!.single().official)
    }

    // ── R2-02: a new profile copies another's addons (P42) ──

    @Test fun copyAddonsFromCopiesTheListAndPinsButNeverTheAccount() = runBlocking {
        val prefs = FakePrefs()
        val http = client(mapOf(
            "good.example/manifest.json" to json(manifest.format("good", "Good")),
            "tor.example/manifest.json" to json(manifest.format("tor", "Torrentio")),
        ))
        val dad = StremioRepository(http, prefs, scope, profileId = 1)
        dad.install("https://good.example/manifest.json")
        dad.install("https://tor.example/manifest.json")
        // Dad signed in later (no push of the installs above): his key, email, hidden entries, pins, memory.
        prefs.edit()
            .putString("stremio_auth_key_1", "dads-key")
            .putString("stremio_account_email_1", "dad@example.com")
            .putString("stremio_addons_hidden_1", """["{\"transportUrl\":\"http://127.0.0.1:11470/local/manifest.json\"}"]""")
            .apply()
        SourcePrefs.setPins(prefs, 1, setOf("Torrentio"))
        val watched = StreamItem("Good", "Good", "Film", "https://good.example/1.mkv", null, null, null, emptyMap(), null, null)
        dad.remember("stremio:movie:tt1", watched)

        val kid = StremioRepository(http, prefs, scope, profileId = 2)
        assertEquals(2, kid.copyAddonsFrom(dad))

        assertEquals(dad.addons.value, kid.addons.value)
        assertEquals("kept, so the next start reads it back", dad.addons.value, StremioRepository(http, prefs, scope, profileId = 2).addons.value)
        assertTrue("Cinemeta isn't added on top", prefs.getBoolean("stremio_defaults_done_2", false))
        assertEquals(setOf("Torrentio"), SourcePrefs.pins(prefs, 2))
        assertNull("never the sign-in", prefs.getString("stremio_auth_key_2", null))
        assertNull(kid.accountEmail)
        assertNull("never the other account's hidden entries", prefs.getString("stremio_addons_hidden_2", null))
        assertNull("never the remembered sources", kid.recall("stremio:movie:tt1"))
        assertFalse("nothing to push", prefs.getBoolean("stremio_addons_dirty_2", false))
        assertEquals("dad's own sign-in untouched", "dads-key", prefs.getString("stremio_auth_key_1", null))

        assertEquals("not from itself", 0, kid.copyAddonsFrom(kid))
        assertEquals("nothing to copy from a profile with none", 0, kid.copyAddonsFrom(StremioRepository(http, prefs, scope, profileId = 3)))
        assertEquals(2, kid.addons.value.size)
    }

    private val cinemetaUrl = "https://v3-cinemeta.strem.io/manifest.json"
    private val subtitlesUrl = "https://opensubtitles-v3.strem.io/manifest.json"
    private val catalogManifest = """{"id":"cinemeta","name":"Cinemeta","version":"1.0.0","types":["movie"],"resources":["catalog","meta"],"catalogs":[{"type":"movie","id":"top","name":"Popular"}]}"""
    private val subtitlesManifest = """{"id":"subs","name":"Subtitles","version":"1.0.0","types":["movie"],"resources":["subtitles"],"catalogs":[]}"""

    /** Both default addons; Cinemeta fails its first [failures] requests. */
    private fun defaults(failures: Int, asked: AtomicInteger = AtomicInteger()) = client(mapOf(
        "v3-cinemeta.strem.io/manifest.json" to { req: okhttp3.Request ->
            if (asked.incrementAndGet() <= failures) throw java.io.IOException("lost") else json(catalogManifest)(req)
        },
        "opensubtitles-v3.strem.io/manifest.json" to json(subtitlesManifest),
    ))

    private fun StremioRepository.urls() = addons.value.map { it.manifestUrl }.toSet()

    @Test fun aLostRequestOnTheFirstRunIsAskedAgain() = runBlocking {
        val r = repo(defaults(failures = 1))
        assertTrue(r.ensureDefaults())
        assertEquals(setOf(cinemetaUrl, subtitlesUrl), r.urls())
        assertEquals(1, r.browsableCatalogsWithDefaults().size)
    }

    @Test fun withoutCinemetaTheFirstRunIsNotDoneAndTheNextRefreshBringsIt() = runBlocking {
        val prefs = FakePrefs()
        val down = repo(defaults(failures = Int.MAX_VALUE), prefs)
        assertFalse("says so", down.ensureDefaults())
        assertEquals("the one that answered is kept", setOf(subtitlesUrl), down.urls())

        val up = repo(defaults(failures = 0), prefs)
        assertTrue(up.ensureDefaults())
        assertEquals(setOf(cinemetaUrl, subtitlesUrl), up.urls())
    }

    @Test fun aProfileLeftWithNothingToBrowseIsPutRight() = runBlocking {
        // What 0.1.2 left behind: "done", with the subtitles alone.
        val prefs = FakePrefs()
        val old = repo(defaults(failures = Int.MAX_VALUE), prefs)
        old.install(subtitlesUrl)
        prefs.edit().putBoolean("stremio_defaults_done_1", true).apply()

        val r = repo(defaults(failures = 0), prefs)
        assertTrue(r.ensureDefaults())
        assertEquals(setOf(cinemetaUrl, subtitlesUrl), r.urls())
    }

    @Test fun anAddonTakenOutByHandStaysOut() = runBlocking {
        val asked = AtomicInteger()
        val prefs = FakePrefs()
        val r = repo(defaults(failures = 0, asked), prefs)
        r.ensureDefaults()
        r.remove(r.addons.value.first { it.manifestUrl == cinemetaUrl })
        assertTrue(r.ensureDefaults())
        assertEquals(setOf(subtitlesUrl), r.urls())

        // An app from before, whose owner took the subtitles out and still has Cinemeta: left alone.
        val before = FakePrefs()
        val b = repo(defaults(failures = 0), before)
        b.install(cinemetaUrl)
        before.edit().putBoolean("stremio_defaults_done_1", true).apply()
        assertTrue(b.ensureDefaults())
        assertEquals(setOf(cinemetaUrl), b.urls())
        assertEquals("asked for once, on the first run", 1, asked.get())
    }

    @Test fun copyAddonsFromRefusesASignedInProfile() = runBlocking {
        val prefs = FakePrefs()
        val http = client(mapOf("good.example/manifest.json" to json(manifest.format("good", "Good"))))
        val dad = StremioRepository(http, prefs, scope, profileId = 1)
        dad.install("https://good.example/manifest.json")
        prefs.edit().putString("stremio_auth_key_2", "mums-key").putString("stremio_addons_hidden_2", "[]").apply()
        val mum = StremioRepository(http, prefs, scope, profileId = 2)

        assertEquals(0, mum.copyAddonsFrom(dad))
        assertTrue("her account's list wins at the next pull", mum.addons.value.isEmpty())
        assertEquals("mums-key", prefs.getString("stremio_auth_key_2", null))
        assertEquals("[]", prefs.getString("stremio_addons_hidden_2", null))
        assertFalse(prefs.getBoolean("stremio_defaults_done_2", false))
    }
}
