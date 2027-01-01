package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.EpisodeFeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where a title of My List stands. In the order the lists are offered in. */
enum class ListState { WATCHING, PLAN, HOLD, DONE, DROPPED }

/**
 * My List in states. They move by themselves: started is Watching, seen to the end is Completed, never started is Plan to
 * watch. One set by hand stays until the title is watched on ([Marked]). Dropped is the Dropped list's own
 * (PlaylistRepository.dropped). Kept per profile, the same on paired devices (FavouritesArea).
 */
class ListStates(private val prefs: SharedPreferences) {

    /** Set by hand at [at], with [ticks] of its episodes (or the film itself) ticked then. */
    data class Marked(val state: ListState, val at: Long, val ticks: Int)

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun key(profileId: Long) = "list_states_$profileId"

    fun of(profileId: Long): Map<String, Marked> = prefs.getString(key(profileId), null).orEmpty().split('\n')
        .mapNotNull { l -> l.split(SEP).takeIf { it.size == 2 }?.let { (url, m) -> read(m)?.let { url to it } } }.toMap()

    fun set(profileId: Long, url: String, mark: Marked?) {
        synchronized(this) {
            val now = of(profileId) - url + if (mark == null) emptyMap() else mapOf(url to mark)
            prefs.edit { putString(key(profileId), now.entries.joinToString("\n") { (u, m) -> u + SEP + write(m) }) }
        }
        _version.value++
    }

    companion object {
        private const val SEP = '\u001F'

        fun write(m: Marked) = "${m.state.name},${m.at},${m.ticks}"

        fun read(text: String): Marked? = text.split(',').takeIf { it.size == 3 }?.let { (s, at, n) ->
            Marked(ListState.entries.firstOrNull { it.name == s } ?: return null, at.toLongOrNull() ?: return null, n.toIntOrNull() ?: return null)
        }

        /** How many ticks each title has: a film its own, a show its episodes'. */
        fun ticks(watched: Set<String>): Map<String, Int> = watched.groupingBy { EpisodeFeed.showKeyOf(it) ?: it }.eachCount()

        /** When each title was last played, by its url (a show by its episodes), and by its row for a playlist's series. */
        class Played(resume: List<WatchProgressEntity>) {
            private val byUrl = HashMap<String, Long>()
            private val byRow = HashMap<Long, Long>()

            init {
                for (p in resume) {
                    byUrl.merge(EpisodeFeed.showKeyOf(p.url) ?: p.url, p.updatedAt, ::maxOf)
                    p.detailsChannelId?.takeIf { it > 0 }?.let { byRow.merge(it, p.updatedAt, ::maxOf) }
                }
            }

            fun at(url: String, row: Long): Long? = byUrl[url] ?: byRow[row]
        }

        /**
         * Where a title stands. [played]: in Continue watching since then; [ticks]: how much of it is ticked; [whole]: all of
         * it that is out is.
         */
        fun state(marked: Marked?, dropped: Boolean, played: Long?, ticks: Int, whole: Boolean): ListState = when {
            dropped -> ListState.DROPPED
            marked != null && ticks == marked.ticks && (played ?: 0) <= marked.at -> marked.state
            played != null -> ListState.WATCHING
            whole -> ListState.DONE
            ticks > 0 -> ListState.WATCHING
            else -> ListState.PLAN
        }
    }
}
