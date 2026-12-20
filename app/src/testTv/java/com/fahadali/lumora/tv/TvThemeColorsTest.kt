package com.fahadali.lumora.tv

import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The TV's View-era accent (TV wave 1, W1-SHARED): until each TV screen moves to Compose, the
 * theme's colorPrimary (accentColor()), colorAccent and colorControlActivated are Lumora's warm
 * light ([LUMORA_LIGHT_SEED]: its HCT hue and chroma) at the HCT tones of the One UI blues they
 * replaced, so every View-era contrast stays where it was and only the hue becomes Lumora's.
 *
 * This re-computes colors_tv_lumora.xml with materialkolor's Hct, checks the contrasts the View
 * screens rely on, and that the theme and the default bar are wired to those colours.
 */
class TvThemeColorsTest {

    private fun root(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun colour(path: String, name: String): Int {
        val text = root(path).children("color").single { it.getAttribute("name") == name }.textContent.trim()
        assertTrue("$name is #AARRGGBB: $text", text.length == 9 && text.startsWith("#"))
        return java.lang.Long.parseLong(text.removePrefix("#"), 16).toInt()
    }

    private fun style(name: String): Map<String, String> =
        root(THEMES).children("style").single { it.getAttribute("name") == name }
            .children("item").associate { it.getAttribute("name") to it.textContent.trim() }

    private fun hex(c: Int) = String.format("#%08X", c)

    private fun lum(argb: Int): Double {
        fun ch(c: Int): Double { val s = c / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(argb shr 16 and 0xFF) + 0.7152 * ch(argb shr 8 and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val x = lum(a); val y = lum(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** The seed's hue and chroma at [tone], as the XML pins it. */
    private fun atTone(tone: Double): Int {
        val seed = Hct.fromInt(LUMORA_LIGHT_SEED)
        return Hct.from(seed.hue, seed.chroma, tone).toInt()
    }

    private val accent get() = colour(COLOURS, "tv_lumora_accent")
    private val control get() = colour(COLOURS, "tv_lumora_control")

    @Test fun accentIsTheLumoraLightAtTheOldAccentsTone() {
        assertEquals("tv_lumora_accent", hex(atTone(ACCENT_TONE)), hex(accent))
    }

    @Test fun controlIsTheLumoraLightAtTheOldControlsTone() {
        assertEquals("tv_lumora_control", hex(atTone(CONTROL_TONE)), hex(control))
    }

    /** Lumora's hue, not a blue (or a graphite that reads as disabled): the seed's hue and chroma. */
    @Test fun bothAreLumorasAmber() {
        val seed = Hct.fromInt(LUMORA_LIGHT_SEED)
        for ((name, c) in listOf("accent" to accent, "control" to control)) {
            val h = Hct.fromInt(c)
            assertTrue("$name hue ${h.hue} vs the seed's ${seed.hue}", abs(h.hue - seed.hue) <= 3.0)
            assertTrue("$name chroma ${h.chroma} vs the seed's ${seed.chroma}", abs(h.chroma - seed.chroma) <= 3.0)
            assertEquals("$name is opaque", 0xFF, c ushr 24)
        }
        assertTrue("the accent at tone 54", abs(Hct.fromInt(accent).tone - ACCENT_TONE) <= 0.5)
        assertTrue("the control at tone 61", abs(Hct.fromInt(control).tone - CONTROL_TONE) <= 0.5)
    }

    /**
     * The View screens' contrasts stay as they were: white labels on the accent pills (Play, sort),
     * accent text on the dark page, the control colour's bars on it.
     */
    @Test fun viewEraContrastsHold() {
        val pageDeep = colour(THEMES, "tv_background")
        val textPrimary = colour(THEMES, "tv_text_primary")
        val white = contrast(textPrimary, accent)
        assertTrue("white label on the accent pill $white:1 (One UI's was 3.80:1)", white >= 3.75)
        val text = contrast(accent, pageDeep)
        assertTrue("accent text on the page $text:1", text >= 4.5)
        val bar = contrast(control, pageDeep)
        assertTrue("control bar on the page $bar:1", bar >= 3.0)
    }

    @Test fun themeUsesTheLumoraColours() {
        val tv = style("Theme.Lumora.Tv")
        assertEquals("@color/tv_lumora_accent", tv["colorPrimary"])
        assertEquals("@color/tv_lumora_accent", tv["android:colorPrimary"])
        assertEquals("@color/tv_lumora_accent", tv["colorAccent"])
        assertEquals("@color/tv_lumora_accent", tv["android:colorAccent"])
        assertEquals("@color/tv_lumora_control", tv["colorControlActivated"])
        assertEquals("@color/tv_lumora_control", tv["android:colorControlActivated"])
        // The starting window is the TV's neutral page (the activities null it themselves).
        assertEquals("@color/tv_background", tv["android:windowBackground"])
        assertEquals("@color/tv_background", tv["android:colorBackground"])
        // An AndroidComposeView holding View focus would get the platform's grey highlight.
        assertEquals("false", tv["android:defaultFocusHighlightEnabled"])
        // The View screens read these two.
        assertEquals("@color/tv_text_primary", tv["android:textColorPrimary"])
        assertEquals("@color/tv_text_secondary", tv["android:textColorSecondary"])
        assertEquals("#FFFCFCFF", hex(colour(THEMES, "tv_text_primary")))
        assertEquals("#FFA3A3A7", hex(colour(THEMES, "tv_text_secondary")))
        // The player keeps its black window.
        assertEquals("@android:color/black", style("Theme.Lumora.Tv.Player")["android:windowBackground"])
    }

    @Test fun defaultBarProgressIsTheControlColour() {
        val solids = root(PROGRESS).getElementsByTagName("solid")
        val colours = (0 until solids.length).map { (solids.item(it) as Element).getAttribute("android:color") }
        assertEquals("track, secondary progress, progress", 3, colours.size)
        assertEquals("@color/tv_progress_track", colours[0])
        assertEquals(listOf("@color/tv_lumora_control", "@color/tv_lumora_control"), colours.drop(1))
    }

    private companion object {
        const val COLOURS = "src/tv/res/values/colors_tv_lumora.xml"
        const val THEMES = "src/tv/res/values/themes_tv.xml"
        const val PROGRESS = "src/tv/res/drawable/tv_progress_horizontal.xml"
        const val MAIN_COLOURS = "src/main/res/values/colors_lumora_shell.xml"

        /** The HCT tone of One UI's accent blue the TV pinned until wave 1 (it measured 54.0). */
        const val ACCENT_TONE = 54.0

        /** The HCT tone of One UI's control blue (colorControlActivated; it measured 60.8). */
        const val CONTROL_TONE = 61.0
    }
}
