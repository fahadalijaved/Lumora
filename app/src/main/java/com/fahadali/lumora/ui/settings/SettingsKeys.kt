package com.fahadali.lumora.ui.settings

import android.content.SharedPreferences
import androidx.annotation.ArrayRes
import androidx.core.content.edit
import com.fahadali.lumora.R

/**
 * Every value the Settings pages save, with its key and default: the same ones the old preference
 * XMLs had (settings_*.xml; the Liquid glass keys went with the glass in W3), in the app's default SharedPreferences, so
 * nothing changes for the user. The pages read and write ONLY through these (SettingsKeysTest
 * holds them to the old XMLs' keys and defaults).
 *
 * The old pages also wrote a preference's default the first time it was shown (androidx.preference
 * does that); [ensureDefaults] keeps doing it, so code that reads a key with another default sees
 * the same value as before.
 */
object SettingsKeys {

    sealed class Pref(val key: String)

    class Bool(key: String, val default: Boolean) : Pref(key) {
        fun get(prefs: SharedPreferences): Boolean = prefs.getBoolean(key, default)
        fun set(prefs: SharedPreferences, value: Boolean) = prefs.edit { putBoolean(key, value) }
    }

    /** A string; a list when [entries] / [values] are given (the summary is the chosen entry). */
    class Str(
        key: String,
        val default: String?,
        @ArrayRes val entries: Int = 0,
        @ArrayRes val values: Int = 0,
    ) : Pref(key) {
        fun get(prefs: SharedPreferences): String? = prefs.getString(key, default)
        fun set(prefs: SharedPreferences, value: String?) = prefs.edit { putString(key, value) }
    }

    /** A set of strings (a multi-select list). No default: unset until the user picks. */
    class StrSet(key: String, @ArrayRes val entries: Int, @ArrayRes val values: Int) : Pref(key) {
        fun get(prefs: SharedPreferences): Set<String> = prefs.getStringSet(key, null).orEmpty()
        fun set(prefs: SharedPreferences, value: Set<String>) = prefs.edit { putStringSet(key, value) }
    }

    // ── Sources and accounts ──
    val ASK_SOURCE_AT_START = Bool("ask_source_at_start", true)
    val STREMIO_SYNC_PROGRESS = Bool("stremio_sync_progress", true)
    val AUTO_REFRESH_HOURS = Str("auto_refresh_hours", "24", R.array.refresh_entries, R.array.refresh_values)
    /** With IPTV, straight to the channel watched last (the TV app and the phone's). */
    val TV_START_LAST = Bool("tv_start_last_channel", false)
    val REFRESH_WIFI_ONLY = Bool("refresh_wifi_only", true)
    val TRAKT_MARK_WATCHED = Bool("trakt_mark_watched", true)
    val TRAKT_IMPORT_HISTORY = Bool("trakt_import_history", true)
    val SIMKL_MARK_WATCHED = Bool("simkl_mark_watched", true)
    val SIMKL_IMPORT_HISTORY = Bool("simkl_import_history", true)

    // ── Appearance ──
    val THEME = Str(com.fahadali.lumora.data.ThemePrefs.KEY_MODE, "DARK", R.array.theme_options, R.array.theme_modes)
    val FONT = Str(com.fahadali.lumora.ui.cine.LumoraFonts.KEY, "lumora", R.array.font_options, R.array.font_modes)
    val GLOW = Bool("lumora_glow", true)
    val SOUNDS = Bool(com.fahadali.lumora.ui.common.SoftSounds.KEY, false)
    val PROFILE_FOLLOWS = Bool("lumora_profile_follows", true)
    val PURE_BLACK = Bool(com.fahadali.lumora.data.ThemePrefs.KEY_PURE_BLACK, false)
    val LIVING_ART = Bool("lumora_living_art", true)
    val APP_COLOUR = Str(com.fahadali.lumora.ui.lumen.AppColour.KEY, "watching")
    val BREATHING = Bool("lumora_breathing", true)
    val TRAILERS = Str("lumora_trailers", "wifi", R.array.lumora_trailers_entries, R.array.lumora_trailers_values)
    val COVER_HOME = Str("lumora_cover_home", "classic", R.array.lumora_cover_home_entries, R.array.lumora_cover_home_values)
    val TONIGHT = Bool("lumora_tonight", true)
    val HOME_POSTER_TITLES = Bool("home_poster_titles", false)
    val TAB_ICONS = Str(com.fahadali.lumora.ui.lumen.LumoraPrefs.KEY_TAB_ICONS, com.fahadali.lumora.ui.lumen.LumoraPrefs.TAB_ICONS_LUMORA, R.array.tab_icons_entries, R.array.tab_icons_values)
    val TAB_BAR_SCROLL = Str("tab_bar_scroll", "hide", R.array.tab_bar_scroll_entries, R.array.tab_bar_scroll_values)

