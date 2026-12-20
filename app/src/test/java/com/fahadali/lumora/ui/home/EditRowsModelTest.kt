package com.fahadali.lumora.ui.home

import com.fahadali.lumora.ui.home.EditRowsModel.Source
import com.fahadali.lumora.ui.home.HomeRowPrefs.BLOCK_CATEGORIES
import com.fahadali.lumora.ui.home.HomeRowPrefs.BLOCK_LIVE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditRowsModelTest {

    private val sources = listOf(
        Source("resume", "Continue watching", null),
        Source("fav", "My List", null),
        Source("cat:live:News", "News", BLOCK_LIVE),
        Source("cat:movie:Popular", "Popular", BLOCK_CATEGORIES),
        Source("cat:series:Year", "Year", BLOCK_CATEGORIES),
    )

    private fun build(order: List<String> = emptyList(), hidden: Set<String> = emptySet(), query: String = "", live: List<String>? = null) =
        EditRowsModel.build(sources, order, hidden, query, "home", live)

    @Test fun slotsAreFixedRowsAndOneEntryPerBlock() {
        val v = build()
        assertEquals(listOf("resume", "fav", BLOCK_LIVE, BLOCK_CATEGORIES), v.slotOrder)
        assertEquals(listOf(false, false, true, true), v.slots.map { it.block })
        assertTrue(v.draggable)
        assertTrue(v.slots.first().isFirst && v.slots.last().isLast)
        // A card per block, in the Rows card's order; Home's categories order per kind they say.
        assertEquals(listOf(BLOCK_LIVE, BLOCK_CATEGORIES), v.blocks.map { it.token })
        assertEquals(listOf("live"), v.blocks[0].kinds)
        assertEquals(listOf("movie", "series"), v.blocks[1].kinds)
    }

    @Test fun theSavedOrderAndALiveDragOrder() {
        assertEquals(listOf(BLOCK_CATEGORIES, "resume", "fav", BLOCK_LIVE), build(order = listOf(BLOCK_CATEGORIES, "resume")).slotOrder)
        val live = listOf("fav", "resume", BLOCK_CATEGORIES, BLOCK_LIVE)
        assertEquals(live, build(live = live).slotOrder)
    }

    @Test fun aBlockIsHiddenAsOneOrRowByRow() {
        assertTrue(build(hidden = setOf(BLOCK_LIVE)).slots.first { it.id == BLOCK_LIVE }.hidden)
        assertTrue(build(hidden = setOf("cat:movie:Popular", "cat:series:Year")).slots.first { it.id == BLOCK_CATEGORIES }.hidden)
        val some = build(hidden = setOf("cat:movie:Popular")).slots.first { it.id == BLOCK_CATEGORIES }
        assertFalse(some.hidden)
        assertEquals(2, some.count)
        assertEquals(1, some.shown)
        // A hidden block's rows read as hidden too.
        assertTrue(build(hidden = setOf(BLOCK_LIVE)).blocks[0].members.all { it.hidden })
    }

    @Test fun hidingAndShowing() {
        val cats = build().slots.first { it.id == BLOCK_CATEGORIES }
        val hidden = EditRowsModel.slotHidden(emptySet(), cats, hide = true, sources)
        assertEquals(setOf(BLOCK_CATEGORIES, "cat:movie:Popular", "cat:series:Year"), hidden)
        assertEquals(emptySet<String>(), EditRowsModel.slotHidden(hidden, cats.copy(hidden = true), hide = false, sources))
        // Showing one row of a hidden block takes the block's own "hidden" off; the others stay off.
        val member = build(hidden = hidden).blocks[1].members.first()
        assertEquals(setOf("cat:series:Year"), EditRowsModel.memberHidden(hidden, member, hide = false))
        val resume = build().slots.first()
        assertEquals(setOf("resume"), EditRowsModel.slotHidden(emptySet(), resume, hide = true, sources))
    }

    @Test fun searchFiltersAndStopsDragging() {
        // (A block's slot is named by the page: here its first row's title, "Popular".)
        val v = build(query = "year")
        assertFalse(v.draggable)
        assertTrue(v.slots.isEmpty())
        assertEquals(listOf("Year"), v.blocks[1].members.map { it.title })
        // No "Order and pin categories" while searching.
        assertTrue(v.blocks.all { it.kinds.isEmpty() })
        assertTrue(build(query = "zzz").nothing)
    }

    @Test fun moves() {
        val order = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), EditRowsModel.moved(order, "a", 1))
        assertEquals(listOf("c", "a", "b"), EditRowsModel.moved(order, "c", -order.size))
        assertNull(EditRowsModel.moved(order, "a", -1))
        assertEquals(listOf("b", "c", "a"), EditRowsModel.movedOnto(order, "a", "c"))
        assertEquals(order, EditRowsModel.movedOnto(order, "a", "x"))
    }

    @Test fun sourcesFromTheExtras() {
        val s = EditRowsModel.readSources(listOf("a", "", "a", "b"), listOf("A", "x", "y", " "), listOf("", "", "", "@cats"))
        assertEquals(listOf(Source("a", "A", null), Source("b", "b", "@cats")), s)
    }

    @Test fun kindsOnTheMoviesTab() {
        assertEquals(listOf("movie"), EditRowsModel.kindsOf(BLOCK_CATEGORIES, sources, "movie"))
        // IPTV's "cat:<name>" says no kind: Movies.
        assertEquals(listOf("movie"), EditRowsModel.kindsOf(BLOCK_CATEGORIES, listOf(Source("cat:Sports", "Sports", BLOCK_CATEGORIES)), "home"))
    }
}
