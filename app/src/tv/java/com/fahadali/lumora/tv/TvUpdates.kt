package com.fahadali.lumora.tv

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.update.UpdateInstaller
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.settings.UpdatePrompt
import com.fahadali.lumora.ui.settings.UpdateUi
import com.fahadali.lumora.ui.settings.jobState
import com.fahadali.lumora.ui.settings.newestUpdate
import com.fahadali.lumora.ui.settings.updateVersion
import com.fahadali.lumora.work.UpdateDownloadWork
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The TV app updates itself: the phone's own machinery (Updates, the download job that checks the file, the installer) and
 * its own dialog, from releases of the TV's own. Asked for in Settings, and once a day when Home comes up; a newer one is
 * then a chip on Home. Nothing is downloaded or installed without OK on it.
 */
internal object TvUpdates {
    private const val TAG = "tv_update"
    private val DAY_MS = TimeUnit.HOURS.toMillis(24)

    private val asked = MutableStateFlow<UpdateUi>(UpdateUi.Idle)
    private var job: Job? = null

    /** Where it stands: what was asked here, or the one download (which goes on without any screen). */
    fun state(context: Context): Flow<UpdateUi> = combine(UpdateDownloadWork.flow(context), asked) { work, mine -> newestUpdate(jobState(work), mine) }

    /** Asks GitHub. [show]: opens the dialog when there is a newer one. */
    fun check(act: AppCompatActivity, show: Boolean) {
        if (job?.isActive == true) return
        val ctx = act.applicationContext
        job = ctx.app.appScope.launch {
            asked.value = UpdateUi.Checking
            val release = Updates.latest(ctx)
            val asset = release?.let(Updates::assetFor)
            asked.value = when {
                release == null -> UpdateUi.Failed
                !Updates.isNewer(release.version) -> UpdateUi.UpToDate
                asset == null -> UpdateUi.Failed
                else -> {
                    // A download held for an older one is dropped, not offered beside this.
                    val held = jobState(UpdateDownloadWork.flow(ctx).first())?.let(::updateVersion)
                    if (held != null && Updates.compare(held, release.version) < 0) UpdateDownloadWork.cancel(ctx)
                    UpdateUi.Found(release, asset)
                }
            }
            if (release != null) Updates.markChecked(ctx)
            if (show && asked.value is UpdateUi.Found) act.runOnUiThread { open(act) }
        }
    }

    /** Once a day, quietly. */
    fun checkDaily(act: AppCompatActivity) {
        if (Updates.autoCheck(act) && System.currentTimeMillis() - Updates.lastCheck(act) > DAY_MS) check(act, show = false)
    }

    fun open(act: AppCompatActivity) {
        val fm = act.supportFragmentManager
        if (act.isFinishing || fm.isStateSaved || fm.findFragmentByTag(TAG) != null) return
        fm.beginTransaction().add(android.R.id.content, TvUpdateDialog(), TAG).commitAllowingStateLoss()
    }

    /** What there is to open: a newer one found, on its way, ready, or one whose download failed. */
    fun waiting(s: UpdateUi): Boolean = s is UpdateUi.Found || s is UpdateUi.Downloading || s is UpdateUi.Ready || s is UpdateUi.DownloadFailed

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

/** The phone's update dialog, on the TV: what is new, one button, and how far it is. */
internal class TvUpdateDialog : M3eDialogFragment() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val state by TvUpdates.state(context).collectAsStateWithLifecycle(UpdateUi.Idle)
        val installing by UpdateInstaller.state.collectAsStateWithLifecycle()
        val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        // Back from the TV's "Install unknown apps" with it allowed: the install goes on by itself.
        LaunchedEffect(life) { if (life == Lifecycle.State.RESUMED) UpdateInstaller.resumed(context) }
        UpdatePrompt(
            state = state,
            onDownload = {
                when (val now = state) {
                    is UpdateUi.Found -> UpdateDownloadWork.start(context, now.release, now.asset)
                    is UpdateUi.DownloadFailed -> UpdateDownloadWork.start(context, now.release, now.asset)
                    else -> Unit
                }
            },
            onInstall = { (state as? UpdateUi.Ready)?.let { r -> scope.launch { UpdateInstaller.start(context, r.file, r.release.version) } } },
            onDismiss = { dismiss() },
            installing = installing,
            onAllow = { UpdateInstaller.askForPermission(context) },
            onConfirmAgain = { UpdateInstaller.confirmAgain(context) },
        )
    }
}
