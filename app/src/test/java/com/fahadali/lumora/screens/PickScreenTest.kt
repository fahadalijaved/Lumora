package com.fahadali.lumora.screens

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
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

    /** Home's own list (hidden sections keep their composition: only views on show are asked). */
    private fun scroll(a: MainActivity, share: Float) {
        val nodes = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                nodes += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == com.fahadali.lumora.ui.home.LIST_TAG && it.boundsInWindow.width > 0f }
            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, a.resources.displayMetrics.heightPixels * share)
    }

    private fun pick(size: String) {
        Screens.watchdog("pick_$size", 400)
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(9000)
            // Down to For you, under Continue watching (its cards load once it is near).
            scenario.onActivity { scroll(it, 0.75f) }
            Screens.settle(6000)
            scenario.onActivity { Screens.captureWindows(it, "foryou_home_${size}_dark") }
            scenario.onActivity { PickSheet.show(it, pid, stremio = true) }
            Screens.settle(6000)
            scenario.onActivity { Screens.captureWindows(it, "pick_${size}_dark") }
        }
    }
}
