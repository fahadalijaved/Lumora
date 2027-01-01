package com.fahadali.lumora.data.stremio

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The Stremio addon protocol (what Stremio and Nuvio speak): an addon is a base URL serving
 * `manifest.json`, plus `/catalog`, `/meta`, `/stream` and `/subtitles` JSON resources.
 * Parsed from the JSON tree because addons are loose about types (numbers as strings, etc.).
 */
object Stremio {
    const val TYPE_MOVIE = "movie"
    const val TYPE_SERIES = "series"
    const val TYPE_TV = "tv"
    const val TYPE_CHANNEL = "channel"

    /** Official Stremio addons that ship enabled: metadata (Cinemeta) and subtitles. Streams are the user's choice. */
    val DEFAULT_ADDONS = listOf(
        "https://v3-cinemeta.strem.io/manifest.json",
        "https://opensubtitles-v3.strem.io/manifest.json",
    )

    /** `stremio://host/path/manifest.json` (install links on addon sites) → `https://…`; trims spaces. */
    fun normalizeManifestUrl(input: String): String? {
        var u = input.trim()
        if (u.isEmpty()) return null
        if (u.startsWith("stremio://", ignoreCase = true)) u = "https://" + u.substring("stremio://".length)
        if (!u.contains("://")) u = "https://$u"
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return null
        u = u.substringBefore('#')
        if (!u.substringBefore('?').endsWith("manifest.json")) u = u.trimEnd('/') + "/manifest.json"
        return u
    }

    private val PLACEHOLDER = Regex("""^(error|no content|no results|loading|nothing found|not found)\b|error loading""", RegexOption.IGNORE_CASE)

    /** Addons sometimes return a fake item to say "error" / "nothing here": never show those as titles. */
    fun isPlaceholder(m: MetaPreview): Boolean =
        PLACEHOLDER.containsMatchIn(m.name.trim()) || m.id.isBlank() || m.id.equals("error", true)

    /** The key a title is stored under ("stremio:movie:tt0111161"). Also the resume key. */
    fun key(type: String, id: String) = "stremio:$type:$id"

