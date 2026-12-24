package com.fahadali.lumora.data.plugins

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.Manifest
import com.fahadali.lumora.data.stremio.ResourceDef
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.btih
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Plugins as the rest of Lumora sees them: every scraper that's on is a stream SOURCE, the same as
 * an addon, so the sources list groups it, counts it ("Searching… 2 of 5"), offers its retry, and
 * filters and ranks its streams like any other. It is a stand-in [Addon] whose manifest URL is
 * `lumora-plugin://<key>/manifest.json`: never stored, never synced to a Stremio account, never in
 * the addons list.
 *
 * The sources list asks them all. Autoplay asks them only when no addon has anything to play (or there is none): with
 * plugins alone, Play and the next episode found nothing.
 */
object Plugins {

    private const val SCHEME = "lumora-plugin://"
    private val ID_PREFIXES = listOf("tt", "tmdb:")

    private class Installed(
        val context: Context,
        val store: PluginStore,
        val fetcher: PluginHost.Fetcher,
        val scope: CoroutineScope,
        val health: PluginHealth,
    )

    @Volatile private var installed: Installed? = null

    /**
     * Called once from Application.onCreate, and costs it nothing: the HTTP client (lazy in
     * LumoraApp: building it is real work), the store and its small state file are all made on
     * [scope], off the main thread (start-up rule). Until then there are simply no plugin sources.
     */
    fun install(context: Context, http: () -> OkHttpClient, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch {
            if (installed != null) return@launch
            val client = http()
            val store = PluginStore(File(app.filesDir, "plugins"), client, words = { e -> PluginStore.reason(app, e) })
            val memory = app.getSystemService(android.app.ActivityManager::class.java)
            val tv = app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
            PluginRuntime.atOnce = if (memory?.isLowRamDevice == true) 3 else if (tv) 5 else 10
            installed = Installed(app, store, PluginHost.OkHttpFetcher(client), scope, PluginHealth(app.getSharedPreferences("plugin_health", Context.MODE_PRIVATE)))
            runCatching { store.ensureLoaded() }
        }
    }

    /** The store (null before [install]: the TV app and unit tests without it). */
    val store: PluginStore? get() = installed?.store

    fun isPlugin(a: Addon): Boolean = a.manifestUrl.startsWith(SCHEME)

    private val addons = ConcurrentHashMap<String, Addon>()

    /** Each scraper that's on and answers for [type], as a stream source. */
    fun streamAddons(type: String): List<Addon> {
        val ready = installed ?: return emptyList()
        return ready.health.ordered(ready.store.state.value.active(type)) { it.key }.map(::addonFor)
    }

    private fun addonFor(s: PluginScraper): Addon {
        val types = s.types.map { if (it == PluginScraper.TYPE_TV) "series" else "movie" }
        val cacheKey = "${s.key}|${s.name}|${s.version}|$types"
        return addons.getOrPut(cacheKey) {
            Addon(
                manifestUrl = "$SCHEME${s.key}/manifest.json",
                manifest = Manifest(
                    id = "lumora.plugin.${s.key}",
                    name = s.name,
                    version = s.version,
                    description = s.description,
                    logo = s.logo,
                    types = types,
                    idPrefixes = ID_PREFIXES,
                    catalogs = emptyList(),
                    resources = listOf(ResourceDef("stream", types, ID_PREFIXES)),
                    configurable = false,
                ),
            )
        }
    }

    private fun scraperOf(a: Addon): PluginScraper? {
        val key = a.manifestUrl.removePrefix(SCHEME).removeSuffix("/manifest.json")
        return installed?.store?.state?.value?.repos?.flatMap { it.scrapers }?.firstOrNull { it.key == key }
    }

    /** What a Stremio id asks for: a TMDB id (or the IMDb id to look it up from) and the episode. */
    internal data class Target(val tmdbId: String?, val imdbId: String?, val season: Int?, val episode: Int?)

    /** "tt0903747:1:2", "tmdb:1396:1:2", "tt1375666", "tmdb:27205"; null for anything else. */
    internal fun targetOf(id: String): Target? {
        val parts = id.split(':')
        return when {
            parts[0].startsWith("tt") -> Target(
                tmdbId = null,
                imdbId = parts[0],
                season = parts.getOrNull(1)?.toIntOrNull(),
                episode = parts.getOrNull(2)?.toIntOrNull(),
            )
            parts[0] == "tmdb" && parts.getOrNull(1)?.all(Char::isDigit) == true -> Target(
                tmdbId = parts[1],
                imdbId = null,
                season = parts.getOrNull(2)?.toIntOrNull(),
                episode = parts.getOrNull(3)?.toIntOrNull(),
            )
            else -> null
        }
    }

    private val tmdbIds = ConcurrentHashMap<String, String>()

    /** What a plugin found for a title a moment ago: the list opened again doesn't run it again. Only real finds. */
    private class Found(val at: Long, val items: List<StreamItem>)

    private val found = ConcurrentHashMap<String, Found>()

    private fun recent(key: String): List<StreamItem>? = found[key]?.takeIf { System.currentTimeMillis() - it.at in 0..FOUND_MS }?.items

    private fun keep(key: String, items: List<StreamItem>) {
        if (items.isEmpty()) return
        val now = System.currentTimeMillis()
        found.entries.removeAll { now - it.value.at !in 0..FOUND_MS }
        found[key] = Found(now, items)
    }

    /** Links scrapers find are often good for a short while only. */
    private const val FOUND_MS = 10 * 60_000L

