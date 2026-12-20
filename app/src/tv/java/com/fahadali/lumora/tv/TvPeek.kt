package com.fahadali.lumora.tv

import android.app.Activity
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Instant peek (Lumora TV, 2026-11-07): hold OK on a title and the side panel tells you what you'd
 * get before you open anything: the meta line with when it would end, the story, and for a film a
 * "Ready: 4K · Dolby Vision · 5.1 · 12 play instantly" line read from the addons' answers (asked
 * only now, while the panel is open). Its first row plays the film straight away.
 */
object TvPeek {
    /** How long the addons are listened to for the Ready line. */
    private const val LISTEN_MS = 8_000L

    /** Fills [box] (under the panel's title) for [ch]; the job stops when the panel closes. */
    fun fill(act: ComponentActivity, ch: ChannelEntity, box: LinearLayout, isOpen: () -> Boolean): Job {
        val meta = act.tvText(15f, TvColors.TEXT2, lines = 2).apply { isVisible = false }
        val about = act.tvText(15f, TvColors.TEXT, lines = 4).apply { isVisible = false; setLineSpacing(0f, 1.15f) }
        val ready = act.tvText(15f, TvColors.TEXT, bold = true, lines = 2).apply { isVisible = false }
        box.addView(meta, LinearLayout.LayoutParams(-1, -2))
        box.addView(about, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(12) })
        box.addView(ready, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(14) })
        // Dispatched (not Main.immediate): the panel opens first, so isOpen() is true by the time this runs.
        return act.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val info = TvMeta.cached(ch) ?: try { TvMeta.of(act, ch) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (!isOpen()) return@launch
            if (info != null) {
                val runtime = info.runtime?.let { rt -> if (info.seasons == null) endsAtLabel(act, rt)?.let { "$rt  ·  $it" } ?: rt else rt }
                val line = listOfNotNull(info.year, runtime, info.rating?.let { "IMDb " + it.removePrefix("★ ") }, info.genres.firstOrNull())
                meta.text = line.joinToString("  ·  ")
                meta.isVisible = line.isNotEmpty()
                about.text = info.description.orEmpty()
                about.isVisible = !info.description.isNullOrBlank()
            }
            // A film's sources (a show's are per episode: its page has them).
            val (type, id) = Stremio.parseKey(ch.url) ?: return@launch
            if (type != Stremio.TYPE_MOVIE) return@launch
            ready.text = act.getString(R.string.tv_peek_checking)
            ready.setTextColor(TvColors.TEXT2)
            ready.isVisible = true
            val all = ArrayList<StreamItem>()
            withTimeoutOrNull(LISTEN_MS) {
                act.app.stremioFor(ch.playlistId).streams(type, id).collect { (_, items) ->
                    all += items
                    if (isOpen()) readyLine(act, all)?.let { ready.text = it; ready.setTextColor(TvColors.TEXT) }
                }
            }
            if (isOpen() && readyLine(act, all) == null) ready.text = act.getString(R.string.tv_peek_none)
        }
    }

    /** "Ready: 4K · Dolby Vision · 5.1 · Atmos · 12 play instantly" from what the addons answered. */
    internal fun readyLine(act: Activity, items: List<StreamItem>): String? {
        val infos = items.filter { it.playable || !it.externalUrl.isNullOrBlank() }.map { StreamInfo.of(it) }
        if (infos.isEmpty()) return null
        val top = infos.maxOf { it.resolution }
        val atTop = infos.filter { it.resolution == top }
        val parts = ArrayList<String>()
        when (top) {
            4 -> "4K"
            3 -> "1080p"
            2 -> "720p"
            1 -> "SD"
            else -> null
        }?.let { parts += it }
        if (atTop.any { it.dv && !it.dvUnsupported }) parts += "Dolby Vision" else if (atTop.any { it.hdr }) parts += "HDR"
        infos.mapNotNull { it.channels }.maxByOrNull { it.toFloatOrNull() ?: 0f }?.let { parts += it }
        if (infos.any { i -> i.tags.any { it.equals("Atmos", ignoreCase = true) } }) parts += "Atmos"
        val instant = infos.count { it.cached == true }
        parts += if (instant > 0) act.resources.getQuantityString(R.plurals.tv_peek_instant, instant, instant)
        else act.resources.getQuantityString(R.plurals.tv_peek_sources, infos.size, infos.size)
        return act.getString(R.string.tv_peek_ready, parts.joinToString("  ·  "))
    }

    /**
     * Plays film [ch] from the panel: a started one resumes on its last source, a new one goes the
     * way the title page's Play does (straight to the best source when that's on, else the list).
     */
    fun play(act: ComponentActivity, ch: ChannelEntity, resume: Boolean) {
        val (type, id) = Stremio.parseKey(ch.url) ?: return TvNav.open(act, ch)
        val info = TvMeta.cached(ch)
        val line = listOfNotNull(info?.year, info?.runtime, info?.genres?.firstOrNull()).joinToString(" · ")
        val item = TvPlayerActivity.QueueItem(ch.name, line, ch.url, ch.logo, ch.id.takeIf { it > 0 })
        if (resume) {
            act.startActivity(TvPlayerActivity.queueIntent(act, ch.playlistId, listOf(item), 0))
            return
        }
        val look = TvSources.Look(Titles.clean(ch.name), line, info?.backdrop, info?.logo, ch.logo)
        TvSources.play(act, look, type, id, ch.playlistId, ch.url) { s ->
            act.startActivity(TvPlayerActivity.queueIntent(act, ch.playlistId, listOf(item), 0, mapOf(ch.url to s)))
        }
    }
}
