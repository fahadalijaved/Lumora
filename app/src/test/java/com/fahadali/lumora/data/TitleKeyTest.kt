package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleKeyTest {

    @Test fun versionsOfOneFilmShareAKey() {
        val key = TitleKey.of("EN| Dune (2021)")
        assertEquals("dune|2021", key)
        assertEquals(key, TitleKey.of("4K| Dune (2021) HEVC"))
        assertEquals(key, TitleKey.of("NETFLIX| Dune (2021) [MULTI]"))
        assertEquals(key, TitleKey.of("[AR] Dune (2021) (Dubbed)"))
        assertEquals(key, TitleKey.of("Dune 4K (2021)"))
        assertEquals(key, TitleKey.of("|EN| DUNE (2021) - FHD"))
        assertEquals(key, TitleKey.of("Dune (2021) [EN/AR]"))
    }

    @Test fun anotherYearIsAnotherFilm() {
        assertNotEquals(TitleKey.of("Dune (2021)"), TitleKey.of("Dune (1984)"))
        assertEquals("dune|1984", TitleKey.of("Dune (1984)"))
    }

    @Test fun namesWithoutAYearOnlyGroupTogether() {
        assertEquals("dune", TitleKey.of("Dune"))
        assertEquals(TitleKey.of("Dune"), TitleKey.of("EN: Dune HD"))
        assertNotEquals(TitleKey.of("Dune"), TitleKey.of("Dune (2021)"))
        assertNotEquals(TitleKey.of("Dune"), TitleKey.of("Dune (1984)"))
    }

    @Test fun realTitlesKeepTheirWords() {
        assertEquals("the office", TitleKey.of("The Office"))
        assertNotEquals(TitleKey.of("The Office (US)"), TitleKey.of("The Office (UK)"))
        assertEquals("walle|2008", TitleKey.of("WALL-E (2008)"))
        assertEquals("mission impossible|1996", TitleKey.of("Mission: Impossible (1996)"))
        assertEquals("dual|2022", TitleKey.of("Dual (2022)"))
        assertEquals("4k", TitleKey.of("4K"))
    }

    @Test fun foldedLikeSearch() {
        assertEquals(TitleKey.of("Élite (2018)"), TitleKey.of("EN: ELITE (2018)"))
        assertEquals(TitleKey.of("AR: الأولى (2020)"), TitleKey.of("الاولى (2020)"))
    }

    @Test fun blankIsNull() {
        assertNull(TitleKey.of(""))
        assertNull(TitleKey.of("   "))
        assertNull(TitleKey.of("---"))
    }

    // ── group ──

    private var nextId = 1L
    private fun row(name: String, favorite: Boolean = false, position: Int = 0) =
        ChannelRow(
            ChannelEntity(
                id = nextId++, playlistId = 1, position = position, name = name, groupTitle = "Films",
                url = "http://x/movie/${nextId}.mkv", kind = Kind.MOVIE,
            ),
            favorite,
        )

    @Test fun groupsKeepTheSearchOrderAndPickTheBestFeed() {
        val sd = row("AR| Dune (2021)", position = 1)
        val uhd = row("EN| Dune (2021) 4K", position = 2)
        val en = row("EN| Dune (2021)", position = 3)
        val other = row("Dune (1984)", position = 4)
        val g = TitleKey.group(listOf(other, sd, uhd, en), emptyMap(), "en")
        assertEquals(2, g.size)
        assertSame(other, g[0].primary)
        assertTrue(g[0].versions.isEmpty())
        // English first, 4K before plain; the others after it, in that order.
        assertSame(uhd, g[1].primary)
        assertEquals(listOf(en, sd), g[1].versions)
    }

    @Test fun theVersionBeingWatchedOrInMyListWins() {
        val a = row("EN| Dune (2021) 4K")
        val b = row("AR| Dune (2021)", favorite = true)
        val c = row("FR| Dune (2021)")
        assertSame(b, TitleKey.group(listOf(a, b, c), emptyMap(), "en")[0].primary)
        val resumed = mapOf(c.channel.url to 200L, a.channel.url to 100L)
        val g = TitleKey.group(listOf(a, b, c), resumed, "en")[0]
        assertSame(c, g.primary)
        assertEquals(2, g.versions.size)
        assertTrue(c !in g.versions)
    }

    @Test fun aNameWithNoKeyIsItsOwnTitle() {
        val x = row("***")
        val y = row("***")
        assertEquals(2, TitleKey.group(listOf(x, y), emptyMap(), null).size)
    }
}
