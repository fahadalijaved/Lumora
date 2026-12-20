package com.fahadali.lumora.ui.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Keeps the On now widget current: refreshed when the first of its programmes ends (the rows flip
 * as shows change), and every 30 minutes besides.
 */
class OnNowWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        OnNowWidget.refreshAll(applicationContext)
        scheduleNext(applicationContext)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "on_now_widget"
        /** Right now (a widget was added); FLIP: when the next programme ends (its own name: it is
         *  re-set from inside a running worker, and replacing that one would cancel it). */
        private const val NEXT = "on_now_widget_next"
        private const val FLIP = "on_now_widget_flip"

        /** The IPTV playlist the widget shows: the one in use, else the last IPTV one. */
        suspend fun playlistId(context: Context): Long {
            val app = context.app
            val active = app.settings.activePlaylistId
            if (active > 0 && app.repository.getPlaylist(active)?.isStremio == false) return active
            return app.settings.prefs.getLong("last_iptv_playlist", -1)
        }

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<OnNowWidgetWorker>(30, TimeUnit.MINUTES).build(),
            )
            wm.enqueueUniqueWork(NEXT, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<OnNowWidgetWorker>().build())
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(NEXT)
            wm.cancelUniqueWork(FLIP)
        }

        /** Again when the earliest of the favourites' programmes ends. */
        private suspend fun scheduleNext(context: Context) {
            val pid = playlistId(context).takeIf { it > 0 } ?: return
            val app = context.app
            val keys = app.repository.observeFavoriteRow(pid, Kind.LIVE).first().mapNotNull { it.tvgId?.takeIf { k -> k.isNotBlank() } }.distinct()
            if (keys.isEmpty()) return
            val now = System.currentTimeMillis()
            val end = runCatching { app.epg.programmesFor(pid, keys, now, now + 1) }.getOrDefault(emptyList())
                .filter { it.endMs > now }.minOfOrNull { it.endMs } ?: return
            WorkManager.getInstance(context).enqueueUniqueWork(
                FLIP, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<OnNowWidgetWorker>().setInitialDelay((end - now + 5_000).coerceAtLeast(60_000), TimeUnit.MILLISECONDS).build(),
            )
        }
    }
}
