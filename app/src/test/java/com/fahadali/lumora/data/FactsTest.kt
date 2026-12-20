package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.TitleFactsDao
import com.fahadali.lumora.data.db.TitleFactsEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.StremioClient
import com.fahadali.lumora.data.xtream.XtreamParser
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/** R3-02 (B5): the facts' rules ([Facts]) and the store that keeps them ([FactsStore]). */
class FactsTest {

    // 2026-10-27T00:00Z, the day these fixtures were written.
    private val now = 1_793_059_200_000L

    private fun meta(json: String, type: String): Meta = StremioClient.parseMeta(JsonParser.parseString(json).asJsonObject, type)!!

    /** Cinemeta's Dune (2021), as its meta answers (trimmed). */
    private val dune = """
        {"id":"tt1160419","imdb_id":"tt1160419","type":"movie","name":"Dune","releaseInfo":"2021",
         "genres":["Action","Adventure","Drama"],"description":"Paul Atreides arrives on Arrakis.",
         "runtime":"155 min","imdbRating":"8.0","released":"2021-10-22T00:00:00.000Z",
         "country":"United States, Canada","awards":"Won 6 Oscars. 179 wins & 304 nominations total",
         "cast":["Timothée Chalamet","Rebecca Ferguson","Zendaya"],"director":["Denis Villeneuve"],
         "writer":["Jon Spaihts","Denis Villeneuve","Eric Roth"],
         "app_extras":{"certification":"PG-13"},"videos":[]}
    """

    /** A running series: two seasons out, a special and the third season still to come. */
    private val severance = """
        {"id":"tt11280740","type":"series","name":"Severance","releaseInfo":"2022–","status":"Continuing",
         "genres":["Drama","Mystery","Sci-Fi"],"runtime":"55min","imdbRating":"8.7",
         "videos":[
           {"id":"tt11280740:1:1","title":"Good News About Hell","season":1,"episode":1,"released":"2022-02-18T00:00:00.000Z"},
           {"id":"tt11280740:2:10","title":"Cold Harbor","season":2,"episode":10,"released":"2025-03-21T00:00:00.000Z","rating":"9.4"},
           {"id":"tt11280740:0:1","title":"Behind the scenes","season":0,"episode":1,"released":"2026-12-01T00:00:00.000Z"},
           {"id":"tt11280740:3:1","title":"TBA","season":3,"episode":1,"released":"2027-01-16T00:00:00.000Z","imdbRating":"N/A"}
         ]}
    """

    /** An ended series. */
    private val breakingBad = """
        {"id":"tt0903747","type":"series","name":"Breaking Bad","releaseInfo":"2008–2013","status":"Ended",
         "genres":["Crime","Drama","Thriller"],"runtime":"49min",
         "videos":[
           {"id":"tt0903747:1:1","title":"Pilot","season":1,"episode":1,"released":"2008-01-20T00:00:00.000Z"},
           {"id":"tt0903747:5:16","title":"Felina","season":5,"episode":16,"released":"2013-09-29T00:00:00.000Z","rating":"9.9"}
         ]}
    """

    // ── Years, decades, the poster line ──

    @Test
    fun `release lines give their first and last year`() {
        assertEquals(2016 to null, Facts.years("2016"))
        assertEquals(2016 to 2021, Facts.years("2016-2021"))
        assertEquals(2016 to 2021, Facts.years("2016–2021"))
        assertEquals(2016 to 2021, Facts.years(" 2016 - 2021 "))
        // Still running.
        assertEquals(2016 to null, Facts.years("2016–"))
        assertEquals(2021 to null, Facts.years("2021-"))
        // A date is its year.
        assertEquals(2016 to null, Facts.years("2016-01-05"))
        // A last year before the first is a typo.
        assertEquals(2021 to null, Facts.years("2021–2019"))
        assertEquals(null to null, Facts.years("N/A"))
        assertEquals(null to null, Facts.years(""))
        assertEquals(null to null, Facts.years(null))
        assertEquals(null to null, Facts.years("1066"))
    }

    @Test
    fun `a year is in its decade`() {
        assertEquals(1990, Facts.decade(1994))
        assertEquals(2000, Facts.decade(2000))
        assertEquals(2020, Facts.decade(2029))
        assertNull(Facts.decade(null))
    }

