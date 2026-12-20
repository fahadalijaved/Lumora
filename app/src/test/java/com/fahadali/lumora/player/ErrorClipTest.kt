package com.fahadali.lumora.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorClipTest {
    private val min = 60_000L

    @Test fun aTenSecondClipIsOne() = assertTrue(ErrorClip.looksLike(10_000, null))

    @Test fun aClipIsOneWhenResumingToo() = assertTrue(ErrorClip.looksLike(12_000, 96 * min))

    @Test fun theFilmIsNot() = assertFalse(ErrorClip.looksLike(96 * min, 96 * min))

    @Test fun aFirstPlayIsNot() = assertFalse(ErrorClip.looksLike(96 * min, null))

    // Another cut of the same film (theatrical vs extended) is never under half as long.
    @Test fun anotherCutIsNot() = assertFalse(ErrorClip.looksLike(80 * min, 96 * min))

    @Test fun underHalfOfLastTimeIs() = assertTrue(ErrorClip.looksLike(4 * min, 96 * min))

    // A short web episode last time: "half of it" is no judge below ten minutes.
    @Test fun shortEpisodesAreJudgedOnlyByLength() = assertFalse(ErrorClip.looksLike(3 * min, 8 * min))

    @Test fun anUnknownLengthIsNot() = assertFalse(ErrorClip.looksLike(0, 96 * min))
}
