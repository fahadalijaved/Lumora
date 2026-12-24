package com.fahadali.lumora.tv

import android.media.AudioManager
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the remote is heard: whatever moved, wherever; never at an edge. */
class TvSoundTest {
    private val a = Any()
    private val b = Any()

    @Test fun aMoveSoundsAnEdgeDoesNot() {
        assertTrue(TvSound.sounds(a, b, said = false))
        assertTrue("the first thing to take the focus", TvSound.sounds(null, a, said = false))
        assertFalse("nothing further that way", TvSound.sounds(a, a, said = false))
        assertFalse("the focus went nowhere", TvSound.sounds(a, null, said = false))
    }

    @Test fun theHerosCardsSoundThoughTheFocusStays() {
        assertTrue(TvSound.sounds(a, a, said = true))
    }

    @Test fun onlyTheArrowsNavigate() {
        assertEquals(AudioManager.FX_FOCUS_NAVIGATION_LEFT, TvSound.effectOf(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(AudioManager.FX_FOCUS_NAVIGATION_DOWN, TvSound.effectOf(KeyEvent.KEYCODE_DPAD_DOWN))
        assertNull(TvSound.effectOf(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(TvSound.effectOf(KeyEvent.KEYCODE_BACK))
    }
}
