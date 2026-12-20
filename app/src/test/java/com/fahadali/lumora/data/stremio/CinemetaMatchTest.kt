package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.details.PersonRows
import com.fahadali.lumora.ui.details.QuickLookLine
import com.fahadali.lumora.ui.details.TrailerLabels
import com.fahadali.lumora.ui.details.TrailerTitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
 * R2-07's tests. One file (the batch owns this one test file): CinemetaMatch (B10) first, then
 * the pure parts of the title page pieces: the person sheet's rows (P18), the quick look's words
 * (P23) and the trailer cards' labels (P21).
 */

private const val DAY = 24L * 60 * 60 * 1000
/** 2026-10-25, noon UTC. */
private const val NOW = 1_792_929_600_000L

private fun preview(
    id: String,
    name: String,
    year: String?,
    imdb: String? = null,
    type: String = Stremio.TYPE_MOVIE,
) = MetaPreview(
    id = id, type = type, name = name, poster = null, background = null, logo = null,
    description = null, releaseInfo = year, imdbRating = null, genres = emptyList(), imdbId = imdb,
)

/** Cinemeta's search, answered from a list of (code, body) in turn (the last one repeats). */
private class FakeCinemeta(vararg answers: Pair<Int, String>) {
    private val queue = ArrayDeque(answers.toList())
    val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    @Volatile var failure: IOException? = null
    /** Failures for the first N calls only. */
    @Volatile var failFirst = 0

    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        asked += req.url.toString()
        failure?.let { e ->
            if (failFirst <= 0 || asked.size <= failFirst) throw e
        }
        val (code, body) = synchronized(queue) { if (queue.size > 1) queue.removeFirst() else queue.first() }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()
}

private const val DUNES = """{"metas":[
    {"id":"tt1160419","imdb_id":"tt1160419","type":"movie","name":"Dune","releaseInfo":"2021"},
    {"id":"tt0087182","imdb_id":"tt0087182","type":"movie","name":"Dune","releaseInfo":"1984"},
    {"id":"tt15239678","type":"movie","name":"Dune: Part Two","releaseInfo":"2024"}
]}"""

class CinemetaMatchTest {

    // ── The normaliser ──

    @Test fun `names compare without accents, case, punctuation or a country tag`() {
        assertEquals("amelie", CinemetaMatch.normalise("Amélie"))
        assertEquals("fast and furious", CinemetaMatch.normalise("Fast &amp; Furious"))
        assertEquals(CinemetaMatch.normalise("Fast & Furious"), CinemetaMatch.normalise("Fast and Furious"))
        assertEquals("schindlers list", CinemetaMatch.normalise("Schindler's List"))
        assertEquals(CinemetaMatch.normalise("Schindler’s List"), CinemetaMatch.normalise("Schindlers List"))
        assertEquals("spider man no way home", CinemetaMatch.normalise("Spider-Man: No Way Home"))
        assertEquals("aeon flux", CinemetaMatch.normalise("Æon Flux"))
        assertEquals("the office", CinemetaMatch.normalise("The Office (US)"))
        assertEquals(CinemetaMatch.normalise("WALL·E"), CinemetaMatch.normalise("WALL-E"))
        assertEquals(CinemetaMatch.normalise("Léon: The Professional"), CinemetaMatch.normalise("Leon - The Professional"))
        assertEquals("spaces collapse", CinemetaMatch.normalise("  spaces  collapse "))
        assertEquals("an Arabic title has nothing to compare (no lookup)", "", CinemetaMatch.normalise("الفيلم"))
    }

    // ── The query: no year, no lookup ──

