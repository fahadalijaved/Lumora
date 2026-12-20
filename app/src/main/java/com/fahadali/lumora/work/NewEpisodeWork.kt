package com.fahadali.lumora.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.library.CalendarActivity
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * "Notify me about new episodes" (R2-04, P3), per show, from the show's page. Once a day (on a
 * network, battery not low) every Stremio profile with such shows refreshes its episode feed and
 * gets at most ONE notification: "The Bear · S3 E2 is out", or "New episodes of The Bear and Slow
 * Horses". Each episode is announced once. With Hide spoilers on, no episode titles. Phone app
 * only; nothing here asks for the notification permission (the switch's page does).
 */
object NewEpisodeWork {
    private const val UNIQUE = "new-episodes"
    internal const val CHANNEL_ID = "new_episodes"
    private const val TAG = "new_episodes"
    /** The first look after the switch is turned on (the page has just marked the show seen). */
    private const val FIRST_RUN_DELAY_H = 2L

    /** The TV app has its own home-screen rows (Watch Next): no notifications there. */
    internal val enabledHere: Boolean get() = BuildConfig.FLAVOR == "phone"

    /** The daily job on while any show of any profile has notifications on, off otherwise. */
    fun sync(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!enabledHere || !EpisodeFeeds.anyNotify(context.app)) {
            wm.cancelUniqueWork(UNIQUE)
            return
        }
        val request = PeriodicWorkRequestBuilder<NewEpisodeWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(FIRST_RUN_DELAY_H, TimeUnit.HOURS)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED, requiresBatteryNotLow = true))
            .build()
        // KEEP: turning another show on doesn't push the day's look further away.
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.r2e_channel_new), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.r2e_channel_new_desc)
                }
            )
        }
    }

    /** One notification for [profileId]'s [episodes] (newest show first, as the feed orders them). */
    internal suspend fun post(context: Context, profileId: Long, episodes: List<FeedEpisode>) {
        if (episodes.isEmpty()) return
        ensureChannel(context)
        val hide = context.app.settings.hideSpoilers
        val byShow = episodes.groupBy { it.showKey }.mapValues { (_, eps) -> eps.sortedWith(compareBy({ it.season }, { it.episode })) }
        val b = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_new_episode)
            .setColor(NotificationLook.COLOR)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setNumber(episodes.size)
        val single = byShow.values.singleOrNull()
        if (single != null) {
            val first = single.first()
            if (single.size == 1) {
                b.setContentTitle(context.getString(R.string.r2e_notif_one, first.showName, EpisodeTaps.compact(context, first)))
                first.title.takeIf { !hide && it.isNotBlank() }?.let { b.setContentText(it) }
            } else {
                b.setContentTitle(context.resources.getQuantityString(R.plurals.r2e_notif_show_many, single.size, first.showName, single.size))
                b.setContentText(context.getString(R.string.r2e_ep_span, EpisodeTaps.compact(context, first), EpisodeTaps.compact(context, single.last())))
            }
        } else {
            val names = byShow.values.map { it.first().showName }
            b.setContentTitle(context.getString(R.string.r2e_notif_several, EpisodeTaps.names(context, names)))
            val lines = byShow.values.map { eps ->
                val latest = eps.last()
                listOfNotNull(latest.showName, EpisodeTaps.compact(context, latest), latest.title.takeIf { !hide && it.isNotBlank() })
                    .joinToString(" · ")
            }
            b.setContentText(lines.first())
            b.setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(6).forEach { style.addLine(it) } })
        }
        // One show: its page (on that season); several, or a locked profile: the app (the picker asks the PIN).
        b.setContentIntent(EpisodeTaps.open(context, profileId, single?.last(), requestCode = (TAG + profileId).hashCode()))
        try {
            NotificationManagerCompat.from(context).notify(TAG, profileId.toInt(), b.build())
        } catch (_: SecurityException) {
            // Notifications not allowed: nothing to show.
        }
    }
}

/** The daily look (see [NewEpisodeWork]). */
class NewEpisodeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!NewEpisodeWork.enabledHere) return Result.success()
        val app = ctx.app
        val wanted = EpisodeFeeds.notifyProfiles(app)
        if (wanted.isEmpty()) {
            NewEpisodeWork.sync(ctx)
            return Result.success()
        }
        val profiles = try {
            app.repository.stremioProfiles().map { it.id }.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
        }
        var failed = false
        for (id in wanted) {
            if (id !in profiles) continue
            val feed = EpisodeFeeds.of(app, id)
            val state = feed.refresh()
            if (state == null) {
                failed = true
                continue
            }
            if (!state.available) continue
            val due = feed.pendingNotifications()
            if (due.isEmpty()) continue
            NewEpisodeWork.post(ctx, id, due)
            feed.markNotified(due.map { it.episodeKey })
        }
        return if (failed && runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
    }

    private companion object {
        const val MAX_TRIES = 2
    }
}

/** What a new-episode or reminder notification opens, and how its episodes read. */
internal object EpisodeTaps {

    /** "S3 E2". */
    fun compact(context: Context, ep: FeedEpisode): String = context.getString(R.string.r2e_ep_compact, ep.season, ep.episode)

    /** "The Bear and Slow Horses", "A, B and C", "A, B and 2 more". */
    fun names(context: Context, names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        2 -> context.getString(R.string.r2e_names_two, names[0], names[1])
        3 -> context.getString(R.string.r2e_names_three, names[0], names[1], names[2])
        else -> context.getString(R.string.r2e_names_more, names[0], names[1], names.size - 2)
    }

    /**
     * [episode]'s show page on its season, through DetailsActivity.intent (the row found by url, or
     * built from what we know: it survives row-id churn). A PIN-locked profile only ever opens the
     * app, where the profile picker asks the PIN; so does a notification about several shows.
     */
    suspend fun open(context: Context, profileId: Long, episode: FeedEpisode?, requestCode: Int): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val app = context.app
        if (episode == null || app.profileLock.isLocked(profileId)) {
            return PendingIntent.getActivity(context, requestCode, appIntent(context), flags)
        }
        val row = try {
            app.repository.channelByUrl(profileId, episode.showKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: ChannelEntity(
            id = -1, playlistId = profileId, position = 0, name = episode.showName, groupTitle = "",
            logo = episode.poster, url = episode.showKey, kind = Kind.SERIES,
        )
        val details = DetailsActivity.intent(context, row)
            .putExtra(CalendarActivity.EXTRA_DETAILS_SEASON, episode.season)
            // On top of the app's task when it is open (back returns to where the user was).
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, requestCode, details, flags)
    }

    /** The app as the launcher opens it: the task that is there, or a fresh start. */
    private fun appIntent(context: Context): Intent =
        (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, com.fahadali.lumora.ui.main.MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