    @Test
    fun `the poster line is the years and the first genre`() {
        val film = TitleFacts(0, "stremio:movie:tt1", year = 2021, genres = listOf("Sci-Fi", "Drama"))
        assertEquals("2021 · Sci-Fi", Facts.line(film))
        assertEquals("2021 · Sci-Fi · Drama", Facts.line(film, genres = 2))
        assertEquals("2021", Facts.line(film, genres = 0))
        assertEquals("2016–2021 · Drama", Facts.line(TitleFacts(0, "u", year = 2016, yearEnd = 2021, genres = listOf("Drama"))))
        // One season, one year.
        assertEquals("2019", Facts.line(TitleFacts(0, "u", year = 2019, yearEnd = 2019)))
        assertEquals("Drama", Facts.line(TitleFacts(0, "u", genres = listOf("Drama"))))
        assertNull(Facts.line(TitleFacts(0, "u")))
        assertNull(Facts.line(null))
    }

    // ── Lists in a column, owners ──

    @Test
    fun `lists are stored between bars and read back`() {
        assertEquals("|Action|SciFi|Drama|", Facts.encodeList(listOf("Action", " Sci|Fi ", "", "action", "  ", "N/A", "Drama")))
        assertEquals(listOf("Action", "SciFi", "Drama"), Facts.decodeList("|Action|SciFi|Drama|"))
        assertNull(Facts.encodeList(emptyList()))
        assertNull(Facts.encodeList(listOf(" ", "|")))
        assertEquals(emptyList<String>(), Facts.decodeList(null))
        assertEquals(emptyList<String>(), Facts.decodeList("||"))
    }

    @Test
    fun `Stremio titles are everyone's, IPTV urls their playlist's`() {
        assertEquals(0L, Facts.ownerOf(5, "stremio:movie:tt1160419"))
        assertEquals(5L, Facts.ownerOf(5, "http://host/movie/u/p/1.mkv"))
        assertEquals(5L, Facts.ownerOf(5, "xtream-series:123"))
    }

    // ── Sources ──

    @Test
    fun `a catalog item gives its year, genres, synopsis, rating and people`() {
        val item = StremioClient.parsePreview(JsonParser.parseString(dune).asJsonObject, "movie")!!
        val f = Facts.fromPreview(item, now)
        assertEquals(0L, f.owner)
        assertEquals("stremio:movie:tt1160419", f.url)
        assertEquals("tt1160419", f.imdbId)
        assertEquals(2021, f.year)
        assertNull(f.yearEnd)
        assertEquals(listOf("Action", "Adventure", "Drama"), f.genres)
        assertEquals("Paul Atreides arrives on Arrakis.", f.description)
        assertEquals("8.0", f.imdbRating)
        // Directors, writers, then the cast, People.norm'd, each once.
        assertEquals(
            listOf("denis villeneuve", "jon spaihts", "eric roth", "timothee chalamet", "rebecca ferguson", "zendaya"),
            f.people,
        )
        assertEquals(Facts.DEPTH_CATALOG, f.depth)
        assertEquals(now, f.updatedAt)
    }

    @Test
    fun `a film's meta gives its runtime, age rating, awards and release`() {
        val f = Facts.fromMeta(meta(dune, "movie"), now)
        assertEquals("stremio:movie:tt1160419", f.url)
        assertEquals(155, f.runtimeMin)
        assertEquals("PG-13", f.certification)
        assertEquals("Won 6 Oscars. 179 wins & 304 nominations total", f.awards)
        assertEquals("United States, Canada", f.country)
        assertEquals(1_634_860_800_000L, f.releasedMs)
        assertNull(f.nextAirMs)
        assertNull(f.lastAirMs)
        assertEquals(Facts.DEPTH_META, f.depth)
    }

    @Test
    fun `a running series says when its next episode airs, specials left out`() {
        val f = Facts.fromMeta(meta(severance, "series"), now)
        assertEquals(2022, f.year)
        assertNull(f.yearEnd)
        assertEquals("Continuing", f.status)
        assertEquals(55, f.runtimeMin)
        // Season 3's first episode, not the special that airs before it.
        assertEquals(1_800_057_600_000L, f.nextAirMs)
        assertEquals(1_742_515_200_000L, f.lastAirMs)
        assertEquals(listOf("Drama", "Mystery", "Sci-Fi"), f.genres)
    }

