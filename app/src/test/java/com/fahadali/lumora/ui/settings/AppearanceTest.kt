package com.fahadali.lumora.ui.settings

import android.content.Context
import androidx.compose.ui.text.font.FontFamily
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.m3e.LumoraTypography
import com.fahadali.lumora.ui.m3e.rowHeader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class AppearanceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    @Test fun unknownModeKeepsDarkAndAllModesRoundTrip() {
        SettingsKeys.THEME.set(prefs, "old")
        assertEquals(ThemePrefs.Mode.DARK, ThemePrefs.get(context))
        ThemePrefs.Mode.entries.forEach {
            SettingsKeys.THEME.set(prefs, it.name)
            assertEquals(it, ThemePrefs.get(context))
        }
    }

    @Test fun fontSwitchChangesBodyAndHeadingsTogether() {
        LumoraFonts.select(context, LumoraFonts.DEFAULT)
        val original = LumoraTypography
        assertNotEquals(original.bodyLarge.fontFamily, original.rowHeader.fontFamily)
        try {
            LumoraFonts.select(context, LumoraFonts.SYSTEM)
            assertEquals(FontFamily.Default, LumoraTypography.bodyLarge.fontFamily)
            assertEquals(FontFamily.Default, LumoraTypography.rowHeader.fontFamily)
            LumoraFonts.select(context, LumoraFonts.GOOGLE)
            val google = LumoraTypography
            assertNotEquals(FontFamily.Default, google.bodyLarge.fontFamily)
            assertNotEquals(original.bodyLarge.fontFamily, google.bodyLarge.fontFamily)
            assertEquals(google.bodyLarge.fontFamily, google.rowHeader.fontFamily)
            assertEquals(google.bodyLarge.fontFamily, google.displayLarge.fontFamily)
        } finally {
            LumoraFonts.select(context, LumoraFonts.DEFAULT)
        }
        assertEquals(original, LumoraTypography)
    }
}
