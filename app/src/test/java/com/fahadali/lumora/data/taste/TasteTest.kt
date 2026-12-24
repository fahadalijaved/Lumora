package com.fahadali.lumora.data.taste

import com.fahadali.lumora.data.stremio.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_000 * day

    private fun title(id: String, vararg genres: String, type: String = "movie", rating: String? = "7.0", cast: List<String> = emptyList()) =
        MetaPreview(id, type, id, null, null, null, null, null, rating, genres.toList(), imdbId = id, cast = cast)

    private fun liked(name: String, vararg genres: String, series: Boolean = false, weight: Double = 1.0, people: List<String> = emptyList()) =
        Signal("k:$name", name, series, weight, genres.toList(), people)

    // ── What each thing says ──

    @Test fun finishingSaysMostAndFadesButNeverToNothing() {
        assertEquals(1.0, SignalRules.finished(now, now), 1e-9)
        assertEquals(0.5, SignalRules.finished(now - 120 * day, now), 1e-9)
        assertEquals(0.3, SignalRules.finished(now - 3000 * day, now), 1e-9)
    }

    @Test fun leavingATitleEarlyForWeeksIsADislikeButLastNightIsNot() {
        fun film(share: Double, days: Long) = SignalRules.watching((share * 100).toLong(), 100, now - days * day, now, series = false, firstEpisode = false)
        assertTrue("ten minutes in, a month ago", film(0.1, 30) < 0)
        assertTrue("ten minutes in, last night", film(0.1, 1) > 0)
        assertTrue("most of the way", film(0.8, 30) > 0)
        assertEquals("the middle, long ago: no verdict", 0.0, film(0.4, 30), 1e-9)
        assertTrue("a show they came back to", SignalRules.watching(5, 100, now - 30 * day, now, series = true, firstEpisode = false) > 0)
        assertTrue("a show left in its first episode", SignalRules.watching(5, 100, now - 30 * day, now, series = true, firstEpisode = true) < 0)
        assertTrue("the next episode lined up", SignalRules.watching(0, 0, now, now, series = true, firstEpisode = false) > 0)
    }

    // ── The taste ──

    @Test fun whatEveryoneWatchesSaysLessThanWhatTheyDo() {
        val t = Taste.of((1..6).map { liked("w$it", "Drama", "Western") })
        assertTrue("western over drama: ${t.genres}", t.genres.getValue("Western") > t.genres.getValue("Drama"))
        assertEquals("Western", t.topGenres(1).single())
    }

    @Test fun aDislikeCountsAgainst() {
        val love = (1..5).map { liked("c$it", "Comedy") }
        val with = Taste.of(love + (1..4).map { liked("h$it", "Horror", weight = -0.9) })
        assertTrue(with.genres.getValue("Horror") < 0)
        assertTrue(with.score(Candidate(title("tt1", "Comedy"))) > with.score(Candidate(title("tt2", "Horror"))))
    }

    @Test fun twoTitlesAreNotATaste() {
        assertFalse(Taste.of(listOf(liked("a", "Crime"), liked("b", "Crime"))).known)
        assertTrue(Taste.of((1..3).map { liked("$it", "Crime") }).known)
        assertFalse("nothing at all", Taste.of(emptyList()).known)
    }

    @Test fun spellingsOfAGenreAreOne() {
        assertEquals(setOf("Sci-Fi"), Taste.canon(listOf("Science Fiction", "Sci-Fi")))
        assertTrue(Taste.canon(listOf("Action & Adventure")).containsAll(listOf("Action", "Adventure")))
    }

    @Test fun aPersonIsSaidOnlyOnceTheyAreAFavourite() {
        val once = Taste.of(listOf(liked("a", "Drama", people = listOf("Denis Villeneuve")), liked("b", "Drama"), liked("c", "Drama")))
        val thrice = Taste.of((1..3).map { liked("v$it", "Sci-Fi", people = listOf("denis villeneuve")) })
        val film = Candidate(title("tt9", "Sci-Fi", cast = listOf("Denis Villeneuve")))
        assertTrue(once.reason(film) !is Reason.Person)
        assertEquals(Reason.Person("Denis Villeneuve"), thrice.reason(film))
        assertTrue(thrice.score(film) > thrice.score(Candidate(title("tt8", "Sci-Fi"))))
    }

    // ── The row ──

    @Test fun aTitleSeveralFavouritesPointToComesFirst() {
        val a = liked("A", "Crime"); val b = liked("B", "Crime"); val c = liked("C", "Crime")
        val both = title("tt1", "Crime"); val one = title("tt2", "Crime")
        val list = ForYouRank.candidates(listOf(a to listOf(one, both), b to listOf(both), c to listOf(both)), listOf(listOf(title("tt3", "Crime"))))
        assertEquals("one of each", 3, list.size)
        val row = ForYouRank.order(Taste.of(listOf(a, b, c)), list, day = 1, limit = 3)
        assertEquals("tt1", row.first().preview.id)
        assertTrue("it says which", row.first().reason is Reason.Seed)
        assertEquals("the one nobody points to is last", "tt3", row.last().preview.id)
    }

    @Test fun theRowIsNotTenOfTheSameThing() {
        val taste = Taste.of((1..4).map { liked("s$it", "Crime", series = it % 2 == 0) })
        val films = (1..12).map { title("m$it", "Crime", rating = "8.0") }
        val shows = (1..4).map { title("s$it", "Crime", type = "series", rating = "7.4") }
        val row = ForYouRank.order(taste, ForYouRank.candidates(emptyList(), listOf(films, shows)), day = 1, limit = 8)
        assertTrue("both kinds in the first five: ${row.map { it.preview.type }}", row.take(5).map { it.preview.type }.toSet().size == 2)
    }

    @Test fun tomorrowIsNotToday() {
        val taste = Taste.of((1..4).map { liked("x$it", "Drama") })
        val all = ForYouRank.candidates(emptyList(), listOf((1..40).map { title("t$it", "Drama") }))
        val today = ForYouRank.order(taste, all, day = 1, limit = 10).map { it.preview.id }
        assertEquals("the same all day", today, ForYouRank.order(taste, all, day = 1, limit = 10).map { it.preview.id })
        assertTrue(today != ForYouRank.order(taste, all, day = 2, limit = 10).map { it.preview.id })
    }

    @Test fun aRatingIsOneAnswerATitleNewestFirst() {
        var t = RatingLines.with(null, "a", Rating.LOVED, 3)
        t = RatingLines.with(t, "b", Rating.FINE, 3)
        t = RatingLines.with(t, "a", Rating.FINE, 3)
        assertEquals(listOf("a" to Rating.FINE, "b" to Rating.FINE), RatingLines.read(t).toList())
        assertEquals(listOf("b"), RatingLines.read(RatingLines.with(t, "a", null, 3)).keys.toList())
        for (k in listOf("c", "d", "e")) t = RatingLines.with(t, k, Rating.LOVED, 3)
        assertEquals(listOf("e", "d", "c"), RatingLines.read(t).keys.toList())
        assertEquals(emptyMap<String, Rating>(), RatingLines.read("junk\n\nX k"))
    }

    @Test fun lovedSaysMoreThanFinishedAndFineLess() {
        val now = 1_000_000_000_000L
        assertTrue(SignalRules.LOVED > SignalRules.finished(now, now))
        assertTrue(SignalRules.FINE < SignalRules.finished(now, now))
    }
}
