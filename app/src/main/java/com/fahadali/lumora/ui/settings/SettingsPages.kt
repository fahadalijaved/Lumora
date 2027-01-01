@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.Relock
import com.fahadali.lumora.data.download.Downloads
import com.fahadali.lumora.data.update.UpdateInstaller
import com.fahadali.lumora.data.update.Updates
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.work.UpdateWork
import kotlinx.coroutines.launch
import com.fahadali.lumora.ui.m3e.settings.ActionSheet
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage

// ── Playback ──

@Composable
internal fun PlaybackPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val stremio = env.isStremioNow()
    val p = env.prefs
    SettingsPage(title = stringResource(R.string.pref_cat_playback)) {
        group("main") {
            switchPref(env, SettingsKeys.RESUME_PLAYBACK, R.string.pref_resume, R.string.pref_resume_summary)
            switchPref(env, SettingsKeys.AUTOPLAY_NEXT, R.string.pref_autoplay, R.string.pref_autoplay_summary)
            // "Still watching?" after three untouched episodes: only while the next one plays by itself.
            switchPref(
                env, SettingsKeys.ASK_STILL_WATCHING, R.string.r1_player_pref_ask_still_watching,
                R.string.r1_player_pref_ask_still_watching_summary, enabled = SettingsKeys.AUTOPLAY_NEXT.get(p),
            )
            switchPref(env, SettingsKeys.HIDE_SPOILERS, R.string.pref_hide_spoilers, R.string.pref_hide_spoilers_summary)
            switchPref(env, SettingsKeys.SKIP_INTROS_AUTO, R.string.pref_skip_auto, R.string.r1_player_pref_skip_auto_summary)
            listPref(env, host, SettingsKeys.DEFAULT_ASPECT, R.string.pref_aspect)
            listPref(env, host, SettingsKeys.SEEK_STEP, R.string.pref_seek_step)
        }
        header(env.s(R.string.pref_cat_catch_up), "catch_up")
        group("catch_up") {
            switchPref(env, SettingsKeys.SMART_RESUME, R.string.pref_smart_resume, R.string.pref_smart_resume_summary)
            switchPref(env, SettingsKeys.RESUME_RECAP, R.string.pref_resume_recap, R.string.pref_resume_recap_summary)
            switchPref(env, SettingsKeys.MISSED_THAT, R.string.pref_missed_that, R.string.pref_missed_that_summary)
        }
        header(env.s(R.string.pref_cat_sound), "sound")
        group("sound") {
            listPref(env, host, SettingsKeys.EVEN_SOUND, R.string.pref_even_sound)
            switchPref(env, SettingsKeys.EVEN_SOUND_LEVEL, R.string.pref_level_channels, R.string.pref_level_channels_summary)
        }
        if (stremio) {
            // How a source is chosen (Stremio only).
            header(env.s(R.string.pref_cat_sources), "sources")
            group("sources") {
                listPref(env, host, SettingsKeys.STREMIO_RESUME_MODE, R.string.pref_stremio_resume)
                listPref(env, host, SettingsKeys.SOURCE_PLAY_MODE, R.string.pref_source_play)
                listPref(env, host, SettingsKeys.SOURCE_MAX_QUALITY, R.string.pref_source_quality)
                switchPref(env, SettingsKeys.SOURCE_HIDE_CAM, R.string.pref_source_hide_cam, R.string.pref_source_hide_cam_summary)
                switchPref(env, SettingsKeys.SOURCE_PREFER_PINNED, R.string.pref_source_pinned, R.string.pref_source_pinned_summary)
                pageLink("source_filters", env.s(R.string.sources_filters), env.s(R.string.sources_filters_summary)) {
                    env.open(SettingsActivity.Page.SOURCE_FILTERS)
                }
            }
            // The built-in torrent player (Stremio only).
            header(env.s(R.string.pref_cat_torrents), "torrents")
            group("torrents") {
                val torrents = SettingsKeys.TORRENTS_ON.get(p)
                switchPref(env, SettingsKeys.TORRENTS_ON, R.string.pref_torrents_on, R.string.pref_torrents_on_summary)
                switchPref(env, SettingsKeys.TORRENTS_WIFI_ONLY, R.string.pref_torrents_wifi, R.string.pref_torrents_wifi_summary, enabled = torrents)
                listPref(env, host, SettingsKeys.TORRENT_UPLOAD, R.string.pref_torrent_upload, enabled = torrents)
            }
        }
        header(env.s(R.string.pref_cat_streams), "streams")
        group("streams") {
            if (!stremio) listPref(env, host, SettingsKeys.LIVE_FORMAT, R.string.pref_live_format)
            listPref(env, host, SettingsKeys.BUFFER_SECONDS, R.string.pref_buffer)
            switchPref(env, SettingsKeys.SOFTWARE_DECODING, R.string.pref_sw_decode, R.string.pref_sw_decode_summary)
        }
    }
}

