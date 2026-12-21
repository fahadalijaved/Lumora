package com.fahadali.lumora.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fahadali.lumora.R
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Downloading an update is a JOB, not something a screen does (2026-12-21, the owner: "as soon as
 * i leave app or lockscreen it stops / fails downloading").
 *
 * It used to run in About's `rememberCoroutineScope`, which belongs to the composition: leaving the
 * page, locking the screen or folding the phone cancelled it, and `Updates.download` deletes its
 * part file on cancellation, so every attempt started again from zero. 26 MB (90 MB universal) is
 * long enough that this was most attempts.
 *
 * Now it is a unique foreground [CoroutineWorker], the same shape as [RefreshWorker]: it keeps
 * running with the app closed and the screen off, it shows how far along it is in a notification,
 * and WorkManager holds its state, so About shows the live progress whenever it is opened and the
 * user can walk away mid-download. The install still waits for the user: the worker only downloads
 * and verifies, and the system's own "Update this app?" dialog does the rest ([UpdateInstaller]).
 *
 * It does NOT resume a part file: an interrupted download starts over. A verified file already in
 * the folder is reused as it is ([Updates.download]), so a second run after a success costs nothing.
 */
object UpdateDownloadWork {

    const val UNIQUE = "app-update-download"
    internal const val NOTIFICATION_ID = 1002

    // What the worker is told to fetch.
    internal const val KEY_VERSION = "version"
    private const val KEY_TAG = "tag"
    private const val KEY_NOTES = "notes"
    private const val KEY_PAGE = "page"
    private const val KEY_NAME = "name"
    private const val KEY_URL = "url"
    private const val KEY_SIZE = "size"
    private const val KEY_SUMS = "sums"

    /** Progress, while it runs. */
    const val KEY_DONE = "done"
    const val KEY_TOTAL = "total"

    /** Where the finished, verified APK is. */
    const val KEY_FILE = "file"

    /** Starts (or joins) the one download. REPLACE: asking for a newer release wins. */
    fun start(context: Context, release: Updates.Release, asset: Updates.Asset) {
        val sums = release.assets.firstOrNull { it.name.equals("SHA256SUMS", ignoreCase = true) }
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                Data.Builder()
                    .putString(KEY_VERSION, release.version)
                    .putString(KEY_TAG, release.tag)
                    .putString(KEY_NOTES, release.notes.take(8_000))
                    .putString(KEY_PAGE, release.pageUrl)
                    .putString(KEY_NAME, asset.name)
                    .putString(KEY_URL, asset.url)
                    .putLong(KEY_SIZE, asset.size)
                    .putString(KEY_SUMS, sums?.url)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request)
    }

    /** The user chose Later while it was running, or a check found something newer. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }

    /** The one download's state, for About to draw. Null: it has never run in this install. */
    fun flow(context: Context): Flow<WorkInfo?> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(UNIQUE).map { it.lastOrNull() }

    /**
     * The identity of what is being fetched, copied from the worker's INPUT into its progress and
     * its result. WorkInfo carries progress and output to an observer but never the input, so
     * without this About could see "70% of something" and not which release it was.
     */
    internal fun describe(input: Data): Data.Builder = Data.Builder()
        .putString(KEY_VERSION, input.getString(KEY_VERSION))
        .putString(KEY_TAG, input.getString(KEY_TAG))
        .putString(KEY_NOTES, input.getString(KEY_NOTES))
        .putString(KEY_PAGE, input.getString(KEY_PAGE))
        .putString(KEY_NAME, input.getString(KEY_NAME))
        .putString(KEY_URL, input.getString(KEY_URL))
        .putLong(KEY_SIZE, input.getLong(KEY_SIZE, 0))
        .putString(KEY_SUMS, input.getString(KEY_SUMS))

    /** The release a running or finished job is for, rebuilt from what it was handed. */
    internal fun releaseOf(data: Data): Updates.Release? {
        val version = data.getString(KEY_VERSION) ?: return null
        val name = data.getString(KEY_NAME) ?: return null
        val url = data.getString(KEY_URL) ?: return null
        val assets = buildList {
            add(Updates.Asset(name, url, data.getLong(KEY_SIZE, 0)))
            data.getString(KEY_SUMS)?.let { add(Updates.Asset("SHA256SUMS", it, 0)) }
        }
        return Updates.Release(
            tag = data.getString(KEY_TAG) ?: version,
            version = version,
            notes = data.getString(KEY_NOTES).orEmpty(),
            assets = assets,
            pageUrl = data.getString(KEY_PAGE).orEmpty(),
        )
    }

    /** The APK the job was asked to fetch. */
    internal fun assetOf(data: Data): Updates.Asset? {
        val name = data.getString(KEY_NAME) ?: return null
        val url = data.getString(KEY_URL) ?: return null
        return Updates.Asset(name, url, data.getLong(KEY_SIZE, 0))
    }

    internal fun notification(context: Context, version: String, done: Long, total: Long): android.app.Notification {
        UpdateWork.ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            UNIQUE.hashCode(),
            SettingsActivity.intent(context, SettingsActivity.Page.ABOUT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, UpdateWork.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_download)
            .setColor(NotificationLook.COLOR)
            .setContentTitle(context.getString(R.string.update_downloading_notif, version))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (total > 0) {
            val percent = (done * 100 / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, percent, false).setContentText("$percent%")
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }
}

/** Downloads and verifies one update APK (see [UpdateDownloadWork]). */
class UpdateDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val version get() = inputData.getString(UpdateDownloadWork.KEY_VERSION).orEmpty()

    override suspend fun getForegroundInfo(): ForegroundInfo =
        info(0, UpdateDownloadWork.assetOf(inputData)?.size ?: 0L)

    private fun info(done: Long, total: Long): ForegroundInfo {
        val n = UpdateDownloadWork.notification(applicationContext, version, done, total)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(UpdateDownloadWork.NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(UpdateDownloadWork.NOTIFICATION_ID, n)
        }
    }

    /**
     * Moves the ongoing notification along. Notifications can be refused (Android 13+), so the
     * permission is checked and a SecurityException still caught: a download must never die
     * because its progress could not be drawn.
     */
    private fun tell(done: Long, total: Long) {
        val nm = androidx.core.app.NotificationManagerCompat.from(applicationContext)
        if (!nm.areNotificationsEnabled()) return
        try {
            nm.notify(
                UpdateDownloadWork.NOTIFICATION_ID,
                UpdateDownloadWork.notification(applicationContext, version, done, total),
            )
        } catch (_: SecurityException) {
            // Nothing to do: the bytes keep arriving either way.
        }
    }

    override suspend fun doWork(): Result {
        val release = UpdateDownloadWork.releaseOf(inputData) ?: return Result.failure()
        val asset = UpdateDownloadWork.assetOf(inputData) ?: return Result.failure()
        // The identity first, so a page opened before the first byte already knows what is coming.
        setProgressAsync(UpdateDownloadWork.describe(inputData).putLong(UpdateDownloadWork.KEY_TOTAL, asset.size).build())
        runCatching { setForeground(info(0, asset.size)) }
        return try {
            // The progress goes to WorkManager and to the notification every 1%: a 26 MB file
            // would otherwise write 400 updates to both.
            var step = -1L
            val file = Updates.download(applicationContext, release, asset) { done, total ->
                val mark = if (total > 0) done * 100 / total else done
                if (mark == step) return@download
                step = mark
                setProgressAsync(
                    UpdateDownloadWork.describe(inputData)
                        .putLong(UpdateDownloadWork.KEY_DONE, done)
                        .putLong(UpdateDownloadWork.KEY_TOTAL, total)
                        .build(),
                )
                tell(done, total)
            }
            val out = UpdateDownloadWork.describe(inputData)
            if (file == null) Result.failure(out.build())
            else Result.success(out.putString(UpdateDownloadWork.KEY_FILE, file.absolutePath).build())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            Result.failure()
        }
    }
}
