package com.fahadali.lumora.ui.widget

import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.Contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The On now widget is always dark Lumora (docs/M3E_MIGRATION.md), held to its resources in every
 * unit run: one set of colours (no night variant, no Android 12+ variant), all of them Lumora's
 * neutral palette's dark page (the card its deep, the progress its accent), ink text, white 70%
 * secondary, no wallpaper colours (system_accent / system_neutral), no One UI blue, and the app's own
 * live-TV glyph for a channel without a logo. screens/OnNowWidgetThemeScreenTest applies the
 * RemoteViews themselves (Robolectric, with the screen renders) under notnight and night.
 */
class OnNowWidgetThemeTest {

    private val res = File("src/main/res")
    private val neutral = ArtPalette.NEUTRAL_SEED.let { ArtPalette.fromSeed("system:%08x".format(it), it, ArtPalette.Source.SYSTEM) }.page(dark = true)

    private fun xml(f: File): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement

    private fun Element.named(tag: String): Map<String, String> {
        val list = getElementsByTagName(tag)
        return (0 until list.length).map { list.item(it) as Element }.associate { it.getAttribute("name") to it.textContent.trim() }
    }

    private val colors: Map<String, Int> by lazy {
        xml(File(res, "values/widget.xml")).named("color").mapValues { (_, v) -> java.lang.Long.parseLong(v.removePrefix("#"), 16).toInt() }
    }

    private fun hex(c: Int) = "#%08X".format(c)

    /** [actual] is [expected] give or take one step per channel (the palette's float maths rounds either way), opaque. */
    private fun assertNear(what: String, expected: Int, actual: Int) {
        val near = actual ushr 24 == 0xFF && intArrayOf(16, 8, 0).all { kotlin.math.abs((actual shr it and 0xFF) - (expected shr it and 0xFF)) <= 1 }
        assertTrue("$what: ${hex(actual)} is not ${hex(expected)} (retuned ArtPalette? update values/widget.xml)", near)
    }

    @Test fun oneSetOfColoursWhateverTheMode() {
        for (dir in listOf("values-night", "values-night-v31", "values-notnight")) {
            assertFalse("$dir/widget.xml: a night / light variant", File(res, "$dir/widget.xml").exists())
        }
        // Android 12+ keeps only the launcher's corner radius: no wallpaper colours.
        val v31 = xml(File(res, "values-v31/widget.xml"))
        assertTrue("values-v31 sets no colour", v31.named("color").isEmpty())
        assertEquals(setOf("widget_radius"), v31.named("dimen").keys)
        for (f in listOf("values/widget.xml", "values-v31/widget.xml", "drawable/widget_background.xml", "layout/widget_on_now.xml", "layout/widget_on_now_row.xml")) {
            val text = File(res, f).readText()
            assertFalse("$f: wallpaper colour", Regex("system_(accent|neutral)").containsMatchIn(text))
            assertFalse("$f: One UI blue", text.contains("0381FE", ignoreCase = true) || text.contains("3E91FF", ignoreCase = true))
        }
    }

    @Test fun theCardIsTheNeutralPagesDeep() {
        val bg = colors.getValue("widget_bg")
        assertEquals("opaque", 0xFF, bg ushr 24)
        assertNear("the card", neutral.deep, bg)
        assertTrue("dark: luminance ${Contrast.luminance(bg)}", Contrast.luminance(bg) < 0.03)
        assertEquals("@color/widget_bg", xml(File(res, "drawable/widget_background.xml")).getElementsByTagName("solid").let { (it.item(0) as Element).getAttribute("android:color") })
    }

    @Test fun inkTextAndANeutralProgress() {
        val bg = colors.getValue("widget_bg")
        assertEquals("ink", hex(0xFFFFFFFF.toInt()), hex(colors.getValue("widget_text")))
        assertEquals("white 70%", hex(0xB3FFFFFF.toInt()), hex(colors.getValue("widget_secondary")))
        assertTrue("secondary contrast", Contrast.ratio(Contrast.over(colors.getValue("widget_secondary"), bg), bg) >= 4.5)
        val accent = colors.getValue("widget_accent")
        assertNear("the neutral page's accent", neutral.accent, accent)
        assertTrue("progress on the card", Contrast.ratio(accent, bg) >= 3.0)
        assertEquals("white 20% track", hex(0x33FFFFFF), hex(colors.getValue("widget_track")))
    }

    @Test fun theLayoutsUseOnlyTheseColours() {
        val used = Regex("@color/([a-z_]+)").findAll(
            File(res, "layout/widget_on_now.xml").readText() + File(res, "layout/widget_on_now_row.xml").readText(),
        ).map { it.groupValues[1] }.toSet()
        assertTrue("$used", used.isNotEmpty() && used.all { it.startsWith("widget_") && it in colors })
    }

    @Test fun theLogoStandInIsTheAppsOwnGlyph() {
        val service = File("src/main/java/com/fahadali/lumora/ui/widget/OnNowWidgetService.kt").readText()
        assertTrue(service.contains("R.drawable.ic_widget_live"))
        assertFalse(service.contains("ic_oui_"))
        assertTrue(File(res, "drawable/ic_widget_live.xml").isFile)
    }
}
