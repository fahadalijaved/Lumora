package com.fahadali.lumora.screens

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.pick.PickSheet
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** For you on Home and "Pick for me", for a profile that has watched a few things (Screens.seedLibrary). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class PickScreenTest {

    @Test fun pickCover() = pick("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun pickUnfolded() = pick("unfolded")

    private fun pick(size: String) {
        Screens.watchdog("pick_$size", 400)
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(9000)
            scenario.onActivity { Screens.captureWindows(it, "foryou_home_${size}_dark") }
            scenario.onActivity { PickSheet.show(it, pid, stremio = true) }
            Screens.settle(6000)
            scenario.onActivity { Screens.captureWindows(it, "pick_${size}_dark") }
        }
    }
}
