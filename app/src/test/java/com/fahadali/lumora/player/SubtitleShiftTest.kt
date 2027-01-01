package com.fahadali.lumora.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleShiftTest {

    @Test
    fun srtCuesMoveAndStopAtZero() {
        val srt = "1\n00:00:01,200 --> 00:00:03,000\nHello, 00:00:05,000 stays\n\n2\n01:59:59,900 --> 02:00:00,500\nBye"
        val later = SubtitleShift.shift(srt, MimeTypes.APPLICATION_SUBRIP, 300)
        assertEquals(
            "1\n00:00:01,500 --> 00:00:03,300\nHello, 00:00:05,000 stays\n\n2\n02:00:00,200 --> 02:00:00,800\nBye",
            later,
        )
        val earlier = SubtitleShift.shift(srt, MimeTypes.APPLICATION_SUBRIP, -1500)
        assert(earlier.startsWith("1\n00:00:00,000 --> 00:00:01,500")) { earlier }
    }

    @Test
    fun aFileForAnotherFrameRateIsStretched() {
        val srt = "1\n01:00:00,000 --> 01:00:02,000\nHi"
        assertEquals("1\n00:30:00,000 --> 00:30:01,000\nHi", SubtitleShift.stretch(srt, MimeTypes.APPLICATION_SUBRIP, 2.0))
        assertEquals(srt, SubtitleShift.stretch(srt, MimeTypes.APPLICATION_SUBRIP, 1.0))
    }

    @Test
    fun vttKeepsItsDotAndShortTimes() {
        val vtt = "WEBVTT\n\n01:02.345 --> 01:04.000 align:middle\nHi"
        assertEquals("WEBVTT\n\n00:01:02.845 --> 00:01:04.500 align:middle\nHi", SubtitleShift.shift(vtt, MimeTypes.TEXT_VTT, 500))
    }

    @Test
    fun ssaMovesOnlyStartAndEnd() {
        val ass = "[Events]\nDialogue: 0,0:00:01.50,0:00:02.00,Default,,0,0,0,,At 0:00:09.00 sharp"
        assertEquals(
            "[Events]\nDialogue: 0,0:00:01.60,0:00:02.10,Default,,0,0,0,,At 0:00:09.00 sharp",
            SubtitleShift.shift(ass, MimeTypes.TEXT_SSA, 100),
        )
    }

    @Test
    fun decodeKeepsUtf8AndUsesTheGuessOtherwise() {
        assertEquals("café", SubtitleShift.decode("café".toByteArray(Charsets.UTF_8)))
        assertEquals("café", SubtitleShift.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "café".toByteArray()))
        // Arabic in windows-1256 is not valid UTF-8: the guess decides.
        val arabic = "مرحبا".toByteArray(charset("windows-1256"))
        assertEquals("مرحبا", SubtitleShift.decode(arabic) { "windows-1256" })
    }

    @Test
    fun legacyEncodingFollowsTheLanguage() {
        assertEquals("windows-1256", SubtitleShift.legacyCharset("ara"))
        assertEquals("windows-1256", SubtitleShift.legacyCharset("ar"))
        assertEquals("windows-1251", SubtitleShift.legacyCharset("rus"))
        assertEquals("windows-1253", SubtitleShift.legacyCharset("gre"))
        assertEquals("windows-1252", SubtitleShift.legacyCharset("eng"))
        assertEquals("windows-1252", SubtitleShift.legacyCharset(null))
    }
}
