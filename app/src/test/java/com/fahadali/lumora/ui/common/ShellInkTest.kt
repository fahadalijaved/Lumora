package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The app shell's colour arithmetic (ShellInk): WCAG contrast and compositing. The shell's colours and the bottom
 * bar's inks are ShellPaletteTest's.
 */
class ShellInkTest {

    // ── The arithmetic ──

    @Test fun alphaIsSetNotMultiplied() {
        assertEquals(0xA31C1C1E.toInt(), ShellInk.withAlpha(0xFF1C1C1E.toInt(), 0.64f))
        assertEquals(0xD9FFFFFF.toInt(), ShellInk.withAlpha(0x80FFFFFF.toInt(), 0.85f))
        assertEquals("clamped", 0x00123456, ShellInk.withAlpha(0xFF123456.toInt(), -1f))
    }

    @Test fun compositing() {
        assertEquals("half white over black is mid grey", 0xFF808080.toInt(), ShellInk.over(0x80FFFFFF.toInt(), 0xFF000000.toInt()))
        assertEquals("an opaque top wins", 0xFF112233.toInt(), ShellInk.over(0xFF112233.toInt(), 0xFFABCDEF.toInt()))
        assertEquals("a clear top changes nothing", 0xFF123456.toInt(), ShellInk.over(0x00FFFFFF, 0xFF123456.toInt()))
        assertEquals("nothing over nothing", 0, ShellInk.over(0, 0))
    }

    @Test fun contrastMatchesWcag() {
        assertEquals(21.0, ShellInk.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(21.0, ShellInk.contrast(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0.01)
        assertEquals(1.0, ShellInk.contrast(0xFF777777.toInt(), 0xFF777777.toInt()), 0.0001)
        // #767676 on white is the classic 4.54:1.
        assertEquals(4.54, ShellInk.contrast(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }
}
