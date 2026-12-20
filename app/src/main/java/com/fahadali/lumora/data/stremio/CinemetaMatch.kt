package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.ui.common.Titles
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/**
 * IPTV films and series matched to their Cinemeta (IMDb) title, once and strictly (B10, the data
 * half): an IMDb id gives an IPTV page MetaHub's logo, a backdrop when the provider sent none, and
 * the Stremio meta's trailer. The provider's own info has no IMDb id.
 *
 * The rule (measured on 18 real titles, 2026-10-24: name + year gave exactly one right id for all
 * 17 that had a year):
 *  - Films and series only. NO YEAR = NO LOOKUP: the name alone was ambiguous (Leo: 3 hits,
 *    Napoleon 5, The Office 8). The year is the name's ("Dune (2021)", "Dune 2021") or the one the
 *    page passes (the provider info's release date).
 *  - Cinemeta's search for the CLEANED name (provider tags, quality words and the year taken off),
 *    one retry on a 5xx or a timeout (its search answered 504 once).
 *  - Accepted only when exactly ONE result has an equal [normalise]d name AND a year within ±1
 *    (Amélie is 2001 in one place, 2002 in another). Two Dunes, 1984 and 2021: the year tells them
 *    apart. Anything else: no match.
 *
 * Kept in filesDir/cinemeta_match.json under "playlistId|type|streamId" (never the url:
 * "xtream-series:<id>" repeats across providers): a match for 30 days, a "no match" for 7 (a new
 * film reaches Cinemeta later); a failure or a cancellation never. Loaded into memory once, so
 * [cached] answers synchronously when a page opens (once [preload] or the first [imdbFor] of the
 * run has read the file). At most two lookups at a time.
 *
 * Privacy: only the cleaned title is sent (never a url, a login or a stream id), and only when the
 * app has at least one Stremio profile: those users already talk to Cinemeta. About › Privacy
 * makes no "nothing else is contacted" claim this would break.
 */
object CinemetaMatch {

    private const val SEARCH_BASE = "https://v3-cinemeta.strem.io/catalog"
    private const val FILE_NAME = "cinemeta_match.json"
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** A match is good for a month; a "no match" for a week (Cinemeta lists new films later). */
    internal const val HIT_TTL_MS = 30 * DAY_MS
    internal const val MISS_TTL_MS = 7 * DAY_MS
    /** One search, connect to last byte. */
    private const val CALL_TIMEOUT_S = 10L
    private const val RETRY_DELAY_MS = 1_200L
    /** Older than this is not a film year (and keeps "Wonder Woman 1984"'s kind of numbers honest). */
    private const val MIN_YEAR = 1900

    private val gate = Semaphore(2)
    private val loading = Mutex()
    @Volatile private var store: MatchStore? = null

    /**
     * The IMDb id already known for this IPTV title (a match younger than 30 days), at once and
     * without asking anyone; null when none is known yet, when it is known to have none, or before
     * the file has been read this run. Main thread safe.
     */
    fun cached(playlistId: Long, kind: String, streamId: String): String? {
        val type = typeOf(kind) ?: return null
        return store?.hit(key(playlistId, type, streamId), System.currentTimeMillis())
    }

    /**
     * Reads the file into memory in the background, once a run, so [cached] can answer on the
     * first IPTV page too (call it early: the page's onCreate, or anywhere before a page opens).
     * Nothing is asked of Cinemeta. Cheap to call again.
     */
    fun preload(app: LumoraApp) {
        if (store != null) return
        app.appScope.launch {
            try {
                storeOf(File(app.filesDir, FILE_NAME))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PerfLog.log("cinemeta match: couldn't read the file ($e)")
            }
        }
    }

    /**
     * The IMDb id ("tt…") of an IPTV film / series ([kind]: Kind.MOVIE or Kind.SERIES; live: null),
     * looked up once (see the class comment): from memory or the file when known, else Cinemeta's
     * search. [rawName]: the provider's name as stored ("EN: Dune (2021) [4K]"); [year]: the
     * provider info's year when the name has none. Null: no year, no Stremio profile, no single
     * match, or the lookup failed (then it is asked again next time). Never call it on the
     * first-frame path: it may take a round trip. Cancellation is never swallowed.
     */
    suspend fun imdbFor(app: LumoraApp, playlistId: Long, kind: String, streamId: String, rawName: String, year: Int?): String? {
        val type = typeOf(kind) ?: return null
        if (streamId.isBlank()) return null
        val s = storeOf(File(app.filesDir, FILE_NAME))
        return resolve(app.http, s, key(playlistId, type, streamId), type, rawName, year, allowed = { hasStremioProfile(app) })
    }

