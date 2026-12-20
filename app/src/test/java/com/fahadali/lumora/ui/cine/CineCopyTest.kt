package com.fahadali.lumora.ui.cine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The phone's one copy (R3-03, docs/DESIGN_CINEMATIC.md 14.6, 2 and 3): "S2 E8", "23m left",
 * "1h 51m left", "Resume · 23m left". The rounding and the choice of words are pure; the words
 * themselves are read from strings_r3_home.xml and formatted the way getString formats them, so a
 * change of copy shows here.
 */
class CineCopyTest {

    // ── Rounding ──

    @Test fun timeLeftRoundsUpToTheMinute() {
        assertEquals(0 to 23, CineCopy.parts(23 * 60_000L))
        assertEquals("a second over is the next minute", 0 to 24, CineCopy.parts(23 * 60_000L + 1_000L))
        assertEquals(0 to 24, CineCopy.parts(23 * 60_000L + 1L))
    }

    @Test fun underAMinuteIsOneMinuteNeverZero() {
        assertEquals(0 to 1, CineCopy.parts(30_000L))
        assertEquals(0 to 1, CineCopy.parts(1L))
        assertEquals(0 to 1, CineCopy.parts(0L))
        assertEquals("a position past the end", 0 to 1, CineCopy.parts(-5_000L))
    }

    @Test fun hoursFromAnHourUp() {
        assertEquals(0 to 59, CineCopy.parts(59 * 60_000L))
        assertEquals(1 to 0, CineCopy.parts(60 * 60_000L))
        assertEquals(1 to 51, CineCopy.parts(111 * 60_000L))
        assertEquals("1h 50m and a bit is 1h 51m", 1 to 51, CineCopy.parts(110 * 60_000L + 1L))
        assertEquals(2 to 0, CineCopy.parts(120 * 60_000L))
        assertEquals(3 to 5, CineCopy.parts((3 * 60 + 5) * 60_000L))
    }

    @Test fun aBrokenDurationNeverOverflows() {
        val (h, m) = CineCopy.parts(Long.MAX_VALUE)
        assertEquals(1_000, h)
        assertEquals(0, m)
    }

    @Test fun whichWords() {
        assertEquals(CineCopy.Form.MINUTES, CineCopy.form(0, 23))
        assertEquals(CineCopy.Form.HOURS, CineCopy.form(2, 0))
        assertEquals(CineCopy.Form.HOURS_MINUTES, CineCopy.form(1, 51))
    }

    // ── The words (strings_r3_home.xml, formatted as getString does) ──

    private val doc: Element by lazy {
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings_r3_home.xml")).documentElement
    }

