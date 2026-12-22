package com.fahadali.lumora.screens

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * The frosted bottom bar as the graphics thread draws it (the other pictures are drawn in software,
 * where the bar is opaque): posters under it, dark and light, five tabs and six, and both icon sets.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class FrostScreenTest {

    @Test fun dark() = frost("dark", iptv = false, light = false)

    @Test fun darkIptv() = frost("iptv_dark", iptv = true, light = false)

    @Test @Config(qualifiers = "w384dp-h896dp-port-notnight-450dpi")
    fun light() = frost("light", iptv = false, light = true)

    /**
     * Back from another app (the owner, 2026-12-22: "the bar is completely transparent instead of
     * frosted until you swipe"): while the window is hidden Android destroys everything it has drawn,
     * and the frost has to be there again on the first frame.
     */
    @Test fun backFromAnotherApp() {
        Screens.watchdog("frost_back", 300)
        Screens.seedIptvPlaylist()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.9f) }
            Screens.settle(2500)
            scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).show() }
            Screens.settle(900)
            scenario.onActivity { a ->
                fakeBars(a)
                val before = shot(a, "frost_back_before", keep = true)!!
                val root = org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(a.window.decorView, "getViewRootImpl")
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any?>(root, "destroyHardwareResources")
                val after = shot(a, "frost_back_after", keep = true)!!
                // The band between the icons' tops and the bar's, inside the bar: only the frost is there.
                val d = a.resources.displayMetrics.density
                val at = IntArray(2).also { a.floatingBar.getLocationInWindow(it) }
                val y = at[1] + (5 * d).toInt()
                var off = 0
                var n = 0
                for (x in (60 * d).toInt() until before.width - (60 * d).toInt() step 4) {
                    val p = before.getPixel(x, y)
                    val q = after.getPixel(x, y)
                    off += maxOf(
                        kotlin.math.abs((p shr 16 and 0xFF) - (q shr 16 and 0xFF)),
                        kotlin.math.abs((p shr 8 and 0xFF) - (q shr 8 and 0xFF)),
                        kotlin.math.abs((p and 0xFF) - (q and 0xFF)),
                    )
                    n++
                }
                assertTrue("the same frost as before it left: ${off / n} of 255 apart", off / n <= 3)
                before.recycle()
                after.recycle()
            }
        }
    }

    private fun frost(name: String, iptv: Boolean, light: Boolean) {
        Screens.watchdog("frost_$name", 300)
        if (iptv) Screens.seedIptvPlaylist() else Screens.seedStremioProfile()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val before = ThemePrefs.get(context)
        if (light) ThemePrefs.set(context, ThemePrefs.Mode.LIGHT)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Screens.settle(6000)
                scenario.onActivity { a -> fakeBars(a); shot(a, "frost_top_$name") }
                // Down the page: posters run under the bar.
                scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.9f) }
                Screens.settle(2500)
                scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).show() }
                Screens.settle(900)
                scenario.onActivity { a ->
                    fakeBars(a)
                    shot(a, "frost_posters_$name")
                    assertTrue("the bar is see-through", a.navigationBar.isFrosted)
                }
                // The other icon set, at once.
                LumoraPrefs.prefs(context).edit().putString(LumoraPrefs.KEY_TAB_ICONS, LumoraPrefs.TAB_ICONS_MATERIAL).commit()
                Screens.settle(600)
                scenario.onActivity { a -> shot(a, "frost_material_$name") }
                LumoraPrefs.prefs(context).edit().remove(LumoraPrefs.KEY_TAB_ICONS).commit()
                scenario.onActivity { a -> a.select(R.id.nav_library, fromUser = false) }
                Screens.settle(1500)
                scenario.onActivity { a -> shot(a, "frost_library_$name") }
            }
        } finally {
            ThemePrefs.set(context, before)
        }
    }

    /** The window through the hardware pipeline (blur included), twice: the second frame has the page's recording. */
    private fun shot(a: MainActivity, name: String, keep: Boolean = false): Bitmap? {
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        repeat(2) {
            v.viewTreeObserver.dispatchOnPreDraw()
            var result = -1
            PixelCopy.request(a.window, bmp, { result = it }, Handler(Looper.getMainLooper()))
            for (i in 0 until 200) {
                if (result >= 0) break
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                Thread.sleep(5)
            }
            assertEquals("the window was copied", PixelCopy.SUCCESS, result)
        }
        File(Screens.out).mkdirs()
        File(Screens.out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (keep) return bmp
        bmp.recycle()
        return null
    }

    private fun scrollPage(a: MainActivity, dy: Float) {
        views(a.window.decorView).filterIsInstance<ViewRootForTest>().filter { (it as android.view.View).isShown }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
            .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == "home_list" && it.boundsInWindow.width > 0f }
            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, dy)
    }

    private fun views(v: android.view.View): List<android.view.View> =
        listOf(v) + ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())
}
