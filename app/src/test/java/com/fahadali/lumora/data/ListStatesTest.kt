package com.fahadali.lumora.data

import com.fahadali.lumora.data.ListStates.Companion.Played
import com.fahadali.lumora.data.ListStates.Marked
import com.fahadali.lumora.data.db.WatchProgressEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListStatesTest {
    private fun state(marked: Marked? = null, dropped: Boolean = false, played: Long? = null, ticks: Int = 0, whole: Boolean = false) =
        ListStates.state(marked, dropped, played, ticks, whole)

    @Test
    fun theyMoveByThemselves() {
        assertEquals(ListState.PLAN, state())
        assertEquals(ListState.WATCHING, state(played = 5))
        assertEquals(ListState.WATCHING, state(ticks = 3))
        assertEquals(ListState.DONE, state(ticks = 8, whole = true))
        // A new season is out: watched on.
        assertEquals(ListState.WATCHING, state(ticks = 8, whole = false))
        assertEquals(ListState.DROPPED, state(dropped = true, played = 5))
    }

    @Test
    fun oneSetByHandStaysUntilItIsWatchedOn() {
        val hold = Marked(ListState.HOLD, at = 100, ticks = 3)
        assertEquals(ListState.HOLD, state(hold, played = 90, ticks = 3))
        assertEquals(ListState.WATCHING, state(hold, played = 110, ticks = 3))
        assertEquals(ListState.WATCHING, state(hold, ticks = 4))
        assertEquals(ListState.DONE, state(hold, ticks = 4, whole = true))
        // To see again: a ticked film can be planned.
        assertEquals(ListState.PLAN, state(Marked(ListState.PLAN, 100, 1), ticks = 1, whole = true))
    }

    @Test
    fun aShowIsItsEpisodes() {
        val show = "stremio:series:tt0903747"
        assertEquals(mapOf(show to 2, "stremio:movie:tt1" to 1), ListStates.ticks(setOf("$show:1:1", "$show:1:2", "stremio:movie:tt1")))
        val played = Played(listOf(
            WatchProgressEntity(url = "$show:1:3", positionMs = 1, durationMs = 2, updatedAt = 7, playlistId = 1),
            WatchProgressEntity(url = "http://host/ep.mkv", positionMs = 1, durationMs = 2, updatedAt = 9, playlistId = 1, detailsChannelId = 42),
        ))
        assertEquals(7L, played.at(show, 0))
        assertEquals(9L, played.at("xtream-series", 42))
        assertNull(played.at("stremio:movie:tt1", 3))
    }

    @Test
    fun keptAsText() {
        val m = Marked(ListState.HOLD, 123, 4)
        assertEquals(m, ListStates.read(ListStates.write(m)))
        assertNull(ListStates.read("SOMETHING,1,2"))
        assertNull(ListStates.read(""))
    }
}
