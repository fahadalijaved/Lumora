package com.fahadali.lumora.data.plugins

import android.content.Context
import com.fahadali.lumora.R
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A plugin failure a person reads (the Plugins page, a notice), as a string resource: the store
 * and the manifest reader have no Context, so whoever shows it puts it in words ([words],
 * [PluginStore.reason]). The app is being prepared for translation (2026-12-21): an English
 * sentence made here would stay English in every language.
 *
 * [text] is a string resource, or a plurals one when [quantity] is set.
 */
class PluginProblem(
    private val text: Int,
    private val args: List<Any> = emptyList(),
    private val quantity: Int? = null,
) : IOException() {
    fun words(context: Context): String {
        val a = args.toTypedArray()
        return if (quantity != null) context.resources.getQuantityString(text, quantity, *a) else context.getString(text, *a)
    }
}

/**
 * The plugin repositories this phone follows, which of their scrapers are on, and each scraper's
 * JavaScript, kept in `filesDir/plugins` (internal storage).
 *
 * - `state.json`: every repository's manifest AS IT WAS DOWNLOADED (re-read through
 *   [PluginManifests.parse] on start, so the manifest is the one source of truth and nothing is
 *   rebuilt from half-filled Gson objects), when it was read, the last refresh's error, the
 *   scrapers the user switched, and the master switch.
 * - `code/<repoKey>/<id>.js`: each scraper's file. A file that fails to download keeps the copy it
 *   had; a scraper the repository no longer lists loses its file.
 *
 * Global, not per profile: a repository is a source like an addon server, not a watch history.
 * Nothing here touches the network on its own at start-up: a refresh happens when the plugins are
 * used ([refreshDue]), on the Plugins page, or when asked.
 */