// ── Playback › Source filters (the sources list, the player's list and every automatic pick) ──

@Composable
internal fun SourceFiltersPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    SettingsPage(title = stringResource(R.string.sources_filters)) {
        group("filters") {
            listPref(env, host, SettingsKeys.SOURCE_SORT, R.string.pref_source_sort)
            listPref(env, host, SettingsKeys.SOURCE_MAX_SIZE, R.string.pref_source_max_size)
            multiPref(env, host, SettingsKeys.SOURCE_HIDE, R.string.pref_source_hide, R.string.pref_source_hide_summary)
            textPref(env, host, SettingsKeys.SOURCE_EXCLUDE_WORDS, R.string.pref_source_words)
            switchPref(env, SettingsKeys.SOURCE_SMALLER_ON_MOBILE, R.string.pref_source_smaller, R.string.pref_source_smaller_summary)
        }
    }
}

// ── Subtitles and audio ──

@Composable
internal fun SubtitlesPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val stremio = env.isStremioNow()
    SettingsPage(title = stringResource(R.string.settings_subtitles)) {
        group("main") {
            switchPref(env, SettingsKeys.SUBTITLES_ON, R.string.pref_subtitles)
            switchPref(
                env, SettingsKeys.SUBTITLES_AUTO, R.string.pref_subs_auto, R.string.pref_subs_auto_summary,
                enabled = SettingsKeys.SUBTITLES_ON.get(env.prefs),
            )
            switchPref(
                env, SettingsKeys.SUBTITLES_LINE_UP, R.string.pref_subs_line_up, R.string.pref_subs_line_up_summary,
                enabled = SettingsKeys.SUBTITLES_ON.get(env.prefs),
            )
            pageLink("subtitle_style", env.s(R.string.subs_style), env.s(R.string.pref_subs_style_summary)) {
                env.open(SettingsActivity.Page.SUBTITLE_STYLE)
            }
            codeListPref(env, host, SettingsKeys.AUDIO_LANGUAGE, R.string.pref_audio_language, env.languageChoices(audio = true))
            codeListPref(env, host, SettingsKeys.SUBTITLE_LANGUAGE, R.string.pref_subtitle_language, env.languageChoices(audio = false))
        }
        // OpenSubtitles: IPTV only (Stremio's addons make the key unnecessary).
        if (!stremio) {
            header(env.s(R.string.pref_cat_opensubtitles), "opensubtitles")
            group("opensubtitles") {
                textPref(env, host, SettingsKeys.OPENSUBTITLES_API_KEY, R.string.pref_os_key, R.string.pref_os_key_summary)
                textPref(env, host, SettingsKeys.SUBTITLE_LANGUAGES, R.string.pref_sub_langs, R.string.pref_sub_langs_summary)
            }
        }
    }
}

// ── Downloads ──

