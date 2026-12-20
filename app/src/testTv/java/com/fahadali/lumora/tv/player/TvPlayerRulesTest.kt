package com.fahadali.lumora.tv.player

import com.fahadali.lumora.data.SkipSegments.Segment
import com.fahadali.lumora.data.SkipSegments.Type
import com.fahadali.lumora.player.BedtimeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlayerRulesTest {
    private val min = 60_000L
    private val hour = 60 * min

    // ── scrubStep ──

    @Test
    fun scrubStepStartsAtTheSeekStepThenAccelerates() {
        val film = 90 * min
        assertEquals(10_000L, TvPlayerRules.scrubStep(0, 10_000L, film))
        assertEquals(10_000L, TvPlayerRules.scrubStep(2, 10_000L, film))
        assertEquals(20_000L, TvPlayerRules.scrubStep(3, 10_000L, film))
        assertEquals(20_000L, TvPlayerRules.scrubStep(7, 10_000L, film))
        assertEquals(30_000L, TvPlayerRules.scrubStep(8, 10_000L, film))
        assertEquals(30_000L, TvPlayerRules.scrubStep(14, 10_000L, film))
        assertEquals(60_000L, TvPlayerRules.scrubStep(15, 10_000L, film))
        assertEquals(60_000L, TvPlayerRules.scrubStep(20, 10_000L, film))
    }

    @Test
    fun scrubStepCapsAtAMinuteOnShorterFilesAnd90sOnLongOnes() {
        assertEquals(60_000L, TvPlayerRules.scrubStep(21, 10_000L, 90 * min))
        assertEquals(60_000L, TvPlayerRules.scrubStep(500, 10_000L, 2 * hour))
        assertEquals(60_000L, TvPlayerRules.scrubStep(20, 10_000L, 3 * hour))
        assertEquals(90_000L, TvPlayerRules.scrubStep(21, 10_000L, 2 * hour + 1))
        assertEquals(90_000L, TvPlayerRules.scrubStep(1_000, 10_000L, 3 * hour))
    }

    @Test
    fun scrubStepNeverSlowsDownAsTheKeyIsHeld() {
        for (base in listOf(5_000L, 10_000L, 30_000L, 60_000L)) for (dur in listOf(20 * min, 3 * hour)) {
            var last = 0L
            for (r in 0..60) {
                val s = TvPlayerRules.scrubStep(r, base, dur)
                assertTrue("base $base, repeat $r: $s after $last", s >= last)
                assertTrue("never under the seek step", s >= base)
                assertTrue("never over the top step", s <= maxOf(base, if (dur > 2 * hour) 90_000L else 60_000L))
                last = s
            }
        }
        // A 30 s seek step stays 30 s where the tiers would be 20 s.
        assertEquals(30_000L, TvPlayerRules.scrubStep(5, 30_000L, hour))
    }

    @Test
    fun scrubStepHasAFloorForABrokenSetting() {
        assertEquals(1_000L, TvPlayerRules.scrubStep(0, 0L, hour))
    }

    // ── scrubTarget ──

    @Test
    fun scrubTargetClampsAtBothEnds() {
        val dur = 42 * min
        assertEquals(0L, TvPlayerRules.scrubTarget(5_000L, -10_000L, dur))
        assertEquals(15_000L, TvPlayerRules.scrubTarget(5_000L, 10_000L, dur))
        assertEquals(dur - 2_000L, TvPlayerRules.scrubTarget(dur - 5_000L, 60_000L, dur))
        assertEquals(dur - 2_000L, TvPlayerRules.scrubTarget(dur, 0L, dur))
        // A negative start (a position read before the item was ready) counts from 0.
        assertEquals(10_000L, TvPlayerRules.scrubTarget(-3_000L, 10_000L, dur))
    }

    @Test
    fun scrubTargetOnTinyOrUnknownFiles() {
        assertEquals(0L, TvPlayerRules.scrubTarget(500L, 10_000L, 1_500L))
        assertEquals(70_000L, TvPlayerRules.scrubTarget(60_000L, 10_000L, -1L))
        assertEquals(0L, TvPlayerRules.scrubTarget(5_000L, -10_000L, -1L))
    }

    // ── nextOfferAt / creditsStartAt ──

    @Test
    fun nextOfferAtUsesBelievableCredits() {
        val dur = 44 * min
        val credits = dur - 90_000L
        assertEquals(credits, TvPlayerRules.nextOfferAt(dur, credits))
        // Starting in the first 70%: not believed (a crowd-sourced time from another cut).
        assertEquals(dur - 92_400L, TvPlayerRules.nextOfferAt(dur, dur / 2))
        // At or past the end: not believed either.
        assertEquals(dur - 92_400L, TvPlayerRules.nextOfferAt(dur, dur))
    }

    @Test
    fun nextOfferAtWithoutCreditsIsTheLast3AndAHalfPercent() {
        // 22 min: 3.5% is 46.2 s.
        assertEquals(1_320_000L - 46_200L, TvPlayerRules.nextOfferAt(22 * min, null))
        // 10 min: 21 s, raised to 45 s.
        assertEquals(600_000L - 45_000L, TvPlayerRules.nextOfferAt(10 * min, null))
        // 2 h: 252 s, capped at 2.5 min.
        assertEquals(2 * hour - 150_000L, TvPlayerRules.nextOfferAt(2 * hour, null))
    }

    @Test
    fun nextOfferAtKeepsShortFilesToTheirLastQuarter() {
        assertEquals(45_000L, TvPlayerRules.nextOfferAt(60_000L, null))
        assertEquals(7_500L, TvPlayerRules.nextOfferAt(10_000L, null))
        // Unknown length: never.
        assertEquals(Long.MAX_VALUE, TvPlayerRules.nextOfferAt(-1L, null))
        assertEquals(Long.MAX_VALUE, TvPlayerRules.nextOfferAt(0L, 5_000L))
    }

    @Test
    fun creditsStartAtWaitsForAScene() {
        val dur = 100 * min
        val credits = Segment(Type.CREDITS, 92 * min, 99 * min)
        assertEquals(92 * min, TvPlayerRules.creditsStartAt(listOf(credits), dur))
        val scene = Segment(Type.POST_CREDITS, 99 * min, 100 * min - 5_000L)
        assertEquals(100 * min - 5_000L, TvPlayerRules.creditsStartAt(listOf(credits, scene), dur))
        // A scene before the credits doesn't move them.
        val early = Segment(Type.POST_CREDITS, 10 * min, 11 * min)
        assertEquals(92 * min, TvPlayerRules.creditsStartAt(listOf(credits, early), dur))
        // Too early to believe, none, or no length.
        assertNull(TvPlayerRules.creditsStartAt(listOf(Segment(Type.CREDITS, 40 * min, 45 * min)), dur))
        assertNull(TvPlayerRules.creditsStartAt(listOf(Segment(Type.INTRO, 0, 60_000L)), dur))
        assertNull(TvPlayerRules.creditsStartAt(listOf(credits), -1L))
    }

    // ── skipSegmentAt ──

    private val intro = Segment(Type.INTRO, 60_000L, 150_000L)

    @Test
    fun skipSegmentAtShowsASecondEarly() {
        assertNull(TvPlayerRules.skipSegmentAt(listOf(intro), 58_999L))
        assertEquals(intro, TvPlayerRules.skipSegmentAt(listOf(intro), 59_000L))
        assertEquals(intro, TvPlayerRules.skipSegmentAt(listOf(intro), 100_000L))
    }

    @Test
    fun skipSegmentAtGoesWithLessThanASecondLeft() {
        assertEquals(intro, TvPlayerRules.skipSegmentAt(listOf(intro), 148_999L))
        assertNull(TvPlayerRules.skipSegmentAt(listOf(intro), 149_000L))
        assertNull(TvPlayerRules.skipSegmentAt(listOf(intro), 200_000L))
    }

    @Test
    fun skipSegmentAtIgnoresShortSegmentsAndScenes() {
        val blip = Segment(Type.RECAP, 10_000L, 14_999L)
        assertNull(TvPlayerRules.skipSegmentAt(listOf(blip), 12_000L))
        val five = Segment(Type.RECAP, 10_000L, 15_000L)
        assertEquals(five, TvPlayerRules.skipSegmentAt(listOf(five), 12_000L))
        val scene = Segment(Type.POST_CREDITS, 3_000_000L, 3_060_000L)
        assertNull(TvPlayerRules.skipSegmentAt(listOf(scene), 3_030_000L))
        assertNull(TvPlayerRules.skipSegmentAt(emptyList(), 0L))
    }

    @Test
    fun skipSegmentAtPrefersTheIntroOverCredits() {
        val credits = Segment(Type.CREDITS, 100_000L, 400_000L)
        assertEquals(intro, TvPlayerRules.skipSegmentAt(listOf(credits, intro), 120_000L))
        assertEquals(credits, TvPlayerRules.skipSegmentAt(listOf(credits, intro), 200_000L))
        // Recap then intro: at the hand-over only the intro is offered.
        val recap = Segment(Type.RECAP, 0L, 60_000L)
        assertEquals(intro, TvPlayerRules.skipSegmentAt(listOf(intro, recap), 59_500L))
        assertEquals(recap, TvPlayerRules.skipSegmentAt(listOf(intro, recap), 30_000L))
    }

    @Test
    fun skippingCreditsLandsOnTheSceneInThem() {
        val credits = Segment(Type.CREDITS, 6_000_000L, 6_300_000L)
        val scene = Segment(Type.POST_CREDITS, 6_120_000L, 6_200_000L)
        assertEquals(Segment(Type.CREDITS, 6_000_000L, 6_120_000L), TvPlayerRules.skipSegmentAt(listOf(credits, scene), 6_010_000L))
        // Past the cut: nothing to skip (the scene is playing).
        assertNull(TvPlayerRules.skipSegmentAt(listOf(credits, scene), 6_150_000L))
        // A scene right at the credits' start: no "Skip credits" at all.
        val atOnce = Segment(Type.POST_CREDITS, 6_000_000L, 6_050_000L)
        assertNull(TvPlayerRules.skipSegmentAt(listOf(credits, atOnce), 6_010_000L))
    }

    @Test
    fun skippableLeavesTheCreditsToTheNextCard() {
        val credits = Segment(Type.CREDITS, 100_000L, 400_000L)
        assertEquals(listOf(intro), TvPlayerRules.skippable(listOf(intro, credits), queuedAfter = true))
        assertEquals(listOf(intro, credits), TvPlayerRules.skippable(listOf(intro, credits), queuedAfter = false))
    }

    // ── askStillWatching ──

    @Test
    fun askStillWatchingAtTheThirdUntouchedAutoplay() {
        assertFalse(TvPlayerRules.askStillWatching(0, 0L))
        assertFalse(TvPlayerRules.askStillWatching(2, 80 * min))
        assertTrue(TvPlayerRules.askStillWatching(3, 0L))
        assertTrue(TvPlayerRules.askStillWatching(7, 5 * min))
    }

    @Test
    fun askStillWatchingAfterAnHourAndAHalfWithoutAKey() {
        assertFalse(TvPlayerRules.askStillWatching(0, 90 * min - 1))
        assertTrue(TvPlayerRules.askStillWatching(0, 90 * min))
        assertTrue(TvPlayerRules.askStillWatching(1, 3 * hour))
    }

    @Test
    fun stillWatchingUsesThePhonesNumbers() {
        assertEquals(BedtimeController.STILL_WATCHING_ANY_MS, TvPlayerRules.STILL_IDLE_MS)
        assertEquals(90 * min, TvPlayerRules.STILL_IDLE_MS)
        assertEquals(3, TvPlayerRules.STILL_AUTOPLAYS)
        assertEquals(10 * min, TvPlayerRules.STILL_GIVE_UP_MS)
    }

    // ── Words and numbers ──

    @Test
    fun clockReadsLikeThePlayersLabels() {
        assertEquals("00:00", TvPlayerRules.clock(0L))
        assertEquals("05:03", TvPlayerRules.clock(303_999L))
        assertEquals("59:59", TvPlayerRules.clock(hour - 1))
        assertEquals("1:02:13", TvPlayerRules.clock(hour + 2 * min + 13_000L))
        assertEquals("--:--", TvPlayerRules.clock(-1L))
    }

    @Test
    fun deltaHasASignAndRoundsToTheSecond() {
        assertEquals("+2:30", TvPlayerRules.delta(150_000L))
        assertEquals("−0:40", TvPlayerRules.delta(-40_000L))
        assertEquals("+1:02:13", TvPlayerRules.delta(hour + 2 * min + 13_000L))
        assertEquals("+0:00", TvPlayerRules.delta(0L))
        assertEquals("+0:00", TvPlayerRules.delta(-400L))
        assertEquals("−0:01", TvPlayerRules.delta(-600L))
    }

    @Test
    fun minutesLeftRoundsUpAndNeverSaysZero() {
        assertEquals(1, TvPlayerRules.minutesLeft(0L))
        assertEquals(1, TvPlayerRules.minutesLeft(1L))
        assertEquals(1, TvPlayerRules.minutesLeft(60_000L))
        assertEquals(2, TvPlayerRules.minutesLeft(60_001L))
        assertEquals(23, TvPlayerRules.minutesLeft(22 * min + 30_000L))
        assertEquals(1, TvPlayerRules.minutesLeft(-5_000L))
    }

    @Test
    fun seasonsInOrderWithSpecialsLast() {
        assertEquals(listOf(1, 2, 3, 0), TvPlayerRules.seasonOrder(listOf(0, 3, 1, 2, 1, 0)))
        assertEquals(listOf(0), TvPlayerRules.seasonOrder(listOf(0)))
        assertEquals(emptyList<Int>(), TvPlayerRules.seasonOrder(emptyList()))
    }

    @Test
    fun sweepFillsAsTheCountdownRuns() {
        assertEquals(0f, TvPlayerRules.sweep(10_000L, 10_000L), 0f)
        assertEquals(0.25f, TvPlayerRules.sweep(7_500L, 10_000L), 1e-6f)
        assertEquals(1f, TvPlayerRules.sweep(0L, 10_000L), 0f)
        assertEquals(1f, TvPlayerRules.sweep(-5L, 10_000L), 0f)
        assertEquals(0f, TvPlayerRules.sweep(20_000L, 10_000L), 0f)
        // No countdown: the pill is full.
        assertEquals(1f, TvPlayerRules.sweep(0L, 0L), 0f)
    }
}
