package com.fahadali.lumora.tv

import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Going from programme to programme in the guide ([TvGuideRules]). */
class TvGuideRulesTest {
    private val m = 60_000L
    private fun p(from: Int, to: Int, title: String) = ProgrammeEntity(playlistId = 1, channelKey = "c", startMs = from * m, endMs = to * m, title = title)
    private val day = listOf(p(0, 60, "News"), p(60, 90, "Weather"), p(90, 210, "Film"), p(270, 300, "Late"))

    private fun go(t: Int, on: Boolean) = TvGuideRules.step(day, t * m, on, 10 * m, 600 * m)
    private fun title(t: Long) = TvGuideRules.at(day, t)?.title

    @Test
    fun rightIsTheNextProgrammeAndLeftTheOneBefore() {
        assertEquals("Weather", title(go(30, true)))
        assertEquals("Film", title(go(75, true)))
        assertEquals("Weather", title(go(100, false)))
        assertEquals("News", title(go(75, false)))
    }

    @Test
    fun nothingIsBeforeNow() = assertEquals("what is over can't be chosen", 10 * m, go(30, false))

    @Test
    fun aHoleIsCrossedInSteps() {
        val inHole = go(150, true)
        assertNull("after the film there is nothing for an hour", title(inHole))
        var t = inHole
        var steps = 0
        while (title(t) != "Late" && steps < 5) { t = TvGuideRules.step(day, t, true, 10 * m, 600 * m); steps++ }
        assertEquals("Late", title(t))
    }

    @Test
    fun aListWithoutAGuideMovesByTheHalfHour() = assertEquals(130 * m, TvGuideRules.step(emptyList(), 100 * m, true, 0, 600 * m))
}
