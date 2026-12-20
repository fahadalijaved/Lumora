package com.fahadali.lumora.ui.lumen.moments

import com.fahadali.lumora.ui.lumen.moments.MomentQueue.Effect
import com.fahadali.lumora.ui.lumen.moments.MomentQueue.Hold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentQueueTest {

    @Test
    fun stageStartsAtOnceWhenNothingPlays() {
        val q = MomentQueue()
        assertEquals(listOf(Effect.ResumeStage("stage", 0L)), q.startStage("stage", 0L, 1_000L))
        assertTrue(q.stagePlaying)
        assertEquals("stage", q.stageId)
    }

    @Test
    fun aCardMomentPreemptsTheStageWhichResumesAtItsPositionAfter() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        val (m, fx) = q.startMoment("card", now = 10_000L, stagePositionMs = 42_000L)
        assertEquals(listOf(Effect.PauseStage("stage")), fx)
        assertFalse(q.stagePlaying)
        assertEquals(setOf(Hold.MOMENT), q.stageHolds())
        // 6 s later the moment ends: the stage goes on where it was.
        assertEquals(listOf(Effect.ResumeStage("stage", 42_000L)), q.endMoment(m.token, 16_000L))
        assertTrue(q.stagePlaying)
        assertNull(q.moment)
    }

    @Test
    fun aNewMomentReplacesTheOldOneAndTheStageWaitsForBoth() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        val (first, fx1) = q.startMoment("a", 1_000L, 5_000L)
        assertEquals(listOf(Effect.PauseStage("stage")), fx1)
        val (second, fx2) = q.startMoment("b", 2_000L, 0L)
        // The old moment stops; the stage is already paused (no second pause).
        assertEquals(listOf(Effect.StopMoment(first.token)), fx2)
        assertEquals(second, q.moment)
        // The replaced moment's own end changes nothing ...
        assertEquals(emptyList<Effect>(), q.endMoment(first.token, 3_000L))
        assertFalse(q.stagePlaying)
        // ... the current one's resumes the stage at the position it had when the FIRST moment paused it.
        assertEquals(listOf(Effect.ResumeStage("stage", 5_000L)), q.endMoment(second.token, 8_000L))
    }

    @Test
    fun resumeWithin30sAtThePositionElseFromTheStart() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        assertEquals(listOf(Effect.PauseStage("stage")), q.hold(Hold.CALLER, true, 12_000L, 100_000L))
        // Exactly 30 s: still at its position.
        assertEquals(listOf(Effect.ResumeStage("stage", 12_000L)), q.hold(Hold.CALLER, false, 0L, 130_000L))

        q.hold(Hold.CALLER, true, 20_000L, 200_000L)
        // 30.001 s: from the start.
        assertEquals(listOf(Effect.ResumeStage("stage", 0L)), q.hold(Hold.CALLER, false, 0L, 230_001L))
    }

    @Test
    fun resumeFromRule() {
        assertEquals(9_000L, MomentQueue.resumeFrom(heldAt = 0L, positionMs = 9_000L, now = 29_999L))
        assertEquals(9_000L, MomentQueue.resumeFrom(0L, 9_000L, 30_000L))
        assertEquals(0L, MomentQueue.resumeFrom(0L, 9_000L, 30_001L))
        // A clock that went backwards (should never happen) restarts rather than guessing.
        assertEquals(0L, MomentQueue.resumeFrom(10_000L, 9_000L, 5_000L))
    }

    @Test
    fun theStageResumesOnlyWhenEveryHoldIsGone() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        assertEquals(listOf(Effect.PauseStage("stage")), q.hold(Hold.CALLER, true, 3_000L, 1_000L))
        val (m, fx) = q.startMoment("card", 2_000L, 99_999L)
        assertEquals(emptyList<Effect>(), fx) // already paused by the page
        // The moment ends, but the page (a sheet) still holds it.
        assertEquals(emptyList<Effect>(), q.endMoment(m.token, 8_000L))
        assertFalse(q.stagePlaying)
        assertEquals(listOf(Effect.ResumeStage("stage", 3_000L)), q.hold(Hold.CALLER, false, 0L, 9_000L))
        // Pause / resume of the activity and the host leaving the window stack the same way.
        assertEquals(listOf(Effect.PauseStage("stage")), q.hold(Hold.LIFECYCLE, true, 4_000L, 10_000L))
        assertEquals(emptyList<Effect>(), q.hold(Hold.DETACHED, true, 0L, 10_500L))
        assertEquals(emptyList<Effect>(), q.hold(Hold.LIFECYCLE, false, 0L, 11_000L))
        assertEquals(listOf(Effect.ResumeStage("stage", 4_000L)), q.hold(Hold.DETACHED, false, 0L, 12_000L))
        // Letting go of a hold that isn't there does nothing.
        assertEquals(emptyList<Effect>(), q.hold(Hold.CALLER, false, 0L, 13_000L))
    }

    @Test
    fun aStageStartedDuringAMomentWaitsForIt() {
        val q = MomentQueue()
        val (m, _) = q.startMoment("card", 0L, 0L)
        assertEquals(emptyList<Effect>(), q.startStage("stage", 7_000L, 1_000L))
        assertEquals(setOf(Hold.MOMENT), q.stageHolds())
        assertEquals(listOf(Effect.ResumeStage("stage", 7_000L)), q.endMoment(m.token, 6_000L))
    }

    @Test
    fun aNewStageReplacesTheOld() {
        val q = MomentQueue()
        q.startStage("one", 0L, 0L)
        assertEquals(listOf(Effect.StopStage("one"), Effect.ResumeStage("two", 0L)), q.startStage("two", 0L, 1_000L))
        assertEquals("two", q.stageId)
    }

    @Test
    fun stopAllStopsEverything() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        val (m, _) = q.startMoment("card", 1_000L, 2_000L)
        assertEquals(listOf(Effect.StopMoment(m.token), Effect.StopStage("stage")), q.stopAll())
        assertNull(q.moment)
        assertNull(q.stageId)
        assertFalse(q.stagePlaying)
        // Nothing left to resume or end.
        assertEquals(emptyList<Effect>(), q.endMoment(m.token, 3_000L))
        assertEquals(emptyList<Effect>(), q.hold(Hold.CALLER, false, 0L, 3_000L))
        assertEquals(emptyList<Effect>(), q.stopAll())
    }

    @Test
    fun endedStageIsForgotten() {
        val q = MomentQueue()
        q.startStage("stage", 0L, 0L)
        q.stageEnded()
        assertNull(q.stageId)
        val (_, fx) = q.startMoment("card", 1_000L, 0L)
        assertEquals(emptyList<Effect>(), fx)
    }
}