    /**
     * A non-IMDb id split into the title part and the episode part, to swap in the title's IMDb id:
     * "tmdb:1399:1:2" -> ("tmdb:1399", ":1:2"), "tmdb:603" -> ("tmdb:603", ""). Null for IMDb ids
     * (nothing to swap) and shapes we don't know.
     */
    fun splitForImdb(id: String): Pair<String, String>? {
        if (id.startsWith("tt")) return null
        val m = Regex("""^([a-z]+:[^:]+)((?::\d+){0,2})$""").find(id) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /**
     * A show's id from an episode's: "tt0944947:1:3" -> "tt0944947", "tmdb:1399:1:3" -> "tmdb:1399",
     * "kitsu:7442:5" -> "kitsu:7442" (anime ids have no season: cutting two parts off gave "kitsu").
     * A show's own id (and a shape we don't know) comes back as it is.
     */
    fun showIdOf(id: String): String =
        if (id.startsWith("tt")) id.substringBefore(':') else splitForImdb(id)?.first ?: id

    /** Splits [key] back into (type, id); null for non-Stremio urls. */
    fun parseKey(url: String): Pair<String, String>? {
        if (!url.startsWith("stremio:")) return null
        val rest = url.removePrefix("stremio:")
        val type = rest.substringBefore(':')
        val id = rest.substringAfter(':', "")
        return if (type.isEmpty() || id.isEmpty()) null else type to id
    }

    /**
     * The name a catalog's titles are grouped under (a Home row, a Discover source): its own name,
     * or "Popular (Cinemeta)" when another catalog in [all] has the same type and name, so two
     * addons' "Popular" rows can be told apart. The one rule for the import, Discover and See all.
     */
    fun catalogGroupName(addon: Addon, c: CatalogDef, all: List<Pair<Addon, CatalogDef>>): String {
        val clash = all.any { (a2, c2) ->
            c2.type == c.type && c2.name == c.name && !(a2.manifestUrl == addon.manifestUrl && c2.id == c.id)
        }
        return if (clash) "${c.name} (${addon.manifest.name})" else c.name
    }

    /**
     * HTML entities in addon text, decoded in ONE pass: Cinemeta sends "Deirdre O&apos;Connell" and
     * "Fast &amp; Furious" in search results and metas, and the cast chips showed them raw. Named
     * ones (&amp; &lt; &gt; &quot; &apos; &nbsp;, the Latin-1 letters such as &eacute;, a few
     * punctuation marks), decimal (&#39;) and hex (&#x27;). An entity it doesn't know stays as it
     * is, and one pass means "&amp;lt;" comes out as "&lt;", never "<". Pure: no Android.
     */
    fun decodeEntities(s: String): String {
        var amp = s.indexOf('&')
        if (amp < 0) return s
        val out = StringBuilder(s.length)
        var from = 0
        while (amp >= 0) {
            val semi = s.indexOf(';', amp + 1)
            val decoded = if (semi > amp + 1 && semi - amp <= MAX_ENTITY) entity(s, amp + 1, semi) else null
            if (decoded == null) {
                // Not an entity: keep the '&' and look again just after it.
                out.append(s, from, amp + 1)
                from = amp + 1
            } else {
                out.append(s, from, amp).append(decoded)
                from = semi + 1
            }
            amp = s.indexOf('&', from)
        }
        return out.append(s, from, s.length).toString()
    }

    /** The text of the entity between [start] and [end] (the part after '&', before ';'), or null. */
    private fun entity(s: String, start: Int, end: Int): String? {
        if (s[start] != '#') return NAMED_ENTITIES[s.substring(start, end)]
        val hex = end > start + 1 && (s[start + 1] == 'x' || s[start + 1] == 'X')
        val digits = s.substring(start + if (hex) 2 else 1, end)
        if (digits.isEmpty() || digits.length > 7) return null
        if (!digits.all { if (hex) it.isDigit() || it in 'a'..'f' || it in 'A'..'F' else it.isDigit() }) return null
        val cp = digits.toIntOrNull(if (hex) 16 else 10) ?: return null
        if (cp <= 0 || cp > Character.MAX_CODE_POINT || cp in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) return null
        return String(Character.toChars(cp))
    }

    /** The longest entity looked at, '&' to ';' ("&#x10FFFF;", "&thinsp;"). */
    private const val MAX_ENTITY = 10

    /** HTML's Latin-1 entities, U+00A0 to U+00FF in order. */
    private const val LATIN1_NAMES =
        "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr " +
            "deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest " +
            "Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml " +
            "ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig " +
            "agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml " +
            "eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml"

    private val NAMED_ENTITIES: Map<String, String> = HashMap<String, String>().apply {
        LATIN1_NAMES.split(' ').forEachIndexed { i, name -> put(name, (0xA0 + i).toChar().toString()) }
        for ((name, cp) in listOf(
            "amp" to 0x26, "lt" to 0x3C, "gt" to 0x3E, "quot" to 0x22, "apos" to 0x27,
            "AMP" to 0x26, "LT" to 0x3C, "GT" to 0x3E, "QUOT" to 0x22,
            "OElig" to 0x152, "oelig" to 0x153, "Scaron" to 0x160, "scaron" to 0x161, "Yuml" to 0x178,
            "ndash" to 0x2013, "mdash" to 0x2014, "lsquo" to 0x2018, "rsquo" to 0x2019, "sbquo" to 0x201A,
            "ldquo" to 0x201C, "rdquo" to 0x201D, "bdquo" to 0x201E, "hellip" to 0x2026, "bull" to 0x2022,
            "lsaquo" to 0x2039, "rsaquo" to 0x203A, "euro" to 0x20AC, "trade" to 0x2122, "prime" to 0x2032,
            "ensp" to 0x2002, "emsp" to 0x2003, "thinsp" to 0x2009,
        )) put(name, cp.toChar().toString())
    }
}

/**
 * One extra a catalog accepts, with the values it offers (Cinemeta's genres, or the years of its
 * "New" catalog). Stremio's Discover picks from [options]; an empty list means any value.
 */
data class ExtraDef(val name: String, val required: Boolean, val options: List<String>)

data class CatalogDef(
    val type: String,
    val id: String,
    val name: String,
    /** Extra params the catalog accepts ("search", "genre", "skip"). */
    val extras: List<String>,
    /** Extras that must be given (e.g. search-only catalogs): those can't be browsed. */
    val required: List<String>,
    /**
     * Each extra with its options. Null for addons saved before this existed (Gson reads the field
     * back as null): StremioRepository re-parses their raw manifest on load.
     */
    val extraDefs: List<ExtraDef>? = null,
)

/**
 * One page of a catalog. [hasMore] is the addon's own word (null: it didn't say; then only an empty
 * page ends it, because a page can come back short in the middle). [rawCount] is how many items
 * the page held before unusable ones were dropped, for the next `skip`.
 */
data class CatalogPage(val items: List<MetaPreview>, val hasMore: Boolean?, val rawCount: Int)

data class ResourceDef(val name: String, val types: List<String>?, val idPrefixes: List<String>?)

data class Manifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logo: String?,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val catalogs: List<CatalogDef>,
    val resources: List<ResourceDef>,
    val configurable: Boolean,
)

data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val description: String?,
    val releaseInfo: String?,
    val imdbRating: String?,
    val genres: List<String>,
    /**
     * The title's IMDb id when known (its own id, or the imdb_id a TMDB / Kitsu-keyed catalogue
     * sends along). The same film from two addons merges on it.
     */
    val imdbId: String? = null,
    /**
     * The people a catalog item names (Cinemeta: the top-3 billed cast, the directors, the
     * writers), from its cast / director / writer arrays or else its Cast / Directors / Writers
     * links. Entities decoded. Empty when the addon sends none (most non-Cinemeta catalogs).
     */
    val cast: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
)

data class Video(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val released: String?,
    val thumbnail: String?,
    val overview: String?,
    /**
     * The episode's own runtime as the addon wrote it ("59min" from the TMDB addon; Cinemeta has
     * none per episode, only Meta.runtime). Durations.pretty reads it.
     */
    val runtime: String? = null,
    /**
     * The episode's own rating as the addon sends it ("rating", else "imdbRating": "8.7"); null
     * when it has none (blank, "0", "N/A"). T28: the TV's episode line shows it.
     */
    val rating: String? = null,
)

