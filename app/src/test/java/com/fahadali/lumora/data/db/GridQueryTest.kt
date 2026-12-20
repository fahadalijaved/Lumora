package com.fahadali.lumora.data.db

import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.SORT_AZ
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.SORT_YEAR
import com.fahadali.lumora.data.TitleFacts
import com.fahadali.lumora.data.TitleKey
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * The grids' facts queries (R3-02: P31 / P32 / P33) on a real SQLite made from 6.json, running the
 * very SQL text the DAO's @Query annotations hold (GRID_* / FAVORITES_BY_YEAR_SQL / PRUNE_FACTS_SQL
 * in Daos.kt), bound the way Room binds it (each `:name` a `?`, a list one `?` per item), and paged
 * the way Room's paging source wraps it. Plus a timing print on 100k rows (the owner's playlists
 * are that big).
 */
class GridQueryTest {

    private val schemas = File("schemas/com.fahadali.lumora.data.db.LumoraDatabase")
    private lateinit var db: Connection

    @Before
    fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        val s = JsonParser.parseString(File(schemas, "6.json").readText()).asJsonObject.getAsJsonObject("database")
        for (e in s.getAsJsonArray("entities").map { it.asJsonObject }) {
            val table = e.get("tableName").asString
            exec(e.get("createSql").asString.replace("\${TABLE_NAME}", table))
            e.getAsJsonArray("indices")?.forEach { exec(it.asJsonObject.get("createSql").asString.replace("\${TABLE_NAME}", table)) }
        }
        exec("INSERT INTO playlists (id, name, source, channelCount, updatedAt, createdAt, xtreamUser, xtreamPass) VALUES (1, 'My TV', 'http://h/', 0, 0, 0, 'u', 'p')")
        exec("INSERT INTO playlists (id, name, source, channelCount, updatedAt, createdAt) VALUES (2, 'Dad', 'stremio://addons', 0, 0, 0)")
    }

    @After
    fun close() = db.close()

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    /** [sql] as Room runs it: every `:name` outside a string literal is a `?` (a list: one per item). */
    private fun bind(sql: String, args: Map<String, Any?>): Pair<String, List<Any?>> {
        val out = StringBuilder()
        val values = ArrayList<Any?>()
        var i = 0
        while (i < sql.length) {
            val c = sql[i]
            if (c == '\'') {
                var j = i + 1
                while (j < sql.length) {
                    if (sql[j] == '\'' && j + 1 < sql.length && sql[j + 1] == '\'') j += 2
                    else if (sql[j] == '\'') break
                    else j++
                }
                out.append(sql, i, j + 1)
                i = j + 1
                continue
            }
            if (c == ':' && i + 1 < sql.length && (sql[i + 1].isLetter() || sql[i + 1] == '_')) {
                var j = i + 1
                while (j < sql.length && (sql[j].isLetterOrDigit() || sql[j] == '_')) j++
                val name = sql.substring(i + 1, j)
                require(args.containsKey(name)) { "no value for :$name" }
                when (val v = args[name]) {
                    is List<*> -> {
                        out.append(v.joinToString(",") { "?" })
                        values.addAll(v)
                    }
                    is Boolean -> {
                        out.append('?')
                        values += if (v) 1 else 0
                    }
                    else -> {
                        out.append('?')
                        values += v
                    }
                }
                i = j
                continue
            }
            out.append(c)
            i++
        }
        return out.toString() to values
    }

    private fun query(sql: String, args: Map<String, Any?>): List<Map<String, Any?>> {
        val (text, values) = bind(sql, args)
        return db.prepareStatement(text).use { st ->
            values.forEachIndexed { n, v -> st.setObject(n + 1, v) }
            st.executeQuery().use { rs ->
                val md = rs.metaData
                val out = ArrayList<Map<String, Any?>>()
                while (rs.next()) out += (1..md.columnCount).associate { md.getColumnLabel(it) to rs.getObject(it) }
                out
            }
        }
    }

    private fun grid(
        sql: String,
        kind: String = Kind.MOVIE,
        group: String? = null,
        favoritesOnly: Boolean = false,
        hideAdult: Boolean = false,
        sort: Int = SORT_DEFAULT,
        genre: String? = null,
        decade: Int? = null,
        playlistId: Long = 1,
    ) = query(
        sql,
        mapOf(
            "playlistId" to playlistId, "kind" to kind, "group" to group, "favoritesOnly" to favoritesOnly,
            "hideAdult" to hideAdult, "sort" to sort, "genre" to genre, "decade" to decade,
        ),
    )

    private var position = 0

    private fun channel(name: String, url: String, group: String = "Films", kind: String = Kind.MOVIE, playlistId: Long = 1, rating: String? = null, key: String? = TitleKey.of(name)) {
        db.prepareStatement("INSERT INTO channels (playlistId, position, name, groupTitle, url, kind, rating, titleKey) VALUES (?, ?, ?, ?, ?, ?, ?, ?)").use { st ->
            st.setLong(1, playlistId)
            st.setInt(2, position++)
            st.setString(3, name)
            st.setString(4, group)
            st.setString(5, url)
            st.setString(6, kind)
            st.setObject(7, rating)
            st.setObject(8, key)
            st.executeUpdate()
        }
    }

    private fun facts(owner: Long, url: String, year: Int? = null, yearEnd: Int? = null, genres: List<String> = emptyList(), updatedAt: Long = 1) {
        val e = Facts.toEntity(TitleFacts(owner, url, year = year, yearEnd = yearEnd, genres = genres, updatedAt = updatedAt))
        db.prepareStatement("INSERT INTO title_facts (owner, url, year, yearEnd, genres, depth, updatedAt) VALUES (?, ?, ?, ?, ?, ?, ?)").use { st ->
            st.setLong(1, e.owner)
            st.setString(2, e.url)
            st.setObject(3, e.year)
            st.setObject(4, e.yearEnd)
            st.setObject(5, e.genres)
            st.setInt(6, e.depth)
            st.setLong(7, e.updatedAt)
            st.executeUpdate()
        }
    }

    /** "EN| Dune (2021)" and "4K| Dune (2021)" are one title; "Dune (1984)" another; a row from before v6 has no key. */
    private fun dunes() {
        channel("EN| Dune (2021)", "http://h/movie/u/p/1.mkv")
        channel("4K| Dune (2021)", "http://h/movie/u/p/2.mkv", group = "4K")
        channel("Dune (1984)", "http://h/movie/u/p/3.mkv")
        channel("Old Row", "http://h/movie/u/p/4.mkv", key = null)
        facts(1, "http://h/movie/u/p/1.mkv", year = 2021, genres = listOf("Sci-Fi", "Adventure"))
        facts(1, "http://h/movie/u/p/3.mkv", year = 1984, genres = listOf("Sci-Fi"))
    }

    private fun names(rows: List<Map<String, Any?>>) = rows.map { it["name"] }

    @Test
    fun `an All list has one tile per title with its versions`() {
        dunes()
        val rows = grid(GRID_GROUPED_SQL)
        assertEquals(listOf("EN| Dune (2021)", "Dune (1984)", "Old Row"), names(rows))
        assertEquals(listOf(2, 1, 1), rows.map { (it["versions"] as Number).toInt() })
        // The tile is the first version in the list's order, at its place.
        assertEquals(listOf(0, 2, 3), rows.map { (it["primaryPosition"] as Number).toInt() })
        // Ungrouped, every row is its own tile.
        assertEquals(4, grid(GRID_FLAT_SQL).size)
        assertTrue(grid(GRID_FLAT_SQL).all { (it["versions"] as Number).toInt() == 1 })
    }

    @Test
    fun `an All list without filters lists the same without reading the facts`() {
        dunes()
        channel("Arrival (2016)", "http://h/movie/u/p/5.mkv", rating = "7.9")
        channel("4K| Arrival (2016)", "http://h/movie/u/p/6.mkv", group = "4K", rating = "7.9")
        exec("INSERT INTO favorites (playlistId, url, addedAt) VALUES (1, 'http://h/movie/u/p/6.mkv', 9)")
        assertTrue("no facts join", "title_facts" !in GRID_GROUPED_PLAIN_SQL)
        for (sort in listOf(SORT_DEFAULT, SORT_NEWEST, SORT_TOP, SORT_AZ)) {
            for (hideAdult in listOf(false, true)) {
                for (favoritesOnly in listOf(false, true)) {
                    assertEquals(
                        "sort $sort, hide adult $hideAdult, My List $favoritesOnly",
                        grid(GRID_GROUPED_SQL, sort = sort, hideAdult = hideAdult, favoritesOnly = favoritesOnly),
                        grid(GRID_GROUPED_PLAIN_SQL, sort = sort, hideAdult = hideAdult, favoritesOnly = favoritesOnly),
                    )
                }
            }
        }
        assertEquals(listOf(2, 1, 1, 2), grid(GRID_GROUPED_PLAIN_SQL).map { (it["versions"] as Number).toInt() })
    }

    @Test
    fun `a title's versions are looked up by its key, in the list's order`() {
        dunes()
        channel("XXX| Dune (2021)", "http://h/movie/u/p/7.mkv", group = "Adult")
        val args = mapOf("playlistId" to 1L, "kind" to Kind.MOVIE, "titleKey" to TitleKey.of("Dune (2021)"), "hideAdult" to false)
        assertEquals(listOf("EN| Dune (2021)", "4K| Dune (2021)", "XXX| Dune (2021)"), names(query(VERSIONS_SQL, args)))
        assertEquals(listOf("EN| Dune (2021)", "4K| Dune (2021)"), names(query(VERSIONS_SQL, args + ("hideAdult" to true))))
        // Through the title key index, never a walk through the whole playlist in position order.
        val plan = query("EXPLAIN QUERY PLAN $VERSIONS_SQL", args).joinToString { it["detail"].toString() }
        assertTrue(plan, "index_channels_playlistId_kind_titleKey" in plan)
    }

    @Test
    fun `inside one category the other versions don't count`() {
        dunes()
        val rows = grid(GRID_GROUPED_SQL, group = "4K")
        assertEquals(listOf("4K| Dune (2021)"), names(rows))
        assertEquals(1, (rows.single()["versions"] as Number).toInt())
    }

    @Test
    fun `genre and decade filters use the facts`() {
        dunes()
        assertEquals(listOf("EN| Dune (2021)", "Dune (1984)"), names(grid(GRID_FLAT_SQL, genre = "Sci-Fi")))
        // Any case, but only a whole genre.
        assertEquals(listOf("EN| Dune (2021)", "Dune (1984)"), names(grid(GRID_FLAT_SQL, genre = "sci-fi")))
        assertEquals(emptyList<Any?>(), names(grid(GRID_FLAT_SQL, genre = "Sci")))
        assertEquals(listOf("EN| Dune (2021)"), names(grid(GRID_FLAT_SQL, genre = "Adventure")))
        assertEquals(listOf("Dune (1984)"), names(grid(GRID_FLAT_SQL, decade = 1980)))
        assertEquals(emptyList<Any?>(), names(grid(GRID_FLAT_SQL, decade = 1990)))
        assertEquals(listOf("EN| Dune (2021)"), names(grid(GRID_FLAT_SQL, genre = "Sci-Fi", decade = 2020)))
        // Grouped and filtered: the versions that pass, counted.
        val grouped = grid(GRID_GROUPED_SQL, genre = "Sci-Fi")
        assertEquals(listOf("EN| Dune (2021)", "Dune (1984)"), names(grouped))
        assertEquals(listOf(1, 1), grouped.map { (it["versions"] as Number).toInt() })
    }

    @Test
    fun `newest release first, titles without a year last`() {
        channel("No year", "u:a")
        channel("Old", "u:b")
        channel("Running show", "u:c")
        channel("New", "u:d")
        channel("Ended show", "u:e")
        facts(1, "u:b", year = 1999)
        facts(1, "u:c", year = 2016)
        facts(1, "u:d", year = 2024)
        facts(1, "u:e", year = 2016, yearEnd = 2021)
        assertEquals(listOf("New", "Ended show", "Running show", "Old", "No year"), names(grid(GRID_FLAT_SQL, sort = SORT_YEAR)))
        // Without the year sort, the list's own order.
        assertEquals(listOf("No year", "Old", "Running show", "New", "Ended show"), names(grid(GRID_FLAT_SQL, sort = SORT_DEFAULT)))
        assertEquals(listOf("New", "Ended show", "Running show", "Old", "No year"), names(grid(GRID_GROUPED_SQL, sort = SORT_YEAR)))
    }

    @Test
    fun `the other sorts and the list's rules still hold`() {
        channel("B", "u:1", rating = "6.1")
        channel("A", "u:2", rating = "8.4")
        channel("Adult thing", "u:3", group = "XXX Adult", rating = "9.9")
        channel("Live", "u:4", kind = Kind.LIVE)
        assertEquals(listOf("Adult thing", "A", "B"), names(grid(GRID_FLAT_SQL, sort = SORT_TOP)))
        assertEquals(listOf("A", "B"), names(grid(GRID_FLAT_SQL, sort = SORT_TOP, hideAdult = true)))
        exec("INSERT INTO favorites (playlistId, url, addedAt) VALUES (1, 'u:1', 5)")
        val mine = grid(GRID_FLAT_SQL, favoritesOnly = true)
        assertEquals(listOf("B"), names(mine))
        assertEquals(1, (mine.single()["isFavorite"] as Number).toInt())
        assertEquals(listOf("Live"), names(grid(GRID_GROUPED_SQL, kind = Kind.LIVE)))
    }

    @Test
    fun `Stremio titles take the facts every profile shares`() {
        channel("Dune", "stremio:movie:tt1160419", playlistId = 2, key = null)
        channel("Arrival", "stremio:movie:tt2543164", playlistId = 2, key = null)
        facts(0, "stremio:movie:tt1160419", year = 2021, genres = listOf("Sci-Fi"))
        // An IPTV owner's row under the same url is not the Stremio title's.
        facts(2, "stremio:movie:tt2543164", year = 2016, genres = listOf("Sci-Fi"))
        assertEquals(listOf("Dune"), names(grid(GRID_FLAT_SQL, playlistId = 2, genre = "Sci-Fi")))
    }

    @Test
    fun `genres and decades are counted per title`() {
        dunes()
        // The 4K version says what the EN one says (a panel's facts come from one source).
        facts(1, "http://h/movie/u/p/2.mkv", year = 2021, genres = listOf("Sci-Fi", "Adventure"))
        val args = mapOf("playlistId" to 1L, "kind" to Kind.MOVIE, "group" to null, "favoritesOnly" to false, "hideAdult" to false)
        val lists = query(GRID_GENRES_SQL, args).map { it["genres"] as String to (it["count"] as Number).toInt() }
        // The 2021 film's two versions are one title.
        assertEquals(listOf("Sci-Fi" to 2, "Adventure" to 1), Facts.genreCounts(lists))
        val decades = query(GRID_DECADES_SQL, args).map { (it["decade"] as Number).toInt() to (it["count"] as Number).toInt() }
        assertEquals(listOf(2020 to 1, 1980 to 1), decades)
    }

    @Test
    fun `My List by release`() {
        channel("Dune", "stremio:movie:tt1160419", playlistId = 2, key = null)
        channel("Arrival", "stremio:movie:tt2543164", playlistId = 2, key = null)
        channel("Mystery", "stremio:movie:tt0000001", playlistId = 2, key = null)
        // The same title in two catalogs: one card.
        channel("Dune", "stremio:movie:tt1160419", group = "Featured", playlistId = 2, key = null)
        exec("INSERT INTO favorites (playlistId, url, addedAt) VALUES (2, 'stremio:movie:tt1160419', 1), (2, 'stremio:movie:tt2543164', 2), (2, 'stremio:movie:tt0000001', 3)")
        facts(0, "stremio:movie:tt1160419", year = 2021)
        facts(0, "stremio:movie:tt2543164", year = 2016)
        val rows = query(
            FAVORITES_BY_YEAR_SQL,
            mapOf("playlistId" to 2L, "kinds" to listOf(Kind.MOVIE, Kind.SERIES), "query" to "", "hideAdult" to false),
        )
        assertEquals(listOf("Dune", "Arrival", "Mystery"), names(rows))
    }

    @Test
    fun `prune drops only old facts nothing points at`() {
        channel("Listed", "u:listed")
        exec("INSERT INTO watch_progress (url, positionMs, durationMs, updatedAt, playlistId) VALUES ('u:resumed', 60000, 600000, 1, 1)")
        exec("INSERT INTO favorites (playlistId, url, addedAt) VALUES (1, 'u:listed', 1)")
        facts(1, "u:listed", year = 2000, updatedAt = 1)
        facts(1, "u:resumed", year = 2000, updatedAt = 1)
        facts(1, "u:gone", year = 2000, updatedAt = 1)
        facts(1, "u:recent", year = 2000, updatedAt = 500)
        val (text, values) = bind(PRUNE_FACTS_SQL, mapOf("before" to 100L))
        val deleted = db.prepareStatement(text).use { st ->
            values.forEachIndexed { n, v -> st.setObject(n + 1, v) }
            st.executeUpdate()
        }
        assertEquals(1, deleted)
        val left = query("SELECT url FROM title_facts ORDER BY url", emptyMap()).map { it["url"] }
        assertEquals(listOf("u:listed", "u:recent", "u:resumed"), left)
    }

    /** What a Room paging source runs for the first page of a grid: the count, then 60 rows. */
    private fun timePage(label: String, sql: String, args: Map<String, Any?>) {
        val (text, values) = bind(sql, args)
        fun pageRows(q: String, extra: List<Any?>): Int = db.prepareStatement(q).use { st ->
            (values + extra).forEachIndexed { n, v -> st.setObject(n + 1, v) }
            st.executeQuery().use { rs ->
                var n = 0
                while (rs.next()) n++
                n
            }
        }
        val t0 = System.nanoTime()
        val count = db.prepareStatement("SELECT COUNT(*) FROM ($text)").use { st ->
            values.forEachIndexed { n, v -> st.setObject(n + 1, v) }
            st.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }
        val t1 = System.nanoTime()
        pageRows("SELECT * FROM ($text) LIMIT ? OFFSET ?", listOf(60, 0))
        val t2 = System.nanoTime()
        pageRows("SELECT * FROM ($text) LIMIT ? OFFSET ?", listOf(60, count / 2))
        val t3 = System.nanoTime()
        println("GridQueryTest timing, $label: $count tiles; count ${(t1 - t0) / 1_000_000} ms, first page ${(t2 - t1) / 1_000_000} ms, a page half way ${(t3 - t2) / 1_000_000} ms")
    }

    @Test
    fun `timing on 100k rows with facts for half of them`() {
        val genres = listOf("Action", "Drama", "Comedy", "Sci-Fi", "Horror", "Crime", "Animation", "Romance")
        db.autoCommit = false
        db.prepareStatement("INSERT INTO channels (playlistId, position, name, groupTitle, url, kind, titleKey) VALUES (1, ?, ?, ?, ?, 'movie', ?)").use { st ->
            for (i in 0 until 100_000) {
                // Most titles in three versions, every fifth on its own.
                val t = if (i % 5 == 0) i else i / 3
                val year = 1950 + t % 75
                st.setInt(1, (i % 40) * 100_000 + i)
                st.setString(2, "EN| Title $t ($year)")
                st.setString(3, "Group ${i % 40}")
                st.setString(4, "http://h/movie/u/p/$i.mkv")
                st.setString(5, "title $t|$year")
                st.addBatch()
            }
            st.executeBatch()
        }
        db.prepareStatement("INSERT INTO title_facts (owner, url, year, genres, depth, updatedAt) VALUES (1, ?, ?, ?, 1, 1)").use { st ->
            for (i in 0 until 100_000 step 2) {
                val t = if (i % 5 == 0) i else i / 3
                st.setString(1, "http://h/movie/u/p/$i.mkv")
                st.setInt(2, 1950 + t % 75)
                st.setString(3, Facts.encodeList(listOf(genres[i % 8], genres[(i / 8) % 8])))
                st.addBatch()
            }
            st.executeBatch()
        }
        db.commit()
        db.autoCommit = true
        fun args(sort: Int = SORT_DEFAULT, genre: String? = null, decade: Int? = null, group: String? = null) = mapOf(
            "playlistId" to 1L, "kind" to Kind.MOVIE, "group" to group, "favoritesOnly" to false,
            "hideAdult" to true, "sort" to sort, "genre" to genre, "decade" to decade,
        )
        timePage("flat, newest release", GRID_FLAT_SQL, args(sort = SORT_YEAR))
        timePage("flat, genre Drama", GRID_FLAT_SQL, args(genre = "Drama"))
        timePage("flat, 1990s by rating", GRID_FLAT_SQL, args(sort = SORT_TOP, decade = 1990))
        timePage("grouped All movies", GRID_GROUPED_SQL, args())
        timePage("grouped All movies, no facts join (what pageGrid pages without a filter)", GRID_GROUPED_PLAIN_SQL, args())
        timePage("grouped, newest release", GRID_GROUPED_SQL, args(sort = SORT_YEAR))
        timePage("grouped, genre Drama", GRID_GROUPED_SQL, args(genre = "Drama"))
        timePage("grouped, one category", GRID_GROUPED_SQL, args(group = "Group 7"))
        val counts = mapOf("playlistId" to 1L, "kind" to Kind.MOVIE, "group" to null, "favoritesOnly" to false, "hideAdult" to true)
        for ((label, sql) in listOf("genres" to GRID_GENRES_SQL, "decades" to GRID_DECADES_SQL)) {
            val t = System.nanoTime()
            val n = query(sql, counts).size
            println("GridQueryTest timing, $label: $n lists in ${(System.nanoTime() - t) / 1_000_000} ms")
        }
        val tv = System.nanoTime()
        val versions = query(VERSIONS_SQL, mapOf("playlistId" to 1L, "kind" to Kind.MOVIE, "titleKey" to "title 500|${1950 + 500 % 75}", "hideAdult" to true))
        println("GridQueryTest timing, a title's versions: ${versions.size} in ${(System.nanoTime() - tv) / 1_000} µs")
        val grouped = query("SELECT COUNT(*) AS n FROM ($GRID_GROUPED_SQL)", args()).single()["n"]
        assertEquals(46_667, (grouped as Number).toInt())
    }
}
