package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The floating bottom bar's footprint ([NavMetrics]): its room over the gesture bar, its full pill,
 * the hero card's margins, its tabs' widths and the room for their names; where a glide settles ([GlideRules]); plus the shell's top band
 * past the hero (P77, [HeroBand]). Worked in dp.
 */
class TabPillTest {
    private val eps = 0.001f

    // ── The bar ──

    @Test fun itFloatsALittleAboveTheGestureBar() {
        assertEquals("over a gesture bar: 8dp of air", 24f + 8f, NavMetrics.gapDp(24f), eps)
        assertEquals("no gesture bar: never on the edge", 16f, NavMetrics.gapDp(0f), eps)
        assertEquals("a negative inset is none", 16f, NavMetrics.gapDp(-3f), eps)
        assertEquals("the room it takes", 64f + 32f, NavMetrics.heightDp(24f), eps)
    }

    @Test fun itIsAFullPillWithTheHeroCardsMargins() {
        assertEquals("half its height", NavMetrics.BAR_DP / 2f, NavMetrics.RADIUS_DP, eps)
        assertEquals("and so is the selection inside it", (NavMetrics.BAR_DP - 2 * NavMetrics.PAD_DP) / 2f, NavMetrics.RADIUS_DP - NavMetrics.PAD_DP, eps)
        assertEquals("cover screen: 16dp each side", 384f - 32f, NavMetrics.barWidthDp(384f, 5), eps)
        assertEquals("a very narrow phone gives the tabs the room", 320f - 16f, NavMetrics.barWidthDp(320f, 6), eps)
    }

    @Test fun theTabsShareItEqually() {
        // Cover screen (384dp): Stremio's five tabs, IPTV's six.
        assertEquals((384f - 32f - 12f) / 5f, NavMetrics.tabWidthDp(384f, 5), eps)
        assertEquals((384f - 16f - 12f) / 6f, NavMetrics.tabWidthDp(384f, 6), eps)
        // A wide window: the bar stays a group in the middle.
        assertEquals(NavMetrics.TAB_MAX_DP, NavMetrics.tabWidthDp(720f, 5), eps)
        assertEquals(5 * NavMetrics.TAB_MAX_DP + 12f, NavMetrics.barWidthDp(720f, 5), eps)
    }

    @Test fun itGrowsToTheSidesForMoreTabs() {
        assertEquals("five are at ease: the hero card's margins", 384f - 32f, NavMetrics.barWidthDp(384f, 5), eps)
        assertEquals("six take the room, as much air beside it as under it", 384f - 2 * NavMetrics.GAP_DP, NavMetrics.barWidthDp(384f, 6), eps)
        for (w in 320..599) for (n in 1..6) {
            val bar = NavMetrics.barWidthDp(w.toFloat(), n)
            assertTrue("$n tabs on ${w}dp: never on the edge ($bar)", bar <= w - 2 * NavMetrics.SIDE_MIN_DP + eps)
            if (n > 1) assertTrue("$n tabs on ${w}dp: more tabs never make it narrower", bar >= NavMetrics.barWidthDp(w.toFloat(), n - 1) - eps)
        }
    }

    @Test fun everyTabKeepsATouchTargetOnTheNarrowestPhones() {
        for (w in listOf(320f, 339f, 340f, 360f, 384f)) for (n in 3..6) {
            assertTrue("$n tabs on ${w}dp: ${NavMetrics.tabWidthDp(w, n)}", NavMetrics.tabWidthDp(w, n) >= 48f)
        }
    }

