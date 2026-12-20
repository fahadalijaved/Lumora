package com.fahadali.lumora.work

import com.fahadali.lumora.data.FakePrefs
import com.fahadali.lumora.data.db.PlaylistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpiryWorkTest {

    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L
    private val hour = 60 * 60 * 1000L

    private fun xtream(expiresAt: Long?, id: Long = 7) = PlaylistEntity(
        id = id, name = "Line", source = "http://host:8080/", xtreamUser = "u", xtreamPass = "p", expiresAt = expiresAt,
    )

    @Test fun nothingWhileFineOrWithoutAnEndDate() {
        val prefs = FakePrefs()
        assertNull(ExpiryWork.due(prefs, xtream(now + 30 * day), now))
        assertNull(ExpiryWork.due(prefs, xtream(null), now))
        assertNull(ExpiryWork.due(prefs, xtream(0), now))
        assertNull(ExpiryWork.due(prefs, PlaylistEntity(id = 1, name = "M3U", source = "http://host/list.m3u", expiresAt = now + day), now))
        assertNull(ExpiryWork.due(prefs, PlaylistEntity(id = 2, name = "Me", source = PlaylistEntity.STREMIO_SOURCE, expiresAt = now + day), now))
    }

    @Test fun eachStepIsToldOnce() {
        val prefs = FakePrefs()
        val p = xtream(now + 6 * day)
        assertEquals(7, ExpiryWork.due(prefs, p, now))
        ExpiryWork.markNotified(prefs, p, 7)
        assertNull(ExpiryWork.due(prefs, p, now))
        // A day later: still the 7-day step, nothing new.
        assertNull(ExpiryWork.due(prefs, p, now + day))
        // Three days left: told again, once.
        assertEquals(3, ExpiryWork.due(prefs, p, now + 3 * day))
        ExpiryWork.markNotified(prefs, p, 3)
        assertNull(ExpiryWork.due(prefs, p, now + 4 * day))
        // The last day.
        assertEquals(1, ExpiryWork.due(prefs, p, now + 5 * day + hour))
        ExpiryWork.markNotified(prefs, p, 1)
        assertNull(ExpiryWork.due(prefs, p, now + 5 * day + 2 * hour))
        // Ended.
        assertEquals(0, ExpiryWork.due(prefs, p, now + 6 * day))
        ExpiryWork.markNotified(prefs, p, 0)
        assertNull(ExpiryWork.due(prefs, p, now + 8 * day))
    }

    @Test fun aSkippedStepIsNotToldLate() {
        val prefs = FakePrefs()
        val p = xtream(now + 6 * day)
        ExpiryWork.markNotified(prefs, p, 7)
        // The phone was off for days: straight to the step it is at now, never the old one.
        assertEquals(1, ExpiryWork.due(prefs, p, now + 5 * day + hour))
    }

    @Test fun aRenewalStartsAgainAndPlaylistsAreTheirOwn() {
        val prefs = FakePrefs()
        val p = xtream(now + 2 * day)
        assertEquals(3, ExpiryWork.due(prefs, p, now))
        ExpiryWork.markNotified(prefs, p, 3)
        // Renewed (a new end date), and near its end again: told again.
        val renewed = p.copy(expiresAt = now + 32 * day)
        assertNull(ExpiryWork.due(prefs, renewed, now))
        assertEquals(3, ExpiryWork.due(prefs, renewed, now + 30 * day))
        // Another playlist at the same step is told about too.
        assertEquals(3, ExpiryWork.due(prefs, xtream(now + 2 * day, id = 8), now))
    }

    @Test fun anEndLongAgoIsOldNews() {
        val prefs = FakePrefs()
        assertEquals(0, ExpiryWork.due(prefs, xtream(now - 3 * day), now))
        assertEquals(0, ExpiryWork.due(prefs, xtream(now - ExpiryWork.EXPIRED_NEWS_DAYS * day), now))
        assertNull(ExpiryWork.due(prefs, xtream(now - (ExpiryWork.EXPIRED_NEWS_DAYS + 2) * day), now))
    }
}
