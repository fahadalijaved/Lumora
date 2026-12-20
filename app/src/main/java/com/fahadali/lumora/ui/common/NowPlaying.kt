package com.fahadali.lumora.ui.common

import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.epg.EpgRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Now on" lookups for live channel rows. Rows ask while binding; misses are batched into one
 * query a frame later (so a fling costs a handful of indexed queries, not one per row) and
 * [onUpdated] lets the list rebind. Entries live until their programme ends.
 */
class NowPlaying(
    private val scope: CoroutineScope,
    private val epg: EpgRepository,
    private val playlistId: () -> Long,
    private val onUpdated: () -> Unit,
) {
    private val cache = HashMap<String, ProgrammeEntity?>()
    private val pending = LinkedHashSet<String>()
    private var scheduled = false

    /** Current programme for [key] (a channel's tvg-id), or null (unknown yet / nothing on). */
    fun get(key: String?): ProgrammeEntity? {
        if (key.isNullOrBlank()) return null
        if (cache.containsKey(key)) {
            val p = cache[key]
            if (p == null || p.endMs > System.currentTimeMillis()) return p
            cache.remove(key) // finished: look up what's on now
        }
        pending += key
        schedule()
        return null
    }

    /** Forget everything (e.g. after the guide was refreshed or when coming back to the screen). */
    fun clear() = cache.clear()

    private fun schedule() {
        if (scheduled) return
        scheduled = true
        scope.launch {
            delay(BATCH_DELAY_MS)
            val keys = pending.toList()
            pending.clear()
            scheduled = false
            if (keys.isEmpty()) return@launch
            val now = System.currentTimeMillis()
            val found = runCatching { epg.programmesFor(playlistId(), keys, now, now + 1) }.getOrDefault(emptyList())
                .filter { it.startMs <= now && it.endMs > now }
                .associateBy { it.channelKey }
            keys.forEach { cache[it] = found[it] }
            if (found.isNotEmpty()) onUpdated()
        }
    }

    private companion object {
        const val BATCH_DELAY_MS = 32L
    }
}
