package com.fahadali.lumora.data.stremio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plot-text side of More like this ([ContentRank]): words, stems, franchises and BM25. */
class ContentRankTest {

    @Test fun tokensKeepWhatAPlotIsAbout() {
        assertEquals(
            listOf("crew", "professional", "thief", "plan", "last", "job", "rob", "casino", "vault"),
            ContentRank.tokens("A crew of professional thieves plans one last job: robbing a casino vault."),
        )
        // Short words, pure numbers and punctuation go; case doesn't matter.
        assertEquals(listOf("agent", "matrix"), ContentRank.tokens("In 1999, 42 AGENTS of the Matrix..."))
        assertTrue(ContentRank.tokens(null).isEmpty())
        assertTrue(ContentRank.tokens("  ").isEmpty())
    }

    @Test fun stopWordsAndPlotBoilerplateGo() {
        // Every word here is a function word or synopsis boilerplate, in any of its forms.
        assertTrue(ContentRank.tokens("The film follows a young man who must find his way in the world").isEmpty())
        assertTrue(ContentRank.tokens("When their lives become one, she finds what becomes of the old years").isEmpty())
        assertEquals(listOf("heist"), ContentRank.tokens("The series takes a new season of the heist"))
    }

    @Test fun stemsMeetInOneForm() {
        assertEquals("thief", ContentRank.stem("thieves"))
        assertEquals("rob", ContentRank.stem("robbing"))
        assertEquals("rob", ContentRank.stem("robbed"))
        assertEquals("heist", ContentRank.stem("heists"))
        assertEquals("plan", ContentRank.stem("planning"))
        assertEquals("city", ContentRank.stem("cities"))
        // love, loves, loved, loving: one stem.
        assertEquals(setOf("lov"), listOf("love", "loves", "loved", "loving").map(ContentRank::stem).toSet())
        // Left alone: double l / s, "us" and "is" endings, words too short to cut.
        assertEquals("kill", ContentRank.stem("killing"))
        assertEquals("boss", ContentRank.stem("boss"))
        assertEquals("virus", ContentRank.stem("virus"))
        assertEquals("crisis", ContentRank.stem("crisis"))
        assertEquals("string", ContentRank.stem("string"))
        assertEquals("king", ContentRank.stem("king"))
    }

    @Test fun stemIsIdempotent() {
        val words = listOf(
            "thieves", "robbing", "heists", "families", "family", "lonely", "government", "darkness", "zombies",
            "zombie", "accomplices", "simultaneously", "planned", "hostages", "vegas", "detectives", "witness",
            "killers", "running", "stopped", "wedding", "agreed", "speed", "flies", "dies", "series",
        )
        for (w in words) {
            val once = ContentRank.stem(w)
            assertEquals("stem(stem($w))", once, ContentRank.stem(once))
        }
    }

    @Test fun franchiseStemsDropSubtitlesAndSequelMarkers() {
        assertEquals("john wick", ContentRank.franchiseStem("John Wick: Chapter 2"))
        assertEquals("john wick", ContentRank.franchiseStem("John Wick: Chapter 3 - Parabellum"))
        assertEquals("saw", ContentRank.franchiseStem("Saw III"))
        assertEquals("it", ContentRank.franchiseStem("It Chapter Two"))
        assertEquals("matrix reloaded", ContentRank.franchiseStem("The Matrix Reloaded"))
        assertEquals("dune", ContentRank.franchiseStem("Dune: Part Two"))
        assertEquals("toy story", ContentRank.franchiseStem("Toy Story 4"))
        assertEquals("rocky", ContentRank.franchiseStem("Rocky II"))
        // A name that is only a number keeps it.
        assertEquals("2012", ContentRank.franchiseStem("2012"))
        assertEquals("", ContentRank.franchiseStem("  "))
    }

    @Test fun sameFranchise() {
        assertTrue(ContentRank.sameFranchise("Saw III", "Saw"))
        assertTrue(ContentRank.sameFranchise("It Chapter Two", "It"))
        assertTrue(ContentRank.sameFranchise("Rocky Balboa", "Rocky"))
        assertTrue(ContentRank.sameFranchise("The Matrix", "The Matrix Reloaded"))
        assertTrue(ContentRank.sameFranchise("John Wick: Chapter 2", "John Wick"))
        assertTrue(ContentRank.sameFranchise("John Wick: Chapter 2", "John Wick: Chapter 3 - Parabellum"))
        assertFalse(ContentRank.sameFranchise("Up", "Upgrade"))
        assertFalse(ContentRank.sameFranchise("Saw", "Sawdust"))
        // Short names are only ever themselves (and their numbered sequels).
        assertFalse(ContentRank.sameFranchise("It", "It Follows"))
        assertFalse(ContentRank.sameFranchise("Heat", "Heathers"))
        assertFalse(ContentRank.sameFranchise("Inception", "Interstellar"))
        assertFalse(ContentRank.sameFranchise("", "Saw"))
        // A cut-off subtitle leaves a common word: equal to a name, never its first words.
        assertFalse(ContentRank.sameFranchise("Mission: Impossible - Dead Reckoning Part One", "The Mission"))
        assertFalse(ContentRank.sameFranchise("Mission: Impossible", "Mission to Mars"))
        assertFalse(ContentRank.sameFranchise("Alien: Romulus", "Alien Nation"))
        assertFalse(ContentRank.sameFranchise("The Mission", "Mission: Impossible - Fallout"))
        assertTrue(ContentRank.sameFranchise("Alien: Romulus", "Alien"))
        assertTrue(ContentRank.sameFranchise("John Wick: Chapter 4", "John Wick: Chapter 2"))
        assertTrue(ContentRank.sameFranchise("Rocky", "Rocky Balboa: The Last Round"))
    }

    @Test fun bm25RanksTheOnTopicDocumentFirst() {
        val docs = listOf(
            ContentRank.tokens("Danny Ocean and his ten accomplices plan to rob three Las Vegas casinos simultaneously."),
            ContentRank.tokens("A chef opens a small restaurant in Paris and falls for the critic who reviews it."),
            ContentRank.tokens("Astronauts travel through a wormhole near Saturn in search of a new home for humanity."),
            ContentRank.tokens("A getaway driver takes part in a heist doomed to fail."),
        )
        val seed = ContentRank.tokens("A crew of professional thieves plans one last job: robbing a casino vault in Las Vegas.")
        val bm = ContentRank.Bm25(docs + listOf(seed))
        val scores = docs.indices.map { bm.score(seed, it) }
        assertEquals(0, scores.indices.maxByOrNull { scores[it] })
        assertEquals(0.0, scores[1], 0.0)
        assertEquals(0.0, scores[2], 0.0)
        // Out of range or empty: nothing.
        assertEquals(0.0, bm.score(seed, 99), 0.0)
        assertEquals(0.0, ContentRank.Bm25(emptyList()).score(seed, 0), 0.0)
    }

    @Test fun bm25WeighsRareWordsMore() {
        // "vault" is in one document, "crew" in three: matching the rare word counts for more.
        val docs = listOf(
            listOf("crew", "ship"), listOf("crew", "storm"), listOf("crew", "island"), listOf("vault", "bank"),
        )
        val bm = ContentRank.Bm25(docs)
        assertTrue(bm.score(listOf("vault"), 3) > bm.score(listOf("crew"), 0))
    }
}
