package com.fahadali.lumora.screens

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Movies in a fixed App colour, with Living art and without, dark and light: one colour whatever is on show. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class AppColourScreenTest {
    @Test fun blueLivingDark() = movies(AppColour.Choice.BLUE, living = true)
    @Test fun bluePlainDark() = movies(AppColour.Choice.BLUE, living = false)
    @Test fun redLivingDark() = movies(AppColour.Choice.RED, living = true)
    @Test fun greenPlainDark() = movies(AppColour.Choice.GREEN, living = false)
    @Test fun redPlainDark() = movies(AppColour.Choice.RED, living = false)
    @Test fun purpleLivingDark() = movies(AppColour.Choice.PURPLE, living = true)
    @Test fun amberLivingDark() = movies(AppColour.Choice.AMBER, living = true)

    @Test @Config(qualifiers = "w384dp-h896dp-port-notnight-450dpi")
    fun pinkLivingLight() = movies(AppColour.Choice.PINK, living = true, light = true)

    @Test @Config(qualifiers = "w384dp-h896dp-port-notnight-450dpi")
    fun tealPlainLight() = movies(AppColour.Choice.TEAL, living = false, light = true)

    private fun movies(c: AppColour.Choice, living: Boolean, light: Boolean = false) {
        val name = "app_colour_${c.key}_${if (living) "living" else "plain"}_${if (light) "light" else "dark"}"
        Screens.watchdog(name, 300)
        Screens.seedStremioProfile()
        val app = Screens.app()
        app.settings.prefs.edit().putBoolean(LumoraPrefs.KEY_LIVING_ART, living).commit()
        if (light) ThemePrefs.set(app, ThemePrefs.Mode.LIGHT)
        AppColour.set(app, c)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Screens.settle(5000)
                scenario.onActivity { it.select(R.id.nav_movies, fromUser = false) }
                Screens.settle(8000)
                scenario.onActivity { Screens.capture(it, name) }
            }
        } finally {
            AppColour.set(app, AppColour.Choice.WATCHING)
        }
    }
}
