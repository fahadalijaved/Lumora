package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX Round 2, R2-08 (phone player): the pure parts of the Sources panel, Episodes, post-play and the seek bar. */
class R2PlayerTest {

    // ── Sources panel: the order a finger holds (P55) ──

    @Test fun notHeldEverythingIsInItsRank() {
        val o = HeldOrder<String>()
        assertEquals(listOf("a", "b", "c") to emptyList<String>(), o.arrange(listOf("a", "b", "c")))
        assertFalse(o.isHeld)
    }

    @Test fun heldTheRowsOnScreenKeepTheirPlacesAndNewOnesComeAfter() {
        val o = HeldOrder<String>()
        o.hold(listOf("b", "a"))
        // A better source arrived ("c" ranks first now): it waits under the held rows.
        assertEquals(listOf("b", "a") to listOf("c"), o.arrange(listOf("c", "a", "b")))
    }

    @Test fun heldARowThatWentIsLeftOut() {
        val o = HeldOrder<String>()
        o.hold(listOf("a", "b"))
        assertEquals(listOf("b") to listOf("c"), o.arrange(listOf("b", "c")))
    }

    @Test fun holdingAgainKeepsTheFirstOrder() {
        val o = HeldOrder<String>()
        o.hold(listOf("a"))
        o.hold(listOf("a", "b"))
        assertEquals(listOf("a") to listOf("b"), o.arrange(listOf("b", "a")))
    }

    @Test fun reSortRanksEverythingAfresh() {
        val o = HeldOrder<String>()
        o.hold(listOf("b", "a"))
        o.release()
        assertEquals(listOf("c", "a", "b") to emptyList<String>(), o.arrange(listOf("c", "a", "b")))
    }

    // ── Sources panel: honest ends (P55) ──

    @Test fun noStreamAddonIsSaidAsSuch() {
        val e = SourcesEnd.of(total = 0, answered = 0, failed = 0, playable = 0)
        assertTrue(e.noAddons)
        assertFalse(e.searching)
        assertFalse(e.allFailed)
        assertFalse(e.noneFound)
    }

    @Test fun stillAskingIsNotAnEnd() {
        val e = SourcesEnd.of(total = 3, answered = 1, failed = 1, playable = 0)
        assertTrue(e.searching)
        assertFalse(e.noneFound)
        assertFalse(e.allFailed)
    }

    @Test fun everyAddonFailedIsUnreachableNotEmpty() {
        val e = SourcesEnd.of(total = 3, answered = 3, failed = 3, playable = 0)
        assertTrue(e.allFailed)
        assertFalse(e.noneFound)
        assertEquals(0, e.someFailed)
    }

    @Test fun answeredWithNothingIsNoneFound() {
        val e = SourcesEnd.of(total = 2, answered = 2, failed = 0, playable = 0)
        assertTrue(e.noneFound)
        assertEquals(0, e.someFailed)
    }

    @Test fun someFailedIsCountedWithOrWithoutSources() {
        assertEquals(1, SourcesEnd.of(total = 3, answered = 3, failed = 1, playable = 12).someFailed)
        val none = SourcesEnd.of(total = 3, answered = 3, failed = 2, playable = 0)
        assertTrue(none.noneFound)
        assertEquals(2, none.someFailed)
    }

    // ── Episodes panel: lengths (P58) ──

    @Test fun runtimesAsAddonsWriteThem() {
        assertEquals(59, EpisodeFacts.minutes("59min"))
        assertEquals(42, EpisodeFacts.minutes("42 min"))
        assertEquals(45, EpisodeFacts.minutes("45"))
        assertEquals(112, EpisodeFacts.minutes("1:52:00"))
        assertEquals(42, EpisodeFacts.minutes("00:42:00"))
        assertEquals(65, EpisodeFacts.minutes("1:05"))
        // No episode runs ten hours: minutes and seconds.
        assertEquals(45, EpisodeFacts.minutes("45:00"))
        assertEquals(65, EpisodeFacts.minutes("1h 5m"))
        assertEquals(120, EpisodeFacts.minutes("2 h"))
        assertEquals(45, EpisodeFacts.minutes("PT45M"))
        assertEquals(65, EpisodeFacts.minutes("PT1H5M"))
    }

    @Test fun nothingUsableIsNoRuntime() {
        assertNull(EpisodeFacts.minutes(null))
        assertNull(EpisodeFacts.minutes(""))
        assertNull(EpisodeFacts.minutes("N/A"))
        assertNull(EpisodeFacts.minutes("0"))
        assertNull(EpisodeFacts.minutes("9999"))
    }

    @Test fun anEpisodesOwnLengthElseTheShowsButNotForSpecials() {
        assertEquals(59, EpisodeFacts.runtime("59min", "45", season = 1))
        assertEquals(45, EpisodeFacts.runtime(null, "45 min", season = 1))
        assertNull(EpisodeFacts.runtime(null, "45 min", season = 0))
    }

    // ── Seek bar: the bubble's words (P60) ──