data class Meta(
    val preview: MetaPreview,
    val runtime: String?,
    val cast: List<String>,
    val director: List<String>,
    val videos: List<Video>,
    /** YouTube id of the first trailer, when the addon gives one: [trailers]' first. */
    val trailer: String? = null,
    /** The title's IMDb id when the meta has one (catalogues keyed by TMDB / Kitsu ids). */
    val imdbId: String? = null,
    /**
     * The title's TMDB id (Cinemeta sends it as moviedb_id, for films and series alike; a TMDB-keyed
     * catalogue's own id). Plugins are called with it: every Nuvio-format scraper takes a TMDB id.
     */
    val tmdbId: String? = null,
    // The About card.
    val country: String? = null,
    /** First release (ISO date), "Continuing" / "Ended", writers, awards, age rating. */
    val released: String? = null,
    val status: String? = null,
    val writers: List<String> = emptyList(),
    val awards: String? = null,
    val certification: String? = null,
    /** The cast with characters and photos, when the addon sends them (app_extras.cast). */
    val castMembers: List<CastMember> = emptyList(),
    /**
     * Every trailer's YouTube id, in the addon's order, without repeats (Cinemeta sends up to 6:
     * trailerStreams[].ytId, else trailers[].source). Their titles aren't kept: Cinemeta's are
     * always the film's own name. Built by hand with only [trailer], it is that one.
     */
    val trailers: List<String> = listOfNotNull(trailer),
)

data class CastMember(val name: String, val character: String?, val photo: String?)

data class StreamItem(
    /** Which addon offered it (for grouping and "same source" autoplay). */
    val addonName: String,
    val name: String?,
    val title: String?,
    val url: String?,
    val infoHash: String?,
    val ytId: String?,
    val externalUrl: String?,
    val headers: Map<String, String>,
    val bingeGroup: String?,
    val filename: String?,
    /** Torrents: which file in the torrent, and extra trackers ("tracker:udp://…" in Stremio's format). */
    val fileIdx: Int? = null,
    val trackers: List<String>? = null,
    /** behaviorHints.videoSize: the file's size in bytes, as the addon says (W6-DLFIX: a download's expected size). */
    val videoSize: Long? = null,
    /** behaviorHints.videoHash: the file's fingerprint ([VideoHash]), for subtitles made for exactly it. */
    val videoHash: String? = null,
    /** "hls" / "dash" for an address that doesn't show it (a plugin's); null: the player finds out. */
    val manifestType: String? = null,
    /** Marked "Wrong video" for the title it was asked for ([WrongVideos]). */
    val wrong: Boolean = false,
) {
    /** A direct link the player opens as-is. */
    val direct: Boolean get() = !url.isNullOrBlank() && !url.startsWith("magnet:")
    /** A torrent, streamed through the built-in engine. */
    val torrent: Boolean get() = !direct && !infoHash.isNullOrBlank()
    val playable: Boolean get() = direct || torrent
    val label: String get() = listOfNotNull(name, title).joinToString("\n").ifBlank { filename ?: url ?: "" }
}

/**
 * The same source as [o]. A torrent is identified by its infoHash and file, NEVER by its url:
 * a torrent has no url, so comparing urls meant `null == null` and every torrent looked like the
 * one remembered — "Last source" and next-episode autoplay reopened a different release than the
 * one actually watched.
 */
fun StreamItem.sameAs(o: StreamItem): Boolean =
    if (torrent || o.torrent) {
        !infoHash.isNullOrBlank() && infoHash.equals(o.infoHash, ignoreCase = true) && fileIdx == o.fileIdx
    } else {
        !url.isNullOrBlank() && url == o.url
    }