    /** What one lookup came to. */
    internal sealed interface Outcome {
        data class Found(val imdbId: String) : Outcome
        object NoMatch : Outcome
        object Failed : Outcome
        /** Answered by the store while this one waited for its turn. */
        data class Known(val imdbId: String?) : Outcome
    }

    /** The cleaned name sent to Cinemeta and the year it must have (±1). */
    internal data class Query(val name: String, val year: Int)

    /**
     * [imdbFor] without Android: the store first, then (allowed, with a year) the lookup, and only
     * a real answer kept.
     */
    internal suspend fun resolve(
        http: OkHttpClient,
        store: MatchStore,
        key: String,
        type: String,
        rawName: String,
        year: Int?,
        allowed: suspend () -> Boolean,
        now: () -> Long = System::currentTimeMillis,
        retryDelayMs: Long = RETRY_DELAY_MS,
    ): String? {
        store.entry(key, now())?.let { return it.imdbId }
        val q = query(rawName, year, maxYear(now())) ?: return null
        if (!allowed()) return null
        val outcome = gate.withPermit {
            // Another page asked for the same title while this one waited.
            store.entry(key, now())?.let { return@withPermit Outcome.Known(it.imdbId) }
            lookup(http, type, q, retryDelayMs)
        }
        return when (outcome) {
            is Outcome.Known -> outcome.imdbId
            is Outcome.Found -> {
                store.put(key, outcome.imdbId, now())
                outcome.imdbId
            }
            Outcome.NoMatch -> {
                store.put(key, null, now())
                null
            }
            Outcome.Failed -> null
        }
    }

    /**
     * One search on Cinemeta for [q] (asked again once after a 5xx or a timeout), and [pick]'s
     * verdict on its answer. [Outcome.Failed] for anything that isn't an answer.
     */
    internal suspend fun lookup(http: OkHttpClient, type: String, q: Query, retryDelayMs: Long = RETRY_DELAY_MS): Outcome {
        val url = searchUrl(type, q.name)
        val t = PerfLog.now()
        var asked = 0
        while (true) {
            asked++
            val answer = try {
                http.fetchText(url, CALL_TIMEOUT_S)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // A timeout is worth a second try; no network (unknown host, refused) isn't.
                if (e is InterruptedIOException && asked == 1) {
                    delay(retryDelayMs)
                    continue
                }
                PerfLog.log("cinemeta match \"${q.name}\" (${q.year}): failed, ${e.javaClass.simpleName}")
                return Outcome.Failed
            }
            if (answer.code >= 500 && asked == 1) {
                delay(retryDelayMs)
                continue
            }
            if (answer.code != 200) {
                PerfLog.log("cinemeta match \"${q.name}\" (${q.year}): HTTP ${answer.code}")
                return Outcome.Failed
            }
            val metas = parseSearch(answer.body, type) ?: return Outcome.Failed
            val id = pick(metas, q)
            PerfLog.log("cinemeta match \"${q.name}\" (${q.year}): ${id ?: "no match"} of ${metas.size}, +${PerfLog.now() - t}ms")
            return if (id != null) Outcome.Found(id) else Outcome.NoMatch
        }
    }

    /**
     * The one IMDb id among [results] whose name [normalise]s to [q]'s and whose year is within
     * ±1 of [q]'s; null when none or more than one (two titles of the same name a year apart:
     * nobody can tell which). The same id listed twice counts once.
     */
    internal fun pick(results: List<MetaPreview>, q: Query): String? {
        val want = normalise(q.name)
        if (want.isEmpty()) return null
        return results.asSequence()
            .filterNot(Stremio::isPlaceholder)
            .filter { normalise(it.name) == want }
            .filter { m -> People.yearOf(m.releaseInfo)?.let { abs(it - q.year) <= 1 } == true }
            .mapNotNull { m -> (m.imdbId ?: m.id).substringBefore(':').takeIf { it.startsWith("tt") } }
            .distinct()
            .toList()
            .singleOrNull()
    }

