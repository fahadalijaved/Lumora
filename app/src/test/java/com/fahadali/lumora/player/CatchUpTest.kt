package com.fahadali.lumora.player

import com.fahadali.lumora.data.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchUpTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    @Test
    fun aShortBreakResumesExactly() {
        assertEquals(600_000L, SmartResume.adjust(600_000L, 2 * minute))
    }

    @Test
    fun theLongerAwayTheFurtherBack() {
        assertEquals(10_000L, SmartResume.rewindMs(day))
        assertEquals(45_000L, SmartResume.rewindMs(7 * day))
        assertEquals(45_000L, SmartResume.rewindMs(30 * day))
        val halfDay = SmartResume.rewindMs(day / 2)
        assertTrue(halfDay in 4_000L..6_000L)
        val threeDays = SmartResume.rewindMs(3 * day)
        assertTrue(threeDays in 10_001L..44_999L)
    }

    @Test
    fun neverBeforeTheStart() {
        assertEquals(0L, SmartResume.adjust(20_000L, 9 * day))
    }

    @Test
    fun startsAtTheLineBeingSaid() {
        val lines = listOf(Transcript.Line(540_000, 543_000, "Where were we?"), Transcript.Line(546_000, 549_000, "Right here."))
        // 9 days away: 45 s back from 9:47 = 9:02, inside the first line: its start.
        assertEquals(540_000L, SmartResume.adjust(587_000L, 9 * day, lines))
        // In a gap between lines: just the time.
        assertEquals(544_500L, SmartResume.adjust(589_500L, 9 * day, lines))
    }

    @Test
    fun readingTimeIsCapped() {
        assertEquals(3_000L, SmartResume.readingMs(2))
        assertEquals(6_000L, SmartResume.readingMs(200))
    }

    @Test
    fun parsesSrt() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i> there\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nSecond\r\nline two\r\n"
        val lines = Transcript.parse(srt)
        assertEquals(2, lines.size)
        assertEquals(Transcript.Line(1_000, 2_500, "Hello there"), lines[0])
        assertEquals("Second\nline two", lines[1].text)
    }

    @Test
    fun parsesVtt() {
        val vtt = "WEBVTT\n\nNOTE a comment\n\n00:01.000 --> 00:02.000 align:start\nShort times\n\n01:00:00.250 --> 01:00:01.000\n&amp; long\n"
        val lines = Transcript.parse(vtt)
        assertEquals(listOf(1_000L, 3_600_250L), lines.map { it.startMs })
        assertEquals("& long", lines[1].text)
    }

    @Test
    fun parsesAss() {
        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:05.10,0:00:07.00,Default,,0,0,0,,{\\an8}Up top\\Nsecond, with a comma\n"
        val lines = Transcript.parse(ass)
        assertEquals(1, lines.size)
        assertEquals(5_100L, lines[0].startMs)
        assertEquals("Up top\nsecond, with a comma", lines[0].text)
    }

    @Test
    fun lastLinesAndWhatIsSaidNow() {
        val t = Transcript()
        t.setFile("x", (0 until 10).map { Transcript.Line(it * 3_000L, it * 3_000L + 2_000, "L$it") })
        assertEquals(listOf("L5", "L6", "L7"), t.last(3, 22_000).map { it.text })
        assertEquals(listOf("L3"), t.at(10_000).map { it.text })
        assertTrue(t.at(11_000).isEmpty())
        assertEquals(true, t.quietAt(100_000, 2_000))
        assertEquals(false, t.quietAt(10_500, 1_000))
    }

    @Test
    fun playerCuesBecomeLinesAndAJumpBackDropsLaterOnes() {
        val t = Transcript()
        assertNull(t.quietAt(0, 1_000))
        t.onCues(1_000, "One")
        t.onCues(2_000, null)
        t.onCues(5_000, "Two")
        t.onCues(6_000, null)
        assertEquals(listOf("One", "Two"), t.last(5, 7_000).map { it.text })
        // Seeking back to 3 s: "Two" (at 5 s) hasn't been said yet.
        t.onCues(3_000, null)
        assertEquals(listOf("One"), t.last(5, 7_000).map { it.text })
        assertFalse(t.isEmpty)
        t.reset("y")
        assertTrue(t.isEmpty)
    }
}
