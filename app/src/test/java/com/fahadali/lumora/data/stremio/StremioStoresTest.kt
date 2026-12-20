package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.FakePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The addon lists and remembered sources moving out of the default settings file (StremioStores). */
class StremioStoresTest {

    private fun storedAddons(url: String) =
        """[{"url":"$url","manifest":{"id":"org.test","version":"1.0.0","name":"Test","types":["movie"],"catalogs":[],"resources":[{"name":"stream"}]}}]"""

    @Test
    fun keysAreRecognised() {
        assertTrue(StremioStores.isAddonKey("stremio_addons_1"))
        assertTrue(StremioStores.isAddonKey("stremio_addons_hidden_12"))
        assertTrue(StremioStores.isAddonKey("stremio_addons_-1"))
        assertFalse("a small flag stays", StremioStores.isAddonKey("stremio_addons_dirty_1"))
        assertFalse("the settings row's key", StremioStores.isAddonKey("stremio_addons"))
        assertTrue(StremioStores.isStreamKey("stremio_stream_memory_3"))
        assertFalse(StremioStores.isStreamKey("stremio_stream_memory"))
        assertFalse(StremioStores.isAddonKey("stremio_auth_key_1"))
    }

    @Test
    fun migrationMovesTheBigKeysAndLeavesTheRest() {
        val old = FakePrefs()
        old.edit()
            .putString("stremio_addons_1", "A1").putString("stremio_addons_hidden_1", "H1")
            .putString("stremio_stream_memory_1", "M1").putBoolean("stremio_addons_dirty_1", true)
            .putLong("active_playlist", 4L).apply()
        val addons = FakePrefs()
        val streams = FakePrefs()

        assertEquals(3, StremioStores.migrate(old, addons, streams))

        assertEquals("A1", addons.getString("stremio_addons_1", null))
        assertEquals("H1", addons.getString("stremio_addons_hidden_1", null))
        assertEquals("M1", streams.getString("stremio_stream_memory_1", null))
        assertNull(old.getString("stremio_addons_1", null))
        assertNull(old.getString("stremio_addons_hidden_1", null))
        assertNull(old.getString("stremio_stream_memory_1", null))
        assertTrue("small values stay", old.getBoolean("stremio_addons_dirty_1", false))
        assertEquals(4L, old.getLong("active_playlist", -1))
        assertFalse("nothing in the wrong file", streams.contains("stremio_addons_1"))
        assertEquals("twice is harmless", 0, StremioStores.migrate(old, addons, streams))
    }

    @Test
    fun aNewerValueInTheNewFileWins() {
        val old = FakePrefs()
        old.edit().putString("stremio_addons_1", "stale").apply()
        val addons = FakePrefs()
        StremioStores.write(addons, "stremio_addons_1", "fresh")

        StremioStores.migrate(old, addons, FakePrefs())

        assertEquals("fresh", addons.getString("stremio_addons_1", null))
        assertNull("the stale copy is gone", old.getString("stremio_addons_1", null))
    }

    @Test
    fun readFallsBackToTheOldFileUntilTheMove() {
        val old = FakePrefs()
        old.edit().putString("stremio_stream_memory_2", "M").apply()
        val streams = FakePrefs()
        assertEquals("before the migration", "M", StremioStores.read(streams, old, "stremio_stream_memory_2"))
        StremioStores.write(streams, "stremio_stream_memory_2", "N")
        assertEquals("the new file first", "N", StremioStores.read(streams, old, "stremio_stream_memory_2"))
        assertNull(StremioStores.read(streams, old, "stremio_stream_memory_9"))
    }

    @Test
    fun forgetClearsOnlyThatProfile() {
        val addons = FakePrefs()
        addons.edit().putString("stremio_addons_1", "A").putString("stremio_addons_hidden_1", "H")
            .putString("stremio_addons_11", "B").apply()
        StremioStores.forget(listOf(addons), 1)
        assertFalse(addons.contains("stremio_addons_1"))
        assertFalse(addons.contains("stremio_addons_hidden_1"))
        assertEquals("B", addons.getString("stremio_addons_11", null))
    }

    @Test
    fun profilesForgetClearsTheMovedFilesToo() {
        val prefs = FakePrefs()
        val addons = FakePrefs()
        val streams = FakePrefs()
        prefs.edit().putString("stremio_addons_dirty_5", "x").apply()
        addons.edit().putString("stremio_addons_5", "A").apply()
        streams.edit().putString("stremio_stream_memory_5", "M").apply()
        StremioProfiles(prefs, listOf(addons, streams)).forget(5)
        assertFalse(prefs.contains("stremio_addons_dirty_5"))
        assertFalse(addons.contains("stremio_addons_5"))
        assertFalse(streams.contains("stremio_stream_memory_5"))
    }

    @Test
    fun repositoryReadsTheOldFileBeforeTheMoveAndWritesTheNewOne() {
        val prefs = FakePrefs()
        prefs.edit().putString("stremio_addons_1", storedAddons("https://a.test/manifest.json")).apply()
        val addons = FakePrefs()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = StremioRepository(OkHttpClient(), prefs, scope, profileId = 1, addonPrefs = addons, streamPrefs = FakePrefs())
        assertEquals("found in the old file", listOf("https://a.test/manifest.json"), repo.addons.value.map { it.manifestUrl })

        StremioStores.migrate(prefs, addons, FakePrefs())
        val again = StremioRepository(OkHttpClient(), prefs, scope, profileId = 1, addonPrefs = addons, streamPrefs = FakePrefs())
        assertEquals("and in the new one after the move", repo.addons.value, again.addons.value)

        assertTrue(again.remove(again.addons.value.first()))
        assertEquals("written to the new file", "[]", addons.getString("stremio_addons_1", null))
        assertNull("never back to the old one", prefs.getString("stremio_addons_1", null))
    }
}
