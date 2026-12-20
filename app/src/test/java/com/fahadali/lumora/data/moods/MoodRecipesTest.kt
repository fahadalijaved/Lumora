package com.fahadali.lumora.data.moods

import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodRecipesTest {

    private val year = 2026

    private fun preview(
        genres: List<String>,
        rating: String? = "7.5",
        released: String? = "2015",
        type: String = Stremio.TYPE_MOVIE,
        poster: String? = "https://images.metahub.space/poster/medium/tt1/img",
        description: String? = null,
        id: String = "tt1",
    ) = MetaPreview(
        id = id, type = type, name = "Title", poster = poster, background = null, logo = null,
        description = description, releaseInfo = released, imdbRating = rating, genres = genres,
    )

    private fun score(m: Mood, p: MetaPreview, runtime: Int? = null, personal: Boolean = false) =
        MoodRecipes.score(MoodRecipes.of(m), p, runtime, year, personal)

    private val sicario = preview(listOf("Crime", "Drama", "Thriller"), rating = "7.6", released = "2015")
    private val paddington2 = preview(listOf("Family", "Comedy"), rating = "7.8", released = "2017")

    @Test
    fun sicarioIsTenseNotCosy() {
        // Thriller 1 + Crime 0.8, 0.6 x (7.6 - 6.6), from 1990 +0.2.
        assertEquals(2.6, score(Mood.TENSE, sicario)!!, 1e-9)
        assertNull(score(Mood.COSY, sicario))
        assertNull(score(Mood.LAUGH, sicario))
    }

    @Test
    fun paddingtonIsCosyAndLaughNotTense() {
        assertNotNull(score(Mood.COSY, paddington2))
        assertNotNull(score(Mood.LAUGH, paddington2))
        assertNull(score(Mood.TENSE, paddington2))
        // Cosy: Family 1 + Comedy 0.8, 0.6 x (7.8 - 6.4).
        assertEquals(1.8 + 0.6 * 1.4, score(Mood.COSY, paddington2)!!, 1e-9)
    }

    @Test
    fun eachMoodsIncludeAvoidAndFloor() {
        // Tense: Comedy is avoided unless it is also Crime.
        assertNull(score(Mood.TENSE, preview(listOf("Comedy", "Thriller"))))
        assertNotNull(score(Mood.TENSE, preview(listOf("Comedy", "Crime"))))
        assertNull(score(Mood.TENSE, preview(listOf("Animation", "Thriller"))))
        assertNull(score(Mood.TENSE, preview(listOf("Thriller"), rating = "6.5")))
        // Cosy avoids the dark genres.
        assertNull(score(Mood.COSY, preview(listOf("Romance", "War"))))
        assertNull(score(Mood.COSY, preview(listOf("Family", "Horror"))))
        assertNull(score(Mood.COSY, preview(listOf("Family"), rating = "6.3")))
        // Mind-bending: no Family, floor 7.0.
        assertNotNull(score(Mood.MIND_BENDING, preview(listOf("Sci-Fi", "Mystery"))))
        assertNull(score(Mood.MIND_BENDING, preview(listOf("Sci-Fi", "Family"))))
        assertNull(score(Mood.MIND_BENDING, preview(listOf("Sci-Fi"), rating = "6.9")))
        // Laugh: Comedy required.
        assertNull(score(Mood.LAUGH, preview(listOf("Animation"))))
        assertNotNull(score(Mood.LAUGH, preview(listOf("Animation", "Comedy"))))
        assertNull(score(Mood.LAUGH, preview(listOf("Comedy", "Horror"))))
        assertNull(score(Mood.LAUGH, preview(listOf("Comedy", "Documentary"))))
        // Epic: films need two of its genres; no documentaries.
        assertNull(score(Mood.EPIC, preview(listOf("Adventure"))))
        assertNotNull(score(Mood.EPIC, preview(listOf("Adventure", "Fantasy"))))
        assertNotNull(score(Mood.EPIC, preview(listOf("Adventure"), type = Stremio.TYPE_SERIES)))
        assertNull(score(Mood.EPIC, preview(listOf("History", "War", "Documentary"))))
        assertNull(score(Mood.EPIC, preview(listOf("Adventure", "Fantasy"), rating = "6.9")))
        // Short & sweet: no horror, no war.
        assertNotNull(score(Mood.SHORT, preview(listOf("Comedy"))))
        assertNull(score(Mood.SHORT, preview(listOf("Comedy", "Horror"))))
    }

    @Test
    fun epicComedyOnlyWithTwoEpicGenres() {
        assertNull(score(Mood.EPIC, preview(listOf("Adventure", "Comedy"), type = Stremio.TYPE_SERIES)))
        assertNotNull(score(Mood.EPIC, preview(listOf("Action", "Adventure", "Comedy"))))
    }

    @Test
    fun epicNeedsTheSixtiesOn() {
        assertNull(score(Mood.EPIC, preview(listOf("Adventure", "History"), released = "1959")))
        assertNotNull(score(Mood.EPIC, preview(listOf("Adventure", "History"), released = "1962")))
    }

    @Test
    fun aliasSpellingsCount() {
        assertNotNull(score(Mood.MIND_BENDING, preview(listOf("Science Fiction", "Mystery"))))
        val sciFiFantasy = preview(listOf("Sci-Fi & Fantasy"), type = Stremio.TYPE_SERIES, rating = "8.0")
        // Sci-Fi 1, 0.6 x 1.0, from 1980.
        assertEquals(1.0 + 0.6 + 0.2, score(Mood.MIND_BENDING, sciFiFantasy)!!, 1e-9)
        // "Action & Adventure" is both: Adventure 1 + Action 0.6.
        val actionAdventure = preview(listOf("Action & Adventure"), type = Stremio.TYPE_SERIES, rating = "8.0")
        assertEquals(1.6 + 0.6, score(Mood.EPIC, actionAdventure)!!, 1e-9)
        assertNotNull(score(Mood.EPIC, preview(listOf("War & Politics"), type = Stremio.TYPE_SERIES)))
        assertNull(score(Mood.COSY, preview(listOf("Comedy", "War & Politics"), type = Stremio.TYPE_SERIES)))
    }

    @Test
    fun scoreCaps() {
        // Genres 1 + 0.8 + 0.7 + 0.6 capped at 2; rating 0.6 x 3.3 capped at 1.8; runtime 0.4; year 0.2; personal 1.2.
        val p = preview(listOf("Thriller", "Crime", "Mystery", "Horror"), rating = "9.9", released = "2010")
        assertEquals(2.0 + 1.8 + 0.4 + 0.2 + 1.2, score(Mood.TENSE, p, runtime = 120, personal = true)!!, 1e-9)
        assertEquals(2.0 + 1.8 + 0.2, score(Mood.TENSE, p)!!, 1e-9)
    }

    @Test
    fun unknownRatingCountsUnderTheFloor() {
        // Thriller alone: 1 - 0.18 = 0.82 is under 1.0; the year's 0.2 lifts it over.
        assertNull(score(Mood.TENSE, preview(listOf("Thriller"), rating = null, released = null)))
        assertEquals(1.0 - 0.18 + 0.2, score(Mood.TENSE, preview(listOf("Thriller"), rating = null))!!, 1e-9)
        assertNotNull(score(Mood.TENSE, preview(listOf("Thriller", "Crime"), rating = "N/A", released = null)))
    }

    @Test
    fun runtimeRules() {
        val shortFilm = preview(listOf("Comedy"), rating = "7.5")
        val base = score(Mood.SHORT, shortFilm)!!
        assertEquals(base + 0.4, score(Mood.SHORT, shortFilm, runtime = 95)!!, 1e-9)
        assertNull(score(Mood.SHORT, shortFilm, runtime = 120))
        val sitcom = preview(listOf("Comedy"), type = Stremio.TYPE_SERIES)
        assertNotNull(score(Mood.SHORT, sitcom, runtime = 22))
        assertNull(score(Mood.SHORT, sitcom, runtime = 45))
        // Epic: long films +0.8; Tense: 90-140 +0.4, outside it no bonus but still in.
        val epic = preview(listOf("Adventure", "War"))
        assertEquals(score(Mood.EPIC, epic)!! + 0.8, score(Mood.EPIC, epic, runtime = 165)!!, 1e-9)
        assertEquals(score(Mood.TENSE, sicario)!!, score(Mood.TENSE, sicario, runtime = 160)!!, 1e-9)
    }

    @Test
    fun plotWordsForMindBending() {
        val plain = preview(listOf("Sci-Fi"), description = "A family drama on a farm.")
        val dream = preview(listOf("Sci-Fi"), description = "A thief who steals secrets through DREAMS.")
        assertEquals(score(Mood.MIND_BENDING, plain)!! + 0.6, score(Mood.MIND_BENDING, dream)!!, 1e-9)
        // Whole words only.
        assertTrue(!MoodRecipes.mentions("A timeless classic", listOf("time")))
        assertTrue(MoodRecipes.mentions("Stuck in a time loop", listOf("loop")))
    }

    @Test
    fun noPosterOrNotOutYetIsLeftOut() {
        assertNull(score(Mood.TENSE, sicario.copy(poster = null)))
        assertNull(score(Mood.TENSE, sicario.copy(releaseInfo = "2027")))
        assertNull(score(Mood.TENSE, preview(listOf("Drama"))))
    }

    @Test
    fun recipesAreTheTable() {
        assertEquals(listOf("Thriller", "Crime", "Mystery", "Horror"), MoodRecipes.of(Mood.TENSE).genres)
        assertEquals(listOf("Comedy", "Romance", "Family", "Animation"), MoodRecipes.of(Mood.COSY).genres)
        assertEquals(listOf("Sci-Fi", "Mystery", "Thriller"), MoodRecipes.of(Mood.MIND_BENDING).genres)
        assertEquals(listOf("Comedy", "Animation"), MoodRecipes.of(Mood.LAUGH).genres)
        assertEquals(listOf("Adventure", "Fantasy", "War", "History", "Action"), MoodRecipes.of(Mood.EPIC).genres)
        assertEquals(listOf("Comedy", "Animation", "Family", "Documentary"), MoodRecipes.of(Mood.SHORT).genres)
        assertEquals(6.6, MoodRecipes.of(Mood.TENSE).floor, 0.0)
        assertEquals(6.4, MoodRecipes.of(Mood.COSY).floor, 0.0)
        assertEquals(7.0, MoodRecipes.of(Mood.MIND_BENDING).floor, 0.0)
        assertEquals(6.2, MoodRecipes.of(Mood.LAUGH).floor, 0.0)
        assertEquals(7.0, MoodRecipes.of(Mood.EPIC).floor, 0.0)
        assertEquals(6.5, MoodRecipes.of(Mood.SHORT).floor, 0.0)
    }

    @Test
    fun moodKeysAndSeeds() {
        assertEquals(listOf("tense", "cosy", "mind", "laugh", "epic", "short"), Mood.entries.map { it.key })
        assertEquals(0xFF8E2430.toInt(), Mood.TENSE.seed)
        assertEquals(Mood.MIND_BENDING, Mood.of("mind"))
        assertNull(Mood.of("sad"))
        // The chip's white label reads on both ends of its gradient (B.4: 4.5:1).
        for (m in Mood.entries) {
            val art = m.palette().art
            assertTrue("${m.key} deep", com.fahadali.lumora.ui.lumen.Contrast.ratio(0xFFFFFFFF.toInt(), art.deep) >= 4.5)
            assertTrue("${m.key} accent", com.fahadali.lumora.ui.lumen.Contrast.ratio(0xFFFFFFFF.toInt(), art.accent) >= 4.5)
        }
    }
}
