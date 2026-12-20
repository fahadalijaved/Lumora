package com.fahadali.lumora.player

import com.fahadali.lumora.player.WhatWasThat.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatWasThatTest {

    @Test
    fun aTapGoesBackTenSecondsWithSubtitlesForcedOn() {
        val w = WhatWasThat()
        val s = w.start(position = 125_000L, subsOn = false, now = 1L)
        assertEquals(115_000L, s.seekToMs)
        assertTrue(s.forceSubs)
        assertFalse(s.noSubtitles)
        assertTrue(w.active)
        assertEquals(127_000L, w.restoreAtMs)
    }

    @Test
    fun passingTwoSecondsBeyondWhereItWasRestoresTheSubtitles() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        assertEquals(Action.NONE, w.onSeek(115_000L)) // our own seek lands inside the window
        assertEquals(Action.NONE, w.onPosition(120_000L))
        assertEquals(Action.NONE, w.onPosition(126_999L))
        assertEquals(Action.RESTORE_SUBS, w.onPosition(127_000L))
        assertFalse(w.active)
        // Once only.
        assertEquals(Action.NONE, w.onPosition(128_000L))
    }

    @Test
    fun subtitlesAlreadyOnHaveNothingToGiveBack() {
        val w = WhatWasThat()
        val s = w.start(60_000L, subsOn = true, now = 1L)
        assertEquals(50_000L, s.seekToMs)
        assertFalse(s.forceSubs)
        assertFalse(s.noSubtitles)
        assertTrue(w.active)
        assertEquals(Action.NONE, w.onPosition(62_000L))
        assertFalse(w.active)
    }

    @Test
    fun aSecondTapGoesBackAnotherTenSecondsAndKeepsTheWayHome() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        w.onSeek(115_000L)
        // Five seconds into the catch-up, again.
        val again = w.start(120_000L, subsOn = true, now = 2L)
        assertEquals(110_000L, again.seekToMs)
        assertFalse(again.forceSubs) // they are on already (ours)
        assertEquals(110_000L, w.fromMs)
        assertEquals(127_000L, w.restoreAtMs)
        assertEquals(Action.NONE, w.onSeek(110_000L))
        assertEquals(Action.NONE, w.onPosition(126_000L))
        // Still ours to give back: the first tap forced them.
        assertEquals(Action.RESTORE_SUBS, w.onPosition(127_500L))
    }

    @Test
    fun aSecondTapPastWhereItWasMovesTheWayHomeOn() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        w.start(126_500L, subsOn = true, now = 2L)
        assertEquals(128_500L, w.restoreAtMs)
        assertEquals(115_000L, w.fromMs)
    }

    @Test
    fun aSeekOutsideTheWindowCancelsAndRestores() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        w.onSeek(115_000L)
        // Forward past the way home.
        assertEquals(Action.RESTORE_SUBS, w.onSeek(300_000L))
        assertFalse(w.active)

        val back = WhatWasThat()
        back.start(125_000L, subsOn = false, now = 1L)
        // Further back than it went.
        assertEquals(Action.RESTORE_SUBS, back.onSeek(100_000L))
        assertFalse(back.active)
    }

    @Test
    fun aSeekInsideTheWindowKeepsCatchingUp() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        assertEquals(Action.NONE, w.onSeek(118_000L))
        assertEquals(Action.NONE, w.onSeek(127_000L))
        assertTrue(w.active)
    }

    @Test
    fun anItemChangeCancelsAndRestores() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        assertEquals(Action.RESTORE_SUBS, w.cancel())
        assertFalse(w.active)
        // Nothing left to cancel.
        assertEquals(Action.NONE, w.cancel())
        assertEquals(Action.NONE, w.onPosition(200_000L))
    }

    @Test
    fun noSubtitlesOnlyRewinds() {
        val w = WhatWasThat()
        val s = w.start(125_000L, subsOn = false, now = 1L, subsAvailable = false)
        assertEquals(115_000L, s.seekToMs)
        assertFalse(s.forceSubs)
        assertTrue(s.noSubtitles)
        // Nothing was turned on, so nothing comes back.
        assertEquals(Action.NONE, w.onPosition(130_000L))
        assertFalse(w.active)
    }

    @Test
    fun earlierThanTenSecondsGoesBackToTheStart() {
        val w = WhatWasThat()
        val s = w.start(6_000L, subsOn = false, now = 1L)
        assertEquals(0L, s.seekToMs)
        assertEquals(0L, w.fromMs)
        assertEquals(Action.NONE, w.onSeek(0L))
        assertEquals(Action.RESTORE_SUBS, w.onPosition(8_000L))
    }

    @Test
    fun theUsersOwnChoiceIsKept() {
        val w = WhatWasThat()
        w.start(125_000L, subsOn = false, now = 1L)
        w.forget()
        assertFalse(w.active)
        assertEquals(Action.NONE, w.onPosition(130_000L))
        assertEquals(Action.NONE, w.cancel())
    }
}