/** The btih hash out of a magnet link, or null. */
internal fun btih(magnet: String): String? =
    Regex("""xt=urn:btih:([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE).find(magnet)?.groupValues?.get(1)

/** The `tr=` trackers out of a magnet link. */
internal fun magnetTrackers(magnet: String): List<String> =
    Regex("""[?&]tr=([^&]+)""").findAll(magnet)
        .mapNotNull { runCatching { URLDecoder.decode(it.groupValues[1], "UTF-8") }.getOrNull() }
        .toList()

/** A stream's identity, for remembering and for excluding one that turned out to be dead. */
fun StreamItem.key(): String =
    if (torrent) "${infoHash?.lowercase()}:${fileIdx ?: 0}" else url.orEmpty()

data class SubtitleItem(
    val id: String,
    val url: String,
    val lang: String,
    /** The addon it came from ("OpenSubtitles v3"), for the list's labels. */
    val source: String? = null,
    /** The release it was made for, as the addon names it ("BluRay.1080p.x264.DTS-WiKi"), its group and its kind ("BluRay"). */
    val release: String? = null,
    val group: String? = null,
    val format: String? = null,
    /** The picture speed it is timed to, in thousandths (23976, 25000). */
    val fpsMilli: Int? = null,
    /** The addon matched it by the file's own fingerprint. */
    val exact: Boolean = false,
)

/** [code]: the HTTP status when an addon answered with an error (5xx is worth asking again, 4xx not). */
class StremioException(message: String, val code: Int? = null) : IOException(message)

/**
 * One installed addon: where it lives and what it said about itself. [rawManifest] / [rawFlags] are
 * the JSON exactly as received, so syncing back to the Stremio account doesn't lose anything.
 */
data class Addon(
    val manifestUrl: String,
    val manifest: Manifest,
    val rawManifest: String? = null,
    val rawFlags: String? = null,
) {
    val base: String get() = manifestUrl.substringBefore('?').removeSuffix("/manifest.json")
    private val query: String get() = manifestUrl.substringAfter('?', "")

    /**
     * Stremio marks Cinemeta and friends `protected`: they belong to the account and removing one
     * from our list would remove it from the user's real Stremio account on the next push.
     */
    val isProtected: Boolean
        get() = rawFlags != null && runCatching {
            JsonParser.parseString(rawFlags).asJsonObject.get("protected")?.asBoolean == true
        }.getOrDefault(false)

    fun supports(resource: String, type: String, id: String? = null): Boolean {
        val r = manifest.resources.firstOrNull { it.name == resource } ?: return false
        val types = r.types ?: manifest.types
        if (type !in types) return false
        val prefixes = r.idPrefixes ?: manifest.idPrefixes
        return id == null || prefixes.isNullOrEmpty() || prefixes.any { id.startsWith(it) }
    }

    fun url(resource: String, type: String, id: String, extra: Map<String, String> = emptyMap()): String {
        val extraPath = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        val q = if (query.isNotEmpty()) "?$query" else ""
        return "$base/$resource/${enc(type)}/${enc(id)}$extraPath.json$q"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%3A", ":")
}

/**
 * [cache]: an HTTP cache for CATALOG pages only (one instance for the whole app, LumoraApp.addonCache:
 * two caches on one folder corrupt each other). Addons say how long a page stays good (Cinemeta:
 * 3-4 h, search a day), so going back to a genre or a Discover page needs no round trip. Manifests,
 * metas, streams, subtitles and the account calls never go through it: the players need the addon's
 * real meta (an older copy lacks last night's episode), and a scraper's second ask must be fresh.
 */
class StremioClient(private val http: OkHttpClient, private val cache: Cache? = null) {

    suspend fun manifest(manifestUrl: String): Manifest = fetchAddon(manifestUrl).manifest

    suspend fun fetchAddon(manifestUrl: String): Addon = withContext(Dispatchers.IO) {
        val o = getJson(manifestUrl).asJsonObject
        Addon(manifestUrl, parseManifest(o), rawManifest = o.toString())
    }

    /** A catalog's items (see [catalogPage]). */
    suspend fun catalog(
        addon: Addon,
        c: CatalogDef,
        extra: Map<String, String> = emptyMap(),
        fresh: Boolean = false,
    ): List<MetaPreview> = catalogPage(addon, c, extra, fresh).items

    /**
     * One page of a catalog, with the addon's `hasMore`. Answered from the HTTP cache while the
     * addon's own max-age allows; [fresh] (a refresh the user asked for) always asks the addon,
     * and the new answer replaces the cached one.
     */
    suspend fun catalogPage(
        addon: Addon,
        c: CatalogDef,
        extra: Map<String, String> = emptyMap(),
        fresh: Boolean = false,
    ): CatalogPage = withContext(Dispatchers.IO) {
        val o = getJson(addon.url("catalog", c.type, c.id, extra), cached = true, fresh = fresh).asJsonObject
        val raw = o.arr("metas")
        CatalogPage(
            items = raw.mapNotNull { (it as? JsonObject)?.let { m -> parsePreview(m, c.type) } },
            hasMore = o.get("hasMore")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() },
            rawCount = raw.size,
        )
    }

    suspend fun meta(addon: Addon, type: String, id: String): Meta? = withContext(Dispatchers.IO) {
        val m = getJson(addon.url("meta", type, id)).asJsonObject.obj("meta") ?: return@withContext null
        parseMeta(m, type)
    }

    suspend fun streams(addon: Addon, type: String, id: String): List<StreamItem> = withContext(Dispatchers.IO) {
        getJson(addon.url("stream", type, id)).asJsonObject.arr("streams").mapNotNull { e ->
            val s = e as? JsonObject ?: return@mapNotNull null
            val hints = s.obj("behaviorHints")
            val headers = hints?.obj("proxyHeaders")?.obj("request")?.entrySet()
                ?.associate { it.key to it.value.str().orEmpty() }.orEmpty()
            // Some addons hand back a magnet link instead of infoHash + sources. Read it, or the
            // result is neither a direct link nor a torrent and quietly counts as nothing found.
            val rawUrl = s.str("url")
            val magnet = rawUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
            val ytId = s.str("ytId")
            val sourceTrackers = s.arr("sources").mapNotNull { it.str() }
                .filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") }
            StreamItem(
                addonName = addon.manifest.name,
                name = s.str("name"),
                title = s.str("title") ?: s.str("description"),
                url = if (magnet != null) null else rawUrl,
                infoHash = s.str("infoHash") ?: magnet?.let(::btih),
                ytId = ytId,
                // A YouTube id can't be played by us, but it can be opened: give it a real address.
                externalUrl = s.str("externalUrl") ?: ytId?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/watch?v=$it" },
                headers = headers,
                bingeGroup = hints?.str("bingeGroup"),
                filename = hints?.str("filename"),
                fileIdx = s.get("fileIdx")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() },
                trackers = (sourceTrackers + magnet?.let(::magnetTrackers).orEmpty()).distinct().ifEmpty { null },
                videoSize = hints?.get("videoSize")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() }?.takeIf { it > 0 },
                videoHash = hints?.str("videoHash")?.takeIf { it.isNotBlank() },
            )
        }
    }

    /** [file]: what plays, so the addon can say which subtitles are made for exactly it. */
    suspend fun subtitles(addon: Addon, type: String, id: String, file: VideoFile? = null): List<SubtitleItem> = withContext(Dispatchers.IO) {
        val extra = buildMap {
            file?.hash?.let { put("videoHash", it) }
            file?.size?.let { put("videoSize", it.toString()) }
            if (isNotEmpty()) file?.name?.let { put("filename", it.take(200)) }
        }
        getJson(addon.url("subtitles", type, id, extra)).asJsonObject.arr("subtitles").mapNotNull { e ->
            val s = e as? JsonObject ?: return@mapNotNull null
            val url = s.str("url") ?: return@mapNotNull null
            SubtitleItem(
                s.str("id") ?: url, url, s.str("lang") ?: "und", addon.manifest.name,
                release = (s.str("movieReleaseName") ?: s.str("subtitleFileName"))?.takeIf { it.isNotBlank() },
                group = s.str("releaseGroup")?.takeIf { it.isNotBlank() },
                format = s.str("releaseFormat")?.takeIf { it.isNotBlank() },
                fpsMilli = s.str("fpsMilli")?.toIntOrNull()?.takeIf { it > 0 },
                // "h": found by the file's hash; "i": by the title only.
                exact = s.str("m")?.startsWith("h", ignoreCase = true) == true,
            )
        }
    }

    /**
     * An addon catalog: the addons another addon lists (Cinemeta's addon_catalog "all/official"
     * and "all/community", what Stremio's Addons page shows). Each entry as an [Addon]: its
     * transportUrl, its manifest parsed, and the manifest and flags exactly as sent. Entries
     * with no transportUrl or a manifest that doesn't parse are left out. Never through the
     * catalog cache. Throws when the addon doesn't answer.
     */
    suspend fun addonCatalog(addon: Addon, type: String, id: String): List<Addon> = withContext(Dispatchers.IO) {
        getJson(addon.url("addon_catalog", type, id)).asJsonObject.arr("addons").mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val url = o.str("transportUrl") ?: return@mapNotNull null
            val raw = o.obj("manifest") ?: return@mapNotNull null
            val manifest = try {
                parseManifest(raw)
            } catch (_: Exception) {
                return@mapNotNull null
            }
            Addon(url, manifest, rawManifest = raw.toString(), rawFlags = o.obj("flags")?.toString())
        }
    }

    // ── Stremio account (api.strem.io): sign in, then read the account's addon collection ──

    /** Signs in with the user's Stremio email / password; returns (authKey, email). The password is not kept. */
    suspend fun login(email: String, password: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val result = api("login", JsonObject().apply {
            addProperty("type", "Login")
            addProperty("email", email.trim())
            addProperty("password", password)
            addProperty("facebook", false)
        })
        val key = result.str("authKey") ?: throw StremioException("Sign-in failed")
        key to (result.obj("user")?.str("email") ?: email.trim())
    }

    // ── Signing in from a TV: Stremio's own link flow (a short code + QR approved on a phone) ──

    data class LinkCode(val code: String, val link: String, val qrImage: String)

    suspend fun linkCreate(): LinkCode = withContext(Dispatchers.IO) {
        val o = linkCall("$LINK_API/create?type=Create") ?: throw StremioException("Stremio didn't answer")
        LinkCode(
            code = o.str("code") ?: throw StremioException("No code from Stremio"),
            link = o.str("link") ?: "https://link.stremio.com",
            qrImage = o.str("qrcode").orEmpty(),
        )
    }

    /** The session key once [code] was approved; null while it's still waiting (or expired). */
    suspend fun linkRead(code: String): String? = withContext(Dispatchers.IO) {
        linkCall("$LINK_API/read?type=Read&code=" + java.net.URLEncoder.encode(code, "UTF-8"))?.str("authKey")
    }

    private fun linkCall(url: String): JsonObject? {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { res ->
            val o = runCatching { JsonParser.parseString(res.body?.string().orEmpty()).asJsonObject }.getOrNull() ?: return null
            return o.obj("result")
        }
    }

    /** The account's email for a session key (to show who is signed in). */
    suspend fun userEmail(authKey: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            api("getUser", JsonObject().apply { addProperty("type", "GetUser"); addProperty("authKey", authKey) }).str("email")
        }.getOrNull()
    }

    /** The account's installed addons, in the account's order (what Stremio shows in "My addons"). */
    suspend fun accountAddons(authKey: String): List<Addon> = accountCollection(authKey).first

    /**
     * The account's addons AND the raw JSON of the entries we can't use ourselves (the desktop
     * app's own local server, e.g. Local Files). Those have to be pushed back untouched: dropping
     * them from the list we send DELETED them from the user's real Stremio account.
     */
    suspend fun accountCollection(authKey: String): Pair<List<Addon>, List<String>> = withContext(Dispatchers.IO) {
        val result = api("addonCollectionGet", JsonObject().apply {
            addProperty("type", "AddonCollectionGet")
            addProperty("authKey", authKey)
            addProperty("update", true)
        })
        val usable = ArrayList<Addon>()
        val hidden = ArrayList<String>()
        for (e in result.arr("addons")) {
            val a = e as? JsonObject ?: continue
            val url = a.str("transportUrl")
            val raw = a.obj("manifest")
            // Local-only addons (the desktop app's own server) can't be reached from a phone, and
            // anything we can't parse is still the account's: keep both exactly as they came.
            val reachable = url != null && url.startsWith("http") &&
                !url.contains("127.0.0.1") && !url.contains("localhost")
            val manifest = raw?.let { runCatching { parseManifest(it) }.getOrNull() }
            if (!reachable || manifest == null) { hidden += a.toString(); continue }
            usable += Addon(url!!, manifest, rawManifest = raw.toString(), rawFlags = a.obj("flags")?.toString())
        }
        usable to hidden
    }

    /**
     * Writes [addons] as the account's addon collection (so Stremio, Nuvio and a reinstall see the
     * same list). [hiddenRaw] are entries we never showed and must not drop: see [accountCollection].
     */
    suspend fun setAccountAddons(
        authKey: String,
        addons: List<Addon>,
        hiddenRaw: List<String> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        val arr = JsonArray()
        for (a in addons) {
            val manifest = a.rawManifest?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
                ?: runCatching { getJson(a.manifestUrl).asJsonObject }.getOrNull() ?: continue
            arr.add(JsonObject().apply {
                addProperty("transportUrl", a.manifestUrl)
                addProperty("transportName", "http")
                add("manifest", manifest)
                add("flags", a.rawFlags?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() } ?: JsonObject())
            })
        }
        for (raw in hiddenRaw) {
            runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()?.let(arr::add)
        }
        api("addonCollectionSet", JsonObject().apply {
            addProperty("type", "AddonCollectionSet")
            addProperty("authKey", authKey)
            add("addons", arr)
        })
        Unit
    }

    /** Library items (Stremio's "Library" + continue-watching state); all of them when [ids] is empty. */
    suspend fun libraryGet(authKey: String, ids: List<String> = emptyList()): List<JsonObject> = withContext(Dispatchers.IO) {
        val result = apiRaw("datastoreGet", JsonObject().apply {
            addProperty("authKey", authKey)
            addProperty("collection", "libraryItem")
            addProperty("all", ids.isEmpty())
            add("ids", JsonArray().apply { ids.forEach { add(it) } })
        })
        (result as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    }

    suspend fun libraryPut(authKey: String, items: List<JsonObject>) = withContext(Dispatchers.IO) {
        apiRaw("datastorePut", JsonObject().apply {
            addProperty("authKey", authKey)
            addProperty("collection", "libraryItem")
            add("changes", JsonArray().apply { items.forEach { add(it) } })
        })
        Unit
    }

    private fun api(method: String, body: JsonObject): JsonObject =
        apiRaw(method, body) as? JsonObject ?: throw StremioException("Unexpected answer from Stremio")

    private fun apiRaw(method: String, body: JsonObject): JsonElement {
        val req = Request.Builder()
            .url("$API/$method")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            val o = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                ?: throw StremioException("HTTP ${res.code}")
            o.obj("error")?.let { err -> throw StremioException(err.str("message") ?: "Stremio said no") }
            return o.get("result")?.takeIf { !it.isJsonNull } ?: throw StremioException("HTTP ${res.code}")
        }
    }

    /**
     * Addon calls get their own client: a whole-call timeout (an addon that accepts the connection
     * and then says nothing used to sit there until the caller's own timeout ran out).
     */
    private val addonHttp: OkHttpClient by lazy {
        http.newBuilder().callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS).build()
    }

    /**
     * [addonHttp] with the catalog cache (itself when there is none). A [fresh] request carries
     * no-cache so the cache skips its copy; that header is taken off again before it leaves the
     * phone, so the addon's CDN answers a refresh exactly as it did before there was a cache (a
     * no-cache sent to a slow origin like Cinemeta's search can turn into a 504).
     */
    private val cachedHttp: OkHttpClient by lazy {
        val c = cache ?: return@lazy addonHttp
        addonHttp.newBuilder()
            .cache(c)
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                chain.proceed(if (req.cacheControl.noCache) req.newBuilder().removeHeader("Cache-Control").build() else req)
            }
            .build()
    }

    /**
     * Cancellable: the blocking execute() carried on fetching for an addon nobody was waiting for
     * any more (the user had picked another source, or left the player).
     * [cached]: through [cachedHttp] (catalog pages only). [fresh]: skip the cached copy.
     */
    private suspend fun getJson(url: String, cached: Boolean = false, fresh: Boolean = false): JsonElement {
        val useCache = cached && cache != null
        val req = Request.Builder().url(url).header("Accept", "application/json")
            .apply { if (useCache && fresh) cacheControl(CacheControl.Builder().noCache().build()) }
            .build()
        val call = (if (useCache) cachedHttp else addonHttp).newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val result = response.use { res ->
                        runCatching {
                            if (!res.isSuccessful) throw StremioException("HTTP ${res.code}", res.code)
                            val body = res.body?.string().orEmpty()
                            runCatching { JsonParser.parseString(body) }
                                .getOrElse { throw StremioException("Not a Stremio addon response") }
                        }
                    }
                    if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
                }
            })
        }
    }

    companion object {
        /** A whole addon call, connect to last byte. */
        private const val CALL_TIMEOUT_S = 20L
        private const val API = "https://api.strem.io/api"
        private const val LINK_API = "https://link.stremio.com/api/v2"

        fun parseManifest(o: JsonObject): Manifest {
            val types = o.arr("types").mapNotNull { it.str() }
            val catalogs = o.arr("catalogs").mapNotNull { e ->
                val c = e as? JsonObject ?: return@mapNotNull null
                val extra = c.arr("extra").mapNotNull { it as? JsonObject }
                val names = extra.mapNotNull { it.str("name") } + c.arr("extraSupported").mapNotNull { it.str() }
                val required = extra.filter { it.bool("isRequired") }.mapNotNull { it.str("name") } +
                    c.arr("extraRequired").mapNotNull { it.str() }
                // Each extra with its options. The old manifest style lists the genres on the
                // catalog itself ("genres") next to extraSupported.
                val defs = LinkedHashMap<String, ExtraDef>()
                for (x in extra) {
                    val n = x.str("name") ?: continue
                    if (n !in defs) defs[n] = ExtraDef(n, n in required, x.arr("options").mapNotNull { it.str() })
                }
                for (n in names + required) if (n !in defs) {
                    defs[n] = ExtraDef(n, n in required, if (n == "genre") c.arr("genres").mapNotNull { it.str() } else emptyList())
                }
                CatalogDef(
                    type = c.str("type") ?: return@mapNotNull null,
                    id = c.str("id") ?: return@mapNotNull null,
                    name = c.str("name") ?: c.str("id")!!,
                    extras = names.distinct(), required = required.distinct(),
                    extraDefs = defs.values.toList(),
                )
            }
            val resources = o.arr("resources").mapNotNull { e ->
                when {
                    e.isJsonPrimitive -> ResourceDef(e.asString, null, null)
                    e is JsonObject -> ResourceDef(
                        e.str("name") ?: return@mapNotNull null,
                        e.get("types")?.let { _ -> e.arr("types").mapNotNull { it.str() } },
                        e.get("idPrefixes")?.let { _ -> e.arr("idPrefixes").mapNotNull { it.str() } },
                    )
                    else -> null
                }
            }
            return Manifest(
                id = o.str("id") ?: throw StremioException("Manifest has no id"),
                name = o.str("name") ?: o.str("id")!!,
                version = o.str("version").orEmpty(),
                description = o.str("description"),
                logo = o.str("logo"),
                types = types,
                idPrefixes = o.get("idPrefixes")?.let { _ -> o.arr("idPrefixes").mapNotNull { it.str() } },
                catalogs = catalogs,
                resources = resources,
                configurable = o.obj("behaviorHints")?.bool("configurable") == true,
            )
        }

        fun parsePreview(m: JsonObject, fallbackType: String): MetaPreview? {
            val id = m.str("id") ?: m.str("imdb_id") ?: return null
            val name = m.str("name") ?: return null
            return parsePreviewOf(m, fallbackType, id, name)
        }

        private fun parsePreviewOf(m: JsonObject, fallbackType: String, id: String, name: String) = MetaPreview(
            id = id,
            type = m.str("type") ?: fallbackType,
            name = Stremio.decodeEntities(name),
            poster = m.str("poster"),
            background = m.str("background"),
            logo = m.str("logo"),
            description = m.str("description")?.let(Stremio::decodeEntities),
            releaseInfo = m.str("releaseInfo") ?: m.str("year"),
            imdbRating = m.str("imdbRating")?.takeIf { it.isNotBlank() && it != "0" },
            genres = (m.arr("genres").ifEmpty { m.arr("genre") }).mapNotNull { it.str() },
            imdbId = listOfNotNull(m.str("imdb_id"), m.str("imdbId"), id).firstOrNull { it.startsWith("tt") },
            cast = people(m, "Cast", "cast"),
            director = people(m, "Directors", "director"),
            writers = people(m, "Writers", "writer", "writers"),
        )

        /**
         * The people of one role: the first of [keys] that names anyone (an array, or one string
         * of comma-separated names, as some addons send it), else the links of [linkCategory]
         * (Cinemeta's "Cast" / "Directors" / "Writers", singular accepted). Decoded, no blanks,
         * no repeats.
         */
        private fun people(m: JsonObject, linkCategory: String, vararg keys: String): List<String> {
            val named = keys.asSequence().map { k -> names(m.get(k)) }.firstOrNull { it.isNotEmpty() }
                ?: linkNames(m, linkCategory)
            return named.map { Stremio.decodeEntities(it).trim() }.filter { it.isNotEmpty() }.distinct()
        }

        private fun names(e: JsonElement?): List<String> {
            if (e is JsonArray) return e.mapNotNull { it.str() }
            if (e != null && e.isJsonPrimitive) return e.str()?.split(',').orEmpty()
            return emptyList()
        }

        /** The names of the links in [category] ("Directors" also takes "Director"). */
        private fun linkNames(m: JsonObject, category: String): List<String> {
            val singular = category.removeSuffix("s")
            return m.arr("links").mapNotNull { it as? JsonObject }
                .filter { l -> l.str("category").let { it.equals(category, true) || it.equals(singular, true) } }
                .mapNotNull { it.str("name") }
        }

        fun parseMeta(m: JsonObject, fallbackType: String): Meta? {
            val preview = parsePreview(m, fallbackType) ?: return null
            val videos = m.arr("videos").mapNotNull { e ->
                val v = e as? JsonObject ?: return@mapNotNull null
                Video(
                    id = v.str("id") ?: return@mapNotNull null,
                    title = Stremio.decodeEntities(v.str("title") ?: v.str("name") ?: ""),
                    season = v.str("season")?.toIntOrNull() ?: 0,
                    episode = (v.str("episode") ?: v.str("number"))?.toIntOrNull() ?: 0,
                    released = v.str("released") ?: v.str("firstAired"),
                    thumbnail = v.str("thumbnail"),
                    overview = (v.str("overview") ?: v.str("description"))?.let(Stremio::decodeEntities),
                    runtime = v.str("runtime")?.trim(),
                    rating = episodeRating(v.str("rating") ?: v.str("imdbRating")),
                )
            }
            // Every trailer, in order: trailerStreams' ids, else the older trailers[].source.
            val trailers = m.arr("trailerStreams").mapNotNull { (it as? JsonObject)?.str("ytId")?.trim() }
                .ifEmpty { m.arr("trailers").mapNotNull { (it as? JsonObject)?.str("source")?.trim() } }
                .filter { it.isNotEmpty() }.distinct()
            return Meta(
                preview = preview,
                runtime = m.str("runtime"),
                // One source of truth with the preview's people.
                cast = preview.cast,
                director = preview.director,
                videos = videos,
                trailer = trailers.firstOrNull(),
                imdbId = (m.str("imdb_id") ?: m.str("imdbId") ?: preview.id).takeIf { it.startsWith("tt") },
                // What the addon says, as it says it: a tmdb:-keyed id is read by the plugins themselves.
                tmdbId = (m.str("moviedb_id") ?: m.str("tmdb_id"))?.trim()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) },
                country = m.str("country") ?: m.arr("country").mapNotNull { it.str() }.joinToString(", ").ifEmpty { null },
                released = m.str("released"),
                status = m.str("status"),
                writers = preview.writers,
                awards = m.str("awards")?.takeIf { !it.equals("N/A", true) }?.let(Stremio::decodeEntities),
                certification = m.str("certification") ?: m.obj("app_extras")?.str("certification"),
                castMembers = m.obj("app_extras")?.arr("cast").orEmpty().mapNotNull { e ->
                    val c = e as? JsonObject ?: return@mapNotNull null
                    val name = c.str("name")?.let(Stremio::decodeEntities) ?: return@mapNotNull null
                    CastMember(name, c.str("character")?.let(Stremio::decodeEntities), c.str("photo"))
                },
                trailers = trailers,
            )
        }

        /**
         * A meta written back in the addons' own format, so [parseMeta] reads it again (the copies
         * StremioRepository keeps on disk). Through the same parser as an addon's answer, an old copy
         * can never hand the app a field missing that it expects.
         */
        fun metaJson(meta: Meta): JsonObject = JsonObject().apply {
            val p = meta.preview
            addProperty("id", p.id)
            addProperty("type", p.type)
            addProperty("name", p.name)
            addProperty("poster", p.poster)
            addProperty("background", p.background)
            addProperty("logo", p.logo)
            addProperty("description", p.description)
            addProperty("releaseInfo", p.releaseInfo)
            addProperty("imdbRating", p.imdbRating)
            add("genres", JsonArray().also { a -> p.genres.forEach { a.add(it) } })
            addProperty("runtime", meta.runtime)
            add("cast", JsonArray().also { a -> meta.cast.forEach { a.add(it) } })
            add("director", JsonArray().also { a -> meta.director.forEach { a.add(it) } })
            add("videos", JsonArray().also { a ->
                meta.videos.forEach { v ->
                    a.add(JsonObject().apply {
                        addProperty("id", v.id)
                        addProperty("title", v.title)
                        addProperty("season", v.season)
                        addProperty("episode", v.episode)
                        addProperty("released", v.released)
                        addProperty("thumbnail", v.thumbnail)
                        addProperty("overview", v.overview)
                        v.runtime?.let { addProperty("runtime", it) }
                        v.rating?.let { addProperty("rating", it) }
                    })
                }
            })
            // Every trailer, so the copies kept per profile have them all (the first stays first).
            val trailers = (listOfNotNull(meta.trailer) + meta.trailers).distinct()
            if (trailers.isNotEmpty()) add("trailerStreams", JsonArray().also { a ->
                trailers.forEach { t -> a.add(JsonObject().apply { addProperty("ytId", t) }) }
            })
            addProperty("imdb_id", meta.imdbId)
            addProperty("moviedb_id", meta.tmdbId)
            addProperty("country", meta.country)
            addProperty("released", meta.released)
            addProperty("status", meta.status)
            add("writer", JsonArray().also { a -> meta.writers.forEach { a.add(it) } })
            addProperty("awards", meta.awards)
            addProperty("certification", meta.certification)
            if (meta.castMembers.isNotEmpty()) add("app_extras", JsonObject().apply {
                add("cast", JsonArray().also { a ->
                    meta.castMembers.forEach { c ->
                        a.add(JsonObject().apply {
                            addProperty("name", c.name)
                            addProperty("character", c.character)
                            addProperty("photo", c.photo)
                        })
                    }
                })
            })
        }

        /** An episode's rating as sent, trimmed; null for none ("0", "0.0", "N/A"). */
        internal fun episodeRating(raw: String?): String? {
            val r = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) } ?: return null
            return r.takeIf { it.toDoubleOrNull()?.let { n -> n > 0.0 } ?: true }
        }

        private fun JsonElement.str(): String? =
            if (isJsonPrimitive) asString.takeIf { it.isNotBlank() } else null

        private fun JsonObject.str(k: String): String? = get(k)?.takeIf { !it.isJsonNull }?.str()
        private fun JsonObject.obj(k: String): JsonObject? = get(k) as? JsonObject
        private fun JsonObject.arr(k: String): List<JsonElement> = (get(k) as? JsonArray)?.toList().orEmpty()
        private fun JsonObject.bool(k: String): Boolean = runCatching { get(k)?.asBoolean }.getOrNull() == true
    }
}
