package com.fahadali.lumora.data

import com.fahadali.lumora.data.ExpiryNotice.State
import com.fahadali.lumora.data.db.PlaylistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryNoticeTest {

    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L
    private val hour = 60 * 60 * 1000L

    private fun xtream(expiresAt: Long?, id: Long = 7) = PlaylistEntity(
        id = id, name = "Line", source = "http://host:8080/", xtreamUser = "u", xtreamPass = "p", expiresAt = expiresAt,
    )

    @Test fun onlyXtreamWithAnEndDate() {
        val m3u = PlaylistEntity(id = 1, name = "M3U", source = "http://host/list.m3u", expiresAt = now + day)
        assertNull(ExpiryNotice.daysLeft(m3u, now))
        assertEquals(State.OK, ExpiryNotice.state(m3u, now))
        assertNull(ExpiryNotice.daysLeft(xtream(null), now))
        assertNull(ExpiryNotice.daysLeft(xtream(0), now))
        assertEquals(State.OK, ExpiryNotice.state(xtream(0), now))
        assertNull(ExpiryNotice.threshold(xtream(null), now))
        val stremio = PlaylistEntity(id = 2, name = "Me", source = PlaylistEntity.STREMIO_SOURCE, expiresAt = now + day)
        assertNull(ExpiryNotice.daysLeft(stremio, now))
    }

    @Test fun daysLeftRoundUp() {
        assertEquals(10, ExpiryNotice.daysLeft(xtream(now + 10 * day), now))
        assertEquals(3, ExpiryNotice.daysLeft(xtream(now + 2 * day + hour), now))
        assertEquals(1, ExpiryNotice.daysLeft(xtream(now + 5 * hour), now))
        assertEquals(0, ExpiryNotice.daysLeft(xtream(now), now))
        assertEquals(0, ExpiryNotice.daysLeft(xtream(now - 5 * hour), now))
        assertEquals(-1, ExpiryNotice.daysLeft(xtream(now - day - hour), now))
    }

    @Test fun statesAndThresholds() {
        fun at(days: Double) = xtream(now + (days * day).toLong())
        assertEquals(State.OK, ExpiryNotice.state(at(7.5), now))
        assertNull(ExpiryNotice.threshold(at(7.5), now))
        assertEquals(State.SOON, ExpiryNotice.state(at(7.0), now))
        assertEquals(7, ExpiryNotice.threshold(at(7.0), now))
        assertEquals(7, ExpiryNotice.threshold(at(4.0), now))
        assertEquals(3, ExpiryNotice.threshold(at(3.0), now))
        assertEquals(3, ExpiryNotice.threshold(at(1.5), now))
        assertEquals(1, ExpiryNotice.threshold(at(1.0), now))
        assertEquals(1, ExpiryNotice.threshold(at(0.1), now))
        assertEquals(State.EXPIRED, ExpiryNotice.state(at(0.0), now))
        assertEquals(0, ExpiryNotice.threshold(at(0.0), now))
        assertEquals(State.EXPIRED, ExpiryNotice.state(at(-30.0), now))
        assertEquals(0, ExpiryNotice.threshold(at(-30.0), now))
    }

    @Test fun aDismissalHoldsForItsStepOnly() {
        val prefs = FakePrefs()
        val p = xtream(now + 6 * day)
        assertFalse(ExpiryNotice.dismissed(prefs, p, now))
        ExpiryNotice.dismiss(prefs, p, now)
        assertTrue(ExpiryNotice.dismissed(prefs, p, now))
        // Two days later: still the 7-day step.
        assertTrue(ExpiryNotice.dismissed(prefs, p, now + 2 * day))
        // Three days left: the notice is back.
        assertFalse(ExpiryNotice.dismissed(prefs, p, now + 3 * day))
        ExpiryNotice.dismiss(prefs, p, now + 3 * day)
        assertTrue(ExpiryNotice.dismissed(prefs, p, now + 3 * day))
        assertFalse(ExpiryNotice.dismissed(prefs, p, now + 5 * day + hour))
        // Ended: once more.
        assertFalse(ExpiryNotice.dismissed(prefs, p, now + 7 * day))
        // Another playlist is its own.
        assertFalse(ExpiryNotice.dismissed(prefs, xtream(now + 6 * day, id = 8), now))
    }

    @Test fun aRenewalStartsAgain() {
        val prefs = FakePrefs()
        val p = xtream(now + 2 * day)
        ExpiryNotice.dismiss(prefs, p, now)
        assertTrue(ExpiryNotice.dismissed(prefs, p, now))
        // Renewed for a month, and later near its end again.
        val renewed = p.copy(expiresAt = now + 30 * day)
        assertFalse(ExpiryNotice.dismissed(prefs, renewed, now))
        assertFalse(ExpiryNotice.dismissed(prefs, renewed, now + 28 * day))
        // Nothing to put away while it is fine.
        ExpiryNotice.dismiss(prefs, renewed, now)
        assertFalse(ExpiryNotice.dismissed(prefs, renewed, now))
    }
}
