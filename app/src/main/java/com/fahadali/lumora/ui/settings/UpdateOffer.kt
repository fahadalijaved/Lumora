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
import com.fahadali.lumora.data.update.Changes
import com.fahadali.lumora.data.update.UpdateInstaller
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.work.UpdateDownloadWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A newer Lumora offers itself when the app is opened (the owner, 2026-12-27: "it should be giving update automatically at opening
 * app"), on the phone and on the TV: once per version, and again a day after "Later". Off with "Check automatically".
 * Nothing is downloaded or installed without a tap in the dialog.
 */
internal object UpdateOffer {
    private const val TAG = "update_offer"
    private const val NEWS_TAG = "whats_new"
    private const val LOOK_MS = 300L
    private const val CALM_LOOKS = 5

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

    /**
     * From the main page's onCreate. [covered]: a start screen stands over the page (who's watching, the loading screen).
     * [free]: nothing at all does, a menu or a PIN neither; not asked any more once the offer itself is up.
     */
    fun follow(act: AppCompatActivity, covered: () -> Boolean, free: () -> Boolean = { !covered() }) {
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // First what the last update brought, then whether there is a newer one.
                if (withContext(Dispatchers.IO) { Changes.sinceLastTime(act) }.isNotEmpty()) {
                    while (true) {
                        settled(free = free)
                        open(act, NEWS_TAG) { WhatsNewDialog() }
                        while (isOpen(act, NEWS_TAG) && !covered()) delay(LOOK_MS)
                        if (!isOpen(act, NEWS_TAG)) break
                        close(act, NEWS_TAG)
                    }
                }
                if (Updates.lookAtOpening(act)) check(act, show = false)
                state(act).collectLatest { s ->
                    val version = updateVersion(s) ?: return@collectLatest
                    // The app was ended by the very switch it had asked for: that install goes on.
                    val waiting = s is UpdateUi.Ready && Updates.wanted(act) == version
                    val offer = (s is UpdateUi.Found || s is UpdateUi.Ready) && Updates.autoCheck(act) && Updates.offerDue(act, version)
                    if (!waiting && !offer) return@collectLatest
                    while (true) {
                        settled(free = free)
                        open(act)
                        Updates.markTold(act, version)
                        if (waiting) act.app.appScope.launch { UpdateInstaller.carryOn(act.applicationContext, (s as UpdateUi.Ready).file, version) }
                        // Gone: it was answered. Something came over the page: it steps aside, and comes back when that is gone.
                        while (isOpen(act) && !covered()) delay(LOOK_MS)
                        if (!isOpen(act)) break
                        close(act)
                    }
                }
            }
        }
    }

    /** Free for a second and a half on end: between two start screens the page lies open for a moment. */
    internal suspend fun settled(everyMs: Long = LOOK_MS, free: () -> Boolean) {
        var calm = 0
        while (calm < CALM_LOOKS) {
            delay(everyMs)
            calm = if (free()) calm + 1 else 0
        }
    }

    private fun isOpen(act: AppCompatActivity, tag: String = TAG) = act.supportFragmentManager.findFragmentByTag(tag) != null

    private fun close(act: AppCompatActivity, tag: String = TAG) {
        val fm = act.supportFragmentManager
        if (!fm.isStateSaved) fm.findFragmentByTag(tag)?.let { fm.beginTransaction().remove(it).commitNowAllowingStateLoss() }
    }

    fun open(act: AppCompatActivity) = open(act, TAG) { UpdateDialog() }

    private fun open(act: AppCompatActivity, tag: String, make: () -> M3eDialogFragment) {
        val fm = act.supportFragmentManager
        if (act.isFinishing || fm.isStateSaved || fm.findFragmentByTag(tag) != null) return
        fm.beginTransaction().add(android.R.id.content, make(), tag).commitNowAllowingStateLoss()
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
                // Only an answer keeps it quiet for a day; hidden while it downloads, it comes back when that is done.
                if (state !is UpdateUi.Downloading) updateVersion(state)?.let { Updates.markOffered(context, it) }
                dismiss()
            },
            installing = installing,
            onAllow = { UpdateInstaller.askForPermission(context) },
            onConfirmAgain = { UpdateInstaller.confirmAgain(context) },
        )
    }
}