    /**
     * Where the profile button is (W4-PROFILE): "top" (the strip's avatar, the default) or
     * "bottom" (an M3E FAB menu above the bottom bar; ShellProfilePlacement reads it).
     */
    val PROFILE_BUTTON = Str("profile_button_position", "top", R.array.profile_button_entries, R.array.profile_button_values)

    // ── Playback ──
    val STREMIO_RESUME_MODE = Str("stremio_resume_mode", "last", R.array.stremio_resume_entries, R.array.stremio_resume_values)
    val RESUME_PLAYBACK = Bool("resume_playback", true)
    val AUTOPLAY_NEXT = Bool("autoplay_next", true)
    val ASK_STILL_WATCHING = Bool("ask_still_watching", true)
    val HIDE_SPOILERS = Bool("hide_spoilers", false)
    val SKIP_INTROS_AUTO = Bool("skip_intros_auto", false)
    val DEFAULT_ASPECT = Str("default_aspect", "0", R.array.aspect_entries, R.array.aspect_values)
    val SEEK_STEP = Str("seek_step_s", "10", R.array.seek_step_entries, R.array.seek_step_values)
    val SMART_RESUME = Bool("smart_resume", true)
    val RESUME_RECAP = Bool("resume_recap", true)
    val MISSED_THAT = Bool("missed_that", true)
    val EVEN_SOUND = Str("even_sound", "off", R.array.even_sound_entries, R.array.even_sound_values)
    val EVEN_SOUND_LEVEL = Bool("even_sound_level", false)
    val SOURCE_PLAY_MODE = Str("source_play_mode", "list", R.array.source_play_entries, R.array.source_play_values)
    val SOURCE_MAX_QUALITY = Str("source_max_quality", "any", R.array.source_quality_entries, R.array.source_quality_values)
    val SOURCE_HIDE_CAM = Bool("source_hide_cam", true)
    val SOURCE_PREFER_PINNED = Bool("source_prefer_pinned", true)
    val TORRENTS_ON = Bool("torrents_on", true)
    val TORRENTS_WIFI_ONLY = Bool("torrents_wifi_only", false)
    val TORRENT_UPLOAD = Str("torrent_upload", "limited", R.array.torrent_upload_entries, R.array.torrent_upload_values)
    val LIVE_FORMAT = Str("live_format", "auto", R.array.live_format_entries, R.array.live_format_values)
    val BUFFER_SECONDS = Str("buffer_seconds", "30", R.array.buffer_entries, R.array.buffer_values)
    val SOFTWARE_DECODING = Bool("software_decoding", false)

    // ── Playback › Source filters ──
    val SOURCE_SORT = Str("source_sort", "best", R.array.source_sort_entries, R.array.source_sort_values)
    val SOURCE_MAX_SIZE = Str("source_max_size", "any", R.array.source_size_entries, R.array.source_size_values)
    val SOURCE_HIDE = StrSet("source_hide", R.array.source_hide_entries, R.array.source_hide_values)
    val SOURCE_EXCLUDE_WORDS = Str("source_exclude_words", null)
    val SOURCE_SMALLER_ON_MOBILE = Bool("source_smaller_on_mobile", false)

    // ── Subtitles and audio (the language lists are filled in code: SettingsEnv.languageChoices) ──
    val SUBTITLES_ON = Bool("subtitles_on", false)
    val SUBTITLES_AUTO = Bool("subtitles_auto", true)
    val SUBTITLES_LINE_UP = Bool("subtitles_line_up", true)
    val AUDIO_LANGUAGE = Str("audio_language", "")
    val SUBTITLE_LANGUAGE = Str("subtitle_language", "")
    val OPENSUBTITLES_API_KEY = Str("opensubtitles_api_key", "")
    val SUBTITLE_LANGUAGES = Str("subtitle_languages", "en")

