package com.fahadali.lumora.player

import com.fahadali.lumora.player.overlays.PlayerOverlaysState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the last lines said go while paused: never over Play (2026-12-22). */
class SaidBesideTest {
    @Test fun besideTheCentreRowWhenThePhoneIsHeldSideways() {
        val w = PlayerOverlaysState.saidBesideDp(896, 384)
        assertTrue("there is room: $w", w in 160..280)
        // The card ends before the row starts.
        assertTrue(24 + w <= (896 - 304) / 2)
    }

    @Test fun inTheMiddleWhereThereIsRoomForIt() {
        assertEquals("unfolded", 0, PlayerOverlaysState.saidBesideDp(890, 802))
        assertEquals("upright", 0, PlayerOverlaysState.saidBesideDp(384, 896))
        assertEquals("a small window: no room beside it either", 0, PlayerOverlaysState.saidBesideDp(480, 320))
    }
}
