package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.db.Kind
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The "More like this" engine ([RelatedEngine]) and its genre helper ([GenreCatalogs]) against a
 * trimmed Cinemeta and AIOMetadata (manifests, genre pages and a similar answer written inline, as
 * they send them), behind an OkHttp interceptor or a plain fetch function.
 *
 * Pins what goes wrong silently:
 *  - the addon's own similar list comes first, in its order, minus only what can't be in the row;
 *  - a similar list that fails hands over to the content fallback, and that addon isn't waited
 *    for again for a while;
 *  - a genre name the catalog doesn't list is answered with the UNFILTERED Popular list, so it must
 *    never be sent ("Science Fiction" is asked as "Sci-Fi");
 *  - the fallback ranks by what the titles are about, not by how popular they are this week;
 *  - the request budget (a series page is ~600 KB);
 *  - a TMDB-keyed seed must not come back as its own IMDb id;
 *  - a failed or cancelled page is never cached, and the rows written before v2 never come back
 *    (CLAUDE.md, coroutines).
 */
class RelatedTest {

    private val movieGenres = listOf(
        "Action", "Adventure", "Animation", "Biography", "Comedy", "Crime", "Documentary", "Drama", "Family",
        "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport", "Thriller", "War", "Western",
    )
    private val seriesGenres = movieGenres + listOf("Reality-TV", "Talk-Show", "Game-Show")

    private fun q(list: List<String>) = list.joinToString(",") { "\"$it\"" }

    /** Cinemeta's manifest, trimmed. Featured is listed before Popular: the order asked is ours. */
    private val cinemetaJson = """
        {"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.14","types":["movie","series"],"idPrefixes":["tt"],
         "resources":["catalog","meta"],
         "catalogs":[
           {"type":"movie","id":"imdbRating","name":"Featured","extra":[{"name":"genre","options":[${q(movieGenres)}]},{"name":"skip"}]},
           {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":[${q(movieGenres)}]},{"name":"search"},{"name":"skip"}]},
           {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025"],"isRequired":true},{"name":"skip"}],"extraRequired":["genre"]},
           {"type":"series","id":"top","name":"Popular","extra":[{"name":"genre","options":[${q(seriesGenres)}]},{"name":"search"},{"name":"skip"}]},
           {"type":"series","id":"imdbRating","name":"Featured","extra":[{"name":"genre","options":[${q(seriesGenres)}]},{"name":"skip"}]}
         ]}
    """.trimIndent()

    /** An addon with the older manifest shape (genres beside `extraSupported`) and TMDB's names. */
    private val otherJson = """
        {"id":"org.example.tmdb","name":"Other","version":"1.0.0","types":["movie"],"resources":["catalog"],
         "catalogs":[
           {"type":"movie","id":"popular","name":"Popular","genres":["Science Fiction","Drama"],"extraSupported":["genre","skip"]},
           {"type":"movie","id":"search","name":"Search","extraSupported":["search"],"extraRequired":["search"]}
         ]}
    """.trimIndent()

    private val aiomPrefixes = """["tt","tmdb:","tvdb:","mal:","kitsu:","anilist:","anidb:","tvmaze:"]"""

    /** AIOMetadata as configured with a TMDB account (ElfHosted), trimmed to its similar catalogs. */
    private val aiomJson = """
        {"id":"org.aiometadata","name":"AIOMetadata","version":"1.12.0","types":["movie","series"],"idPrefixes":$aiomPrefixes,
         "resources":["catalog","meta"],
         "catalogs":[
           {"id":"aiom.similar","type":"movie","name":"More Like This","extra":[{"name":"similar","isRequired":true}],"showInHome":false,"idPrefixes":$aiomPrefixes},
           {"id":"aiom.similar","type":"series","name":"More Like This","extra":[{"name":"similar","isRequired":true}],"showInHome":false,"idPrefixes":$aiomPrefixes}
         ]}
    """.trimIndent()

    private fun addon(base: String, json: String, raw: Boolean = true) = Addon(
        "$base/manifest.json",
        StremioClient.parseManifest(JsonParser.parseString(json).asJsonObject),
        rawManifest = if (raw) json else null,
    )

    private val cinemeta = addon("https://cinemeta.example", cinemetaJson)
    private val aiom = addon("https://aiom.example/stremio/abc", aiomJson)

    private fun arr(items: List<String>) = JsonArray().also { a -> items.forEach { a.add(it) } }

    /** One catalog item, as Cinemeta sends it (series inline their episodes). */
    private fun item(
        id: String,
        genres: List<String>,
        type: String = "movie",
        rating: String? = "7.0",
        director: List<String> = emptyList(),
        writer: List<String> = emptyList(),
        cast: List<String> = emptyList(),
        year: String = "2010",
        poster: String? = "https://images.example/$id.jpg",
        name: String = "Title $id",
        imdbId: String? = id.takeIf { it.startsWith("tt") },
        description: String? = null,
    ): String = JsonObject().apply {
        addProperty("id", id)
        addProperty("imdb_id", imdbId)
        addProperty("type", type)
        addProperty("name", name)
        addProperty("poster", poster)
        addProperty("releaseInfo", year)
        addProperty("imdbRating", rating)
        addProperty("description", description)
        add("genres", arr(genres))
        add("director", arr(director))
        add("writer", arr(writer))
        add("cast", arr(cast))
        if (type == Stremio.TYPE_SERIES) add("videos", JsonArray().apply {
            for (e in 1..3) add(JsonObject().apply {
                addProperty("id", "$id:1:$e")
                addProperty("season", 1)
                addProperty("episode", e)
                addProperty("title", "Episode $e")
            })
        })
    }.toString()

    /** One item of AIOMetadata's similar answer: TMDB's fields, the IMDb id as the id and as `_imdbId`. */
    private fun aiomItem(
        imdb: String?,
        tmdb: Int,
        name: String,
        year: String,
        genres: List<String>,
        poster: String? = "https://image.tmdb.org/t/p/w500/p$tmdb.jpg",
        id: String = imdb ?: "tmdb:$tmdb",
        description: String = "$name, as TMDB describes it.",
    ): String = JsonObject().apply {
        addProperty("id", id)
        imdb?.let { addProperty("_imdbId", it) }
        addProperty("_tmdbId", tmdb.toString())
        addProperty("type", "movie")
        addProperty("name", name)
        addProperty("poster", poster)
        addProperty("background", "https://image.tmdb.org/t/p/original/b$tmdb.jpg")
        addProperty("logo", "https://image.tmdb.org/t/p/original/l$tmdb.png")
        addProperty("description", description)
        add("genres", arr(genres))
        addProperty("imdbRating", "6.8")
        addProperty("releaseInfo", year)
    }.toString()

    private fun page(vararg items: String) = """{"metas":[${items.joinToString(",")}],"hasMore":true}"""
    private fun page(items: List<String>) = page(*items.toTypedArray())

    private fun path(type: String, catalog: String, genre: String) = "/catalog/$type/$catalog/genre=$genre.json"
    private fun skipPath(type: String, catalog: String, genre: String, skip: Int) = "/catalog/$type/$catalog/genre=$genre&skip=$skip.json"
    private fun similarPath(type: String, id: String) = "/stremio/abc/catalog/$type/aiom.similar/similar=$id.json"

    private fun seed(
        id: String,
        genres: List<String>,
        type: String = Stremio.TYPE_MOVIE,
        imdbId: String? = id.takeIf { it.startsWith("tt") },
        director: List<String> = emptyList(),
        writers: List<String> = emptyList(),
        cast: List<String> = emptyList(),
        year: String = "2010",
        name: String = "Seed $id",
        description: String? = null,
    ) = Meta(
        preview = MetaPreview(
            id = id, type = type, name = name, poster = null, background = null, logo = null,
            description = description, releaseInfo = year, imdbRating = null, genres = genres,
        ),
        runtime = null,
        cast = cast,
        director = director,
        videos = emptyList(),
        imdbId = imdbId,
        writers = writers,
    )

