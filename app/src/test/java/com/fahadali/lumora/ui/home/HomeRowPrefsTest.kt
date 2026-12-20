package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.FakePrefs
import com.fahadali.lumora.ui.home.HomeRowPrefs.BLOCK_CATEGORIES
import com.fahadali.lumora.ui.home.HomeRowPrefs.BLOCK_LIVE
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowPrefsTest {

    /** A row as Home builds it: its key, and its block token (null: a fixed row). */
    private data class Row(val key: String, val block: String? = null)

    private fun cat(name: String) = Row("cat:movie:$name", BLOCK_CATEGORIES)
    private fun live(name: String) = Row("cat:live:$name", BLOCK_LIVE)

    private fun arranged(rows: List<Row>, order: List<String>) =
        HomeRowPrefs.apply(rows, order, { it.key }, { it.block }).map { it.key }

    private val home = listOf(
        Row("resume"), Row("fav"), Row("because:movie"), live("News"), cat("Popular"), cat("Featured"), cat("New"),
    )

    @Test fun noOrderKeepsThePageAsItIs() {
        assertSame(home, HomeRowPrefs.apply(home, emptyList(), { it.key }, { it.block }))
        // Nothing named is on the page: the same.
        assertSame(home, HomeRowPrefs.apply(home, listOf("gone", "@nothing"), { it.key }, { it.block }))
        assertEquals(listOf(Row("a")), HomeRowPrefs.apply(listOf(Row("a")), listOf("b", "a"), { it.key }, { it.block }))
    }

    @Test fun aMovedFixedRow() {
        // Continue watching dragged below My List.
        val order = listOf("fav", "resume", "because:movie", BLOCK_LIVE, BLOCK_CATEGORIES)
        assertEquals(
            listOf("fav", "resume", "because:movie", "cat:live:News", "cat:movie:Popular", "cat:movie:Featured", "cat:movie:New"),
            arranged(home, order),
        )
    }

    @Test fun aNewCatalogAppearsInsideItsBlock() {
        val order = listOf(BLOCK_CATEGORIES, "resume", "fav", "because:movie", BLOCK_LIVE)
        val withNew = home.toMutableList().apply { add(5, cat("Trending")) }
        assertEquals(
            listOf(
                "cat:movie:Popular", "cat:movie:Trending", "cat:movie:Featured", "cat:movie:New",
                "resume", "fav", "because:movie", "cat:live:News",
            ),
            arranged(withNew, order),
        )
    }

    @Test fun anEmptyRowComingBackKeepsItsDefaultPlace() {
        // Saved while Continue watching was empty (not on the page, so not in the order).
        val order = listOf("because:movie", "fav", BLOCK_CATEGORIES, BLOCK_LIVE)
        assertEquals(
            listOf("resume", "because:movie", "fav", "cat:movie:Popular", "cat:movie:Featured", "cat:movie:New", "cat:live:News"),
            arranged(home, order),
        )
        // A row that wasn't first comes back right after the row it follows by default.
        val rows = listOf(Row("resume"), Row("fav"), Row("top10"), cat("A"), cat("B"))
        assertEquals(
            listOf("fav", "top10", "resume", "cat:movie:A", "cat:movie:B"),
            arranged(rows, listOf("fav", "resume", BLOCK_CATEGORIES)),
        )
        // Rows the order doesn't name follow the row before them in a chain, in their own sequence.
        val chain = listOf(Row("resume"), Row("fav"), Row("x"), Row("y"), cat("A"))
        assertEquals(listOf("cat:movie:A", "resume", "fav", "x", "y"), arranged(chain, listOf(BLOCK_CATEGORIES, "resume")))
    }

    @Test fun aBlockMovesAsOne() {
        val order = listOf(BLOCK_CATEGORIES, BLOCK_LIVE, "resume", "fav", "because:movie")
        assertEquals(
            listOf("cat:movie:Popular", "cat:movie:Featured", "cat:movie:New", "cat:live:News", "resume", "fav", "because:movie"),
            arranged(home, order),
        )
        // A stray member joins its block at the block's place, in its own order.
        val stray = listOf(Row("resume"), cat("A"), Row("fav"), cat("B"))
        assertEquals(listOf("fav", "cat:movie:A", "cat:movie:B", "resume"), arranged(stray, listOf("fav", BLOCK_CATEGORIES, "resume")))
    }

    @Test fun unknownKeysAreIgnored() {
        // "cat:movie:Popular" is a block member, not a slot of its own: ignored too.
        val order = listOf("gone", "fav", "cat:movie:Popular", "resume", "@old", "because:movie", BLOCK_LIVE, BLOCK_CATEGORIES)
        assertEquals(
            listOf("fav", "resume", "because:movie", "cat:live:News", "cat:movie:Popular", "cat:movie:Featured", "cat:movie:New"),
            arranged(home, order),
        )
        // Without them, the same.
        assertEquals(arranged(home, order), arranged(home, order.filter { it !in setOf("gone", "@old", "cat:movie:Popular") }))
    }

    @Test fun applyTwiceIsTheSame() {
        val order = listOf(BLOCK_CATEGORIES, "because:movie")
        val once = HomeRowPrefs.apply(home, order, { it.key }, { it.block })
        assertEquals(
            listOf("resume", "fav", "cat:movie:Popular", "cat:movie:Featured", "cat:movie:New", "because:movie", "cat:live:News"),
            once.map { it.key },
        )
        // Fed back its own answer (Edit rows may be handed the page already arranged): no change.
        assertEquals(once, HomeRowPrefs.apply(once, order, { it.key }, { it.block }))
    }

    @Test fun visibleHidesKeysAndWholeBlocks() {
        val shown = HomeRowPrefs.visible(home, setOf("fav", BLOCK_LIVE), { it.key }, { it.block }).map { it.key }
        assertEquals(listOf("resume", "because:movie", "cat:movie:Popular", "cat:movie:Featured", "cat:movie:New"), shown)
        val one = HomeRowPrefs.visible(home, setOf("cat:movie:Featured"), { it.key }, { it.block }).map { it.key }
        assertFalse("cat:movie:Featured" in one)
        assertTrue("cat:movie:New" in one)
        assertSame(home, HomeRowPrefs.visible(home, emptySet(), { it.key }, { it.block }))
    }

    @Test fun mergeKeepsWhatIsNotListedNow() {
        // Continue watching is empty today, so Edit rows doesn't list it; the user drags the
        // categories to the top. Continue watching stays right after My List, where it was.
        val saved = listOf("fav", "resume", "because:movie", BLOCK_CATEGORIES)
        val shown = listOf(BLOCK_CATEGORIES, "fav", "because:movie")
        assertEquals(listOf(BLOCK_CATEGORIES, "fav", "resume", "because:movie"), HomeRowPrefs.mergeOrder(saved, shown))
        // First save: just what is listed.
        assertEquals(listOf("b", "a"), HomeRowPrefs.mergeOrder(emptyList(), listOf("b", "a", "b")))
        // Nothing listed: the saved order as it was.
        assertEquals(saved, HomeRowPrefs.mergeOrder(saved, emptyList()))
        // A name listed for the first time goes where the user put it.
        assertEquals(listOf("new", "fav", "resume"), HomeRowPrefs.mergeOrder(listOf("fav", "resume"), listOf("new", "fav", "resume")))
    }

    @Test fun orderIsKeptPerPlaylistAndPage() {
        val prefs = FakePrefs()
        assertTrue(HomeRowPrefs.order(prefs, 1, "home").isEmpty())
        HomeRowPrefs.setOrder(prefs, 1, "home", listOf("fav", "resume", BLOCK_CATEGORIES, "fav", ""))
        assertEquals(listOf("fav", "resume", BLOCK_CATEGORIES), HomeRowPrefs.order(prefs, 1, "home"))
        assertTrue(HomeRowPrefs.order(prefs, 1, "movie").isEmpty())
        assertTrue(HomeRowPrefs.order(prefs, 2, "home").isEmpty())
        // Names with odd characters survive the round trip (category keys can hold anything).
        HomeRowPrefs.setOrder(prefs, 1, "movie", listOf("cat:UK | Sports: Live", "top"))
        assertEquals(listOf("cat:UK | Sports: Live", "top"), HomeRowPrefs.order(prefs, 1, "movie"))
        assertEquals(listOf("fav", "resume", BLOCK_CATEGORIES), runBlocking { HomeRowPrefs.orderFlow(prefs, 1, "home").first() })
        HomeRowPrefs.clearOrder(prefs, 1, "home")
        assertTrue(HomeRowPrefs.order(prefs, 1, "home").isEmpty())
        assertEquals(listOf("cat:UK | Sports: Live", "top"), HomeRowPrefs.order(prefs, 1, "movie"))
        // An empty order is no order.
        HomeRowPrefs.setOrder(prefs, 1, "movie", emptyList())
        assertTrue(HomeRowPrefs.order(prefs, 1, "movie").isEmpty())
    }

    @Test fun posterRowsAreCleanByDefault() {
        // Fahad, 2026-10-25: "make clean poster rows the default"; the setting brings titles back.
        val prefs = FakePrefs()
        assertFalse(HomeRowPrefs.posterTitles(prefs))
        prefs.edit().putBoolean(HomeRowPrefs.KEY_POSTER_TITLES, true).apply()
        assertTrue(HomeRowPrefs.posterTitles(prefs))
        assertEquals("home_poster_titles", HomeRowPrefs.KEY_POSTER_TITLES)
    }
}