    /**
     * The name to search for and the year to hold it to, or null: no usable year (none in the
     * name, none given, or outside 1900..[maxYear]) or nothing left of the name. The name's own
     * year wins: "(2021)" or "[2021]" anywhere at the end once quality tags are off, or a bare
     * "Dune 2021" / "Dune - 2021" (a bare number only when no year was given or it agrees with the
     * given one: "Blade Runner 2049" with 2017 keeps its 2049). Then [givenYear].
     */
    internal fun query(rawName: String, givenYear: Int?, maxYear: Int): Query? {
        val stripped = stripNoise(rawName)
        var base = stripped
        var year = Titles.year(stripped)?.toIntOrNull()?.takeIf { it in MIN_YEAR..maxYear }
        if (year == null) {
            // Before Titles.clean: it reads an all-caps "DUNE - 2021" as a provider tag and a title "2021".
            BARE_YEAR.find(stripped)?.let { m ->
                val bare = m.groupValues[1].toInt()
                val agrees = givenYear == null || abs(bare - givenYear) <= 1
                val rest = stripped.substring(0, m.range.first)
                if (bare in MIN_YEAR..maxYear && agrees && normalise(Titles.clean(rest)).isNotEmpty()) {
                    base = rest
                    year = bare
                }
            }
        }
        if (year == null) year = givenYear?.takeIf { it in MIN_YEAR..maxYear }
        // Provider tags and a "(2021)" off; "The Office (US)": Cinemeta knows it as "The Office".
        val name = COUNTRY.replace(Titles.clean(base), "").trim().trimEnd(*TRAILING_PUNCTUATION).trim().replace(SPACES, " ")
        val y = year ?: return null
        if (normalise(name).isEmpty()) return null
        return Query(name, y)
    }

    /**
     * The form two titles are compared in: entities decoded, a trailing (US) / (UK) dropped,
     * accents off (NFKD without its marks; æ, ø, ß spelled out), lower case, "&" as "and",
     * apostrophes gone ("Schindler's" = "Schindlers"), any other punctuation a space, spaces
     * collapsed. Letters outside Latin go too: an Arabic title normalises to "" (no lookup).
     */
    internal fun normalise(name: String): String {
        val decoded = COUNTRY.replace(Stremio.decodeEntities(name), "")
        val plain = MARKS.replace(Normalizer.normalize(decoded, Normalizer.Form.NFKD), "").lowercase(Locale.ROOT)
        val folded = StringBuilder(plain.length)
        for (c in plain) folded.append(FOLD[c] ?: c)
        return folded.toString()
            .replace("&", " and ")
            .replace(APOSTROPHES, "")
            .replace(NOT_ALNUM, " ")
            .replace(SPACES, " ")
            .trim()
    }

    /** Quality, language and source tags at the end of a provider's name ("Dune (2021) [4K] HEVC"). */
    internal fun stripNoise(raw: String): String {
        var s = raw.trim()
        while (true) {
            val next = listOf(TRAILING_TAGS, TRAILING_LANGUAGE, TRAILING_WORD)
                .fold(s) { acc, r -> r.replace(acc, "") }
                .trim().trimEnd('-', '|', '–', '—').trim()
            if (next == s || next.isEmpty()) return s
            s = next
        }
    }

    internal fun searchUrl(type: String, name: String): String =
        "$SEARCH_BASE/$type/top/search=" + URLEncoder.encode(name, "UTF-8").replace("+", "%20") + ".json"

    /**
     * A catalog answer's items, or null when it isn't one: an addon answers "nothing found" with
     * `{"metas":[]}`, so an answer without "metas" (an error object sent with a 200) is no answer
     * and must never be kept as a "no match" for a week.
     */
    internal fun parseSearch(body: String?, type: String): List<MetaPreview>? {
        if (body.isNullOrBlank()) return null
        return try {
            val root = JsonParser.parseString(body) as? JsonObject ?: return null
            val metas = root.get("metas") as? JsonArray ?: return null
            metas.mapNotNull { (it as? JsonObject)?.let { o -> StremioClient.parsePreview(o, type) } }
        } catch (e: Exception) {
            null
        }
    }

