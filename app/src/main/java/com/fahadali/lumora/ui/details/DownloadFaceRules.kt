package com.fahadali.lumora.ui.details

import androidx.annotation.StringRes
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.EnqueueResult

/**
 * A title's Download, without Android (W6-POLISH; unit-tested, DownloadFaceRulesTest): the face a
 * film's download gives the title page's action, what tapping it does, and what every Download
 * entry point says after [com.fahadali.lumora.data.download.Downloads.enqueueResult] (the title
 * page, a long-press in Continue watching, a source row's Download, a season). The words are
 * honest: a failed copy started again says so, one on its way is not "Already downloaded".
 */
object DownloadFaceRules {
    /** [DownloadFace.state]: no download of the title. */
    const val NONE = 0
    /** Running, queued or paused. */
    const val ON_ITS_WAY = 1
    /** On the phone. */
    const val DONE = 2
    /**
     * Failed: the label says what a tap does ("Retry", "New source"), the error glyph says it
     * failed, the reason is in its description.
     */
    const val FAILED = 3

    /** [Face.progress] of one on its way whose total isn't known yet: no made-up percent. */
    const val UNKNOWN = -1f

    /** The action's face for a film's download ([d]: this profile's, the one that matters most). */
    data class Face(
        val state: Int,
        @StringRes val label: Int,
        /** On its way: the fraction, or [UNKNOWN] with no total yet. */
        val progress: Float,
        /**
         * Not moving (queued, not running yet, or paused): its ring lies flat and still, as the
         * kit's ([com.fahadali.lumora.ui.m3e.components.LumoraDownloadRing]); running, it waves.
         */
        val queued: Boolean,
        /** The description is the failure's reason (DownloadText.reason), not the label. */
        val reason: Boolean,
    )

    /**
     * One short line under the icon, at the size of the other actions' labels: the state while it
     * is on its way or here ("Downloading", "Paused", "Downloaded"), and once it failed what a tap
     * does ([tap]): "New source" when only another source fixes it, else "Retry". Never the status
     * "Download failed" (that is the error glyph and the description).
     */
    fun face(d: DownloadItem?): Face = when (d?.state) {
        null -> Face(NONE, R.string.download, 0f, queued = false, reason = false)
        DownloadItem.State.RUNNING -> Face(ON_ITS_WAY, R.string.downloading, progress(d), queued = false, reason = false)
        DownloadItem.State.QUEUED -> Face(ON_ITS_WAY, R.string.downloading, progress(d), queued = true, reason = false)
        DownloadItem.State.PAUSED -> Face(ON_ITS_WAY, R.string.dlr1_face_paused, progress(d), queued = true, reason = false)
        DownloadItem.State.DONE -> Face(DONE, R.string.downloaded, 1f, queued = false, reason = false)
        DownloadItem.State.FAILED -> Face(
            FAILED,
            if (d.needsNewSource) R.string.dlr1_face_new_source else R.string.download_retry,
            0f, queued = false, reason = true,
        )
    }

    private fun progress(d: DownloadItem): Float = if (d.total > 0) d.progress else UNKNOWN

    /** What a tap on the film's Download does. */
    enum class Tap {
        /** Nothing yet: start one (the sources list, or the IPTV link). */
        START,
        /** On its way: Downloads. */
        OPEN_DOWNLOADS,
        /** On the phone: Play / Delete. */
        MENU,
        /** Failed, and only another source fixes it: the sources list (the pick replaces it). */
        NEW_SOURCE,
        /** Failed, and trying again may fix it: it goes back in the queue. */
        RETRY,
        /** Failed, nothing to do from here: Downloads, at the item. */
        OPEN_AT_ITEM,
    }

    /** [d]'s tap; [canPick]: this page can show the title's sources (a Stremio title). */
    fun tap(d: DownloadItem?, canPick: Boolean): Tap = when (d?.state) {
        null -> Tap.START
        DownloadItem.State.DONE -> Tap.MENU
        DownloadItem.State.RUNNING, DownloadItem.State.QUEUED, DownloadItem.State.PAUSED -> Tap.OPEN_DOWNLOADS
        DownloadItem.State.FAILED -> when {
            d.needsNewSource && canPick -> Tap.NEW_SOURCE
            d.canRetry -> Tap.RETRY
            else -> Tap.OPEN_AT_ITEM
        }
    }

    /** What a Download says: [text], and a View action ([view]) to Downloads. */
    data class Notice(@StringRes val text: Int, val view: Boolean)

    fun notice(r: EnqueueResult): Notice = when (r) {
        EnqueueResult.ADDED -> Notice(R.string.download_added, view = false)
        EnqueueResult.RETRIED -> Notice(R.string.dlfix_downloading_again, view = false)
        EnqueueResult.ON_ITS_WAY -> Notice(R.string.dlfix_already_downloading, view = true)
        EnqueueResult.ALREADY_HERE -> Notice(R.string.download_already, view = true)
    }

    /** Something was queued: a new download, or a failed one started again. */
    fun queued(r: EnqueueResult): Boolean = r == EnqueueResult.ADDED || r == EnqueueResult.RETRIED

    /**
     * A season's Download, said at once after the first episode's pick, while the others' sources
     * are still looked for (that can take a minute): the first one's word, with View whatever it
     * was (the season is on its way to Downloads).
     */
    fun seasonStart(first: EnqueueResult): Notice = notice(first).copy(view = true)

    /**
     * A season's Download, once every episode was asked for: [count] really queued (ADDED +
     * RETRIED); with none, [why] (on its way wins over already here; null: nothing was even asked,
     * e.g. no episode had a source).
     */
    data class SeasonNotice(val count: Int, val why: Notice?)

    fun season(results: List<EnqueueResult>): SeasonNotice {
        val n = results.count(::queued)
        val why = when {
            n > 0 -> null
            EnqueueResult.ON_ITS_WAY in results -> notice(EnqueueResult.ON_ITS_WAY)
            EnqueueResult.ALREADY_HERE in results -> notice(EnqueueResult.ALREADY_HERE)
            else -> null
        }
        return SeasonNotice(n, why)
    }
}