    @Test
    fun `an ended series has its last year and nothing to come`() {
        val f = Facts.fromMeta(meta(breakingBad, "series"), now)
        assertEquals(2008, f.year)
        assertEquals(2013, f.yearEnd)
        assertEquals("Ended", f.status)
        assertNull(f.nextAirMs)
        assertEquals(1_380_412_800_000L, f.lastAirMs)
        assertEquals("2008–2013 · Crime", Facts.line(f))
    }

    @Test
    fun `a meta without a release line takes the year of its release`() {
        val f = Facts.fromMeta(meta("""{"id":"tt1","type":"movie","name":"X","released":"2019-05-03T00:00:00.000Z"}""", "movie"), now)
        assertEquals(2019, f.year)
    }

    @Test
    fun `episode ratings are read, none when the addon has none`() {
        val videos = meta(severance, "series").videos.associate { it.id to it.rating }
        assertEquals("9.4", videos["tt11280740:2:10"])
        assertNull(videos["tt11280740:3:1"])
        assertNull(videos["tt11280740:1:1"])
        assertEquals("9.9", meta(breakingBad, "series").videos.last().rating)
        // Kept in the copy on disk too.
        val m = meta(severance, "series")
        assertEquals(m, StremioClient.parseMeta(StremioClient.metaJson(m), "series"))
    }

    @Test
    fun `runtimes are read the way providers write them`() {
        assertEquals(59, Facts.runtimeMin("59min"))
        assertEquals(109, Facts.runtimeMin("1h 49m"))
        assertEquals(109, Facts.runtimeMin("1h49min"))
        assertEquals(109, Facts.runtimeMin("109 min"))
        assertEquals(112, Facts.runtimeMin("01:52:00"))
        assertEquals(112, Facts.runtimeMin("1:52"))
        assertEquals(112, Facts.runtimeMin("112"))
        assertEquals(120, Facts.runtimeMin("2h"))
        assertEquals(45, Facts.runtimeMin("45 mins"))
        assertNull(Facts.runtimeMin("0"))
        assertNull(Facts.runtimeMin("about two hours"))
        assertNull(Facts.runtimeMin("99999"))
        assertNull(Facts.runtimeMin(""))
        assertNull(Facts.runtimeMin(null))
    }

    @Test
    fun `an Xtream item gives its plot, genres, year, people and runtime`() {
        val f = Facts.fromXtream(
            playlistId = 7, url = "xtream-series:42", plot = " A family saga. ", genre = "Action, Drama / Sci-Fi & Fantasy",
            releaseDate = "2021-10-22", rating = "7.4", cast = "Anya Taylor-Joy, Bill Camp", director = "Scott Frank",
            duration = "01:52:00", depth = Facts.DEPTH_LIST, now = now,
        )
        assertEquals(7L, f.owner)
        assertEquals("A family saga.", f.description)
        // "&" joins one genre's words, it doesn't separate genres.
        assertEquals(listOf("Action", "Drama", "Sci-Fi & Fantasy"), f.genres)
        assertEquals(2021, f.year)
        assertEquals(1_634_860_800_000L, f.releasedMs)
        assertEquals("7.4", f.imdbRating)
        assertEquals(listOf("scott frank", "anya taylor-joy", "bill camp"), f.people)
        assertEquals(112, f.runtimeMin)
        assertEquals(Facts.DEPTH_LIST, f.depth)
        // A day-first date still has its year; a zero rating is none; a blank plot is none.
        val g = Facts.fromXtream(7, "u", "  ", null, "22/10/2019", "0", null, null, null, Facts.DEPTH_LIST, now)
        assertEquals(2019, g.year)
        assertNull(g.releasedMs)
        assertNull(g.imdbRating)
        assertNull(g.description)
        assertEquals(emptyList<String>(), g.genres)
    }

