package com.fahadali.lumora.ui.main

import com.fahadali.lumora.R
import com.fahadali.lumora.ui.settings.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The profile button's place (W4-PROFILE): Top by default; at the bottom the FAB menu's items are
 * exactly the strip's actions for the page (ShellTopBarRules) plus the profile entry, never on Search,
 * and the strip keeps only its back button.
 */
class ShellProfilePlacementTest {

    private fun bar(section: Int, stremio: Boolean, hero: Boolean, back: Boolean = false) = ShellTopBar(
        back = back,
        actions = ShellTopBarRules.actionIds(section, stremio, hero, downloadsBusy = false)
            .map { ShellAction(it, "a$it", ShellTopBarRules.symbolFor(it)) },
        profileTitle = "Profile",
        profile = null,
        profileTint = 1 to 2,
        download = 0.5f,
    )

    @Test fun defaultIsTop() {
        assertEquals(ShellProfilePlacement.TOP, ShellProfilePlacement.of(null))
        assertEquals(ShellProfilePlacement.TOP, ShellProfilePlacement.of(""))
        assertEquals(ShellProfilePlacement.TOP, ShellProfilePlacement.of("sideways"))
        assertEquals(ShellProfilePlacement.BOTTOM, ShellProfilePlacement.of("bottom"))
        assertEquals("the setting's key", ShellProfilePlacement.KEY, SettingsKeys.PROFILE_BUTTON.key)
        assertEquals("the setting's default", ShellProfilePlacement.TOP, SettingsKeys.PROFILE_BUTTON.default)
        assertTrue("on the Appearance page", SettingsKeys.PROFILE_BUTTON in SettingsKeys.APPEARANCE)
    }

    @Test fun topKeepsTheStripWhole() {
        val b = bar(R.id.nav_home, stremio = true, hero = true)
        assertEquals(b, ShellProfilePlacement.strip(b, bottom = false))
        assertTrue("no FAB at the top", ShellProfilePlacement.fabItems(b, bottom = false, section = R.id.nav_home).isEmpty())
        assertFalse(ShellProfilePlacement.showsFab(bottom = false, section = R.id.nav_home))
    }

    @Test fun bottomStripKeepsOnlyBack() {
        val b = bar(R.id.nav_guide, stremio = false, hero = false, back = true)
        val s = ShellProfilePlacement.strip(b, bottom = true)
        assertTrue("the back button stays", s.back)
        assertTrue("no actions on top", s.actions.isEmpty())
        assertNull("no avatar on top", s.profile)
        assertNull(s.profileTint)
        assertNull("no ring on top", s.download)
    }

    @Test fun iptvLiveTv() {
        val b = bar(R.id.nav_live, stremio = false, hero = false)
        assertEquals(
            listOf(R.id.action_guide, R.id.action_link, R.id.action_multiview, R.id.action_settings, R.id.action_profile),
            ShellProfilePlacement.fabItems(b, bottom = true, section = R.id.nav_live),
        )
    }

    @Test fun stremioLiveTvHasNoGuide() {
        val b = bar(R.id.nav_live, stremio = true, hero = false)
        assertEquals(listOf(R.id.action_settings, R.id.action_profile), ShellProfilePlacement.fabItems(b, true, R.id.nav_live))
    }

    @Test fun moviesAndSeries() {
        for (section in listOf(R.id.nav_movies, R.id.nav_series)) for (stremio in listOf(true, false)) {
            val b = bar(section, stremio, hero = true)
            assertEquals(
                listOf(
                    R.id.action_categories, R.id.action_edit_rows, R.id.action_downloads, R.id.action_switch_source,
                    R.id.action_settings, R.id.action_profile,
                ),
                ShellProfilePlacement.fabItems(b, true, section),
            )
        }
    }