@Composable
internal fun DownloadsPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val prefs = env.prefs
    val folder = prefs.getString(Downloads.KEY_FOLDER, null)
    val folderName = remember(folder) {
        folder?.let {
            androidx.documentfile.provider.DocumentFile.fromTreeUri(env.activity, Uri.parse(it))?.name
                ?: Uri.decode(it.substringAfterLast("%3A", it.substringAfterLast('/')))
        }
    }
    // Any folder (SD card, Downloads, Movies…): kept with a persistable permission.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            env.activity.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        prefs.edit { putString(Downloads.KEY_FOLDER, uri.toString()) }
        host.changed()
    }
    SettingsPage(title = stringResource(R.string.downloads)) {
        group("main") {
            pageLink("open_downloads", env.s(R.string.pref_open_downloads), env.s(R.string.pref_open_downloads_summary)) {
                env.activity.startActivity(DownloadsActivity.intent(env.activity))
            }
            choice("download_folder", env.s(R.string.pref_download_folder), folderName ?: env.s(R.string.download_folder_app_summary)) {
                host.open("download_folder")
            }
            switchPref(env, SettingsKeys.DOWNLOADS_WIFI_ONLY, R.string.r2dl_pref_wifi_only, R.string.r2dl_pref_wifi_only_summary)
        }
        dialog("download_folder") {
            ActionSheet(
                env.s(R.string.pref_download_folder),
                listOf(
                    Triple(Icons.Rounded.FolderOpen, env.s(R.string.download_folder_choose)) {
                        pickFolder.launch(prefs.getString(Downloads.KEY_FOLDER, null)?.let(Uri::parse))
                    },
                    Triple(Icons.Rounded.Smartphone, env.s(R.string.download_folder_app)) {
                        prefs.edit { remove(Downloads.KEY_FOLDER) }
                    },
                ),
            )
        }
        // Netflix-style smart downloads (R2-06, P45).
        header(env.s(R.string.r2dl_pref_cat_smart), "smart")
        group("smart") {
            switchPref(env, SettingsKeys.DOWNLOADS_DELETE_WATCHED, R.string.r2dl_pref_delete_watched, R.string.r2dl_pref_delete_watched_summary)
            switchPref(env, SettingsKeys.DOWNLOADS_NEXT_EPISODE, R.string.r2dl_pref_next_episode, R.string.r2dl_pref_next_episode_summary)
        }
    }
}

// ── Parental controls ──

/** A PIN asked for to change the nightly limit: this, then the new value. */
private const val PURPOSE_LIMIT = "nightly_limit:"
/** The parental PIN asked before "Ask who's watching at start" goes off (R2-12, P43). */
private const val PURPOSE_ASK_PROFILE = "ask_profile_off"
/** ... and before "Ask for the PIN again" asks less often: this, then the new value. */
private const val PURPOSE_RELOCK = "relock_after:"
/** A profile's PIN set or taken off from the profile lock row. */
private const val PURPOSE_PROFILE_LOCK = "settings"

/** Bedtime's list (its value is kept per active row, under [SettingsKeys.nightlyLimitKey]). */
private val NIGHTLY_LIMIT = SettingsKeys.Str("nightly_limit", SettingsKeys.NIGHTLY_LIMIT_DEFAULT, R.array.nightly_limit_entries, R.array.nightly_limit_values)

/**
 * Stremio's profile lock; Bedtime (per profile); IPTV's adult filter; and the parental PIN in both
 * modes, saying what it guards in each. With the PIN set, loosening a parental control needs it
 * (P43): turning off "Ask who's watching", asking for a profile's PIN less often, showing adult
 * groups, changing Bedtime. Tightening never does.
 */
