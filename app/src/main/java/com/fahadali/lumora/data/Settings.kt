package com.fahadali.lumora.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * App settings, backed by the default SharedPreferences so the SESL
 * PreferenceFragment in SettingsFragment edits the same keys.
 */
class Settings(context: Context) {
    val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    var activePlaylistId: Long
        get() = prefs.getLong(KEY_ACTIVE_PLAYLIST, -1)
        // apply(), not commit(): the value is in memory at once (every reader and the flow see it),
        // and the disk write is not waited for on the main thread. It still survives Android
        // killing the app in the background right after a switch (it must reopen in the same place,
        // IPTV vs Stremio, which profile): the system finishes pending apply() writes before it
        // reports an activity stopped, and a backgrounded app is only killed after that.
        set(value) { if (value != activePlaylistId) prefs.edit { putLong(KEY_ACTIVE_PLAYLIST, value) } }

    /** Hours between background refreshes; 0 = off. */
    val autoRefreshHours: Int get() = prefs.getString(KEY_AUTO_REFRESH, "24")?.toIntOrNull() ?: 24
    val refreshOnWifiOnly: Boolean get() = prefs.getBoolean(KEY_WIFI_ONLY, true)
    val hideAdult: Boolean get() = prefs.getBoolean(KEY_HIDE_ADULT, true)
    val resumePlayback: Boolean get() = prefs.getBoolean(KEY_RESUME, true)
    val autoplayNext: Boolean get() = prefs.getBoolean(KEY_AUTOPLAY_NEXT, true)
    /** "Still watching?" after three untouched episodes in a row (Settings > Playback, R1-03). */
    val askStillWatching: Boolean get() = prefs.getBoolean(KEY_ASK_STILL_WATCHING, true)
    /** Settings > Playback > Hide spoilers: an unwatched episode keeps its still and plot to itself. */
    val hideSpoilers: Boolean get() = prefs.getBoolean(KEY_HIDE_SPOILERS, false)
    /** How far a double-tap skips, in ms (Settings > Playback). */
    val seekStepMs: Long get() = (prefs.getString(KEY_SEEK_STEP, "10")?.toLongOrNull() ?: 10L).coerceIn(5, 60) * 1000
    /** "auto", "ts" or "m3u8". */
    val liveFormat: String get() = prefs.getString(KEY_LIVE_FORMAT, "auto") ?: "auto"
    /** 0 = fit, 1 = crop, 2 = stretch. */
    val defaultAspect: Int get() = prefs.getString(KEY_ASPECT, "0")?.toIntOrNull() ?: 0
    val preferSoftwareDecoding: Boolean get() = prefs.getBoolean(KEY_SW_DECODE, false)
    val preferredAudioLanguage: String? get() = prefs.getString(KEY_AUDIO_LANG, "")?.ifBlank { null }?.takeIf { it != AUDIO_ORIGINAL }

    /** The audio language to insist on: the chosen one, else the phone's; null = "Original audio". */
    val audioLanguage: String? get() = when (val v = prefs.getString(KEY_AUDIO_LANG, "")) {
        AUDIO_ORIGINAL -> null
        null, "" -> java.util.Locale.getDefault().language
        else -> v
    }

    /** Subtitles: the chosen language, else the audio one, else the phone's. */
    val subtitleLanguage: String get() = prefs.getString(KEY_SUB_LANG, "")?.ifBlank { null }
        ?: audioLanguage ?: java.util.Locale.getDefault().language
    val subtitlesOn: Boolean get() = prefs.getBoolean(KEY_SUBTITLES, false)

    /**
     * A subtitle choice the user made in a player (a track, an addon's file, Off, the CC key / the
     * swipe): kept as the default, so the next film or show starts the same way. It used to live for
     * the session only, and English had to be picked again on every title.
     */
    fun rememberSubtitles(on: Boolean, language: String?) = prefs.edit {
        putBoolean(KEY_SUBTITLES, on)
        if (on) Lang.settingsCode(language)?.let { putString(KEY_SUB_LANG, it) }
    }
    /** The second subtitle language (its code), shown over the first one; null: none. */
    var secondSubtitles: String?
        get() = prefs.getString(KEY_SUB_SECOND, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit { if (value == null) remove(KEY_SUB_SECOND) else putString(KEY_SUB_SECOND, value) }
    val bufferSeconds: Int get() = prefs.getString(KEY_BUFFER, "30")?.toIntOrNull() ?: 30

    // Catch-up kit (Settings › Playback › Catch-up).
    val smartResume: Boolean get() = prefs.getBoolean(KEY_SMART_RESUME, true)
    val resumeRecap: Boolean get() = prefs.getBoolean(KEY_RESUME_RECAP, true)
    val missedThat: Boolean get() = prefs.getBoolean(KEY_MISSED_THAT, true)

    // ── Home / Movies / Series rows the user switched off ("Edit rows") ──
    private fun hiddenKey(playlistId: Long, page: String) = "hidden_rows_${playlistId}_$page"

    fun hiddenRows(playlistId: Long, page: String): Set<String> =
        prefs.getStringSet(hiddenKey(playlistId, page), emptySet()).orEmpty()

    fun setHiddenRows(playlistId: Long, page: String, keys: Set<String>) =
        prefs.edit { putStringSet(hiddenKey(playlistId, page), keys.toSet()) }

    fun hiddenRowsFlow(playlistId: Long, page: String): Flow<Set<String>> = callbackFlow {
        val key = hiddenKey(playlistId, page)
        trySend(hiddenRows(playlistId, page))
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k == key) trySend(hiddenRows(playlistId, page))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged()

    /** Emits the key that changed (and once at start with null). */
    fun changes(): Flow<String?> = callbackFlow {
        trySend(null)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> trySend(key) }
        prefs.registerOnSharedPreferenceChangeListener(l)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    fun activePlaylistFlow(): Flow<Long> = callbackFlow {
        trySend(activePlaylistId)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_ACTIVE_PLAYLIST) trySend(activePlaylistId)
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged()

    fun hideAdultFlow(): Flow<Boolean> = callbackFlow {
        trySend(hideAdult)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_HIDE_ADULT) trySend(hideAdult)
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged()

    companion object {
        const val KEY_ACTIVE_PLAYLIST = "active_playlist"
        const val KEY_AUTO_REFRESH = "auto_refresh_hours"
        const val KEY_WIFI_ONLY = "refresh_wifi_only"
        const val KEY_HIDE_ADULT = "hide_adult"
        const val KEY_RESUME = "resume_playback"
        const val KEY_AUTOPLAY_NEXT = "autoplay_next"
        const val KEY_ASK_STILL_WATCHING = "ask_still_watching"
        const val KEY_HIDE_SPOILERS = "hide_spoilers"
        const val KEY_SEEK_STEP = "seek_step_s"
        const val KEY_LIVE_FORMAT = "live_format"
        const val KEY_ASPECT = "default_aspect"
        const val KEY_SW_DECODE = "software_decoding"
        const val KEY_AUDIO_LANG = "audio_language"
        const val KEY_SUB_LANG = "subtitle_language"
        const val KEY_SUB_SECOND = "subtitle_second"
        /** "Original audio": play the track the video itself marks as default. */
        const val AUDIO_ORIGINAL = "orig"
        const val KEY_SUBTITLES = "subtitles_on"
        const val KEY_BUFFER = "buffer_seconds"
        const val KEY_SMART_RESUME = "smart_resume"
        const val KEY_RESUME_RECAP = "resume_recap"
        const val KEY_MISSED_THAT = "missed_that"
    }
}
