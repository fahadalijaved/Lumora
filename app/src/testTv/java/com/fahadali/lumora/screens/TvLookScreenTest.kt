package com.fahadali.lumora.screens

import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.tv.TvDetailsActivity
import com.fahadali.lumora.tv.TvMainActivity
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.fahadali.lumora.ui.common.accentColor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.lang.reflect.InvocationTargetException

/**
 * The TV app's theme values and look on a 1080p TV (960 x 540dp, xhdpi, a leanback device driven
 * by a remote): TvMainActivity (Home, a row focused, the rail open and closed), the title page, and
 * the player's controls (seek bar, level pill, buffering) and its TvPlayerSheet.
 *
 * It writes the theme values the TV reads (accentColor(), the text colours, colorAccent /
 * colorControlActivated, a default ProgressBar's tint and height, selectableItemBackground, the
 * window background) for each of the three activities to tv_look_values_<test>.txt, and asserts the
 * theme's colours against [BASELINE]: Lumora since TV wave 1 (W1-SHARED; colors_tv_lumora.xml).
 * The pictures go next to them (build/screens/tv_look_*.png).
 *
 * Robust for the waves that rebuild these screens (W3-W5): it never names a player view at compile
 * time (they are looked up by name and logged "absent" when a wave removed them), the reflection on
 * TvPlayerActivity skips members that are gone, and the ProgressBars' values and the focus walk are
 * RECORDED, not asserted (W4 / W5 replace those widgets). W6-CONTRACT rewrites it for Compose.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = TvLookScreenTest.TV)
class TvLookScreenTest {

    companion object {
        /** A 1080p TV: 1920 x 1080 px at xhdpi. */
        const val TV = "w960dp-h540dp-land-television-night-xhdpi"

        /** accentColor(), colorPrimary / colorAccent: Lumora's amber at tone 54 (tv_lumora_accent). */
        const val ACCENT = "#FFAF752E"

        /** colorControlActivated: the same amber at tone 61 (tv_lumora_control). */
        const val CONTROL = "#FFC3873F"

        /**
         * Re-recorded for Lumora (TV wave 1, W1-SHARED). Every key is "<activity>.<value>"; the value
         * is the colour as #AARRGGBB (a state list: its default colour). Only the theme's colours are
         * asserted: progressBar.*, bar.*, selectableItemBackground, windowBackground and the walk
         * lines are recorded (later waves replace those widgets).
         */
        val BASELINE: Map<String, String> = buildMap {
            for (a in listOf("TvMainActivity", "TvDetailsActivity", "TvPlayerActivity")) {
                put("$a.accentColor", ACCENT)
                put("$a.colorAccent", ACCENT)
                put("$a.android.colorAccent", ACCENT)
                put("$a.colorControlActivated", CONTROL)
                put("$a.android.colorControlActivated", CONTROL)
                put("$a.textColorPrimary", "#FFFCFCFF")
                put("$a.textColorSecondary", "#FFA3A3A7")
            }
        }

        /** The player's views the renders set up, by resource name (never a compile-time id field). */
        private const val ERROR = "error"
        private const val LOADING_COVER = "loading_cover"
        private const val BUFFERING = "buffering"
        private const val SEEK_BAR = "seek_bar"
        private const val LEVEL_PILL = "level_pill"
        private const val LEVEL_BAR = "level_bar"
    }

    private val lines = ArrayList<String>()

    @Before fun remote() {
        // The three tests share a JVM (forkEvery is per class): a Compose frame asked for when the
        // previous one ended was dropped with the looper, so un-stick Compose's dispatcher first.
        Screens.unstickCompose()
        // A TV: leanback and television on (as the TCL and the Mi TV report them; Compose picks a
        // list's default BringIntoViewSpec from leanback) and out of touch mode (a remote, not a
        // finger), so the rail, the cards and the controls take focus and draw it.
        val pm = shadowOf(Screens.app().packageManager)
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        @Suppress("DEPRECATION")
        pm.setSystemFeature(PackageManager.FEATURE_TELEVISION, true)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        // A launch needs free-running frames: Screens.settle (inside unstickCompose) pauses them.
        ShadowChoreographer.setPaused(false)
    }

    private fun hex(c: Int) = String.format("#%08X", c)
    private fun hex(c: ColorStateList?) = c?.let { hex(it.defaultColor) } ?: "null"

    private fun attr(a: Activity, attr: Int): String {
        val tv = TypedValue()
        if (!a.theme.resolveAttribute(attr, tv, true)) return "unset"
        return if (tv.resourceId != 0 && tv.type !in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
            runCatching { hex(a.getColorStateList(tv.resourceId)) }.getOrElse { "res:" + a.resources.getResourceEntryName(tv.resourceId) }
        } else hex(tv.data)
    }

    /** What the TV reads from its activity's theme. */
    private fun values(name: String, a: Activity): Map<String, String> {
        val v = LinkedHashMap<String, String>()
        v["accentColor"] = hex(a.accentColor())
        v["textColorPrimary"] = attr(a, android.R.attr.textColorPrimary)
        v["textColorSecondary"] = attr(a, android.R.attr.textColorSecondary)
        v["colorControlActivated"] = attr(a, androidx.appcompat.R.attr.colorControlActivated)
        v["android.colorControlActivated"] = attr(a, android.R.attr.colorControlActivated)
        v["colorAccent"] = attr(a, androidx.appcompat.R.attr.colorAccent)
        v["android.colorAccent"] = attr(a, android.R.attr.colorAccent)
        v["windowBackground"] = attr(a, android.R.attr.windowBackground)
        v["colorBackground"] = attr(a, android.R.attr.colorBackground)
        val spinner = ProgressBar(a)
        v["progressBar.indeterminateTint"] = hex(spinner.indeterminateTintList)
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
        v["progressBarHorizontal.progressTint"] = hex(bar.progressTintList)
        v["progressBarHorizontal.minHeight"] = bar.minimumHeight.toString()
        val tv = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        val ripple = runCatching { a.getDrawable(tv.resourceId) }.getOrNull()
        v["selectableItemBackground"] = ripple?.javaClass?.simpleName ?: "null"
        lines += "== $name"
        v.forEach { (k, value) -> lines += "$name.$k = $value" }
        return v.mapKeys { "$name.${it.key}" }
    }

    private fun write(name: String) {
        File(Screens.out).mkdirs()
        File(Screens.out, "tv_look_values_$name.txt").writeText(lines.joinToString("\n") + "\n")
        println(lines.joinToString("\n"))
    }

    /** Every [BASELINE] key of [activity] is asserted; everything else in [found] is a record. */
    private fun check(activity: String, found: Map<String, String>) {
        for ((k, expected) in BASELINE) if (k.startsWith("$activity.")) assertEquals(k, expected, found[k])
    }

    /** The colours of the ProgressBars actually on screen (the player's bars), recorded only. */
    private fun bars(root: View, prefix: String) {
        val v = LinkedHashMap<String, String>()
        fun walk(x: View) {
            if (x is ProgressBar && x.id != View.NO_ID) {
                val id = runCatching { x.resources.getResourceEntryName(x.id) }.getOrDefault("?")
                v["$prefix.$id.indeterminateTint"] = hex(x.indeterminateTintList)
                v["$prefix.$id.progressTint"] = hex(x.progressTintList)
            }
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(root)
        v.forEach { (k, value) -> lines += "$k = $value" }
    }

    /**
     * A view by its resource name (a later wave may have removed it: then logged "absent", null).
     * The app's id, then the R namespace's (the TV's applicationId has a suffix).
     */
    private fun Activity.byName(name: String): View? {
        val id = listOf(packageName, R::class.java.`package`?.name ?: "com.fahadali.lumora")
            .distinct()
            .map { resources.getIdentifier(name, "id", it) }
            .firstOrNull { it != 0 } ?: 0
        val v = if (id != 0) findViewById<View>(id) else null
        if (v == null) lines += "player.$name = absent"
        return v
    }

    /**
     * Reflection on TvPlayerActivity's private members: a member a later wave renamed or removed is
     * logged and skipped, never a failure. A crash inside a member that is there still fails.
     */
    private fun reflect(label: String, block: () -> Unit) {
        try {
            block()
        } catch (e: NoSuchMethodException) {
            lines += "player.$label = absent"
        } catch (e: NoSuchFieldException) {
            lines += "player.$label = absent"
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    private fun key(a: Activity, code: Int) {
        a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    private fun focusName(a: Activity) = a.currentFocus?.javaClass?.simpleName

    @Test fun home() {
        Screens.watchdog("tv_look_home", 240)
        Screens.seedIptvPlaylist()
        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            Screens.settle(4000)
            scenario.onActivity { a ->
                val found = values("TvMainActivity", a)
                // A row focused: Down from the hero onto the first row's first card.
                if (a.currentFocus == null) a.window.decorView.requestFocus(View.FOCUS_DOWN)
                key(a, android.view.KeyEvent.KEYCODE_DPAD_DOWN)
                Screens.settle(800)
                lines += "TvMainActivity.focusRow = ${focusName(a)}"
                Screens.captureNow(a, "tv_look_home_row_focused")
                a.openRail()
                Screens.settle(800)
                Screens.captureNow(a, "tv_look_home_rail_open")
                lines += "TvMainActivity.focusRail = ${focusName(a)}"
                key(a, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
                Screens.settle(800)
                Screens.captureNow(a, "tv_look_home_rail_closed")
                lines += "TvMainActivity.focus = ${focusName(a)}"
                write("home")
                check("TvMainActivity", found)
            }
        }
    }

    @Test fun details() {
        Screens.watchdog("tv_look_details", 240)
        val pid = Screens.seedIptvPlaylist()
        val film = runBlocking { Screens.app().database.channels().byName(pid, Kind.MOVIE, "The Matrix") }!!
        val intent = TvDetailsActivity.intent(Screens.app(), film)
        ActivityScenario.launch<TvDetailsActivity>(intent).use { scenario ->
            Screens.settle(4000)
            scenario.onActivity { a ->
                val found = values("TvDetailsActivity", a)
                lines += "TvDetailsActivity.focus = ${focusName(a)}"
                Screens.captureNow(a, "tv_look_details")
                // Focus off Play (Right, onto the next action): Play at rest shows the accent pill.
                // A plain dispatch never reaches ViewRootImpl's focus search here, so the step
                // is taken as the framework would: a focus search from the focused view.
                val from = a.window.decorView.findFocus()
                lines += "TvDetailsActivity.focused = ${from?.javaClass?.simpleName}"
                from?.focusSearch(View.FOCUS_RIGHT)?.requestFocus(View.FOCUS_RIGHT)
                Screens.settle(800)
                lines += "TvDetailsActivity.focusRight = ${a.window.decorView.findFocus()?.javaClass?.simpleName}"
                Screens.captureNow(a, "tv_look_details_play_rest")
                write("details")
                check("TvDetailsActivity", found)
            }
        }
    }

    @Test fun player() {
        Screens.watchdog("tv_look_player", 240)
        val pid = Screens.seedIptvPlaylist()
        val ch = runBlocking { Screens.app().database.channels().byName(pid, Kind.LIVE, "BBC One HD") }!!
        val intent = TvPlayerActivity.intent(Screens.app(), pid, ch.id, Kind.LIVE, null, false)
        ActivityScenario.launch<TvPlayerActivity>(intent).use { scenario ->
            Screens.settle(2500)
            scenario.onActivity { a ->
                val found = values("TvPlayerActivity", a)
                // Whatever the (offline) stream did: no error card or cover over the controls.
                a.byName(ERROR)?.visibility = View.GONE
                a.byName(LOADING_COVER)?.visibility = View.GONE
                reflect("coverFor") {
                    TvPlayerActivity::class.java.getDeclaredField("coverFor").apply { isAccessible = true }.set(a, null)
                }
                a.byName(BUFFERING)?.visibility = View.VISIBLE
                (a.byName(SEEK_BAR) as? android.widget.SeekBar)?.apply { max = 1000; progress = 420; secondaryProgress = 600 }
                a.byName(LEVEL_PILL)?.visibility = View.VISIBLE
                (a.byName(LEVEL_BAR) as? ProgressBar)?.progress = 60
                reflect("setControlsVisible") {
                    TvPlayerActivity::class.java.getDeclaredMethod("setControlsVisible", Boolean::class.javaPrimitiveType)
                        .apply { isAccessible = true }.invoke(a, true)
                }
                Screens.settle(800)
                bars(a.window.decorView, "TvPlayerActivity.bar")
                lines += "TvPlayerActivity.focusControls = ${focusName(a)}"
                Screens.captureNow(a, "tv_look_player_controls")
                reflect("showBoost") {
                    TvPlayerActivity::class.java.getDeclaredMethod("showBoost").apply { isAccessible = true }.invoke(a)
                }
                Screens.settle(800)
                lines += "TvPlayerActivity.focusSheet = ${focusName(a)}"
                Screens.captureNow(a, "tv_look_player_sheet")
                write("player")
                check("TvPlayerActivity", found)
            }
        }
    }
}
