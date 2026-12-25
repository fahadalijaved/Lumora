package com.fahadali.lumora.player

import com.fahadali.lumora.data.SkipSegments.Segment
import com.fahadali.lumora.data.SkipSegments.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterSkipsTest {
    private val min = 60_000L
    private fun ch(at: Long, name: String?) = Chapter(at, name)

    @Test fun anEpisodesOpeningAndEnding() {
        val s = ChapterSkips.of(listOf(ch(0, "Prologue"), ch(2 * min, "Opening"), ch(3 * min + 30_000, "Part A"), ch(21 * min, "Ending"), ch(22 * min + 30_000, "Preview")), 23 * min, movie = false)
        assertEquals(listOf(Segment(Type.INTRO, 2 * min, 3 * min + 30_000), Segment(Type.CREDITS, 21 * min, 22 * min + 30_000)), s)
    }

    @Test fun aSceneAfterTheEndingIsKept() {
        val s = ChapterSkips.of(listOf(ch(0, "OP 1"), ch(90_000, "Part A"), ch(20 * min, "ED"), ch(21 * min + 30_000, "Epilogue"), ch(23 * min, "Preview")), 23 * min + 30_000, movie = false)
        assertTrue(Segment(Type.POST_CREDITS, 21 * min + 30_000, 23 * min) in s)
        assertTrue("an opening right at the start", Segment(Type.INTRO, 0, 90_000) in s)
    }

    @Test fun aFilmsEndingIsItsStory() {
        val film = listOf(ch(0, "Opening"), ch(3 * min, "The Job"), ch(100 * min, "The Ending"), ch(105 * min, "Ending"))
        assertEquals(emptyList<Segment>(), ChapterSkips.of(film, 120 * min, movie = true))
        assertEquals(listOf(Segment(Type.CREDITS, 112 * min, 120 * min)), ChapterSkips.of(film + ch(112 * min, "End Credits"), 120 * min, movie = true))
    }

    @Test fun namesThatOnlySoundLikeIt() {
        val s = ChapterSkips.of(listOf(ch(0, "Opening Night"), ch(2 * min, "Operation"), ch(3 * min, "Edward"), ch(5 * min, "Intro"), ch(15 * min, "x")), 20 * min, movie = false)
        assertEquals("an 'Intro' of ten minutes is no intro", emptyList<Segment>(), s)
    }

    @Test fun theFilesOwnWinKindByKind() {
        val known = listOf(Segment(Type.INTRO, 1, 2), Segment(Type.CREDITS, 900, 1000), Segment(Type.POST_CREDITS, 950, 990))
        val own = listOf(Segment(Type.CREDITS, 800, 1000))
        assertEquals(listOf(Segment(Type.INTRO, 1, 2), Segment(Type.CREDITS, 800, 1000)), ChapterSkips.over(known, own))
        assertEquals(known, ChapterSkips.over(known, emptyList()))
    }
}
