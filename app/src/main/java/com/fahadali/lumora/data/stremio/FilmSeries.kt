package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.stremio.Filmography.Companion.orEmpty
import com.fahadali.lumora.data.stremio.Filmography.Companion.text
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import java.io.Reader
import java.time.Year

/**
 * The films a film belongs with, in the order they came out ("John Wick" 1 to 4), from Wikidata as [Filmography] is: open data, no
 * account, nothing sent but the film's id. Only what is out: an announced film can't be watched. Short films and TV series are left out.
 */
class FilmSeries(private val ask: suspend (url: String, read: (Reader) -> Unit) -> Unit, private val thisYear: () -> Int = { Year.now().value }) {

    /** With [imdb] itself among them; empty: it stands alone. Null: Wikidata didn't answer (worth asking again another time). */
    suspend fun of(imdb: String): List<MetaPreview>? = try {
        val film = search("haswbstatement:P345=$imdb", 1).firstOrNull()
        val series = film?.let { read(listOf(it))[it] }?.people?.get(SERIES_OF).orEmpty().take(MAX_SERIES)
        val members = series.map { search("haswbstatement:$SERIES_OF=$it haswbstatement:P345", LIMIT) }
        val all = members.flatten().distinct().chunked(LIMIT).fold(HashMap<String, Filmography.Entity>()) { m, ids -> m.apply { putAll(read(ids)) } }
        // A film can be in a trilogy and in a world of twenty: the closest company is the one meant.
        members.map { ids -> inOrder(ids.mapNotNull(all::get)) }.filter { l -> l.size >= 2 && l.any { it.id == imdb } }.minByOrNull { it.size }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun inOrder(films: List<Filmography.Entity>): List<MetaPreview> = films
        .filter { e -> e.kinds.none { it in Filmography.NOT_TITLES || it in Filmography.SERIES || it in NOT_A_FILM_YET } && !e.seasons }
        .filter { e -> e.imdb?.startsWith("tt") == true && e.name != null && (e.year ?: Int.MAX_VALUE) <= thisYear() }
        .distinctBy { it.imdb }
        .sortedBy { it.year }
        .map { SeriesShelf.film(it.imdb!!, it.name!!, it.year.toString()) }

    private suspend fun search(what: String, limit: Int): List<String> {
        var out: com.google.gson.JsonObject? = null
        ask(Filmography.api("action" to "query", "list" to "search", "srsearch" to what, "srlimit" to "$limit", "srprop" to "")) { out = JsonParser.parseReader(it).asJsonObject }
        val query = (out ?: throw java.io.IOException("no answer")).getAsJsonObject("query") ?: throw java.io.IOException("no result")
        return query.getAsJsonArray("search").orEmpty().map { it.asJsonObject.text("title") }
    }

    private suspend fun read(ids: List<String>): Map<String, Filmography.Entity> {
        if (ids.isEmpty()) return emptyMap()
        var out: Map<String, Filmography.Entity> = emptyMap()
        ask(Filmography.api("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "claims|labels", "languages" to "en|mul")) { out = Filmography.entities(it) }
        return out
    }

    private companion object {
        const val SERIES_OF = "P179"
        const val LIMIT = 40
        const val MAX_SERIES = 3
        /** A film project, an unfinished one, a short film. */
        val NOT_A_FILM_YET = setOf("Q18011172", "Q18011171", "Q24862")
    }
}
