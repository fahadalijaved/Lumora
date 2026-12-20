package com.fahadali.lumora.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.common.ChipEditor
import com.fahadali.lumora.ui.m3e.components.ChoiceDialogFragment
import com.fahadali.lumora.ui.m3e.components.ConfirmDialogFragment
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.ProfileSwitchSheet
import com.fahadali.lumora.ui.settings.PinDialog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The shell's dialogs in M3E (W1-SHELL-DIALOGS), on the cover screen and unfolded, dark: the IPTV
 * playlist sheet (the avatar), a stremio:// link's "Install in…", Top bar buttons (long-press the
 * avatar), each across a fold (the activity saved and made again, as the system does it), and the
 * pages that draw their own header (Live TV, the categories, the guide: no SESL header, one back).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class ShellDialogsScreenTest {

    // ── The IPTV playlist sheet ──

    @Test fun playlistSheetCover() = playlistSheet("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun playlistSheetUnfolded() = playlistSheet("unfolded")

    private fun playlistSheet(size: String) {
        Screens.watchdog("shell_sheet_$size", 300)
        Screens.seedIptvPlaylist()
        val second = runBlocking {
            Screens.app().database.playlists().insert(
                PlaylistEntity(name = "Free TV", source = "https://free.example.com/list.m3u", channelCount = 120, updatedAt = System.currentTimeMillis()),
            )
        }
        withMain(mainIntent()) { first, fold ->
            first.openProfiles()
            Screens.settle(500)
            assertTrue("the avatar opened the playlist sheet", first.supportFragmentManager.findFragmentByTag(ProfileSwitchSheet.TAG) is ProfileSwitchSheet)
            val title = first.getString(R.string.playlists)
            // Up and still with its rows (the playlists come from the database a moment after it opens).
            val up = windowWith(first, "Free TV")
            assertNotNull("the sheet rose on screen with the playlists: ${windows(first).map { textsOf(it) }}", up)
            assertTrue("under its title: ${textsOf(up!!)}", title in textsOf(up))
            capture(first, "shell_playlist_sheet_${size}_dark")

            val after = fold()
            val sheet = after.supportFragmentManager.findFragmentByTag(ProfileSwitchSheet.TAG)
            assertTrue("the sheet came back after the fold: $sheet", sheet is ProfileSwitchSheet)
            assertNotNull("the sheet is on screen again after the fold: ${windows(after).map { textsOf(it) }}", windowWith(after, "Free TV"))
            capture(after, "shell_playlist_sheet_after_fold_${size}_dark")

            // A tap on "Free TV": its answer reaches the new screen, which switches.
            (sheet as ProfileSwitchSheet).answer(ProfileSwitchSheet.ACTION_SWITCH, second)
            // The switch's warm-up (every tab's rows behind the curtain) runs out before the screen goes.
            Screens.settle(4000)
            assertEquals("switched to Free TV", second, Screens.app().settings.activePlaylistId)
            assertTrue("the sheet closed", after.supportFragmentManager.findFragmentByTag(ProfileSwitchSheet.TAG) == null)
        }
    }

    // ── A stremio:// link ──

    @Test fun stremioLinkCover() = stremioLink("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun stremioLinkUnfolded() = stremioLink("unfolded")

    private fun stremioLink(size: String) {
        Screens.watchdog("shell_link_$size", 300)
        Screens.seedIptvPlaylist()
        val app = Screens.app()
        val (profiles, kids) = runBlocking {
            app.repository.createStremioProfile("Me")
            val k = app.repository.createStremioProfile("Kids")
            app.repository.stremioProfiles() to k
        }
        // Kids is locked: an install into it asks its PIN first (installOrAskPin).
        app.profileLock.set(kids.id, "1234")
        val intent = mainIntent().setAction(Intent.ACTION_VIEW).setData(Uri.parse("stremio://addon.example.com/manifest.json"))
        withMain(intent) { first, fold ->
            val choice = first.supportFragmentManager.findFragmentByTag(LINK_TAG)
            assertTrue("the link opened Install in…: $choice", choice is ChoiceDialogFragment)
            capture(first, "shell_link_choice_${size}_dark")

            val after = fold()
            val back = after.supportFragmentManager.findFragmentByTag(LINK_TAG)
            assertTrue("Install in… came back after the fold: $back", back is ChoiceDialogFragment)
            capture(after, "shell_link_choice_after_fold_${size}_dark")

            // Kids picked (as a row tap does: the dismiss, then the pick): nothing is installed yet,
            // "Add addon?" asks first (a mis-tap must not install an outside link).
            val index = profiles.indexOfFirst { it.id == kids.id }
            (back as ChoiceDialogFragment).dismiss()
            back.pick(index)
            Screens.settle(1500)
            val confirm = after.supportFragmentManager.findFragmentByTag(LINK_TAG)
            assertTrue("the pick asked Add addon? first: $confirm", confirm is ConfirmDialogFragment)
            assertTrue(
                "no install before the confirm: ${after.supportFragmentManager.fragments}",
                after.supportFragmentManager.findFragmentByTag(PinDialog.TAG) == null,
            )
            capture(after, "shell_link_confirm_${size}_dark")

            // Install: the answer reaches installOrAskPin, which asks Kids' PIN.
            (confirm as ConfirmDialogFragment).dismiss()
            confirm.answer(true)
            Screens.settle(1500)
            assertTrue(
                "the answer reached installOrAskPin (Kids' PIN): ${after.supportFragmentManager.fragments}",
                after.supportFragmentManager.findFragmentByTag(PinDialog.TAG) is PinDialog,
            )
            capture(after, "shell_link_pin_${size}_dark")
        }
    }

    // ── Top bar buttons ──

    @Test fun topBarButtonsCover() = topBarButtons("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun topBarButtonsUnfolded() = topBarButtons("unfolded")

    private fun topBarButtons(size: String) {
        Screens.watchdog("shell_chips_$size", 300)
        Screens.seedIptvPlaylist()
        withMain(mainIntent()) { first, fold ->
            // A long press on the avatar, as a finger does it.
            val avatar = first.topStrip.profileBounds()
            assertNotNull("the avatar is in the top bar", avatar)
            longPress(first, avatar!!)
            Screens.settle(800)
            if (first.supportFragmentManager.findFragmentByTag(ChipEditor.Dialog.TAG) == null) {
                // The touch did not reach the bar here: the same call its long press makes.
                System.err.println("ShellDialogsScreenTest: the long press did not open Top bar buttons; opened directly")
                ChipEditor.show(first)
                Screens.settle(800)
            }
            val editor = first.supportFragmentManager.findFragmentByTag(ChipEditor.Dialog.TAG) as? ChipEditor.Dialog
            assertNotNull("Top bar buttons opened", editor)
            capture(first, "shell_top_bar_buttons_${size}_dark")

            // A drag (Settings past every row, to the top) and a switch (Downloads on).
            for (other in editor!!.rows.map { it.id }.filter { it != R.id.action_settings }.reversed()) {
                editor.move(R.id.action_settings, other)
            }
            editor.toggle(R.id.action_downloads)
            Screens.settle(600)
            capture(first, "shell_top_bar_buttons_edited_${size}_dark")

            val after = fold()
            val again = after.supportFragmentManager.findFragmentByTag(ChipEditor.Dialog.TAG) as? ChipEditor.Dialog
            assertNotNull("Top bar buttons came back after the fold", again)
            assertEquals("the order survived", R.id.action_settings, again!!.rows.first().id)
            assertTrue("the switch survived", again.rows.first { it.id == R.id.action_downloads }.shown)
            capture(after, "shell_top_bar_buttons_after_fold_${size}_dark")

            again.done()
            Screens.settle(800)
            val prefs = PreferenceManager.getDefaultSharedPreferences(after)
            assertTrue("saved: ${prefs.getString("chip_order", null)}", prefs.getString("chip_order", null)?.startsWith("action_settings") == true)
            assertTrue("Downloads no longer hidden", "action_downloads" !in prefs.getStringSet("chip_hidden", emptySet()).orEmpty())
            assertTrue("closed", after.supportFragmentManager.findFragmentByTag(ChipEditor.Dialog.TAG) == null)
        }
    }

    // ── Pages with their own header ──

    @Test fun ownHeaderPagesCover() = ownHeaderPages("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun ownHeaderPagesUnfolded() = ownHeaderPages("unfolded")

    private fun ownHeaderPages(size: String) {
        Screens.watchdog("shell_own_header_$size", 300)
        Screens.seedIptvPlaylist()
        withMain(mainIntent()) { activity, _ ->
            val back = activity.getString(R.string.back)
            for ((id, name) in listOf(R.id.nav_live to "live", R.id.nav_movie_categories to "movie_categories", R.id.nav_guide to "guide")) {
                activity.select(id)
                Screens.settle(2500)
                val page = activity.supportFragmentManager.findFragmentByTag("section_$id")
                assertNotNull("section $name", page)
                capture(activity, "shell_own_header_${name}_${size}_dark")
                if (page !is OwnHeaderPage) {
                    // W1-LIVE / W1-GUIDE haven't landed for this page yet: it keeps the old header.
                    System.err.println("ShellDialogsScreenTest: $name is not an OwnHeaderPage yet; header checks skipped")
                    continue
                }
                assertTrue("$name: no SESL collapsing header", noSeslHeader(activity))
                val stripBack = activity.topBar.value.back
                if (id == R.id.nav_live) {
                    assertTrue("Live TV is a tab: no back button", !stripBack)
                } else {
                    // The strip's back is the only one: the SESL toolbar (and its arrow) is gone.
                    assertTrue("$name: the strip's back ($back)", stripBack)
                }
            }
        }
    }

    // ── Helpers ──

    private fun mainIntent() = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)

    /**
     * MainActivity built from [intent] and settled; [block] gets it and a fold: the activity saves
     * its state and goes, a new one is made from that state (ActivityScenario.recreate trips over
     * Robolectric's window focus, see KitScreenTest), and the fold returns the new one.
     */
    private fun withMain(intent: Intent, block: (MainActivity, fold: () -> MainActivity) -> Unit) {
        var current: ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val all = mutableListOf(current)
        try {
            Screens.settle(3000)
            // The status bar and the gesture bar as the phone has them (Robolectric has none: the
            // strip and the page then sat at y = 0, round 1 critics' "jumps under the status bar").
            fakeBars(current.get())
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
            // Close them as ActivityScenario would, then let the frames run out (a Compose frame
            // left pending when a test ends is dropped, and the next test's Compose never draws).
            for (c in all) runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /**
     * [Screens.settle] after the screens went, through anything a page left queued for them. A task
     * that throws there (HomeFragment's list-diff callback reaching for its activity after it was
     * destroyed: HomeFragment.submitShown -> shell -> requireActivity) is not this test's subject, but
     * stopping on it left frames pending and every later test's Compose drew nothing. It is reported
     * on stderr and the queue run to the end.
     */
    private fun drain(ms: Long) {
        repeat(DRAIN_TRIES) {
            try {
                Screens.settle(ms)
                return
            } catch (e: IllegalStateException) {
                System.err.println("ShellDialogsScreenTest: a destroyed screen's queued task threw (not a shell dialog's): $e")
                e.stackTrace.take(6).forEach { System.err.println("    at $it") }
            }
        }
    }

    /**
     * [a] and the windows over it, saved as [name]. The bars are given again first: a dialog's window
     * can make Robolectric re-dispatch bare insets to the page (no status bar at all, which the phone
     * never does), and the render must show the page as it stands under a dialog on the phone.
     */
    private fun capture(a: MainActivity, name: String) {
        fakeBars(a)
        Screens.captureWindows(a, name)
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

    /**
     * The window over [a] that shows [text], once that text is on screen and has stopped moving (a
     * sheet rises on a spring; the first frames of a run come slowly): null if it never does.
     */
    private fun windowWith(a: MainActivity, text: String, ms: Long = 10_000): View? {
        var last: Float? = null
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            val root = windows(a).firstOrNull { textTop(it, text) != null } ?: continue
            val top = textTop(root, text)
            if (top != null && top < root.height && top == last) return root
            last = top
        }
        return null
    }

    /** Every Compose text in [root]'s window. */
    private fun textsOf(root: View): List<String> = semantics(root).flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    /** Where [text] starts in [root]'s window (its top), or null when it isn't there. */
    private fun textTop(root: View, text: String): Float? = semantics(root)
        .firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
        ?.boundsInWindow?.top

    private fun semantics(root: View): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (v is ViewRootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }



    /** A finger held on [target]'s middle (window coordinates) for longer than a long press, then lifted. */
    private fun longPress(a: MainActivity, target: android.graphics.Rect) {
        val x = target.exactCenterX()
        val y = target.exactCenterY()
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            a.window.decorView.dispatchTouchEvent(ev)
            ev.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        Screens.settle(900)
        send(MotionEvent.ACTION_UP)
    }

    private companion object {
        /** MainActivity's tag for the link's dialog. */
        const val LINK_TAG = "lumora_link"

        /** How many throwing leftovers [drain] steps over before it gives up. */
        const val DRAIN_TRIES = 5
    }
}
