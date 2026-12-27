@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.update.UpdateInstaller
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.work.UpdateDownloadWork
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import java.io.File

/** The dialog key of the update prompt (Settings › About). */
internal const val UPDATE_DIALOG_KEY = "update"

/**
 * Where the update is, as About draws it. The page holds one of these; everything the row's second
 * line and the prompt say is read from it, so the two can never disagree.
 */
@Immutable
internal sealed interface UpdateUi {
    /** Nothing asked yet this visit. */
    data object Idle : UpdateUi

    /** Asking GitHub. */
    data object Checking : UpdateUi

    /** Asked, and this is the newest there is. */
    data object UpToDate : UpdateUi

    /** The ask failed (no network, GitHub said no). */
    data object Failed : UpdateUi

    /** A newer release, and the file built for this phone. */
    data class Found(val release: Updates.Release, val asset: Updates.Asset) : UpdateUi

    data class Downloading(val release: Updates.Release, val done: Long, val total: Long) : UpdateUi

    /** Downloaded and its SHA-256 checked: waiting for the system's install dialog. */
    data class Ready(val release: Updates.Release, val file: File) : UpdateUi

    /** The download failed or didn't match the release's SHA256SUMS. */
    data class DownloadFailed(val release: Updates.Release, val asset: Updates.Asset) : UpdateUi
}

/**
 * What's new in the release that was found, and the one button that downloads and installs it.
 * While it downloads the same dialog shows how far along it is; the download can be left and come
 * back to, because the file is kept and only checked again (Updates.download).
 */
