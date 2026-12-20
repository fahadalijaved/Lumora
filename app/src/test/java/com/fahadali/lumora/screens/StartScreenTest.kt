package com.fahadali.lumora.screens

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first screens of a start: the IPTV / Stremio question, then "Who's watching?". Cover, dark. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class StartScreenTest {
    /**
     * The IPTV / Stremio question on the cover screen. The two badges are dark tonal fills (tone 30)
     * in the scheme's primary and tertiary hues, kept 60 degrees apart, in two M3E shapes with a
     * tone-80 rim, on surfaceContainerHigh cards
     * (SourceBadge, checked in SourceBadgeContrastTest; shell critics round 1: no fixed blue / magenta).
     */
    @Test fun sourceChooser() = chooser("start_chooser_cover_dark")

    /** The same question unfolded (the inner screen, landscape-ish): the column stays at 520dp. */
    @Test @Config(qualifiers = "w802dp-h890dp-land-night-450dpi")
    fun sourceChooserUnfolded() = chooser("start_chooser_unfolded_dark")

    private fun chooser(name: String) {
        Screens.watchdog(name, 200)
        Screens.seedStremioProfile()
        Screens.app().settings.prefs.edit().putBoolean("ask_source_at_start", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            Screens.settle(4000)
            it.onActivity { a -> Screens.capture(a, name) }
        }
    }

    /**
     * The loading curtain (the launch look, reused on a switch), with a message. The launch's own
     * curtain is let down first: its lift landing inside the settle below took the test's curtain
     * with it, and the render showed bare Home under a stray indicator (round 2 critics).
     */
    @Test fun loadingCurtain() {
        Screens.watchdog("start_curtain", 200)
        Screens.seedStremioProfile()
        ActivityScenario.launch(MainActivity::class.java).use {
            Screens.settle(3000)
            var curtain: com.fahadali.lumora.ui.main.LoadingCurtain? = null
            it.onActivity { a -> curtain = curtainOf(a) }
            awaitDown(it, curtain!!)
            it.onActivity { a ->
                curtain!!.show(a.getString(com.fahadali.lumora.R.string.start_profile_loading_title), a.getString(com.fahadali.lumora.R.string.start_profile_loading_hint))
            }
            // The phone's bars (the curtain pads for them), and time for its first composition: a
            // cold JVM's first curtain took longer than 400 ms to compose (round 4: bare Home).
            it.onActivity { a -> fakeBars(a) }
            Screens.settle(600)
            org.junit.Assert.assertTrue("the curtain is up for the capture", curtain!!.isShowing)
            it.onActivity { a -> org.junit.Assert.assertTrue("the curtain shows its words", curtain!!.showsWordsForTest(a.getString(com.fahadali.lumora.R.string.start_profile_loading_title))) }
            it.onActivity { a -> Screens.captureNow(a, "start_curtain_cover_dark") }
        }
    }

    private fun pickerOf(a: MainActivity): com.fahadali.lumora.ui.main.ProfilePicker {
        val f = MainActivity::class.java.getDeclaredField("profilePickerLazy").apply { isAccessible = true }
        return (f.get(a) as Lazy<*>).value as com.fahadali.lumora.ui.main.ProfilePicker
    }

    private fun curtainOf(a: MainActivity): com.fahadali.lumora.ui.main.LoadingCurtain {
        val f = MainActivity::class.java.getDeclaredField("curtainLazy").apply { isAccessible = true }
        return (f.get(a) as Lazy<*>).value as com.fahadali.lumora.ui.main.LoadingCurtain
    }

    /** Waits (up to 6 s) for the launch's own curtain to lift, plus its fade. */
    private fun awaitDown(s: ActivityScenario<MainActivity>, curtain: com.fahadali.lumora.ui.main.LoadingCurtain) {
        var up = true
        var waited = 0
        while (waited < 6000) {
            s.onActivity { up = curtain.isShowing }
            if (!up) break
            Screens.settle(200)
            waited += 200
        }
        Screens.settle(400)
    }

    /**
     * The curtain while a first import waits for a connection: the message, the hint (as wide as the
     * page allows) and the M3E text button "Continue without it", whose tap reaches its action.
     */
    @Test fun loadingCurtainOffline() {
        Screens.watchdog("start_curtain_offline", 200)
        Screens.seedStremioProfile()
        ActivityScenario.launch(MainActivity::class.java).use {
            Screens.settle(3000)
            var continued = false
            var curtain: com.fahadali.lumora.ui.main.LoadingCurtain? = null
            it.onActivity { a -> curtain = curtainOf(a) }
            awaitDown(it, curtain!!)
            it.onActivity { a ->
                curtain!!.show(
                    a.getString(com.fahadali.lumora.R.string.curtain_waiting_network),
                    a.getString(com.fahadali.lumora.R.string.curtain_waiting_hint),
                    a.getString(com.fahadali.lumora.R.string.curtain_continue_offline),
                ) { continued = true }
            }
            Screens.settle(400)
            it.onActivity { a -> Screens.captureNow(a, "start_curtain_offline_cover_dark") }
            org.junit.Assert.assertTrue("the curtain is up", curtain!!.isShowing)
            it.onActivity { curtain!!.performActionForTest() }
            org.junit.Assert.assertTrue("Continue without it reached its action", continued)
            it.onActivity { curtain!!.hide() }
            Screens.settle(600)
            org.junit.Assert.assertFalse("lifted", curtain!!.isShowing)
        }
    }

    /** "Who's watching?" after a tap: the chosen avatar holds while the profile loads. */
    @Test fun profilePickerLoading() {
        Screens.watchdog("start_profiles_loading", 200)
        val pid = Screens.seedStremioProfile()
        // Straight in on the tap: no "Sign in to Stremio?" first.
        Screens.app().settings.prefs.edit().putBoolean(MainActivity.KEY_ASK_PROFILE, true)
            .putBoolean("stremio_without_account_$pid", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            Screens.settle(4000)
            // The tiles first (the tap needs them; the profiles come from the database).
            var waited = 0
            while (waited < 6000) {
                var loaded = false
                it.onActivity { a -> loaded = pickerOf(a).state.loaded }
                if (loaded) break
                Screens.settle(200)
                waited += 200
            }
            it.onActivity { a ->
                // A tap on the "Me" tile (the picker is Compose: its test hook).
                val f = MainActivity::class.java.getDeclaredField("profilePickerLazy").apply { isAccessible = true }
                val picker = (f.get(a) as Lazy<*>).value as com.fahadali.lumora.ui.main.ProfilePicker
                picker.pickForTest("Me")
            }
            Screens.settle(500)
            it.onActivity { a -> Screens.captureNow(a, "start_profiles_loading_cover_dark") }
        }
    }

    @Test fun profilePicker() {
        Screens.watchdog("start_profiles", 200)
        Screens.seedStremioProfile()
        Screens.app().settings.prefs.edit().putBoolean(MainActivity.KEY_ASK_PROFILE, true).commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            Screens.settle(4000)
            it.onActivity { a -> Screens.capture(a, "start_profiles_cover_dark") }
        }
    }
}
