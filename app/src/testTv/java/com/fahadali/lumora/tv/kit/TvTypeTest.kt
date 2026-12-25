@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.test.core.app.ApplicationProvider
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.HeaderFace
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.LumoraHeaders
import com.fahadali.lumora.ui.m3e.LumoraTypography
import com.fahadali.lumora.ui.m3e.pageTitle
import com.fahadali.lumora.ui.m3e.rowHeader
import com.fahadali.lumora.ui.m3e.wordmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * The TV's 10-foot type (TV wave 1, W1-LOOK, [TvTypography] / [TvType]): body at least 16sp and
 * labels at least 14sp, titles and headlines x1.2 to x1.4 of the phone's, the header roles on
 * [LumoraHeaders.FACE] (Google Sans Rounded) and everything else on Roboto Flex, the phone's
 * [LumoraTypography] untouched. [TvThemeTypographyTest] checks the scale is the one in force inside
 * every TV theme.
 */
class TvTypeTest {

    private val tv = TvTypography
    private val phone = LumoraTypography

    private fun Typography.headers(): List<Pair<String, TextStyle>> = listOf(
        "displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
        "displayLargeEmphasized" to displayLargeEmphasized, "displayMediumEmphasized" to displayMediumEmphasized,
        "displaySmallEmphasized" to displaySmallEmphasized, "headlineLargeEmphasized" to headlineLargeEmphasized,
        "headlineMediumEmphasized" to headlineMediumEmphasized, "headlineSmallEmphasized" to headlineSmallEmphasized,
    )

    private fun Typography.texts(): List<Pair<String, TextStyle>> = listOf(
        "titleLarge" to titleLarge, "titleMedium" to titleMedium, "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
        "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall,
        "titleLargeEmphasized" to titleLargeEmphasized, "titleMediumEmphasized" to titleMediumEmphasized,
        "titleSmallEmphasized" to titleSmallEmphasized, "bodyLargeEmphasized" to bodyLargeEmphasized,
        "bodyMediumEmphasized" to bodyMediumEmphasized, "bodySmallEmphasized" to bodySmallEmphasized,
        "labelLargeEmphasized" to labelLargeEmphasized, "labelMediumEmphasized" to labelMediumEmphasized,
        "labelSmallEmphasized" to labelSmallEmphasized,
    )

    private fun Typography.all() = headers() + texts()

    @Test fun bodyAndLabelsReadFromTheSofa() {
        for ((name, s) in tv.texts()) {
            val min = when {
                name.startsWith("body") -> 16f
                name.startsWith("label") -> 14f
                else -> 18f
            }
            assertTrue("$name is ${s.fontSize}, at least ${min}sp", s.fontSize.value >= min)
            assertTrue("$name line height ${s.lineHeight} fits its size ${s.fontSize}", s.lineHeight.value >= s.fontSize.value)
        }
    }

    @Test fun titlesAndHeadlinesGrowByAFifthToTwoFifths() {
        val grown = listOf(
            tv.titleLarge to phone.titleLarge, tv.titleMedium to phone.titleMedium, tv.titleSmall to phone.titleSmall,
            tv.headlineLarge to phone.headlineLarge, tv.headlineMedium to phone.headlineMedium, tv.headlineSmall to phone.headlineSmall,
        )
        for ((t, p) in grown) {
            val ratio = t.fontSize.value / p.fontSize.value
            assertTrue("x$ratio (${p.fontSize} -> ${t.fontSize}) is within x1.2..x1.4", ratio in 1.2f..1.4f)
        }
        // Everything is at least the phone's size.
        val phoneByName = phone.all().toMap()
        for ((name, s) in tv.all()) assertTrue("$name never shrinks", s.fontSize.value >= phoneByName.getValue(name).fontSize.value)
    }

    @Test fun headersAreOnTheHeaderFaceAndTheRestOnRobotoFlex() {
        assertEquals("the one switch is Google Sans Rounded", HeaderFace.GOOGLE_SANS_ROUNDED, LumoraHeaders.FACE)
        val head = LumoraFonts.headerFamily(LumoraHeaders.FACE)
        for ((name, s) in tv.headers()) assertSame("$name on the header face", head, s.fontFamily)
        for ((name, s) in tv.texts()) assertSame("$name on Roboto Flex", LumoraFonts.family, s.fontFamily)
        for (s in listOf(TvType.pageTitle, TvType.rowHeader, TvType.heroTitle, TvType.sheetTitle, TvType.wordmark, TvType.clockLarge)) {
            assertSame("TV header role on the header face", head, s.fontFamily)
        }
    }

    @Test fun onlySizesChange() {
        // Families, weights and tracking are the phone scale's own, role by role.
        val phoneByName = phone.all().toMap()
        for ((name, s) in tv.all()) {
            val p = phoneByName.getValue(name)
            assertSame("$name family", p.fontFamily, s.fontFamily)
            assertEquals("$name weight", p.fontWeight, s.fontWeight)
            assertEquals("$name tracking", p.letterSpacing, s.letterSpacing)
        }
    }