    @Test
    fun `an Xtream list item's own facts are read, the panels' fillers are not`() {
        val series = """[
            {"num":1,"name":"EN| Severance","series_id":42,"cover":"http://c.jpg","category_id":"3","rating":"8.7",
             "plot":"Mark leads a team.","cast":"Adam Scott, Britt Lower","director":"Ben Stiller",
             "genre":"Drama / Mystery","releaseDate":"2022-02-18","episode_run_time":"55"},
            {"num":2,"name":"Bare","series_id":43,"plot":"","genre":"N/A","releaseDate":"0","cast":null,"year":"null","director":" "}
        ]"""
        val cursor = XtreamParser.StreamCursor(StringReader(series), Kind.SERIES)
        val a = cursor.next()!!
        val b = cursor.next()!!
        assertTrue(a.hasFacts)
        assertEquals("Mark leads a team.", a.plot)
        assertEquals("Drama / Mystery", a.genre)
        assertEquals("2022-02-18", a.releaseDate)
        assertEquals("55", a.duration)
        assertFalse("blank, N/A, 0 and null say nothing", b.hasFacts)
        val f = Facts.fromXtream(7, "xtream-series:42", a.plot, a.genre, a.releaseDate ?: a.year, a.rating, a.cast, a.director, a.duration, Facts.DEPTH_LIST, now)
        assertEquals(listOf("Drama", "Mystery"), f.genres)
        assertEquals(2022, f.year)
        assertEquals(55, f.runtimeMin)
        assertEquals("8.7", f.imdbRating)
        assertEquals(listOf("ben stiller", "adam scott", "britt lower"), f.people)
        assertEquals("2022 · Drama", Facts.line(f))
        // A film from a newer panel's get_vod_streams: the other spellings, and a year alone.
        val film = XtreamParser.StreamCursor(
            StringReader("""[{"stream_id":5,"name":"Dune (2021)","container_extension":"mkv","year":"2021","genre":"Sci-Fi","duration":"02:35:00","release_date":"","description":"Arrakis."}]"""),
            Kind.MOVIE,
        ).next()!!
        assertTrue(film.hasFacts)
        assertEquals("Arrakis.", film.plot)
        val g = Facts.fromXtream(7, "http://h/movie/u/p/5.mkv", film.plot, film.genre, film.releaseDate ?: film.year, film.rating, film.cast, film.director, film.duration, Facts.DEPTH_LIST, now)
        assertEquals(2021, g.year)
        assertEquals(155, g.runtimeMin)
        assertEquals(listOf("Sci-Fi"), g.genres)
    }

    // ── Merging ──

    @Test
    fun `merging never loses a value`() {
        val old = TitleFacts(0, "u", year = 2021, description = "Kept.", genres = listOf("Drama"), depth = Facts.DEPTH_CATALOG, updatedAt = 1)
        val new = TitleFacts(0, "u", imdbRating = "7.0", depth = Facts.DEPTH_CATALOG, updatedAt = 2)
        val m = Facts.merge(old, new)
        assertEquals(2021, m.year)
        assertEquals("Kept.", m.description)
        assertEquals(listOf("Drama"), m.genres)
        assertEquals("7.0", m.imdbRating)
        assertEquals(2L, m.updatedAt)
        assertEquals(new, Facts.merge(null, new))
    }

    @Test
    fun `a catalog page after the meta keeps the meta's values`() {
        val fromMeta = Facts.fromMeta(meta(dune, "movie"), now)
        val catalog = fromMeta.copy(
            description = "A shorter blurb.", genres = listOf("Sci-Fi"), runtimeMin = null,
            depth = Facts.DEPTH_CATALOG, updatedAt = now + 1,
        )
        val m = Facts.merge(fromMeta, catalog)
        assertEquals("Paul Atreides arrives on Arrakis.", m.description)
        assertEquals(listOf("Action", "Adventure", "Drama"), m.genres)
        assertEquals(155, m.runtimeMin)
        assertEquals(Facts.DEPTH_META, m.depth)
        assertEquals(now + 1, m.updatedAt)
        // The other way round, the meta's word wins.
        assertEquals("Paul Atreides arrives on Arrakis.", Facts.merge(catalog, fromMeta.copy(updatedAt = now + 2)).description)
    }

