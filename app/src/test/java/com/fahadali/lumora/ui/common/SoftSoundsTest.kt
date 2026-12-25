package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoftSoundsTest {
    @Test fun everyNextCardIsAnotherNoteOneStepAway() {
        for (i in -20..40) assertEquals("card $i", 1, abs(SoftSounds.noteOf(i + 1) - SoftSounds.noteOf(i)))
        assertEquals(0, SoftSounds.noteOf(0))
    }

    @Test fun softAndWithoutAClickAtEitherEnd() {
        for (pcm in SoftSounds.SCALE.map { SoftSounds.pluck(it) } + SoftSounds.tick()) {
            assertEquals(0, pcm.first().toInt())
            assertEquals(0, pcm.last().toInt())
            val loudest = pcm.maxOf { abs(it.toInt()) }
            assertTrue("$loudest", loudest in 1_500..10_000)
        }
    }
}
