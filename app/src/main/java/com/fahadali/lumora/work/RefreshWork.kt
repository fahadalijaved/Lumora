package com.fahadali.lumora.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fahadali.lumora.data.ImportProgress
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/**
 * Imports one playlist (or, for the periodic job, all of them) in the background.
 * Runs as a foreground job with a notification so a 500k-item import survives the
 * user leaving the app.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = applicationContext.app.repository
        val ids = inputData.getLong(KEY_PLAYLIST_ID, -1).takeIf { it >= 0 }?.let(::listOf)
            ?: repo.observePlaylists().first().map { it.id }
        runCatching { setForeground(foregroundInfo()) }
        var failed = false
        if (inputData.getBoolean(KEY_EPG_ONLY, false)) {
            for (id in ids) runCatching { repo.getPlaylist(id)?.let { applicationContext.app.epg.refresh(it) } }
            return Result.success()
        }
        for (id in ids) {
            try {
                repo.refresh(id)
            } catch (e: Exception) {
                // Error is stored on the playlist row and shown in the UI.
                failed = true
                // An Xtream line that has ended often refuses the refresh: the end date it had
                // stored still says so (R2-13).
                ExpiryWork.afterRefresh(applicationContext, id)
                continue
            }
            // A subscription ending soon (Xtream; the refresh brought its end date): told once per step.
            ExpiryWork.afterRefresh(applicationContext, id)
            // Guide data is a bonus: a failed / missing EPG never fails the refresh.
            try {
                ImportProgress.at(id, ImportProgress.Step(ImportProgress.GUIDE))
                runCatching { repo.getPlaylist(id)?.let { applicationContext.app.epg.refresh(it) } }
            } finally {
                ImportProgress.over(id)
            }
        }
        return if (failed && runAttemptCount < 2 && inputData.getBoolean(KEY_PERIODIC, false)) Result.retry()
        else Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    private fun foregroundInfo(): ForegroundInfo {
        ensureChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_refresh)
            .setColor(NotificationLook.COLOR)
            .setContentTitle(applicationContext.getString(R.string.updating_playlists))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_PLAYLIST_ID = "playlist_id"
        const val KEY_PERIODIC = "periodic"
        const val KEY_EPG_ONLY = "epg_only"
        private const val CHANNEL_ID = "refresh"
        private const val NOTIFICATION_ID = 1001

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.channel_refresh),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
            }
        }
    }
}

object RefreshScheduler {
    private const val TAG = "playlist-refresh"
    private const val PERIODIC = "auto-refresh"
    private const val GUIDE_TAG = "guide-refresh"
    private fun uniqueName(id: Long) = "refresh-$id"
    private fun idTag(id: Long) = "pl:$id"

    /**
     * Refresh one playlist now.
     *
     * [replace]: the user changed something that makes the running import wrong (a new source, new
     * credentials, reloaded addons), so queue a follow-up instead of letting KEEP drop it. The
     * default stays KEEP, so passive triggers and src/tv behave exactly as before.
     *
     * [requiresNetwork]: false for a playlist that lives on the device (content:// or file://) —
     * those used to sit in "Updating…" waiting for a connection they never needed.
     */
    fun refreshNow(
        context: Context,
        playlistId: Long,
        replace: Boolean = false,
        requiresNetwork: Boolean = true,
    ) {
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(RefreshWorker.KEY_PLAYLIST_ID to playlistId))
            .apply {
                if (requiresNetwork) setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            }
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .addTag(idTag(playlistId))
            .build()
        // APPEND_OR_REPLACE, not REPLACE: a nearly finished 500k-item import isn't killed, the new
        // one simply runs after it.
        val policy = if (replace) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(playlistId), policy, request)
    }

    /** True for a playlist stored on the device, which can refresh with no connection at all. */
    fun isLocal(source: String): Boolean =
        source.startsWith("content://") || source.startsWith("file://") || source.startsWith("/")

    /** What a playlist's refresh is doing, so the UI can tell "waiting for a network" from "running". */
    sealed interface RefreshState {
        data object Idle : RefreshState
        /** Queued. [noNetwork] = it is waiting for a connection, not just for its turn. */
        data class Waiting(val noNetwork: Boolean) : RefreshState
        data object Running : RefreshState
    }

    fun observeState(context: Context, playlistId: Long): Flow<RefreshState> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(idTag(playlistId)).map { infos ->
            when {
                infos.any { it.state == WorkInfo.State.RUNNING } -> RefreshState.Running
                infos.any { it.state == WorkInfo.State.ENQUEUED } -> {
                    val online = runCatching {
                        context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
                    }.getOrDefault(true)
                    RefreshState.Waiting(noNetwork = !online)
                }
                else -> RefreshState.Idle
            }
        }

    /** Stops a playlist's refresh and guide jobs (it is being deleted). */
    fun cancelFor(context: Context, playlistId: Long) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(uniqueName(playlistId))
        wm.cancelUniqueWork("guide-$playlistId")
    }

    /** Re-download just the TV guide (XMLTV) for one playlist. */
    fun refreshGuide(context: Context, playlistId: Long) {
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(RefreshWorker.KEY_PLAYLIST_ID to playlistId, RefreshWorker.KEY_EPG_ONLY to true))
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .addTag(GUIDE_TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("guide-$playlistId", ExistingWorkPolicy.KEEP, request)
    }

    /**
     * The guide download, as [RefreshState]: running, or queued (and whether that is for want of a
     * connection: the grid sat on a spinner for ever offline).
     */
    fun observeGuideState(context: Context): Flow<RefreshState> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(GUIDE_TAG).map { infos ->
            when {
                infos.any { it.state == WorkInfo.State.RUNNING } -> RefreshState.Running
                infos.any { it.state == WorkInfo.State.ENQUEUED } -> {
                    val online = runCatching {
                        context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
                    }.getOrDefault(true)
                    RefreshState.Waiting(noNetwork = !online)
                }
                else -> RefreshState.Idle
            }
        }

    fun observeGuideRefreshing(context: Context): Flow<Boolean> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(GUIDE_TAG).map { infos ->
            infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }

    /** Applies the "Auto refresh" setting. Call on app start and when the setting changes. */
    fun schedulePeriodic(context: Context) {
        // The daily subscription look (R2-13) doesn't wait for a refresh: that can be late, Wi-Fi
        // only or switched off. Phone app only (it cancels itself on the TV).
        ExpiryWork.schedule(context)
        // The daily look for a new Lumora (Settings > About > Check automatically). Unmetered only;
        // off cancels it, so nothing asks GitHub.
        UpdateWork.schedule(context)
        val settings = context.app.settings
        val wm = WorkManager.getInstance(context)
        val hours = settings.autoRefreshHours
        if (hours <= 0) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(hours.toLong(), TimeUnit.HOURS)
            .setInitialDelay(hours.toLong(), TimeUnit.HOURS)
            .setInputData(workDataOf(RefreshWorker.KEY_PERIODIC to true))
            .setConstraints(
                Constraints(
                    requiredNetworkType = if (settings.refreshOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
                    requiresBatteryNotLow = true,
                )
            )
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Playlist ids with a refresh currently queued or running. */
    fun observeRefreshing(context: Context): Flow<Set<Long>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
                .flatMap { info -> info.tags.mapNotNull { t -> t.removePrefix("pl:").takeIf { t.startsWith("pl:") }?.toLongOrNull() } }
                .toSet()
        }
}
