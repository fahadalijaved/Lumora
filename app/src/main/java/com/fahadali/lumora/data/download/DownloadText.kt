package com.fahadali.lumora.data.download

import android.content.Context
import com.fahadali.lumora.R

/** A failed download in words the user can act on (the raw "HTTP 403" was all it said). */
object DownloadText {
    fun reason(context: Context, item: DownloadItem): String = when (item.kind) {
        // An IPTV link has no other source to choose (W6-DLFIX): it is tried again.
        DownloadItem.ErrorKind.LINK_EXPIRED -> context.getString(
            if (DirectFetch.isStremio(item)) R.string.download_err_expired else R.string.dlfix_err_link_refused,
        )
        DownloadItem.ErrorKind.NO_PEERS -> context.getString(R.string.download_err_no_peers)
        DownloadItem.ErrorKind.NETWORK -> context.getString(R.string.download_err_network)
        DownloadItem.ErrorKind.STORAGE_FULL -> context.getString(R.string.download_err_storage)
        DownloadItem.ErrorKind.ERROR_CLIP -> context.getString(R.string.r2dl_err_clip)
        DownloadItem.ErrorKind.BAD_FILE -> context.getString(R.string.dlfix_err_bad_file)
        DownloadItem.ErrorKind.MISSING -> context.getString(R.string.dlfix_err_missing)
        // No link at all: DirectFetch's own note is for the log, the row says it in the app's language.
        null -> context.getString(
            R.string.download_failed,
            if (item.url.isNullOrBlank() && item.infoHash == null) context.getString(R.string.download_err_no_link) else item.error.orEmpty(),
        )
    }

    /**
     * Why a queued one hasn't started (R2-06): on mobile data with Download on Wi-Fi only on, or
     * behind another download from the same Xtream account (one connection at a time). Null: it
     * simply waits its turn.
     */
    fun waiting(context: Context, downloads: Downloads, item: DownloadItem): String? = when {
        downloads.waitsForWifi(item) -> context.getString(R.string.r2dl_waiting_wifi)
        downloads.waitsForAccount(item) -> context.getString(R.string.r2dl_waiting_account)
        else -> null
    }
}