    @Test fun clockLikeThePlayersLabels() {
        assertEquals("1:12:40", ScrubText.clock(4_360_000))
        assertEquals("05:09", ScrubText.clock(309_000))
        assertEquals("--:--", ScrubText.clock(-1))
    }

    @Test fun theJumpHasItsSign() {
        assertEquals("+2:15", ScrubText.jump(135_000))
        assertEquals("−0:40", ScrubText.jump(-40_000))
        assertEquals("0:00", ScrubText.jump(400))
        assertEquals("+1:02:03", ScrubText.jump(3_723_000))
    }

    @Test fun timeLeft() = assertEquals("−38:12", ScrubText.left(2_292_000))

    @Test fun endsAtThisPace() {
        assertEquals(61_000L, ScrubText.endsAt(1_000, 0, 60_000, 1f))
        assertEquals(31_000L, ScrubText.endsAt(1_000, 0, 60_000, 2f))
        assertEquals(61_000L, ScrubText.endsAt(1_000, 0, 60_000, 0f))
        assertNull(ScrubText.endsAt(1_000, 60_000, 60_000, 1f))
        assertNull(ScrubText.endsAt(1_000, 0, 0, 1f))
    }

    @Test fun endsAtWithoutBoxingSaysTheSame() {
        // D-07: the progress tick asks the unboxed one; -1 is "nothing to say".
        assertEquals(61_000L, ScrubText.endsAtMs(1_000, 0, 60_000, 1f))
        assertEquals(31_000L, ScrubText.endsAtMs(1_000, 0, 60_000, 2f))
        assertEquals(-1L, ScrubText.endsAtMs(1_000, 60_000, 60_000, 1f))
        assertEquals(-1L, ScrubText.endsAtMs(1_000, 0, 0, 1f))
        assertEquals(ScrubText.endsAtMs(5_000, 12_000, 90_000, 1.25f), ScrubText.endsAt(5_000, 12_000, 90_000, 1.25f))
    }

    @Test fun framesAreCachedPerTenSeconds() {
        assertEquals(2L, ScrubText.bucket(25_000))
        assertEquals(ScrubText.bucket(20_000), ScrubText.bucket(29_999))
        assertEquals(0L, ScrubText.bucket(-5))
    }

    // ── Seek bar: intro / credits marks (P60) ──

    @Test fun anIntrosStartAndEndAndTheCreditsStart() {
        val marks = SeekMarkMath.marks(
            listOf(
                SeekMarkMath.Span(credits = false, intro = true, startMs = 60_000, endMs = 90_000),
                SeekMarkMath.Span(credits = true, intro = false, startMs = 3_000_000, endMs = 3_600_000),
            ),
            durationMs = 3_600_000,
        )
        assertEquals(listOf(60_000f / 3_600_000, 90_000f / 3_600_000, 3_000_000f / 3_600_000), marks)
    }

    @Test fun theBarsOwnEndsGetNoMark() {
        val marks = SeekMarkMath.marks(listOf(SeekMarkMath.Span(false, true, 0, 90_000)), 3_600_000)
        assertEquals(listOf(90_000f / 3_600_000), marks)
    }

    @Test fun marksInTheSameSpotAreOne() {
        val marks = SeekMarkMath.marks(
            listOf(SeekMarkMath.Span(false, true, 60_000, 61_000)),
            durationMs = 3_600_000,
        )
        assertEquals(1, marks.size)
    }

    @Test fun anUnknownLengthHasNoMarks() =
        assertTrue(SeekMarkMath.marks(listOf(SeekMarkMath.Span(false, true, 60_000, 90_000)), 0).isEmpty())

    // ── Post-play: the card's sizes (P59) ──

    @Test fun theFoldedScreenFitsSixPosters() {
        // The cover screen on its side: ~854 x 384 dp, 16 dp margins.
        val tile = PostPlayLayout.tileDp(822f, 352f, PostPlayLayout.chromeDp(note = false))
        assertEquals(PostPlayLayout.MAX_TILE_DP, tile!!, 0.01f)
        assertTrue(PostPlayLayout.chromeDp(false) + tile * 1.5f <= 352f)
        assertEquals(6 * tile + 5 * PostPlayLayout.GAP_DP + 2 * PostPlayLayout.PAD_DP, PostPlayLayout.cardDp(tile, 822f), 0.01f)
    }

    @Test fun noRoomMeansNoPosters() {
        // A short space (a split screen): no stamps, no posters.
        assertNull(PostPlayLayout.tileDp(822f, 170f, PostPlayLayout.chromeDp(note = false)))
    }

    @Test fun aNarrowSpaceGetsSmallerPosters() {
        val tile = PostPlayLayout.tileDp(500f, 400f, PostPlayLayout.chromeDp(note = true))!!
        assertTrue(tile < PostPlayLayout.MAX_TILE_DP)
        assertTrue(PostPlayLayout.cardDp(tile, 500f) <= 500f)
    }

    @Test fun withoutPostersTheCardKeepsItsNarrowest() =
        assertEquals(PostPlayLayout.MIN_CARD_DP, PostPlayLayout.cardDp(null, 822f), 0.01f)
}