    /**
     * A plugin source's streams for [id], or null when it failed (no TMDB id for the title, the
     * scraper threw or ran out of time): the sources list shows that as a failed source with a
     * retry, never as "no sources". [tmdbOf] finds a TMDB id from an IMDb id (the title's meta).
     */
    /** A scraper that never ran says why on the Plugins page, instead of failing without a word. */
    private fun skipped(scraper: PluginScraper, why: String): List<StreamItem>? {
        lastRun[scraper.key] = PluginRuntime.Outcome(emptyList(), why, emptyList())
        return null
    }

    suspend fun streams(
        a: Addon,
        type: String,
        id: String,
        tmdbOf: suspend (type: String, imdbId: String) -> String?,
    ): List<StreamItem>? {
        val ready = installed ?: return null
        val scraper = scraperOf(a) ?: return null
        // A repository not read for a while is read again in the background, for next time.
        ready.scope.launch { runCatching { ready.store.refreshDue() } }
        val target = targetOf(id) ?: return null
        val tmdb = target.tmdbId ?: target.imdbId?.let { imdb ->
            tmdbIds["$type:$imdb"] ?: try {
                tmdbOf(type, imdb)?.also { tmdbIds["$type:$imdb"] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } ?: return skipped(scraper, ready.context.getString(R.string.plugins_skip_no_tmdb))
        val kept = "${scraper.key}|${scraper.version}|$tmdb|$type|${target.season}|${target.episode}"
        recent(kept)?.let { return it }
        val code = ready.store.code(scraper) ?: return skipped(scraper, ready.context.getString(R.string.plugins_skip_no_code))
        val prelude = prelude(ready.context) ?: return skipped(scraper, ready.context.getString(R.string.plugins_skip_no_setup))
        val outcome = PluginRuntime.run(
            scraperId = scraper.id,
            code = code,
            prelude = prelude,
            call = PluginRuntime.Call(tmdb, PluginScraper.mediaTypeOf(type), target.season, target.episode),
            fetcher = ready.fetcher,
            timeoutMs = ready.health.timeoutMs(scraper.key),
            libraries = PluginRuntime.libsFor(code).mapNotNull { name -> lib(ready.context, name)?.let { name to it } },
        )
        lastRun[scraper.key] = outcome
        val failed = outcome.failed && outcome.streams.isEmpty()
        // Offline says nothing about the plugin.
        val online = ready.context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
        if (!failed || online) ready.health.note(scraper.key, failed)
        if (failed) return null
        return outcome.streams.mapNotNull { it.toItem(a.manifest.name) }.also { keep(kept, it) }
    }

    /** How often [key] failed in a row, and the ones that keep failing (the Plugins page). */
    fun failsOf(key: String): Int = installed?.health?.failsOf(key) ?: 0

    fun failing(s: PluginScraper): Boolean = failsOf(s.key) >= PluginHealth.SHAKY

    /** How [s] does here, in words (phone and TV): what it found last time, or why it didn't and how often in a row; null: not run yet. */
    fun howItDoes(context: Context, s: PluginScraper): String? {
        val run = lastRun[s.key]
        val fails = failsOf(s.key)
        val why = run?.let { o -> o.error ?: if (o.timedOut) context.getString(R.string.plugins_timed_out, o.limitMs / 1000) else null }
        return when {
            fails > 1 -> listOfNotNull(context.getString(R.string.plugins_fails, fails), why).joinToString(" \u00B7 ")
            why != null -> context.getString(R.string.plugins_last_error, why)
            run == null -> null
            run.streams.isEmpty() -> context.getString(R.string.plugins_found_none)
            else -> context.getString(R.string.plugins_works, run.streams.size)
        }
    }

    /** Each scraper's last run (its console and why it failed), for the Plugins page. */
    val lastRun = ConcurrentHashMap<String, PluginRuntime.Outcome>()

    @Volatile private var preludeText: String? = null

    private val libText = ConcurrentHashMap<String, String>()

    /** A lent library's source (assets/plugins/lib), read once and kept. */
    private fun lib(context: Context, name: String): String? =
        libText[name] ?: runCatching { context.assets.open("plugins/lib/$name").bufferedReader().use { it.readText() } }
            .getOrNull()?.also { libText[name] = it }

    private fun prelude(context: Context): String? =
        preludeText ?: runCatching { context.assets.open("plugins/prelude.js").bufferedReader().use { it.readText() } }
            .getOrNull()?.also { preludeText = it }

    /**
     * A scraper's stream in the shape every addon's takes. Stremio's convention: [StreamItem.name]
     * is the source and quality ("VidSrc\n1080p"), [StreamItem.title] the release and its facts.
     */
    internal fun PluginStream.toItem(sourceName: String): StreamItem? {
        val magnet = url?.takeIf { it.startsWith("magnet:") }
        val hash = infoHash ?: magnet?.let(::btih)
        val direct = url?.takeIf { !it.startsWith("magnet:") }
        if (direct == null && hash == null) return null
        val facts = listOfNotNull(size, language).joinToString(" · ").ifBlank { null }
        return StreamItem(
            addonName = sourceName,
            name = listOfNotNull(sourceName, quality).joinToString("\n"),
            title = listOfNotNull(title ?: name, facts).joinToString("\n").ifBlank { null },
            url = direct,
            infoHash = if (direct == null) hash else null,
            ytId = null,
            externalUrl = null,
            // The host saw a browser while the scraper looked: it must see the same one when the film is opened (as
            // "Lumora/0.1" many refused the very link they had just given).
            headers = if (direct == null || headers.keys.any { it.equals("user-agent", true) }) headers else headers + ("User-Agent" to PluginHost.BROWSER_UA),
            manifestType = manifestType,
            bingeGroup = null,
            filename = null,
            fileIdx = fileIdx,
        )
    }
}
