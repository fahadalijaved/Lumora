package com.fahadali.lumora.data

import androidx.room.withTransaction
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.LumoraDatabase
import java.util.BitSet

/**
 * A playlist's list, saved in many small steps, and only what is new, changed or gone in it.
 *
 * It was one transaction: everything deleted and written again, minutes for a long list (200,000 titles). A page that opens
 * registers what it follows with the database, which is a write too, so until the import was done no page could open:
 * over to Stremio nothing happened, or IPTV went on showing Stremio (the owner, 2026-12-26, TV and phone). Now anybody gets
 * in between two steps, a title that is still there keeps its row (a resume point goes on pointing at it), and a daily
 * update that brings nothing new writes nothing.
 *
 * Half done (the app was closed) is not lost: the next refresh compares with what is there.
 */
internal class ListSaver private constructor(private val db: LumoraDatabase, private val playlistId: Long, private val before: LongArray) {
    private val channels = db.channels()
    private val kept = BitSet(before.size)

    /** The next rows of the list, in its order. */
    suspend fun save(rows: List<ChannelEntity>) {
        if (rows.isEmpty()) return
        if (before.isEmpty()) return channels.insertAll(rows)
        val there = HashMap<String, MutableList<ChannelEntity>>()
        rows.mapTo(LinkedHashSet()) { it.url }.chunked(KEYS).forEach { urls ->
            for (old in channels.byUrls(playlistId, urls)) {
                val i = before.binarySearch(old.id)
                if (i >= 0 && !kept[i]) there.getOrPut(old.url) { ArrayList(1) } += old
            }
        }
        val fresh = ArrayList<ChannelEntity>()
        val changed = ArrayList<ChannelEntity>()
        for (row in rows) {
            // One address can be in the list more than once (in two categories): its very row first, else the one in its category.
            val same = there[row.url]
            val old = same?.firstOrNull { it == row.copy(id = it.id) } ?: same?.firstOrNull { it.groupTitle == row.groupTitle } ?: same?.firstOrNull()
            if (old == null) {
                fresh += row
                continue
            }
            same!!.remove(old)
            kept.set(before.binarySearch(old.id))
            val now = row.copy(id = old.id)
            if (now != old) changed += now
        }
        if (fresh.isNotEmpty() || changed.isNotEmpty()) db.withTransaction {
            if (fresh.isNotEmpty()) channels.insertAll(fresh)
            if (changed.isNotEmpty()) channels.updateAll(changed)
        }
    }

    /** The whole list was saved: what it no longer has goes. */
    suspend fun dropGone() {
        var i = kept.nextClearBit(0)
        val gone = ArrayList<Long>(KEYS)
        while (i < before.size) {
            gone += before[i]
            if (gone.size == KEYS) {
                channels.deleteByIds(gone)
                gone.clear()
            }
            i = kept.nextClearBit(i + 1)
        }
        if (gone.isNotEmpty()) channels.deleteByIds(gone)
    }

    companion object {
        /** SQLite takes 999 values in one question on older devices. */
        private const val KEYS = 900

        suspend fun of(db: LumoraDatabase, playlistId: Long) =
            ListSaver(db, playlistId, db.channels().idsOf(playlistId).toLongArray().apply { sort() })
    }
}
