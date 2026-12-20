package com.fahadali.lumora.data.moods

import com.fahadali.lumora.data.stremio.GenreCatalogs
import java.util.Calendar
import java.util.TimeZone

/**
 * The mood Home's mood row shows when nobody picked one (docs/DESIGN_IDENTITY.md "As built" G.3),
 * from the local time, the day and the last title finished. Pure: unit-tested in
 * MoodOfTheMomentTest.
 *
 * | local time | mood |
 * |---|---|
 * | 05:00-11:59 | Laugh |
 * | 12:00-16:59 | Epic on Saturday / Sunday, else Short & sweet |
 * | 17:00-20:59 | Epic on Friday / Saturday, Cosy on Sunday, else the last finished title's mood ([ofGenres]), else Cosy |
 * | 21:00-04:59 | Tense if the last finished title was tense; else Short & sweet from 23:00; else Cosy |
 */
object MoodOfTheMoment {

    fun pick(now: Long, zone: TimeZone, lastFinishedGenres: List<String>): Mood {
        val c = Calendar.getInstance(zone).apply { timeInMillis = now }
        val hour = c.get(Calendar.HOUR_OF_DAY)
        val day = c.get(Calendar.DAY_OF_WEEK)
        return when (hour) {
            in 5..11 -> Mood.LAUGH
            in 12..16 -> if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) Mood.EPIC else Mood.SHORT
            in 17..20 -> when (day) {
                Calendar.FRIDAY, Calendar.SATURDAY -> Mood.EPIC
                Calendar.SUNDAY -> Mood.COSY
                else -> ofGenres(lastFinishedGenres) ?: Mood.COSY
            }
            // 21:00-04:59.
            else -> when {
                ofGenres(lastFinishedGenres) == Mood.TENSE -> Mood.TENSE
                hour >= 23 || hour < 5 -> Mood.SHORT
                else -> Mood.COSY
            }
        }
    }

    /**
     * The mood of a finished title's [genres], the first rule that matches (alias spellings count:
     * "Science Fiction" is Sci-Fi): Thriller / Crime -> Tense, Sci-Fi / Mystery -> Mind-bending,
     * Comedy -> Laugh, Romance / Family / Animation -> Cosy, Adventure / Fantasy / War -> Epic.
     * Null: none of them (or nothing finished).
     */
    fun ofGenres(genres: List<String>): Mood? {
        if (genres.isEmpty()) return null
        for ((names, mood) in RULES) {
            if (names.any { GenreCatalogs.has(genres, it) }) return mood
        }
        return null
    }

    private val RULES: List<Pair<List<String>, Mood>> = listOf(
        listOf("Thriller", "Crime") to Mood.TENSE,
        listOf("Sci-Fi", "Mystery") to Mood.MIND_BENDING,
        listOf("Comedy") to Mood.LAUGH,
        listOf("Romance", "Family", "Animation") to Mood.COSY,
        listOf("Adventure", "Fantasy", "War") to Mood.EPIC,
    )
}