    internal fun key(playlistId: Long, type: String, streamId: String) = "$playlistId|$type|${streamId.trim()}"

    /** Films and series; everything else (live) has no Cinemeta twin. */
    private fun typeOf(kind: String): String? = when (kind.trim().lowercase(Locale.ROOT)) {
        Stremio.TYPE_MOVIE -> Stremio.TYPE_MOVIE
        Stremio.TYPE_SERIES -> Stremio.TYPE_SERIES
        else -> null
    }

    /** Next year at most: a provider lists a few titles before their release. */
    internal fun maxYear(now: Long): Int = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).year + 1

    private suspend fun storeOf(file: File): MatchStore {
        store?.let { return it }
        return loading.withLock {
            store ?: MatchStore.load(file, System.currentTimeMillis()).also { store = it }
        }
    }

    /** At least one Stremio profile: an IPTV-only user's titles never leave the phone. */
    private suspend fun hasStremioProfile(app: LumoraApp): Boolean = try {
        app.repository.getPlaylists().any { it.isStremio }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private val MARKS = Regex("\\p{M}+")
    private val SPACES = Regex("\\s+")
    private val NOT_ALNUM = Regex("[^a-z0-9]+")
    private val APOSTROPHES = Regex("['’‘ʼ`´]")
    private val COUNTRY = Regex("""\s*[(\[]\s*(?:US|UK|USA|GB)\s*[)\]]\s*$""", RegexOption.IGNORE_CASE)
    private val BARE_YEAR = Regex("""[\s._\-–—]+((?:19|20)\d{2})\s*$""")
    private val TRAILING_PUNCTUATION = charArrayOf('-', ':', '|', '–', '—', '.', ',', '/')
    /** Tags in brackets: "[4K]", "(FHD / MULTI)", "[Dual Audio]". */
    private const val NOISE =
        "4K|8K|UHD|FHD|HD|SD|HQ|HDR|HDR10|DV|HEVC|H\\.?264|H\\.?265|X264|X265|10BIT|2160P|1080P|720P|480P|" +
            "MULTI|MULTISUB|MULTI-SUB|SUB|SUBS|SUBBED|DUB|DUBBED|VOSTFR|VF|VO|DUAL|DUAL AUDIO|REMUX|BLURAY|" +
            "BLU-RAY|WEB|WEBRIP|WEB-DL|WEBDL|ATMOS|IMAX|EXTENDED|UNCUT|REMASTERED"
    /**
     * Tags that may stand bare at the end ("Dune 2021 4K"): only words no title ends with (no "Web":
     * Charlotte's Web; no "Sub", "Dub", "Extended").
     */
    private const val BARE_NOISE =
        "4K|8K|UHD|FHD|HD|SD|HDR|HDR10|HEVC|H\\.?264|H\\.?265|X264|X265|10BIT|2160P|1080P|720P|480P|" +
            "MULTI|MULTISUB|MULTI-SUB|VOSTFR|REMUX|BLURAY|BLU-RAY|WEBRIP|WEB-DL|WEBDL"
    private val TRAILING_TAGS = Regex(
        """\s*[\[(]\s*(?:$NOISE)(?:\s*[\s,/|+&-]\s*(?:$NOISE))*\s*[\])]\s*$""",
        RegexOption.IGNORE_CASE,
    )
    /** A language code in brackets, in capitals: "[EN]", "(AR)", "(MULTI)" is above. */
    private val TRAILING_LANGUAGE = Regex("""\s*[\[(][A-Z]{2,3}[\])]\s*$""")
    private val TRAILING_WORD = Regex("""[\s|\-–—]+(?:$BARE_NOISE)\s*$""", RegexOption.IGNORE_CASE)
    /** Letters NFKD leaves whole. */
    private val FOLD = mapOf(
        'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ß' to "ss", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i",
    )
}

/**
 * The matches kept on disk: [CinemetaMatch]'s memory and its file. A live [Entry] ([live]) answers;
 * an expired one is as good as none. Written whole after each new answer (a temp file moved over
 * the old with REPLACE_EXISTING: renameTo won't replace a file on Windows, where the tests run),
 * expired entries left out, the newest [MAX_ENTRIES] kept.
 */
