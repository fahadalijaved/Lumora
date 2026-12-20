package com.fahadali.lumora.work

import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.Stremio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.TimeUnit

/**
 * "Remind me" for an episode that isn't out yet (R2-04, P4): the calendar's bells and the title
 * page. A one-shot WorkManager job named "ep_<playlistId>_<videoId>" at the release instant, the
 * moment the title page stops saying "Not out yet" (survives reboots, no exact-alarm permission).
 * When it fires it asks the addon again (without the saved copy): a date moved later waits again,
 * an episode that is gone drops the reminder. Then "Out now: The Bear · S5 E1" on the reminders
 * channel (no episode title under Hide spoilers); a tap opens the show (see EpisodeTaps).
 * The set is mirrored in prefs so the bells can show it; [changes] follows it.
 */
object EpisodeReminders {
    private const val PREFS_KEY = "episode_reminders"
    private const val TAG = "episode_reminder"
    /** Reminders' own channel (Reminders.ensureChannel makes it). */
    private const val CHANNEL_ID = "reminders"
    /** A new date this close is "now". */
    private const val SLACK_MS = 60_000L

    private const val K_NAME = "name"
    private const val K_PLAYLIST = "playlistId"
    private const val K_SHOW = "showKey"
    private const val K_SHOW_NAME = "showName"
    private const val K_POSTER = "poster"
    private const val K_SEASON = "season"
    private const val K_EPISODE = "episode"
    private const val K_TITLE = "title"
    private const val K_VIDEO = "videoId"
    private const val K_RELEASED = "released"

    internal fun name(playlistId: Long, videoId: String) = "ep_${playlistId}_$videoId"

    fun isSet(context: Context, playlistId: Long, videoId: String): Boolean = name(playlistId, videoId) in all(context)

    fun set(context: Context, playlistId: Long, ep: FeedEpisode) {
        val n = name(playlistId, ep.videoId)
        val data = workDataOf(
            K_NAME to n, K_PLAYLIST to playlistId, K_SHOW to ep.showKey, K_SHOW_NAME to ep.showName,
            K_POSTER to ep.poster, K_SEASON to ep.season, K_EPISODE to ep.episode, K_TITLE to ep.title,
            K_VIDEO to ep.videoId, K_RELEASED to ep.releasedMs,
        )
        enqueue(context, n, data, ep.releasedMs, ExistingWorkPolicy.REPLACE)
        edit(context) { it + n }
    }

    fun cancel(context: Context, playlistId: Long, videoId: String) {
        val n = name(playlistId, videoId)
        WorkManager.getInstance(context).cancelUniqueWork(n)
        edit(context) { it - n }
        NotificationManagerCompat.from(context).cancel(TAG, n.hashCode())
    }

    /**
     * Emits once when collected, then on every set / cancel (and when one fires): a bell changed
     * while the page was stopped is never missed.
     */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val p = prefs(context)
        trySend(Unit)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key == PREFS_KEY) trySend(Unit) }
        p.registerOnSharedPreferenceChangeListener(l)
        awaitClose { p.unregisterOnSharedPreferenceChangeListener(l) }
    }

    private fun all(context: Context): Set<String> = prefs(context).getStringSet(PREFS_KEY, emptySet()).orEmpty()

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun edit(context: Context, change: (Set<String>) -> Set<String>) {
        val p = prefs(context)
        p.edit { putStringSet(PREFS_KEY, change(p.getStringSet(PREFS_KEY, emptySet()).orEmpty()).toSet()) }
    }

    private fun enqueue(context: Context, n: String, data: Data, at: Long, policy: ExistingWorkPolicy) {
        val work = OneTimeWorkRequestBuilder<EpisodeReminderWorker>()
            .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(n, policy, work)
    }

    class EpisodeReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val d = inputData
            val ctx = applicationContext
            val n = d.getString(K_NAME) ?: return Result.success()
            // Cancelled meanwhile (the bell was tapped off): nothing to say.
            if (n !in all(ctx)) return Result.success()
            val playlistId = d.getLong(K_PLAYLIST, -1)
            val showKey = d.getString(K_SHOW)
            val videoId = d.getString(K_VIDEO)
            if (showKey == null || videoId == null) return finish(ctx, n)
            val season = d.getInt(K_SEASON, 0)
            val episode = d.getInt(K_EPISODE, 0)
            var title = d.getString(K_TITLE).orEmpty()
            var released = d.getLong(K_RELEASED, System.currentTimeMillis())
            val showId = Stremio.parseKey(showKey)?.second
            // The addon's answer now, not the copy kept from before (the date may have moved).
            val meta = if (showId == null || playlistId <= 0) null else try {
                ctx.app.stremioFor(playlistId).meta(Stremio.TYPE_SERIES, showId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (meta != null) {
                val v = meta.videos.firstOrNull { it.id == videoId }
                    ?: meta.videos.firstOrNull { season > 0 && it.season == season && it.episode == episode }
                // Gone from the show: the reminder goes too.
                    ?: return finish(ctx, n)
                val at = AirDates.parse(v.released)
                if (at != null && at > System.currentTimeMillis() + SLACK_MS) {
                    // Moved later: wait for the new date (after this run ends).
                    val next = Data.Builder().putAll(d).putLong(K_RELEASED, at).build()
                    enqueue(ctx, n, next, at, ExistingWorkPolicy.APPEND_OR_REPLACE)
                    return Result.success()
                }
                if (at != null) released = at
                if (v.title.isNotBlank()) title = v.title
            } else if (runAttemptCount < MAX_TRIES) {
                // Offline at the moment it came out: a little later (WorkManager's backoff).
                return Result.retry()
            }
            post(ctx, n, playlistId, FeedEpisode(
                showKey = showKey, showName = d.getString(K_SHOW_NAME).orEmpty(), poster = d.getString(K_POSTER),
                logo = null, season = season, episode = episode, title = title, still = null,
                releasedMs = released, videoId = videoId,
            ))
            return finish(ctx, n)
        }

        private fun finish(ctx: Context, n: String): Result {
            edit(ctx) { it - n }
            return Result.success()
        }

        private suspend fun post(ctx: Context, n: String, playlistId: Long, ep: FeedEpisode) {
            Reminders.ensureChannel(ctx)
            val hide = ctx.app.settings.hideSpoilers
            val b = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify_reminder)
                .setColor(NotificationLook.COLOR)
                .setContentTitle(ctx.getString(R.string.r2e_reminder_out, ep.showName, EpisodeTaps.compact(ctx, ep)))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setWhen(ep.releasedMs)
                .setShowWhen(true)
                .setContentIntent(EpisodeTaps.open(ctx, playlistId, ep, requestCode = n.hashCode()))
            ep.title.takeIf { !hide && it.isNotBlank() }?.let { b.setContentText(it) }
            try {
                NotificationManagerCompat.from(ctx).notify(TAG, n.hashCode(), b.build())
            } catch (_: SecurityException) {
                // Notifications not allowed: nothing to show.
            }
        }

        private companion object {
            const val MAX_TRIES = 3
        }
    }
}
