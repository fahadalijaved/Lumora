package com.fahadali.lumora.screens

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.main.MainActivity
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The pipeline itself: the real MainActivity at the Fold's cover screen (384 x 896dp, 450dpi),
 * dark mode, rendered with Robolectric's native graphics and saved by Roborazzi.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class SmokeScreenTest {

    @Test fun mainActivityOnTheCoverScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            scenario.onActivity { activity ->
                // The shell under the Fold's status and gesture bars.
                fakeBars(activity)
                activity.window.decorView.captureRoboImage("${System.getProperty("screens.out")}/smoke_main_cover_dark.png")
            }
        }
    }
}
