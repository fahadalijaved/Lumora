package com.fahadali.lumora.ui.main

import com.fahadali.lumora.data.db.PlaylistEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Cold start when the IPTV / Stremio question is still the default: wait for Room's playlists
 * table before skipping it, but never hold the splash if that table never answers.
 *
 * Pure so [StartupSourceRulesTest] holds the wait and the three next screens.
 */
object StartupSourceRules {

    /**
     * How long the splash may wait for the first non-null playlists list. After this the start
     * question goes up, as it did before this wait: the worst case is the old first screen, not
     * a splash with nothing to release it.
     */
    const val WAIT_MS = 2_000L

    /** What to put up once the table has answered, or given up. */
    enum class Next { CHOOSER, PROFILE_PICKER, HOME }

    /**
     * First non-null list from [raw], or null if it times out, ends without one, or throws (Room
     * failing to open, a migration). Cancellation still cancels.
     */
    suspend fun awaitPlaylists(
        raw: Flow<List<PlaylistEntity>?>,
        waitMs: Long = WAIT_MS,
    ): List<PlaylistEntity>? = try {
        withTimeoutOrNull(waitMs) { raw.first { it != null } }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * [playlists] null means the wait gave up: the chooser, as a first run used to get.
     * One unlocked row that is already the active source skips the question and lets Home
     * release the splash; a locked Stremio row (or "ask who's watching") opens the picker.
     */
    fun next(
        playlists: List<PlaylistEntity>?,
        activeId: Long,
        isLocked: (Long) -> Boolean,
        askProfile: Boolean,
    ): Next {
        val only = playlists?.singleOrNull()
        return when {
            only == null || only.id != activeId -> Next.CHOOSER
            only.isStremio && (isLocked(only.id) || askProfile) -> Next.PROFILE_PICKER
            else -> Next.HOME
        }
    }
}
