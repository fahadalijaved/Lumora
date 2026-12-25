package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.stremio.Filmography.Companion.orEmpty
import com.fahadali.lumora.data.stremio.Filmography.Companion.text
import com.google.gson.JsonParser
import java.io.Reader
import kotlin.math.abs

/**
 * What goes with a film or show that isn't in English: titles made in the same language, with the same people first. The addons'
 * genre lists are the whole world's favourites, so a Hindi romance got American and Spanish ones (the owner, 2026-12-25: "Chalte
 * Chalte ... giving me suggestions for english and spanish movies"). From Wikidata, as [Filmography]: nothing sent but the title's id.
 */
class SameLanguage(private val ask: suspend (url: String, read: (Reader) -> Unit) -> Unit) {

    class Title(val imdb: String, val name: String, val year: Int?)

    /**
     * Best first, at most [LIMIT] weighed ([light]: half of that, on mobile data). Empty: English, or a language nobody noted: the
     * usual way is right for it. Throws when Wikidata doesn't answer.
     */
    suspend fun like(imdb: String, series: Boolean, light: Boolean = false): List<Title> {
        val self = search("haswbstatement:P345=$imdb", 1).firstOrNull() ?: return emptyList()
        val seed = read(listOf(self))[self] ?: return emptyList()
        // The first one noted is the language it was made in; the others are spoken in it too.
        val language = seed.people[LANGUAGE]?.firstOrNull() ?: return emptyList()
        if (language == ENGLISH) return emptyList()
        val cast = seed.people["P161"].orEmpty().take(TOP_CAST) + seed.people["P725"].orEmpty().take(TOP_CAST)
        val makers = seed.people["P57"].orEmpty()
        val genres = seed.people[GENRE].orEmpty()
        val same = "haswbstatement:$LANGUAGE=$language haswbstatement:P345 haswbstatement:" + (if (series) SHOWS else FILMS).joinToString("|") { "P31=$it" }
        val limit = if (light) LIMIT / 2 else LIMIT
        val people = cast.map { "P161=$it" } + cast.map { "P725=$it" } + makers.map { "P57=$it" }
        val ids = LinkedHashSet<String>()
        if (people.isNotEmpty()) ids += search("$same haswbstatement:" + people.distinct().joinToString("|"), limit)
        if (ids.size < ENOUGH && genres.isNotEmpty()) ids += search("$same haswbstatement:" + genres.joinToString("|") { "$GENRE=$it" }, limit)
        if (ids.size < ENOUGH) ids += search(same, limit)
        ids -= self
        val wanted = ids.take(LIMIT)
        if (wanted.isEmpty()) return emptyList()
        val found = read(wanted)
        val mine = (cast + makers).toSet()
        return wanted.mapIndexedNotNull { i, q ->
            val e = found[q] ?: return@mapIndexedNotNull null
            val id = e.imdb?.takeIf { it.startsWith("tt") && it != imdb } ?: return@mapIndexedNotNull null
            // A dubbed or half foreign one has the language somewhere in its list, not first.
            if (e.people[LANGUAGE]?.firstOrNull() != language || e.kinds.any { it in Filmography.NOT_TITLES || it in NOT_YET }) return@mapIndexedNotNull null
            val shared = listOf("P161", "P725", "P57").flatMap { e.people[it].orEmpty() }.toSet().count { it in mine }
            val alike = e.people[GENRE].orEmpty().any { it in genres }
            val gap = if (e.year != null && seed.year != null) abs(e.year!! - seed.year!!).coerceAtMost(YEARS) else YEARS / 2
            val fame = 1.0 - i.toDouble() / wanted.size
            Title(id, e.name ?: return@mapIndexedNotNull null, e.year) to
                (0.35 * shared.coerceAtMost(3) + (if (alike) 0.25 else 0.0) + 0.45 * fame - 0.45 * gap / YEARS)
        }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.imdb }
    }

    /** The best known first (by how many pages point to them). */
    private suspend fun search(what: String, limit: Int): List<String> {
        var out: com.google.gson.JsonObject? = null
        ask(Filmography.api("action" to "query", "list" to "search", "srsearch" to what, "srsort" to "incoming_links_desc", "srlimit" to "$limit", "srprop" to "")) {
            out = JsonParser.parseReader(it).asJsonObject
        }
        val query = out?.getAsJsonObject("query") ?: throw java.io.IOException("no result")
        return query.getAsJsonArray("search").orEmpty().map { it.asJsonObject.text("title") }
    }

    private suspend fun read(ids: List<String>): Map<String, Filmography.Entity> {
        var out: Map<String, Filmography.Entity> = emptyMap()
        ask(Filmography.api("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "claims|labels", "languages" to "en|mul")) { out = Filmography.entities(it) }
        return out
    }

    companion object {
        private const val LANGUAGE = "P364"
        private const val GENRE = "P136"
        private const val ENGLISH = "Q1860"
        private const val LIMIT = 40
        private const val ENOUGH = 14
        private const val TOP_CAST = 4
        private const val YEARS = 30
        private val FILMS = listOf("Q11424", "Q24869", "Q202866", "Q20650540", "Q29168811")
        private val SHOWS = listOf("Q5398426", "Q1259759", "Q581714", "Q63952888", "Q526877", "Q15416", "Q117467246")
        private val NOT_YET = setOf("Q18011172", "Q18011171", "Q24862")

        private val ENGLISH_FIRST = setOf("united states", "usa", "united states of america", "united kingdom", "uk", "canada", "australia", "ireland", "new zealand")

        /** Made where English is spoken, as its addon says ("United States, India"): nothing to ask. Not said: worth asking. */
        fun surelyEnglish(country: String?): Boolean = country?.substringBefore(',')?.trim()?.lowercase() in ENGLISH_FIRST
    }
}
