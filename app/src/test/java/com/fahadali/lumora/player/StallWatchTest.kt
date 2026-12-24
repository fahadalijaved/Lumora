package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** When a source that says nothing is given up. */
class StallWatchTest {
    private val watch = StallWatch(beforeStartMs = 25_000, whilePlayingMs = 15_000)

    /** Ticks once a second from [from]; the second it gave up, or null within [seconds]. */
    private fun run(seconds: Int, started: Boolean = false, waiting: (Int) -> Boolean = { true }, bytes: (Int) -> Long = { 0L }, buffered: (Int) -> Long = { 0L }): Int? =
        (0..seconds).firstOrNull { watch.tick(it * 1000L, buffered(it), bytes(it), waiting(it), started) }

    @Test fun silenceIsGivenUpLaterBeforeTheStartThanWhilePlaying() {
        assertEquals(25, run(60))
        watch.reset()
        assertEquals(15, run(60, started = true))
    }

    @Test fun aSlowSourceThatStillSendsIsLeftAlone() {
        assertEquals(null, run(120, started = true, bytes = { it * 10_000L }))
        watch.reset()
        assertEquals(null, run(120, started = true, buffered = { it * 100L }))
    }

    @Test fun aFewBytesOfTheRestOfTheAppAreNoFilm() {
        assertEquals(15, run(60, started = true, bytes = { it * 1_000L }))
    }

    @Test fun pausedOrOfflineNeverCounts() {
        assertEquals(null, run(120, waiting = { false }))
        watch.reset()
        assertEquals(40, run(60, started = true, waiting = { it > 25 }))
    }

    @Test fun unknownTrafficGoesByWhatIsLoaded() {
        assertEquals(15, run(60, started = true, bytes = { -1L }))
    }

    @Test fun aNewSourceStartsFromZero() {
        for (i in 0..14) assertFalse(watch.tick(i * 1000L, 0, 0, waiting = true, started = true))
        watch.reset()
        for (i in 15..29) assertFalse(watch.tick(i * 1000L, 0, 0, waiting = true, started = true))
    }
}
