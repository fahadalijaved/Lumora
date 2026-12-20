package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BedtimeControllerTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance(utc).apply {
        clear()
        set(2026, Calendar.OCTOBER, day, hour, minute, 0)
    }.timeInMillis

    @Test
    fun minutesRunOutOnTheClock() {
        val b = BedtimeController()
        b.arm(BedtimeController.Mode.Minutes(30), now = 1_000L, zone = utc)
        assertEquals(1_000L + 30 * 60_000L, b.deadline)
        assertFalse(b.due(1_000L + 29 * 60_000L))
        assertTrue(b.due(1_000L + 30 * 60_000L))
        assertFalse(b.episodeEnded())
    }

    @Test
    fun aSetTimeIsTheNextOne() {
        // 22:00 → today at 23:30.
        assertEquals(at(20, 23, 30), BedtimeController.nextAt(at(20, 22), 23, 30, utc))
        // 23:45 → tomorrow at 23:30.
        assertEquals(at(21, 23, 30), BedtimeController.nextAt(at(20, 23, 45), 23, 30, utc))
        // 23:00 → 00:30, after midnight.
        assertEquals(at(21, 0, 30), BedtimeController.nextAt(at(20, 23), 0, 30, utc))
    }

    @Test
    fun endOfThisEpisodeStopsAtItsEnd() {
        val b = BedtimeController()
        b.arm(BedtimeController.Mode.EndOfEpisode, now = 0L, zone = utc)
        assertNull(b.deadline)
        assertTrue(b.onLastEpisode)
        assertTrue(b.episodeEnded())
    }

    @Test
    fun afterTwoEpisodes() {
        val b = BedtimeController()
        b.arm(BedtimeController.Mode.Episodes(2), now = 0L, zone = utc)
        assertFalse(b.onLastEpisode)
        assertFalse(b.episodeEnded()) // the first ends: the second plays
        assertTrue(b.onLastEpisode)
        assertTrue(b.episodeEnded()) // the second ends: stop
    }

    @Test
    fun disarmed() {
        val b = BedtimeController()
        b.arm(BedtimeController.Mode.Minutes(15), now = 0L, zone = utc)
        b.disarm()
        assertFalse(b.armed)
        assertFalse(b.due(Long.MAX_VALUE))
        assertFalse(b.onLastEpisode)
    }

    @Test
    fun dozedAfterTwentyFiveUntouchedMinutes() {
        assertFalse(BedtimeController.dozed(0L, 24 * 60_000L))
        assertTrue(BedtimeController.dozed(0L, 25 * 60_000L))
    }

    @Test
    fun stillWatchingAtTheThirdUntouchedEndAfterAnHour() {
        val min = 60_000L
        // Two untouched ends before this one, an hour untouched: ask.
        assertTrue(BedtimeController.askStillWatching(endedUntouched = 2, lastTouchAt = 0L, now = 60 * min))
        assertTrue(BedtimeController.askStillWatching(endedUntouched = 4, lastTouchAt = 0L, now = 66 * min))
        // Three short cartoons inside the hour: not yet.
        assertFalse(BedtimeController.askStillWatching(endedUntouched = 2, lastTouchAt = 0L, now = 59 * min))
        assertFalse(BedtimeController.askStillWatching(endedUntouched = 5, lastTouchAt = 0L, now = 30 * min))
        // The second end, however long: not yet (unless it's been an hour and a half).
        assertFalse(BedtimeController.askStillWatching(endedUntouched = 1, lastTouchAt = 0L, now = 89 * min))
    }

    @Test
    fun stillWatchingAfterNinetyUntouchedMinutesWhateverTheCount() {
        val min = 60_000L
        assertTrue(BedtimeController.askStillWatching(endedUntouched = 0, lastTouchAt = 10 * min, now = 100 * min))
        assertFalse(BedtimeController.askStillWatching(endedUntouched = 0, lastTouchAt = 10 * min, now = 99 * min))
    }

    @Test
    fun theNightRunsFromSixToSixAndBelongsToTheEvening() {
        assertTrue(BedtimeController.isNight(at(20, 19), utc))
        assertTrue(BedtimeController.isNight(at(21, 1), utc))
        assertFalse(BedtimeController.isNight(at(21, 10), utc))
        assertEquals("2026-10-20", BedtimeController.nightOf(at(20, 21), utc))
        assertEquals("2026-10-20", BedtimeController.nightOf(at(21, 1), utc))
        assertEquals("2026-10-21", BedtimeController.nightOf(at(21, 19), utc))
    }

    @Test
    fun tonightsEpisodesStartAfreshEachNight() {
        val stored = BedtimeController.store("2026-10-20", listOf("a", "b"))
        assertEquals(listOf("a", "b"), BedtimeController.tonight(stored, "2026-10-20"))
        assertTrue(BedtimeController.tonight(stored, "2026-10-21").isEmpty())
        assertTrue(BedtimeController.tonight(null, "2026-10-21").isEmpty())
    }
}
