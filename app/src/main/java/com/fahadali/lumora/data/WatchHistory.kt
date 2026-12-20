package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Stremio
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One title a profile watched to the end (P41). [key]: the film's url / Stremio key, or for an
 * episode its SHOW's (stremio:series:<id>, an Xtream show's row url): urls and keys, never row ids
 * (a refresh gives every row a new id). [kind]: [Kind.MOVIE] or [Kind.SERIES]. [lastEpisode]: for a
 * show, the episode finished last ("S2 · E8", "E5" without seasons). [finishedAt]: epoch millis.
 */
data class HistoryEntry(
    val key: String,
    val name: String,
    val poster: String?,
    val kind: String,
    val lastEpisode: String?,
    val finishedAt: Long,
)

/**
 * A profile's watch history (P41): what it finished, newest first, one entry per title (a show
 * finished again moves to the front with its newest episode), at most [CAP]. Kept in its own JSON
 * file (filesDir/history/<profileId>.json, [PlaylistRepository.history]), read and written off the
 * main thread; changes show in [entries] at once. The file is replaced whole, through a temp file
 * and Files.move (File.renameTo won't replace a file on Windows, where the unit tests run).
 *
 * Recorded where a title is ticked at its end (PlaylistRepository.saveProgress' credits branch):
 * ticks set by hand and Trakt imports never reach it and stay out of the history. The first time
 * a profile has no file, it starts from its last finished film and show (lastFinished).
 */
