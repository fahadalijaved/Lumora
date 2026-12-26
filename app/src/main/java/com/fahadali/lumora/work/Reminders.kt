package com.fahadali.lumora.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.player.PlayerActivity
import java.util.concurrent.TimeUnit

/**
 * "Remind me" for upcoming programmes in the TV guide: from 15 minutes before, an ongoing
 * countdown (One UI can show it in the Now Bar on Android 16: a promoted Live Update; elsewhere a
 * plain ongoing chronometer); once it starts, "On now" with the time since kick-off and, where the
 * provider keeps it, "From the start". Opening the channel clears it. Scheduled with WorkManager
 * (survives reboots, no exact-alarm permission); the set is mirrored in prefs so the guide can show
 * its state.
 */
object Reminders {
    private const val CHANNEL_ID = "reminders"
    private const val PREFS_KEY = "programme_reminders"
    /** The countdown starts this long before the programme. */
    private const val LEAD_MS = 15 * 60_000L
    private const val TAG_PREFIX = "reminder:"

    private fun key(channelId: Long, startMs: Long) = "remind_${channelId}_$startMs"

    fun isSet(context: Context, ch: ChannelEntity, p: ProgrammeEntity): Boolean =
        key(ch.id, p.startMs) in prefs(context).getStringSet(PREFS_KEY, emptySet()).orEmpty()

    fun set(context: Context, ch: ChannelEntity, p: ProgrammeEntity) {
        val k = key(ch.id, p.startMs)
        val delay = (p.startMs - LEAD_MS - System.currentTimeMillis()).coerceAtLeast(0)
        val work = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    "key" to k, "title" to p.title, "channel" to ch.name,
                    "channelId" to ch.id, "playlistId" to ch.playlistId, "startMs" to p.startMs, "endMs" to p.endMs,
                    "phase" to PHASE_BEFORE,
                )
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(k, ExistingWorkPolicy.REPLACE, work)
        edit(context) { it + k }
    }

    fun cancel(context: Context, ch: ChannelEntity, p: ProgrammeEntity) {
        val k = key(ch.id, p.startMs)
        WorkManager.getInstance(context).cancelUniqueWork(k)
        WorkManager.getInstance(context).cancelUniqueWork("${k}_live")
        edit(context) { it - k }
        NotificationManagerCompat.from(context).cancel(TAG_PREFIX + ch.id, k.hashCode())
    }

    /** The channel is playing: its reminder's countdown / "On now" has done its job. */
    fun playing(context: Context, channelId: Long) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.activeNotifications.filter { it.tag == TAG_PREFIX + channelId }.forEach { nm.cancel(it.tag, it.id) }
        }
    }

    internal fun done(context: Context, k: String) = edit(context) { it - k }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    private fun edit(context: Context, change: (Set<String>) -> Set<String>) {
        val p = prefs(context)
        p.edit { putStringSet(PREFS_KEY, change(p.getStringSet(PREFS_KEY, emptySet()).orEmpty()).toSet()) }
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private const val PHASE_BEFORE = "before"
    private const val PHASE_LIVE = "live"

    class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val d = inputData
            val k = d.getString("key") ?: return Result.success()
            val ctx = applicationContext
            ensureChannel(ctx)
            val channelId = d.getLong("channelId", -1)
            val playlistId = d.getLong("playlistId", -1)
            val startMs = d.getLong("startMs", 0)
            val endMs = d.getLong("endMs", startMs + 60 * 60_000L)
            val channelName = d.getString("channel")
            val now = System.currentTimeMillis()
            val live = d.getString("phase") == PHASE_LIVE || now >= startMs
            if (now >= endMs) {
                done(ctx, k)
                return Result.success()
            }
            val open = PendingIntent.getActivity(
                ctx, k.hashCode(),
                PlayerActivity.intent(ctx, playlistId, channelId, Kind.LIVE, null, false),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val b = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify_reminder)
                .setColor(NotificationLook.COLOR)
                .setContentTitle(d.getString("title"))
                .setContentIntent(open)
                .setCategory(if (live) NotificationCompat.CATEGORY_EVENT else NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                // Android 16: a Live Update (One UI's Now Bar); ignored where it isn't supported.
                .setRequestPromotedOngoing(true)
                .setUsesChronometer(true)
                .setWhen(startMs)
                .setShowWhen(true)
            if (!live) {
                b.setContentText(ctx.getString(R.string.reminder_starts_on, channelName))
                    .setChronometerCountDown(true)
                    // Gone if nobody opens it (a little after the start the "On now" one takes over).
                    .setTimeoutAfter((startMs - now) + 2 * 60_000L)
                    .addAction(0, ctx.getString(R.string.reminder_watch), open)
            } else {
                b.setContentText(ctx.getString(R.string.reminder_on_now, channelName))
                    .setChronometerCountDown(false)
                    .setTimeoutAfter(endMs - now)
                    .addAction(0, ctx.getString(R.string.reminder_watch_live), open)
                fromStartIntent(ctx, channelId, k, d.getString("title"), startMs, endMs)?.let {
                    b.addAction(0, ctx.getString(R.string.from_start), it)
                }
            }
            runCatching { NotificationManagerCompat.from(ctx).notify(TAG_PREFIX + channelId, k.hashCode(), b.build()) }
            if (!live) {
                // At kick-off: the same notification becomes "On now".
                val next = OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInitialDelay((startMs - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(
                        "key" to k, "title" to d.getString("title"), "channel" to channelName,
                        "channelId" to channelId, "playlistId" to playlistId, "startMs" to startMs, "endMs" to endMs,
                        "phase" to PHASE_LIVE,
                    ))
                    .build()
                WorkManager.getInstance(ctx).enqueueUniqueWork("${k}_live", ExistingWorkPolicy.REPLACE, next)
            } else done(ctx, k)
            return Result.success()
        }

        /** The programme from its start (the provider's catch-up), when the channel has it. */
        private suspend fun fromStartIntent(ctx: Context, channelId: Long, k: String, title: String?, startMs: Long, endMs: Long): PendingIntent? {
            val repo = ctx.app.repository
            val ch = repo.getChannel(channelId) ?: return null
            val playlist = repo.getPlaylist(ch.playlistId) ?: return null
            // A moment on: the programme begins as this is made, and a recording is of what has begun.
            val now = maxOf(System.currentTimeMillis(), startMs + 1)
            val url = com.fahadali.lumora.data.epg.CatchUp.url(ch, playlist, repo.xtreamClient(playlist), startMs, endMs, now) ?: return null
            val intent = PlayerActivity.queueIntent(
                ctx, ch.playlistId,
                listOf(PlayerActivity.QueueItem(title.orEmpty(), ctx.getString(R.string.from_start_subtitle, ch.name), url, ch.logo, null)), 0,
            )
            return PendingIntent.getActivity(ctx, (k + "_start").hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