    // ── Downloads ──
    val DOWNLOADS_WIFI_ONLY = Bool("downloads_wifi_only", true)
    val DOWNLOADS_DELETE_WATCHED = Bool("downloads_delete_watched", false)
    val DOWNLOADS_NEXT_EPISODE = Bool("downloads_next_episode", false)

    // ── Parental controls ──
    val RELOCK_AFTER = Str("relock_after", "start", R.array.r2pf_relock_entries, R.array.r2pf_relock_values)
    val ASK_PROFILE_AT_START = Bool("ask_profile_at_start", false)
    val HIDE_ADULT = Bool("hide_adult", true)

    /** Bedtime: kept per active row as "nightly_limit_<id>" (the old page's own key, not persisted under its XML key). */
    const val NIGHTLY_LIMIT_DEFAULT = "0"
    fun nightlyLimitKey(activePlaylistId: Long) = "nightly_limit_$activePlaylistId"

    /** What each page saved (written with its default when the page is first shown, as before). */
    val SOURCES = listOf(
        ASK_SOURCE_AT_START, STREMIO_SYNC_PROGRESS, AUTO_REFRESH_HOURS, REFRESH_WIFI_ONLY,
        TRAKT_MARK_WATCHED, TRAKT_IMPORT_HISTORY, SIMKL_MARK_WATCHED, SIMKL_IMPORT_HISTORY,
    )
    val APPEARANCE = listOf(THEME, PURE_BLACK, FONT, GLOW, SOUNDS, LIVING_ART, APP_COLOUR, PROFILE_FOLLOWS, BREATHING, TRAILERS, COVER_HOME, TONIGHT, HOME_POSTER_TITLES, TAB_ICONS, TAB_BAR_SCROLL, PROFILE_BUTTON)
    val PLAYBACK = listOf(
        STREMIO_RESUME_MODE, RESUME_PLAYBACK, AUTOPLAY_NEXT, ASK_STILL_WATCHING, HIDE_SPOILERS, SKIP_INTROS_AUTO,
        DEFAULT_ASPECT, SEEK_STEP, SMART_RESUME, RESUME_RECAP, MISSED_THAT, EVEN_SOUND, EVEN_SOUND_LEVEL,
        SOURCE_PLAY_MODE, SOURCE_MAX_QUALITY, SOURCE_HIDE_CAM, SOURCE_PREFER_PINNED, TORRENTS_ON, TORRENTS_WIFI_ONLY,
        TORRENT_UPLOAD, LIVE_FORMAT, BUFFER_SECONDS, SOFTWARE_DECODING,
    )
    val SOURCE_FILTERS = listOf(SOURCE_SORT, SOURCE_MAX_SIZE, SOURCE_HIDE, SOURCE_EXCLUDE_WORDS, SOURCE_SMALLER_ON_MOBILE)
    val SUBTITLES = listOf(SUBTITLES_ON, SUBTITLES_AUTO, SUBTITLES_LINE_UP, AUDIO_LANGUAGE, SUBTITLE_LANGUAGE, OPENSUBTITLES_API_KEY, SUBTITLE_LANGUAGES)
    val DOWNLOADS = listOf(DOWNLOADS_WIFI_ONLY, DOWNLOADS_DELETE_WATCHED, DOWNLOADS_NEXT_EPISODE)
    val PARENTAL = listOf(RELOCK_AFTER, ASK_PROFILE_AT_START, HIDE_ADULT)

    val ALL: List<Pref> = (SOURCES + APPEARANCE + PLAYBACK + SOURCE_FILTERS + SUBTITLES + DOWNLOADS + PARENTAL)
        .distinctBy { it.key }

    /**
     * Writes the default of every one of [page]'s values that was never saved, as androidx.preference
     * did when a page was shown. Values without a default (a multi-select, the words to hide) stay unset.
     */
    fun ensureDefaults(prefs: SharedPreferences, page: List<Pref>) {
        val missing = page.filter { !prefs.contains(it.key) }
        if (missing.isEmpty()) return
        prefs.edit {
            for (p in missing) when (p) {
                is Bool -> putBoolean(p.key, p.default)
                is Str -> p.default?.let { putString(p.key, it) }
                is StrSet -> Unit
            }
        }
    }
}
