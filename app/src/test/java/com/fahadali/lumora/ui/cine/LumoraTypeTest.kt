package com.fahadali.lumora.ui.cine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lumora's type (docs/M3E_MIGRATION.md "Type"): the View text that is left takes the bundled Roboto
 * Flex, never Samsung's One UI Sans (the family named sec). CineType and its XML twins
 * (cine_styles.xml) are held to that here; the face itself is res/font/roboto_flex.xml.
 */
class LumoraTypeTest {

    private val main = File("src/main")
    private val cineType = File(main, "java/com/fahadali/lumora/ui/cine/CineType.kt").readText()
    private val fonts = File(main, "java/com/fahadali/lumora/ui/cine/LumoraFonts.kt").readText()
    private val samsung = Regex("\"\\s*sec\\s*\"")

    @Test fun cineTypeNeverAsksForSec() {
        assertFalse("CineType asks for the sec family", samsung.containsMatchIn(cineType))
        assertFalse("LumoraFonts asks for the sec family", samsung.containsMatchIn(fonts))
        // Its faces come from the bundled family.
        assertTrue(cineType.contains("LumoraFonts.typeface("))
        assertTrue(fonts.contains("R.font.roboto_flex"))
    }

    @Test fun cineStylesHaveNoSecFamily() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(main, "res/values/cine_styles.xml"))
        val styles = doc.getElementsByTagName("style")
        var appearances = 0
        for (i in 0 until styles.length) {
            val style = styles.item(i) as Element
            val items = style.getElementsByTagName("item")
            val families = (0 until items.length).map { items.item(it) as Element }
                .filter { it.getAttribute("name") == "android:fontFamily" }
                .map { it.textContent.trim() }
            families.forEach { assertTrue("${style.getAttribute("name")}: fontFamily $it", it != "sec" && !it.startsWith("sec-")) }
            if (style.getAttribute("name").startsWith("TextAppearance.Lumora.Cine.")) {
                appearances++
                // Every appearance names the bundled face (none falls back to the theme's).
                assertEquals(style.getAttribute("name"), listOf("@font/roboto_flex"), families)
            }
        }
        assertEquals("the type scale's appearances", CineType.Role.entries.size, appearances)
    }

    @Test fun theFamilyHasTheFourWeights() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(main, "res/font/roboto_flex.xml"))
        val android = "http://schemas.android.com/apk/res/android"
        val fonts = doc.getElementsByTagName("font")
        val weights = (0 until fonts.length).map { (fonts.item(it) as Element).getAttributeNS(android, "fontWeight") }
        assertEquals(listOf("400", "500", "600", "700"), weights)
        for (n in listOf("regular", "medium", "semibold", "bold")) {
            val ttf = File(main, "res/font/roboto_flex_$n.ttf")
            assertTrue("$ttf", ttf.isFile && ttf.length() > 50_000)
        }
    }
}