    @Test fun homeAndLibrary() {
        assertEquals(
            listOf(R.id.action_edit_rows, R.id.action_downloads, R.id.action_switch_source, R.id.action_settings, R.id.action_profile),
            ShellProfilePlacement.fabItems(bar(R.id.nav_home, stremio = true, hero = true), true, R.id.nav_home),
        )
        assertEquals(
            ShellTopBarRules.actionIds(R.id.nav_library, false, true, false) + R.id.action_profile,
            ShellProfilePlacement.fabItems(bar(R.id.nav_library, stremio = false, hero = true), true, R.id.nav_library),
        )
    }

    @Test fun theStripsOrderIsKept() {
        // The user's ChipEditor order arrives as the bar's actions: the FAB keeps it as it is.
        val ids = listOf(R.id.action_settings, R.id.action_switch_source, R.id.action_edit_rows)
        val b = ShellTopBar(actions = ids.map { ShellAction(it, "", ShellTopBarRules.symbolFor(it)) })
        assertEquals(ids + R.id.action_profile, ShellProfilePlacement.fabItems(b, true, R.id.nav_home))
    }

    // W6-DLVISIBLE: Downloads on the strip while THIS profile's downloads need it.

    @Test fun downloadsJoinEveryPageWhileTheProfilesDownloadsNeedIt() {
        for (section in listOf(R.id.nav_live, R.id.nav_guide, R.id.nav_search_results)) {
            assertFalse(R.id.action_downloads in ShellTopBarRules.actionIds(section, stremio = false, heroPage = section == R.id.nav_search_results, downloadsBusy = false))
            assertTrue(R.id.action_downloads in ShellTopBarRules.actionIds(section, stremio = false, heroPage = section == R.id.nav_search_results, downloadsBusy = true))
        }
        // The hero pages always offer it (Top bar buttons may hide it)...
        assertTrue(R.id.action_downloads in ShellTopBarRules.actionIds(R.id.nav_home, stremio = true, heroPage = true, downloadsBusy = false))
        // ...hidden by the user, it comes back while the downloads need it, at the end.
        val hidden = listOf(R.id.action_edit_rows, R.id.action_settings)
        assertEquals(hidden, ShellTopBarRules.withDownloads(hidden, downloadsBusy = false))
        assertEquals(hidden + R.id.action_downloads, ShellTopBarRules.withDownloads(hidden, downloadsBusy = true))
        val shown = listOf(R.id.action_downloads, R.id.action_settings)
        assertEquals("never twice", shown, ShellTopBarRules.withDownloads(shown, downloadsBusy = true))
    }

    private fun summary(active: Int = 0, waiting: Int = 0, paused: Int = 0, failed: Int = 0, done: Int = 0) =
        com.fahadali.lumora.data.download.DownloadSummary(
            active = active, waitingForWifi = waiting, paused = paused, failed = failed, done = done,
            bytesDone = 0, bytesTotal = 0, fraction = null, newest = null,
            hasAny = active + waiting + paused + failed + done > 0,
        )

    @Test fun finishedDownloadsFollowTheUsersTopBarButtons() {
        // Running, queued (to run or for Wi-Fi) and failed ones bring the button back...
        assertTrue(ShellTopBarRules.downloadsBusy(summary(active = 1)))
        assertTrue(ShellTopBarRules.downloadsBusy(summary(waiting = 1, done = 4)))
        assertTrue(ShellTopBarRules.downloadsBusy(summary(failed = 1, done = 4)))
        // ...finished (or paused) ones alone don't: a user who hid Downloads keeps it hidden while
        // a film sits downloaded for months.
        assertFalse(ShellTopBarRules.downloadsBusy(summary(done = 3)))
        assertFalse(ShellTopBarRules.downloadsBusy(summary(paused = 1, done = 3)))
        assertFalse(ShellTopBarRules.downloadsBusy(com.fahadali.lumora.data.download.DownloadSummary.EMPTY))
    }

    @Test fun searchHasNoFab() {
        val b = bar(R.id.nav_search_results, stremio = false, hero = true)
        assertFalse(ShellProfilePlacement.showsFab(bottom = true, section = R.id.nav_search_results))
        assertTrue(ShellProfilePlacement.fabItems(b, true, R.id.nav_search_results).isEmpty())
    }
}
