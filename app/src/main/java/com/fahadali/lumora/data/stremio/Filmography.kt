package com.fahadali.lumora.data.stremio

import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.CancellationException
import java.io.Reader

/**
 * What a person is in or made, the best known first, from Wikidata (open data, CC0; no account, no key). The addons can't say:
 * their search finds titles by name, so a star's own films hardly came up ("Leonardo DiCaprio" gave documentaries about him,
 * and never Titanic), and one slow addon kept the page empty (the owner's TV, 2026-12-23).
 *
 * Three questions: who is meant, what they are in, and those titles' IMDb ids. Nothing is sent but the name and the ids.
 * [ask] fetches an address and hands its text to the reader; it throws when it can't.
 */
class Filmography(private val ask: suspend (url: String, read: (Reader) -> Unit) -> Unit) {

    /** Null: Wikidata didn't answer, or doesn't know them. [known]: the IMDb id of a title they are in, to tell namesakes apart. */
    suspend fun of(name: String, known: String?): PersonTitles? = try {
        val who = person(name, known) ?: return null
        val ids = titlesOf(who)
        if (ids.isEmpty()) null else read(who, ids)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun tree(url: String): com.google.gson.JsonObject {
        var out: com.google.gson.JsonObject? = null
        ask(url) { out = JsonParser.parseReader(it).asJsonObject }
        return out ?: throw java.io.IOException("no answer")
    }

    /** The person called [name]: film people first; of several, the one who is in [known]. */
    private suspend fun person(name: String, known: String?): String? {
        val found = tree(api("action" to "wbsearchentities", "search" to name, "language" to "en", "uselang" to "en", "type" to "item", "limit" to "7"))
            .getAsJsonArray("search").orEmpty().map { it.asJsonObject }
        val people = found.filter { e -> val d = e.text("description").lowercase(); PEOPLE.any { it in d } }.map { it.text("id") }
        if (people.size > 1 && known != null) people.take(3).forEach { q -> if (search("haswbstatement:P345=$known ${roles(q)}", 1).isNotEmpty()) return q }
        return people.firstOrNull() ?: found.firstOrNull { People.same(it.text("label"), name) }?.text("id")
    }

    private suspend fun titlesOf(who: String): List<String> = search("${roles(who)} haswbstatement:P345", LIMIT)

    /** By how many other pages point to them: the closest thing to fame there is here. */
    private suspend fun search(what: String, limit: Int): List<String> =
        tree(api("action" to "query", "list" to "search", "srsearch" to what, "srsort" to "incoming_links_desc", "srlimit" to "$limit", "srprop" to ""))
            .getAsJsonObject("query")?.getAsJsonArray("search").orEmpty().map { it.asJsonObject.text("title") }

    private fun roles(q: String) = "haswbstatement:" + (ACTED + DIRECTED + WROTE).joinToString("|") { "$it=$q" }

    private suspend fun read(who: String, ids: List<String>): PersonTitles {
        val found = HashMap<String, Entity>()
        ask(api("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "claims|labels", "languages" to "en|mul")) { found += entities(it) }
        class Hit(val e: Entity, val item: MetaPreview)
        val hits = ids.mapNotNull { found[it] }.filter { e -> e.kinds.none { it in NOT_TITLES } }.mapNotNull { e ->
            val imdb = e.imdb?.takeIf { it.startsWith("tt") } ?: return@mapNotNull null
            val name = e.name ?: return@mapNotNull null
            Hit(e, MetaPreview(
                id = imdb, type = if (e.kinds.any { it in SERIES } || e.seasons) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE, name = name,
                poster = "https://images.metahub.space/poster/small/$imdb/img", background = null, logo = null, description = null,
                releaseInfo = e.year?.toString(), imdbRating = null, genres = emptyList(), imdbId = imdb,
            ))
        }.distinctBy { it.item.id }
        fun by(props: List<String>) = hits.filter { h -> props.any { who in h.e.people[it].orEmpty() } }.map { it.item }
        return PersonTitles(directed = by(DIRECTED), written = by(WROTE), starring = by(ACTED), asked = 1, failed = 0, wiki = true)
    }

    internal class Entity {
        var name: String? = null
        var imdb: String? = null
        var year: Int? = null
        var seasons = false
        val kinds = HashSet<String>()
        /** In the answer's order: the first language is the one it was made in. */
        val people = HashMap<String, LinkedHashSet<String>>()
    }

    companion object {
        private const val LIMIT = 40
        private val ACTED = listOf("P161", "P725")
        private val DIRECTED = listOf("P57")
        private val WROTE = listOf("P58")
        private val PEOPLE = listOf("actor", "actress", "director", "comedian", "filmmaker", "producer", "screenwriter", "writer", "singer", "presenter", "model", "wrestler", "rapper", "musician")
        /** Kinds of thing (P31) that are series; seasons (P2437) tell the rest. */
        internal val SERIES = setOf("Q5398426", "Q1259759", "Q581714", "Q63952888", "Q526877", "Q15416", "Q117467246", "Q7725310", "Q21232614", "Q336181")
        /** A game, an episode, a season, a web page: in the answer for their IMDb id, but nothing to open. */
        internal val NOT_TITLES = setOf("Q7889", "Q21191270", "Q3464665", "Q21664088", "Q4167410", "Q1983062")

        internal fun api(vararg what: Pair<String, String>): String =
            "https://www.wikidata.org/w/api.php?format=json&formatversion=2&" + what.joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, "UTF-8") }

        internal fun com.google.gson.JsonArray?.orEmpty(): Iterable<com.google.gson.JsonElement> = this ?: emptyList()
        internal fun com.google.gson.JsonObject.text(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

        /**
         * The few facts wanted out of an answer of several megabytes (forty famous films with everything Wikidata knows about
         * them): read as it streams by, the rest skipped, never held in memory whole. A TV has little of it.
         */
        internal fun entities(from: Reader): Map<String, Entity> {
            val out = HashMap<String, Entity>()
            val r = JsonReader(from)
            r.obj { top ->
                if (top != "entities") r.skipValue() else r.obj { id ->
                    val e = Entity()
                    r.obj { part ->
                        when (part) {
                            "labels" -> r.obj { language -> var v: String? = null; r.obj { k -> if (k == "value") v = r.nextString() else r.skipValue() }; if (language == "en" || e.name == null) e.name = v }
                            "claims" -> r.obj { p -> if (p !in WANTED) r.skipValue() else r.list { claim(r, p, e) } }
                            else -> r.skipValue()
                        }
                    }
                    out[id] = e
                }
            }
            return out
        }

        private val WANTED = setOf("P345", "P31", "P577", "P580", "P2437", "P179", "P136", "P364") + listOf("P161", "P725", "P57", "P58")

        private fun claim(r: JsonReader, p: String, e: Entity) = r.obj { k ->
            if (k != "mainsnak") r.skipValue() else r.obj { s ->
                if (s != "datavalue") r.skipValue() else r.obj { d ->
                    if (d != "value") r.skipValue()
                    else if (r.peek() == JsonToken.STRING) { val v = r.nextString(); if (p == "P345" && e.imdb == null) e.imdb = v }
                    else if (r.peek() != JsonToken.BEGIN_OBJECT) r.skipValue()
                    else r.obj { f ->
                        when {
                            f == "id" && r.peek() == JsonToken.STRING -> { val v = r.nextString(); if (p == "P31") e.kinds += v else e.people.getOrPut(p) { LinkedHashSet() } += v }
                            // "+1999-03-31T00:00:00Z"
                            f == "time" -> { val y = r.nextString().drop(1).take(4).toIntOrNull(); if (y != null && (e.year == null || y < e.year!!)) e.year = y }
                            f == "amount" -> { r.skipValue(); if (p == "P2437") e.seasons = true }
                            else -> r.skipValue()
                        }
                    }
                }
            }
        }

        /** Each name of an object, its value read (or skipped) by [each]; anything else in its place is skipped. */
        private inline fun JsonReader.obj(each: (String) -> Unit) {
            if (peek() != JsonToken.BEGIN_OBJECT) return skipValue()
            beginObject()
            while (hasNext()) each(nextName())
            endObject()
        }

        private inline fun JsonReader.list(each: () -> Unit) {
            if (peek() != JsonToken.BEGIN_ARRAY) return skipValue()
            beginArray()
            while (hasNext()) each()
            endArray()
        }
    }
}