    @Test fun `no year means no lookup`() {
        assertNull(CinemetaMatch.query("Dune", null, 2027))
        assertNull(CinemetaMatch.query("EN: Leo [4K]", null, 2027))
        assertNull("a film named as a year is not a year", CinemetaMatch.query("1917", null, 2027))
        assertNull("a year after next is not a year", CinemetaMatch.query("Dune", 2030, 2027))
        assertNull("nor one before films", CinemetaMatch.query("Dune", 1850, 2027))
        assertNull("nothing left of the name", CinemetaMatch.query("الفيلم (2020)", null, 2027))
    }

    @Test fun `the name's own year, else the one given`() {
        assertEquals(CinemetaMatch.Query("Dune", 2021), CinemetaMatch.query("EN: Dune (2021) [4K]", null, 2027))
        assertEquals(CinemetaMatch.Query("Dune", 2021), CinemetaMatch.query("Dune (2021) [4K] HEVC", 1999, 2027))
        assertEquals(CinemetaMatch.Query("Dune", 2021), CinemetaMatch.query("Dune 2021", null, 2027))
        assertEquals(CinemetaMatch.Query("Dune", 2021), CinemetaMatch.query("Dune", 2021, 2027))
        assertEquals(CinemetaMatch.Query("1917", 2019), CinemetaMatch.query("1917", 2019, 2027))
        assertEquals(CinemetaMatch.Query("The Office", 2005), CinemetaMatch.query("The Office (US)", 2005, 2027))
        // A number in the title stays in it.
        assertEquals(CinemetaMatch.Query("Blade Runner 2049", 2017), CinemetaMatch.query("Blade Runner 2049", 2017, 2027))
        assertEquals(CinemetaMatch.Query("Wonder Woman 1984", 2020), CinemetaMatch.query("Wonder Woman 1984", 2020, 2027))
    }

    @Test fun `next year is the latest a title can have`() {
        assertEquals(2027, CinemetaMatch.maxYear(NOW))
    }

    // ── The pick: one equal name, the year within one ──

    @Test fun `the year may be one off, no more (Amelie is 2001 in one place, 2002 in another)`() {
        val amelie = listOf(preview("tt0211915", "Amélie", "2001", "tt0211915"))
        assertEquals("tt0211915", CinemetaMatch.pick(amelie, CinemetaMatch.Query("Amelie", 2002)))
        assertEquals("tt0211915", CinemetaMatch.pick(amelie, CinemetaMatch.Query("Amélie", 2001)))
        assertEquals("tt0211915", CinemetaMatch.pick(amelie, CinemetaMatch.Query("Amelie", 2000)))
        assertNull(CinemetaMatch.pick(amelie, CinemetaMatch.Query("Amelie", 2003)))
    }

    @Test fun `two titles of the same name a year apart are nobody's`() {
        val two = listOf(preview("tt13287846", "Napoleon", "2023"), preview("tt9000001", "Napoleon", "2022"))
        assertNull(CinemetaMatch.pick(two, CinemetaMatch.Query("Napoleon", 2023)))
        val same = listOf(preview("tt0000001", "Leo", "2023"), preview("tt0000002", "Leo", "2023"))
        assertNull(CinemetaMatch.pick(same, CinemetaMatch.Query("Leo", 2023)))
    }

    @Test fun `the year tells two Dunes apart, and only an equal name counts`() {
        val dunes = CinemetaMatch.parseSearch(DUNES, Stremio.TYPE_MOVIE)!!
        assertEquals("tt1160419", CinemetaMatch.pick(dunes, CinemetaMatch.Query("Dune", 2021)))
        assertEquals("tt0087182", CinemetaMatch.pick(dunes, CinemetaMatch.Query("Dune", 1984)))
        assertNull("Dune: Part Two is not Dune", CinemetaMatch.pick(dunes, CinemetaMatch.Query("Dune", 2024)))
    }

