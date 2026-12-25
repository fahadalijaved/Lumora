package com.fahadali.lumora.data.stremio

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What [FilmSeries] answered, kept a month in [dir]: a series grows once in years, and Wikidata is asked as little as can be. */
class SeriesShelf(private val dir: File, private val ask: suspend (String) -> List<MetaPreview>?) {

    /** The series of [imdb], itself among them; empty: none, or not known now. [online] false: only what is kept. */
    suspend fun of(imdb: String, online: Boolean): List<MetaPreview> = withContext(Dispatchers.IO) {
        if (!ID.matches(imdb)) return@withContext emptyList()
        val f = File(dir, "$imdb.json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < KEEP_MS
        val kept = if (f.exists()) runCatching { read(f.readText()) }.getOrNull() else null
        if (kept != null && (fresh || !online)) return@withContext kept
        if (!online) return@withContext emptyList()
        val now = ask(imdb) ?: return@withContext kept.orEmpty()
        runCatching {
            dir.mkdirs()
            f.writeText(write(now))
        }
        now
    }

    private fun write(films: List<MetaPreview>) = JsonArray().apply {
        films.forEach { m ->
            add(JsonObject().apply {
                addProperty("id", m.id)
                addProperty("name", m.name)
                addProperty("year", m.releaseInfo)
            })
        }
    }.toString()

    private fun read(text: String): List<MetaPreview> = JsonParser.parseString(text).asJsonArray.map { it.asJsonObject }.map { film(it["id"].asString, it["name"].asString, it["year"].asString) }

    companion object {
        private const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        private val ID = Regex("tt\\d+")

        internal fun film(imdb: String, name: String, year: String) = MetaPreview(
            id = imdb, type = Stremio.TYPE_MOVIE, name = name, poster = "https://images.metahub.space/poster/small/$imdb/img",
            background = null, logo = null, description = null, releaseInfo = year, imdbRating = null, genres = emptyList(), imdbId = imdb,
        )
    }
}