class PluginStore(
    private val dir: File,
    private val http: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * A repository's error in words, as it is kept and shown ([PluginRepo.error]): the app's
     * strings ([reason] with the app's Context). Unit tests, which have no resources, keep the
     * default and never read the words.
     */
    private val words: (Throwable) -> String = { it.message ?: it.javaClass.simpleName },
) {
    data class State(
        val loaded: Boolean = false,
        val repos: List<PluginRepo> = emptyList(),
        /** Scrapers the user switched (key -> on); the rest follow their repository's default. */
        val switched: Map<String, Boolean> = emptyMap(),
        /** The master switch: every plugin off without forgetting a repository. */
        val enabled: Boolean = true,
        /** Repositories being read right now (their urls). */
        val refreshing: Set<String> = emptySet(),
    ) {
        fun isOn(s: PluginScraper): Boolean = switched[s.key] ?: s.defaultOn

        /** The scrapers that answer for a Stremio [type] right now. */
        fun active(type: String): List<PluginScraper> =
            if (!enabled) emptyList() else repos.flatMap { it.scrapers }.filter { isOn(it) && it.supports(type) }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** One writer at a time: reads are the StateFlow. */
    private val lock = Mutex()

    /** Raw manifests by repository url, as last downloaded (what state.json keeps). */
    private val manifests = HashMap<String, String>()

    private val stateFile get() = File(dir, "state.json")
    private fun codeDir(repoUrl: String) = File(File(dir, "code"), PluginScraper.repoKey(repoUrl))
    private fun codeFile(s: PluginScraper) = File(codeDir(s.repoUrl), "${s.id}.js")

    /** Reads state.json once (off the main thread). Cheap to call again. */
    suspend fun ensureLoaded() {
        if (_state.value.loaded) return
        lock.withLock {
            if (_state.value.loaded) return
            withContext(io) { read() }
        }
    }

    private fun read() {
        val root = runCatching { JsonParser.parseString(stateFile.readText()).asJsonObject }.getOrNull()
        if (root == null) {
            _state.value = State(loaded = true)
            return
        }
        val repos = ArrayList<PluginRepo>()
        root.getAsJsonArray("repos")?.forEach { e ->
            val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val url = o.string("url") ?: return@forEach
            val manifest = o.string("manifest") ?: return@forEach
            val repo = runCatching { PluginManifests.parse(url, manifest) }.getOrNull() ?: return@forEach
            manifests[url] = manifest
            repos += repo.copy(updatedAt = o.get("updatedAt")?.asLong ?: 0L, error = o.string("error"))
        }
        val switched = HashMap<String, Boolean>()
        root.getAsJsonObject("switched")?.entrySet()?.forEach { (k, v) ->
            if (v.isJsonPrimitive) switched[k] = v.asBoolean
        }
        val enabled = root.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
        _state.value = State(loaded = true, repos = repos, switched = switched, enabled = enabled)
    }

    /** Writes state.json whole, through a temp file (Files.move: replaces on Windows too). */
    private fun write(s: State) {
        val root = JsonObject()
        val repos = JsonArray()
        for (r in s.repos) {
            val o = JsonObject()
            o.addProperty("url", r.url)
            o.addProperty("manifest", manifests[r.url] ?: continue)
            o.addProperty("updatedAt", r.updatedAt)
            r.error?.let { o.addProperty("error", it) }
            repos.add(o)
        }
        root.add("repos", repos)
        val switched = JsonObject()
        s.switched.forEach { (k, v) -> switched.addProperty(k, v) }
        root.add("switched", switched)
        root.addProperty("enabled", s.enabled)
        dir.mkdirs()
        val tmp = File(dir, "state.json.tmp")
        tmp.writeText(root.toString())
        Files.move(tmp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private suspend fun update(change: (State) -> State) {
        lock.withLock {
            val next = change(_state.value)
            _state.value = next
            withContext(io) { runCatching { write(next) } }
        }
    }

    /** Adds a repository by the URL the user typed, and reads it. The failure says why, in words. */
    suspend fun add(input: String): Result<PluginRepo> {
        ensureLoaded()
        val url = PluginManifests.normalizeUrl(input)
            ?: return Result.failure(PluginProblem(R.string.plugins_reason_not_web))
        if (_state.value.repos.any { it.url == url }) return Result.failure(PluginProblem(R.string.plugins_reason_already_added))
        return refresh(url, adding = true)
    }

    /**
     * Reads a repository's manifest and every scraper file in it. On a failure the repository
     * keeps what it had (its scrapers still run) and shows the error; adding one that fails adds
     * nothing.
     */
    suspend fun refresh(url: String, adding: Boolean = false): Result<PluginRepo> {
        ensureLoaded()
        _state.value = _state.value.copy(refreshing = _state.value.refreshing + url)
        try {
            val result = try {
                val text = withContext(io) { fetch(url, MAX_MANIFEST_BYTES) }
                val repo = PluginManifests.parse(url, text)
                if (repo.scrapers.isEmpty()) throw PluginProblem(R.string.plugins_reason_no_scrapers)
                val failed = withContext(io) { download(repo) }
                manifests[url] = text
                Result.success(
                    repo.copy(
                        updatedAt = now(),
                        error = if (failed == 0) null else words(
                            PluginProblem(R.plurals.plugins_some_not_downloaded, listOf(failed, repo.scrapers.size), quantity = repo.scrapers.size),
                        ),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            update { s ->
                val repos = s.repos.toMutableList()
                val i = repos.indexOfFirst { it.url == url }
                result.fold(
                    onSuccess = { repo -> if (i >= 0) repos[i] = repo else if (adding) repos += repo },
                    onFailure = { e -> if (i >= 0) repos[i] = repos[i].copy(error = words(e)) },
                )
                s.copy(repos = repos)
            }
            return result
        } finally {
            _state.value = _state.value.copy(refreshing = _state.value.refreshing - url)
        }
    }

    /** Reads again every repository not read in [maxAgeMs]. Failures stay on their repositories. */
    suspend fun refreshDue(maxAgeMs: Long = REFRESH_EVERY_MS) {
        ensureLoaded()
        val due = _state.value.repos.filter { now() - it.updatedAt >= maxAgeMs && it.url !in _state.value.refreshing }
        for (r in due) refresh(r.url)
    }

    suspend fun remove(url: String) {
        ensureLoaded()
        update { s ->
            val gone = s.repos.firstOrNull { it.url == url }
            manifests.remove(url)
            val keys = gone?.scrapers?.map { it.key }?.toSet().orEmpty()
            s.copy(repos = s.repos.filterNot { it.url == url }, switched = s.switched.filterKeys { it !in keys })
        }
        withContext(io) { codeDir(url).deleteRecursively() }
    }

    suspend fun setOn(scraper: PluginScraper, on: Boolean) {
        ensureLoaded()
        update { s -> s.copy(switched = s.switched + (scraper.key to on)) }
    }

    suspend fun setEnabled(on: Boolean) {
        ensureLoaded()
        update { s -> s.copy(enabled = on) }
    }

    /** A scraper's JavaScript, or null when it was never downloaded. */
    suspend fun code(scraper: PluginScraper): String? = withContext(io) {
        codeFile(scraper).takeIf { it.isFile }?.readText()
    }

    /** Every listed scraper's file, a few at a time. Returns how many failed. */
    private suspend fun download(repo: PluginRepo): Int = coroutineScope {
        val gate = Semaphore(DOWNLOADS_AT_ONCE)
        val folder = codeDir(repo.url).apply { mkdirs() }
        val failed = repo.scrapers.map { s ->
            async {
                gate.withPermit {
                    val fileUrl = PluginManifests.fileUrl(repo.url, s.filename) ?: return@withPermit 1
                    try {
                        val code = fetch(fileUrl, MAX_SCRIPT_BYTES)
                        val tmp = File(folder, "${s.id}.js.tmp")
                        tmp.writeText(code)
                        Files.move(tmp.toPath(), File(folder, "${s.id}.js").toPath(), StandardCopyOption.REPLACE_EXISTING)
                        0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        1
                    }
                }
            }
        }.awaitAll().sum()
        // Files of scrapers the repository no longer lists.
        val keep = repo.scrapers.mapTo(HashSet()) { "${it.id}.js" }
        folder.listFiles()?.forEach { if (it.name !in keep) it.delete() }
        failed
    }

    /** A text file over plain GET, refused past [maxBytes]. */
    private fun fetch(url: String, maxBytes: Long): String {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw PluginProblem(R.string.plugins_reason_http, listOf(response.code))
            val body = response.body ?: throw PluginProblem(R.string.plugins_reason_empty)
            if (body.contentLength() > maxBytes) throw PluginProblem(R.string.plugins_reason_too_large)
            val source = body.source()
            // request(n) is true when at least n bytes arrive: one past the limit is too many.
            if (source.request(maxBytes + 1)) throw PluginProblem(R.string.plugins_reason_too_large)
            return source.readUtf8()
        }
    }

    companion object {
        /** Repositories are read again after this (Nuvio's interval too). */
        const val REFRESH_EVERY_MS = 6L * 60 * 60 * 1000
        private const val MAX_MANIFEST_BYTES = 1L * 1024 * 1024
        private const val MAX_SCRIPT_BYTES = 8L * 1024 * 1024
        private const val DOWNLOADS_AT_ONCE = 4
        private const val USER_AGENT = "Lumora"

        /**
         * An exception as a short reason for the Plugins page, in the app's language. Any other
         * exception's own message (the system's or the server's) is shown as it came.
         */
        fun reason(context: Context, e: Throwable): String = when (e) {
            is PluginProblem -> e.words(context)
            is java.net.UnknownHostException -> context.getString(R.string.plugins_reason_no_connection)
            is java.net.SocketTimeoutException -> context.getString(R.string.plugins_reason_timeout)
            else -> e.message?.takeIf { it.isNotBlank() }?.take(160) ?: context.getString(R.string.plugins_reason_unreadable)
        }
    }

    private fun JsonObject.string(k: String): String? = get(k)?.takeIf { it.isJsonPrimitive }?.asString
}
