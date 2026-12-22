package com.fahadali.lumora.ui.lumen

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import com.fahadali.lumora.ui.m3e.components.ServiceMarks
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A fixed App colour stays, whatever is on show, and reads on every page it lands on. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class AppColourTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fixed = AppColour.Choice.entries.filter { it != AppColour.Choice.WATCHING }

    @After fun back() = AppColour.set(context, AppColour.Choice.WATCHING)

    private fun living(on: Boolean) = LumoraPrefs.prefs(context).edit().putBoolean(LumoraPrefs.KEY_LIVING_ART, on).commit()

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (x + 0.05f) / (y + 0.05f)
    }

    private fun contrast(a: Int, b: Int) = contrast(Color(a), Color(b))

    @Test fun nothingChangesUntilOneIsPicked() {
        assertEquals(AppColour.Choice.WATCHING, AppColour.of(null))
        assertEquals(AppColour.Choice.WATCHING, AppColour.of("mauve"))
        assertNull(AppColour.palette)
        assertNull("a title nobody looked at has no palette", PaletteStore.cached("tt0000001"))
        assertSame(ArtPalette.neutral(), ArtPalette.system(context))
    }

    @Test fun aFixedColourIsEveryTitles() {
        AppColour.set(context, AppColour.Choice.BLUE)
        val blue = AppColour.palette
        assertNotNull(blue)
        assertSame(blue, PaletteStore.cached("tt0000001"))
        assertSame(blue, PaletteStore.cached("tt0000002"))
        assertSame("asked for by its pictures, too", blue, runBlocking { PaletteStore.of(context, "tt0000003", "https://x/b", "https://x/p") })
        assertSame("and with no title on show", blue, ArtPalette.system(context))
        AppColour.apply(context)
        assertEquals("kept", AppColour.Choice.BLUE, AppColour.choice)
    }

    @Test fun withLivingArtOffThePagesStayNeutral() {
        living(false)
        try {
            val page = LumoraSchemes.scheme(LumoraSchemes.neutralKey())
            for (c in fixed) {
                AppColour.set(context, c)
                val p = ArtPalette.system(context)
                assertEquals("$c: the neutral's page", ArtPalette.neutral().pageDark.deep, p.pageDark.deep)
                assertEquals("$c: its own accent", c.palette!!.pageDark.accent, p.pageDark.accent)
                val s = LumoraSchemes.scheme(LumoraSchemes.keyFor(null, livingArt = false))
                assertEquals("$c: the neutral's surface", page.surface, s.surface)
                assertEquals(page.surfaceContainerHigh, s.surfaceContainerHigh)
                assertTrue("$c: coloured controls", !LumoraSchemes.isNeutralAccent(s.primary))
            }
        } finally {
            living(true)
        }
    }

    @Test fun everyColourReads() {
        for (c in fixed) {
            val own = c.palette!!
            val plain = c.plain!!
            for ((what, p) in listOf("living" to own, "plain" to plain)) for (dark in listOf(true, false)) {
                val r = if (dark) p.pageDark else p.pageLight
                assertTrue("$c $what dark=$dark: accent on the page ${contrast(r.accent, r.deep)}", contrast(r.accent, r.deep) >= 3f)
                assertTrue("$c $what dark=$dark: words on the accent ${contrast(r.onAccent, r.accent)}", contrast(r.onAccent, r.accent) >= 4.5f)
            }
            for (plainPages in listOf(false, true)) for (dark in listOf(true, false)) {
                val s = LumoraSchemes.scheme(LumoraSchemes.fixedKey(c, dark, plainPages))
                assertTrue("$c plain=$plainPages dark=$dark: Play's words ${contrast(s.onPrimary, s.primary)}", contrast(s.onPrimary, s.primary) >= 4.5f)
                assertTrue("$c plain=$plainPages dark=$dark: the button on the page ${contrast(s.primary, s.surface)}", contrast(s.primary, s.surface) >= 3f)
            }
        }
    }

    @Test fun theHeroAndATitlesPageAreTheSameRed() {
        AppColour.set(context, AppColour.Choice.RED)
        val title = PaletteStore.cached("tt0000001")!!
        assertEquals(LumoraSchemes.keyFor(title, livingArt = true), LumoraSchemes.keyFor(Color(title.art.accent), dark = true))
        assertEquals(LumoraSchemes.keyFor(title, livingArt = true, dark = false), LumoraSchemes.keyFor(Color(title.art.accent), dark = false))
    }

    @Test fun aPickedRedIsRed() {
        fun hue(c: AppColour.Choice) = com.materialkolor.hct.Hct.fromInt(
            androidx.core.graphics.ColorUtils.setAlphaComponent(LumoraSchemes.scheme(LumoraSchemes.fixedKey(c, dark = true, plain = false)).primary.let {
                android.graphics.Color.rgb(it.red, it.green, it.blue)
            }, 255),
        ).hue
        assertTrue("red ${hue(AppColour.Choice.RED)}", hue(AppColour.Choice.RED) in 10.0..38.0)
        assertTrue("and apart from amber ${hue(AppColour.Choice.AMBER)}", hue(AppColour.Choice.AMBER) - hue(AppColour.Choice.RED) > 25.0)
    }

    @Test fun everyServiceHasAMarkThatReads() {
        for (s in StreamingServices.ALL) {
            val m = ServiceMarks.ALL[s.code]
            assertNotNull("${s.name} has a mark", m)
            assertTrue("${s.name}: ${contrast(m!!.ink, m.tile)}", contrast(m.ink, m.tile) >= 4.5f)
        }
        assertEquals("nfx", StreamingServices.codeOf("Netflix"))
        assertEquals("a row's title", "amp", StreamingServices.codeOf("Prime  Video · Movies"))
        assertEquals("nfx", StreamingServices.codeOf("Netflix Top 10 Movies (Global)"))
        assertEquals("sha", StreamingServices.codeOf("Shahid VIP"))
        assertNull(StreamingServices.codeOf("Popular · Movies"))
    }
}
