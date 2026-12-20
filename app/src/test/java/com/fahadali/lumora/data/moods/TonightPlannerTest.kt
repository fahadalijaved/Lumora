package com.fahadali.lumora.data.moods

import com.fahadali.lumora.data.moods.TonightPlanner.Episode
import com.fahadali.lumora.data.moods.TonightPlanner.FilmCandidate
import com.fahadali.lumora.data.moods.TonightPlanner.ShowCandidate
import com.fahadali.lumora.data.moods.TonightPlanner.Window
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TonightPlannerTest {

    private val london = TimeZone.getTimeZone("Europe/London")

    /** 2026-10-[day] at [h]:[m] in London. 23 Fri, 24 Sat, 25 Sun (clocks go back at 02:00), 27 Tue. */
    private fun at(day: Int, h: Int, m: Int, s: Int = 0): Long = Calendar.getInstance(london).apply {
        clear()
        set(2026, Calendar.OCTOBER, day, h, m, s)
    }.timeInMillis

    @Test
    fun beforeFivePmThereIsNoWindow() {
        assertNull(TonightPlanner.window(at(27, 16, 59), london, null))
        assertNull(TonightPlanner.window(at(27, 9, 0), london, null))
        assertNotNull(TonightPlanner.window(at(27, 17, 0), london, null))
    }

    @Test
    fun weeknightDefaultBedtime() {
        val w = TonightPlanner.window(at(27, 22, 10), london, null)!!
        // 80 minutes to 23:30, less 5.
        assertEquals(75, w.minutes)
        assertEquals(at(27, 17, 0), w.fromMs)
        assertEquals(at(27, 23, 10), w.toMs)
        assertEquals(at(27, 23, 30), w.bedtimeMs)
        assertEquals(16, TonightPlanner.window(at(27, 23, 9), london, null)!!.minutes)
    }

    @Test
    fun pastBedtimeIsNull() {
        assertNull(TonightPlanner.window(at(27, 23, 10), london, null))
        assertNull(TonightPlanner.window(at(27, 23, 45), london, null))
        assertNull(TonightPlanner.window(at(28, 0, 30), london, null))
    }

    @Test
    fun fridayNightDefaultIsHalfPastMidnight() {
        // 40 minutes to 00:30 on Saturday, less 5.
        assertEquals(35, TonightPlanner.window(at(23, 23, 50), london, null)!!.minutes)
        // Just after midnight it is still Friday night: shown until 00:10, with 25 minutes less 5 at 00:05.
        assertEquals(20, TonightPlanner.window(at(24, 0, 5), london, null)!!.minutes)
        assertNull(TonightPlanner.window(at(24, 0, 10), london, null))
        // Sunday night is a school night again.
        assertNull(TonightPlanner.window(at(25, 23, 15), london, null))
    }

    @Test
    fun ownBedtime() {
        // "01:00" is after midnight: 3 hours from 22:00, less 5.
        assertEquals(175, TonightPlanner.window(at(27, 22, 0), london, "01:00")!!.minutes)
        assertEquals(55, TonightPlanner.window(at(27, 22, 0), london, "23:00")!!.minutes)
        // Not a time: the default.
        assertEquals(85, TonightPlanner.window(at(27, 22, 0), london, "late")!!.minutes)
    }

    @Test
    fun dstNightHasItsRealLength() {
        // Saturday 24 at 23:00 BST (22:00 UTC) to Sunday 02:30 GMT (02:30 UTC): 4 h 30, less 5.
        val w = TonightPlanner.window(at(24, 23, 0), london, "02:30")!!
        assertEquals(265, w.minutes)
        assertEquals(270L * 60_000L, w.bedtimeMs - at(24, 23, 0))
        // The repeated hour: 01:30 BST (00:30 UTC) and 01:30 GMT (01:30 UTC).
        val firstPass = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, Calendar.OCTOBER, 25, 0, 30, 0) }.timeInMillis
        val secondPass = firstPass + 60 * 60_000L
        assertEquals(115, TonightPlanner.window(firstPass, london, "02:30")!!.minutes)
        assertEquals(55, TonightPlanner.window(secondPass, london, "02:30")!!.minutes)
        // Saturday's default (00:30 Sunday) is before the change.
        assertEquals(85, TonightPlanner.window(at(24, 23, 0), london, null)!!.minutes)
    }

    private fun show(vararg runtimes: Int?, series: Int? = null) = ShowCandidate(
        url = "stremio:series:tt1",
        title = "Severance",
        nextEpisodes = runtimes.mapIndexed { i, r -> Episode("S2 E${4 + i}", r, 2, 4 + i) },
        seriesRuntimeMin = series,
    )

    private fun w(minutes: Int) = Window(0L, 0L, minutes)

    @Test
    fun episodesThatFit() {
        val s = show(25, 25, 25, 25)
        assertEquals(3, TonightPlanner.plan(w(80), s, emptyList(), null)!!.show!!.episodes.size)
        assertEquals(75, TonightPlanner.plan(w(80), s, emptyList(), null)!!.show!!.minutes)
        assertEquals(2, TonightPlanner.plan(w(70), s, emptyList(), null)!!.show!!.episodes.size)
    }

    @Test
    fun nightlyLimitCapsTheEpisodes() {
        val s = show(25, 25, 25)
        assertEquals(1, TonightPlanner.plan(w(80), s, emptyList(), 1)!!.show!!.episodes.size)
        assertNull(TonightPlanner.plan(w(80), s, emptyList(), 0))
    }

    @Test
    fun unknownRuntimeIsFortyFive() {
        assertEquals(2, TonightPlanner.plan(w(100), show(null, null, null), emptyList(), null)!!.show!!.episodes.size)
        assertEquals(1, TonightPlanner.plan(w(80), show(null, null), emptyList(), null)!!.show!!.episodes.size)
        // The show's own runtime comes before the guess.
        assertEquals(3, TonightPlanner.plan(w(95), show(null, null, null, series = 30), emptyList(), null)!!.show!!.episodes.size)
    }

    private fun film(title: String, minutes: Int, started: Boolean = false, listed: Boolean = false, addedAt: Long = 0L) =
        FilmCandidate("stremio:movie:$title", title, minutes, started, listed, addedAt)

    @Test
    fun filmOrder() {
        val plain = film("Arrival", 100)
        val oldList = film("Old", 100, listed = true, addedAt = 1)
        val newList = film("New", 100, listed = true, addedAt = 5)
        val started = film("Started", 40, started = true)
        assertEquals("Started", TonightPlanner.plan(w(120), null, listOf(plain, oldList, newList, started), null)!!.film!!.film.title)
        assertEquals("New", TonightPlanner.plan(w(120), null, listOf(plain, oldList, newList), null)!!.film!!.film.title)
        assertEquals("Arrival", TonightPlanner.plan(w(120), null, listOf(plain, film("Other", 90)), null)!!.film!!.film.title)
        // A film fits in the minutes less 5.
        assertEquals("Arrival", TonightPlanner.plan(w(105), null, listOf(plain), null)!!.film!!.film.title)
        assertNull(TonightPlanner.plan(w(104), null, listOf(plain), null))
        // Too long ones are passed over for the next that fits.
        assertEquals("Started", TonightPlanner.plan(w(60), null, listOf(newList, started), null)!!.film!!.film.title)
    }

    @Test
    fun showAndFilmTogether() {
        val p = TonightPlanner.plan(w(120), show(50, 50), listOf(film("Arrival", 110)), null)!!
        assertEquals(2, p.show!!.episodes.size)
        assertEquals("Arrival", p.film!!.film.title)
        assertEquals(2, p.picks.size)
        assertEquals(120, p.minutes)
    }

    @Test
    fun somethingShortWhenNothingFits() {
        val p = TonightPlanner.plan(w(20), show(22, 22), listOf(film("Arrival", 110)), null)!!
        assertTrue(p.short)
        assertEquals(22, p.shortPick!!.minutes)
        assertEquals(1, p.picks.size)
        // Nothing of 25 minutes or less: no card.
        assertNull(TonightPlanner.plan(w(20), show(30), emptyList(), null))
        // The 45-minute guess is never short.
        assertNull(TonightPlanner.plan(w(20), show(null), emptyList(), null))
        // The nightly limit reached: nothing.
        assertNull(TonightPlanner.plan(w(20), show(22), emptyList(), 0))
    }

    @Test
    fun runtimeFormats() {
        assertEquals(109, TonightPlanner.runtimeMinutes("1h 49m"))
        assertEquals(109, TonightPlanner.runtimeMinutes("1h49"))
        assertEquals(109, TonightPlanner.runtimeMinutes("109 min"))
        assertEquals(109, TonightPlanner.runtimeMinutes("109min"))
        assertEquals(59, TonightPlanner.runtimeMinutes("59min"))
        assertEquals(109, TonightPlanner.runtimeMinutes("PT1H49M"))
        assertEquals(49, TonightPlanner.runtimeMinutes("PT49M"))
        assertEquals(49, TonightPlanner.runtimeMinutes("49"))
        assertEquals(120, TonightPlanner.runtimeMinutes("2h"))
        assertEquals(109, TonightPlanner.runtimeMinutes("01:49:00"))
        assertNull(TonightPlanner.runtimeMinutes(null))
        assertNull(TonightPlanner.runtimeMinutes(""))
        assertNull(TonightPlanner.runtimeMinutes("N/A"))
        assertNull(TonightPlanner.runtimeMinutes("0"))
    }

    @Test
    fun endsAtRoundsUpToTheMinute() {
        assertEquals(at(27, 22, 41), TonightPlanner.endsAt(at(27, 22, 10, 30), 30))
        assertEquals(at(27, 22, 40), TonightPlanner.endsAt(at(27, 22, 10), 30))
        assertEquals(at(27, 23, 1), TonightPlanner.endsAt(at(27, 22, 59, 1), 1))
    }
}