@Composable
internal fun ParentalPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val stremio = env.isStremioNow()
    val prefs = env.prefs
    val pinSet = env.pinStore.isSet
    fun limitKey() = SettingsKeys.nightlyLimitKey(env.app.settings.activePlaylistId)
    fun pin(mode: String, purpose: String? = null) = host.open(pinKey(mode, -1, purpose))

    /** What a PIN dialog of this page did (it may come back after a fold: the page is built again). */
    fun afterPin(profile: Long, purpose: String?, event: String) {
        when (event) {
            PinDialog.EVENT_SET -> host.snack(env.s(R.string.pin_set))
            PinDialog.EVENT_REMOVED -> host.snack(env.s(R.string.pin_removed))
            PinDialog.EVENT_UNLOCKED -> if (profile < 0) when {
                purpose?.startsWith(PURPOSE_LIMIT) == true -> prefs.edit { putString(limitKey(), purpose.removePrefix(PURPOSE_LIMIT)) }
                purpose == PURPOSE_ASK_PROFILE -> SettingsKeys.ASK_PROFILE_AT_START.set(prefs, false)
                purpose?.startsWith(PURPOSE_RELOCK) == true -> SettingsKeys.RELOCK_AFTER.set(prefs, purpose.removePrefix(PURPOSE_RELOCK))
                purpose == null -> SettingsKeys.HIDE_ADULT.set(prefs, false)
            }
        }
    }

    SettingsPage(title = stringResource(R.string.pref_cat_parental)) {
        host.dialog?.let { key ->
            parsePinKey(key)?.let { (mode, profile, purpose) ->
                dialog(key) { PinPrompt(mode, profile) { event -> afterPin(profile, purpose, event) } }
            }
        }
        if (stremio) {
            header(env.s(R.string.pref_cat_profiles), "profiles")
            group("profiles") {
                val p = env.stremioProfile
                val locked = p != null && env.app.profileLock.isLocked(p.id)
                // "Lock this profile": the profile's own PIN, never worded like the parental PIN below.
                // An on / off state, so a switch shows it; flipping it only opens the PIN dialog, and
                // the switch follows once a PIN is set or taken off (the page reads the lock again).
                switch(
                    "profile_lock", env.s(R.string.parental_profile_lock),
                    when {
                        p == null -> null
                        locked -> env.s(R.string.pref_profile_lock_on, p.name)
                        // No "Off ·" beside the switch: it says so itself.
                        else -> env.s(R.string.w3pa_profile_lock_off, p.name)
                    },
                    checked = locked,
                    enabled = p != null,
                ) {
                    if (p != null) host.open(pinKey(if (locked) PinDialog.MODE_REMOVE else PinDialog.MODE_SET, p.id, PURPOSE_PROFILE_LOCK))
                }
                listPref(env, host, SettingsKeys.RELOCK_AFTER, R.string.r2pf_relock_title) { value ->
                    val now = SettingsKeys.RELOCK_AFTER.get(prefs)
                    if (pinSet && Relock.loosens(now, value)) pin(PinDialog.MODE_UNLOCK, "$PURPOSE_RELOCK$value")
                    else SettingsKeys.RELOCK_AFTER.set(prefs, value)
                }
                switchPref(env, SettingsKeys.ASK_PROFILE_AT_START, R.string.pref_ask_profile, R.string.pref_ask_profile_summary) { on ->
                    if (!on && pinSet) pin(PinDialog.MODE_UNLOCK, PURPOSE_ASK_PROFILE) // applied only after the right PIN
                    else SettingsKeys.ASK_PROFILE_AT_START.set(prefs, on)
                }
            }
        }
        // Bedtime: episodes a night for the profile in use, kept per profile; says whose it is.
        header(env.s(R.string.pref_cat_bedtime), "bedtime")
        group("bedtime") {
            val current = prefs.getString(limitKey(), SettingsKeys.NIGHTLY_LIMIT_DEFAULT)
            val choice = env.array(NIGHTLY_LIMIT.entries).getOrNull(env.array(NIGHTLY_LIMIT.values).indexOf(current))
            val forWhom = env.owner?.name?.let { env.s(R.string.r3_lists_for, it) }
            val summary = when {
                forWhom == null -> choice
                choice.isNullOrEmpty() -> forWhom
                else -> env.s(R.string.r3_lists_choice_for, choice, forWhom)
            }
            listPref(env, host, NIGHTLY_LIMIT, R.string.pref_nightly_limit, current = current, summary = summary) { value ->
                if (pinSet) pin(PinDialog.MODE_UNLOCK, "$PURPOSE_LIMIT$value") // applied only after the right PIN
                else prefs.edit { putString(limitKey(), value) }
            }
        }
        // The parental PIN under a header like every other group: with the adult filter it guards
        // (IPTV), or as the lock on Bedtime, profiles and addons (Stremio).
        header(env.s(if (stremio) R.string.parental_cat_lock else R.string.parental_cat_adult), "parental_pin")
        group("parental_pin") {
            if (!stremio) {
                switchPref(env, SettingsKeys.HIDE_ADULT, R.string.pref_hide_adult, R.string.pref_hide_adult_summary) { on ->
                    if (!on && pinSet) pin(PinDialog.MODE_UNLOCK) // applied only after the right PIN
                    else SettingsKeys.HIDE_ADULT.set(prefs, on)
                }
            }
            // On / off like the profile lock: a switch that opens the PIN dialog (set or take off).
            // The summary says what the PIN does, never "Off ·" / "On ·" next to the switch that shows it.
            val pinSummary = env.s(
                when {
                    stremio && pinSet -> R.string.w3pa_pin_on_stremio
                    stremio -> R.string.w3pa_pin_off_stremio
                    pinSet -> R.string.w3pa_pin_on
                    else -> R.string.w3pa_pin_off
                },
            )
            switch("parental_pin", env.s(R.string.pref_pin), pinSummary, checked = pinSet) {
                pin(if (pinSet) PinDialog.MODE_REMOVE else PinDialog.MODE_SET)
            }
        }
    }
}

