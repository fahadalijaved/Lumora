@file:OptIn(ExperimentalUnsignedTypes::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fahadali.lumora.data.plugins

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.define
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs one scraper: a fresh QuickJS for every run (nothing is shared between scrapers or kept
 * between runs), Lumora's environment first (assets/plugins/prelude.js), the scraper's file
 * wrapped as a CommonJS module, then `getStreams(tmdbId, mediaType, season, episode)`.
 *
 * Bounded every way it can be: [TIMEOUT_MS] for the whole run (the scraper's own awaits included),
 * [MEMORY_LIMIT] of heap, [atOnce] runs at a time across the app, and the host's own limits on what
 * it downloads ([PluginHost]). A scraper that throws, hangs or returns garbage answers with nothing
 * and its reason; it never takes the sources list down with it.
 */
object PluginRuntime {

    const val TIMEOUT_MS = 30_000L
    private const val MEMORY_LIMIT = 96L * 1024 * 1024
    private const val THREADS = 4

    /**
     * Runs at a time. A scraper mostly waits for a web page, so many can wait side by side on [THREADS] threads; with
     * four in all, one dead site held a quarter of the line for 30 seconds. Set once, before the first run.
     */
    @Volatile var atOnce = 10

    private val gate by lazy { Semaphore(atOnce) }
    private val engines = Dispatchers.IO.limitedParallelism(THREADS)

    /** What getStreams is called with. [mediaType]: "movie" or "tv". */
    data class Call(val tmdbId: String, val mediaType: String, val season: Int?, val episode: Int?)

    /**
     * One run's answer: the streams it returned (none on a failure), why it failed ([error]: the
     * scraper's own words, or Lumora's), whether it ran out of time ([timedOut]: the page says so
     * in the app's language, so no English is made here), and its console.
     */
    class Outcome(val streams: List<PluginStream>, val error: String?, val log: List<String>, val timedOut: Boolean = false, val limitMs: Long = TIMEOUT_MS) {
        val failed: Boolean get() = error != null || timedOut
    }

    /**
     * The libraries a scraper's [code] asks for, by the file each lives in under assets/plugins/lib.
     * cheerio is ~400 KB of JavaScript: only a scraper that names it pays to evaluate it.
     */
    fun libsFor(code: String): List<String> = buildList {
        if ("cheerio" in code) add("cheerio.js")
        if ("crypto-js" in code) add("crypto-js.js")
    }

    suspend fun run(
        scraperId: String,
        code: String,
        prelude: String,
        call: Call,
        fetcher: PluginHost.Fetcher,
        timeoutMs: Long = TIMEOUT_MS,
        /** Lent libraries to evaluate after the prelude: (file name, source) ([libsFor]). */
        libraries: List<Pair<String, String>> = emptyList(),
    ): Outcome =
        gate.withPermit {
            val host = PluginHost(fetcher, scraperId)
            val answer = CompletableDeferred<Pair<String, String>>()
            val result = withTimeoutOrNull(timeoutMs) {
                withContext(engines) {
                    val js = QuickJs.create(engines)
                    try {
                        js.memoryLimit = MEMORY_LIMIT
                        bind(js, host, call, answer)
                        js.evaluate<Any?>(prelude, filename = "lumora-prelude.js")
                        for ((name, source) in libraries) js.evaluate<Any?>(source, filename = name)
                        js.evaluate<Any?>(wrap(code), filename = "$scraperId.js")
                        // The call starts the scraper's async work and returns; its answer arrives
                        // through __lumora.done. Evaluating in a child lets the answer end the run
                        // even if the scraper leaves a timer or an interval going.
                        coroutineScope {
                            val evaluation = launch {
                                try {
                                    js.evaluate<Any?>(CALL, filename = "lumora-call.js")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    // Out of memory, a stack overflow: no answer will come.
                                    answer.complete("[]" to (e.message ?: e.javaClass.simpleName))
                                }
                            }
                            val (json, error) = answer.await()
                            evaluation.cancel()
                            json to error
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        "[]" to (e.message ?: e.javaClass.simpleName)
                    } finally {
                        runCatching { js.close() }
                    }
                }
            }
            val log = synchronized(host.log) { host.log.toList() }
            if (result == null) return@withPermit Outcome(emptyList(), null, log, timedOut = true, limitMs = timeoutMs)
            val (json, error) = result
            Outcome(PluginStream.parseAll(json), error.takeIf { it.isNotBlank() }, log)
        }

    private fun bind(js: QuickJs, host: PluginHost, call: Call, answer: CompletableDeferred<Pair<String, String>>) {
        val args = JsonObject().apply {
            addProperty("tmdbId", call.tmdbId)
            addProperty("mediaType", call.mediaType)
            call.season?.let { addProperty("season", it) }
            call.episode?.let { addProperty("episode", it) }
        }.toString()
        js.define("__lumora") {
            function("log") { a -> host.log(a.getOrNull(0)?.toString() ?: "log", a.getOrNull(1)?.toString().orEmpty()) }
            function("scraperId") { _ -> host.scraperId }
            function("args") { _ -> args }
            function("done") { a ->
                answer.complete((a.getOrNull(0)?.toString() ?: "[]") to (a.getOrNull(1)?.toString().orEmpty()))
                Unit
            }
            asyncFunction("sleep") { a -> delay((a.getOrNull(0) as? Number)?.toLong()?.coerceIn(0, TIMEOUT_MS) ?: 0L) }
            asyncFunction("fetch") { a -> host.fetch(a[0] as String) }
            function("bodyText") { a -> host.bodyText((a[0] as Number).toInt()) }
            function("bodyBytes") { a -> host.bodyBytes((a[0] as Number).toInt()) }
            function("random") { a -> host.random((a[0] as Number).toInt()) }
            function("digest") { a -> host.digest(a[0] as String, a[1] as UByteArray) }
            function("hmac") { a -> host.hmac(a[0] as String, a[1] as UByteArray, a[2] as UByteArray) }
            function("aes") { a ->
                host.aes(a[0] as String, a[1] as Boolean, a[2] as UByteArray, a[3] as UByteArray, a[4] as UByteArray, (a[5] as Number).toInt())
            }
            function("url") { a -> host.url(a[0]?.toString().orEmpty(), a.getOrNull(1)?.toString().orEmpty()) }
        }
    }

    /** The scraper's file as a CommonJS module (what Nuvio-format scrapers are written for). */
    private fun wrap(code: String): String =
        "var module = { exports: {} };\nvar exports = module.exports;\n(function () {\n$code\n})();\nvoid 0;\n"

    /** Calls getStreams and hands back its answer as JSON, or why there wasn't one. */
    private val CALL = """
        (async function () {
          try {
            var fn = (typeof module !== 'undefined' && module.exports && module.exports.getStreams) || globalThis.getStreams;
            if (typeof fn !== 'function') throw new Error('the scraper has no getStreams');
            var a = JSON.parse(__lumora.args());
            var r = await fn(a.tmdbId, a.mediaType, a.season == null ? undefined : a.season, a.episode == null ? undefined : a.episode);
            __lumora.done(JSON.stringify(Array.isArray(r) ? r : []), '');
          } catch (e) {
            __lumora.done('[]', String(e && e.message ? e.message : e));
          }
        })();
        void 0;
    """.trimIndent()
}

/** One stream a scraper returned, as Nuvio-format scrapers write them. */
data class PluginStream(
    val url: String?,
    val name: String?,
    val title: String?,
    val quality: String?,
    val size: String?,
    val language: String?,
    val headers: Map<String, String>,
    val infoHash: String?,
    val fileIdx: Int?,
    /** "hls" / "dash" when the scraper or the address says so and the address's ending doesn't (null: the player finds out). */
    val manifestType: String? = null,
) {
    companion object {
        /** A scraper never returns more than this many streams (past it, the rest are dropped). */
        private const val MAX_STREAMS = 200

        fun parseAll(json: String): List<PluginStream> {
            val array = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return emptyList()
            return array.asSequence()
                .mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                .mapNotNull(::parse)
                .take(MAX_STREAMS)
                .toList()
        }

        private fun parse(o: JsonObject): PluginStream? {
            fun s(k: String): String? = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
            val url = s("url")
            val hash = s("infoHash")?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{40}")) }
            val usable = url != null && (url.startsWith("https://") || url.startsWith("http://") || url.startsWith("magnet:"))
            if (!usable && hash == null) return null
            val headers = LinkedHashMap<String, String>()
            // Its own, or the way Stremio's addons nest them.
            val nested = o.obj("behaviorHints")?.obj("proxyHeaders")?.obj("request")
            for (from in listOfNotNull(nested, o.obj("headers"))) from.entrySet().forEach { (k, v) ->
                if (v.isJsonPrimitive && k.isNotBlank() && k.trim().lowercase() !in PLAYERS_OWN) headers[k.trim()] = v.asString
            }
            // A bare referer is how several scrapers say what the host needs.
            if (headers.keys.none { it.equals("referer", true) }) s("referer")?.let { headers["Referer"] = it }
            val size = o.get("size")?.takeIf { it.isJsonPrimitive }?.let { p ->
                if (p.asJsonPrimitive.isNumber) human(p.asLong) else p.asString.trim().takeIf { it.isNotEmpty() }
            }
            return PluginStream(
                url = url?.takeIf { usable },
                name = s("name") ?: s("provider"),
                title = s("title") ?: s("label"),
                quality = s("quality"),
                size = size,
                language = s("language") ?: s("lang"),
                headers = headers,
                infoHash = hash,
                manifestType = manifestOf(s("type") ?: s("format"), url),
                fileIdx = o.get("fileIdx")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
            )
        }

        private fun JsonObject.obj(k: String): JsonObject? = get(k)?.takeIf { it.isJsonObject }?.asJsonObject

        /** What belongs to one request, not to the film: copied from a scraper's own fetch they break the playing. */
        private val PLAYERS_OWN = setOf("range", "host", "connection", "content-length", "accept-encoding", "transfer-encoding", "content-type")

        internal fun manifestOf(said: String?, url: String?): String? {
            val t = said?.lowercase().orEmpty()
            val u = url?.lowercase().orEmpty()
            return when {
                t == "hls" || "m3u8" in t || "mpegurl" in t || ".m3u8" in u -> "hls"
                t == "dash" || t == "mpd" || "dash+xml" in t || ".mpd" in u -> "dash"
                else -> null
            }
        }

        private fun human(bytes: Long): String? = when {
            bytes <= 0 -> null
            bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
            else -> "%d MB".format(bytes / (1L shl 20))
        }
    }
}
