package com.fahadali.lumora.ui.settings

import com.fahadali.lumora.data.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The Compose Settings pages (2026-10-28) must save exactly what the old preference XMLs saved:
 * same keys, same defaults, same kinds, so nothing changes for anyone who updates. The table below
 * is those XMLs (res/xml/settings_*.xml, deleted in that change), frozen: a key / default changed
 * on a page by mistake fails here. The Liquid glass keys (liquid_glass_prefs.xml) left with the
 * glass in W3: nothing reads them and no page writes them.
 */
class SettingsKeysTest {

    private sealed class Old {
        data class Bool(val default: Boolean) : Old()
        data class Str(val default: String?) : Old()
        object StrSet : Old()
    }

    private val old: Map<String, Old> = linkedMapOf(
        // settings_sources.xml
        "ask_source_at_start" to Old.Bool(true),
        "stremio_sync_progress" to Old.Bool(true),
        "auto_refresh_hours" to Old.Str("24"),
        "refresh_wifi_only" to Old.Bool(true),
        "trakt_mark_watched" to Old.Bool(true),
        "trakt_import_history" to Old.Bool(true),
        "simkl_mark_watched" to Old.Bool(true),
        "simkl_import_history" to Old.Bool(true),
        // settings_appearance.xml (theme_choice / theme_system were not persisted: ThemePrefs)
        "lumora_living_art" to Old.Bool(true),
        "lumora_breathing" to Old.Bool(true),
        "lumora_glow" to Old.Bool(true),
        // New 2026-12-25 (soft sounds, the owner): off, so nobody's app changes on update.
        "lumora_sounds" to Old.Bool(false),
        "lumora_theme_mode" to Old.Str("DARK"),
        // New 2026-12-21 (Pure black, asked for on X): off, so nobody's app changes on update.
        "lumora_pure_black" to Old.Bool(false),
        // New 2026-12-22 (App colour, asked for on X): the titles' own, so nobody's app changes on update.
        "lumora_app_colour" to Old.Str("watching"),
        // New 2026-12-23 (the owner asked for the switch): it follows, as it did the day it came.
        "lumora_profile_follows" to Old.Bool(true),
        "lumora_font" to Old.Str("lumora"),
        "lumora_trailers" to Old.Str("wifi"),
        "lumora_cover_home" to Old.Str("classic"),
        // "lumora_desk": the desk is gone (2026-10-29), no setting any more.
        "lumora_tonight" to Old.Bool(true),
        "home_poster_titles" to Old.Bool(false),
        // New 2026-12-22 (the owner: both icon sets, Lumora's own by default).
        "lumora_tab_icons" to Old.Str("lumora"),
        "tab_bar_scroll" to Old.Str("hide"),
        // Wave 4: where the profile button sits (new key, default "top"; ShellProfilePlacementTest)
        "profile_button_position" to Old.Str("top"),
        // settings_playback.xml
        "stremio_resume_mode" to Old.Str("last"),
        "resume_playback" to Old.Bool(true),
        "autoplay_next" to Old.Bool(true),
        "ask_still_watching" to Old.Bool(true),
        "hide_spoilers" to Old.Bool(false),
        "skip_intros_auto" to Old.Bool(false),
        "default_aspect" to Old.Str("0"),
        "seek_step_s" to Old.Str("10"),
        "smart_resume" to Old.Bool(true),
        "resume_recap" to Old.Bool(true),
        "missed_that" to Old.Bool(true),
        "even_sound" to Old.Str("off"),
        "even_sound_level" to Old.Bool(false),
        "source_play_mode" to Old.Str("list"),
        "source_max_quality" to Old.Str("any"),
        "source_hide_cam" to Old.Bool(true),
        "source_prefer_pinned" to Old.Bool(true),
        "torrents_on" to Old.Bool(true),
        "torrents_wifi_only" to Old.Bool(false),
        "torrent_upload" to Old.Str("limited"),
        "live_format" to Old.Str("auto"),
        "buffer_seconds" to Old.Str("30"),
        "software_decoding" to Old.Bool(false),
        // settings_source_filters.xml
        "source_sort" to Old.Str("best"),
        "source_max_size" to Old.Str("any"),
        "source_hide" to Old.StrSet,
        "source_exclude_words" to Old.Str(null),
        "source_smaller_on_mobile" to Old.Bool(false),
        // settings_subtitles.xml
        "subtitles_on" to Old.Bool(false),
        "subtitles_auto" to Old.Bool(true),
        "subtitles_line_up" to Old.Bool(true),
        "audio_language" to Old.Str(""),
        "subtitle_language" to Old.Str(""),
        "opensubtitles_api_key" to Old.Str(""),
        "subtitle_languages" to Old.Str("en"),
        // settings_downloads.xml
        "downloads_wifi_only" to Old.Bool(true),
        "downloads_delete_watched" to Old.Bool(false),
        "downloads_next_episode" to Old.Bool(false),
        // settings_parental.xml (nightly_limit was kept as nightly_limit_<active id>, default "0")
        "relock_after" to Old.Str("start"),
        "ask_profile_at_start" to Old.Bool(false),
        "hide_adult" to Old.Bool(true),
    )

