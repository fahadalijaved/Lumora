package com.fahadali.lumora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * SESL / oneui-design / One UI icons left the build in W3 (docs/M3E_MIGRATION.md, order step 7).
 * Nothing in the app's sources, layouts, values or manifests may name them again, and the build
 * files may not bring them (or their GitHub Packages repositories) back. The TV app is Lumora too
 * since TV wave 1: no One UI blue left in its theme ([tvThemeIsLumora]).
 */
class NoSeslLeftTest {

    private val roots = listOf(File("src/main"), File("src/tv"))

    private fun texts(): Sequence<File> = roots.asSequence()
        .flatMap { it.walkTopDown() }
        .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "txt", "json", "pro") }
        // A translation is words, not code: Turkish for "by voice" is "sesle".
        .filterNot { it.name == "strings.xml" && it.parentFile.name.startsWith("values-") }

    @Test fun noGateTokenInTheApp() {
        val hits = texts().flatMap { f ->
            f.readLines().withIndex().flatMap { (i, line) ->
                TOKENS.filter { line.contains(it) }.map { "${f.path}:${i + 1}: $it" }
            }
        }.toList()
        assertTrue("SESL / One UI left in the app:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test fun noSeslInTheBuild() {
        val build = listOf(File("build.gradle.kts"), File("../settings.gradle.kts"), File("../gradle/libs.versions.toml"), File("../build.gradle.kts"))
        for (f in build) {
            val text = f.readText()
            for (bad in listOf("sesl", "oneui", "tribalfs", "maven.pkg.github.com", "gpr.user", "gpr.token")) {
                assertTrue("${f.path} names $bad", !text.contains(bad, ignoreCase = true))
            }
        }
    }

    /**
     * The TV app is Lumora (TV wave 1, W1-SHARED): its own stock parent, Lumora's amber where One UI's
     * blue was (colors_tv_lumora.xml; TvThemeColorsTest checks the values), and no One UI blue left
     * anywhere in the TV's sources, resources or tests.
     */
    @Test fun tvThemeIsLumora() {
        val values = File("src/tv/res/values").listFiles { f -> f.extension == "xml" }.orEmpty().sortedBy { it.name }
        val docs = values.map { it to DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) }
        val colours = docs.flatMap { (_, doc) ->
            val nodes = doc.getElementsByTagName("color")
            (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
        }.associate { it.getAttribute("name") to it.textContent.trim().uppercase() }
        assertTrue("tv_lumora_accent is defined", colours["tv_lumora_accent"]?.startsWith("#FF") == true)
        assertTrue("tv_lumora_control is defined", colours["tv_lumora_control"]?.startsWith("#FF") == true)
        for (gone in RETIRED) assertTrue("$gone is retired", gone !in colours)

        val tv = docs.flatMap { (_, doc) ->
            val nodes = doc.getElementsByTagName("style")
            (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
        }.single { it.getAttribute("name") == "Theme.Lumora.Tv" }
        assertEquals("its own stock parent, not the phone's theme", "Theme.AppCompat.NoActionBar", tv.getAttribute("parent"))
        val items = tv.getElementsByTagName("item")
        val byName = (0 until items.length).map { items.item(it) as org.w3c.dom.Element }
            .associate { it.getAttribute("name") to it.textContent.trim() }
        assertEquals("@color/tv_lumora_accent", byName["colorPrimary"])
        assertEquals("@color/tv_lumora_control", byName["colorControlActivated"])

        val hits = listOf(File("src/tv"), File("src/testTv")).asSequence()
            .flatMap { it.walkTopDown() }
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "txt", "json") }
            .flatMap { f ->
                f.readLines().withIndex().flatMap { (i, line) ->
                    val blue = ONE_UI_BLUES.filter { blue -> Regex("(#|0x)(FF)?$blue\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) }
                    val retired = RETIRED.filter { Regex("\\b$it\\b").containsMatchIn(line) }
                    (blue + retired).map { "${f.path}:${i + 1}: $it" }
                }
            }.toList()
        assertTrue("One UI blue left in the TV app:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    private companion object {
        /**
         * The One UI blues the TV pinned until TV wave 1 (accentColor() and the control colour), as
         * RGB: found as #RRGGBB, #AARRGGBB (opaque) or a 0x literal, in any case.
         */
        val ONE_UI_BLUES = listOf("387AFF", "598FFF")

        /** The colour names that held them (and colorAccent's teal), retired with them. */
        val RETIRED = listOf("tv_accent", "tv_control_activated", "tv_color_accent")

        val TOKENS = listOf(
            "dev.oneuiproject", "ToolbarLayout", "RoundedRecyclerView", "MarginsTabLayout",
            "sesl", "Sesl", "OneUI", "oui_", "SemBlur", "androidx.picker", "indexscroll",
            "Typeface.create(\"sec\"",
        )
    }
}
