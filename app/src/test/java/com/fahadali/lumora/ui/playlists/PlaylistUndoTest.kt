package com.fahadali.lumora.ui.playlists

import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.PlaylistEntity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import com.fahadali.lumora.ui.main.ProfilePickerAsk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P49: a deleted playlist leaves the page at once and is only really deleted when its Undo has
 * gone by. These are the rules for what the page shows meanwhile and what is in use after.
 */
class PlaylistUndoTest {

    private fun m3u(id: Long, source: String = "http://host/$id.m3u") =
        PlaylistEntity(id = id, name = "List $id", source = source)

    private fun xtream(id: Long) =
        PlaylistEntity(id = id, name = "Xtream $id", source = "http://host:8080/", xtreamUser = "u", xtreamPass = "p")

    private fun profile(id: Long) =
        PlaylistEntity(id = id, name = "Profile $id", source = PlaylistEntity.STREMIO_SOURCE + "/$id")

    private val all = listOf(profile(10), m3u(1), xtream(2), m3u(3))

    @After fun clearPending() {
        PlaylistDeletes.pending.value.forEach { PlaylistDeletes.end(it) }
    }

    // ── What the page lists ──

    @Test fun listsOnlyIptvPlaylistsInTableOrder() {
        assertEquals(listOf(1L, 2L, 3L), PlaylistUndo.shown(all, emptySet()).map { it.id })
    }

    @Test fun aPendingDeleteIsLeftOutAtOnce() {
        assertEquals(listOf(1L, 3L), PlaylistUndo.shown(all, setOf(2L)).map { it.id })
    }

    @Test fun everythingPendingLeavesAnEmptyPage() {
        assertTrue(PlaylistUndo.shown(all, setOf(1L, 2L, 3L)).isEmpty())
    }

    // ── "In use" ──

    @Test fun theActiveOneIsInUse() {
        assertEquals(2L, PlaylistUndo.inUse(all, activeId = 2, pending = emptySet()))
    }

    @Test fun whileTheActiveOneWaitsToGoTheNextOneIsShownInUse() {
        assertEquals(1L, PlaylistUndo.inUse(all, activeId = 2, pending = setOf(2L)))
        assertEquals(2L, PlaylistUndo.inUse(all, activeId = 1, pending = setOf(1L)))
    }

    @Test fun aStremioProfileInUseLeavesNoIptvRowInUse() {
        assertNull(PlaylistUndo.inUse(all, activeId = 10, pending = emptySet()))
    }

    @Test fun noActiveRowOrAMissingOneMeansNoneInUse() {
        assertNull(PlaylistUndo.inUse(all, activeId = null, pending = emptySet()))
        assertNull(PlaylistUndo.inUse(all, activeId = 99, pending = emptySet()))
    }

    @Test fun theLastOneWaitingToGoLeavesNoneInUse() {
        val one = listOf(profile(10), m3u(1))
        assertNull(PlaylistUndo.inUse(one, activeId = 1, pending = setOf(1L)))
    }

    // ── What becomes active after the real delete ──

    @Test fun theNextIptvPlaylistTakesOverNeverAProfile() {
        assertEquals(2L, PlaylistUndo.nextActive(all, deleting = 1, pending = setOf(1L)))
    }

    @Test fun anotherPendingDeleteIsSkipped() {
        assertEquals(3L, PlaylistUndo.nextActive(all, deleting = 1, pending = setOf(1L, 2L)))
    }

    @Test fun noOtherIptvPlaylistLeavesTheSettingAlone() {
        // Null, never -1: -1 let the resolver fall into a Stremio profile.
        assertNull(PlaylistUndo.nextActive(listOf(profile(10), m3u(1)), deleting = 1, pending = setOf(1L)))
        assertNull(PlaylistUndo.nextActive(all, deleting = 1, pending = setOf(1L, 2L, 3L)))
    }

    // ── The pending set ──

    @Test fun beginMarksPendingOnceAndEndClearsIt() {
        val answer = PlaylistDeletes.begin(7)
        assertNotNull(answer)
        assertTrue(7L in PlaylistDeletes.pending.value)
        // A second Delete of the same row while it waits: no second job.
        assertNull(PlaylistDeletes.begin(7))
        PlaylistDeletes.end(7)
        assertFalse(7L in PlaylistDeletes.pending.value)
        // Waiting again after that is a new delete.
        assertNotNull(PlaylistDeletes.begin(7))
    }

    @Test fun twoDeletesWaitSideBySide() {
        PlaylistDeletes.begin(1)
        PlaylistDeletes.begin(3)
        assertEquals(setOf(1L, 3L), PlaylistDeletes.pending.value)
        PlaylistDeletes.end(1)
        assertEquals(setOf(3L), PlaylistDeletes.pending.value)
    }

    // ── The row's icon ──

    @Test fun eachKindHasItsIcon() {
        assertEquals(Icons.Rounded.AccountCircle, PlaylistUndo.iconFor(xtream(2)))
        assertEquals(Icons.Rounded.Link, PlaylistUndo.iconFor(m3u(1)))
        assertEquals(Icons.Rounded.FolderOpen, PlaylistUndo.iconFor(m3u(4, "content://com.android.providers/doc/4")))
        assertEquals(Icons.Rounded.FolderOpen, PlaylistUndo.iconFor(m3u(5, "file:///sdcard/list.m3u")))
        assertEquals(Icons.Rounded.FolderOpen, PlaylistUndo.iconFor(m3u(6, "/storage/emulated/0/list.m3u")))
    }

    // ── Settings' card asking for the chip's "Who's watching?" (the same batch, P48) ──

    @Test fun theCardsAskIsUsedOnceAndOnlyWhileFresh() {
        ProfilePickerAsk.take(now = 0L)
        assertFalse("nothing asked", ProfilePickerAsk.take(now = 1_000L))
        ProfilePickerAsk.asChip(now = 10_000L)
        assertTrue(ProfilePickerAsk.take(now = 11_000L))
        assertFalse("used up", ProfilePickerAsk.take(now = 11_001L))
        ProfilePickerAsk.asChip(now = 20_000L)
        assertFalse("too old", ProfilePickerAsk.take(now = 26_000L))
    }
}
