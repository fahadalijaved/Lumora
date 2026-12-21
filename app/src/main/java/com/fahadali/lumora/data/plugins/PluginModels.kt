package com.fahadali.lumora.data.plugins

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI

/**
 * Plugins (2026-12-21): scrapers in the format Nuvio's community repositories publish, so the
 * repositories people already maintain work in Lumora as they are. A repository is one URL to a
 * `manifest.json` listing scrapers; each scraper is a single JavaScript file exporting
 * `getStreams(tmdbId, mediaType, season, episode)`, run in Lumora's own sandbox ([PluginRuntime]).
 *
 * Only the FORMAT is shared with Nuvio (GPL-3.0): nothing here is its code (CLAUDE.md: take ideas
 * and behaviour, never its code). Credited in the README and the licences page.
 *
 * Gson, not org.json: these are parsed in plain JVM unit tests too, where org.json is a stub.
 */

/** One scraper a repository offers. [types] are the repository's own words: "movie", "tv". */
data class PluginScraper(
    val repoUrl: String,
    val id: String,
    val name: String,
    val description: String? = null,
    val version: String = "",
    /** The file, relative to the manifest ("providers/foo.js"). */
    val filename: String,
    val types: List<String> = listOf(TYPE_MOVIE, TYPE_TV),
    /** Whether the repository ships it switched on (`enabled` in its manifest). */
    val defaultOn: Boolean = true,
    val logo: String? = null,
    val languages: List<String> = emptyList(),
    val formats: List<String> = emptyList(),
) {
    /** Unique across repositories: two repositories may both have a "vidsrc". */
    val key: String get() = "${repoKey(repoUrl)}/$id"

    /** Whether it answers for a Stremio [stremioType] ("movie" / "series"). */
    fun supports(stremioType: String): Boolean = mediaTypeOf(stremioType) in types

    companion object {
        const val TYPE_MOVIE = "movie"
        const val TYPE_TV = "tv"

        /** The media type a scraper is called with: Nuvio's words, "movie" or "tv". */
        fun mediaTypeOf(stremioType: String): String = if (stremioType == "series") TYPE_TV else TYPE_MOVIE

        /** A short stable name for a repository URL (its code folder, the scrapers' keys). */
        fun repoKey(url: String): String {
            val md = java.security.MessageDigest.getInstance("SHA-1")
            return md.digest(url.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        }
    }
}

/** A repository as Lumora keeps it: what its manifest said the last time it was read. */
data class PluginRepo(
    val url: String,
    val name: String,
    val description: String? = null,
    val version: String? = null,
    val author: String? = null,
    val scrapers: List<PluginScraper> = emptyList(),
    /** When it was last read successfully (epoch millis); 0 = never. */
    val updatedAt: Long = 0L,
    /** Why the last refresh failed, in words; null when it didn't. */
    val error: String? = null,
)

object PluginManifests {

    /** A repository never lists more than this: past it the rest is ignored. */
    const val MAX_SCRAPERS = 300

    /** Ids and file names: letters, digits and a few separators, nothing that climbs folders. */
    private val SAFE_ID = Regex("[A-Za-z0-9._-]{1,80}")

    /**
     * The manifest URL a user meant. A pasted repository page works too:
     * `https://github.com/owner/repo` reads that repository's `manifest.json` on its default
     * branch; a folder URL gets `/manifest.json`. Only http(s).
     */
    fun normalizeUrl(input: String): String? {
        val raw = input.trim().takeIf { it.isNotEmpty() } ?: return null
        val withScheme = if ("://" in raw) raw else "https://$raw"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase() ?: return null
        val path = (uri.path ?: "").trimEnd('/')
        if (host == "github.com" || host == "www.github.com") {
            val parts = path.trim('/').split('/')
            if (parts.size == 2) {
                return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/HEAD/manifest.json"
            }
            // github.com/owner/repo/tree/branch[/folder] -> that folder's manifest.json.
            if (parts.size >= 4 && parts[2] == "tree") {
                return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/${parts.drop(3).joinToString("/")}/manifest.json"
            }
            // github.com/owner/repo/blob/branch/path/manifest.json -> the raw file.
            if (parts.size >= 5 && parts[2] == "blob") {
                return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/${parts.drop(3).joinToString("/")}"
            }
        }
        if (path.endsWith(".json", ignoreCase = true)) return withScheme
        val base = withScheme.substringBefore('?').substringBefore('#').trimEnd('/')
        return "$base/manifest.json"
    }

    /**
     * Where a repository lives, the way a person would say it: "mkv9903/NuvioProviders" for one on
     * GitHub (its raw address says only raw.githubusercontent.com, true of every repository there),
     * else the site's own name.
     */
    fun label(repoUrl: String): String {
        val uri = runCatching { java.net.URI(repoUrl) }.getOrNull() ?: return repoUrl
        val host = uri.host?.removePrefix("www.") ?: return repoUrl
        val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val onGithub = host == "raw.githubusercontent.com" || host == "github.com"
        return if (onGithub && parts.size >= 2) "${parts[0]}/${parts[1]}" else host
    }

    /** The address of a scraper's file: [filename] relative to the manifest [repoUrl]. */
    fun fileUrl(repoUrl: String, filename: String): String? {
        val f = filename.trim().removePrefix("./")
        if (f.isEmpty() || ".." in f.split('/') || f.startsWith("/") || "://" in f) return null
        return runCatching { URI(repoUrl).resolve(f).toString() }.getOrNull()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }

    /**
     * A manifest, in either shape repositories use: an object (`name`, `version`, `scrapers`) or
     * the bare list of scrapers. Throws [IllegalArgumentException] with a readable reason.
     */
    fun parse(repoUrl: String, text: String): PluginRepo {
        val root: JsonElement = try {
            JsonParser.parseString(text)
        } catch (_: Exception) {
            throw IllegalArgumentException("not a manifest (the file isn't JSON)")
        }
        val (meta, list) = when {
            root.isJsonArray -> null to root.asJsonArray
            root.isJsonObject -> root.asJsonObject to (root.asJsonObject.arr("scrapers") ?: root.asJsonObject.arr("providers"))
            else -> null to null
        }
        list ?: throw IllegalArgumentException("not a manifest (no list of scrapers)")
        val seen = HashSet<String>()
        val scrapers = list.asSequence()
            .mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            .mapNotNull { o -> scraper(repoUrl, o) }
            .filter { seen.add(it.id) }
            .take(MAX_SCRAPERS)
            .toList()
        val fallbackName = runCatching { URI(repoUrl).path.trim('/').split('/').getOrNull(1) }.getOrNull()
            ?: runCatching { URI(repoUrl).host }.getOrNull() ?: repoUrl
        return PluginRepo(
            url = repoUrl,
            name = meta?.str("name")?.take(80) ?: fallbackName,
            description = meta?.str("description")?.take(500),
            version = meta?.str("version")?.take(40),
            author = meta?.str("author")?.take(80),
            scrapers = scrapers,
        )
    }

    private fun scraper(repoUrl: String, o: JsonObject): PluginScraper? {
        val id = o.str("id")?.takeIf { SAFE_ID.matches(it) } ?: return null
        val filename = o.str("filename") ?: o.str("file") ?: return null
        fileUrl(repoUrl, filename) ?: return null
        // A scraper its author turned off for Android isn't offered here.
        val disabled = o.arr("disabledPlatforms")?.mapNotNull { it.str() }.orEmpty()
        val only = o.arr("supportedPlatforms")?.mapNotNull { it.str() }.orEmpty()
        if (disabled.any { it.equals("android", true) }) return null
        if (only.isNotEmpty() && only.none { it.equals("android", true) }) return null
        val types = (o.arr("supportedTypes") ?: o.arr("types"))?.mapNotNull { it.str()?.lowercase() }
            ?.map { if (it == "series" || it == "show" || it == "shows") PluginScraper.TYPE_TV else it }
            ?.filter { it == PluginScraper.TYPE_MOVIE || it == PluginScraper.TYPE_TV }
            ?.distinct()
            ?.ifEmpty { null }
            ?: listOf(PluginScraper.TYPE_MOVIE, PluginScraper.TYPE_TV)
        return PluginScraper(
            repoUrl = repoUrl,
            id = id,
            name = (o.str("name") ?: id).take(80),
            description = o.str("description")?.take(500),
            version = o.str("version")?.take(40).orEmpty(),
            filename = filename,
            types = types,
            defaultOn = o.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            logo = o.str("logo")?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
            languages = (o.arr("contentLanguage") ?: o.arr("languages"))?.mapNotNull { it.str() }.orEmpty().take(10),
            formats = (o.arr("formats") ?: o.arr("supportedFormats"))?.mapNotNull { it.str() }.orEmpty().take(10),
        )
    }

    private fun JsonObject.str(k: String): String? =
        get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.arr(k: String): JsonArray? = get(k)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonElement.str(): String? = takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
}
