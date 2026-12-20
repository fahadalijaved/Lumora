package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.PlaylistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Deleting the Stremio profile you were watching used to drop you into whichever IPTV playlist
 * happened to be oldest, because the fallback was simply `list.firstOrNull()`.
 */
class ActivePlaylistResolverTest {

    private fun iptv(id: Long, name: String = "IPTV $id") =
        PlaylistEntity(id = id, name = name, source = "http://host/list.m3u")

    private fun profile(id: Long, name: String = "Profile $id") =
        PlaylistEntity(id = id, name = name, source = PlaylistEntity.STREMIO_SOURCE + "/$id")

    private val all = listOf(iptv(1), iptv(2), profile(10), profile(11))

    @Test fun keepsTheStoredRowWhenItStillExists() {
        val got = ActivePlaylistResolver.resolve(all, storedId = 10, lastProfileId = 10, lastIptvId = 2, wasStremio = true)
        assertEquals(10L, got?.id)
    }

    @Test fun deletedProfileFallsBackToAnotherProfileNotAnIptvPlaylist() {
        val left = listOf(iptv(1), iptv(2), profile(11))
        val got = ActivePlaylistResolver.resolve(left, storedId = 10, lastProfileId = 10, lastIptvId = 2, wasStremio = true)
        assertEquals("must stay in Stremio", 11L, got?.id)
    }

    @Test fun deletedIptvPlaylistFallsBackToTheLastIptvOneNotAProfile() {
        val left = listOf(iptv(2), profile(10), profile(11))
        val got = ActivePlaylistResolver.resolve(left, storedId = 1, lastProfileId = 10, lastIptvId = 2, wasStremio = false)
        assertEquals("must stay in IPTV", 2L, got?.id)
    }

    @Test fun prefersTheLastChosenRowOfThatSource() {
        val left = listOf(profile(11), profile(12))
        val got = ActivePlaylistResolver.resolve(left, storedId = 10, lastProfileId = 12, lastIptvId = -1, wasStremio = true)
        assertEquals(12L, got?.id)
    }

    @Test fun fallsOutOfTheSourceOnlyWhenItIsEmpty() {
        val onlyIptv = listOf(iptv(1), iptv(2))
        val got = ActivePlaylistResolver.resolve(onlyIptv, storedId = 10, lastProfileId = 10, lastIptvId = -1, wasStremio = true)
        assertEquals("no profiles left at all: better something than nothing", 1L, got?.id)
    }

    @Test fun nullOnlyWhenThereAreNoPlaylists() {
        assertNull(ActivePlaylistResolver.resolve(emptyList(), 1, 1, 1, wasStremio = false))
    }

    @Test fun staleLastIdsAreIgnored() {
        val left = listOf(iptv(2), profile(11))
        // lastIptvId points at a playlist that is gone too.
        val got = ActivePlaylistResolver.resolve(left, storedId = 1, lastProfileId = 99, lastIptvId = 1, wasStremio = false)
        assertEquals(2L, got?.id)
    }
}
