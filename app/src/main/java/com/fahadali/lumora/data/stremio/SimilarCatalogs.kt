package com.fahadali.lumora.data.stremio

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * An addon's own "More like this": a hidden catalog that takes a title id and answers the titles
 * like it. The owner's AIOMetadata (configured with his own TMDB account) has one per type,
 * `{"id":"aiom.similar","extra":[{"name":"similar","isRequired":true}],"showInHome":false}`, and it
 * answers TMDB's own recommendations in their order in well under a second. Nothing here names an
 * addon: any catalog of that shape counts, in the user's addon order.
 *
 * These catalogs are never browsable (a Home row, the import, Discover): their extra is required
 * and has no options, so the browsing code already leaves them out ([isSimilarCatalog]).
 */
object SimilarCatalogs {

    /** The extra such a catalog requires: the id of the title to find neighbours for. */
    const val EXTRA = "similar"

    /**
     * One similar catalog. [idPrefixes]: the ids it takes, from the catalog's own `idPrefixes`
     * (not in the Stremio spec, but AIOMetadata sends it); null when it doesn't say (any id).
     */
    data class Source(val addon: Addon, val catalog: CatalogDef, val idPrefixes: List<String>?)

    /**
     * Every similar catalog of [type], in the user's addon order (and each addon's manifest order).
     * A catalog counts when it REQUIRES the extra "similar" and nothing else (optional extras such
     * as skip are fine). Read from the raw manifest (both shapes: `extra: [{name, isRequired}]` and
     * the older `extraRequired: ["similar"]`); an addon kept without its raw manifest is read from
     * its parsed catalogs instead.
     */
    fun sources(addons: List<Addon>, type: String): List<Source> {
        val out = ArrayList<Source>()
        for (a in addons) {
            val raw = a.rawManifest?.let(::rawCatalogs)
            val mine = ArrayList<Source>()
            for (c in a.manifest.catalogs) {
                if (c.type != type) continue
                // One entry per catalog, even if a manifest lists the same one twice.
                if (mine.any { it.catalog.id == c.id }) continue
                val r = raw?.get(catalogKey(c.type, c.id))
                val required = r?.required ?: (c.required + c.extraDefs.orEmpty().filter { it.required }.map { it.name }).toSet()
                if (required != ONLY_SIMILAR) continue
                mine += Source(a, c, r?.idPrefixes)
            }
            out += mine
        }
        return out
    }

    /**
     * The ids to ask [source] for, in order: the seed's IMDb id first (the id most addons know
     * best), then the seed's own id when it is another one (a TMDB-keyed title); each only when the
     * catalog's [Source.idPrefixes] take it. No repeats.
     */
    fun idsToTry(source: Source, seed: Meta): List<String> {
        val p = seed.preview
        val imdb = listOfNotNull(seed.imdbId, p.imdbId, p.id).firstOrNull { it.startsWith("tt") }
        return listOfNotNull(imdb, p.id.takeIf { it.isNotBlank() })
            .distinct()
            .filter { id -> source.idPrefixes.isNullOrEmpty() || source.idPrefixes.any { id.startsWith(it) } }
    }

    /** A catalog that needs a title to answer (never a row of its own). */
    fun isSimilarCatalog(c: CatalogDef): Boolean = EXTRA in c.required

    // ── Reading the raw manifest ──

    private val ONLY_SIMILAR = setOf(EXTRA)

    private class RawCatalog(val required: Set<String>, val idPrefixes: List<String>?)

    private fun catalogKey(type: String, id: String) = "$type\u0000$id"

    /** Parsed once per manifest text, like GenreCatalogs': the engine asks for every title page. */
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
     * (type, id) -> what a catalog requires and the ids it takes, for the catalogs that mention the
     * similar extra at all (the others can't be one, whatever their parsed form says).
     */
    private fun parseRaw(raw: String): Map<String, RawCatalog> = try {
        val root = JsonParser.parseString(raw) as? JsonObject
        val out = HashMap<String, RawCatalog>()
        for (e in root?.list("catalogs").orEmpty()) {
            val c = e as? JsonObject ?: continue
            val type = c.text("type") ?: continue
            val id = c.text("id") ?: continue
            val extras = c.list("extra").mapNotNull { it as? JsonObject }
            val named = extras.mapNotNull { it.text("name") } + c.list("extraSupported").mapNotNull { it.text() }
            val oldRequired = c.list("extraRequired").mapNotNull { it.text() }
            if (EXTRA !in named && EXTRA !in oldRequired) continue
            val required = (extras.filter { it.flag("isRequired") }.mapNotNull { it.text("name") } + oldRequired).toSet()
            val prefixes = (c.get("idPrefixes") as? JsonArray)?.mapNotNull { it.text() }
            out.putIfAbsent(catalogKey(type, id), RawCatalog(required, prefixes))
        }
        out
    } catch (_: Exception) {
        // Not JSON we can read: the parsed catalogs decide.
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
