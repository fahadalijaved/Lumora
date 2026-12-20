package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The seated bottom bar's footprint (docs/DESIGN_ONE_SYSTEM.md 4, [NavMetrics]): its height over
 * the gesture bar and its tabs' widths on the cover screen and unfolded; plus the shell's top band
 * past the hero (P77, [HeroBand]). Worked in dp.
 */
class TabPillTest {
    private val eps = 0.001f

    // ── The bar ──

    @Test fun theBarIs56dpAboveTheGestureBar() {
        assertEquals(64f, NavMetrics.BAR_DP, eps)
        assertEquals(64f, NavMetrics.heightDp(0f), eps)
        assertEquals(64f + 24f, NavMetrics.heightDp(24f), eps)
        assertEquals("a negative inset is none", 64f, NavMetrics.heightDp(-3f), eps)
    }

    @Test fun iconsAndLabelsAreTheSpecsSizes() {
        assertEquals(24f, NavMetrics.ICON_DP, eps)
        assertEquals(11f, NavMetrics.LABEL_SP, eps)
    }

    @Test fun theTabsShareTheWholeWidth() {
        // Cover screen (384dp): Stremio's five tabs, IPTV's six.
        assertEquals(76.8f, NavMetrics.tabWidthDp(384f, 5), eps)
        assertEquals(64f, NavMetrics.tabWidthDp(384f, 6), eps)
        // A desk's left pane is the cover screen's width too; a full unfolded window, 802dp.
        assertEquals(160.4f, NavMetrics.tabWidthDp(802f, 5), eps)
    }

    @Test fun everyTabKeepsATouchTargetOnTheNarrowestPhones() {
        assertTrue(NavMetrics.tabWidthDp(320f, 6) >= 48f)
        assertTrue(NavMetrics.tabWidthDp(360f, 6) >= 48f)
    }

    @Test fun noTabsOrNoRoomIsNoWidth() {
        assertEquals(0f, NavMetrics.tabWidthDp(384f, 0), eps)
        assertEquals(0f, NavMetrics.tabWidthDp(-10f, 5), eps)
    }

    // ── The top band past the hero (P77, docs 4.11): the shell's other piece of arithmetic ──

    @Test fun theBandWaitsUntilTheArtHasPassedUnderTheChips() {
        // The chip row's band ends at 120px; the ramp is 24dp (66px at density 2.75).
        val ramp = 66f
        assertEquals("art still below the chips", 0f, HeroBand.progress(120, 900, ramp), eps)
        assertEquals("art ending exactly at the band", 0f, HeroBand.progress(120, 120, ramp), eps)
        assertEquals("half way through the ramp", 0.5f, HeroBand.progress(120, 87, ramp), eps)
        assertEquals("fully in", 1f, HeroBand.progress(120, 54, ramp), eps)
        assertEquals("long past", 1f, HeroBand.progress(120, -2000, ramp), eps)
    }

    @Test fun aZeroRampIsAStep() {
        assertEquals(0f, HeroBand.progress(120, 120, 0f), eps)
        assertEquals(1f, HeroBand.progress(120, 119, 0f), eps)
    }

    @Test fun theBandLeavesWithTheChips() {
        // The chips' full trip up is 150px: a third of the way, two thirds of the band is left.
        assertEquals(0f, HeroBand.hideFraction(0f, 150f), eps)
        assertEquals(1f / 3f, HeroBand.hideFraction(-50f, 150f), eps)
        assertEquals(1f, HeroBand.hideFraction(-150f, 150f), eps)
        assertEquals("clamped", 1f, HeroBand.hideFraction(-400f, 150f), eps)
        assertEquals("not measured yet", 0f, HeroBand.hideFraction(-50f, 0f), eps)
        assertEquals(2f / 3f, HeroBand.shown(1f, 1f / 3f, chipsThere = true), eps)
        assertEquals("gone with them", 0f, HeroBand.shown(1f, 1f, chipsThere = true), eps)
        assertEquals("on its way in, and leaving", 0.25f, HeroBand.shown(0.5f, 0.5f, chipsThere = true), eps)
    }

    @Test fun aBandWithNoChipOnItNeverShows() {
        assertEquals(0f, HeroBand.shown(1f, 0f, chipsThere = false), eps)
    }
}
