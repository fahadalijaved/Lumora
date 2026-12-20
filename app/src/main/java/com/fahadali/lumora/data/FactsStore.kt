package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.TitleFactsDao
import com.fahadali.lumora.data.db.TitleFactsEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The titles' facts (B5, [TitleFacts]) for every page: kept in the title_facts table, the ones in
 * use in memory. Binds read [peek] (memory only, never blocks); pages [warm] what they show and
 * follow [changes] to rebind the titles whose facts arrived. Writers [put] what they learned
 * (merged with what is kept by [Facts.merge], so nothing is lost and a shallow source never
 * overwrites a deeper one); only facts that changed are written, so a refresh that learns
 * nothing new writes nothing (and grids paged from the facts join aren't invalidated for it).
 *
 * Stremio keys are looked up under owner 0 (every profile's), IPTV urls under their playlist
 * ([Facts.ownerOf]). Writes are one at a time ([put] merges against what the last one wrote).
 */
class FactsStore(
    private val dao: TitleFactsDao,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val lock = Any()

    /** The facts in use, the least recently used dropped first. */
    private val memory = object : LinkedHashMap<String, TitleFacts>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TitleFacts>?): Boolean = size > MEMORY
    }

    /** Titles the table was asked about and has nothing for (a page scrolled past them again asks nothing). */
    private val absent = object : LinkedHashMap<String, Unit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?): Boolean = size > ABSENT
    }

    private val writes = Mutex()

    @Volatile private var lastPrune = 0L

    private val _changes = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Urls whose facts arrived (read into memory by [warm]) or changed ([put]): rebind those, by payload. */
    val changes: SharedFlow<Set<String>> = _changes.asSharedFlow()

    private fun keyOf(owner: Long, url: String) = "$owner|$url"

    private fun inMemory(owner: Long, url: String): TitleFacts? = synchronized(lock) { memory[keyOf(owner, url)] }

    private fun isAbsent(owner: Long, url: String): Boolean = synchronized(lock) { absent.containsKey(keyOf(owner, url)) }

    /** [url]'s facts if they are in memory; null otherwise (then [warm] it). For binds: never blocks. */
    fun peek(playlistId: Long, url: String): TitleFacts? = inMemory(Facts.ownerOf(playlistId, url), url)

    /** [url]'s facts: from memory, else the table. Null when nothing is known. */
    suspend fun get(playlistId: Long, url: String): TitleFacts? {
        val owner = Facts.ownerOf(playlistId, url)
        inMemory(owner, url)?.let { return it }
        if (isAbsent(owner, url)) return null
        val e = withContext(io) { dao.get(owner, url) }
        synchronized(lock) { return remember(owner, url, e) }
    }

    /**
     * What the table said of one title, into memory, under [lock]. A [put] that finished while
     * the table was being read wins: its value is newer than what was read, and a title it just
     * wrote isn't "absent" (a later shallow put would then overwrite the row without merging).
     */
    private fun remember(owner: Long, url: String, e: TitleFactsEntity?): TitleFacts? {
        val key = keyOf(owner, url)
        memory[key]?.let { return it }
        if (e == null) {
            absent[key] = Unit
            return null
        }
        val f = Facts.fromEntity(e)
        memory[key] = f
        return f
    }

    /** The facts known of [urls], by url (in chunks of [CHUNK]: SQLite before Android 11 takes 999 parameters). */
    suspend fun getAll(playlistId: Long, urls: Collection<String>): Map<String, TitleFacts> = load(playlistId, urls).found

    private class Loaded(val found: Map<String, TitleFacts>, val read: Set<String>)

    private suspend fun load(playlistId: Long, urls: Collection<String>): Loaded {
        val found = HashMap<String, TitleFacts>()
        val missing = HashMap<Long, MutableList<String>>()
        synchronized(lock) {
            for (url in urls.toSet()) {
                val owner = Facts.ownerOf(playlistId, url)
                val key = keyOf(owner, url)
                val m = memory[key]
                when {
                    m != null -> found[url] = m
                    !absent.containsKey(key) -> missing.getOrPut(owner) { ArrayList() } += url
                }
            }
        }
        if (missing.isEmpty()) return Loaded(found, emptySet())
        val read = HashSet<String>()
        withContext(io) {
            for ((owner, list) in missing) {
                for (chunk in list.chunked(CHUNK)) {
                    val rows = dao.getAll(owner, chunk).associateBy { it.url }
                    synchronized(lock) {
                        for (url in chunk) {
                            val f = remember(owner, url, rows[url]) ?: continue
                            found[url] = f
                            read += url
                        }
                    }
                }
            }
        }
        return Loaded(found, read)
    }

    /**
     * Reads [urls]' facts into memory behind (on the store's scope) and announces the ones found on
     * [changes]. Nothing to do for titles already in memory or known to have none.
     */
    fun warm(playlistId: Long, urls: Collection<String>) {
        if (urls.isEmpty()) return
        val wanted = synchronized(lock) {
            urls.filter { url ->
                val key = keyOf(Facts.ownerOf(playlistId, url), url)
                !memory.containsKey(key) && !absent.containsKey(key)
            }
        }
        if (wanted.isEmpty()) return
        scope.launch {
            try {
                val loaded = load(playlistId, wanted)
                if (loaded.read.isNotEmpty()) _changes.emit(loaded.read)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("facts: warm failed", e)
            }
        }
    }

    /**
     * Stores what was learned: each title merged with what is kept ([Facts.merge]), and only the
     * ones that changed written (in chunks of [CHUNK], each one transaction), then memory updated
     * and the changed urls announced on [changes]. Two copies of one title in [list] (a film in
     * two catalogs) are merged first.
     */
    suspend fun put(list: Collection<TitleFacts>) {
        if (list.isEmpty()) return
        writes.withLock {
            val incoming = LinkedHashMap<String, TitleFacts>()
            for (f in list) {
                val key = keyOf(f.owner, f.url)
                incoming[key] = Facts.merge(incoming[key], f)
            }
            // What is kept: memory, else the table (titles known to have nothing are skipped).
            val kept = HashMap<String, TitleFacts>()
            val missing = HashMap<Long, MutableList<String>>()
            synchronized(lock) {
                for ((key, f) in incoming) {
                    val m = memory[key]
                    when {
                        m != null -> kept[key] = m
                        !absent.containsKey(key) -> missing.getOrPut(f.owner) { ArrayList() } += f.url
                    }
                }
            }
            if (missing.isNotEmpty()) withContext(io) {
                for ((owner, urls) in missing) for (chunk in urls.chunked(CHUNK)) {
                    for (e in dao.getAll(owner, chunk)) kept[keyOf(owner, e.url)] = Facts.fromEntity(e)
                }
            }
            val write = ArrayList<TitleFacts>()
            val same = ArrayList<TitleFacts>()
            for ((key, f) in incoming) {
                val old = kept[key]
                val merged = Facts.merge(old, f)
                if (old != null && Facts.sameFacts(old, merged)) same += old else write += merged
            }
            if (write.isNotEmpty()) withContext(io) {
                for (chunk in write.chunked(CHUNK)) dao.upsertAll(chunk.map(Facts::toEntity))
            }
            synchronized(lock) {
                for (f in same) memory[keyOf(f.owner, f.url)] = f
                for (f in write) {
                    val key = keyOf(f.owner, f.url)
                    memory[key] = f
                    absent.remove(key)
                }
            }
            if (write.isNotEmpty()) _changes.emit(write.mapTo(HashSet()) { it.url })
        }
    }

    /** [put] on the store's scope, for callers that can't suspend (a meta just fetched). Failures are logged. */
    fun putLater(list: Collection<TitleFacts>) {
        if (list.isEmpty()) return
        val copy = list.toList()
        scope.launch {
            try {
                put(copy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("facts: not stored", e)
            }
        }
    }

    /**
     * Drops facts unchanged for [KEEP_MS] that no channel row, resume point or favourite has the
     * url of any more (a title gone from every catalog). At most once every [PRUNE_EVERY_MS]: it
     * reads every channel's url.
     */
    suspend fun prune(now: Long) {
        if (now - lastPrune < PRUNE_EVERY_MS) return
        writes.withLock {
            if (now - lastPrune < PRUNE_EVERY_MS) return
            lastPrune = now
            val gone = withContext(io) { dao.prune(now - KEEP_MS) }
            if (gone > 0) synchronized(lock) {
                // Memory could still hold a deleted row, and a later put would think it stored.
                memory.clear()
                absent.clear()
            }
            if (gone > 0) PerfLog.log("facts: pruned $gone titles")
        }
    }

    /** A deleted playlist's own facts ([playlistId] is their owner; the Stremio titles' are everyone's). */
    suspend fun forget(playlistId: Long) {
        if (playlistId <= 0) return
        writes.withLock {
            withContext(io) { dao.deleteOwner(playlistId) }
            val prefix = "$playlistId|"
            synchronized(lock) {
                memory.keys.removeAll { it.startsWith(prefix) }
                absent.keys.removeAll { it.startsWith(prefix) }
            }
        }
    }

    /** Logcat, when there is one (JVM unit tests have no android.util.Log). */
    private fun warn(message: String, e: Throwable) {
        try {
            android.util.Log.w("Lumora", message, e)
        } catch (_: RuntimeException) {
        }
    }

    companion object {
        /** Titles kept in memory (a big grid's screenful plus the rows around it, many times over). */
        const val MEMORY = 4000
        private const val ABSENT = 8000

        /** Under SQLite's 999-parameter limit (API 26-30), with room to spare. */
        const val CHUNK = 500

        /** Facts nothing references are kept this long after they last changed. */
        const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        const val PRUNE_EVERY_MS = 24L * 60 * 60 * 1000
    }
}
