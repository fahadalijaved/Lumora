package com.fahadali.lumora.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * The daily look for a new Lumora (Settings › About › Check automatically, on unless turned off).
 * It only ASKS and, when there is something newer, posts one quiet notification; the download and
 * the install happen when the user opens Settings › About and says so. Nothing is ever downloaded
 * or installed behind their back.
 *
 * Unmetered only: a release is tens of megabytes, and nobody wants that found on mobile data. One
 * release is announced once ([Updates.told]), so a version the user has already been shown and
 * ignored never nags again.
 *
 * Phone app only. The TV app is parked and has no Settings page to send anyone to.
 */
object UpdateWork {

    private const val UNIQUE = "app-update-check"
    internal const val CHANNEL_ID = "updates"
    private const val TAG = "app_update"
    private const val NOTIFICATION_ID = 1

    internal fun enabledIn(context: Context): Boolean =
        BuildConfig.FLAVOR == "phone" && Updates.canUpdate(context)

    /** The notice says which channel it came from: a debug build follows main, not the releases. */
    private fun channelTitle(context: Context, version: String): String = context.getString(
        if (Updates.nightly(context)) R.string.update_notif_title_nightly else R.string.update_notif_title,
        version,
    )

    /**
     * The once-a-day look, from RefreshWork.schedulePeriodic (app start and when a setting changes).
     * KEEP: opening the app again doesn't push the day's look further away. The setting being off
     * cancels it outright, so nothing runs and nothing asks GitHub.
     */
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!enabledIn(context) || !Updates.autoCheck(context)) {
            wm.cancelUniqueWork(UNIQUE)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Asks, and posts the notice when there is a newer release nobody has been told about. Never
     * throws (except on cancellation).
     */
    suspend fun checkAndTell(context: Context) {
        if (!enabledIn(context) || !Updates.autoCheck(context)) return
        if (Updates.checkedRecently(context)) return
        val release = Updates.latest(context) ?: return
        Updates.markChecked(context)
        if (!Updates.isNewer(release.version)) return
        if (Updates.told(context) == release.version) return
        if (post(context, release.version)) Updates.markTold(context, release.version)
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.update_channel_desc)
                }
            )
        }
    }

    /** "Lumora 0.1.1 is out" — a tap opens About, where the update is downloaded and installed. */
    private fun post(context: Context, version: String): Boolean {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return false
        ensureChannel(context)
        val title = channelTitle(context, version)
        val text = context.getString(R.string.update_notif_text)
        val open = PendingIntent.getActivity(
            context,
            TAG.hashCode(),
            SettingsActivity.intent(context, SettingsActivity.Page.ABOUT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_download)
            .setColor(NotificationLook.COLOR)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return try {
            nm.notify(TAG, NOTIFICATION_ID, n)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}

/** The daily look (see [UpdateWork]). Unmetered only: it may lead to a download of tens of MB. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!UpdateWork.enabledIn(applicationContext)) return Result.success()
        try {
            UpdateWork.checkAndTell(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Tomorrow's look tries again.
        }
        return Result.success()
    }
}
