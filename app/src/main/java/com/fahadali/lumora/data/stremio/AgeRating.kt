package com.fahadali.lumora.data.stremio

import kotlinx.coroutines.CancellationException

/**
 * What age a film is for, as its country's board says it, from Wikidata (the same open data as [Filmography]). America's rating
 * first, since most films have one, then the others'. Films only: series aren't rated there. A title's addon may have said it already
 * ([Meta.certification], series too): that is read first ([read]), and nothing is asked.
 *
 * What a guide for parents would add (how much violence, nudity, language) is nobody's open data: IMDb has it and lends it to
 * no app. When there is a source for it, it goes beside this ([Rating]).
 */
class AgeRating(private val ask: suspend (url: String, read: (java.io.Reader) -> Unit) -> Unit) {
    /** [age]: not under it (0: for everybody); [mark]: as the board writes it ("R", "PG-13", "FSK 16"). */
    data class Rating(val age: Int, val mark: String)

    /** Null: nobody rated it, or no answer. */
    suspend fun of(imdbId: String): Rating? = try {
        val film = tree("action" to "query", "list" to "search", "srsearch" to "haswbstatement:P345=$imdbId", "srlimit" to "1", "srprop" to "")
            .getAsJsonObject("query")?.getAsJsonArray("search")?.firstOrNull()?.asJsonObject?.get("title")?.asString
        if (film == null) null else {
            val claims = BOARDS.firstNotNullOfOrNull { p ->
                // One property at a time, small answers; the first board that rated it is enough.
                tree("action" to "wbgetclaims", "entity" to film, "property" to p).getAsJsonObject("claims")?.getAsJsonArray(p)
                    ?.mapNotNull { it.asJsonObject.getAsJsonObject("mainsnak")?.getAsJsonObject("datavalue")?.getAsJsonObject("value")?.get("id")?.asString }?.takeIf { it.isNotEmpty() }
            }
            claims?.let { ids ->
                val names = tree("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "labels", "languages" to "en|mul").getAsJsonObject("entities")
                ids.firstNotNullOfOrNull { id ->
                    val l = names?.getAsJsonObject(id)?.getAsJsonObject("labels")
                    read((l?.getAsJsonObject("en") ?: l?.getAsJsonObject("mul"))?.get("value")?.asString)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun tree(vararg what: Pair<String, String>): com.google.gson.JsonObject {
        var out: com.google.gson.JsonObject? = null
        ask("https://www.wikidata.org/w/api.php?format=json&formatversion=2&" + what.joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, "UTF-8") }) {
            out = com.google.gson.JsonParser.parseReader(it).asJsonObject
        }
        return out ?: throw java.io.IOException("no answer")
    }

    companion object {
        /** The boards' properties: MPA, BBFC, FSK, CNC (France), Australia, Eirin (Japan). */
        private val BOARDS = listOf("P1657", "P2629", "P1981", "P2758", "P3156", "P2756")
        private val NUMBER = Regex("(?<!\\d)(\\d{1,2})(?!\\d)")
        private val AMERICAN = mapOf("G" to 0, "PG" to 8, "PG-13" to 13, "R" to 17, "NC-17" to 18, "X" to 18,
            "TV-Y" to 0, "TV-G" to 0, "TV-PG" to 8, "TV-MA" to 17)

        /** A board's label ("R", "PG-13", "FSK 16", "15 certificate", "MA15+") as an age; null: it says none. */
        fun read(label: String?): Rating? {
            val t = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            AMERICAN[t.uppercase()]?.let { return Rating(it, t.uppercase()) }
            val age = NUMBER.find(t)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it <= 21 }
            return when {
                age != null -> Rating(age, t)
                t.equals("U", ignoreCase = true) || t.contains("all ages", ignoreCase = true) -> Rating(0, t)
                else -> null
            }
        }
    }
}
