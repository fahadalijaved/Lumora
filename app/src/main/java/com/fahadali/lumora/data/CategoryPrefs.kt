package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.db.GroupCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The provider categories a playlist hides, and the ones pinned to the top in the user's order
 * (per playlist and kind). Every category list follows: PlaylistRepository.observeGroups maps the
 * provider's list through [apply]. Hidden categories only leave the category lists: their
 * channels are still in All channels, search and zapping.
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

    private companion object {
        /** Between pinned names (a character no category name has). */
        const val SEP = "\u001F"
    }
}