    @Test
    fun `at the same depth the newer value wins`() {
        val old = TitleFacts(0, "u", imdbRating = "7.0", depth = Facts.DEPTH_LIST, updatedAt = 1)
        val new = TitleFacts(0, "u", imdbRating = "7.2", depth = Facts.DEPTH_LIST, updatedAt = 2)
        assertEquals("7.2", Facts.merge(old, new).imdbRating)
    }

    @Test
    fun `an air date that has passed is not kept as the next one`() {
        val old = TitleFacts(0, "u", nextAirMs = 100, lastAirMs = 50, depth = Facts.DEPTH_META, updatedAt = 10)
        val passed = Facts.merge(old, TitleFacts(0, "u", depth = Facts.DEPTH_META, updatedAt = 200))
        assertNull(passed.nextAirMs)
        assertEquals(50L, passed.lastAirMs)
        val ahead = Facts.merge(old, TitleFacts(0, "u", lastAirMs = 40, depth = Facts.DEPTH_META, updatedAt = 90))
        assertEquals(100L, ahead.nextAirMs)
        // The newest air date is the later one.
        assertEquals(50L, ahead.lastAirMs)
    }

    @Test
    fun `facts are the same whenever they were written`() {
        val a = TitleFacts(0, "u", year = 2021, updatedAt = 1)
        assertTrue(Facts.sameFacts(a, a.copy(updatedAt = 99)))
        assertFalse(Facts.sameFacts(a, a.copy(year = 2022)))
        assertFalse(Facts.sameFacts(a, a.copy(depth = Facts.DEPTH_META)))
    }

    @Test
    fun `facts go into the table and come back the same`() {
        val f = Facts.fromMeta(meta(severance, "series"), now)
        val e = Facts.toEntity(f)
        assertEquals("|Drama|Mystery|Sci-Fi|", e.genres)
        assertEquals(f, Facts.fromEntity(e))
        val bare = TitleFacts(3, "http://h/movie/1.mkv")
        assertNull(Facts.toEntity(bare).genres)
        assertNull(Facts.toEntity(bare).people)
        assertEquals(bare, Facts.fromEntity(Facts.toEntity(bare)))
    }

    @Test
    fun `a grid's genres are counted from its genre lists`() {
        val counts = Facts.genreCounts(
            listOf("|Action|Drama|" to 3, "|action|" to 1, "|Drama|" to 2, null to 5, "|Comedy|" to 4, "|Western|" to 0),
        )
        // Drama 5, Action 4 (its more common spelling), Comedy 4: ties A-Z.
        assertEquals(listOf("Drama" to 5, "Action" to 4, "Comedy" to 4), counts)
    }

    // ── The store ──

    private class FakeDao : TitleFactsDao {
        val rows = LinkedHashMap<Pair<Long, String>, TitleFactsEntity>()
        var upserts = 0
        val reads = ArrayList<Pair<Long, Int>>()

        /** When set, [get] reads the row, then waits for it before answering (a slow read). */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun get(owner: Long, url: String): TitleFactsEntity? {
            reads += owner to 1
            val row = rows[owner to url]
            gate?.await()
            return row
        }

        override suspend fun getAll(owner: Long, urls: List<String>): List<TitleFactsEntity> {
            assertTrue("chunks under SQLite's 999 parameters", urls.size <= FactsStore.CHUNK)
            reads += owner to urls.size
            return urls.mapNotNull { rows[owner to it] }
        }

        override suspend fun upsertAll(rows: List<TitleFactsEntity>) {
            assertTrue(rows.size <= FactsStore.CHUNK)
            upserts++
            for (r in rows) this.rows[r.owner to r.url] = r
        }

        override suspend fun prune(before: Long): Int {
            val gone = rows.filterValues { it.updatedAt < before }.keys.toList()
            gone.forEach { rows.remove(it) }
            return gone.size
        }

        override suspend fun deleteOwner(owner: Long): Int {
            val gone = rows.keys.filter { it.first == owner }
            gone.forEach { rows.remove(it) }
            return gone.size
        }
    }