// ── About Lumora ──

@Composable
internal fun AboutPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val appName = env.s(R.string.app_name)
    val licenceKey = noticeKey(Notices.APP_LICENCE, appName)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Lumora updates itself from its GitHub releases (data/update/Updates): nobody has to open a
    // browser and pick the right file. The page holds where the update is; the row's second line
    // and the prompt both read it, so they can never disagree.
    // Checking is a one-second request and lives here; DOWNLOADING does not. It is a job
    // (UpdateDownloadWork): a foreground worker that keeps going with the app closed and the screen
    // off. Running it in this scope meant leaving the page, locking the phone or folding it
    // cancelled the download and threw away every byte (the owner, 2026-12-21). The page now just
    // WATCHES the job, so it can be left and come back to mid-download.
    var asked by remember { mutableStateOf<UpdateUi>(UpdateUi.Idle) }
    val job by com.fahadali.lumora.work.UpdateDownloadWork.flow(context)
        .collectAsStateWithLifecycle(initialValue = null)
    // The newer of the two wins: a download job is history once a check has found something
    // newer (a stale 0.1.1.69 download must never hide 0.1.1.70; the owner, 2026-12-21).
    val update = newestUpdate(jobState(job), asked)
    var autoUpdate by remember { mutableStateOf(Updates.autoCheck(context)) }
    val installing by UpdateInstaller.state.collectAsStateWithLifecycle()
    // Back from "Install unknown apps": an install the user asked for carries on by itself.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        scope.launch { UpdateInstaller.resumed(context) }
    }
    // The installer is NEVER opened by the page itself, only by the Install button. A finished
    // download stays in WorkManager, so an effect that installed whenever the page saw "ready"
    // threw Android's install dialog up on every visit and again each time the user backed out of
    // it: it could not be dismissed (the owner, 2026-12-21). Ready shows the prompt's Install.

    fun check() {
        if (update is UpdateUi.Checking || update is UpdateUi.Downloading) return
        scope.launch {
            asked = UpdateUi.Checking
            val release = Updates.latest(context)
            if (release == null) {
                asked = UpdateUi.Failed
                return@launch
            }
            Updates.markChecked(context)
            if (!Updates.isNewer(release.version)) {
                asked = UpdateUi.UpToDate
                return@launch
            }
            val asset = Updates.assetFor(release)
            if (asset == null) {
                asked = UpdateUi.Failed
                return@launch
            }
            Updates.markTold(context, release.version)
            // A download still held for an older version is dropped, not offered next to this one.
            jobState(job)?.let { held ->
                if (updateVersion(held)?.let { Updates.compare(it, release.version) < 0 } == true) {
                    com.fahadali.lumora.work.UpdateDownloadWork.cancel(context)
                }
            }
            asked = UpdateUi.Found(release, asset)
            host.open(UPDATE_DIALOG_KEY)
        }
    }

    /** Hands the download to the job; the row and the prompt follow it from there. */
    fun download(release: Updates.Release, asset: Updates.Asset) {
        com.fahadali.lumora.work.UpdateDownloadWork.start(context, release, asset)
    }

    SettingsPage(title = stringResource(R.string.settings_about)) {
        group("about") {
            info("version", appName, env.s(R.string.pref_version, BuildConfig.VERSION_NAME))
            pageLink("changes", env.s(R.string.changes), env.s(R.string.changes_summary)) { env.open(SettingsActivity.Page.CHANGES) }
            action(
                "check_update",
                env.s(R.string.update_check),
                updateRowSummary(update, env),
                enabled = update !is UpdateUi.Checking && update !is UpdateUi.Downloading,
                trailing = if (update is UpdateUi.Checking) ({ LoadingIndicator() }) else null,
            ) {
                when (val now = update) {
                    is UpdateUi.Found -> host.open(UPDATE_DIALOG_KEY)
                    is UpdateUi.Ready -> host.open(UPDATE_DIALOG_KEY)
                    is UpdateUi.DownloadFailed -> host.open(UPDATE_DIALOG_KEY)
                    else -> check()
                }
            }
            switch(
                Updates.KEY_AUTO,
                env.s(R.string.update_auto),
                env.s(R.string.update_auto_summary),
                checked = autoUpdate,
            ) { on ->
                autoUpdate = on
                Updates.setAutoCheck(context, on)
                UpdateWork.schedule(context)
            }
            // Lumora's own licence (a notice) and the libraries' (a page): worded apart, never twins.
            // Both open something to read: the same chevron.
            pageLink("license", env.s(R.string.about_app_licence), env.s(R.string.pref_license_summary)) { host.open(licenceKey) }
            pageLink("licences", env.s(R.string.licences), env.s(R.string.licences_summary)) { env.open(SettingsActivity.Page.LICENCES) }
        }
        dialog(UPDATE_DIALOG_KEY) {
            UpdatePrompt(
                state = update,
                onDownload = {
                    when (val now = update) {
                        is UpdateUi.Found -> download(now.release, now.asset)
                        is UpdateUi.DownloadFailed -> download(now.release, now.asset)
                        else -> Unit
                    }
                },
                onInstall = {
                    (update as? UpdateUi.Ready)?.let { ready ->
                        scope.launch { UpdateInstaller.start(context, ready.file, ready.release.version) }
                    }
                },
                onDismiss = { UpdateInstaller.forget(context); host.dismiss() },
                installing = installing,
                onAllow = { UpdateInstaller.askForPermission(context) },
                onConfirmAgain = { UpdateInstaller.confirmAgain(context) },
            )
        }
        // What is kept and what is sent: paragraphs under their headers, not crammed into a row.
        header(env.s(R.string.pref_privacy), "privacy")
        description(env.s(R.string.r1_player_pref_privacy_summary) + " " + env.s(R.string.people_privacy) + " " + env.s(R.string.ratings_privacy) + " " + env.s(R.string.devices_privacy), "privacy")
        // Where the skip times come from (data services, not code licences).
        header(env.s(R.string.r1_player_pref_data_sources), "data_sources")
        description(env.s(R.string.r1_player_pref_data_sources_summary), "data_sources")
        dialog(licenceKey) { NoticePrompt(Notices.APP_LICENCE, appName) }
    }
}
