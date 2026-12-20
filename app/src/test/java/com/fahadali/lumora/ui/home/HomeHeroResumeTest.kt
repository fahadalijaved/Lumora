package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.db.WatchProgressEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** W3-POLISH-A: a hero led by "Continue watching: X" never shows X again in the Continue watching row. */
class HomeHeroResumeTest {

    private fun resume(url: String, profile: Long = 1L) = HomeCard.Resume(WatchProgressEntity(url, 10L, 100L, playlistId = profile))

    private fun cw(vararg urls: String) = HomeRow(HomeRowsModel.ROW_RESUME, "Continue watching", RowStyle.WIDE, urls.map { resume(it) })

    private fun other() = HomeRow("topM", "Top 10 movies", RowStyle.RANKED, emptyList())

    @Test fun theHerosTitleLeavesTheRow() {
        val rows = listOf(cw("stremio:movie:tt1", "stremio:movie:tt2", "stremio:series:tt9:1:2"), other())
        val out = HomeRowsModel.withoutHeroResume(rows, "stremio:movie:tt1")
        assertEquals(listOf("stremio:movie:tt2", "stremio:series:tt9:1:2"), out[0].cards.map { (it as HomeCard.Resume).p.url })
        assertEquals("the other rows stay", "topM", out[1].key)
    }

    @Test fun noHeroResumeChangesNothing() {
        val rows = listOf(cw("a", "b"), other())
        assertSame(rows, HomeRowsModel.withoutHeroResume(rows, null))
        assertSame("a title not in the row", rows, HomeRowsModel.withoutHeroResume(rows, "z"))
    }

    @Test fun aRowLeftEmptyGoes() {
        val rows = listOf(cw("a"), other())
        val out = HomeRowsModel.withoutHeroResume(rows, "a")
        assertEquals(listOf("topM"), out.map { it.key })
    }

    @Test fun progressIsUntouched() {
        val rows = listOf(cw("a", "b"))
        val kept = (HomeRowsModel.withoutHeroResume(rows, "a")[0].cards.single() as HomeCard.Resume).p
        assertEquals(10L, kept.positionMs)
        assertEquals("its own profile's resume point", 1L, kept.playlistId)
    }
}
