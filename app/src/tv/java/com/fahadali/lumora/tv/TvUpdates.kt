package com.fahadali.lumora.tv

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.settings.UpdateUi

/** What Settings says about an update on the TV. All the rest is the phone's own ([com.fahadali.lumora.ui.settings.UpdateOffer]). */
internal object TvUpdates {
    private fun online(context: Context): Boolean = runCatching {
        val net = context.getSystemService(android.net.ConnectivityManager::class.java)
        net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }.getOrDefault(false)

    /** Settings' line under "Check for updates". */
    fun line(context: Context, s: UpdateUi): String = when (s) {
        UpdateUi.Idle -> context.getString(if (Updates.nightly(context)) R.string.update_check_summary_nightly else R.string.update_check_summary)
        UpdateUi.Checking -> context.getString(R.string.update_checking)
        UpdateUi.UpToDate -> context.getString(R.string.update_up_to_date)
        // On a working connection it isn't the viewer's: nothing is out for the TV, or GitHub didn't answer.
        UpdateUi.Failed -> context.getString(if (online(context)) R.string.tv_update_none else R.string.update_check_failed)
        is UpdateUi.Found -> context.getString(R.string.update_available, s.release.version)
        is UpdateUi.Downloading -> context.getString(R.string.update_downloading)
        is UpdateUi.Ready -> context.getString(R.string.update_ready_short, s.release.version)
        is UpdateUi.DownloadFailed -> context.getString(R.string.update_download_failed_short)
    }
}