    /** Catalog pages by path; anything not routed answers an empty page. */
    private class FakeAddonHttp {
        val routes = ConcurrentHashMap<String, String>()
        @Volatile var code = 200
        @Volatile var offline = false
        /** While set, every request waits on it (a page still in flight). */
        @Volatile var hold: CountDownLatch? = null
        val entered = CountDownLatch(1)
        val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            asked += req.url.encodedPath
            if (offline) throw IOException("offline")
            hold?.let {
                entered.countDown()
                it.await(5, TimeUnit.SECONDS)
            }
            val body = if (code == 200) routes[req.url.encodedPath] ?: """{"metas":[]}""" else """{"error":"x"}"""
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()
    }

    /** How a fetch goes wrong ([FakeText.failing]). */
    private enum class Trouble { HTTP_500, IO, SLOW, CANCEL }

    /** The engine's fetch function, routed by path like [FakeAddonHttp], with per-path trouble. */
    private class FakeText {
        val routes = ConcurrentHashMap<String, String>()
        val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var failing: (String) -> Trouble? = { null }

        suspend fun fetch(url: String): String? {
            val p = "/" + url.substringAfter("://").substringAfter('/')
            asked += p
            when (failing(p)) {
                Trouble.HTTP_500 -> return null
                Trouble.IO -> throw IOException("connection reset")
                Trouble.SLOW -> delay(5_000)
                Trouble.CANCEL -> throw CancellationException("the page was closed")
                null -> Unit
            }
            return routes[p] ?: """{"metas":[]}"""
        }

        fun askedSimilar() = asked.count { "/aiom.similar/" in it }
        fun askedGenrePages() = asked.count { "/genre=" in it }
    }

    private fun engine(
        http: FakeAddonHttp,
        addons: List<Addon> = listOf(cinemeta),
        dir: File? = null,
        now: () -> Long = System::currentTimeMillis,
    ) = RelatedEngine(1L, { addons }, http.client, dir, now)

    private fun engine(
        fake: FakeText,
        addons: List<Addon> = listOf(aiom, cinemeta),
        dir: File? = null,
        now: () -> Long = System::currentTimeMillis,
    ) = RelatedEngine(1L, { addons }, fetchText = fake::fetch, dir = dir, now = now, pageTimeoutMs = 300L)

    private fun ids(list: List<MetaPreview>?) = list?.map { it.id }

    // ── Fixtures: The Matrix's similar answer, and Cinemeta pages with real-looking plots ──

    private val matrix = seed("tt0133093", listOf("Action", "Sci-Fi"), name = "The Matrix", year = "1999")
    private val sciFi = listOf("Science Fiction", "Action", "Thriller")

    /** AIOMetadata's answer for The Matrix: TMDB's recommendation order, with what must come out mixed in. */
    private val matrixSimilar = page(
        aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", listOf("Science Fiction", "Action", "Thriller", "Adventure")),
        aiomItem("tt7766378", 777443, "The Electric State", "2025", listOf("Science Fiction", "Adventure", "Action")),
        aiomItem("tt0234215", 604, "The Matrix Reloaded", "2003", sciFi), // watched
        aiomItem("tt11858890", 670292, "The Creator", "2023", sciFi),
        aiomItem("tt0086567", 860, "WarGames", "1983", listOf("Thriller", "Science Fiction")),
        aiomItem("tt0133093", 603, "The Matrix", "1999", sciFi), // the seed itself
        aiomItem("tt1971325", 262543, "Automata", "2014", listOf("Science Fiction", "Thriller")),
        aiomItem("tt0139809", 1090, "The Thirteenth Floor", "1999", listOf("Thriller", "Science Fiction", "Mystery")),
        aiomItem("tt0113568", 9323, "Ghost in the Shell", "1995", listOf("Animation", "Science Fiction", "Action")), // a cartoon
        aiomItem("tt0238380", 7299, "Equilibrium", "2002", sciFi),
        aiomItem("tt0242653", 605, "The Matrix Revolutions", "2003", sciFi), // in Continue watching
        aiomItem("tt0181689", 180, "Minority Report", "2002", sciFi),
        aiomItem(null, 0, "No results", "", emptyList(), id = "aiom.error"), // a placeholder
        aiomItem("tt0100802", 861, "Total Recall", "1990", sciFi),
        aiomItem("tt0118929", 2666, "Dark City", "1998", listOf("Mystery", "Science Fiction"), poster = null), // no poster
        aiomItem("tt0083658", 78, "Blade Runner", "1982", listOf("Science Fiction", "Drama", "Thriller")),
        aiomItem("tt0119177", 782, "Gattaca", "1997", listOf("Thriller", "Science Fiction", "Mystery")),
        aiomItem("tt0120907", 1946, "eXistenZ", "1999", listOf("Science Fiction", "Thriller")),
        aiomItem("tt1104001", 20526, "TRON: Legacy", "2010", listOf("Adventure", "Action", "Science Fiction")),
        aiomItem("tt0470752", 264660, "Ex Machina", "2015", listOf("Drama", "Science Fiction")),
    )

    private val matrixKept = listOf(
        "tt1340138", "tt7766378", "tt11858890", "tt0086567", "tt1971325", "tt0139809", "tt0238380",
        "tt0181689", "tt0100802", "tt0083658", "tt0119177", "tt0120907", "tt1104001", "tt0470752",
    )

    /** Watched and Continue watching, as [Related.defaultExclude] hands them over. */
    private val matrixExclude = setOf("stremio:movie:tt0234215", "stremio:movie:tt0242653")

    /** Cinemeta's Popular Sci-Fi, for the fallback. */
    private val sciFiPage = page(
        item("tt0816692", listOf("Adventure", "Drama", "Sci-Fi"), name = "Interstellar", year = "2014",
            description = "A team of explorers travel through a wormhole in space in an attempt to ensure humanity's survival."),
        item("tt1375666", listOf("Action", "Adventure", "Sci-Fi"), name = "Inception", year = "2010",
            description = "A thief who steals corporate secrets through the use of dream-sharing technology is given the inverse task of planting an idea."),
        item("tt0088247", listOf("Action", "Sci-Fi"), name = "The Terminator", year = "1984",
            description = "A cyborg assassin is sent back in time to kill the mother of the future resistance leader against the machines."),
        item("tt0234215", listOf("Action", "Sci-Fi"), name = "The Matrix Reloaded", year = "2003",
            description = "Neo and the rebel leaders estimate that they have 72 hours until Zion falls under siege to the Machine Army."),
        item("tt0172495", listOf("Action", "Adventure", "Drama"), name = "Gladiator", year = "2000",
            description = "A former Roman General sets out to exact vengeance against the corrupt emperor who murdered his family."),
    )

    // ── Genre names ──

    @Test fun aliasesSpeakTheCatalogsLanguage() {
        assertEquals(listOf("Science Fiction", "Sci-Fi"), GenreCatalogs.alias("Science Fiction"))
        assertEquals(listOf("Sci-Fi & Fantasy", "Sci-Fi", "Fantasy"), GenreCatalogs.alias("Sci-Fi & Fantasy"))
        assertEquals(listOf("Crime"), GenreCatalogs.alias(" Crime "))

        assertEquals("Sci-Fi", GenreCatalogs.match("Science Fiction", movieGenres))
        assertEquals("Sci-Fi", GenreCatalogs.match("sci-fi", movieGenres))
        assertEquals("Family", GenreCatalogs.match("Kids", movieGenres))
        assertEquals("War", GenreCatalogs.match("War & Politics", seriesGenres))
        assertEquals("Reality-TV", GenreCatalogs.match("Reality", seriesGenres))
        // Not in the catalog's list: never asked (it would answer the unfiltered Popular list).
        assertNull(GenreCatalogs.match("Reality", movieGenres))
        assertNull(GenreCatalogs.match("Telenovela", movieGenres))

        assertTrue(GenreCatalogs.has(listOf("Action", "Sci-Fi"), "Science Fiction"))
        assertTrue(GenreCatalogs.has(listOf("Science Fiction"), "sci-fi"))
        assertTrue(GenreCatalogs.has(listOf("Sci-Fi & Fantasy"), "Fantasy"))
        assertFalse(GenreCatalogs.has(listOf("Drama"), "Sci-Fi"))
        assertFalse(GenreCatalogs.has(emptyList(), "Drama"))
    }

