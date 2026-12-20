package com.fahadali.lumora.screens

import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.player.controls.PlayerControlsState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The player opens with a plain link without crashing (2026-10-28: "playing anything is crashing"),
 * and the M3E controls overlay never stands between a finger and the picture: a tap on the picture
 * reaches the gesture layer with the controls down (they come up) and with them up (they go).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class PlayerSmokeTest {
    @Test fun opensALink() {
        Screens.watchdog("player", 200)
        Screens.seedStremioProfile()
        val ctx = Screens.app()
        val intent = PlayerActivity.linksIntent(ctx, listOf(M3uEntry("Test", "https://example.com/video.mp4")))
        ActivityScenario.launch<PlayerActivity>(intent).use { s ->
            Screens.settle(3000)
            s.onActivity { Screens.captureNow(it, "player_link_cover_dark") }

            // A tap on the picture (above the centre row, below the top bar): the gesture layer
            // under the overlay gets it, and the controls come up.
            s.onActivity {
                assertFalse("controls down at first", controls(it).shown)
                tap(it, 0.5f, 0.3f)
            }
            var activity: PlayerActivity? = null
            s.onActivity { activity = it }
            pump(activity!!, 900)
            s.onActivity {
                assertTrue("a tap on the picture brought the controls up", controls(it).shown)
                Screens.captureNow(it, "player_link_controls_cover_dark")
                // With them up, a tap where there is no control still reaches the picture.
                tap(it, 0.5f, 0.3f)
            }
            pump(activity!!, 900)
            s.onActivity { assertFalse("a tap on the picture put the controls away", controls(it).shown) }
        }
    }

    /**
     * [ms] of APP time passing (the main looper's clock: the single tap is only confirmed once the
     * double-tap timeout has passed on it), with the window drawn now and then (Compose lays out
     * when it's drawn). `Screens.settle` alone counts real time: on a busy server its 16 ms steps
     * fell behind and the second tap was never confirmed inside 900 ms.
     */
    private fun pump(activity: PlayerActivity, ms: Long) {
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (android.os.SystemClock.uptimeMillis() < end) {
            val b = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            activity.window.decorView.draw(android.graphics.Canvas(b))
            b.recycle()
            Screens.settle(64L)
        }
    }

    private fun controls(activity: PlayerActivity): PlayerControlsState =
        PlayerActivity::class.java.getDeclaredField("controlsUi").apply { isAccessible = true }.get(activity) as PlayerControlsState

    /** A finger down and up at ([fx], [fy]) of the window. */
    private fun tap(activity: PlayerActivity, fx: Float, fy: Float) {
        val decor = activity.window.decorView
        val x = decor.width * fx
        val y = decor.height * fy
        val t = android.os.SystemClock.uptimeMillis()
        MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0).also { decor.dispatchTouchEvent(it) }.recycle()
        MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0).also { decor.dispatchTouchEvent(it) }.recycle()
    }
}