internal class MatchStore(private val file: File?, entries: Map<String, Entry> = emptyMap()) {

    /** [imdbId] null: known to have no match. [at]: when it was learned (epoch ms). */
    data class Entry(val imdbId: String?, val at: Long)

    private val map = ConcurrentHashMap(entries)
    private val writing = Mutex()

    fun entry(key: String, now: Long): Entry? = map[key]?.takeIf { live(it, now) }

    fun hit(key: String, now: Long): String? = entry(key, now)?.imdbId

    val size: Int get() = map.size

    /** Kept in memory at once, on disk a moment later. A write that fails is only logged. */
    suspend fun put(key: String, imdbId: String?, now: Long) {
        map[key] = Entry(imdbId, now)
        save(now)
    }

    private suspend fun save(now: Long) {
        val f = file ?: return
        withContext(Dispatchers.IO) {
            writing.withLock {
                try {
                    val kept = map.entries.filter { live(it.value, now) }
                        .sortedByDescending { it.value.at }
                        .take(MAX_ENTRIES)
                    f.parentFile?.mkdirs()
                    val tmp = File(f.path + ".tmp")
                    tmp.writeText(toJson(kept.associate { it.key to it.value }))
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PerfLog.log("cinemeta match: couldn't save ($e)")
                }
            }
        }
    }

    companion object {
        const val MAX_ENTRIES = 4000

        /** Good for its time to live ([CinemetaMatch.HIT_TTL_MS] / [CinemetaMatch.MISS_TTL_MS]); a date from the future (the clock moved) by a day at most. */
        fun live(e: Entry, now: Long): Boolean {
            val age = now - e.at
            val ttl = if (e.imdbId != null) CinemetaMatch.HIT_TTL_MS else CinemetaMatch.MISS_TTL_MS
            return age < ttl && age > -24L * 60 * 60 * 1000
        }

        /** The file read back (missing or unreadable: empty), expired entries dropped. */
        suspend fun load(file: File, now: Long): MatchStore = withContext(Dispatchers.IO) {
            val entries = try {
                if (file.exists()) fromJson(file.readText()) else emptyMap()
            } catch (e: Exception) {
                emptyMap()
            }
            MatchStore(file, entries.filterValues { live(it, now) })
        }

        fun toJson(entries: Map<String, Entry>): String {
            val m = JsonObject()
            for ((k, e) in entries) {
                m.add(k, JsonObject().apply {
                    e.imdbId?.let { addProperty("tt", it) }
                    addProperty("at", e.at)
                })
            }
            return JsonObject().apply {
                addProperty("v", 1)
                add("m", m)
            }.toString()
        }

        fun fromJson(text: String): Map<String, Entry> {
            val root = JsonParser.parseString(text) as? JsonObject ?: return emptyMap()
            val m = root.get("m") as? JsonObject ?: return emptyMap()
            val out = HashMap<String, Entry>()
            for ((k, v) in m.entrySet()) {
                val o = v as? JsonObject ?: continue
                val at = o.get("at")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() } ?: continue
                val tt = o.get("tt")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.startsWith("tt") }
                out[k] = Entry(tt, at)
            }
            return out
        }
    }
}

/** An HTTP answer read whole: its code and its text. */
internal class HttpText(val code: Int, val body: String?)

/**
 * GET [url] as text, cancellable (the call is cancelled with the coroutine), the whole call held to
 * [timeoutS] seconds. Transport failures (a timeout is an InterruptedIOException) are thrown; any
 * HTTP answer comes back with its code.
 */
internal suspend fun OkHttpClient.fetchText(url: String, timeoutS: Long): HttpText {
    val req = Request.Builder().url(url).header("Accept", "application/json").build()
    val call = newCall(req)
    call.timeout().timeout(timeoutS, TimeUnit.SECONDS)
    return suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            try {
                call.cancel()
            } catch (_: Exception) {
            }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val read = try {
                    response.use { HttpText(it.code, it.body?.string()) }
                } catch (e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                    return
                }
                if (cont.isActive) cont.resume(read)
            }
        })
    }
}
