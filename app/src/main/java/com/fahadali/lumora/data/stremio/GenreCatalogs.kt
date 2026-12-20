package com.fahadali.lumora.data.stremio

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Genres the way the user's own addons know them (Cinemeta by default): which catalogs can be asked
 * for one genre, and under which spelling.
 *
 * The spelling matters more than it looks. Cinemeta's `top` and `imdbRating` catalogs take a genre
 * extra from a fixed list (19 for films, 22 for series: "Sci-Fi", never "Science Fiction"), and a
 * name that is NOT on that list isn't refused: it silently answers the unfiltered Popular list, so a
 * "Science Fiction" row would have been full of whatever is popular this week. Callers therefore
 * only ever ask for a genre that [match] returned.
 *
 * Nothing here is hard-wired to Cinemeta's address: the catalogs come from the installed addons'
 * own manifests. Cinemeta is only put first when it is installed.
 */
object GenreCatalogs {

    /** A catalog that can be asked for one genre; [options] are the names it accepts, in its own spelling. */
    data class Source(val addon: Addon, val catalog: CatalogDef, val options: List<String>)

    /** Cinemeta's manifest id: its genre catalogs come first when it is installed. */
    const val CINEMETA_ID = "com.linvo.cinemeta"

    /**
     * Every catalog of [type] that can be asked for one genre, in the order to ask them: Cinemeta
     * first (`top`, then `imdbRating`), then the other addons in the user's order. A catalog whose
     * genre is required, or that requires anything else (Cinemeta's "New" needs a year), is left
     * out, and so is an addon installed before its raw manifest was kept (its genre list is unknown).
     */
    fun sources(addons: List<Addon>, type: String): List<Source> {
        val ordered = addons.filter { it.manifest.id == CINEMETA_ID } + addons.filter { it.manifest.id != CINEMETA_ID }
        val out = ArrayList<Source>()
        for (a in ordered) {
            val raw = a.rawManifest ?: continue
            val known = rawCatalogs(raw)
            if (known.isEmpty()) continue
            val mine = ArrayList<Source>()
            for (c in a.manifest.catalogs) {
                if (c.type != type) continue
                val r = known[catalogKey(c.type, c.id)] ?: continue
                if (r.anyRequired || r.options.isEmpty()) continue
                // One entry per catalog, even if a manifest lists the same one twice.
                if (mine.any { it.catalog.id == c.id }) continue
                mine += Source(a, c, r.options)
            }
            // Stable: within one addon, the catalogs keep the manifest's order after these two.
            out += mine.sortedBy { s -> CATALOG_ORDER.indexOf(s.catalog.id).let { if (it < 0) CATALOG_ORDER.size else it } }
        }
        return out
    }

    /**
     * Every catalog of [type] that lists one year's titles: its only required extra is "genre" and
     * every option it offers is a 4-digit year (Cinemeta's "New" catalogs, `year`). Same order as
     * [sources] (Cinemeta first, then the user's order); [Source.options] are the years in the
     * manifest's own spelling. Never part of [sources]: a required extra can't be browsed bare.
     */
    fun yearSources(addons: List<Addon>, type: String): List<Source> {
        val ordered = addons.filter { it.manifest.id == CINEMETA_ID } + addons.filter { it.manifest.id != CINEMETA_ID }
        val out = ArrayList<Source>()
        for (a in ordered) {
            val raw = a.rawManifest ?: continue
            val known = rawCatalogs(raw)
            if (known.isEmpty()) continue
            for (c in a.manifest.catalogs) {
                if (c.type != type) continue
                val r = known[catalogKey(c.type, c.id)] ?: continue
                if (r.required != ONLY_GENRE || r.options.isEmpty() || !r.options.all { YEAR.matches(it) }) continue
                if (out.any { it.addon === a && it.catalog.id == c.id }) continue
                out += Source(a, c, r.options)
            }
        }
        return out
    }

    /**
     * [genre] and the names other addons use for it, the name itself always first. TMDB-keyed
     * addons say "Science Fiction" or "Action & Adventure" where Cinemeta says "Sci-Fi" / "Action".
     */
    fun alias(genre: String): List<String> {
        val name = genre.trim()
        if (name.isEmpty()) return emptyList()
        return (listOf(name) + ALIASES[name.lowercase()].orEmpty()).distinctBy { it.lowercase() }
    }

    /**
     * The catalog's own spelling of [genre] (the first of its [alias]es that [options] lists,
     * ignoring case), or null when the catalog doesn't know it. Null means: don't ask, the answer
     * would be the unfiltered list.
     */
    fun match(genre: String, options: List<String>): String? {
        for (name in alias(genre)) {
            options.firstOrNull { it.trim().equals(name, ignoreCase = true) }?.let { return it }
        }
        return null
    }

