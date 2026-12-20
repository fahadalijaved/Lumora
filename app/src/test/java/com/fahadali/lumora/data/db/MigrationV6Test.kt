package com.fahadali.lumora.data.db

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Room v5 -> v6 (R3-02) on a real SQLite (sqlite-jdbc): a v5 database made from 5.json, real-looking
 * rows in it, then [LumoraDatabase.SQL_5_6] (the very statements MIGRATION_5_6 runs), and the result
 * checked against 6.json the way Room's TableInfo checks it on open (columns, primary keys,
 * defaults where declared, indices, foreign keys). Room throws "Migration didn't properly handle"
 * on any difference; here it fails first. Also: nothing of v5 changed or went missing.
 */
class MigrationV6Test {

    /** Gradle runs unit tests from the module folder (app/). */
    private val schemas = File("schemas/com.fahadali.lumora.data.db.LumoraDatabase")

    private lateinit var db: Connection

    @Before
    fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("PRAGMA foreign_keys = ON")
    }

    @After
    fun close() = db.close()

    private fun schema(version: Int): JsonObject =
        JsonParser.parseString(File(schemas, "$version.json").readText()).asJsonObject.getAsJsonObject("database")

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun entities(s: JsonObject): List<JsonObject> = s.getAsJsonArray("entities").map { it.asJsonObject }

    private fun JsonObject.text(k: String): String = get(k).asString
    private fun JsonObject.flag(k: String): Boolean = get(k)?.asBoolean ?: false
    private fun JsonObject.strings(k: String): List<String> = getAsJsonArray(k)?.map { it.asString }.orEmpty()
    private fun JsonObject.objects(k: String): List<JsonObject> = getAsJsonArray(k)?.map { it.asJsonObject }.orEmpty()

    /** Every entity's table and indices, then the setup queries, as Room creates a fresh database. */
    private fun create(s: JsonObject) {
        for (e in entities(s)) {
            val table = e.text("tableName")
            exec(e.text("createSql").replace("\${TABLE_NAME}", table))
            for (i in e.objects("indices")) exec(i.text("createSql").replace("\${TABLE_NAME}", table))
        }
        for (q in s.getAsJsonArray("setupQueries")) exec(q.asString)
    }

    private fun rows(sql: String): List<List<Any?>> = db.createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            val n = rs.metaData.columnCount
            val out = ArrayList<List<Any?>>()
            while (rs.next()) out += (1..n).map { rs.getObject(it) }
            out
        }
    }

    /** Rows of [table] as column -> value, in rowid order. */
    private fun rowMaps(table: String): List<Map<String, Any?>> = db.createStatement().use { st ->
        st.executeQuery("SELECT * FROM `$table` ORDER BY rowid").use { rs ->
            val md = rs.metaData
            val out = ArrayList<Map<String, Any?>>()
            while (rs.next()) out += (1..md.columnCount).associate { md.getColumnName(it) to rs.getObject(it) }
            out
        }
    }

    /** SQLite's type affinity rules, as Room's TableInfo reads a column's declared type. */
    private fun affinity(type: String): String {
        val t = type.uppercase()
        return when {
            "INT" in t -> "INTEGER"
            "CHAR" in t || "CLOB" in t || "TEXT" in t -> "TEXT"
            "BLOB" in t || t.isEmpty() -> "BLOB"
            "REAL" in t || "FLOA" in t || "DOUB" in t -> "REAL"
            else -> "NUMERIC"
        }
    }

    /** What the v5 database held: two playlists (an Xtream one, a Stremio profile) and their rows. */
    private fun insertV5Rows() {
        exec(
            "INSERT INTO playlists (id, name, source, userAgent, epgUrl, channelCount, updatedAt, lastError, createdAt, " +
                "xtreamUser, xtreamPass, expiresAt, maxConnections, accountStatus, serverTimezone, epgUpdatedAt, epgOverride) VALUES " +
                "(1, 'My TV', 'http://line.example:8080/', NULL, 'http://line.example:8080/xmltv.php', 3, 1761500000000, NULL, " +
                "1760000000000, 'user', 'pass', 1790000000000, 2, 'Active', 'Europe/London', 1761500000000, NULL)",
        )
        exec(
            "INSERT INTO playlists (id, name, source, channelCount, updatedAt, createdAt) VALUES " +
                "(2, 'Dad', 'stremio://addons', 2, 1761500000000, 1760000000001)",
        )
        exec(
            "INSERT INTO channels (id, playlistId, position, name, groupTitle, logo, tvgId, url, catchupDays, kind, streamId, containerExt, rating, addedAt) VALUES " +
                "(10, 1, 0, 'BBC One HD', 'UK', 'http://l/bbc1.png', 'bbc1.uk', 'http://line.example:8080/user/pass/101.ts', 7, 'live', 101, NULL, NULL, NULL), " +
                "(11, 1, 100000, 'EN| Dune (2021)', 'Movies', 'http://l/dune.jpg', NULL, 'http://line.example:8080/movie/user/pass/202.mkv', NULL, 'movie', 202, 'mkv', '8.0', 1761000000000), " +
                "(12, 1, 200000, 'EN| Severance', 'Series', 'http://l/sev.jpg', NULL, 'xtream-series:303', NULL, 'series', 303, NULL, '8.7', 1761000000000), " +
                "(13, 2, 0, 'Dune', 'Popular', 'https://images.metahub.space/poster/small/tt1160419/img', NULL, 'stremio:movie:tt1160419', NULL, 'movie', NULL, NULL, '8.0', NULL), " +
                "(14, 2, 100000, 'Severance', 'Popular', NULL, NULL, 'stremio:series:tt11280740', NULL, 'series', NULL, NULL, '8.7', NULL)",
        )
        // A row that never said its kind takes the column's default ('live').
        exec("INSERT INTO channels (id, playlistId, position, name, groupTitle, url) VALUES (15, 1, 1, 'Radio 1', 'UK', 'http://line.example:8080/user/pass/104.ts')")
        exec(
            "INSERT INTO favorites (playlistId, url, addedAt) VALUES " +
                "(1, 'http://line.example:8080/movie/user/pass/202.mkv', 1761100000000), (2, 'stremio:series:tt11280740', 1761200000000)",
        )
        exec(
            "INSERT INTO watch_progress (url, positionMs, durationMs, updatedAt, playlistId, title, subtitle, poster, detailsChannelId) VALUES " +
                // An episode, a film, and an Up next row (0:00, no duration).
                "('stremio:series:tt11280740:1:2', 1260000, 3300000, 1761300000000, 2, 'S1 E2', 'Severance · Season 1', 'http://p/1.jpg', 14), " +
                "('http://line.example:8080/movie/user/pass/202.mkv', 2400000, 9300000, 1761310000000, 1, 'Dune', NULL, 'http://l/dune.jpg', NULL), " +
                "('stremio:series:tt11280740:1:3', 0, 0, 1761320000000, 2, 'S1 E3', 'Severance · Season 1', NULL, 14)",
        )
        exec("INSERT INTO recent_channels (playlistId, url, watchedAt) VALUES (1, 'http://line.example:8080/user/pass/101.ts', 1761400000000)")
        exec(
            "INSERT INTO programmes (playlistId, channelKey, startMs, endMs, title, description) VALUES " +
                "(1, 'bbc1.uk', 1761500000000, 1761503600000, 'News', 'The headlines.'), (1, 'bbc1.uk', 1761503600000, 1761507200000, 'EastEnders', NULL)",
        )
    }

    private fun migrate() {
        for (sql in LumoraDatabase.SQL_5_6) exec(sql)
    }

    @Test
    fun `v5 becomes exactly the v6 schema`() {
        create(schema(5))
        insertV5Rows()
        migrate()
        val v6 = schema(6)
        assertEquals(6, v6.get("version").asInt)
        for (e in entities(v6)) {
            val table = e.text("tableName")
            // Columns: name, affinity, NOT NULL, place in the primary key; the default where declared.
            val info = rows("PRAGMA table_info(`$table`)").associateBy { it[1] as String }
            val fields = e.objects("fields")
            assertEquals("$table's columns", fields.map { it.text("columnName") }.toSet(), info.keys)
            val pk = e.getAsJsonObject("primaryKey").strings("columnNames")
            for (f in fields) {
                val name = f.text("columnName")
                val col = info.getValue(name)
                assertEquals("$table.$name affinity", f.text("affinity"), affinity(col[2] as String))
                assertEquals("$table.$name NOT NULL", f.flag("notNull"), (col[3] as Number).toInt() == 1)
                assertEquals("$table.$name primary key position", pk.indexOf(name) + 1, (col[5] as Number).toInt())
                if (f.has("defaultValue")) assertEquals("$table.$name default", f.text("defaultValue"), col[4])
            }
            // Indices made by CREATE INDEX (origin "c"; the primary key's own index is Room's business too, but implicit).
            val indices = rows("PRAGMA index_list(`$table`)").filter { it[3] == "c" }.associateBy { it[1] as String }
            val wanted = e.objects("indices")
            assertEquals("$table's indices", wanted.map { it.text("name") }.toSet(), indices.keys)
            for (i in wanted) {
                val name = i.text("name")
                val cols = rows("PRAGMA index_xinfo(`$name`)").filter { (it[5] as Number).toInt() == 1 }
                assertEquals("$name columns", i.strings("columnNames"), cols.map { it[2] as String })
                assertEquals("$name unique", i.flag("unique"), (indices.getValue(name)[2] as Number).toInt() == 1)
                // No orders declared: every column ascending.
                val orders = i.strings("orders").ifEmpty { cols.map { "ASC" } }
                assertEquals("$name orders", orders, cols.map { if ((it[3] as Number).toInt() == 1) "DESC" else "ASC" })
            }
            // Foreign keys: referenced table, actions, columns in order.
            val fks = rows("PRAGMA foreign_key_list(`$table`)").groupBy { (it[0] as Number).toInt() }.values.map { parts ->
                val ordered = parts.sortedBy { (it[1] as Number).toInt() }
                listOf(ordered[0][2], ordered[0][6], ordered[0][5], ordered.map { it[3] }, ordered.map { it[4] })
            }.toSet()
            val wantedFks = e.objects("foreignKeys").map {
                listOf(it.text("table"), it.text("onDelete"), it.text("onUpdate"), it.strings("columns"), it.strings("referencedColumns"))
            }.toSet()
            assertEquals("$table's foreign keys", wantedFks, fks)
        }
        // No table that 6.json doesn't have.
        val tables = rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").map { it[0] as String }.toSet()
        assertEquals(entities(v6).map { it.text("tableName") }.toSet() + "room_master_table", tables)
    }

    @Test
    fun `the CREATE statements are 6 json's own`() {
        val v6 = schema(6)
        val wanted = HashSet<String>()
        for (e in entities(v6)) {
            val table = e.text("tableName")
            if (table == "title_facts") wanted += e.text("createSql").replace("\${TABLE_NAME}", table)
            for (i in e.objects("indices")) {
                if (table == "title_facts" || i.text("name") == "index_channels_playlistId_kind_titleKey") {
                    wanted += i.text("createSql").replace("\${TABLE_NAME}", table)
                }
            }
        }
        assertEquals(wanted, LumoraDatabase.SQL_5_6.filter { it.startsWith("CREATE") }.toSet())
        // Additive only: nothing dropped, renamed, copied or rewritten.
        for (sql in LumoraDatabase.SQL_5_6) {
            val s = sql.uppercase()
            assertTrue(sql, s.startsWith("CREATE TABLE IF NOT EXISTS") || s.startsWith("CREATE INDEX IF NOT EXISTS") || s.startsWith("ALTER TABLE `CHANNELS` ADD COLUMN"))
        }
    }

    @Test
    fun `nothing of v5 changes or goes missing`() {
        val v5 = schema(5)
        create(v5)
        insertV5Rows()
        val before = entities(v5).associate { it.text("tableName") to rowMaps(it.text("tableName")) }
        val columnsBefore = entities(v5).associate { e ->
            val t = e.text("tableName")
            t to rows("PRAGMA table_info(`$t`)").associate { it[1] as String to listOf(affinity(it[2] as String), it[3], it[4], it[5]) }
        }
        migrate()
        for ((table, rowsBefore) in before) {
            // Every v5 column still there, of the same type, nullness, default and key place.
            val after = rows("PRAGMA table_info(`$table`)").associate { it[1] as String to listOf(affinity(it[2] as String), it[3], it[4], it[5]) }
            for ((col, def) in columnsBefore.getValue(table)) assertEquals("$table.$col", def, after[col])
            // Every row as it was (new columns aside).
            val now = rowMaps(table).map { r -> r.filterKeys { it in columnsBefore.getValue(table) } }
            assertEquals("$table's rows", rowsBefore, now)
            assertTrue("$table kept its rows", now.isNotEmpty())
        }
        // Room writes the new identity hash itself once the migration is done.
        assertEquals(1, rows("SELECT COUNT(*) FROM room_master_table").single().single().let { (it as Number).toInt() })
    }

    @Test
    fun `title_facts takes rows and old channels have no title key yet`() {
        create(schema(5))
        insertV5Rows()
        migrate()
        assertEquals(6, rows("SELECT titleKey FROM channels").size)
        for (r in rows("SELECT titleKey FROM channels")) assertNull(r[0])
        // A new row may have one.
        exec("INSERT INTO channels (playlistId, position, name, groupTitle, url, kind, titleKey) VALUES (1, 300000, '4K| Dune (2021)', '4K', 'http://line.example:8080/movie/user/pass/205.mkv', 'movie', 'dune|2021')")
        assertEquals("dune|2021", rows("SELECT titleKey FROM channels WHERE url LIKE '%205.mkv'").single()[0])
        exec(
            "INSERT INTO title_facts (owner, url, imdbId, year, genres, description, depth, updatedAt) VALUES " +
                "(0, 'stremio:movie:tt1160419', 'tt1160419', 2021, '|Action|Drama|', 'Paul Atreides arrives on Arrakis.', 2, 1761500000000), " +
                // The same url in two owners is two rows: (owner, url) is the key.
                "(1, 'xtream-series:303', NULL, 2022, '|Drama|', NULL, 1, 1761500000000), (9, 'xtream-series:303', NULL, 2019, NULL, NULL, 1, 1761500000000)",
        )
        assertEquals(3, rows("SELECT COUNT(*) FROM title_facts").single().single().let { (it as Number).toInt() })
        val duplicate = runCatching { exec("INSERT INTO title_facts (owner, url, depth, updatedAt) VALUES (1, 'xtream-series:303', 0, 0)") }
        assertTrue("(owner, url) is unique", duplicate.isFailure)
        // No foreign key: owner 0 is no playlist, and a deleted playlist doesn't take the Stremio titles' facts.
        exec("DELETE FROM playlists WHERE id = 1")
        assertEquals(3, rows("SELECT COUNT(*) FROM title_facts").single().single().let { (it as Number).toInt() })
    }
}