    @Test fun theNamedRoles() {
        assertEquals(FontWeight.SemiBold, TvType.pageTitle.fontWeight)
        assertEquals(FontWeight.SemiBold, TvType.rowHeader.fontWeight)
        assertEquals(FontWeight.SemiBold, TvType.sheetTitle.fontWeight)
        assertEquals(FontWeight.SemiBold, TvType.wordmark.fontWeight)
        assertEquals(FontWeight.Bold, TvType.heroTitle.fontWeight)
        // Above the phone's (22 / 24 / 18sp), the row header under the page title.
        assertTrue(TvType.rowHeader.fontSize.value >= phone.rowHeader.fontSize.value * 1.15f)
        assertTrue(TvType.rowHeader.fontSize.value < TvType.pageTitle.fontSize.value)
        assertTrue(TvType.pageTitle.fontSize.value >= phone.pageTitle.fontSize.value * 1.2f)
        // The phone's grew to 18sp (2026-12-25); the TV's is never under it.
        assertTrue(TvType.wordmark.fontSize.value >= phone.wordmark.fontSize.value)
        assertTrue("the wordmark stays tracked", TvType.wordmark.letterSpacing.value >= 0.15f)
        // Clocks never jitter.
        assertEquals("tnum", TvType.clock.fontFeatureSettings)
        assertEquals("tnum", TvType.clockLarge.fontFeatureSettings)
    }

    @Test fun thePhoneScaleIsUnchanged() {
        // Building the TV scale (any face) never touches the phone's: role by role, the phone scale
        // is what a fresh build of it gives.
        val before = phone.all().map { it.second }
        HeaderFace.entries.forEach { tvTypography(it) }
        assertEquals(before, phone.all().map { it.second })
        assertEquals(LumoraTypography(LumoraHeaders.FACE).all().map { it.second }, phone.all().map { it.second })
        // And the TV scale is its own object, never the phone's.
        assertTrue(tv !== phone)
        assertEquals(18f, phone.wordmark.fontSize.value, 0.01f)
    }
}

/**
 * Inside every TV theme, `MaterialTheme.typography` is [TvTypography] (the phone themes always
 * install the phone's scale; each TV wrapper re-applies the TV one inside), and there is no
 * overscroll effect. Robolectric: the themes need an activity (the Lumen host) to compose; runs
 * with -Pscreens ([TvKitRobolectric]: skipped without the JVM opens it sets).
 */
@RunWith(TvKitRobolectric::class)
// Native graphics: Compose text reads the fonts, which the legacy graphics mode can't on JDK 25.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvThemeTypographyTest {

    private class Seen(val typography: Typography, val overscroll: OverscrollFactory?)

    private fun inside(wrap: @Composable (@Composable () -> Unit) -> Unit): Seen {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                name = TypeHostActivity::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora_Tv
            },
        )
        var seen: Seen? = null
        ShadowChoreographer.setPaused(false)
        val controller = Robolectric.buildActivity(TypeHostActivity::class.java).setup()
        try {
            val a = controller.get()
            a.setContentView(
                ComposeView(a).apply {
                    setContent {
                        wrap {
                            seen = Seen(MaterialTheme.typography, LocalOverscrollFactory.current)
                        }
                    }
                },
            )
            repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        } finally {
            controller.pause().stop().destroy()
        }
        return seen ?: error("the theme composed nothing")
    }

    private fun assertTv(what: String, s: Seen) {
        assertSame("$what: MaterialTheme.typography is TvTypography", TvTypography, s.typography)
        assertNull("$what: no overscroll effect", s.overscroll)
    }

    @Test fun tvLumoraTheme() {
        assertTv("TvLumoraTheme()", inside { TvLumoraTheme(content = it) })
        assertTv("TvLumoraTheme(seed)", inside { TvLumoraTheme(seed = androidx.compose.ui.graphics.Color(0xFF2E7D8C), content = it) })
    }

    @Test fun tvLumoraTitleTheme() {
        val palette = ArtPalette.fromSeed("t:warm", 0xFFD9822B.toInt(), ArtPalette.Source.BACKDROP)
        assertTv("TvLumoraTitleTheme(palette)", inside { TvLumoraTitleTheme(palette, content = it) })
        assertTv("TvLumoraTitleTheme(null)", inside { TvLumoraTitleTheme(null, content = it) })
    }

    @Test fun tvLumoraLightTheme() {
        assertTv("TvLumoraLightTheme", inside { TvLumoraLightTheme(content = it) })
        // Nested inside another TV theme (a sheet over the title page) it stays TV.
        val palette = ArtPalette.fromSeed("t:cold", 0xFF2E7D8C.toInt(), ArtPalette.Source.BACKDROP)
        assertTv("TvLumoraLightTheme in TvLumoraTitleTheme", inside { c -> TvLumoraTitleTheme(palette) { TvLumoraLightTheme(c) } })
    }
}

/** The theme test's host (a FragmentActivity: the Lumen host needs one). */
class TypeHostActivity : AppCompatActivity()