    @Test fun `one title listed twice is one, placeholders and ids that aren't IMDb's are no match`() {
        val twice = listOf(preview("tt1160419", "Dune", "2021"), preview("tmdb:438631", "Dune", "2021", "tt1160419"))
        assertEquals("tt1160419", CinemetaMatch.pick(twice, CinemetaMatch.Query("Dune", 2021)))
        assertNull(CinemetaMatch.pick(listOf(preview("tmdb:438631", "Dune", "2021")), CinemetaMatch.Query("Dune", 2021)))
        assertNull(CinemetaMatch.pick(listOf(preview("error", "Error loading", "2021")), CinemetaMatch.Query("Error loading", 2021)))
    }

    @Test fun `search addresses, keys and answers`() {
        assertEquals("https://v3-cinemeta.strem.io/catalog/movie/top/search=Am%C3%A9lie.json", CinemetaMatch.searchUrl("movie", "Amélie"))
        assertEquals("https://v3-cinemeta.strem.io/catalog/series/top/search=The%20Office.json", CinemetaMatch.searchUrl("series", "The Office"))
        assertEquals("7|series|55", CinemetaMatch.key(7, "series", " 55 "))
        assertEquals(emptyList<MetaPreview>(), CinemetaMatch.parseSearch("""{"metas":[]}""", "movie"))
        assertNull("an error object is no answer", CinemetaMatch.parseSearch("""{"err":"not found"}""", "movie"))
        assertNull(CinemetaMatch.parseSearch("<html>busy</html>", "movie"))
        assertNull(CinemetaMatch.parseSearch("", "movie"))
    }

    // ── The lookup and what is kept ──

    private fun resolve(
        http: OkHttpClient,
        store: MatchStore,
        raw: String,
        year: Int? = null,
        allowed: Boolean = true,
        now: Long = NOW,
        key: String = "1|movie|42",
    ): String? = runBlocking {
        CinemetaMatch.resolve(http, store, key, Stremio.TYPE_MOVIE, raw, year, allowed = { allowed }, now = { now }, retryDelayMs = 0)
    }

    @Test fun `a match is kept, and asked once`() {
        val cinemeta = FakeCinemeta(200 to DUNES)
        val store = MatchStore(null)
        assertEquals("tt1160419", resolve(cinemeta.client, store, "EN: Dune (2021) [4K]"))
        assertEquals("tt1160419", resolve(cinemeta.client, store, "EN: Dune (2021) [4K]"))
        assertEquals(1, cinemeta.asked.size)
        assertTrue(cinemeta.asked.single().endsWith("/catalog/movie/top/search=Dune.json"))
        assertEquals("tt1160419", store.hit("1|movie|42", NOW + 29 * DAY))
        assertNull("a month later it is asked again", store.hit("1|movie|42", NOW + 31 * DAY))
    }

    @Test fun `no match is kept for a week`() {
        val cinemeta = FakeCinemeta(200 to DUNES)
        val store = MatchStore(null)
        assertNull(resolve(cinemeta.client, store, "Dune (2010)"))
        assertNull(resolve(cinemeta.client, store, "Dune (2010)", now = NOW + 6 * DAY))
        assertEquals(1, cinemeta.asked.size)
        assertNull(resolve(cinemeta.client, store, "Dune (2010)", now = NOW + 8 * DAY))
        assertEquals(2, cinemeta.asked.size)
    }

    @Test fun `without a year, a Stremio profile or a name nothing is asked`() {
        val cinemeta = FakeCinemeta(200 to DUNES)
        val store = MatchStore(null)
        assertNull(resolve(cinemeta.client, store, "Dune"))
        assertNull(resolve(cinemeta.client, store, "Dune (2021)", allowed = false))
        assertNull("nothing left of the name", resolve(cinemeta.client, store, "الفيلم", year = 2021))
        assertTrue(cinemeta.asked.isEmpty())
        assertEquals(0, store.size)
    }

    @Test fun `a 5xx is asked once more`() {
        val cinemeta = FakeCinemeta(504 to "{}", 200 to DUNES)
        val store = MatchStore(null)
        assertEquals("tt1160419", resolve(cinemeta.client, store, "Dune", year = 2021))
        assertEquals(2, cinemeta.asked.size)
    }

