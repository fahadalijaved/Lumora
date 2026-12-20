package com.fahadali.lumora.data.moods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MoodOfTheMomentTest {

    private val zone = TimeZone.getTimeZone("Asia/Riyadh")

    /** 2026-10-[day] at [h]:[m] in [zone]. 23 Fri, 24 Sat, 25 Sun, 27 Tue. */
    private fun at(day: Int, h: Int, m: Int): Long = Calendar.getInstance(zone).apply {
        clear()
        set(2026, Calendar.OCTOBER, day, h, m, 0)
    }.timeInMillis

    private fun pick(day: Int, h: Int, m: Int, last: List<String> = emptyList()) =
        MoodOfTheMoment.pick(at(day, h, m), zone, last)

    private val tue = 27
    private val fri = 23
    private val sat = 24
    private val sun = 25

    @Test
    fun morningIsLaugh() {
        assertEquals(Mood.LAUGH, pick(tue, 5, 0))
        assertEquals(Mood.LAUGH, pick(tue, 11, 59))
        assertEquals(Mood.LAUGH, pick(sat, 5, 0, listOf("Thriller")))
    }

    @Test
    fun afternoonIsShortOrEpicAtTheWeekend() {
        assertEquals(Mood.SHORT, pick(tue, 12, 0))
        assertEquals(Mood.SHORT, pick(tue, 16, 59))
        assertEquals(Mood.SHORT, pick(fri, 12, 0))
        assertEquals(Mood.EPIC, pick(sat, 12, 0))
        assertEquals(Mood.EPIC, pick(sun, 16, 59))
    }

    @Test
    fun eveningFollowsTheDayThenTheLastTitle() {
        assertEquals(Mood.COSY, pick(tue, 17, 0))
        assertEquals(Mood.COSY, pick(tue, 20, 59))
        assertEquals(Mood.MIND_BENDING, pick(tue, 17, 0, listOf("Science Fiction")))
        assertEquals(Mood.LAUGH, pick(tue, 20, 59, listOf("Comedy")))
        assertEquals(Mood.TENSE, pick(tue, 18, 30, listOf("Crime", "Drama")))
        assertEquals(Mood.EPIC, pick(fri, 17, 0))
        assertEquals(Mood.EPIC, pick(sat, 20, 59, listOf("Thriller")))
        assertEquals(Mood.COSY, pick(sun, 17, 0, listOf("Thriller")))
    }

    @Test
    fun nightIsTenseShortOrCosy() {
        assertEquals(Mood.COSY, pick(tue, 21, 0))
        assertEquals(Mood.COSY, pick(tue, 22, 59))
        assertEquals(Mood.SHORT, pick(tue, 23, 0))
        assertEquals(Mood.SHORT, pick(tue, 4, 59))
        assertEquals(Mood.TENSE, pick(tue, 21, 0, listOf("Thriller")))
        assertEquals(Mood.TENSE, pick(tue, 23, 0, listOf("Crime")))
        assertEquals(Mood.TENSE, pick(tue, 4, 59, listOf("Thriller")))
        // Only a tense title keeps the night tense.
        assertEquals(Mood.COSY, pick(tue, 21, 0, listOf("Comedy")))
        assertEquals(Mood.SHORT, pick(sat, 23, 0, listOf("Adventure")))
    }

    @Test
    fun lastFinishedMapping() {
        assertEquals(Mood.TENSE, MoodOfTheMoment.ofGenres(listOf("Thriller")))
        assertEquals(Mood.TENSE, MoodOfTheMoment.ofGenres(listOf("Crime")))
        assertEquals(Mood.MIND_BENDING, MoodOfTheMoment.ofGenres(listOf("Sci-Fi")))
        assertEquals(Mood.MIND_BENDING, MoodOfTheMoment.ofGenres(listOf("Mystery")))
        assertEquals(Mood.LAUGH, MoodOfTheMoment.ofGenres(listOf("Comedy")))
        assertEquals(Mood.COSY, MoodOfTheMoment.ofGenres(listOf("Romance")))
        assertEquals(Mood.COSY, MoodOfTheMoment.ofGenres(listOf("Family")))
        assertEquals(Mood.COSY, MoodOfTheMoment.ofGenres(listOf("Animation")))
        assertEquals(Mood.EPIC, MoodOfTheMoment.ofGenres(listOf("Adventure")))
        assertEquals(Mood.EPIC, MoodOfTheMoment.ofGenres(listOf("Fantasy")))
        assertEquals(Mood.EPIC, MoodOfTheMoment.ofGenres(listOf("War & Politics")))
        // The table's order: Thriller / Crime before Comedy before Romance.
        assertEquals(Mood.TENSE, MoodOfTheMoment.ofGenres(listOf("Comedy", "Crime")))
        assertEquals(Mood.LAUGH, MoodOfTheMoment.ofGenres(listOf("Romance", "Comedy")))
        assertEquals(Mood.MIND_BENDING, MoodOfTheMoment.ofGenres(listOf("Sci-Fi & Fantasy")))
        assertNull(MoodOfTheMoment.ofGenres(listOf("Drama")))
        assertNull(MoodOfTheMoment.ofGenres(emptyList()))
    }
}
