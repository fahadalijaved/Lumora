package com.fahadali.lumora.player.cast

import android.content.Context
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.launch

/**
 * Keeps the place of what was sent to the TV for as long as the TV plays it: every 10 s, and once
 * more as the session ends, the TV's position becomes the title's resume point (per profile, as on
 * the phone), even after the player has been closed. Casting used to lose the place: the phone
 * only knew where it had paused. The player asks [positionOn] before it takes over again.
 */
object CastSessionTracker {

    /** What is on the TV: the resume point it writes to, and the stream url it was sent as. */
    data class Item(val owner: Long, val url: String, val streamUrl: String, val meta: WatchProgressEntity)

    private var app: LumoraApp? = null
    private var item: Item? = null
    private var client: RemoteMediaClient? = null
    private var listening = false
    /** The account (Stremio sync) hears about it once a minute, not every 10 s. */
    private var pushedAt = 0L

    private val progress = RemoteMediaClient.ProgressListener { position, duration -> save(position, duration, final = false) }

    fun track(context: Context, session: CastSession, what: Item) {
        app = context.applicationContext as LumoraApp
        client?.removeProgressListener(progress)
        item = what
        pushedAt = System.currentTimeMillis()
        client = session.remoteMediaClient?.also { it.addProgressListener(progress, SAVE_EVERY_MS) }
        if (!listening) {
            Casting.context(context)?.sessionManager?.addSessionManagerListener(sessions, CastSession::class.java)
            listening = true
        }
    }

    /** Where the TV is in [url] (ms), when that is what it plays; null otherwise. */
    fun positionOn(session: CastSession, url: String?): Long? {
        val it = item?.takeIf { url != null && it.url == url } ?: return null
        val c = session.remoteMediaClient?.takeIf { c -> c.mediaInfo?.contentId == it.streamUrl } ?: return null
        return c.approximateStreamPosition.takeIf { pos -> pos > 0 }
    }

    private fun save(position: Long, duration: Long, final: Boolean) {
        val it = item ?: return
        val app = app ?: return
        // Something else is on the TV now (another app, another title): not ours to record.
        if (client?.mediaInfo?.contentId?.let { id -> id != it.streamUrl } == true) return
        if (position <= 0 || duration <= 0) return
        val now = System.currentTimeMillis()
        val push = final || now - pushedAt >= PUSH_EVERY_MS
        if (push) pushedAt = now
        app.appScope.launch {
            app.repository.saveProgress(
                it.owner, it.url, position, duration,
                it.meta.copy(positionMs = position, durationMs = duration), push = push,
            )
        }
    }

    private fun stop() {
        client?.removeProgressListener(progress)
        client = null
        item = null
    }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionEnding(s: CastSession) {
            // The last word before the TV goes.
            s.remoteMediaClient?.let { c -> save(c.approximateStreamPosition, c.streamDuration, final = true) }
        }
        override fun onSessionEnded(s: CastSession, error: Int) = stop()
        override fun onSessionStarting(s: CastSession) = Unit
        override fun onSessionStarted(s: CastSession, id: String) = Unit
        override fun onSessionStartFailed(s: CastSession, error: Int) = Unit
        override fun onSessionResuming(s: CastSession, id: String) = Unit
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = Unit
        override fun onSessionResumeFailed(s: CastSession, error: Int) = Unit
        override fun onSessionSuspended(s: CastSession, reason: Int) = Unit
    }

    private const val SAVE_EVERY_MS = 10_000L
    private const val PUSH_EVERY_MS = 60_000L
}