    @Test fun everyOldKeyIsStillSavedWithItsDefault() {
        val now = SettingsKeys.ALL.associateBy { it.key }
        for ((key, was) in old) {
            val pref = now[key] ?: run { fail("$key is no longer on a Settings page"); return }
            when (was) {
                is Old.Bool -> assertEquals(key, was.default, (pref as? SettingsKeys.Bool)?.default ?: fail("$key is not a switch any more"))
                is Old.Str -> {
                    assertTrue("$key is not a string any more", pref is SettingsKeys.Str)
                    assertEquals(key, was.default, (pref as SettingsKeys.Str).default)
                }
                Old.StrSet -> assertTrue("$key is not a multi-select any more", pref is SettingsKeys.StrSet)
            }
        }
    }

    @Test fun noNewKeysSneakedIn() {
        assertEquals(old.keys, SettingsKeys.ALL.map { it.key }.toSet())
    }

    /** No iOS glass (W3): no Liquid glass setting is saved or shown any more. */
    @Test fun liquidGlassIsGone() {
        assertTrue(SettingsKeys.ALL.none { it.key.startsWith("liquid_glass") })
        assertTrue(SettingsActivity.Page.entries.none { it.name.startsWith("LIQUID") })
    }

    @Test fun nightlyLimitStaysPerProfile() {
        assertEquals("nightly_limit_42", SettingsKeys.nightlyLimitKey(42))
        assertEquals("0", SettingsKeys.NIGHTLY_LIMIT_DEFAULT)
    }

    @Test fun readsGiveTheDefaultUntilSaved() {
        val prefs = FakePrefs()
        assertTrue(SettingsKeys.HIDE_ADULT.get(prefs))
        assertEquals("24", SettingsKeys.AUTO_REFRESH_HOURS.get(prefs))
        assertTrue(SettingsKeys.SOURCE_HIDE.get(prefs).isEmpty())
        SettingsKeys.HIDE_ADULT.set(prefs, false)
        SettingsKeys.AUTO_REFRESH_HOURS.set(prefs, "6")
        assertFalse(SettingsKeys.HIDE_ADULT.get(prefs))
        assertEquals("6", SettingsKeys.AUTO_REFRESH_HOURS.get(prefs))
    }

    /** As androidx.preference did when a page was shown: defaults written once, saved values untouched. */
    @Test fun ensureDefaultsWritesOnlyWhatWasNeverSaved() {
        val prefs = FakePrefs()
        SettingsKeys.AUTOPLAY_NEXT.set(prefs, false)
        SettingsKeys.ensureDefaults(prefs, SettingsKeys.PLAYBACK + SettingsKeys.SOURCE_FILTERS)
        assertFalse(prefs.getBoolean("autoplay_next", true))
        assertTrue(prefs.contains("resume_playback"))
        assertEquals("30", prefs.getString("buffer_seconds", null))
        // No default in the old XML: still unset.
        assertFalse(prefs.contains("source_hide"))
        assertFalse(prefs.contains("source_exclude_words"))
    }
}
