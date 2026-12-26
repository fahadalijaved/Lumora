package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.HiddenGroupDao
import com.fahadali.lumora.data.db.HiddenGroupEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The provider categories a playlist hides, and the ones pinned to the top in the user's order
 * (per playlist and kind). Every category list follows: PlaylistRepository.observeGroups maps the
 * provider's list through [apply]. Hidden is gone from everywhere (2026-12-26; it only left the category lists before): the
 * queries look at the hidden_groups table, which [mirror] keeps the same as what is stored here.
 */
class CategoryPrefs(private val prefs: SharedPreferences) {

    private val _version = MutableStateFlow(0)
    /** Moves on every change (the lists re-map). */
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun hiddenKey(playlistId: Long, kind: String) = "cat_hidden_${playlistId}_$kind"
    private fun pinnedKey(playlistId: Long, kind: String) = "cat_pinned_${playlistId}_$kind"

    fun hidden(playlistId: Long, kind: String): Set<String> = prefs.getStringSet(hiddenKey(playlistId, kind), emptySet()).orEmpty()

    fun pinned(playlistId: Long, kind: String): List<String> =
        prefs.getString(pinnedKey(playlistId, kind), null)?.split(SEP)?.filter { it.isNotEmpty() }.orEmpty()

    /** Every hidden category of every playlist, as the table has them. */
    private fun all(): Set<HiddenGroupEntity> = prefs.all.flatMapTo(HashSet()) { (key, value) ->
        val m = HIDDEN.matchEntire(key) ?: return@flatMapTo emptyList()
        (value as? Set<*>).orEmpty().map { HiddenGroupEntity(m.groupValues[1].toLong(), m.groupValues[2], it.toString()) }
    }

    /** The table as it is stored here: at the app's start (after an update, a restored backup) and after every change. */
    suspend fun mirror(dao: HiddenGroupDao) {
        val want = all()
        val have = dao.all().toSet()
        (have - want).toList().chunked(CHUNK).forEach { dao.remove(it) }
        (want - have).toList().chunked(CHUNK).forEach { dao.add(it) }
    }

    /** Only [show] of [names] stay ("Hide all but these"), or all of them do ([show] = null). */
    fun showOnly(playlistId: Long, kind: String, names: Collection<String>, show: Set<String>?) {
        prefs.edit {
            putStringSet(hiddenKey(playlistId, kind), if (show == null) emptySet() else names.filterNot { it in show }.toSet())
            if (show != null) putString(pinnedKey(playlistId, kind), pinned(playlistId, kind).filter { it in show }.joinToString(SEP))
        }
        _version.value++
    }

    fun setHidden(playlistId: Long, kind: String, name: String, hide: Boolean) {
        val now = hidden(playlistId, kind).toMutableSet().apply { if (hide) add(name) else remove(name) }
        prefs.edit {
            putStringSet(hiddenKey(playlistId, kind), now)
            // A hidden category isn't pinned any more.
            if (hide) putString(pinnedKey(playlistId, kind), pinned(playlistId, kind).filter { it != name }.joinToString(SEP))
        }
        _version.value++
    }

    /** Pinned (to the end of the pinned ones) or not; pinning shows it again. */
    fun setPinned(playlistId: Long, kind: String, name: String, pin: Boolean) {
        val list = pinned(playlistId, kind).filter { it != name }.let { if (pin) it + name else it }
        prefs.edit {
            putString(pinnedKey(playlistId, kind), list.joinToString(SEP))
            if (pin) putStringSet(hiddenKey(playlistId, kind), hidden(playlistId, kind) - name)
        }
        _version.value++
    }

    /** The pinned ones in a new order (dragged in Edit categories). */
    fun setPinnedOrder(playlistId: Long, kind: String, names: List<String>) {
        prefs.edit { putString(pinnedKey(playlistId, kind), names.joinToString(SEP)) }
        _version.value++
    }

    /** [groups] (the provider's order) as the user wants them: hidden ones out, pinned ones first. */
    fun apply(playlistId: Long, kind: String, groups: List<GroupCount>): List<GroupCount> {
        val hidden = hidden(playlistId, kind)
        val pinned = pinned(playlistId, kind)
        if (hidden.isEmpty() && pinned.isEmpty()) return groups
        val visible = groups.filter { it.name !in hidden }
        val byName = visible.associateBy { it.name }
        return pinned.mapNotNull { byName[it] } + visible.filter { it.name !in pinned }
    }

    companion object {
        /** The "kind" single channels are hidden under, by their address. */
        const val ONE = "url"

        /** Between pinned names (a character no category name has). */
        private const val SEP = "\u001F"
        private const val CHUNK = 200
        private val HIDDEN = Regex("cat_hidden_(\\d+)_(\\w+)")
    }
}
