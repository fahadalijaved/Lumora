package com.fahadali.lumora.data.download

import kotlin.math.roundToInt

/**
 * One profile's downloads at a glance (W6-DLFIX, for W6-DLVISIBLE / W6-POLISH: the shell's pill,
 * Library's card, the title page). From [Downloads.summaryFor]; it only changes when a count, the
 * newest item or the whole percent changes, so following it costs nothing while nothing runs.
 */
data class DownloadSummary(
    /** Running, or queued and able to start (not waiting for Wi-Fi). */
    val active: Int,
    /** Queued, waiting for Wi-Fi (Download on Wi-Fi only, on a metered network). */
    val waitingForWifi: Int,
    val paused: Int,
    val failed: Int,
    val done: Int,
    /**
     * Bytes of what is on its way (running and queued ones of known size), moving in whole
     * percents of [bytesTotal] (in 10 MB steps when no total is known).
     */
    val bytesDone: Long,
    val bytesTotal: Long,
    /** bytesDone / bytesTotal, rounded to 1%; null when no total is known. */
    val fraction: Float?,
    /** The newest download of this profile (the pill names it), as it stands (no live byte counts). */
    val newest: Newest?,
    val hasAny: Boolean,
) {
    /** The newest download, without the fields that move every second. */
    data class Newest(
        val id: String,
        val title: String,
        val poster: String?,
        val state: DownloadItem.State,
        val kind: DownloadItem.ErrorKind?,
        val key: String,
    )

    companion object {
        val EMPTY = DownloadSummary(0, 0, 0, 0, 0, 0L, 0L, null, null, false)

        private const val UNKNOWN_STEP = 10_000_000L

        /** [playlistId]'s summary of [items] ([Downloads.isFor]); [holdsForWifi]: queued ones wait for Wi-Fi now. */
        fun of(items: List<DownloadItem>, playlistId: Long, holdsForWifi: Boolean): DownloadSummary {
            val mine = items.filter { Downloads.isFor(it, playlistId) }
            if (mine.isEmpty()) return EMPTY
            var active = 0
            var waiting = 0
            var paused = 0
            var failed = 0
            var done = 0
            var bytesDone = 0L
            var bytesTotal = 0L
            var unknownDone = 0L
            for (d in mine) {
                when (d.state) {
                    DownloadItem.State.RUNNING -> active++
                    DownloadItem.State.QUEUED -> if (holdsForWifi && d.wifiOverride != true) waiting++ else active++
                    DownloadItem.State.PAUSED -> paused++
                    DownloadItem.State.FAILED -> failed++
                    DownloadItem.State.DONE -> done++
                }
                if (d.state == DownloadItem.State.RUNNING || d.state == DownloadItem.State.QUEUED) {
                    if (d.total > 0) {
                        bytesTotal += d.total
                        bytesDone += d.done.coerceIn(0, d.total)
                    } else {
                        unknownDone += d.done.coerceAtLeast(0)
                    }
                }
            }
            val fraction = if (bytesTotal > 0) ((bytesDone.toDouble() / bytesTotal) * 100).roundToInt().coerceIn(0, 100) / 100f else null
            // Whole percents (or 10 MB steps): the flow doesn't move with every byte.
            val shownDone = if (fraction != null) (bytesTotal * fraction.toDouble()).toLong() else unknownDone / UNKNOWN_STEP * UNKNOWN_STEP
            val newest = mine.withIndex().maxWithOrNull(compareBy({ it.value.createdAt }, { it.index }))?.value
            return DownloadSummary(
                active = active, waitingForWifi = waiting, paused = paused, failed = failed, done = done,
                bytesDone = shownDone, bytesTotal = bytesTotal, fraction = fraction,
                newest = newest?.let { Newest(it.id, it.title, it.poster, it.state, it.kind, it.key) },
                hasAny = true,
            )
        }
    }
}

/** A download finished or failed ([Downloads.events]). */
sealed interface DownloadEvent {
    val item: DownloadItem

    data class Finished(override val item: DownloadItem) : DownloadEvent
    data class Failed(override val item: DownloadItem) : DownloadEvent
}

/**
 * A page that shows download notices itself (W6-DLFIX): while it is in front and says true,
 * [Downloads] puts no "Couldn't download X · View" notice over it.
 */
interface DownloadNoticeHost {
    fun showsDownloadNotices(): Boolean
}

/** The download a notification (or a notice's View) opens Downloads at: its [DownloadItem.id]. */
const val EXTRA_ITEM_ID = "com.fahadali.lumora.download.ITEM_ID"

/** [DownloadItem.canRetry], for callers that import it as an extension (the member wins; same value). */
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
val DownloadItem.canRetry: Boolean get() = this.canRetry

/** [DownloadItem.needsNewSource], for callers that import it as an extension (the member wins; same value). */
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
val DownloadItem.needsNewSource: Boolean get() = this.needsNewSource