    @Test fun `a timeout is asked once more`() {
        val cinemeta = FakeCinemeta(200 to DUNES).apply {
            failure = SocketTimeoutException("timeout")
            failFirst = 1
        }
        assertEquals("tt1160419", resolve(cinemeta.client, MatchStore(null), "Dune (2021)"))
        assertEquals(2, cinemeta.asked.size)
    }

    @Test fun `a failure is never kept`() {
        val down = FakeCinemeta(503 to "{}")
        val store = MatchStore(null)
        assertNull(resolve(down.client, store, "Dune (2021)"))
        assertEquals("two 503s: asked twice, then given up", 2, down.asked.size)
        assertEquals(0, store.size)

        val offline = FakeCinemeta(200 to DUNES).apply { failure = IOException("unknown host") }
        assertNull(resolve(offline.client, store, "Dune (2021)"))
        assertEquals("no network is not worth a second try", 1, offline.asked.size)
        assertEquals(0, store.size)

        val notFound = FakeCinemeta(404 to "{}")
        assertNull(resolve(notFound.client, store, "Dune (2021)"))
        assertEquals(1, notFound.asked.size)
        assertEquals(0, store.size)

        val garbled = FakeCinemeta(200 to """{"err":"busy"}""")
        assertNull(resolve(garbled.client, store, "Dune (2021)"))
        assertEquals(0, store.size)

        // Back online: asked again, and kept.
        assertEquals("tt1160419", resolve(FakeCinemeta(200 to DUNES).client, store, "Dune (2021)"))
        assertEquals(1, store.size)
    }