    @Test
    fun `stored facts are peeked from memory and read back by a new store`() = runBlocking {
        val dao = FakeDao()
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val f = Facts.fromMeta(meta(dune, "movie"), now)
        // Asked by any profile: a Stremio title's facts are everyone's.
        assertNull(store.peek(5, f.url))
        store.put(listOf(f))
        assertEquals(f, store.peek(5, f.url))
        assertEquals(f, store.peek(9, f.url))
        val fresh = FactsStore(dao, this, Dispatchers.Unconfined)
        assertNull(fresh.peek(5, f.url))
        assertEquals(f, fresh.get(5, f.url))
        assertEquals(f, fresh.peek(5, f.url))
    }

    @Test
    fun `a catalog put after the meta keeps the meta's synopsis, even from the table`() = runBlocking {
        val dao = FakeDao()
        FactsStore(dao, this, Dispatchers.Unconfined).put(listOf(Facts.fromMeta(meta(dune, "movie"), now)))
        // Another run: memory is empty, the merge reads the table.
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val item = StremioClient.parsePreview(JsonParser.parseString(dune).asJsonObject, "movie")!!
        store.put(listOf(Facts.fromPreview(item.copy(description = "Short."), now + 1)))
        val kept = Facts.fromEntity(dao.rows[0L to "stremio:movie:tt1160419"]!!)
        assertEquals("Paul Atreides arrives on Arrakis.", kept.description)
        assertEquals(155, kept.runtimeMin)
        assertEquals(Facts.DEPTH_META, kept.depth)
    }

    @Test
    fun `a read that ends after a put never brings back the older facts`() = runBlocking {
        val dao = FakeDao()
        val url = "stremio:movie:tt1160419"
        dao.rows[0L to url] = Facts.toEntity(TitleFacts(0, url, year = 2021, updatedAt = 1))
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        // A page reads the title's facts: the table's row is in hand, the answer not back yet...
        val gate = CompletableDeferred<Unit>()
        dao.gate = gate
        val reading = async(start = CoroutineStart.UNDISPATCHED) { store.get(5, url) }
        dao.gate = null
        // ...when its meta arrives and is stored.
        store.put(listOf(TitleFacts(0, url, year = 2021, description = "From the meta.", depth = Facts.DEPTH_META, updatedAt = 2)))
        gate.complete(Unit)
        assertEquals("From the meta.", reading.await()?.description)
        assertEquals("From the meta.", store.peek(5, url)?.description)
        // A catalog page with something new is merged with the meta's facts, not the old row.
        store.put(listOf(TitleFacts(0, url, year = 2021, imdbRating = "8.0", depth = Facts.DEPTH_CATALOG, updatedAt = 3)))
        val kept = Facts.fromEntity(dao.rows[0L to url]!!)
        assertEquals("From the meta.", kept.description)
        assertEquals("8.0", kept.imdbRating)
        assertEquals(Facts.DEPTH_META, kept.depth)
    }

    @Test
    fun `a title read as missing while a put wrote it is not missing`() = runBlocking {
        val dao = FakeDao()
        val url = "xtream-series:9"
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val gate = CompletableDeferred<Unit>()
        dao.gate = gate
        val reading = async(start = CoroutineStart.UNDISPATCHED) { store.get(7, url) }
        dao.gate = null
        store.put(listOf(TitleFacts(7, url, description = "A plot.", depth = Facts.DEPTH_META, updatedAt = 2)))
        gate.complete(Unit)
        assertEquals("A plot.", reading.await()?.description)
        // Not taken for missing: the next put merges with the row instead of replacing it.
        store.put(listOf(TitleFacts(7, url, year = 2019, depth = Facts.DEPTH_LIST, updatedAt = 3)))
        val kept = Facts.fromEntity(dao.rows[7L to url]!!)
        assertEquals("A plot.", kept.description)
        assertEquals(2019, kept.year)
    }

    @Test
    fun `a put that learns nothing writes nothing and announces nothing`() = runBlocking {
        val dao = FakeDao()
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val f = TitleFacts(7, "xtream-series:1", year = 2020, genres = listOf("Drama"), depth = Facts.DEPTH_LIST, updatedAt = 1)
        val heard = async(start = CoroutineStart.UNDISPATCHED) { store.changes.first() }
        store.put(listOf(f, f.copy(description = "Two copies in one put are merged.")))
        assertEquals(setOf("xtream-series:1"), heard.await())
        assertEquals(1, dao.upserts)
        assertEquals("Two copies in one put are merged.", dao.rows[7L to "xtream-series:1"]!!.description)
        // The next refresh says the same: no write.
        store.put(listOf(f.copy(updatedAt = 2)))
        assertEquals(1, dao.upserts)
        // A new store (memory empty) reading the same from the table: no write either.
        FactsStore(dao, this, Dispatchers.Unconfined).put(listOf(f.copy(updatedAt = 3)))
        assertEquals(1, dao.upserts)
    }

