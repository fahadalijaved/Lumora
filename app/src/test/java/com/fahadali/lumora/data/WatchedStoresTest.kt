package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Watched ticks per profile: a Stremio title has the same key in every profile, so one person
 * finishing a film ticked it for everyone. IPTV urls stay shared (they belong to one playlist).
 */
class WatchedStoresTest {
    private val files = HashMap<String, FakePrefs>()
    private fun stores() = WatchedStores { name -> files.getOrPut(name) { FakePrefs() } }

    private val film = "stremio:movie:tt0111161"
    private val episode = "stremio:series:tt0944947:1:3"
    private val channelFilm = "http://provider.example/movie/u/p/42.mkv"

    @Test fun aStremioTickIsOnlyThatProfiles() {
        val s = stores()
        s.forProfile(1).set(film, true)

        assertTrue(s.forProfile(1).isWatched(film))
        assertFalse("another profile is another person", s.forProfile(2).isWatched(film))
        assertFalse(film in s.forProfile(2).keys.value)
    }

    @Test fun iptvTicksAreSharedAndKeptAcrossRuns() {
        stores().forProfile(1).setAll(listOf(channelFilm, episode), true)

        val again = stores()
        assertTrue("an IPTV url is one playlist's: every store shows it", again.forProfile(7).isWatched(channelFilm))
        assertTrue("kept in profile 1's own file", again.forProfile(1).isWatched(episode))
        assertFalse(again.forProfile(7).isWatched(episode))
    }

    @Test fun theTicksFromBeforeProfilesGoToEveryProfileThatExistsOnce() {
        // What an older version left: one shared set for everyone.
        files.getOrPut("watched") { FakePrefs() }.edit().putStringSet("keys", setOf(film, channelFilm)).apply()
        val s = stores()
        assertTrue("before the move, as before: shared", s.forProfile(2).isWatched(film))

        s.adoptLegacy(listOf(1, 2))

        assertTrue(s.forProfile(1).isWatched(film))
        assertTrue(s.forProfile(2).isWatched(film))
        assertTrue(s.forProfile(2).isWatched(channelFilm))
        assertFalse("a profile made later starts with none", s.forProfile(3).isWatched(film))
        // Unticking it in one profile leaves the other's.
        s.forProfile(1).set(film, false)
        assertFalse(s.forProfile(1).isWatched(film))
        assertTrue(s.forProfile(2).isWatched(film))
        // Once only: a second run changes nothing (profile 3 doesn't get the old ticks now).
        stores().adoptLegacy(listOf(3))
        assertFalse(stores().forProfile(3).isWatched(film))
        assertTrue(stores().forProfile(2).isWatched(film))
    }

    @Test fun everyChangeMovesTheVersion() {
        val s = stores()
        val before = s.version.value
        s.forProfile(1).set(film, true)
        s.forProfile(1).set(film, true) // no change
        s.forProfile(2).set(channelFilm, true)
        assertEquals(before + 2, s.version.value)
        assertTrue("the other profile's store saw the shared tick", channelFilm in s.forProfile(1).keys.value)
    }
}
