package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** The room kept under the second language is the first one's rows. */
class SecondSubtitlesTest {
    @Test fun itsOwnBreaksCount() {
        assertEquals(1, SecondSubtitles.rows("Hello.", 2000, 60f))
        assertEquals(2, SecondSubtitles.rows("Hello.\nWho is there?", 2000, 60f))
    }

    @Test fun aLongLineWraps() {
        val line = "a".repeat(61)
        assertEquals("60 letters fit", 2, SecondSubtitles.rows(line, 2000, 60f))
        assertEquals(1, SecondSubtitles.rows(line, 4000, 60f))
    }

    @Test fun beforeTheFirstLayoutItGuesses() = assertEquals(1, SecondSubtitles.rows("Hello.", 0, 0f))
}