    @Test fun sourcesPutCinemetaFirstAndSkipRequiredGenres() {
        val other = addon("https://other.example", otherJson)
        // Installed before raw manifests were kept: its genre list is unknown, so it is skipped.
        val stale = addon("https://stale.example", cinemetaJson.replace("com.linvo.cinemeta", "org.stale"), raw = false)
        val movies = GenreCatalogs.sources(listOf(other, stale, cinemeta), Stremio.TYPE_MOVIE)
        assertEquals(
            listOf("cinemeta/top", "cinemeta/imdbRating", "other/popular"),
            movies.map { it.addon.base.removePrefix("https://").removeSuffix(".example") + "/" + it.catalog.id },
        )
        assertEquals(19, movies[0].options.size)
        assertEquals(listOf("Science Fiction", "Drama"), movies[2].options)

        val series = GenreCatalogs.sources(listOf(cinemeta), Stremio.TYPE_SERIES)
        assertEquals(listOf("top", "imdbRating"), series.map { it.catalog.id })
        assertEquals(22, series[0].options.size)
        assertTrue(GenreCatalogs.sources(emptyList(), Stremio.TYPE_MOVIE).isEmpty())
        // The year catalog needs its year: never a genre source, but a year source.
        assertEquals(listOf("year"), GenreCatalogs.yearSources(listOf(other, cinemeta), Stremio.TYPE_MOVIE).map { it.catalog.id })
    }

    @Test fun aGenreTheCatalogDoesNotListIsNeverAsked() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        val e = engine(http)
        assertEquals(emptyList<MetaPreview>(), e.forTitle(seed("tt9", listOf("Telenovela")), emptySet()))
        assertEquals(emptyList<MetaPreview>(), e.popularIn(Stremio.TYPE_MOVIE, "Telenovela", emptySet()))
        assertTrue(http.asked.isEmpty())

