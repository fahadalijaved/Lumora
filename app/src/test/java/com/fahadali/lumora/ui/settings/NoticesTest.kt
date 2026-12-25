package com.fahadali.lumora.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * res/raw/third_party_notices.txt (Settings › About › Open-source licences, and the TV app's About)
 * credits everything the app ships: every bundled font face and every library app/build.gradle.kts
 * puts in the APK. A new font or dependency fails here until it has a notice.
 */
class NoticesTest {

    private val raw = File("src/main/res/raw/third_party_notices.txt").readText()
    private val sections = Notices.parse(raw)

    /** id → [id, name, version, licence] of every library entry (not the licence texts). */
    private val libraries: Map<String, List<String>> = sections
        .filter { !it.key.startsWith("=") }
        .mapValues { (_, v) -> v.first.split(" | ").map { it.trim() } }

    @Test
    fun everyLibraryHasNameVersionAndLicence() {
        val libraries = sections.values.map { it.first }.filter { !it.startsWith("=") }
        assertTrue(libraries.size >= 10)
        libraries.forEach { assertEquals(it, 4, it.split(" | ").size) }
    }

    @Test
    fun everyIncludedLicenceTextExists() {
        val includes = sections.values.flatMap { (_, text) -> text.lines().filter { it.startsWith("@=") } }
        assertTrue(includes.isNotEmpty())
        includes.forEach { assertTrue(it, sections[it.removePrefix("@")]?.second.orEmpty().length > 500) }
        // The app's own licence (About › Open source licence) is there too.
        assertTrue(sections.getValue(Notices.APP_LICENCE).second.contains("GNU GENERAL PUBLIC LICENSE"))
    }

    @Test
    fun everyLicenceTextIsUsed() {
        val included = sections.values.flatMap { (_, text) -> text.lines().filter { it.startsWith("@=") }.map { it.removePrefix("@") } }.toSet()
        sections.keys.filter { it.startsWith("=") && it != Notices.APP_LICENCE }.forEach {
            assertTrue("licence text ### $it is never included (@$it)", it in included)
        }
    }

    @Test
    fun noticesReflowForAPhoneScreen() {
        // Wrapped prose joins up; a whole copyright line, a line ending in an address and list items keep their lines.
        assertEquals(
            "This is a long line of a licence file, wrapped at about seventy-five chars, and it runs on here.\n\n" +
                "Copyright 2022 The Unbounded Project Authors (https://github.com/googlefonts/unbounded)\n" +
                "The font files: Copyright 2015 Google LLC.\n" +
                "Licensed under the SIL Open Font License, Version 1.1 (below).\n\n" +
                "Published by the Jellyfin project: https://github.com/jellyfin/jellyfin-androidx-media\n" +
                "It includes FFmpeg.\n" +
                "- Core 1.19.1 and Core SplashScreen 1.0.1, a list item long enough to be wrapped text\n" +
                "- Room 2.8.4",
            Notices.reflow(
                "This is a long line of a licence file, wrapped at about seventy-five chars,\n" +
                    "and it runs on here.\n\n" +
                    "Copyright 2022 The Unbounded Project Authors (https://github.com/googlefonts/unbounded)\n" +
                    "The font files: Copyright 2015 Google LLC.\n" +
                    "Licensed under the SIL Open Font License, Version 1.1 (below).\n\n" +
                    "Published by the Jellyfin project: https://github.com/jellyfin/jellyfin-androidx-media\n" +
                    "It includes FFmpeg.\n" +
                    "- Core 1.19.1 and Core SplashScreen 1.0.1, a list item long enough to be wrapped text\n" +
                    "- Room 2.8.4",
            ),
        )
        // A copyright that runs on into the sentence still joins.
        assertEquals(
            "Media3 brings Guava 33.3.1 with failureaccess 1.0.2 (https://github.com/google/guava), " +
                "Copyright The Guava Authors, and its video effects bring Lottie 6.6.0 " +
                "(https://github.com/airbnb/lottie-android), Copyright 2018 Airbnb, Inc.",
            Notices.reflow(
                "Media3 brings Guava 33.3.1 with failureaccess 1.0.2 (https://github.com/google/guava),\n" +
                    "Copyright The Guava Authors, and its video effects bring Lottie 6.6.0\n" +
                    "(https://github.com/airbnb/lottie-android), Copyright 2018 Airbnb, Inc.",
            ),
        )
    }

    // ── Fonts ──

    @Test
    fun everyBundledFontFaceHasANotice() {
        val faces = File("src/main/res/font").listFiles()!!.map { it.name }.sorted()
        assertTrue(faces.isNotEmpty())
        for (file in faces) {
            val id = FONT_NOTICES.entries.firstOrNull { file.startsWith(it.key) }?.value
            assertNotNull(
                "res/font/$file has no notice: add a \"### id | Name | version | OFL-1.1\" entry with its copyright " +
                    "line and @=ofl-1.1 to res/raw/third_party_notices.txt, and its file-name prefix to FONT_NOTICES",
                id,
            )
            val header = libraries[id]
            assertNotNull("FONT_NOTICES names \"$id\", which third_party_notices.txt doesn't have", header)
            val (_, name, version, licence) = header!!
            assertEquals("$id: licence", "OFL-1.1", licence)
            assertTrue("$id: version", version.isNotEmpty())
            assertTrue("$id must be listed under Fonts", Notices.Library(id!!, name, version, licence).isFont)
            val body = sections.getValue(id).second
            assertTrue("$id: copyright line", body.lines().any { it.startsWith("Copyright ") })
            assertTrue("$id: the OFL text (@=ofl-1.1)", "@=ofl-1.1" in body.lines())
        }
        // Every font licence kept in assets/licenses: its copyright line is in that font's notice.
        val licences = File("src/main/assets/licenses").listFiles()!!.filter { it.name.startsWith("OFL-") }
        assertTrue(licences.isNotEmpty())
        val fontBodies = FONT_NOTICES.values.toSet().map { sections[it]?.second.orEmpty() }
        for (f in licences) {
            val copyright = f.readLines().first { it.startsWith("Copyright") }.trim()
            assertTrue("${f.name}: \"$copyright\" is in no font's notice", fontBodies.any { copyright in it })
        }
        // The OFL text itself is the licence only: each font's own copyright is in its own entry.
        assertTrue(sections.getValue("=ofl-1.1").second.contains("SIL OPEN FONT LICENSE Version 1.1"))
        assertFalse(sections.getValue("=ofl-1.1").second.lines().first().startsWith("Copyright"))
    }

    @Test
    fun onlyFontsAreListedUnderFonts() {
        libraries.forEach { (id, h) ->
            val font = Notices.Library(h[0], h[1], h[2], h[3]).isFont
            assertEquals("$id: under Fonts only if it is a bundled face", id in FONT_NOTICES.values, font)
        }
    }

    // ── Libraries ──

    @Test
    fun everyShippedDependencyHasANotice() {
        val deps = shippedDependencies()
        assertTrue(deps.size >= 20)
        for (dep in deps) {
            val id = NOTICE_FOR[dep.group]
            assertNotNull(
                "${dep.config}(${dep.coordinate}) has no notice: credit it in res/raw/third_party_notices.txt " +
                    "and map \"${dep.group}\" in NoticesTest.NOTICE_FOR",
                id,
            )
            val header = libraries[id]
            assertNotNull("NOTICE_FOR names \"$id\", which third_party_notices.txt doesn't have", header)
            val (_, name, version, _) = header!!
            val body = sections.getValue(id!!).second
            val text = "$name\n$body"
            // The notice names it (its group's last part or its artifact)...
            val named = norm(text).let { t -> norm(dep.group.substringAfterLast('.')) in t || norm(dep.artifact) in t }
            assertTrue("notice \"$id\" doesn't name ${dep.coordinate}", named)
            // ...at the version that ships.
            dep.version?.let { v ->
                assertTrue("notice \"$id\" doesn't give ${dep.coordinate}'s version $v", version == v || mentions(body, v))
            }
            // The TV app's own libraries say so.
            if (dep.config.startsWith("tv")) assertTrue("notice \"$id\": ${dep.coordinate} is the TV app's: say \"(TV app)\"", "(TV app)" in text)
        }
    }

    @Test
    fun kotlinIsAtTheBuildsVersion() {
        val kotlin = catalogVersions().getValue("kotlin")
        assertEquals(kotlin, libraries.getValue("kotlin")[2])
    }

    // ── Reading the build ──

    private data class Dep(val config: String, val group: String, val artifact: String, val version: String?) {
        val coordinate get() = "$group:$artifact" + (version?.let { ":$it" } ?: "")
    }

    /** Every dependency app/build.gradle.kts puts in an app (not tests, not annotation processors). */
    private fun shippedDependencies(): List<Dep> {
        val catalog = catalogLibraries()
        val gradle = File("build.gradle.kts").readText()
        val block = gradle.substring(gradle.indexOf("\ndependencies {"))
        val line = Regex("""^\s*"?([A-Za-z]+)"?\((.*)\)\s*$""")
        return block.lines().mapNotNull { raw ->
            val m = line.find(raw.replace(Regex("""\s*//[^"]*$"""), "")) ?: return@mapNotNull null
            val (config, argument) = m.destructured
            if (!ships(config)) return@mapNotNull null
            var arg = argument.trim()
            for (wrap in listOf("platform(", "enforcedPlatform(")) if (arg.startsWith(wrap)) arg = arg.removePrefix(wrap).removeSuffix(")")
            when {
                arg.startsWith("libs.") -> {
                    val alias = arg.removePrefix("libs.")
                    val lib = catalog[alias]
                    assertNotNull("$config($arg): no such library in gradle/libs.versions.toml", lib)
                    lib!!.copy(config = config)
                }
                arg.startsWith("\"") -> {
                    val parts = arg.trim('"').split(':')
                    Dep(config, parts[0], parts[1], parts.getOrNull(2))
                }
                else -> error("NoticesTest can't read \"$raw\" in app/build.gradle.kts: teach shippedDependencies()")
            }
        }
    }

    private fun ships(config: String): Boolean {
        val c = config.lowercase()
        if (c.startsWith("test") || c.startsWith("androidtest") || c.startsWith("ksp") || c.startsWith("kapt")) return false
        return c == "implementation" || c == "api" || c == "runtimeonly" ||
            c.endsWith("implementation") || c.endsWith("api") || c.endsWith("runtimeonly")
    }

    /** gradle/libs.versions.toml's [libraries] by accessor (compose-ui → "compose.ui"). */
    private fun catalogLibraries(): Map<String, Dep> {
        val versions = catalogVersions()
        val out = HashMap<String, Dep>()
        for (l in tomlSection("libraries")) {
            val key = l.substringBefore('=').trim()
            val body = l.substringAfter('=').trim()
            fun field(name: String) = Regex("""(?<![\w.])$name\s*=\s*"([^"]*)"""").find(body)?.groupValues?.get(1)
            val module = field("module")
            val group = field("group") ?: module?.substringBefore(':') ?: continue
            val artifact = field("name") ?: module?.substringAfter(':') ?: continue
            val version = field("version") ?: field("version.ref")?.let { versions[it] }
            out[key.replace('-', '.').replace('_', '.')] = Dep("", group, artifact, version)
        }
        return out
    }

    private fun catalogVersions(): Map<String, String> = tomlSection("versions").associate { l ->
        l.substringBefore('=').trim() to l.substringAfter('=').trim().trim('"')
    }

    private fun tomlSection(name: String): List<String> {
        val lines = File("../gradle/libs.versions.toml").readLines()
        val start = lines.indexOfFirst { it.trim() == "[$name]" }
        assertTrue("[$name] in libs.versions.toml", start >= 0)
        return lines.drop(start + 1).takeWhile { !it.trim().startsWith("[") }
            .map { it.substringBefore(" #").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** [text] names version [v] as a whole (1.0.1 is not in 1.0.10). */
    private fun mentions(text: String, v: String) =
        Regex("""(?<![\w.+-])""" + Regex.escape(v) + """(?![\w+-]|\.\d)""").containsMatchIn(text)

    companion object {
        /** res/font file-name prefix → its notice. */
        val FONT_NOTICES = mapOf(
            "roboto_flex" to "roboto-flex",
            "google_sans_rounded" to "google-sans-flex",
            "google_sans_flex" to "google-sans-flex",
            "bricolage_grotesque" to "bricolage-grotesque",
            "syne" to "syne",
            "unbounded" to "unbounded",
        )

        /** A dependency's group → its notice. A new group fails [everyShippedDependencyHasANotice] until it is here. */
        val NOTICE_FOR = mapOf(
            "androidx.compose" to "compose",
            "androidx.compose.ui" to "compose",
            "androidx.compose.foundation" to "compose",
            "androidx.compose.animation" to "compose",
            "androidx.compose.material3" to "material3",
            "androidx.compose.material" to "material-icons",
            "com.materialkolor" to "material-kolor",
            "androidx.activity" to "androidx",
            "androidx.lifecycle" to "androidx",
            "androidx.profileinstaller" to "androidx",
            "androidx.core" to "androidx",
            "androidx.appcompat" to "androidx",
            "androidx.customview" to "androidx",
            "androidx.fragment" to "androidx",
            "androidx.recyclerview" to "androidx",
            "androidx.preference" to "androidx",
            "androidx.room" to "androidx",
            "androidx.window" to "androidx",
            "androidx.documentfile" to "androidx",
            "androidx.paging" to "androidx",
            "androidx.work" to "androidx",
            "androidx.tvprovider" to "androidx",
            "androidx.media3" to "media3",
            "org.jellyfin.media3" to "ffmpeg",
            "com.google.android.gms" to "cast",
            "com.squareup.okhttp3" to "okhttp",
            "io.coil-kt.coil3" to "coil",
            "com.google.code.gson" to "gson",
            "org.libtorrent4j" to "libtorrent4j",
            "io.github.dokar3" to "quickjs",
            "io.github.peerless2012" to "libass",
            "com.google.zxing" to "zxing",
        )
    }
}
