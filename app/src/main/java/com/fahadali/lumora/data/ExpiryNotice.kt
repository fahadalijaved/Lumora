package com.fahadali.lumora.data

import android.content.SharedPreferences
import com.fahadali.lumora.data.db.PlaylistEntity

/**
 * An IPTV subscription that is about to end, or has (P47). Xtream accounts only: the server says
 * when (`expiresAt`, epoch millis; null or 0 = unlimited). M3U playlists and Stremio profiles never
 * end. Home's notice (R2-14) and the notifications (R2-13) read this.
 *
 * Within [SOON_DAYS] days the notice shows, at most once per step: 7, 3 and 1 days left, and 0
 * once it has ended. Putting it away ([dismiss]) holds for that step only, so it comes back at
 * the next one; a renewal (a new end date) starts again.
 */
object ExpiryNotice {

    enum class State { OK, SOON, EXPIRED }

    /** How near [SOON] starts, in days. */
    const val SOON_DAYS = 7

    /**
     * Days until [p] ends, rounded up (ends in 5 hours: 1); 0 or less once it has ended (-1: ended
     * a day or two ago). Null: no end date (not Xtream, unlimited, or not known yet).
     */
    fun daysLeft(p: PlaylistEntity, now: Long = System.currentTimeMillis()): Int? {
        val end = endOf(p) ?: return null
        return Math.floorDiv(end - now + DAY_MS - 1, DAY_MS).toInt()
    }

    fun state(p: PlaylistEntity, now: Long = System.currentTimeMillis()): State {
        val days = daysLeft(p, now) ?: return State.OK
        return when {
            days <= 0 -> State.EXPIRED
            days <= SOON_DAYS -> State.SOON
            else -> State.OK
        }
    }

    /** The step [p] is at: 7, 3 or 1 days left, 0 once ended; null while it is [State.OK]. */
    fun threshold(p: PlaylistEntity, now: Long = System.currentTimeMillis()): Int? {
        val days = daysLeft(p, now) ?: return null
        return when {
            days <= 0 -> 0
            days <= 1 -> 1
            days <= 3 -> 3
            days <= SOON_DAYS -> SOON_DAYS
            else -> null
        }
    }

    /** Whether the notice for [p]'s current step was put away (false while there is none). */
    fun dismissed(prefs: SharedPreferences, p: PlaylistEntity, now: Long = System.currentTimeMillis()): Boolean {
        val mark = markOf(p, now) ?: return false
        return prefs.getString(KEY_DISMISSED + p.id, null) == mark
    }

    /** Puts away the notice for [p]'s current step (nothing while there is none). */
    fun dismiss(prefs: SharedPreferences, p: PlaylistEntity, now: Long = System.currentTimeMillis()) {
        val mark = markOf(p, now) ?: return
        prefs.edit().putString(KEY_DISMISSED + p.id, mark).apply()
    }

    /** The end date and the step: a renewal (another end date) is a new notice. */
    private fun markOf(p: PlaylistEntity, now: Long): String? {
        val end = endOf(p) ?: return null
        val step = threshold(p, now) ?: return null
        return "$end:$step"
    }

    private fun endOf(p: PlaylistEntity): Long? =
        if (!p.isXtream || p.isStremio) null else p.expiresAt?.takeIf { it > 0 }

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val KEY_DISMISSED = "r2_expiry_dismissed_"
}