    /** A string resource's text, with Android's escapes undone. */
    private fun string(name: String): String {
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            if (e.getAttribute("name") == name) return e.textContent.replace("\\'", "'")
        }
        throw AssertionError("no string $name")
    }

    /** A plural's item for [quantity] ("one" / "other"). */
    private fun plural(name: String, quantity: String): String {
        val nodes = doc.getElementsByTagName("plurals")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            if (e.getAttribute("name") != name) continue
            val items = e.getElementsByTagName("item")
            for (j in 0 until items.length) {
                val item = items.item(j) as Element
                if (item.getAttribute("quantity") == quantity) return item.textContent
            }
        }
        throw AssertionError("no plural $name/$quantity")
    }

    private fun format(name: String, vararg args: Any) = String.format(Locale.ROOT, string(name), *args)

    /** English plurals: one for 1, other for the rest (what getQuantityString picks in English). */
    private fun quantity(name: String, n: Int) = String.format(Locale.ROOT, plural(name, if (n == 1) "one" else "other"), n)

    /** What CineCopy.timeLeft says for [leftMs], with the shipped switch. */
    private fun timeLeft(leftMs: Long): String {
        val (h, m) = CineCopy.parts(leftMs)
        val long = CineCopy.MINUTES_SPELLED
        return when (CineCopy.form(h, m)) {
            CineCopy.Form.MINUTES -> format(if (long) "r3_copy_left_minutes_long" else "r3_copy_left_minutes", m)
            CineCopy.Form.HOURS -> format(if (long) "r3_copy_left_hours_long" else "r3_copy_left_hours", h)
            CineCopy.Form.HOURS_MINUTES -> format(if (long) "r3_copy_left_hours_minutes_long" else "r3_copy_left_hours_minutes", h, m)
        }
    }

    private fun spoken(leftMs: Long): String {
        val (h, m) = CineCopy.parts(leftMs)
        val amount = when (CineCopy.form(h, m)) {
            CineCopy.Form.MINUTES -> quantity("r3_copy_spoken_minutes", m)
            CineCopy.Form.HOURS -> quantity("r3_copy_spoken_hours", h)
            CineCopy.Form.HOURS_MINUTES -> format(
                "r3_copy_spoken_hours_minutes", quantity("r3_copy_spoken_hours", h), quantity("r3_copy_spoken_minutes", m),
            )
        }
        return format("r3_copy_spoken_left", amount)
    }

    @Test fun theShippedFormsAreTheShortOnes() {
        assertFalse("S2 E8, not S2 · E8 (the owner's open question)", CineCopy.EPISODE_DOTTED)
        assertFalse("23m left, not 23 min left (the owner's open question)", CineCopy.MINUTES_SPELLED)
    }

    @Test fun episodeCodes() {
        assertEquals("S2 E8", format("r3_copy_episode", 2, 8))
        assertEquals("E8", format("r3_copy_episode_only", 8))
        assertEquals("the other choice", "S2 · E8", format("r3_copy_episode_dotted", 2, 8))
    }

    @Test fun shortTimeLeft() {
        assertEquals("23m left", timeLeft(23 * 60_000L))
        assertEquals("1m left", timeLeft(20_000L))
        assertEquals("1h left", timeLeft(60 * 60_000L))
        assertEquals("2h left", timeLeft(120 * 60_000L))
        assertEquals("1h 51m left", timeLeft(111 * 60_000L))
    }

    @Test fun theOtherChoiceSpellsTheMinutes() {
        assertEquals("23 min left", format("r3_copy_left_minutes_long", 23))
        assertEquals("2 h left", format("r3_copy_left_hours_long", 2))
        assertEquals("1 h 51 min left", format("r3_copy_left_hours_minutes_long", 1, 51))
    }

    @Test fun readOutInWords() {
        assertEquals("23 minutes left", spoken(23 * 60_000L))
        assertEquals("1 minute left", spoken(10_000L))
        assertEquals("1 hour left", spoken(60 * 60_000L))
        assertEquals("2 hours left", spoken(120 * 60_000L))
        assertEquals("1 hour 51 minutes left", spoken(111 * 60_000L))
        assertEquals("2 hours 1 minute left", spoken(121 * 60_000L))
    }

    @Test fun thePlayPill() {
        assertEquals("Resume · 23m left", format("r3_copy_resume", timeLeft(23 * 60_000L)))
        assertEquals("Resume · 1h 51m left", format("r3_copy_resume", timeLeft(111 * 60_000L)))
        assertEquals("Resume, 23 minutes left", format("r3_copy_resume_spoken", spoken(23 * 60_000L)))
        // The hero's pill falls back to the part before " · " when the whole label can't fit.
        assertEquals("Resume", format("r3_copy_resume", "x").substringBefore('·').trim())
    }

    @Test fun homeAndLibraryLines() {
        assertEquals("Couldn't update", string("r3_home_stale"))
        assertEquals("1 waiting for Wi-Fi", quantity("r3_home_downloads_waiting_wifi", 1))
        assertEquals("3 waiting for Wi-Fi", quantity("r3_home_downloads_waiting_wifi", 3))
        assertEquals("Downloading 1 · 40% · 2 waiting for Wi-Fi", format("r3_home_downloads_pair", "Downloading 1 · 40%", "2 waiting for Wi-Fi"))
        assertEquals("S5 E1 · Pilot", format("r3_home_episode_line", format("r3_copy_episode", 5, 1), "Pilot"))
    }

    @Test fun everyFormatTakesItsArguments() {
        // A missing or extra placeholder would throw (or say "%1$d") on the phone.
        for (name in listOf("r3_copy_episode", "r3_copy_episode_dotted", "r3_copy_left_hours_minutes", "r3_copy_left_hours_minutes_long")) {
            assertNotNull(format(name, 1, 2))
        }
        for (name in listOf("r3_copy_episode_only", "r3_copy_left_minutes", "r3_copy_left_hours", "r3_copy_left_minutes_long", "r3_copy_left_hours_long")) {
            assertFalse(name, format(name, 7).contains('%'))
        }
    }
}
