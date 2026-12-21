package com.fahadali.lumora.ui.main

import com.fahadali.lumora.data.db.PlaylistEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The default launch question waits on Room, then either skips it, opens "Who's watching?", or
 * falls back to the chooser. A hang must never leave the splash with nothing to release it.
 */
class StartupSourceRulesTest {

    private fun iptv(id: Long) =
        PlaylistEntity(id = id, name = "IPTV $id", source = "http://host/list.m3u")

    private fun profile(id: Long) =
        PlaylistEntity(id = id, name = "Profile $id", source = PlaylistEntity.STREMIO_SOURCE + "/$id")

    private fun next(
        playlists: List<PlaylistEntity>?,
        activeId: Long,
        locked: Set<Long> = emptySet(),
        askProfile: Boolean = false,
    ) = StartupSourceRules.next(playlists, activeId, locked::contains, askProfile)

    // ── What comes up ──

    @Test fun aMissOrEmptyTableIsTheChooser() {
        assertEquals(StartupSourceRules.Next.CHOOSER, next(null, activeId = 1))
        assertEquals(StartupSourceRules.Next.CHOOSER, next(emptyList(), activeId = 1))
        assertEquals(StartupSourceRules.Next.CHOOSER, next(listOf(iptv(1), iptv(2)), activeId = 1))
        assertEquals("one row, but not the one stored as active", StartupSourceRules.Next.CHOOSER, next(listOf(iptv(2)), activeId = 1))
    }

    @Test fun oneActiveUnlockedSourceSkipsTheQuestion() {
        assertEquals(StartupSourceRules.Next.HOME, next(listOf(iptv(7)), activeId = 7))
        assertEquals(StartupSourceRules.Next.HOME, next(listOf(profile(3)), activeId = 3))
        assertEquals(
            "a PIN / ask-who's-watching only gates a Stremio row",
            StartupSourceRules.Next.HOME,
            next(listOf(iptv(7)), activeId = 7, locked = setOf(7), askProfile = true),
        )
    }

    @Test fun aLockedOrFamilyStremioRowOpensThePicker() {
        assertEquals(StartupSourceRules.Next.PROFILE_PICKER, next(listOf(profile(3)), activeId = 3, locked = setOf(3)))
        assertEquals(StartupSourceRules.Next.PROFILE_PICKER, next(listOf(profile(3)), activeId = 3, askProfile = true))
    }

    // ── The wait ──

    @Test fun twoSecondsIsTheSplashBudget() {
        assertEquals(2_000L, StartupSourceRules.WAIT_MS)
    }

    @Test fun aListAlreadyThereIsUsedAtOnce() = runBlocking {
        val raw = MutableStateFlow<List<PlaylistEntity>?>(listOf(iptv(1)))
        assertEquals(listOf(1L), StartupSourceRules.awaitPlaylists(raw, waitMs = 50)?.map { it.id })
    }

    @Test fun aLateNonNullListIsTaken() = runBlocking {
        val raw = MutableStateFlow<List<PlaylistEntity>?>(null)
        val job = async {
            StartupSourceRules.awaitPlaylists(raw, waitMs = 400)
        }
        delay(20)
        raw.value = listOf(profile(9))
        assertEquals(listOf(9L), job.await()?.map { it.id })
    }

    @Test fun aHangFallsBackToNullInsideTheBudget() = runBlocking {
        val started = System.nanoTime()
        val got = StartupSourceRules.awaitPlaylists(MutableStateFlow(null), waitMs = 80)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertNull("Room never answering: the chooser, not a stuck splash", got)
        assertTrue("gave up around the wait, not the 12s splash cap ($tookMs ms)", tookMs in 50..400)
        assertEquals(
            "the old first screen, not a splash with nothing to release it",
            StartupSourceRules.Next.CHOOSER,
            next(got, activeId = 1),
        )
    }

    @Test fun aThrowWhileOpeningRoomFallsBackToNull() = runBlocking {
        val raw = flow<List<PlaylistEntity>?> { error("Room failed to open") }
        assertNull(StartupSourceRules.awaitPlaylists(raw, waitMs = 200))
    }

    @Test fun aFlowThatEndsWithoutAListFallsBackToNull() = runBlocking {
        val raw = flow<List<PlaylistEntity>?> { emit(null) }
        assertNull(StartupSourceRules.awaitPlaylists(raw, waitMs = 200))
    }
}
