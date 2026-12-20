package com.fahadali.lumora.ui.common

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityOptionsCompat
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.m3e.components.TileLaunch
import com.fahadali.lumora.ui.stremio.ResumeChoice
import com.fahadali.lumora.ui.stremio.SourcesSheet
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/** One place that decides what tapping a channel / movie / series / resume card does. */
object Navigator {

    /**
     * The view that was just tapped (poster, card, hero). The next screen zooms out of it (iOS-style
     * "open from where you touched"). Set with [from] right before navigating; used once.
     */
    private var source: WeakReference<View>? = null
    private var sourceAt = 0L

    fun from(v: View): Navigator {
        source = WeakReference(v)
        sourceAt = SystemClock.uptimeMillis()
        return this
    }

    /** startActivity, zooming out of the tapped view when there is one. */
    fun start(context: Context, intent: Intent) = start(context, intent, fromTile = false)

    /**
     * [fromTile]: a Compose tile pressed a moment ago in this activity ([TileLaunch], fresher than
     * [TileLaunch.FRESH_MS]) is where the page grows out of (card → title page, W4-MOTION), unless a
     * View set with [from] is fresher. Otherwise the tapped View's zoom, as before; neither: the
     * page's own transition.
     */
    private fun start(context: Context, intent: Intent, fromTile: Boolean) {
        val now = SystemClock.uptimeMillis()
        val v = source?.get()?.takeIf { it.isAttachedToWindow && now - sourceAt < 1500 }
        val vAt = sourceAt
        source = null
        val tile = if (fromTile) TileLaunch.take(context, now) else null
        val useTile = tile != null && (v == null || tile.at >= vAt)
        val opts = when {
            useTile -> tile!!.host?.let { host -> tileOptions(host, tile.bounds) }
            else -> v?.let { ActivityOptionsCompat.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
        }
        val haptic = if (useTile) tile!!.host else v
        haptic?.let(Motion::tick)
        context.startActivity(intent, opts)
    }

    /** The page scales up from [bounds] (window px) of [host]'s window. */
    private fun tileOptions(host: View, bounds: android.graphics.Rect): android.os.Bundle? {
        val at = IntArray(2)
        host.getLocationInWindow(at)
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return null
        return ActivityOptionsCompat.makeScaleUpAnimation(host, bounds.left - at[0], bounds.top - at[1], w, h).toBundle()
    }

    fun open(context: Context, ch: ChannelEntity, group: String? = null, favoritesOnly: Boolean = false) {
        val titled = ch.kind != Kind.LIVE && (ch.streamId != null || ch.url.startsWith("stremio:"))
        // Head start for the details page's logo and backdrop (Stremio titles; IPTV has none).
        ArtPrefetch.trace("tap ${ch.name}: logo in memory = ${ArtPrefetch.inMemory(context, com.fahadali.lumora.data.stremio.TitleArt.logo(ch.url))}")
        ArtPrefetch.forItem(context, ch.url, urgent = true)
        warm(context, ch.playlistId, ch.url)
        val intent = when {
            ch.kind == Kind.LIVE -> PlayerActivity.intent(context, ch.playlistId, ch.id, ch.kind, group, favoritesOnly)
            // Xtream and Stremio movies / series get a details page; M3U VOD entries just play.
            titled -> DetailsActivity.intent(context, ch)
            else -> PlayerActivity.queueIntent(
                context, ch.playlistId, listOf(PlayerActivity.QueueItem(ch.name, ch.groupTitle, ch.url, ch.logo, null)), 0,
            )
        }
        start(context, intent, fromTile = true)
    }

    /**
     * The details page's own data, started the moment a card is tapped instead of once the page is on
     * screen — about a page's worth of waiting, and it is what the skeleton is waiting for. The
     * repository caches it, so the page's own call answers from memory. Runs on the app scope: the
     * answer survives the user backing out and opening it again. Also for sheets that lead to the
     * page (the quick look starts it when it shows). Not a Stremio key: nothing.
     */
    fun warm(context: Context, playlistId: Long, url: String) {
        val (type, id) = Stremio.parseKey(url) ?: return
        val app = context.app
        app.appScope.launch {
            try {
                // A copy kept from an earlier run will do: the page follows its refresh.
                app.stremioFor(playlistId).meta(type, id, saved = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // The page shows its own error; this was only a head start.
            }
        }
    }

    /**
     * A film's Play from outside its page (the Home hero): Details' own path. A Stremio film picks
     * its source (the list, or the best at once, Settings › Sources); an IPTV one just plays.
     */
    fun playTitle(activity: AppCompatActivity, ch: ChannelEntity) {
        ArtPrefetch.forItem(activity, ch.url, urgent = true)
        val item = PlayerActivity.QueueItem(ch.name, ch.groupTitle, ch.url, ch.logo, ch.id.takeIf { it > 0 })
        val key = Stremio.parseKey(ch.url)
        if (key == null) {
            start(activity, PlayerActivity.queueIntent(activity, ch.playlistId, listOf(item), 0))
            return
        }
        val name = com.fahadali.lumora.ui.common.Titles.clean(ch.name)
        ResumeChoice.pick(activity, ResumeChoice.Play(ch.playlistId, listOf(item), 0, key.first, key.second, name, downloadTitle = name))
    }

    /** Continue watching: straight back into the player at the saved position (Netflix-style). */
    fun resume(context: Context, p: WatchProgressEntity) {
        // Head start for the player's loading cover (logo + backdrop), usually already warm from the row.
        ArtPrefetch.forItem(context, p.url, urgent = true)
        val item = PlayerActivity.QueueItem(p.title.orEmpty(), p.subtitle.orEmpty(), p.url, p.poster, p.detailsChannelId)
        val pid = p.playlistId.takeIf { it > 0 } ?: -1
        val key = Stremio.parseKey(p.url)
        val activity = context as? AppCompatActivity
        if (key == null || activity == null) {
            start(context, PlayerActivity.queueIntent(context, pid, listOf(item), 0, resume = true))
            return
        }
        // Stremio: last time's link may have died since; use it (it starts at once, and the player
        // moves on by itself if it has), or pick a source again.
        ResumeChoice.ask(activity, ResumeChoice.Play(pid, listOf(item), 0, key.first, key.second, p.title.orEmpty()))
    }
}