    @Test fun `a cancelled lookup is never kept`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(DUNES.toResponseBody("application/json".toMediaType())).build()
        }).build()
        val store = MatchStore(null)
        val job = launch(Dispatchers.Default) {
            CinemetaMatch.resolve(client, store, "1|movie|9", Stremio.TYPE_MOVIE, "Dune (2021)", null, allowed = { true }, retryDelayMs = 0)
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        release.countDown()
        assertEquals(0, store.size)
    }

    // ── The file ──

    @Test fun `entries live for their time, never from the future`() {
        assertTrue(MatchStore.live(MatchStore.Entry("tt1", NOW), NOW + 29 * DAY))
        assertFalse(MatchStore.live(MatchStore.Entry("tt1", NOW), NOW + 31 * DAY))
        assertTrue(MatchStore.live(MatchStore.Entry(null, NOW), NOW + 6 * DAY))
        assertFalse(MatchStore.live(MatchStore.Entry(null, NOW), NOW + 8 * DAY))
        assertFalse("the clock moved back a lot", MatchStore.live(MatchStore.Entry("tt1", NOW + 2 * DAY), NOW))
    }

    @Test fun `the file is written over (Windows-safe), read back, and expired entries left out`() = runBlocking {
        val dir = Files.createTempDirectory("cinemeta").toFile()
        try {
            val file = File(dir, "cinemeta_match.json")
            val store = MatchStore(file, mapOf("old" to MatchStore.Entry("tt0000009", NOW - 40 * DAY)))
            store.put("1|movie|1", "tt1160419", NOW)
            store.put("1|movie|2", null, NOW)
            assertTrue(file.exists())
            assertFalse("the temp file is moved, not left", File(file.path + ".tmp").exists())
            val back = MatchStore.load(file, NOW + DAY)
            assertEquals("tt1160419", back.hit("1|movie|1", NOW + DAY))
            assertEquals(MatchStore.Entry(null, NOW), back.entry("1|movie|2", NOW + DAY))
            assertNull(back.entry("old", NOW + DAY))
            assertEquals(2, back.size)
            // Unreadable or missing: empty, never a crash.
            file.writeText("{ not json")
            assertEquals(0, MatchStore.load(file, NOW).size)
            assertEquals(0, MatchStore.load(File(dir, "missing.json"), NOW).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `the json keeps ids and dates, and drops what isn't an IMDb id`() {
        val entries = mapOf("a" to MatchStore.Entry("tt1", 5L), "b" to MatchStore.Entry(null, 6L))
        assertEquals(entries, MatchStore.fromJson(MatchStore.toJson(entries)))
        assertEquals(mapOf("c" to MatchStore.Entry(null, 7L)), MatchStore.fromJson("""{"v":1,"m":{"c":{"tt":"nm123","at":7},"d":{"tt":"tt2"}}}"""))
    }
}

/** P18: what the person sheet and More from <director> show. */
class PersonRowsTest {

    private fun titles(
        directed: List<MetaPreview> = emptyList(),
        written: List<MetaPreview> = emptyList(),
        starring: List<MetaPreview> = emptyList(),
        failed: Int = 0,
    ) = PersonTitles(directed, written, starring, asked = 2, failed = failed)

    private val a = preview("tt1", "Arrival", "2016")
    private val b = preview("tt2", "Sicario", "2015")
    private val c = preview("tt3", "Prisoners", "2013")
    private val d = preview("tt4", "Incendies", "2010")
    private val e = preview("tt5", "Enemy", "2013")

    @Test fun `the tapped role first, then directed, written, starring`() {
        assertEquals(listOf(PersonRole.DIRECTOR, PersonRole.WRITER, PersonRole.CAST), PersonRows.order(PersonRole.DIRECTOR))
        assertEquals(listOf(PersonRole.WRITER, PersonRole.DIRECTOR, PersonRole.CAST), PersonRows.order(PersonRole.WRITER))
        assertEquals(listOf(PersonRole.CAST, PersonRole.DIRECTOR, PersonRole.WRITER), PersonRows.order(PersonRole.CAST))
    }

    @Test fun `a title shows once, in the first row that has it, and empty rows go`() {
        val t = titles(directed = listOf(a, b, c), written = listOf(a, d), starring = listOf(e))
        val rows = PersonRows.rows(t, PersonRole.DIRECTOR)
        assertEquals(listOf(PersonRole.DIRECTOR, PersonRole.WRITER, PersonRole.CAST), rows.map { it.role })
        assertEquals(listOf(a, b, c), rows[0].items)
        assertEquals(listOf(d), rows[1].items)
        assertEquals(5, PersonRows.count(rows))

        val asCast = PersonRows.rows(t, PersonRole.CAST)
        assertEquals(listOf(PersonRole.CAST, PersonRole.DIRECTOR, PersonRole.WRITER), asCast.map { it.role })

        // A writer-director's films aren't listed twice: Written goes.
        val villeneuve = PersonRows.rows(titles(directed = listOf(a, b, d), written = listOf(a, d)), PersonRole.DIRECTOR)
        assertEquals(listOf(PersonRole.DIRECTOR), villeneuve.map { it.role })
        assertTrue(PersonRows.rows(titles(), PersonRole.CAST).isEmpty())
    }

    @Test fun `one film from two addons is one poster, and placeholders never show`() {
        val twin = preview("tmdb:329865", "Arrival", "2016", imdb = "tt1")
        val junk = preview("x1", "Error loading", null)
        val rows = PersonRows.rows(titles(directed = listOf(a, junk), starring = listOf(twin)), PersonRole.CAST)
        assertEquals(listOf(PersonRole.CAST), rows.map { it.role })
        assertEquals(listOf(twin), rows.single().items)
    }

    @Test fun `a row holds thirty at most`() {
        val many = (1..45).map { preview("tt$it", "Film $it", "2000") }
        assertEquals(PersonRows.MAX_PER_ROW, PersonRows.rows(titles(starring = many), PersonRole.CAST).single().items.size)
    }

    @Test fun `More from is the films they directed, each once, twenty at most`() {
        assertEquals(listOf(a, b), PersonRows.moreFrom(titles(directed = listOf(a, b, a), written = listOf(d), starring = listOf(e))))
        val many = (1..30).map { preview("tt$it", "Film $it", "2000") }
        assertEquals(PersonRows.MORE_FROM_MAX, PersonRows.moreFrom(titles(directed = many)).size)
        assertTrue(PersonRows.moreFrom(titles(written = listOf(a))).isEmpty())
    }

    @Test fun `initials and names`() {
        assertEquals("DV", PersonRows.initials("Denis Villeneuve"))
        assertEquals("Z", PersonRows.initials("Zendaya"))
        assertEquals("BJ", PersonRows.initials("Bong Joon-ho"))
        assertEquals("JG", PersonRows.initials("Jean-Luc Godard"))
        assertEquals("JA", PersonRows.initials("J.J. Abrams"))
        assertEquals("TC", PersonRows.initials("timothée chalamet"))
        assertEquals("C", PersonRows.initials("50 Cent"))
        assertEquals("?", PersonRows.initials("  "))
        assertEquals("Deirdre O'Connell", PersonRows.clean("  Deirdre   O&apos;Connell "))
    }

    @Test fun `posters are sized from the screen, about 3_3 across, 96 to 136dp`() {
        assertEquals((384 - 48) / 3.3f, PersonRows.tileWidthDp(384, inSheet = true), 0.01f)
        assertEquals((384 - 48) / 3.3f, PersonRows.tileWidthDp(384, inSheet = false), 0.01f)
        assertEquals(PersonRows.MAX_TILE_DP, PersonRows.tileWidthDp(690, inSheet = true), 0.01f)
        assertEquals(PersonRows.MIN_TILE_DP, PersonRows.tileWidthDp(300, inSheet = false), 0.01f)
        assertEquals((450 - 48) / 3.3f, PersonRows.tileWidthDp(450, inSheet = false), 0.01f)
        // Unfolded, the sheet (92% of the screen, 640dp at most) still holds the widest posters.
        assertEquals(PersonRows.MAX_TILE_DP, PersonRows.tileWidthDp(600, inSheet = true), 0.01f)
    }
}

/** P23: the quick look's lines. */
class QuickLookLineTest {

    @Test fun `the year as the addon wrote it`() {
        assertEquals("2021", QuickLookLine.year("2021"))
        assertEquals("2008–2013", QuickLookLine.year(" 2008–2013 "))
        assertEquals("2021", QuickLookLine.year("2021-10-22T00:00:00.000Z"))
        assertNull(QuickLookLine.year("  "))
        assertNull(QuickLookLine.year(null))
    }

    @Test fun `only the parts that are there`() {
        assertEquals("2021 · 2h 35m · ★ 8", QuickLookLine.join("2021", "2h 35m", "★ 8"))
        assertEquals("2021 · ★ 8", QuickLookLine.join("2021", null, "★ 8"))
        assertEquals("", QuickLookLine.join(null, " ", null))
    }

    @Test fun `three genres, decoded, no repeats`() {
        assertEquals(
            listOf("Drama", "Sci-Fi & Fantasy", "Action"),
            QuickLookLine.genres(listOf("Drama", "drama", "Sci-Fi &amp; Fantasy", " ", "Action", "Comedy")),
        )
        assertTrue(QuickLookLine.genres(emptyList()).isEmpty())
    }

    @Test fun `a story worth showing`() {
        assertEquals("A man walks.", QuickLookLine.story("  A  man\n walks. "))
        assertNull(QuickLookLine.story(" \n "))
        assertNull(QuickLookLine.story(null))
    }

    @Test fun `seasons count without the specials`() {
        fun v(season: Int, ep: Int) = Video("x:$season:$ep", "E$ep", season, ep, null, null, null)
        val show = Meta(preview("tt0903747", "Breaking Bad", "2008–2013", type = Stremio.TYPE_SERIES), null, emptyList(), emptyList(),
            listOf(v(0, 1), v(1, 1), v(1, 2), v(2, 1)))
        assertEquals(2, QuickLookLine.seasons(show))
        assertNull(QuickLookLine.seasons(show.copy(videos = listOf(v(0, 1)))))
        assertNull(QuickLookLine.seasons(null))
    }

    @Test fun `a Continue-watching row belongs to the title`() {
        val bb = setOf("tt0903747")
        assertTrue(QuickLookLine.resumes("stremio:series:tt0903747:1:3", 1_000, Stremio.TYPE_SERIES, bb))
        assertTrue("an Up next episode counts", QuickLookLine.resumes("stremio:series:tt0903747:1:4", 0, Stremio.TYPE_SERIES, bb))
        assertTrue(QuickLookLine.resumes("stremio:series:tmdb:1399:2:5", 1_000, Stremio.TYPE_SERIES, setOf("tmdb:1399")))
        assertFalse(QuickLookLine.resumes("stremio:series:tt0944947:1:1", 1_000, Stremio.TYPE_SERIES, bb))
        assertTrue(QuickLookLine.resumes("stremio:movie:tt1160419", 5_000, Stremio.TYPE_MOVIE, setOf("tt1160419")))
        assertFalse("a film is never Up next", QuickLookLine.resumes("stremio:movie:tt1160419", 0, Stremio.TYPE_MOVIE, setOf("tt1160419")))
        assertFalse(QuickLookLine.resumes("stremio:series:tt1160419", 5_000, Stremio.TYPE_MOVIE, setOf("tt1160419")))
        assertFalse(QuickLookLine.resumes("http://iptv/movie/1.mkv", 5_000, Stremio.TYPE_MOVIE, setOf("tt1160419")))
    }
}

/** P21: what a trailer card says. */
class TrailerLabelsTest {

    @Test fun `the film's own name comes off YouTube's title`() {
        assertEquals("Official Trailer 3", TrailerLabels.clean("Dune: Part Two | Official Trailer 3", "Dune: Part Two"))
        assertEquals("Official Trailer", TrailerLabels.clean("Inception (2010) - Official Trailer", "Inception"))
        assertEquals("Official Trailer", TrailerLabels.clean("Official Trailer - Inception", "Inception"))
        assertEquals("Official Trailer", TrailerLabels.clean("INCEPTION Official Trailer", "Inception"))
        assertEquals("Trailer", TrailerLabels.clean("Fast &amp; Furious - Trailer", "Fast & Furious"))
        assertEquals("Official Teaser", TrailerLabels.clean("Official Teaser", "Dune"))
    }

    @Test fun `nothing left is no label, and a number after the name stays`() {
        assertNull(TrailerLabels.clean("Inception", "Inception"))
        assertNull(TrailerLabels.clean(null, "Inception"))
        assertNull(TrailerLabels.clean("   ", "Inception"))
        assertEquals("Dune 2 Official Trailer", TrailerLabels.clean("Dune 2 Official Trailer", "Dune"))
        assertEquals("Official Teaser", TrailerLabels.clean("Official Teaser", null))
    }

    @Test fun `oEmbed's title, and only the video id goes to YouTube`() {
        assertEquals("Official Teaser", TrailerLabels.parseOembed("""{"title":" Official Teaser ","author_name":"Warner Bros."}"""))
        assertNull(TrailerLabels.parseOembed("""{"error":"Not Found"}"""))
        assertNull(TrailerLabels.parseOembed("Not Found"))
        assertNull(TrailerLabels.parseOembed(null))
        assertEquals(
            "https://www.youtube.com/oembed?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3DYoHD9XEInc0&format=json",
            TrailerTitles.oembedUrl(" YoHD9XEInc0 "),
        )
    }
}