    @Test fun aNameStaysInsideTheRoundSelection() {
        // At the letters' foot the selection's round ends have come in by r - sqrt(r2 - foot2) a side.
        for (tab in listOf(48f, 52f, 57f, 68f, 104f)) {
            val r = minOf(26f, tab / 2f)
            val room = NavMetrics.nameRoomDp(tab, 17f)
            assertTrue("$tab: $room is inside it", room < tab)
            val half = room / 2f
            // The corner of the name, from the centre of the round end it is nearest to.
            val dx = half - (tab / 2f - r)
            assertTrue("$tab: its corner is on the shape", dx * dx + 17f * 17f <= r * r + 0.1f)
        }
        assertTrue("six tabs on the cover screen", NavMetrics.nameRoomDp(NavMetrics.tabWidthDp(384f, 6), 17f) > 40f)
        assertEquals("lower than the shape: no room", 0f, NavMetrics.nameRoomDp(60f, 26f), eps)
        assertEquals("no tab: no room", 0f, NavMetrics.nameRoomDp(0f, 17f), eps)
    }

    @Test fun noTabsOrNoRoomIsNoWidth() {
        assertEquals(0f, NavMetrics.tabWidthDp(384f, 0), eps)
        assertEquals(0f, NavMetrics.barWidthDp(384f, 0), eps)
        assertEquals(0f, NavMetrics.tabWidthDp(-10f, 5), eps)
    }

    // ── Glide ──

    @Test fun aTapLightsItsTabAtOnce() {
        // Home to Library: the selection's shape has only just left Home, and is passing over Movies.
        val shape = 1.2f
        assertEquals("the tapped tab", 1f, GlideRules.lit(false, GlideRules.nearness(shape, 4), selected = true), eps)
        assertEquals("the one it left", 0f, GlideRules.lit(false, GlideRules.nearness(shape, 0), selected = false), eps)
        assertEquals("one it only passes", 0f, GlideRules.lit(false, GlideRules.nearness(shape, 1), selected = false), eps)
        assertEquals("under a finger it fills with it", 0.8f, GlideRules.lit(true, GlideRules.nearness(shape, 1), selected = false), eps)
    }

    @Test fun letGoItSettlesOnTheNearestTab() {
        assertEquals(1, GlideRules.target(1.4f, 0f, 5))
        assertEquals(2, GlideRules.target(1.6f, 0f, 5))
        assertEquals("slow enough: still the nearest", 1, GlideRules.target(1.4f, 1.9f, 5))
    }

    @Test fun thrownItGoesOnToTheNextTab() {
        assertEquals(2, GlideRules.target(1.1f, 3f, 5))
        assertEquals(1, GlideRules.target(1.9f, -3f, 5))
        assertEquals("right on a tab: that one, not the next", 2, GlideRules.target(2.01f, 3f, 5))
    }

    @Test fun itNeverLeavesTheBar() {
        assertEquals(0, GlideRules.target(-0.8f, -9f, 5))
        assertEquals(4, GlideRules.target(4.9f, 9f, 5))
        assertEquals("no tabs", 0, GlideRules.target(3f, 0f, 0))
        assertEquals(0f, GlideRules.clamp(-2f, 5), eps)
        assertEquals(4f, GlideRules.clamp(7f, 5), eps)
    }

    @Test fun pastAnEndItGivesWayLessAndLess() {
        assertEquals(0f, GlideRules.give(0f), eps)
        val a = GlideRules.give(0.5f)
        val b = GlideRules.give(1f)
        assertTrue("$a then $b", a > 0f && b > a && b - a < a)
        assertTrue("never more than its most", GlideRules.give(50f) <= GlideRules.PULL)
        assertEquals("the same the other way", -b, GlideRules.give(-1f), eps)
    }

    @Test fun thePagesStandSideBySide() {
        assertEquals("half way: the one left is half out", -500f, GlideRules.pageOffset(1.5f, 1, 1000, rtl = false), eps)
        assertEquals("and the next half in", 500f, GlideRules.pageOffset(1.5f, 2, 1000, rtl = false), eps)
        assertEquals("right to left: mirrored", 500f, GlideRules.pageOffset(1.5f, 1, 1000, rtl = true), eps)
        assertEquals(0.5f, GlideRules.nearness(1.5f, 1), eps)
        assertEquals(0f, GlideRules.nearness(3f, 1), eps)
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
