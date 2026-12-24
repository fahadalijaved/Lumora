package com.fahadali.lumora.data.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A film bigger than the room for it: which pieces are asked for, and when the old ones go. */
class TorrentWindowTest {
    private val mb = 1024L * 1024
    private val gb = 1024 * mb

    /** 20 GB in 4 MB pieces, the file from piece 10 on. */
    private val w = TorrentWindow(first = 10, last = 10 + 5119, pieceLength = (4 * mb).toInt(), budget = 3 * gb)

    @Test fun theRoomDecides() {
        assertTrue(TorrentWindow.fitsWhole(4 * gb, 5 * gb))
        assertFalse("nothing would be left for the device", TorrentWindow.fitsWhole(5 * gb - mb, 5 * gb))
        assertEquals(3 * gb, TorrentWindow.budget(5 * gb))
        assertEquals("never more than it needs", 3 * gb, TorrentWindow.budget(50 * gb))
        assertNull(TorrentWindow.budget(900 * mb))
        assertTrue(TorrentWindow.plays(20 * gb, 5 * gb))
        assertFalse(TorrentWindow.plays(20 * gb, 900 * mb))
        assertTrue(TorrentWindow.plays(700 * mb, 900 * mb))
    }

    @Test fun onlyWhatIsNearAndTheTwoEndsIsAskedFor() {
        val want = w.wanted(1000)
        assertTrue(want(1000)); assertTrue(want(996)); assertTrue(want(1032))
        assertFalse(want(995)); assertFalse(want(1033)); assertFalse(want(3000))
        assertTrue("the opening", want(10)); assertTrue("the index at the end", want(5129)); assertTrue(want(5128))
        assertFalse("another file's", want(9)); assertFalse(want(5130))
        val start = w.wanted(10)
        assertFalse(start(9)); assertTrue(start(10)); assertTrue(start(42))
    }

    @Test fun itFollowsThePlayerInStepsAndASeekAtOnce() {
        assertTrue(w.moved(10)); w.wanted(10)
        assertFalse(w.moved(11)); assertFalse(w.moved(17)); assertTrue(w.moved(18))
        w.wanted(18)
        assertTrue("back", w.moved(12)); assertTrue("far ahead", w.moved(4000))
    }

    @Test fun whatWasWatchedGoesWhenTheRoomIsUsedUp() {
        assertFalse(w.full(2 * gb, 2 * gb))
        assertTrue(w.full(3 * gb, 2 * gb))
        assertTrue("the device is running out", w.full(400 * mb, 100 * mb))
        assertFalse("nothing worth letting go", w.full(100 * mb, 100 * mb))
    }

    /** What is asked for never adds up to the budget by itself, or it would start again for ever. */
    @Test fun theWindowIsMuchSmallerThanTheBudget() {
        val want = w.wanted(2000)
        val bytes = (10..5129).count(want) * 4 * mb
        assertTrue("$bytes", bytes < TorrentWindow.MIN_BUDGET / 2)
    }
}
