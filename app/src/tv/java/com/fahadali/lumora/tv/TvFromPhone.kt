package com.fahadali.lumora.tv

import android.content.Intent
import androidx.activity.ComponentActivity
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.sync.SyncHub
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * "Play on that device" (the owner, 2026-12-26), the TV's side: a paired phone sent a title, and it goes on here: the same
 * profile or playlist, the same source, the same place. Only while Lumora is open (SyncHub listens no longer than that).
 */
class TvFromPhone(private val app: LumoraApp) : SyncHub.Player {
    /** On the network's own thread: the phone waits for the answer. */
    override fun play(what: JsonObject): Boolean = runBlocking {
        fun text(k: String) = what.get(k)?.takeIf { it.isJsonPrimitive }?.asString
        fun long(k: String) = what.get(k)?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val url = text("url") ?: return@runBlocking false
        val pid = app.sync.playlistOf(text("owner").orEmpty()) ?: return@runBlocking false
        val front = app.frontActivity as? ComponentActivity ?: return@runBlocking false
        val row = app.database.channels().byUrl(pid, url)
        if (text("kind") == Kind.LIVE) {
            val ch = row ?: return@runBlocking false
            return@runBlocking start(front, TvPlayerActivity.intent(front, pid, ch.id, Kind.LIVE, null, false), null)
        }
        val at = long("at")
        val of = long("of")
        val title = text("title").orEmpty()
        val line = text("line").orEmpty()
        val page = row?.id
        // Where the player looks for it. Not told to the account: the phone did that already.
        val known = app.repository.progressFor(pid, url)
        val here = (known ?: WatchProgressEntity(url, 0, 0)).copy(
            positionMs = at, durationMs = of, updatedAt = System.currentTimeMillis(), playlistId = pid,
            title = known?.title ?: title, subtitle = known?.subtitle ?: line, poster = known?.poster ?: text("poster"), detailsChannelId = known?.detailsChannelId ?: page,
        )
        if (of > 0) app.repository.saveProgress(pid, url, at, of, here, push = false, recordFinish = false)
        val stream = text("stream")?.let { runCatching { Gson().fromJson(it, StreamItem::class.java) }.getOrNull() }
        val said = if (of > 0) app.getString(R.string.tv_sync_from_phone, TvSourcesRules.clock(at)) else null
        if (stream == null && url.startsWith("stremio:")) {
            // The phone played a file of its own: a source is picked here.
            withContext(Dispatchers.Main) { TvNav.resume(front, here) }
            return@runBlocking true
        }
        val item = TvPlayerActivity.QueueItem(title, line, url, text("poster"), page)
        val intent = TvPlayerActivity.queueIntent(front, pid, listOf(item), 0, stream?.let { mapOf(url to it) }.orEmpty())
        start(front, if (of > 0) intent.putExtra(TvPlayerActivity.EXTRA_START_AT, at) else intent, said)
    }

    private suspend fun start(front: ComponentActivity, intent: Intent, said: String?): Boolean = withContext(Dispatchers.Main) {
        if (front.isFinishing || front.isDestroyed) return@withContext false
        // A film that is on makes room: the player takes the new one in its own window.
        front.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
        if (said != null) TvNotice.show(front, said)
        true
    }

    override fun playing(): String = (app.frontActivity as? TvPlayerActivity)?.nowShown.orEmpty()
}
