package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.player.WarmSound.Companion.step
import com.fahadali.lumora.tv.player.WarmSound.Step.GO_BACK
import com.fahadali.lumora.tv.player.WarmSound.Step.SHOW
import com.fahadali.lumora.tv.player.WarmSound.Step.WAIT
import org.junit.Assert.assertEquals
import org.junit.Test

class WarmSoundTest {
    @Test fun playsOnUnheardThenGoesBackThenShows() {
        assertEquals(WAIT, step(back = false, playing = true, wanted = true, ready = true, playedMs = 300, jumped = false, tookMs = 400))
        assertEquals(GO_BACK, step(back = false, playing = true, wanted = true, ready = true, playedMs = 820, jumped = false, tookMs = 900))
        assertEquals("the seek still loads", WAIT, step(back = true, playing = false, wanted = true, ready = false, playedMs = 0, jumped = false, tookMs = 950))
        assertEquals(SHOW, step(back = true, playing = true, wanted = true, ready = true, playedMs = 0, jumped = false, tookMs = 1_000))
    }

    @Test fun theFilmIsNeverHeldBackForLong() {
        assertEquals("a TV that never starts", SHOW, step(back = false, playing = false, wanted = true, ready = false, playedMs = 0, jumped = false, tookMs = WarmSound.MOST_MS))
        assertEquals("a seek that never ends", SHOW, step(back = true, playing = false, wanted = true, ready = false, playedMs = 0, jumped = false, tookMs = WarmSound.MOST_MS))
    }

    @Test fun whatTheViewerDoesCounts() {
        assertEquals("paused", SHOW, step(back = false, playing = false, wanted = false, ready = true, playedMs = 200, jumped = false, tookMs = 300))
        assertEquals("jumped back", SHOW, step(back = false, playing = true, wanted = true, ready = true, playedMs = 100, jumped = true, tookMs = 300))
        assertEquals("jumped on", SHOW, step(back = false, playing = true, wanted = true, ready = true, playedMs = 100, jumped = true, tookMs = 300))
    }
}
