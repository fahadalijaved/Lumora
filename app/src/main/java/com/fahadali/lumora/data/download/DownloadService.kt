package com.fahadali.lumora.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps downloads going with the screen off / app closed, with a live progress notification.
 *
 * It runs only while something downloads: [Downloads.runQueue] returns, and the service stops,
 * as soon as everything left only waits (for Wi-Fi with Download on Wi-Fi only, R2-06), instead
 * of idling through Android 15's daily dataSync budget. While it runs it follows the network
 * (a NetworkCallback): turned metered with Wi-Fi only on, [Downloads.networkChanged] puts what
 * runs back to waiting. [Downloads] also follows it for the whole process (the rows and the
 * "waiting for Wi-Fi" notice, [showWaiting], are right while the service is stopped).
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The queue's loop is on. Set only through compareAndSet: one loop at a time, never none while work waits. */
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The newest startId, so stopping can't throw away a start that arrived while we finished. */
    @Volatile private var lastStartId = 0
    @Volatile private var loop: Job? = null
    @Volatile private var ticker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * While it runs, the network straight to the queue (Download on Wi-Fi only: turned metered,
     * what runs goes back to waiting). [Downloads] follows it for the whole process too; this one
     * is the downloads' own, so a refused process-wide callback can't leave them on mobile data.
     */
    private val network = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: android.net.Network, caps: android.net.NetworkCapabilities) {
            app.downloads.networkChanged(caps)
        }
    }
    private var following = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, build(getString(R.string.downloads_starting), 0, true), type)
        } catch (e: Exception) {
            // A START_STICKY restart from the background, or Android 15's dataSync budget used up:
            // the items stay QUEUED (the next time Lumora is opened carries them on).
            android.util.Log.w("Lumora-Download", "downloads: can't run in the foreground now", e)
            if (!running.get()) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        lastStartId = startId
        if (!following) {
            following = runCatching {
                getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(network)
            }.isSuccess
        }
        // The notification's buttons, before anything starts the queue again.
        when (intent?.action) {
            ACTION_PAUSE_ALL -> app.downloads.pauseAll()
            ACTION_CANCEL -> app.downloads.cancelRunning()
            ACTION_RETRY -> intent.getStringExtra(EXTRA_ID)?.let {
                getSystemService(NotificationManager::class.java).cancel(it.hashCode())
                app.downloads.resume(it)
            }
        }
        if (running.compareAndSet(false, true)) {
            loop = scope.launch { runLoop() }
        }
        if (ticker?.isActive != true) ticker = scope.launch {
            while (isActive) {
                val items = app.downloads.items.value.filter { it.state == DownloadItem.State.RUNNING }
                if (items.isNotEmpty()) {
                    val done = items.sumOf { it.done }
                    val total = items.sumOf { it.total.coerceAtLeast(0) }
                    val speed = app.downloads.speeds.value.filterKeys { k -> items.any { it.id == k } }.values.sum()
                    val title = if (items.size == 1) items[0].title else getString(R.string.downloads_n, items.size)
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    val text = "$pct%  ·  ${getString(R.string.dlv_speed, Formatter.formatShortFileSize(this@DownloadService, speed))}"
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, build(title, pct, total <= 0, text, items.singleOrNull()?.id))
                }
                delay(1000)
            }
        }
        return START_STICKY
    }

    /**
     * The queue until nothing is left, then stop. The startId is read BEFORE running goes false,
     * and a relaunch only through compareAndSet: a start that arrives while we finish either
     * launches its own loop (we then stand down) or makes stopSelfResult fail (we go on).
     */
    private suspend fun runLoop() {
        while (true) {
            app.downloads.runQueue()
            val id = lastStartId
            running.set(false)
            // Queued while the last one finished: go on (unless that start's own loop already did).
            if (app.downloads.hasWorkNow()) {
                if (running.compareAndSet(false, true)) continue
                return
            }
            // stopSelfResult, not stopSelf: another download may have been queued while the
            // last one finished, and a bare stopSelf would have killed the service anyway.
            if (stopSelfResult(id)) return
            if (!running.compareAndSet(false, true)) return
        }
    }

    /**
     * Android 15 (API 35) stops a dataSync foreground service after 6 hours in a day and kills the
     * app if it doesn't stand down. The loop stops first (it would start them again), then the
     * queue goes back to QUEUED (nothing downloaded is lost), it says so, and stops.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        loop?.cancel()
        ticker?.cancel()
        running.set(false)
        app.downloads.suspendAll()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID + 1,
                NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notify_download)
                    .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
                    .setContentTitle(getString(R.string.downloads_paused_timeout))
                    .setAutoCancel(true)
                    .setContentIntent(openDownloads(this, NOTIFICATION_ID + 1))
                    .build(),
            )
        }
        stopSelf()
    }

    private fun build(title: String, progress: Int, indeterminate: Boolean, text: String? = null, itemId: String? = null): Notification {
        val open = openDownloads(this, NOTIFICATION_ID, itemId)
        fun action(a: String) = PendingIntent.getService(
            this, a.hashCode(), Intent(this, DownloadService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_download)
            .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, progress, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.download_pause_all), action(ACTION_PAUSE_ALL))
            .addAction(0, getString(android.R.string.cancel), action(ACTION_CANCEL))
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        running.set(false)
        if (following) runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(network) }
        following = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 4201
        /** "3 downloads waiting for Wi-Fi" (NOTIFICATION_ID + 1 is the 6-hour notice). */
        private const val WAITING_ID = 4203

        /**
         * Starts the queue. Android 12+ refuses a foreground service started from the background
         * (a tick while the screen is off, Wi-Fi coming back): then it stays queued, and the next
         * time Lumora is opened ([Downloads.kickIfQueued]) carries it on. It used to throw.
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            } catch (e: IllegalStateException) {
                android.util.Log.w("Lumora-Download", "downloads: can't start from the background now; they carry on when Lumora is opened", e)
            }
        }

        /**
         * Downloads wait for Wi-Fi and the service has stopped (Download on Wi-Fi only): say so in
         * the shade, quietly. They carry on when Lumora is opened on Wi-Fi (resuming by itself in
         * the background needs Android 14's user-initiated data transfer jobs: later).
         */
        fun showWaiting(context: Context, count: Int) {
            runCatching {
                ensureChannel(context)
                val open = openDownloads(context, WAITING_ID)
                context.getSystemService(NotificationManager::class.java).notify(
                    WAITING_ID,
                    NotificationCompat.Builder(context, CHANNEL)
                        .setSmallIcon(R.drawable.ic_notify_download)
                        .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
                        .setContentTitle(context.resources.getQuantityString(R.plurals.r2dl_waiting_title, count, count))
                        .setContentText(context.getString(R.string.r2dl_waiting_text))
                        .setOnlyAlertOnce(true)
                        .setSilent(true)
                        .setAutoCancel(true)
                        .setContentIntent(open)
                        .build(),
                )
            }
        }

        /**
         * Every notification's way into Downloads (W6-DLFIX: one helper): at [itemId] when there
         * is one ([EXTRA_ITEM_ID]), single-top (a Downloads already up takes it as a new intent).
         * [request] keeps each notification's extras its own.
         */
        fun openDownloads(context: Context, request: Int, itemId: String? = null): PendingIntent = PendingIntent.getActivity(
            context, request,
            Intent(context, DownloadsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { if (itemId != null) putExtra(EXTRA_ITEM_ID, itemId) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun cancelWaiting(context: Context) {
            runCatching { context.getSystemService(NotificationManager::class.java).cancel(WAITING_ID) }
        }

        private const val ACTION_PAUSE_ALL = "com.fahadali.lumora.download.PAUSE_ALL"
        private const val ACTION_CANCEL = "com.fahadali.lumora.download.CANCEL"
        private const val ACTION_RETRY = "com.fahadali.lumora.download.RETRY"
        private const val EXTRA_ID = "id"

        /** A failed download's Retry (from its notification; the service may not be running). */
        fun retryIntent(context: Context, id: String): PendingIntent = PendingIntent.getForegroundService(
            context, id.hashCode(), Intent(context, DownloadService::class.java).setAction(ACTION_RETRY).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW))
            }
        }
    }
}
