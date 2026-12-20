package com.fahadali.lumora.ui.main

import com.fahadali.lumora.ui.lumen.ArtPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The launch splash sits on Lumora's page deep (W1-SHELL-DIALOGS): the neutral palette's dark page
 * deep, the same in light and dark (it was One UI's oui_des_round_and_bgcolor, white when the system
 * was light), and the Settings pages open with the app's own page animation.
 */
class SplashColorTest {

    private fun root(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun style(name: String): Element =
        root(THEMES).children("style").single { it.getAttribute("name") == name }

    private fun Element.item(name: String): String? =
        children("item").firstOrNull { it.getAttribute("name") == name }?.textContent?.trim()

    private fun pageDeep(): Int {
        val text = root(COLORS).children("color").single { it.getAttribute("name") == "lumora_page_deep" }.textContent.trim()
        return java.lang.Long.parseLong(text.removePrefix("#"), 16).toInt()
    }

    @Test fun splashFollowsWindowMode() {
        assertEquals("@color/lumora_window", style("Theme.Lumora.Splash").item("windowSplashScreenBackground"))
    }

    @Test fun pageDeepIsTheNeutralPalettesDarkPageDeep() {
        // ArtPalette.system() is exactly this (its Context is unused).
        val seed = ArtPalette.NEUTRAL_SEED
        val expected = ArtPalette.fromSeed("system:%08x".format(seed), seed, ArtPalette.Source.SYSTEM).page(dark = true).deep
        val actual = pageDeep()
        assertEquals("opaque", 0xFF, actual ushr 24)
        for (shift in intArrayOf(16, 8, 0)) {
            val a = actual shr shift and 0xFF
            val e = expected shr shift and 0xFF
            assertTrue(
                "lumora_page_deep #%08X is the palette's page deep #%08X (retuned ArtPalette? update colors_lumora_shell.xml)".format(actual, expected),
                kotlin.math.abs(a - e) <= 1,
            )
        }
    }

    @Test fun pageDeepIsDarkInEveryMode() {
        val c = pageDeep()
        // Relative luminance well under the dark field's brightest grey: a dark splash whatever the system's mode.
        fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        val y = 0.2126 * lin(c shr 16 and 0xFF) + 0.7152 * lin(c shr 8 and 0xFF) + 0.0722 * lin(c and 0xFF)
        assertTrue("dark: Y $y", y < 0.02)
        // One colour for both modes: nothing overrides it in a night (or any other) values folder.
        val overrides = File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values-") }.orEmpty()
            .flatMap { dir -> dir.listFiles().orEmpty().filter { it.readText().contains("name=\"lumora_page_deep\"") } }
        assertTrue("no override: $overrides", overrides.isEmpty())
        // And the splash no longer takes One UI's page colour.
        assertTrue(style("Theme.Lumora.Splash").item("windowSplashScreenBackground")?.contains("oui_") == false)
    }

    @Test fun appThemeFollowsDayNight() {
        val app = style("Theme.Lumora")
        assertEquals("Theme.AppCompat.DayNight.NoActionBar", app.getAttribute("parent"))
        assertEquals("@color/lumora_window", app.item("android:windowBackground"))
        assertEquals("@android:color/transparent", app.item("android:statusBarColor"))
        assertEquals("@android:color/transparent", app.item("android:navigationBarColor"))
        assertEquals("@bool/lumora_light_bars", app.item("android:windowLightStatusBar"))
        for ((dir, light) in listOf("values" to true, "values-night" to false)) {
            val appearance = root("src/main/res/$dir/appearance.xml")
            assertEquals(light.toString(), appearance.children("bool").single().textContent)
            val color = appearance.children("color").single().textContent.trim()
            assertEquals(light, color.substring(3, 5).toInt(16) > 128)
        }
        assertEquals("false", app.item("android:defaultFocusHighlightEnabled"))
        for (attr in listOf("colorPrimary", "colorAccent", "colorControlActivated")) {
            assertEquals(attr, "@color/lumora_neutral", app.item(attr))
        }
        assertEquals("@style/Lumora.PageAnimations", app.item("android:windowAnimationStyle"))
    }

    @Test fun settingsPagesUseTheAppsPageAnimation() {
        assertEquals("@style/Lumora.PageAnimations", style("Theme.Lumora.Settings").item("android:windowAnimationStyle"))
    }

    private companion object {
        const val THEMES = "src/main/res/values/themes.xml"
        const val COLORS = "src/main/res/values/colors_lumora_shell.xml"
    }
}