    @Test
    fun `many titles are read and written in chunks, by owner`() = runBlocking {
        val dao = FakeDao()
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val iptv = (0 until 1200).map { TitleFacts(7, "http://h/movie/u/p/$it.mkv", year = 2000 + it % 20, depth = Facts.DEPTH_LIST, updatedAt = 1) }
        val stremio = (0 until 30).map { TitleFacts(0, "stremio:movie:tt$it", year = 1990, updatedAt = 1) }
        store.put(iptv + stremio)
        assertEquals(1230, dao.rows.size)
        // 500 + 500 + 230: one transaction each.
        assertEquals(3, dao.upserts)
        val fresh = FactsStore(dao, this, Dispatchers.Unconfined)
        dao.reads.clear()
        val urls = iptv.map { it.url } + stremio.map { it.url } + "http://h/movie/u/p/none.mkv"
        val got = fresh.getAll(7, urls)
        assertEquals(1230, got.size)
        assertEquals(2010, got["http://h/movie/u/p/10.mkv"]?.year)
        assertEquals(1990, got["stremio:movie:tt3"]?.year)
        assertEquals(1201, dao.reads.filter { it.first == 7L }.sumOf { it.second })
        assertEquals(30, dao.reads.filter { it.first == 0L }.sumOf { it.second })
        // In memory now; the title with no facts isn't asked about again.
        dao.reads.clear()
        assertEquals(1230, fresh.getAll(7, urls).size)
        assertNull(fresh.get(7, "http://h/movie/u/p/none.mkv"))
        assertEquals(emptyList<Pair<Long, Int>>(), dao.reads)
    }

    @Test
    fun `warm reads behind and announces what it found`() = runBlocking {
        val dao = FakeDao()
        FactsStore(dao, this, Dispatchers.Unconfined).put(listOf(TitleFacts(7, "xtream-series:5", year = 2001, updatedAt = 1)))
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        val heard = async(start = CoroutineStart.UNDISPATCHED) { store.changes.first() }
        store.warm(7, listOf("xtream-series:5", "xtream-series:6"))
        assertEquals(setOf("xtream-series:5"), heard.await())
        assertNotNull(store.peek(7, "xtream-series:5"))
        assertNull(store.peek(7, "xtream-series:6"))
    }

    @Test
    fun `a deleted playlist's facts go, the Stremio titles' stay`() = runBlocking {
        val dao = FakeDao()
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        store.put(listOf(TitleFacts(7, "xtream-series:1", year = 2001, updatedAt = 1), TitleFacts(0, "stremio:movie:tt1", year = 2002, updatedAt = 1)))
        store.forget(7)
        assertNull(store.peek(7, "xtream-series:1"))
        assertNull(store.get(7, "xtream-series:1"))
        assertEquals(2002, store.get(7, "stremio:movie:tt1")?.year)
        assertEquals(listOf(0L to "stremio:movie:tt1"), dao.rows.keys.toList())
    }

    @Test
    fun `prune runs at most once a day and forgets what it deleted`() = runBlocking {
        val dao = FakeDao()
        val store = FactsStore(dao, this, Dispatchers.Unconfined)
        store.put(listOf(TitleFacts(7, "old", year = 2001, updatedAt = 1)))
        store.prune(FactsStore.KEEP_MS + 10)
        assertTrue(dao.rows.isEmpty())
        assertNull(store.peek(7, "old"))
        // Written again (memory had forgotten it, so the put isn't skipped as "nothing new").
        store.put(listOf(TitleFacts(7, "old", year = 2001, updatedAt = 2)))
        assertEquals(1, dao.rows.size)
        store.prune(FactsStore.KEEP_MS + 20)
        assertEquals("not again the same day", 1, dao.rows.size)
    }
}
