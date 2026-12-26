package com.fahadali.lumora.data.db

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Room v6 -> v7 on a real SQLite: the very statements of MIGRATION_6_7, against what Room itself makes of a fresh v7. */
class MigrationV7Test {
    private lateinit var old: Connection
    private lateinit var fresh: Connection

    @Before fun open() {
        old = DriverManager.getConnection("jdbc:sqlite::memory:").also { create(it, 6) }
        fresh = DriverManager.getConnection("jdbc:sqlite::memory:").also { create(it, 7) }
    }

    @After fun close() {
        old.close()
        fresh.close()
    }

    private fun create(db: Connection, version: Int) {
        val file = File("schemas/com.fahadali.lumora.data.db.LumoraDatabase/$version.json")
        val s = JsonParser.parseString(file.readText()).asJsonObject.getAsJsonObject("database")
        for (e in s.getAsJsonArray("entities").map { it.asJsonObject }) {
            val table = e.get("tableName").asString
            fun run(o: JsonObject) = db.exec(o.get("createSql").asString.replace("\${TABLE_NAME}", table))
            run(e)
            e.getAsJsonArray("indices")?.forEach { run(it.asJsonObject) }
        }
    }

    private fun Connection.exec(sql: String) = createStatement().use { it.execute(sql) }

    private fun Connection.rows(sql: String): List<List<Any?>> = createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            val out = ArrayList<List<Any?>>()
            while (rs.next()) out += (1..rs.metaData.columnCount).map { rs.getObject(it) }
            out
        }
    }

    private val ratings = listOf("8.0", "7.5/10", "10", "", "N/A", " 6.1", "7,5", ".5", "-1", "1e1", "8.", null)

    private fun fill() {
        old.exec("INSERT INTO playlists (id, name, source, channelCount, updatedAt, createdAt) VALUES (1, 'TV', 'http://tv.example/', 0, 1, 1)")
        ratings.forEachIndexed { i, r ->
            old.exec("INSERT INTO channels (id, playlistId, position, name, groupTitle, logo, url, kind, rating, addedAt) VALUES " +
                "(${i + 1}, 1, $i, 'Film $i', 'G${i % 3}', 'l', 'u$i', 'movie', ${r?.let { "'$it'" }}, ${if (i % 4 == 0) "NULL" else (1000 + i % 2).toString()})")
        }
    }

    private fun upgrade() = LumoraDatabase.SQL_6_7.forEach { old.exec(it) }

    @Test fun anUpgradedDatabaseIsAFreshOne() {
        fill()
        upgrade()
        // Name, type, not null, default, key; whatever the order of the columns.
        val columns = "SELECT name, type, \"notnull\", dflt_value, pk FROM pragma_table_info('channels') ORDER BY name"
        assertEquals(fresh.rows(columns), old.rows(columns))
        val names = "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'channels' AND sql IS NOT NULL ORDER BY name"
        assertEquals(fresh.rows(names), old.rows(names))
        for ((n) in fresh.rows(names)) {
            val parts = "SELECT seqno, name, \"desc\" FROM pragma_index_xinfo('$n') WHERE \"key\" = 1 ORDER BY seqno"
            assertEquals("$n", fresh.rows(parts), old.rows(parts))
        }
    }

    @Test fun v8AddsTheHiddenGroupsAndNothingElse() = DriverManager.getConnection("jdbc:sqlite::memory:").use { next ->
        create(next, 8)
        upgrade()
        old.exec(LumoraDatabase.SQL_7_8)
        val tables = "SELECT m.name, t.name, t.type, t.\"notnull\", t.pk FROM sqlite_master m, pragma_table_info(m.name) t " +
            "WHERE m.type = 'table' AND m.name NOT LIKE 'sqlite_%' ORDER BY 1, 2"
        assertEquals(next.rows(tables), old.rows(tables))
    }

    @Test fun nothingIsLostAndEveryScoreIsWhatANewRowGets() {
        fill()
        val all = "SELECT id, playlistId, position, name, groupTitle, logo, url, kind, rating, addedAt FROM channels ORDER BY id"
        val before = old.rows(all)
        upgrade()
        assertEquals(before, old.rows(all))
        old.rows("SELECT score FROM channels ORDER BY id").forEachIndexed { i, (score) ->
            assertEquals("'${ratings[i]}'", scoreOf(ratings[i]), (score as Number?)?.toDouble())
        }
    }

    @Test fun theRowsComeInTheOrderTheyHadAndFromAnIndex() {
        fill()
        val newest = old.rows("SELECT id FROM channels WHERE playlistId = 1 AND kind = 'movie' ORDER BY (addedAt IS NULL), addedAt DESC, position")
        val best = old.rows("SELECT id FROM channels WHERE playlistId = 1 AND kind = 'movie' AND rating IS NOT NULL AND rating != '' ORDER BY CAST(rating AS REAL) DESC, position")
        upgrade()
        val newestNow = "SELECT id FROM channels WHERE playlistId = 1 AND kind = 'movie' ORDER BY addedAt DESC, position"
        val bestNow = "SELECT id FROM channels WHERE playlistId = 1 AND kind = 'movie' AND score IS NOT NULL ORDER BY score DESC, position"
        assertEquals(newest, old.rows(newestNow))
        assertEquals(best, old.rows(bestNow))
        for (q in listOf(newestNow, bestNow)) {
            val plan = old.rows("EXPLAIN QUERY PLAN $q").joinToString { it.last().toString() }
            assertTrue(plan, "INDEX" in plan && "TEMP B-TREE" !in plan)
        }
    }
}
