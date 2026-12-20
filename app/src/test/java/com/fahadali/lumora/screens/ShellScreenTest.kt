package com.fahadali.lumora.screens

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.ProfileSwitchSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The M3E shell (W2-SHELL, docs/M3E_MIGRATION.md "Shell"), on the cover screen and unfolded, dark,
 * under the Fold's status and gesture bars ([fakeBars]):
 * - the bottom bar for Stremio (no Live TV) and IPTV (six tabs), the selected tab's glow;
 * - the bar compacting ("Shrink to icons") and sliding away, mid-animation (quick captures);
 * - the top strip at rest, opened, and with content scrolled under it (the stretched fade);
 * - the back button on Movie categories and the guide; the avatar's IPTV playlist sheet;
 * - the time picker (open, then a recreate keeps the time picked);
 * - a recreate (a fold) keeps the section.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class ShellScreenTest {

    // ── Stremio: the bar, the strip at rest / open / scrolled ──

    @Test fun stremioCover() = stremio("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun stremioUnfolded() = stremio("unfolded")

    private fun stremio(size: String) {
        Screens.watchdog("shell_stremio_$size", 400)
        Screens.seedStremioProfile()
        withMain { a, _ ->
            Screens.settle(3000)
            fakeBars(a)
            val tabs = a.navigationBar.visibleIds
            assertFalse("Stremio without TV catalogs: no Live TV ($tabs)", R.id.nav_live in tabs)
            assertTrue("Home, Library and Search at least: $tabs", tabs.containsAll(listOf(R.id.nav_home, R.id.nav_library, R.id.nav_search)))
            assertTrue("4 or 5 tabs: $tabs", tabs.size in 4..5)
            assertEquals("Home lit (its glow under the icon)", R.id.nav_home, a.navigationBar.selected)
            Screens.captureWindows(a, "shell_stremio_bar_${size}_dark")

            // The strip opened out of the profile, then folded back.
            a.topStrip.expand()
            Screens.settle(160)
            Screens.captureWindows(a, "shell_strip_opening_${size}_dark")
            Screens.settle(1200)
            assertTrue("the actions are out", a.topStrip.isOpen)
            Screens.captureWindows(a, "shell_strip_open_${size}_dark")
            a.topStrip.collapseSoon(now = true)
            Screens.settle(1000)

            // Content under the strip: down the list, the bars back (as a finger lifting does).
            a.window.decorView.findAllRecyclers().maxByOrNull { it.height }
                ?.scrollBy(0, (a.resources.displayMetrics.heightPixels * 1.6).toInt())
            Screens.settle(800)
            FloatingBarHider.of(a.floatingBar).show()
            Screens.settle(800)
            fakeBars(a)
            System.err.println("ShellScreenTest: band after scrolling = ${a.edge.topBandProgress}")
            Screens.captureWindows(a, "shell_strip_scrolled_${size}_dark")

            // Movies: its tab lit.
            a.select(R.id.nav_movies)
            Screens.settle(2500)
            fakeBars(a)
            assertEquals(R.id.nav_movies, a.navigationBar.selected)
            Screens.captureWindows(a, "shell_stremio_movies_${size}_dark")
        }
    }

    // ── IPTV: six tabs, compaction, sub pages, the playlist sheet ──

    @Test fun iptvCover() = iptv("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun iptvUnfolded() = iptv("unfolded")

    private fun iptv(size: String) {
        Screens.watchdog("shell_iptv_$size", 400)
        Screens.seedIptvPlaylist()
        withMain { a, _ ->
            Screens.settle(3000)
            fakeBars(a)
            val tabs = a.navigationBar.visibleIds
            assertEquals("IPTV: six tabs", listOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series, R.id.nav_library, R.id.nav_search), tabs)
            Screens.captureWindows(a, "shell_iptv_bar_${size}_dark")

            // "Shrink to icons": the labels fold mid-way, then back.
            PreferenceManager.getDefaultSharedPreferences(a).edit()
                .putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_SHRINK).commit()
            val hider = FloatingBarHider.of(a.floatingBar)
            hider.hide()
            Screens.settle(48)
            Screens.captureWindows(a, "shell_bar_compacting_${size}_dark")
            Screens.settle(48)
            Screens.captureWindows(a, "shell_bar_compacting_2_${size}_dark")
            Screens.settle(600)
            // On the rail (unfolded) the compact modes behave as "Hide": nothing shrinks there.
            if (hider.railed) assertFalse("rail: never compact", a.navigationBar.compact)
            else assertTrue("compact", a.navigationBar.compact)
            Screens.captureWindows(a, "shell_bar_compact_${size}_dark")
            hider.show()
            Screens.settle(600)
            assertFalse("full size again", a.navigationBar.compact)
            // The slide away (the default mode), mid-way.
            PreferenceManager.getDefaultSharedPreferences(a).edit()
                .putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_HIDE).commit()
            hider.hide()
            Screens.settle(96)
            Screens.captureWindows(a, "shell_bar_sliding_${size}_dark")
            hider.show()
            Screens.settle(600)

            // The sub pages: the strip's back button.
            for ((id, name) in listOf(R.id.nav_movie_categories to "movie_categories", R.id.nav_guide to "guide")) {
                a.select(id)
                Screens.settle(2500)
                fakeBars(a)
                assertTrue("$name: the strip's back", a.topBar.value.back)
                Screens.captureWindows(a, "shell_back_${name}_${size}_dark")
            }
            a.onBackPressedDispatcher.onBackPressed()
            Screens.settle(1500)
            assertEquals("Back from the guide: where it was opened from", R.id.nav_movie_categories, a.section)
            a.select(R.id.nav_live)
            Screens.settle(2000)
            fakeBars(a)
            assertFalse("Live TV is a tab: no back", a.topBar.value.back)
            assertTrue("Live TV's actions: the guide", a.topBar.value.actions.any { it.id == R.id.action_guide })
            Screens.captureWindows(a, "shell_live_${size}_dark")

            // The avatar: the IPTV playlist sheet.
            a.openProfiles()
            Screens.settle(2500)
            assertTrue("the playlist sheet", a.supportFragmentManager.findFragmentByTag(ProfileSwitchSheet.TAG) is ProfileSwitchSheet)
            // The sheet's window re-dispatched Robolectric's bare insets to the page: the real bars again.
            fakeBars(a)
            Screens.captureWindows(a, "shell_profile_sheet_${size}_dark")
        }
    }

    // ── The time picker ──

    @Test fun timePickerCover() = timePicker("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun timePickerUnfolded() = timePicker("unfolded")

    private fun timePicker(size: String) {
        Screens.watchdog("shell_time_$size", 300)
        Screens.seedIptvPlaylist()
        withMain { first, fold ->
            Screens.settle(2000)
            TimePickerDialogFragment.show(
                first.supportFragmentManager,
                TimePickerDialogFragment.newInstance("shell_test_time", 22, 30, payload = Bundle().apply { putString("what", "bedtime") }),
            )
            Screens.settle(1500)
            val up = windows(first)
            assertTrue("the picker is up", up.isNotEmpty())
            Screens.captureWindows(first, "shell_time_picker_${size}_dark")
            // Another hour picked on the dial (a tap on 5).
            // The dial's 5: a clickable node holding the text (merged or as a child).
            fun says5(n: SemanticsNode): Boolean =
                n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "5" } ||
                    n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "5" || it.startsWith("5 ") }
            val five = up.flatMap { semantics(it) }.firstOrNull { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null && (says5(n) || n.children.any(::says5))
            }
            five?.config?.get(SemanticsActions.OnClick)?.action?.invoke()
            Screens.settle(800)
            val before = shown(first)
            System.err.println("ShellScreenTest: picker before the fold = $before (tapped 5: ${five != null})")
            Screens.captureWindows(first, "shell_time_picked_${size}_dark")

            val after = fold()
            assertTrue("the picker came back", after.supportFragmentManager.findFragmentByTag(TimePickerDialogFragment.TAG) is TimePickerDialogFragment)
            Screens.settle(1000)
            val again = shown(after)
            assertEquals("the time picked survived the recreate", before, again)
            Screens.captureWindows(after, "shell_time_picker_after_fold_${size}_dark")

            var answer: Bundle? = null
            after.supportFragmentManager.setFragmentResultListener("shell_test_time", after) { _, b -> answer = b }
            (after.supportFragmentManager.findFragmentByTag(TimePickerDialogFragment.TAG) as TimePickerDialogFragment)
                .answer(TimePickerDialogFragment.ACTION_SAVE, 5, 30)
            Screens.settle(500)
            assertNotNull("answered", answer)
            assertEquals("bedtime", answer!!.getString("what"))
            assertEquals(TimePickerDialogFragment.ACTION_SAVE, answer!!.getString(TimePickerDialogFragment.KEY_ACTION))
        }
    }

    // ── A fold keeps the section ──

    @Test fun foldKeepsSectionCover() = foldKeepsSection("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun foldKeepsSectionUnfolded() = foldKeepsSection("unfolded")

    private fun foldKeepsSection(size: String) {
        Screens.watchdog("shell_fold_$size", 300)
        Screens.seedIptvPlaylist()
        withMain { first, fold ->
            Screens.settle(2000)
            first.select(R.id.nav_library)
            Screens.settle(2000)
            val after = fold()
            fakeBars(after)
            assertEquals("the section after a fold", R.id.nav_library, after.section)
            assertEquals("its tab lit", R.id.nav_library, after.navigationBar.selected)
            assertTrue("no SESL header", noSeslHeader(after))
            Screens.captureWindows(after, "shell_fold_library_${size}_dark")
        }
    }

    // ── Helpers ──

    /** The two-digit numbers the picker's windows show (the hour and minute selectors). */
    private fun shown(a: MainActivity): List<String> = windows(a).flatMap { semantics(it) }
        .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
        .filter { it.length == 2 && it.all(Char::isDigit) }

    /** MainActivity built and settled; [block] gets it and a fold (state saved, a new one made from it). */
    private fun withMain(block: (MainActivity, fold: () -> MainActivity) -> Unit) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        var current: ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val all = mutableListOf(current)
        try {
            Screens.settle(1000)
            block(current.get()) {
                val saved = Bundle()
                current.pause().stop().saveInstanceState(saved).destroy()
                drain(300)
                current = Robolectric.buildActivity(MainActivity::class.java, intent).setup(saved)
                all += current
                Screens.settle(2500)
                fakeBars(current.get())
                current.get()
            }
        } finally {
            for (c in all) runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    private fun drain(ms: Long) {
        repeat(5) {
            try {
                Screens.settle(ms)
                return
            } catch (e: IllegalStateException) {
                System.err.println("ShellScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    /** The windows over [a] (dialogs, sheets), not its own. */
    private fun windows(a: MainActivity): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it !== a.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    private fun semantics(root: View): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (v is ViewRootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }
}
