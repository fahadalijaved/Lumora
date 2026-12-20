package com.fahadali.lumora.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Google TV / Android TV home screen "Continue watching": what you're part-way through in Lumora
 * shows on the TV's own home row, and OK there drops you straight back into it.
 * Kept in step with the app's Continue watching (added, moved up, removed when finished).
 *
 * Each card reads like the app's own (ResumeLabels): an episode under its show's name with its
 * season, number and title; a wide picture where there is one (a film's backdrop, an episode's
 * still), the poster shape only where the picture IS a poster. The card names its profile, so
 * OK on it resumes in the right one.
 */
object TvWatchNext {
    const val EXTRA_RESUME_URL = "lumora.resume_url"
    /** The resume point's profile / playlist (cards published before R1-09 have only the url). */
    const val EXTRA_RESUME_PLAYLIST = "lumora.resume_playlist"
    private const val MAX = 12
    /** One publish at a time: two at once (leaving the player, then Home) both inserted the card. */
    private val publishing = Mutex()

    /** Re-publishes the active profile's Continue watching (off the main thread, never throws). */
    fun sync(context: Context, delayMs: Long = 0) {
        val app = context.app
        val appContext = context.applicationContext
        app.appScope.launch {
            if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
            runCatching { publishing.withLock { publish(appContext) } }
        }
    }

    @SuppressLint("RestrictedApi")
    private suspend fun publish(context: Context) = withContext(Dispatchers.IO) {
        val app = context.app
        val pid = app.settings.activePlaylistId.takeIf { it >= 0 } ?: return@withContext
        val items = app.repository.observeContinueWatching(pid).first().take(MAX)
        val resolver = context.contentResolver

        // What we published before, by our own key (the resume URL). A key twice (an older
        // double publish): the extra cards go.
        val ours = HashMap<String, Long>()
        val extra = ArrayList<Long>()
        resolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val p = WatchNextProgram.fromCursor(c)
                val key = p.internalProviderId ?: continue
                if (key in ours) extra += p.id else ours[key] = p.id
            }
        }
        extra.forEach { id -> resolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) }

        val keep = items.map { it.url }.toSet()
        ours.filterKeys { it !in keep }.values.forEach { id ->
            resolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null)
        }
        items.forEach { p ->
            val program = program(context, p, pid)
            val existing = ours[p.url]
            if (existing != null) {
                resolver.update(TvContractCompat.buildWatchNextProgramUri(existing), program.toContentValues(), null, null)
            } else {
                resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, program.toContentValues())
            }
        }
    }

    @SuppressLint("RestrictedApi")
    private suspend fun program(context: Context, p: WatchProgressEntity, pid: Long): WatchNextProgram {
        val look = ResumeLabels.of(context, p)
        val numbers = ResumeLabels.episode(p)
        // By what it is, not by its subtitle: a film's can read "1080p · WEB-DL · Torrentio".
        val episode = numbers != null || Stremio.parseKey(p.url)?.first == Stremio.TYPE_SERIES || "/series/" in p.url
        val upNext = p.durationMs <= 0
        val owner = p.playlistId.takeIf { it > 0 } ?: pid
        val builder = WatchNextProgram.Builder()
            .setType(if (episode) TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE else TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
            .setWatchNextType(
                if (upNext) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            )
            .setLastEngagementTimeUtcMillis(p.updatedAt)
            .setInternalProviderId(p.url)
            .setIntent(
                Intent(context, TvMainActivity::class.java)
                    .putExtra(EXTRA_RESUME_URL, p.url)
                    .putExtra(EXTRA_RESUME_PLAYLIST, owner)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        // ResumeLabels gives an episode its SHOW's name (from "Show · Season 1"); without that
        // subtitle its title is the episode's own and stands alone.
        val hasShow = episode && !p.subtitle?.substringBefore(" · ")?.trim().isNullOrEmpty()
        builder.setTitle(Titles.clean(look.title))
        if (hasShow) {
            episodeTitle(p)?.let { builder.setEpisodeTitle(it) }
            numbers?.let { (season, number) ->
                // Season 0: none (anime numbered straight through), the number alone.
                if (season > 0) builder.setSeasonNumber(season)
                builder.setEpisodeNumber(number)
            }
        }
        val art = look.art?.takeIf { it.isNotBlank() }
        if (art != null) {
            val wide = if (episode) isStill(context, p, art) else !look.artIsPoster
            builder.setPosterArtUri(Uri.parse(art))
            builder.setPosterArtAspectRatio(
                if (wide) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_MOVIE_POSTER,
            )
        }
        if (!upNext && p.durationMs > 0) {
            builder.setLastPlaybackPositionMillis(p.positionMs.toInt())
            builder.setDurationMillis(p.durationMs.toInt())
        }
        return builder.build()
    }

    /**
     * The episode's own name: "3. Pilot" -> "Pilot". Null when the title is only where it is
     * ("S1 · E3", from Stremio's account sync) or nothing.
     */
    private fun episodeTitle(p: WatchProgressEntity): String? {
        val raw = p.title?.trim().orEmpty()
        if (raw.isEmpty() || CODE.matches(raw)) return null
        return Titles.clean(raw.replace(NUMBERED, "")).takeIf { it.isNotBlank() }
    }

    /**
     * An episode's picture is a 16:9 still unless the player had none and saved the SHOW's poster
     * in its place (Xtream: series.logo; Stremio: the meta's poster). Told apart by the series row
     * the card reopens, and by the poster address MetaHub uses for every Stremio poster.
     */
    private suspend fun isStill(context: Context, p: WatchProgressEntity, art: String): Boolean {
        if ("/poster/" in art) return false
        val seriesPoster = p.detailsChannelId?.takeIf { it > 0 }?.let { context.app.repository.getChannel(it)?.logo }
        return art != seriesPoster
    }

    private val NUMBERED = Regex("""^\d+\.\s+""")
    private val CODE = Regex("""^S\d+\s*·\s*E\d+$""")
}