class WatchHistory internal constructor(
    private val file: File,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** The entries a profile with no file yet starts with (read on [io]). */
    private val seed: () -> List<HistoryEntry>,
) {
    private val lock = Any()
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private val _ready = MutableStateFlow(false)

    /** Newest first. Empty until the file has been read ([ready]). */
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    /** True once the file has been read (a page can shimmer until then instead of saying "empty"). */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    // Guarded by [lock]: changes made before the file was read wait for it.
    private var loaded = false
    private var gone = false
    private val queued = ArrayList<(List<HistoryEntry>) -> List<HistoryEntry>>()

    private val writing = Mutex()
    /** What the file holds (by identity), so a write that changes nothing is skipped. */
    @Volatile private var written: List<HistoryEntry>? = null

    init {
        scope.launch(io) { load() }
    }

    /**
     * [e] at the front (an entry with its key moves there). The credits save every few seconds:
     * the same title and episode again within [RESAVE_MS] changes nothing.
     */
    fun record(e: HistoryEntry) {
        if (e.key.isBlank() || e.name.isBlank()) return
        change { list -> withRecorded(list, e) }
    }

    fun remove(key: String) = change { list -> if (list.none { it.key == key }) list else list.filter { it.key != key } }

    fun clear() = change { list -> if (list.isEmpty()) list else emptyList() }

    /** The [n] newest (e.g. "Because you watched" seeds). Empty until [ready]: see [loaded]. */
    fun latest(n: Int): List<HistoryEntry> = if (n <= 0) emptyList() else entries.value.take(n)

    /** The entries once the file has been read. */
    suspend fun loaded(): List<HistoryEntry> {
        ready.first { it }
        return entries.value
    }

    /** The profile is gone: forget everything and delete its file. */
    internal suspend fun delete() {
        synchronized(lock) {
            gone = true
            queued.clear()
            _entries.value = emptyList()
        }
        writing.withLock {
            file.delete()
            tempFile().delete()
        }
    }

    private fun change(op: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val changed = synchronized(lock) {
            if (gone) return
            if (!loaded) {
                queued += op
                return
            }
            val before = _entries.value
            val after = op(before)
            if (after === before) false else {
                _entries.value = after
                true
            }
        }
        if (changed) scheduleWrite()
    }

    private fun load() {
        val disk = read()
        val start = disk ?: try {
            normalise(seed())
        } catch (e: Exception) {
            warn("history: no seed", e)
            emptyList()
        }
        val write = synchronized(lock) {
            if (gone) return
            var list = start
            for (op in queued) list = op(list)
            val changedHere = queued.isNotEmpty() || (disk == null && list.isNotEmpty())
            queued.clear()
            loaded = true
            if (disk != null && list === disk) written = disk
            _entries.value = list
            _ready.value = true
            changedHere
        }
        if (write) scheduleWrite()
    }

    /** The file's entries; null when there is no file (a new profile); empty when it can't be read. */
    private fun read(): List<HistoryEntry>? {
        if (!file.exists()) return null
        return try {
            parse(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            warn("history: unreadable, starting empty", e)
            emptyList()
        }
    }

    private fun scheduleWrite() {
        scope.launch(io) {
            writing.withLock {
                val snapshot = synchronized(lock) { if (gone) null else _entries.value } ?: return@withLock
                if (snapshot === written) return@withLock
                try {
                    val dir = file.parentFile
                    dir?.mkdirs()
                    val tmp = tempFile()
                    tmp.writeText(toJson(snapshot), Charsets.UTF_8)
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    written = snapshot
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Still in memory; the next change writes it again.
                    warn("history: not saved", e)
                }
            }
        }
    }

    private fun tempFile() = File(file.parentFile, file.name + ".tmp")

    companion object {
        /** Entries kept per profile. */
        const val CAP = 300

        /** The same title and episode recorded again within this long is the same finish (the credits). */
        const val RESAVE_MS = 10 * 60_000L

        /** A profile's first history: its last finished film and show (PlaylistRepository.lastFinished). */
        fun seedFrom(last: LastFinished): List<HistoryEntry> = listOfNotNull(
            last.movie?.let { HistoryEntry(it.key, it.title, it.poster, Kind.MOVIE, null, it.at) },
            last.series?.let { HistoryEntry(it.key, it.title, it.poster, Kind.SERIES, null, it.at) },
        ).sortedByDescending { it.finishedAt }

        /**
         * The show an episode belongs to, as a history key: a Stremio episode's
         * (stremio:series:<show id>, or the show row it opens, [linkedUrl], when that is a Stremio
         * key), an Xtream episode's show row url ([linkedUrl]). Null for a Stremio film, or an
         * Xtream episode that doesn't know its show.
         */
        fun showKey(episodeUrl: String, linkedUrl: String?): String? {
            val parsed = Stremio.parseKey(episodeUrl)
            if (parsed != null) {
                if (parsed.first != Stremio.TYPE_SERIES) return null
                return linkedUrl?.takeIf { it.startsWith("stremio:") }
                    ?: Stremio.key(Stremio.TYPE_SERIES, Stremio.showIdOf(parsed.second))
            }
            return linkedUrl?.takeIf { it.isNotBlank() }
        }

        /**
         * "S2 · E8" ("E5" for a show without seasons) for an episode: from a Stremio key
         * ("stremio:series:tt1:2:8", "stremio:series:kitsu:7442:5"), else from the labels the player
         * saved with an Xtream episode ("S1 · E3"; "3. Title" under "Show · Season 1"). Null when
         * neither says.
         */
        fun episodeLabel(url: String, title: String?, subtitle: String?): String? {
            val (season, number) = episodeOf(url, title, subtitle) ?: return null
            return if (season > 0) "S$season · E$number" else "E$number"
        }

        private fun episodeOf(url: String, title: String?, subtitle: String?): Pair<Int, Int>? {
            Stremio.parseKey(url)?.let { (type, id) ->
                if (type != Stremio.TYPE_SERIES) return null
                // tt0944947:1:3 (IMDb ids are one part), tmdb:1399:1:3, kitsu:7442:5 (no season).
                val parts = id.split(':')
                val rest = parts.drop(if (parts[0].startsWith("tt")) 1 else 2).map { it.toIntOrNull() ?: return null }
                return when (rest.size) {
                    2 -> rest[0] to rest[1]
                    1 -> 0 to rest[0]
                    else -> null
                }
            }
            SHORT.find(title.orEmpty())?.let { m ->
                val s = m.groupValues[1].toIntOrNull() ?: return null
                val e = m.groupValues[2].toIntOrNull() ?: return null
                return s to e
            }
            val number = NUMBERED.find(title.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val season = subtitle?.substringAfterLast(" · ", "")?.filter(Char::isDigit)?.toIntOrNull() ?: 0
            return season to number
        }

        private val SHORT = Regex("""S(\d+) · E(\d+)""")
        private val NUMBERED = Regex("""^(\d+)\. """)

        /** [e] recorded into [list] (see [record]); [list] itself when nothing changes. */
        internal fun withRecorded(list: List<HistoryEntry>, e: HistoryEntry): List<HistoryEntry> {
            val old = list.firstOrNull { it.key == e.key }
            if (old != null && list.first().key == e.key && old.lastEpisode == e.lastEpisode &&
                e.finishedAt >= old.finishedAt && e.finishedAt - old.finishedAt < RESAVE_MS
            ) return list
            // A finish that knows no poster keeps the one the title had.
            val merged = if (old != null && e.poster.isNullOrBlank()) e.copy(poster = old.poster) else e
            val out = ArrayList<HistoryEntry>(minOf(list.size + 1, CAP))
            out += merged
            for (x in list) {
                if (out.size >= CAP) break
                if (x.key != e.key) out += x
            }
            return out
        }

        /** Newest first, one per key, at most [CAP], none without a key or a name. */
        internal fun normalise(list: List<HistoryEntry>): List<HistoryEntry> =
            list.filter { it.key.isNotBlank() && it.name.isNotBlank() }
                .sortedByDescending { it.finishedAt }
                .distinctBy { it.key }
                .take(CAP)

        internal fun toJson(list: List<HistoryEntry>): String {
            val a = JsonArray()
            for (e in list) a.add(JsonObject().apply {
                addProperty("key", e.key)
                addProperty("name", e.name)
                e.poster?.let { addProperty("poster", it) }
                addProperty("kind", e.kind)
                e.lastEpisode?.let { addProperty("lastEpisode", it) }
                addProperty("finishedAt", e.finishedAt)
            })
            return a.toString()
        }

        internal fun parse(text: String): List<HistoryEntry> {
            val a = JsonParser.parseString(text) as? JsonArray ?: return emptyList()
            return normalise(a.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                fun str(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                val at = try {
                    o.get("finishedAt")?.takeIf { it.isJsonPrimitive }?.asLong
                } catch (_: Exception) {
                    null
                } ?: return@mapNotNull null
                HistoryEntry(
                    key = str("key") ?: return@mapNotNull null,
                    name = str("name") ?: return@mapNotNull null,
                    poster = str("poster"),
                    kind = str("kind") ?: Kind.MOVIE,
                    lastEpisode = str("lastEpisode"),
                    finishedAt = at,
                )
            })
        }

        /** android.util.Log, which isn't there in the JVM unit tests. */
        private fun warn(message: String, e: Throwable) {
            try {
                android.util.Log.w("Lumora", message, e)
            } catch (_: RuntimeException) {
            }
        }
    }
}
