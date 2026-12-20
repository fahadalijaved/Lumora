package com.fahadali.lumora.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.db.PlaylistEntity
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * An IPTV subscription that is ending (R2-13, P47): ONE notification per playlist and step, at 7,
 * 3 and 1 days left and once it has ended ([ExpiryNotice.threshold]), on a quiet "Account"
 * channel. Xtream playlists only (only they know their end date). Checked after every refresh
 * (RefreshWorker) and once a day by [ExpiryWorker], which needs no network: it only reads the
 * stored end date, so it still runs when the refresh is late, Wi-Fi only or switched off.
 *
 * Each step is said once ([KEY_NOTIFIED]: the end date and the step), so nothing nags; a renewal
 * (a new end date) starts again, and puts away a notice that is no longer true. Phone app only:
 * RefreshWorker runs in the TV app too, and nothing is posted there. Nothing here asks for the
 * notification permission: without it nothing is posted, and the step waits until it is allowed.
 */
object ExpiryWork {
    private const val UNIQUE = "subscription-expiry"
    internal const val CHANNEL_ID = "account"
    private const val TAG = "subscription_expiry"
    private const val KEY_NOTIFIED = "r2acc_expiry_notified_"

    /** An end longer ago than this is old news: no "has expired" for it (a line left for months). */
    internal const val EXPIRED_NEWS_DAYS = 14

    internal val enabledHere: Boolean get() = BuildConfig.FLAVOR == "phone"

    /**
     * The once-a-day look, from RefreshScheduler.schedulePeriodic (app start and the auto-refresh
     * setting). KEEP: starting the app again doesn't push the day's look further away.
     */
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!enabledHere) {
            wm.cancelUniqueWork(UNIQUE)
            return
        }
        val request = PeriodicWorkRequestBuilder<ExpiryWorker>(1, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** After a refresh of [playlistId] (it may have brought a new end date, or none). Never throws. */
    suspend fun afterRefresh(context: Context, playlistId: Long) {
        if (!enabledHere) return
        val p = try {
            context.app.repository.getPlaylist(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return
        checkList(context, listOf(p))
    }

    /** Every playlist (the daily look). Never throws. */
    suspend fun checkAll(context: Context) {
        if (!enabledHere) return
        val all = try {
            context.app.repository.getPlaylists()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        checkList(context, all)
    }

    private fun checkList(context: Context, playlists: List<PlaylistEntity>, now: Long = System.currentTimeMillis()) {
        val prefs = context.app.settings.prefs
        val nm = NotificationManagerCompat.from(context)
        // Not allowed to post: every step waits (said once it can be seen, not lost unseen).
        val allowed = nm.areNotificationsEnabled()
        for (p in playlists) {
            if (ExpiryNotice.threshold(p, now) == null) {
                // Fine again (renewed, or no end date any more): a notice that said otherwise goes.
                if (prefs.contains(KEY_NOTIFIED + p.id)) {
                    nm.cancel(TAG, p.id.toInt())
                    prefs.edit { remove(KEY_NOTIFIED + p.id) }
                }
                continue
            }
            if (!allowed) continue
            val step = due(prefs, p, now) ?: continue
            if (post(context, p, step, now)) markNotified(prefs, p, step)
        }
    }

    /**
     * The step [p] should be told about now: 7, 3, 1 or 0 (ended); null when it is fine, when this
     * step was already said, or when it ended more than [EXPIRED_NEWS_DAYS] days ago. Pure.
     */
    internal fun due(prefs: SharedPreferences, p: PlaylistEntity, now: Long): Int? {
        val step = ExpiryNotice.threshold(p, now) ?: return null
        val days = ExpiryNotice.daysLeft(p, now) ?: return null
        if (step == 0 && days < -EXPIRED_NEWS_DAYS) return null
        if (prefs.getString(KEY_NOTIFIED + p.id, null) == markOf(p, step)) return null
        return step
    }

    internal fun markNotified(prefs: SharedPreferences, p: PlaylistEntity, step: Int) =
        prefs.edit { putString(KEY_NOTIFIED + p.id, markOf(p, step)) }

    /** The end date and the step: a renewal (another end date) is told about again. */
    private fun markOf(p: PlaylistEntity, step: Int) = "${p.expiresAt}:$step"

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.r2acc_channel_account), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.r2acc_channel_account_desc)
                }
            )
        }
    }

    /** "Your Line subscription ends in 3 days" / "has expired"; one per playlist (the next step replaces it). */
    private fun post(context: Context, p: PlaylistEntity, step: Int, now: Long): Boolean {
        ensureChannel(context)
        val end = p.expiresAt ?: return false
        val days = ExpiryNotice.daysLeft(p, now) ?: return false
        val title: String
        val text: String
        if (step == 0) {
            title = context.getString(R.string.r2acc_notif_expired, p.name)
            text = context.getString(R.string.r2acc_notif_expired_text)
        } else {
            val left = days.coerceAtLeast(1)
            title = context.resources.getQuantityString(R.plurals.r2acc_notif_ends, left, p.name, left)
            val date = DateUtils.formatDateTime(
                context, end,
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
                    DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
            )
            text = context.getString(R.string.r2acc_notif_ends_text, date)
        }
        val open = PendingIntent.getActivity(
            context, (TAG + p.id).hashCode(), appIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_expiry)
            .setColor(NotificationLook.COLOR)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(TAG, p.id.toInt(), n)
            true
        } catch (_: SecurityException) {
            // Not allowed after all: nothing shown, the step waits.
            false
        }
    }

    /** The app as the launcher opens it: the task that is there, or a fresh start. */
    private fun appIntent(context: Context): Intent =
        (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, com.fahadali.lumora.ui.main.MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** The daily look (see [ExpiryWork]). No constraints: it reads the stored end dates only. */
class ExpiryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!ExpiryWork.enabledHere) return Result.success()
        try {
            ExpiryWork.checkAll(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Tomorrow's look tries again.
        }
        return Result.success()
    }
}