    /**
     * Whether a title's [genres] include [genre], ignoring case and spelling ("Science Fiction" is
     * "Sci-Fi", "Sci-Fi & Fantasy" counts as both). For re-checking a catalog's answer on our side:
     * the addon's genre filter is loose.
     */
    fun has(genres: List<String>, genre: String): Boolean {
        val wanted = alias(genre).mapTo(HashSet()) { it.lowercase() }
        if (wanted.isEmpty()) return false
        return genres.any { g -> alias(g).any { it.lowercase() in wanted } }
    }

    // ── Reading the genre lists out of a raw manifest ──

    /** Keys are lower case: [alias] looks names up in lower case. */
    private val ALIASES: Map<String, List<String>> = mapOf(
        "science fiction" to listOf("Sci-Fi"),
        "sci-fi & fantasy" to listOf("Sci-Fi", "Fantasy"),
        "action & adventure" to listOf("Action", "Adventure"),
        "war & politics" to listOf("War"),
        "reality" to listOf("Reality-TV"),
        "talk" to listOf("Talk-Show"),
        "kids" to listOf("Family"),
        "sports" to listOf("Sport"),
    )

    /** Asked in this order within one addon (Cinemeta: Popular, then Featured). */
    private val CATALOG_ORDER = listOf("top", "imdbRating")

    /** [required]: every extra the catalog requires, by name ("genre" for a year catalog). */
    private class RawCatalog(val options: List<String>, val anyRequired: Boolean, val required: Set<String>)

    private val ONLY_GENRE = setOf("genre")
    private val YEAR = Regex("""\d{4}""")

    private fun catalogKey(type: String, id: String) = "$type\u0000$id"

    /**
     * Parsed once per manifest text (an addon list keeps the same strings until it changes): the
     * engine asks for every title page, and some addons' manifests are tens of KB.
     */
    private val parsed = object : LinkedHashMap<String, Map<String, RawCatalog>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, RawCatalog>>?) = size > 16
    }

    private fun rawCatalogs(raw: String): Map<String, RawCatalog> {
        synchronized(parsed) { parsed[raw] }?.let { return it }
        val read = parseRaw(raw)
        synchronized(parsed) { parsed[raw] = read }
        return read
    }

    /**
     * (type, id) -> the genre names a catalog accepts. Both manifest shapes: `extra: [{name: "genre",
     * options: [...]}]`, and the older `extraSupported: ["genre"]` with the list in `genres`.
     * Only catalogs that take a genre at all are listed.
     */
    private fun parseRaw(raw: String): Map<String, RawCatalog> = try {
        val root = JsonParser.parseString(raw) as? JsonObject
        val out = HashMap<String, RawCatalog>()
        for (e in root?.list("catalogs").orEmpty()) {
            val c = e as? JsonObject ?: continue
            val type = c.text("type") ?: continue
            val id = c.text("id") ?: continue
            val extras = c.list("extra").mapNotNull { it as? JsonObject }
            val genre = extras.firstOrNull { it.text("name") == "genre" }
            val oldStyle = c.list("extraSupported").any { it.text() == "genre" }
            if (genre == null && !oldStyle) continue
            val named = genre?.list("options").orEmpty().mapNotNull { it.text() }
            val options = named.ifEmpty { c.list("genres").mapNotNull { it.text() } }
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val requiredNames = (extras.filter { it.flag("isRequired") }.mapNotNull { it.text("name") } +
                c.list("extraRequired").mapNotNull { it.text() }).toSet()
            val required = requiredNames.isNotEmpty() || extras.any { it.flag("isRequired") } || c.list("extraRequired").isNotEmpty()
            out.putIfAbsent(catalogKey(type, id), RawCatalog(options, required, requiredNames))
        }
        out
    } catch (_: Exception) {
        // Not JSON we can read: as if the addon had no genre catalogs.
        emptyMap()
    }

    private fun JsonElement.text(): String? =
        if (isJsonPrimitive) asString.takeIf { it.isNotBlank() } else null

    private fun JsonObject.text(k: String): String? = get(k)?.takeIf { !it.isJsonNull }?.text()
    private fun JsonObject.list(k: String): List<JsonElement> = (get(k) as? JsonArray)?.toList().orEmpty()
    private fun JsonObject.flag(k: String): Boolean = try {
        get(k)?.takeIf { it.isJsonPrimitive }?.asBoolean == true
    } catch (_: Exception) {
        false
    }
}