        // TMDB's name goes out in Cinemeta's spelling.
        e.popularIn(Stremio.TYPE_MOVIE, "Science Fiction", emptySet())
        assertEquals(listOf(path("movie", "top", "Sci-Fi")), http.asked.toList())
    }

    @Test fun noGenresOrNoGenreCatalogIsAnEmptyRowNotAFailure() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        val none = engine(http).forTitleResult(seed("tt9", emptyList()), emptySet())
        assertEquals(RelatedResult(emptyList(), null, null, failed = false), none)
        assertTrue(http.asked.isEmpty())
        // Cinemeta removed (or kept without its manifest) and the public Cinemeta's manifest not one
        // (this fake has none to give): still an empty row, not a failure, and no catalog asked.
        val noRaw = addon("https://cinemeta.example", cinemetaJson, raw = false)
        assertEquals(emptyList<MetaPreview>(), engine(http, listOf(noRaw)).forTitle(seed("tt9", listOf("Sci-Fi")), emptySet()))
        assertEquals(emptyList<MetaPreview>(), engine(http, emptyList()).popularIn(Stremio.TYPE_MOVIE, "Crime", emptySet()))
        assertTrue(http.asked.all { it == "/manifest.json" })
    }

    @Test fun withoutItsOwnCinemetaAProfileUsesThePublicOne() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes["/manifest.json"] = cinemetaJson
        http.routes[path("movie", "top", "Sci-Fi")] = page(item("tt1", listOf("Sci-Fi")))
        val e = engine(http, emptyList())
        val got = e.forTitleResult(seed("tt100", listOf("Science Fiction")), emptySet())
        assertEquals(listOf("tt1"), ids(got.items))
        assertEquals(RelatedVia.CONTENT, got.via)
        assertEquals("Cinemeta", got.sourceName)
        assertEquals(listOf("tt1"), ids(e.popularIn(Stremio.TYPE_MOVIE, "Sci-Fi", emptySet())))
        // Its manifest is read once per session.
        assertEquals(1, http.asked.count { it == "/manifest.json" })
    }

    @Test fun anAddonWhoseGenrePagesFailHandsOverAndIsSkippedForAWhile() = runBlocking<Unit> {
        // The public TMDB addon answers genre pages with a 504 (2026-10-25): its row came up empty.
        val other = addon("https://other.example", otherJson)
        val asked = Collections.synchronizedList(ArrayList<String>())
        val e = RelatedEngine(1L, { listOf(other) }, fetchText = { url: String ->
            asked += url
            when {
                url.startsWith("https://other.example/") -> null
                url == "https://v3-cinemeta.strem.io/manifest.json" -> cinemetaJson
                url.contains("/catalog/movie/top/genre=Sci-Fi.json") -> page(item("tt1", listOf("Sci-Fi")))
                else -> page()
            }
        }, dir = null)
        assertEquals(listOf("tt1"), ids(e.forTitle(seed("tt100", listOf("Science Fiction")), emptySet())))
        assertTrue(asked.any { it.startsWith("https://other.example/") })

        // The next title goes straight to Cinemeta: the addon that failed isn't waited for again.
        asked.clear()
        assertEquals(listOf("tt1"), ids(e.forTitle(seed("tt101", listOf("Science Fiction")), emptySet())))
        assertTrue(asked.none { it.startsWith("https://other.example/") })
    }

    @Test fun whenNothingAnswersNoAddonIsHeldAgainst() = runBlocking<Unit> {
        // Offline: every page fails, the public Cinemeta's too. Back online, the addon is asked again.
        val other = addon("https://other.example", otherJson)
        val online = AtomicBoolean(false)
        val asked = Collections.synchronizedList(ArrayList<String>())
        val e = RelatedEngine(1L, { listOf(other) }, fetchText = { url: String ->
            asked += url
            if (!online.get()) throw IOException("offline")
            if (url.startsWith("https://other.example/catalog/movie/popular/")) page(item("tt2", listOf("Science Fiction"))) else null
        }, dir = null)
        val offline = e.forTitleResult(seed("tt100", listOf("Science Fiction")), emptySet())
        assertTrue(offline.failed)
        assertNull(e.forTitle(seed("tt100", listOf("Science Fiction")), emptySet()))
        online.set(true)
        asked.clear()
        assertEquals(listOf("tt2"), ids(e.forTitle(seed("tt100", listOf("Science Fiction")), emptySet())))
        assertTrue(asked.any { it.startsWith("https://other.example/") })
    }

    @Test fun popularInAsksARestingAddonWhenNobodyElseAnswers() = runBlocking<Unit> {
        val other = addon("https://other.example", otherJson)
        val cinemetaUp = AtomicBoolean(true)
        val otherUp = AtomicBoolean(false)
        val e = RelatedEngine(1L, { listOf(other) }, fetchText = { url: String ->
            when {
                url.startsWith("https://other.example/") -> if (otherUp.get()) page(item("tt2", listOf("Drama"))) else null
                !cinemetaUp.get() -> null
                url == "https://v3-cinemeta.strem.io/manifest.json" -> cinemetaJson
                else -> page(item("tt1", listOf("Sci-Fi")))
            }
        }, dir = null)
        // The addon fails once and rests; Cinemeta stands in.
        assertEquals(listOf("tt1"), ids(e.popularIn(Stremio.TYPE_MOVIE, "Sci-Fi", emptySet())))
        // Now Cinemeta is the one that doesn't answer (another genre: nothing kept), and the addon is back.
        cinemetaUp.set(false)
        otherUp.set(true)
        assertEquals(listOf("tt2"), ids(e.popularIn(Stremio.TYPE_MOVIE, "Drama", emptySet())))
    }

    // ── 0. The addon's own similar list ──

    @Test fun theAddonsSimilarListComesFirstInItsOrder() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
        val got = engine(fake).forTitleResult(matrix, matrixExclude)
        // TMDB's order, minus the seed, watched, Continue watching, a placeholder, a poster-less
        // item and a cartoon for a live-action film.
        assertEquals(matrixKept, ids(got.items))
        assertEquals(RelatedVia.SIMILAR, got.via)
        assertEquals("AIOMetadata", got.sourceName)
        assertFalse(got.failed)
        // One request, and no genre page at all.
        assertEquals(listOf(similarPath("movie", "tt0133093")), fake.asked.toList())
        // The previews keep what the row shows.
        val creator = got.items.first { it.id == "tt11858890" }
        assertEquals("The Creator", creator.name)
        assertEquals("2023", creator.releaseInfo)
        assertEquals("https://image.tmdb.org/t/p/w500/p670292.jpg", creator.poster)

        // The limit cuts the list, in order.
        assertEquals(matrixKept.take(5), ids(engine(fake).forTitle(matrix, matrixExclude, limit = 5)))
    }

    @Test fun aTmdbKeyedSeedAsksItsImdbIdFirstThenItsOwnWhenShort() = runBlocking<Unit> {
        val fake = FakeText()
        // Asked by IMDb id: one usable title only. By its own id: enough.
        fake.routes[similarPath("movie", "tt0133093")] = page(
            aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", sciFi),
            aiomItem("tt0133093", 603, "The Matrix", "1999", sciFi),
        )
        fake.routes[similarPath("movie", "tmdb:603")] = page(
            aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", sciFi),
            aiomItem("tt0086567", 860, "WarGames", "1983", sciFi),
            aiomItem("tt1971325", 262543, "Automata", "2014", sciFi),
            aiomItem("tt0139809", 1090, "The Thirteenth Floor", "1999", sciFi),
            aiomItem("tt0083658", 78, "Blade Runner", "1982", sciFi),
        )
        val tmdbSeed = seed("tmdb:603", listOf("Science Fiction", "Action"), imdbId = "tt0133093", name = "The Matrix", year = "1999")
        val got = engine(fake).forTitleResult(tmdbSeed, emptySet())
        assertEquals(listOf("tt1340138", "tt0086567", "tt1971325", "tt0139809", "tt0083658"), ids(got.items))
        assertEquals(RelatedVia.SIMILAR, got.via)
        assertEquals(listOf(similarPath("movie", "tt0133093"), similarPath("movie", "tmdb:603")), fake.asked.toList())
    }

    @Test fun similarItemsKeyedByTmdbUseTheirImdbIdAndRememberTheirArt() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0133093")] = page(
            aiomItem("tt0234215", 604, "The Matrix Reloaded", "2003", sciFi, id = "tmdb:604"), // watched, under its tt key
            aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", sciFi, id = "tmdb:87101"),
            aiomItem("tt0086567", 860, "WarGames", "1983", sciFi, id = "tmdb:860"),
            aiomItem("tt1971325", 262543, "Automata", "2014", sciFi, id = "tmdb:262543"),
            aiomItem("tt0139809", 1090, "The Thirteenth Floor", "1999", sciFi, id = "tmdb:1090"),
            // The same film twice (by its IMDb id): once in the row.
            aiomItem("tt0139809", 1090, "The Thirteenth Floor", "1999", sciFi),
        )
        val got = engine(fake).forTitleResult(matrix, setOf("stremio:movie:tt0234215"))
        assertEquals(listOf("tmdb:87101", "tmdb:860", "tmdb:262543", "tmdb:1090"), ids(got.items))
        assertEquals("tt1340138", got.items[0].imdbId)
        // Addresses only, for the cards and the title page (MetaHub can't serve a tmdb id).
        assertEquals("https://image.tmdb.org/t/p/original/l87101.png", TitleLogos.get("stremio:movie:tmdb:87101"))
        assertEquals("https://image.tmdb.org/t/p/original/b87101.jpg", TitleBackdrops.get("stremio:movie:tmdb:87101"))
    }

    @Test fun whenTheSimilarListFailsTheFallbackAnswersAndTheAddonRests() = runBlocking<Unit> {
        for (trouble in listOf(Trouble.HTTP_500, Trouble.IO, Trouble.SLOW)) {
            val fake = FakeText()
            fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
            fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
            fake.failing = { p -> if ("/aiom.similar/" in p) trouble else null }
            var clock = 1_000_000L
            val e = engine(fake, now = { clock })
            val got = e.forTitleResult(matrix, matrixExclude)
            assertFalse("$trouble", got.failed)
            assertEquals("$trouble", RelatedVia.CONTENT, got.via)
            assertEquals("$trouble", "Cinemeta", got.sourceName)
            assertTrue("$trouble", got.items.isNotEmpty())
            // Watched stays out of the fallback too.
            assertTrue("$trouble", "tt0234215" !in ids(got.items).orEmpty())

            // The next title: the failing addon isn't waited for again (15 minutes).
            val before = fake.askedSimilar()
            e.forTitleResult(seed("tt0088247", listOf("Action", "Sci-Fi"), name = "The Terminator", year = "1984"), emptySet())
            assertEquals("$trouble", before, fake.askedSimilar())
            // Later it is asked again.
            clock += 16L * 60 * 1000
            fake.failing = { null }
            val back = e.forTitleResult(seed("tt0088247", listOf("Action", "Sci-Fi"), name = "The Terminator", year = "1984"), emptySet())
            assertEquals("$trouble", before + 1, fake.askedSimilar())
            assertEquals("$trouble", RelatedVia.CONTENT, back.via) // its similar answer is empty: the fallback again
        }
    }

    @Test fun anEmptySimilarAnswerFallsBackAndIsNotHeldAgainst() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
        val e = engine(fake)
        val got = e.forTitleResult(matrix, emptySet())
        assertEquals(RelatedVia.CONTENT, got.via)
        assertEquals(1, fake.askedSimilar())
        assertTrue(fake.askedGenrePages() > 0)
        // It answered: the next title asks it again.
        e.forTitleResult(seed("tt0088247", listOf("Action", "Sci-Fi"), name = "The Terminator", year = "1984"), emptySet())
        assertEquals(2, fake.askedSimilar())
    }

    @Test fun aShortSimilarListIsToppedUpFromTheFallback() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0133093")] = page(
            aiomItem("tt0086567", 860, "WarGames", "1983", sciFi),
            aiomItem("tt0113568", 9323, "Ghost in the Shell", "1995", listOf("Animation", "Science Fiction")),
            aiomItem("tt1375666", 27205, "Inception", "2010", sciFi),
        )
        fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
        val got = engine(fake).forTitleResult(matrix, setOf("stremio:movie:tt0234215"))
        val row = ids(got.items).orEmpty()
        // The two usable similar titles first, in the addon's order, then the fallback's.
        assertEquals(listOf("tt0086567", "tt1375666"), row.take(2))
        assertTrue(row.size > 2)
        // Inception is in both: once. The watched sequel is in neither.
        assertEquals(1, row.count { it == "tt1375666" })
        assertTrue("tt0234215" !in row)
        assertEquals(RelatedVia.SIMILAR, got.via)
        assertEquals("AIOMetadata", got.sourceName)
    }

    @Test fun offlineEverythingFailsAndNothingIsHeldAgainst() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
        fake.failing = { Trouble.IO }
        val e = engine(fake)
        val got = e.forTitleResult(matrix, matrixExclude)
        assertTrue(got.failed)
        assertTrue(got.items.isEmpty())
        assertNull(got.via)
        assertNull(e.forTitle(matrix, matrixExclude))
        assertNull(e.cached(Stremio.key("movie", "tt0133093")))
        // Back online: the similar list is asked at once (not skipped as "down").
        fake.failing = { null }
        val back = e.forTitleResult(matrix, matrixExclude)
        assertEquals(RelatedVia.SIMILAR, back.via)
        assertEquals(matrixKept, ids(back.items))
    }

    @Test fun aCancelledSimilarAskIsPassedOnAndMarksNothing() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
        fake.failing = { p -> if ("/aiom.similar/" in p) Trouble.CANCEL else null }
        val e = engine(fake)
        val thrown = try {
            e.forTitleResult(matrix, matrixExclude)
            null
        } catch (c: CancellationException) {
            c
        }
        assertNotNull(thrown)
        assertNull(e.cached(Stremio.key("movie", "tt0133093")))
        // Not marked down, not cached: asked again, and it answers.
        fake.failing = { null }
        assertEquals(matrixKept, ids(e.forTitle(matrix, matrixExclude)))
        assertEquals(2, fake.askedSimilar())
    }

    // ── 1. The fallback: ranked by what the titles are about ──

    /** A heist film, its plot written like a synopsis. */
    private val heist = seed(
        "tt9000001", listOf("Crime", "Thriller"), name = "The Last Vault", year = "2019",
        description = "A crew of professional thieves plans one last job: robbing a casino vault in Las Vegas. " +
            "When the heist goes wrong, the getaway driver must decide who in the crew he can trust.",
    )

    private val heistFilms = listOf("tt0240772", "tt0454848", "tt0317740", "tt3890160")
    private val blockbusters = listOf("tt0468569", "tt5433140", "tt1877830", "tt9603212", "tt10366206")

    private fun heistPages(http: FakeAddonHttp) {
        http.routes[path("movie", "top", "Crime")] = page(
            item("tt0468569", listOf("Action", "Crime", "Drama"), name = "The Dark Knight", year = "2008", rating = "9.0",
                description = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological and physical tests of his ability to fight injustice."),
            item("tt5433140", listOf("Action", "Crime", "Thriller"), name = "Fast X", year = "2023", rating = "5.8",
                description = "Over many missions and against impossible odds, Dom Toretto and his family have outsmarted, out-nerved and outdriven every foe in their path."),
            item("tt1877830", listOf("Action", "Crime", "Drama"), name = "The Batman", year = "2022", rating = "7.8",
                description = "When a sadistic serial killer begins murdering key political figures in Gotham, Batman is forced to investigate the city's hidden corruption."),
            item("tt10366206", listOf("Action", "Crime", "Thriller"), name = "John Wick: Chapter 4", year = "2023", rating = "7.6",
                description = "John Wick uncovers a path to defeating The High Table. But before he can earn his freedom, Wick must face off against a new enemy."),
            item("tt0240772", listOf("Crime", "Thriller"), name = "Ocean's Eleven", year = "2001", rating = "7.7",
                description = "Danny Ocean and his ten accomplices plan to rob three Las Vegas casinos simultaneously."),
            item("tt0317740", listOf("Action", "Crime", "Thriller"), name = "The Italian Job", year = "2003", rating = "7.0",
                description = "After being betrayed and left for dead in Italy, Charlie Croker and his team plan an elaborate gold heist against their former ally."),
            item("tt0454848", listOf("Crime", "Drama", "Mystery", "Thriller"), name = "Inside Man", year = "2006", rating = "7.6",
                description = "A police detective, a bank robber, and a high-power broker enter high-stakes negotiations after the criminal's brilliant heist spirals into a hostage situation."),
            item("tt3890160", listOf("Action", "Crime", "Drama"), name = "Baby Driver", year = "2017", rating = "7.5",
                description = "After being coerced into working for a crime boss, a young getaway driver finds himself taking part in a heist doomed to fail."),
            item("tt0068646", listOf("Crime", "Drama"), name = "The Godfather", year = "1972", rating = "9.2",
                description = "The aging patriarch of an organized crime dynasty transfers control of his clandestine empire to his reluctant son."),
        )
        http.routes[path("movie", "top", "Thriller")] = page(
            item("tt9603212", listOf("Action", "Adventure", "Thriller"), name = "Mission: Impossible - Dead Reckoning Part One", year = "2023", rating = "7.7",
                description = "Ethan Hunt and his IMF team must track down a dangerous weapon before it falls into the wrong hands."),
            item("tt5433140", listOf("Action", "Crime", "Thriller"), name = "Fast X", year = "2023", rating = "5.8",
                description = "Over many missions and against impossible odds, Dom Toretto and his family have outsmarted, out-nerved and outdriven every foe in their path."),
            item("tt0114369", listOf("Crime", "Drama", "Mystery", "Thriller"), name = "Se7en", year = "1995", rating = "8.6",
                description = "Two detectives, a rookie and a veteran, hunt a serial killer who uses the seven deadly sins as his motives."),
            item("tt1392214", listOf("Crime", "Drama", "Mystery", "Thriller"), name = "Prisoners", year = "2013", rating = "8.1",
                description = "When Keller Dover's daughter and her friend go missing, he takes matters into his own hands as the police pursue multiple leads."),
            item("tt0240772", listOf("Crime", "Thriller"), name = "Ocean's Eleven", year = "2001", rating = "7.7",
                description = "Danny Ocean and his ten accomplices plan to rob three Las Vegas casinos simultaneously."),
        )
    }

    @Test fun theFallbackRanksWhatTheFilmIsAboutAbovePopularity() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        heistPages(http)
        val got = engine(http).forTitleResult(heist, emptySet())
        val row = ids(got.items).orEmpty()
        assertEquals(RelatedVia.CONTENT, got.via)
        // Every heist film is in, and above every blockbuster that sits higher in Popular.
        for (h in heistFilms) assertTrue("$h in $row", h in row)
        val lastHeist = heistFilms.maxOf { row.indexOf(it) }
        for (b in blockbusters) {
            val at = row.indexOf(b)
            assertTrue("$b at $at, a heist film at $lastHeist: $row", at < 0 || at > lastHeist)
        }
        // The closest plot leads.
        assertEquals("tt0240772", row.first())
        // A film that only shares Crime and nothing of the story isn't in.
        assertTrue("tt0468569" !in row)
    }

    @Test fun theSameFranchiseComesFirst() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Crime")] = page(
            item("tt0468569", listOf("Action", "Crime", "Drama"), name = "The Dark Knight", year = "2008"),
            item("tt5433140", listOf("Action", "Crime", "Thriller"), name = "Fast X", year = "2023"),
            item("tt0240772", listOf("Crime", "Thriller"), name = "Ocean's Eleven", year = "2001"),
            item("tt10366206", listOf("Action", "Crime", "Thriller"), name = "John Wick: Chapter 4", year = "2023"),
            item("tt2911666", listOf("Action", "Crime", "Thriller"), name = "John Wick", year = "2014"),
        )
        http.routes[path("movie", "top", "Thriller")] = page(
            item("tt9603212", listOf("Action", "Adventure", "Thriller"), name = "Mission: Impossible - Dead Reckoning Part One", year = "2023"),
            item("tt6146586", listOf("Action", "Crime", "Thriller"), name = "John Wick: Chapter 3 - Parabellum", year = "2019"),
        )
        val wick2 = seed(
            "tt4425200", listOf("Action", "Crime", "Thriller"), name = "John Wick: Chapter 2", year = "2017",
            description = "After returning to the criminal underworld to repay a debt, John Wick discovers that a large bounty has been put on his life.",
        )
        val row = ids(engine(http).forTitle(wick2, emptySet())).orEmpty()
        assertEquals(setOf("tt2911666", "tt6146586"), row.take(2).toSet())
        // Closest year first: Parabellum (2 years), John Wick (3), then Chapter 4 (6).
        assertEquals(listOf("tt6146586", "tt2911666", "tt10366206"), row.take(3))
    }

    @Test fun theRequestBudget() = runBlocking<Unit> {
        val crime = page((1..5).map { item("tt10$it", listOf("Crime", "Thriller", "Mystery"), year = "2025") })
        fun routed() = FakeAddonHttp().apply {
            routes[path("movie", "top", "Crime")] = crime
            routes[path("series", "top", "Crime")] = page((1..5).map { item("tt20$it", listOf("Crime", "Thriller"), type = "series") })
        }
        val film = seed("tt900", listOf("Crime", "Thriller", "Mystery"), year = "2025")
        val show = seed("tt901", listOf("Crime", "Thriller", "Mystery"), type = Stremio.TYPE_SERIES, year = "2025")

        // A film: Popular and Featured for three genres, Popular's second page, the year's page.
        val films = routed()
        val e = engine(films)
        e.forTitle(film, emptySet())
        assertEquals(
            setOf(
                path("movie", "top", "Crime"), path("movie", "imdbRating", "Crime"),
                path("movie", "top", "Thriller"), path("movie", "imdbRating", "Thriller"),
                path("movie", "top", "Mystery"), path("movie", "imdbRating", "Mystery"),
                skipPath("movie", "top", "Crime", 5), "/catalog/movie/year/genre=2025.json",
            ),
            films.asked.toSet(),
        )
        assertEquals(8, films.asked.size)
        // A second film with the same genres and year asks nothing new.
        e.forTitle(seed("tt902", listOf("Crime", "Thriller", "Mystery"), year = "2025"), emptySet())
        assertEquals(8, films.asked.size)

        // A series: Popular for two genres, Featured and Popular's second page for the first.
        val series = routed()
        engine(series).forTitle(show, emptySet())
        assertEquals(
            setOf(path("series", "top", "Crime"), path("series", "top", "Thriller"), path("series", "imdbRating", "Crime"), skipPath("series", "top", "Crime", 5)),
            series.asked.toSet(),
        )
        assertEquals(4, series.asked.size)

        // On mobile data: films 3 pages, series 2.
        val meteredFilm = routed()
        engine(meteredFilm).forTitle(film, emptySet(), metered = true)
        assertEquals(setOf(path("movie", "top", "Crime"), path("movie", "top", "Thriller"), path("movie", "imdbRating", "Crime")), meteredFilm.asked.toSet())
        assertEquals(3, meteredFilm.asked.size)
        val meteredShow = routed()
        engine(meteredShow).forTitle(show, emptySet(), metered = true)
        assertEquals(setOf(path("series", "top", "Crime"), path("series", "top", "Thriller")), meteredShow.asked.toSet())
        assertEquals(2, meteredShow.asked.size)
    }

    // ── What makes the fallback's row ──

    @Test fun theAnswerIsReCheckedOnOurSide() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Sci-Fi")] = page(
            item("tt1", listOf("Sci-Fi", "Thriller")),
            // Let through by the loose filter: it shares Action with the seed, but it isn't Sci-Fi.
            item("tt2", listOf("Action", "Comedy")),
            item("tt3", emptyList()), // no genres, one page only
            item("tt4", emptyList()), // no genres, but on both pages
        )
        http.routes[path("movie", "imdbRating", "Sci-Fi")] = page(
            item("tt4", emptyList()),
            item("tt5", listOf("Sci-Fi")),
        )
        val got = engine(http).forTitle(seed("tt100", listOf("Action", "Sci-Fi")), emptySet())
        assertEquals(setOf("tt1", "tt4", "tt5"), ids(got)?.toSet())
        // Sci-Fi only (Action is too broad to ask for): Popular, Featured and Popular's second page.
        assertEquals(
            setOf(path("movie", "top", "Sci-Fi"), path("movie", "imdbRating", "Sci-Fi"), skipPath("movie", "top", "Sci-Fi", 4)),
            http.asked.toSet(),
        )
    }

    @Test fun aKindOfTitleTheSeedIsNotIsDropped() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Sci-Fi")] = page(
            item("tt1", listOf("Animation", "Sci-Fi")),
            item("tt2", listOf("Sci-Fi", "Thriller")),
            item("tt3", listOf("Documentary", "Sci-Fi", "Thriller")),
        )
        http.routes[path("movie", "top", "Thriller")] = page(item("tt4", listOf("Crime", "Thriller")))
        val got = engine(http).forTitle(seed("tt100", listOf("Sci-Fi", "Thriller")), emptySet())
        assertEquals(listOf("tt2", "tt4"), ids(got))

        // An animated seed keeps its cartoons.
        val cartoon = engine(http).forTitle(seed("tt101", listOf("Animation", "Sci-Fi")), emptySet())
        assertTrue("tt1" in ids(cartoon).orEmpty())
    }

    @Test fun aFamilySeedOnlyGetsFamilyTitles() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Family")] = page(
            item("tt1", listOf("Adventure", "Comedy", "Family")),
            item("tt2", listOf("Animation", "Comedy", "Family")), // a cartoon for a live-action seed
        )
        http.routes[path("movie", "top", "Adventure")] = page(
            item("tt3", listOf("Action", "Adventure", "Sci-Fi")),
            item("tt4", listOf("Adventure", "Family", "Fantasy")),
        )
        val got = engine(http).forTitle(seed("tt100", listOf("Adventure", "Comedy", "Family")), emptySet())
        assertEquals(setOf("tt1", "tt4"), ids(got)?.toSet())
        // Family is asked for first, and Comedy (too broad) not at all.
        assertTrue(http.asked.contains(path("movie", "top", "Family")))
        assertFalse(http.asked.any { "Comedy" in it })
    }

    @Test fun theSimilarListKeepsTheKindGuardsToo() = runBlocking<Unit> {
        // A family film's similar list: only family films and cartoons stay.
        val fake = FakeText()
        fake.routes[similarPath("movie", "tt0099785")] = page(
            aiomItem("tt0104431", 772, "Home Alone 2: Lost in New York", "1992", listOf("Comedy", "Family", "Adventure")),
            aiomItem("tt0109686", 9614, "Dumb and Dumber", "1994", listOf("Comedy")),
            aiomItem("tt0107614", 788, "Mrs. Doubtfire", "1993", listOf("Comedy", "Drama", "Family")),
            aiomItem("tt0114709", 862, "Toy Story", "1995", listOf("Animation", "Adventure", "Family", "Comedy")),
            aiomItem("tt0120338", 597, "Titanic", "1997", listOf("Drama", "Romance")),
            aiomItem("tt0106611", 9354, "Dennis the Menace", "1993", listOf("Comedy", "Family")),
            aiomItem("tt0097815", 11153, "National Lampoon's Christmas Vacation", "1989", listOf("Comedy", "Family")),
        )
        val homeAlone = seed("tt0099785", listOf("Comedy", "Family"), name = "Home Alone", year = "1990")
        val got = engine(fake).forTitleResult(homeAlone, emptySet())
        // Toy Story: a cartoon for a live-action film. Dumb and Dumber and Titanic: not family films.
        assertEquals(listOf("tt0104431", "tt0107614", "tt0106611", "tt0097815"), ids(got.items))
        assertEquals(RelatedVia.SIMILAR, got.via)
    }

    @Test fun aSeedNeverComesBackUnderItsOtherId() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Sci-Fi")] = page(
            // Named a little differently from the seeds below, so only the ids can match it.
            item("tt0133093", listOf("Action", "Sci-Fi"), name = "Matrix", year = "1999"),
            item("tt0234215", listOf("Action", "Sci-Fi"), name = "The Matrix Reloaded", year = "2003"),
            item("tt1375666", listOf("Action", "Sci-Fi"), name = "Inception"),
        )
        val e = engine(http)
        val watched = setOf("stremio:movie:tt1375666")
        // A TMDB-keyed seed whose meta knows its IMDb id must not come back as tt0133093.
        val tmdb = seed("tmdb:603", listOf("Science Fiction"), imdbId = "tt0133093", name = "The Matrix", year = "1999")
        assertEquals(listOf("tt0234215"), ids(e.forTitle(tmdb, watched)))
        // A seed whose meta has no IMDb id: the same name and year give it away.
        val bare = seed("tmdb:603", listOf("Science Fiction"), imdbId = null, name = "matrix", year = "1999")
        assertEquals(listOf("tt0234215"), ids(e.forTitle(bare, watched)))

        // An IMDb-keyed seed must not come back as a TMDB-keyed catalog's copy of itself.
        val other = FakeAddonHttp()
        other.routes[path("movie", "top", "Sci-Fi")] = page(
            item("tmdb:603", listOf("Action", "Sci-Fi"), name = "Matrix", year = "1999", imdbId = "tt0133093"),
            item("tt0234215", listOf("Action", "Sci-Fi"), name = "The Matrix Reloaded", year = "2003"),
        )
        val imdb = seed("tt0133093", listOf("Action", "Sci-Fi"), name = "The Matrix", year = "1999")
        assertEquals(listOf("tt0234215"), ids(engine(other).forTitle(imdb, emptySet())))
    }

    @Test fun sharedPeopleCountWhenThePlotIsSilent() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        // Same year and rating for all, so only the people and the place in Popular differ.
        http.routes[path("movie", "top", "Sci-Fi")] = page(
            item("tt1", listOf("Sci-Fi"), year = "2016"),
            item("tt2", listOf("Sci-Fi"), year = "2016", cast = listOf("Amy Adams", "Someone", "Else")),
            item("tt3", listOf("Sci-Fi"), year = "2016", director = listOf("Denis Villeneuve")),
            item("tt4", listOf("Sci-Fi"), year = "2016", director = listOf("Denis Villeneuve"), cast = listOf("Amy Adams")),
        )
        val arrival = seed(
            "tt2543164", listOf("Sci-Fi"), year = "2016",
            director = listOf("Denis Villeneuve"), cast = listOf("Amy Adams", "Jeremy Renner", "Forest Whitaker"),
        )
        val e = engine(http)
        assertEquals(listOf("tt4", "tt3", "tt2", "tt1"), ids(e.forTitle(arrival, emptySet())))
        assertEquals(listOf("tt4", "tt3"), ids(e.forTitle(arrival, emptySet(), limit = 2)))
    }

    @Test fun aSeriesScoresOnItsWriter() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        val s = Stremio.TYPE_SERIES
        http.routes[path(s, "top", "Crime")] = page(
            item("tt1", listOf("Crime", "Drama"), type = s, rating = "9.0"),
            item("tt2", listOf("Crime", "Drama", "Thriller"), type = s, rating = "8.0", writer = listOf("Vince Gilligan")),
        )
        http.routes[path(s, "top", "Thriller")] = page(item("tt3", listOf("Mystery", "Thriller"), type = s, rating = "8.5"))
        val breakingBad = seed("tt0903747", listOf("Crime", "Drama", "Thriller"), type = s, writers = listOf("Vince Gilligan"))
        assertEquals(listOf("tt2", "tt1", "tt3"), ids(engine(http).forTitle(breakingBad, emptySet())))
        // Drama (too broad) is never asked for.
        assertFalse(http.asked.any { "Drama" in it })
    }

    @Test fun twoSharedGenresUnlessThatLeavesTooFew() = runBlocking<Unit> {
        val both = (1..6).map { item("tt$it", listOf("Crime", "Thriller")) }
        val one = (7..9).map { item("tt$it", listOf("Crime", "Drama")) }
        val seed = seed("tt100", listOf("Crime", "Thriller"))

        val plenty = FakeAddonHttp().apply { routes[path("movie", "top", "Crime")] = page(*(both + one).toTypedArray()) }
        assertEquals((1..6).map { "tt$it" }.toSet(), ids(engine(plenty).forTitle(seed, emptySet()))?.toSet())

        val few = FakeAddonHttp().apply { routes[path("movie", "top", "Crime")] = page(*(both.take(2) + one).toTypedArray()) }
        val got = ids(engine(few).forTitle(seed, emptySet())).orEmpty()
        assertEquals(setOf("tt1", "tt2"), got.take(2).toSet())
        assertEquals(setOf("tt7", "tt8", "tt9"), got.drop(2).toSet())
    }

    @Test fun popularInReChecksAndDropsWhatIsExcluded() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        val s = Stremio.TYPE_SERIES
        http.routes[path(s, "top", "Crime")] = page(
            item("tt1", listOf("Crime", "Drama"), type = s),
            item("tt2", listOf("Comedy"), type = s),
            item("tt3", listOf("Crime"), type = s),
            item("tt4", listOf("Crime"), type = s, poster = null),
            item("tt5", listOf("Crime"), type = s, name = "Error loading catalog"),
            item("tt6", listOf("Crime", "Mystery"), type = s),
        )
        val e = engine(http)
        // An episode key is cut to its show.
        val exclude = setOf("stremio:series:tt3:2:5")
        assertEquals(listOf("tt1", "tt6"), ids(e.popularIn(s, "Crime", exclude)))
        assertEquals(listOf("tt1"), ids(e.popularIn(s, "Crime", exclude, limit = 1)))
        // The page is kept for the session.
        assertEquals(1, http.asked.size)
    }

    // ── Failures, cancellation, and what is kept ──

    @Test fun aPageThatFailedGivesNullAndIsAskedAgain() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Sci-Fi")] = page(item("tt1", listOf("Sci-Fi")))
        val e = engine(http)
        val seed = seed("tt100", listOf("Sci-Fi"))

        http.code = 500
        assertNull(e.forTitle(seed, emptySet()))
        assertNull(e.cached(Stremio.key("movie", "tt100")))
        assertNull(e.popularIn(Stremio.TYPE_MOVIE, "Sci-Fi", emptySet()))
        http.code = 200
        http.offline = true
        assertNull(e.forTitle(seed, emptySet()))
        http.offline = false

        val before = http.asked.size
        assertEquals(listOf("tt1"), ids(e.forTitle(seed, emptySet())))
        // Popular, Featured, Popular's second page.
        assertEquals(before + 3, http.asked.size)
    }

    @Test fun cancellationIsPassedOnAndNothingIsCached() = runBlocking<Unit> {
        val stop = AtomicBoolean(true)
        val asked = AtomicInteger()
        val body = page(item("tt1", listOf("Sci-Fi")))
        val e = RelatedEngine(1L, { listOf(cinemeta) }, fetchText = { _: String ->
            asked.incrementAndGet()
            if (stop.get()) throw CancellationException("the page was closed")
            body
        }, dir = null)
        val seed = seed("tt100", listOf("Sci-Fi"))

        val thrown = try {
            e.forTitle(seed, emptySet())
            null
        } catch (c: CancellationException) {
            c
        }
        assertNotNull(thrown)
        assertNull(e.cached(Stremio.key("movie", "tt100")))

        stop.set(false)
        val before = asked.get()
        assertEquals(listOf("tt1"), ids(e.forTitle(seed, emptySet())))
        assertTrue(asked.get() > before)
    }

    @Test fun aPageCancelledInFlightIsFetchedAgain() = runBlocking<Unit> {
        val http = FakeAddonHttp()
        http.routes[path("movie", "top", "Sci-Fi")] = page(item("tt1", listOf("Sci-Fi")))
        val hold = CountDownLatch(1)
        http.hold = hold
        val e = engine(http)
        val seed = seed("tt100", listOf("Sci-Fi"))

        // The page closes while its row is still loading.
        val job = launch(Dispatchers.Default) { e.forTitle(seed, emptySet()) }
        assertTrue(http.entered.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        http.hold = null
        hold.countDown()

        assertNull(e.cached(Stremio.key("movie", "tt100")))
        assertEquals(listOf("tt1"), ids(e.forTitle(seed, emptySet())))
    }

    @Test fun aRowIsKeptOnDiskForADay() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val http = FakeAddonHttp()
            http.routes[path("movie", "top", "Sci-Fi")] = page(
                item("tt1", listOf("Sci-Fi")),
                item("tt2", listOf("Horror", "Sci-Fi")),
            )
            var clock = System.currentTimeMillis()
            val seed = seed("tt100", listOf("Sci-Fi"))
            val key = Stremio.key("movie", "tt100")

            val made = engine(http, dir = dir, now = { clock }).forTitle(seed, emptySet())
            assertEquals(setOf("tt1", "tt2"), ids(made)?.toSet())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            // The next start: nothing in memory, the copy on disk, and no network.
            val asked = http.asked.size
            val next = engine(http, dir = dir, now = { clock }).cached(key)
            assertEquals(ids(made), ids(next))
            assertEquals(made!![1].poster, next!![1].poster)
            assertEquals(made[1].genres, next[1].genres)
            assertEquals(asked, http.asked.size)

            // A day later it is gone.
            clock += 25L * 60 * 60 * 1000
            assertNull(engine(http, dir = dir, now = { clock }).cached(key))
            // So is a row whose addon was removed since.
            assertNull(engine(http, addons = emptyList(), dir = dir).cached(key))

            // An empty row is never written.
            val files = dir.listFiles().orEmpty().size
            assertEquals(emptyList<MetaPreview>(), engine(http, dir = dir).forTitle(seed("tt101", listOf("Western")), emptySet()))
            assertEquals(files, dir.listFiles().orEmpty().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun rowsWrittenBeforeThisFormatNeverComeBack() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val fake = FakeText()
            fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
            val key = Stremio.key("movie", "tt0133093")
            engine(fake, dir = dir).forTitle(matrix, matrixExclude)
            val file = dir.listFiles().orEmpty().single { it.name.endsWith(".json") }
            val saved = JsonParser.parseString(file.readText()).asJsonObject
            assertEquals(3, saved.get("v").asInt)
            assertEquals("SIMILAR", saved.get("via").asString)
            assertEquals(matrixKept, ids(engine(fake, dir = dir).cached(key)))

            // The day-old genre rows of the version before (v1, or no version at all) are ignored.
            saved.addProperty("v", 1)
            file.writeText(saved.toString())
            assertNull(engine(fake, dir = dir).cached(key))
            saved.remove("v")
            file.writeText(saved.toString())
            assertNull(engine(fake, dir = dir).cached(key))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aFallbackRowMadeWhileTheSimilarListFailedIsAskedAgainOnceItIsBack() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val fake = FakeText()
            fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
            fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
            fake.failing = { p -> if ("/aiom.similar/" in p) Trouble.HTTP_500 else null }
            val key = Stremio.key("movie", "tt0133093")
            val first = engine(fake, dir = dir)
            assertEquals(RelatedVia.CONTENT, first.forTitleResult(matrix, matrixExclude).via)
            // While the addon rests, that row is the one to show.
            assertNotNull(first.cached(key))
            // The next start (nothing resting): the similar list is asked again rather than the old row shown.
            fake.failing = { null }
            val next = engine(fake, dir = dir)
            assertNull(next.cached(key))
            assertEquals(matrixKept, ids(next.forTitle(matrix, matrixExclude)))
            assertEquals(matrixKept, ids(next.cached(key)))
            // A profile without a similar list keeps using the fallback's row.
            fake.failing = { p -> if ("/aiom.similar/" in p) Trouble.HTTP_500 else null }
            val plainDir = Files.createTempDirectory("related").toFile()
            try {
                engine(fake, dir = plainDir).forTitle(matrix, matrixExclude)
                assertNotNull(engine(fake, addons = listOf(cinemeta), dir = plainDir).cached(key))
            } finally {
                plainDir.deleteRecursively()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aFallbackRowIsAskedAgainOnceASimilarListIsInstalled() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val fake = FakeText()
            fake.routes[similarPath("movie", "tt0133093")] = matrixSimilar
            fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
            val key = Stremio.key("movie", "tt0133093")
            // Made before AIOMetadata was installed: the genre fallback's row.
            assertEquals(RelatedVia.CONTENT, engine(fake, addons = listOf(cinemeta), dir = dir).forTitleResult(matrix, matrixExclude).via)
            assertNotNull(engine(fake, addons = listOf(cinemeta), dir = dir).cached(key))
            // Installed since: its own list is asked instead of the day-old fallback.
            assertNull(engine(fake, addons = listOf(aiom, cinemeta), dir = dir).cached(key))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aSimilarListThatAnsweredWithNothingUsableDoesNotUndoTheSavedRow() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val fake = FakeText()
            // An obscure title: the similar list has only the seed itself.
            fake.routes[similarPath("movie", "tt0133093")] = page(aiomItem("tt0133093", 603, "The Matrix", "1999", sciFi))
            fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
            val key = Stremio.key("movie", "tt0133093")
            assertEquals(RelatedVia.CONTENT, engine(fake, dir = dir).forTitleResult(matrix, matrixExclude).via)
            // The next start shows it at once: asking the similar list again would only say the same.
            val asked = fake.asked.size
            assertNotNull(engine(fake, dir = dir).cached(key))
            assertEquals(asked, fake.asked.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aRowFromThePublicCinemetaIsKeptForADayToo() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("related").toFile()
        try {
            val http = FakeAddonHttp()
            http.routes["/manifest.json"] = cinemetaJson
            http.routes[path("movie", "top", "Sci-Fi")] = page(item("tt1", listOf("Sci-Fi")), item("tt2", listOf("Sci-Fi")))
            val key = Stremio.key("movie", "tt100")
            val made = engine(http, emptyList(), dir = dir).forTitle(seed("tt100", listOf("Science Fiction")), emptySet())
            assertEquals(setOf("tt1", "tt2"), ids(made)?.toSet())
            // The next start: the copy on disk, though the public Cinemeta is never installed.
            val asked = http.asked.size
            assertEquals(ids(made), ids(engine(http, emptyList(), dir = dir).cached(key)))
            assertEquals(asked, http.asked.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aRowMadeWhileAGenreCatalogRestsIsNotKept() = runBlocking<Unit> {
        val fake = FakeText()
        // The first title: a short similar list, and Cinemeta's genre pages fail (it rests).
        fake.routes[similarPath("movie", "tt0133093")] = page(aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", sciFi))
        fake.failing = { p -> if ("/genre=" in p) Trouble.HTTP_500 else null }
        val e = engine(fake)
        assertTrue(e.forTitleResult(matrix, matrixExclude).items.isNotEmpty())
        // The next one's short list can't be topped up while Cinemeta rests: shown, not kept.
        fake.failing = { null }
        fake.routes[similarPath("movie", "tt0499549")] = page(
            aiomItem("tt11858890", 670292, "The Creator", "2023", sciFi),
            aiomItem("tt0238380", 7299, "Equilibrium", "2002", sciFi),
        )
        val avatar = seed("tt0499549", listOf("Science Fiction"), name = "Avatar", year = "2009")
        val got = e.forTitleResult(avatar, emptySet())
        assertEquals(listOf("tt11858890", "tt0238380"), ids(got.items))
        assertNull(e.cached(Stremio.key("movie", "tt0499549")))
    }

    @Test fun tryAgainAsksAnAddonThatIsResting() = runBlocking<Unit> {
        val fake = FakeText()
        fake.routes[path("movie", "top", "Sci-Fi")] = sciFiPage
        fake.failing = { p -> if ("/aiom.similar/" in p) Trouble.HTTP_500 else null }
        val e = engine(fake)
        assertFalse(e.forTitleResult(matrix, matrixExclude).failed)
        // A seed without genres: only the similar list could answer, and it rests.
        fake.failing = { null }
        fake.routes[similarPath("movie", "tt0499549")] = matrixSimilar
        val avatar = seed("tt0499549", emptyList(), name = "Avatar", year = "2009")
        val before = fake.askedSimilar()
        assertTrue(e.forTitleResult(avatar, emptySet()).failed)
        assertEquals(before, fake.askedSimilar())
        // Try again: it is asked now.
        val again = e.forTitleResult(avatar, emptySet(), retry = true)
        assertFalse(again.failed)
        assertEquals(RelatedVia.SIMILAR, again.via)
        assertEquals(before + 1, fake.askedSimilar())
    }

    // ── Helpers for the rows ──

    @Test fun catalogPagesReadAiometadatasImdbIdAndCountEveryItem() {
        val body = page(
            aiomItem("tt1340138", 87101, "Terminator Genisys", "2015", sciFi, id = "tmdb:87101"),
            "\"not an item\"",
            """{"name":"no id"}""",
        )
        val read = parseCatalogPage(body, "movie")!!
        assertEquals(3, read.rawCount)
        assertEquals(listOf("tmdb:87101"), read.metas.map { it.preview.id })
        assertEquals("tt1340138", read.metas[0].imdbId)
        assertNull(parseCatalogPage("""{"error":"x"}""", "movie"))
        assertNull(parseCatalogPage("[]", "movie"))
    }

    @Test fun excludeCutsEpisodesToTheirTitle() {
        assertEquals(
            setOf(
                "stremio:series:tt0944947", "stremio:series:tmdb:1399", "stremio:movie:tt0133093",
                "stremio:series:kitsu:1", "stremio:movie:tmdb:603",
            ),
            Related.titleKeys(
                listOf(
                    "stremio:series:tt0944947:1:2", "stremio:series:tt0944947:3:4", "stremio:series:tmdb:1399:3:4",
                    "stremio:movie:tt0133093", "stremio:series:kitsu:1:5", "stremio:movie:tmdb:603",
                    "http://iptv.example/movie/1.mp4",
                ),
            ),
        )
    }

    @Test fun transientRowsLookLikeSearchResults() {
        val row = MetaPreview(
            id = "tt1", type = Stremio.TYPE_SERIES, name = "Show", poster = "https://images.example/p.jpg",
            background = null, logo = null, description = null, releaseInfo = "2020", imdbRating = "8.1",
            genres = listOf("Drama"),
        ).toTransientRow(7L, 2)
        assertEquals(-3L, row.id)
        assertEquals(7L, row.playlistId)
        assertEquals(2, row.position)
        assertEquals("Show", row.name)
        assertEquals("", row.groupTitle)
        assertEquals("https://images.example/p.jpg", row.logo)
        assertEquals("stremio:series:tt1", row.url)
        assertEquals(Kind.SERIES, row.kind)
        assertEquals("8.1", row.rating)
    }
}
