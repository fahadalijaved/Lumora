package com.fahadali.lumora.data.update

import android.app.Application
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import com.fahadali.lumora.data.update.Changes.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** The notes of every version, in the app (the owner, 2026-12-27: "once you miss it there is no way to know"). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ChangesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val text = """
        # next
        ## New
        - **A thing.** It does this.
        ## Fixed
        - That no longer breaks.

        # 0.1.6 · 2026-12-27
        ## New
        - **Chapters.** Cards.
        ## Better
        - Faster.
    """.trimIndent()

    @Test fun versionsAndTheirGroupsAreRead() {
        val all = Changes.parse(text)
        assertEquals(listOf(null, "0.1.6"), all.map { it.name })
        assertEquals("2026-12-27", all[1].date)
        assertEquals(listOf(Kind.NEW, Kind.FIXED), all[0].parts.map { it.kind })
        assertEquals(Changes.Line("A thing.", "It does this."), all[0].parts[0].lines.single())
        assertEquals(Changes.Line("", "That no longer breaks."), all[0].parts[1].lines.single())
    }

    @Test fun theInstalledVersionIsFound() {
        val all = Changes.parse(text)
        assertEquals("0.1.6", Changes.installed(all, "0.1.6")?.name)
        assertNull("a nightly has what no release has", Changes.installed(all, "0.1.2.304-debug")?.name)
        assertEquals("0.1.6", Changes.installed(all.drop(1), "0.1.2.304-fast")?.name)
    }

    /** What GitHub answers: the release's three groups, the nightly's three inside one, and nothing of the rest. */
    @Test fun aReleasesNotesKeepTheirGroups() {
        val release = Changes.partsOf("## What's new\n\n- **One.** Two\n  three\n\n## Better\n\n- Four\n\n## Download\n\n- not this\n")
        assertEquals(listOf(Kind.NEW, Kind.BETTER), release.map { it.kind })
        assertEquals(Changes.Line("One.", "Two three"), release[0].lines.single())
        val nightly = Changes.partsOf("Lumora debug 1\n\n## What's new\n\n### New\n\n- A\n\n### Fixed\n\n- B\n\n[Every commit](https://x)\n\n---\n\n- not this")
        assertEquals(listOf(Kind.NEW to listOf("A"), Kind.FIXED to listOf("B")), nightly.map { p -> p.kind to p.lines.map { it.text } })
        assertTrue(Changes.partsOf("**This is a beta.** Hello").isEmpty())
    }

    @Test fun anUpdateShowsOnlyWhatIsNewAlsoWhenAReleaseTookOverTheLines() {
        val before = Changes.parse(text)
        val seen = Changes.marks(before)
        assertTrue(Changes.unseen(before, seen).isEmpty())
        val after = Changes.parse(text.replace("# next", "# next\n## New\n- **Newest.** Yes.\n\n# 0.1.7 · 2027-01-05"))
        assertEquals(listOf(null to 1), Changes.unseen(after, seen).map { v -> v.name to v.parts.sumOf { it.lines.size } })
    }

    // ── Once after an update ──

    @Before fun fresh() {
        Updates.prefs(app).edit().clear().commit()
    }

    private fun installedAt(first: Long, last: Long) {
        val p: PackageInfo = shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName)
        p.firstInstallTime = first
        p.lastUpdateTime = last
    }

    @Test fun aNewInstallIsNotTold() {
        installedAt(5, 5)
        assertTrue(Changes.sinceLastTime(app).isEmpty())
        installedAt(5, 9)
        assertTrue("and the same version never is", Changes.sinceLastTime(app).isEmpty())
    }

    @Test fun anUpdateIsToldUntilItWasReadAndThenNeverAgain() {
        installedAt(5, 9)
        assertEquals(1, Changes.sinceLastTime(app).size)
        assertEquals("not read yet: again", 1, Changes.sinceLastTime(app).size)
        Changes.markSeen(app)
        assertTrue(Changes.sinceLastTime(app).isEmpty())
    }

    /** Both apps' own files, as they ship. */
    @Test fun theFilesAreWrittenRight() {
        for (f in listOf("src/phone/assets/changes.md", "src/tv/assets/changes.md").map(::File).filter { it.exists() }) {
            val all = Changes.parse(f.readText())
            assertTrue(f.path, all.size > 2)
            assertFalse("$f: a name twice", all.mapNotNull { it.name }.let { it.size != it.toSet().size })
            all.filter { it.name != null }.forEach { LocalDate.parse(it.date) }
            assertEquals("$f: newest first", all.mapNotNull { it.name }, all.mapNotNull { it.name }.sortedWith { a, b -> Updates.compare(b, a) })
            val lines = f.readLines()
            assertTrue("$f: a heading that isn't known", lines.filter { it.startsWith("## ") }.all { it in setOf("## New", "## Better", "## Fixed") })
            assertEquals("$f: every line is read", lines.count { it.startsWith("- ") }, all.sumOf { v -> v.parts.sumOf { it.lines.size } })
            assertTrue("$f: marks left in", all.none { v -> v.parts.any { p -> p.lines.any { "**" in it.lead + it.text } } })
        }
    }
}
