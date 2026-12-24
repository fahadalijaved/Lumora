package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** What "Your year" counts, day by day. */
class WatchTallyTest {
    private val kept = HashMap<String, String>()
    private var day = LocalDate.of(2026, 12, 24)
    private var time = 1_000_000L
    private val tally = WatchTally({ kept[it] }, { k, v -> if (v == null) kept.remove(k) else kept[k] = v }, { kept.keys.toSet() }, { day }, { time })

    @Test fun aDayAddsUp() {
        tally.played(1, 60_000, live = false)
        tally.played(1, 30_000, live = false)
        tally.played(1, 5_000, live = true)
        tally.finished(1, "a", series = true)
        tally.finished(1, "b", series = false)
        assertEquals(listOf(WatchTally.Day(day, 90_000, 5_000, 1, 1)), tally.year(1, 2026))
    }

    @Test fun theCreditsCountOnceAndAnotherEveningAgain() {
        repeat(5) { tally.finished(1, "a", series = true); time += 10_000 }
        assertEquals(1, tally.year(1, 2026).single().episodes)
        time += 3_600_000
        tally.finished(1, "a", series = true)
        assertEquals(2, tally.year(1, 2026).single().episodes)
    }

    @Test fun yearsAndProfilesStayApart() {
        tally.played(1, 60_000, live = false)
        tally.played(12, 70_000, live = false)
        day = LocalDate.of(2027, 1, 1)
        tally.played(1, 80_000, live = false)
        assertEquals(listOf(60_000L), tally.year(1, 2026).map { it.titlesMs })
        assertEquals(listOf(80_000L), tally.year(1, 2027).map { it.titlesMs })
        tally.forget(1)
        assertEquals(emptyList<WatchTally.Day>(), tally.year(1, 2027))
        assertEquals(1, tally.year(12, 2026).size)
    }

    @Test fun aBlinkOrAClockThatJumpedIsNothing() {
        tally.played(1, 200, live = false)
        tally.played(1, -5_000, live = false)
        tally.played(1, 90L * 3_600_000, live = false)
        assertEquals(emptyList<WatchTally.Day>(), tally.year(1, 2026))
    }

    @Test fun theClockCountsOnlyWhilePlayingForWhoeverItStartedWith() {
        var who: Pair<Long, Boolean>? = 1L to false
        val clock = WatchTally.Clock(tally, { time }) { who }
        clock.onIsPlayingChanged(true); time += 10_000
        who = 2L to true
        clock.onIsPlayingChanged(false); time += 50_000
        clock.onIsPlayingChanged(true); time += 7_000; clock.stop(); clock.stop()
        assertEquals(10_000L, tally.year(1, 2026).single().titlesMs)
        assertEquals(7_000L, tally.year(2, 2026).single().liveMs)
    }
}
