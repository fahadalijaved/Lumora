package com.fahadali.lumora.ui.settings

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.app
import com.fahadali.lumora.data.update.UpdateInstaller
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.work.UpdateDownloadWork
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A newer Lumora offers itself when the app is opened (the owner, 2026-12-27: "it should be giving update automatically at opening
 * app"), on the phone and on the TV: once per version, and again a day after "Later". Off with "Check automatically".
 * Nothing is downloaded or installed without a tap in the dialog.
 */
internal object UpdateOffer {
    private const val TAG = "update_offer"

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

    /** From the main page's onCreate. [free]: nothing stands over the page (who's watching, a PIN, the loading screen, a menu). */
    fun follow(act: AppCompatActivity, free: () -> Boolean) {
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (Updates.lookAtOpening(act)) check(act, show = false)
                state(act).collectLatest { s ->
                    val version = updateVersion(s) ?: return@collectLatest
                    // The app was ended by the very switch it had asked for: that install goes on.
                    val waiting = s is UpdateUi.Ready && Updates.wanted(act) == version
                    val offer = (s is UpdateUi.Found || s is UpdateUi.Ready) && Updates.autoCheck(act) && Updates.offerDue(act, version)
                    if (!waiting && !offer) return@collectLatest
                    // What stands over the page comes a moment after the start: covered or not is only known then.
                    delay(1000)
                    while (!free()) delay(300)
                    open(act)
                    Updates.markOffered(act, version)
                    Updates.markTold(act, version)
                    if (waiting) act.app.appScope.launch { UpdateInstaller.carryOn(act.applicationContext, (s as UpdateUi.Ready).file, version) }
                }
            }
        }
    }

    fun open(act: AppCompatActivity) {
        val fm = act.supportFragmentManager
        if (act.isFinishing || fm.isStateSaved || fm.findFragmentByTag(TAG) != null) return
        fm.beginTransaction().add(android.R.id.content, UpdateDialog(), TAG).commitAllowingStateLoss()
    }

    /** What there is to open: a newer one found, on its way, ready, or one whose download failed. */
    fun waiting(s: UpdateUi): Boolean = updateVersion(s) != null
}

/** The update dialog on any page: what is new, one button, and how far it is. */
internal class UpdateDialog : M3eDialogFragment() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val state by UpdateOffer.state(context).collectAsStateWithLifecycle(UpdateUi.Idle)
        val installing by UpdateInstaller.state.collectAsStateWithLifecycle()
        val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        // Back from "Install unknown apps" with it allowed: the install goes on by itself.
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
            onDismiss = {
                UpdateInstaller.forget(context)
                dismiss()
            },
            installing = installing,
            onAllow = { UpdateInstaller.askForPermission(context) },
            onConfirmAgain = { UpdateInstaller.confirmAgain(context) },
        )
    }
}