@Composable
internal fun UpdatePrompt(
    state: UpdateUi,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
    /** Where an install the user started stands: after Install, the dialog follows it. */
    installing: UpdateInstaller.Phase = UpdateInstaller.Phase.Idle,
    onAllow: () -> Unit = {},
    onConfirmAgain: () -> Unit = {},
) {
    val release = when (state) {
        is UpdateUi.Found -> state.release
        is UpdateUi.Downloading -> state.release
        is UpdateUi.Ready -> state.release
        is UpdateUi.DownloadFailed -> state.release
        else -> null
    } ?: return
    val scroll = rememberScrollState()
    FormDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.remoteScroll(scroll, rememberCoroutineScope()),
        title = { Text(stringResource(R.string.update_dialog_title, release.version)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                when (state) {
                    is UpdateUi.Downloading -> {
                        val total = state.total
                        val context = LocalContext.current
                        Text(
                            if (total > 0) {
                                stringResource(R.string.update_downloading_of, mb(context, state.done), mb(context, total))
                            } else {
                                stringResource(R.string.update_downloading)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            if (total > 0) {
                                LinearProgressIndicator(
                                    progress = { (state.done.toFloat() / total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }

                    is UpdateUi.Ready -> when (installing) {
                        UpdateInstaller.Phase.Idle -> Text(
                            stringResource(R.string.update_ready),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        is UpdateInstaller.Phase.NeedsPermission -> Text(
                            stringResource(if (installing.still) R.string.update_installing_still else R.string.update_installing_permission),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        is UpdateInstaller.Phase.Preparing -> {
                            Text(stringResource(R.string.update_installing_preparing), style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                        }

                        is UpdateInstaller.Phase.Confirming -> {
                            Text(stringResource(R.string.update_installing_confirm), style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                        }
                    }

                    is UpdateUi.DownloadFailed -> Text(
                        stringResource(R.string.update_download_failed),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    else -> Unit
                }
                val parts = remember(release.notes) { com.fahadali.lumora.data.update.Changes.partsOf(release.notes) }
                val notes = remember(release.notes) { Updates.dialogNotes(release.notes) }
                val busy = state is UpdateUi.Ready && installing != UpdateInstaller.Phase.Idle
                if (notes.isNotBlank() && state !is UpdateUi.Downloading && !busy) {
                    val room = Modifier.padding(top = if (state is UpdateUi.Found) 0.dp else 16.dp).heightIn(max = 360.dp).dialogScroll(scroll, MaterialTheme.colorScheme.surfaceContainerHigh)
                    // New, better and fixed as in What's new; a release written another way as plain text.
                    if (parts.isNotEmpty()) ChangesText(parts, room) else Text(notes, room, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateUi.Found -> LumoraDialogMainAction(
                    label = stringResource(R.string.update_download_and_install),
                    onClick = onDownload,
                )

                is UpdateUi.Ready -> when (installing) {
                    UpdateInstaller.Phase.Idle -> LumoraDialogMainAction(
                        label = stringResource(R.string.update_install),
                        onClick = onInstall,
                    )

                    is UpdateInstaller.Phase.NeedsPermission -> LumoraDialogMainAction(
                        label = stringResource(R.string.update_open_settings),
                        onClick = onAllow,
                    )

                    is UpdateInstaller.Phase.Confirming -> if (installing.confirm != null) {
                        LumoraDialogMainAction(
                            label = stringResource(R.string.update_show_again),
                            onClick = onConfirmAgain,
                        )
                    } else {
                        Box(Modifier.padding(horizontal = 12.dp)) { LoadingIndicator() }
                    }

                    is UpdateInstaller.Phase.Preparing -> Box(Modifier.padding(horizontal = 12.dp)) { LoadingIndicator() }
                }

                is UpdateUi.DownloadFailed -> LumoraDialogMainAction(
                    label = stringResource(R.string.update_try_again),
                    onClick = onDownload,
                )

                is UpdateUi.Downloading -> Box(Modifier.padding(horizontal = 12.dp)) { LoadingIndicator() }
                else -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(if (state is UpdateUi.Downloading) R.string.update_hide else R.string.update_later))
            }
        },
    )
}

/**
 * The download job's state, as About draws it ([UpdateDownloadWork]). Null: no job has run, so the
 * page shows whatever the last check found.
 *
 * The job outlives the page on purpose, so this is read from WorkManager rather than held in the
 * composition: come back to About mid-download and the progress is where it really is.
 */
internal fun jobState(info: androidx.work.WorkInfo?): UpdateUi? {
    val work = info ?: return null
    // The job echoes what it is fetching into both (WorkInfo never carries a worker's input).
    val said = if (work.progress.keyValueMap.isNotEmpty()) work.progress else work.outputData
    val release = UpdateDownloadWork.releaseOf(said) ?: return null
    val asset = UpdateDownloadWork.assetOf(said) ?: return null
    // A job for a version this install already has (or is past) is history, not an offer: after
    // updating to 0.1.1.69 the finished 0.1.1.69 job is still in WorkManager, and it must not say
    // "ready to install" about the version that is running.
    if (!Updates.isNewer(release.version)) return null
    return when (work.state) {
        androidx.work.WorkInfo.State.ENQUEUED, androidx.work.WorkInfo.State.RUNNING -> UpdateUi.Downloading(
            release,
            work.progress.getLong(UpdateDownloadWork.KEY_DONE, 0L),
            work.progress.getLong(UpdateDownloadWork.KEY_TOTAL, asset.size).takeIf { it > 0 } ?: asset.size,
        )

        androidx.work.WorkInfo.State.SUCCEEDED ->
            work.outputData.getString(UpdateDownloadWork.KEY_FILE)?.let { UpdateUi.Ready(release, File(it)) }
                ?: UpdateUi.DownloadFailed(release, asset)

        androidx.work.WorkInfo.State.FAILED -> UpdateUi.DownloadFailed(release, asset)
        androidx.work.WorkInfo.State.CANCELLED -> null
        androidx.work.WorkInfo.State.BLOCKED -> UpdateUi.Downloading(release, 0L, asset.size)
    }
}

/** The release an update state is about; null for the states that have none. */
internal fun updateVersion(state: UpdateUi): String? = when (state) {
    is UpdateUi.Found -> state.release.version
    is UpdateUi.Downloading -> state.release.version
    is UpdateUi.Ready -> state.release.version
    is UpdateUi.DownloadFailed -> state.release.version
    else -> null
}

/**
 * What About shows: the download job's state, unless the last check found a NEWER release than the
 * job is about, then that. A finished or failed job for an older version stays in WorkManager
 * until it is pruned, and taking it first kept offering a version that had already been replaced.
 * With no newer find, the job wins: it is where the bytes really are.
 */
internal fun newestUpdate(fromJob: UpdateUi?, asked: UpdateUi): UpdateUi {
    val job = fromJob ?: return asked
    val jobV = updateVersion(job) ?: return asked
    val askedV = updateVersion(asked) ?: return job
    return if (Updates.compare(askedV, jobV) > 0) asked else job
}

/** "24.9 MB", the way a download reads. */
/** A size in the phone's own units and language ("12 MB", "12 Mo"). */
private fun mb(context: android.content.Context, bytes: Long): String = android.text.format.Formatter.formatShortFileSize(context, bytes)

/** The second line of About's "Check for updates" row. Plain: the settings group builds its rows
 * outside a composition, so this only reads strings. */
internal fun updateRowSummary(state: UpdateUi, env: SettingsEnv): String = when (state) {
    UpdateUi.Checking -> env.s(R.string.update_checking)
    UpdateUi.UpToDate -> env.s(R.string.update_up_to_date)
    UpdateUi.Failed -> env.s(R.string.update_check_failed)
    is UpdateUi.Found -> env.s(R.string.update_available, state.release.version)
    is UpdateUi.Downloading -> env.s(R.string.update_downloading)
    is UpdateUi.Ready -> env.s(R.string.update_ready_short, state.release.version)
    is UpdateUi.DownloadFailed -> env.s(R.string.update_download_failed_short)
    UpdateUi.Idle ->
        if (Updates.nightly(env.activity)) env.s(R.string.update_check_summary_nightly)
        else env.s(R.string.update_check_summary)
}
