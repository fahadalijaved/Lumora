package com.fahadali.lumora.ui.library

import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.db.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class HistoryRulesTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    private fun at(iso: String, zone: ZoneId = utc): Long =
        ZonedDateTime.of(java.time.LocalDateTime.parse(iso), zone).toInstant().toEpochMilli()

    /** Wednesday 21 October 2026, noon. */
    private val now = at("2026-10-21T12:00:00")

    // ── Groups ──

    @Test fun thisWeekIsTheSevenDaysLabelledByWeekday() {
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-19T09:00:00"), now, utc, DayOfWeek.MONDAY))
        // Sunday the 18th reads "Sun": this week whatever day the locale's week starts on.
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-18T23:00:00"), now, utc, DayOfWeek.MONDAY))
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-18T23:00:00"), now, utc, DayOfWeek.SUNDAY))
        // A week ago reads as a date: this month.
        assertEquals(HistoryRules.Group.THIS_MONTH, HistoryRules.group(at("2026-10-14T23:00:00"), now, utc, DayOfWeek.MONDAY))
    }

    @Test fun yesterdayIsNeverEarlierOnASundayTheFirst() {
        // Sunday 1 November, a Sunday week: the week and the month both start today.
        val first = at("2026-11-01T12:00:00")
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-31T20:00:00"), first, utc, DayOfWeek.SUNDAY))
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-28T20:00:00"), first, utc, DayOfWeek.SUNDAY))
        assertEquals(HistoryRules.Group.EARLIER, HistoryRules.group(at("2026-10-25T08:00:00"), first, utc, DayOfWeek.SUNDAY))
    }

    @Test fun thisMonthThenEarlier() {
        assertEquals(HistoryRules.Group.THIS_MONTH, HistoryRules.group(at("2026-10-01T00:30:00"), now, utc, DayOfWeek.MONDAY))
        assertEquals(HistoryRules.Group.EARLIER, HistoryRules.group(at("2026-09-30T22:00:00"), now, utc, DayOfWeek.MONDAY))
        assertEquals(HistoryRules.Group.EARLIER, HistoryRules.group(at("2025-10-21T12:00:00"), now, utc, DayOfWeek.MONDAY))
    }

    @Test fun aWeekThatStartedLastMonthIsStillThisWeek() {
        // Thursday 1 October; the week began on Monday 28 September.
        val first = at("2026-10-01T10:00:00")
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-09-29T10:00:00"), first, utc, DayOfWeek.MONDAY))
        assertEquals(HistoryRules.Group.EARLIER, HistoryRules.group(at("2026-09-24T10:00:00"), first, utc, DayOfWeek.MONDAY))
    }

    @Test fun aClockSetBackIsThisWeekNotEarlier() {
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(at("2026-10-30T10:00:00"), now, utc, DayOfWeek.MONDAY))
    }

    @Test fun daysAreTheLocalCalendarsNotUtcs() {
        val riyadh = ZoneId.of("Asia/Riyadh")
        // 23:30 UTC on Wednesday the 14th is 02:30 on Thursday the 15th in Riyadh: within the
        // seven days there, a week ago in UTC.
        val t = at("2026-10-14T23:30:00")
        assertEquals(HistoryRules.Group.THIS_WEEK, HistoryRules.group(t, now, riyadh, DayOfWeek.MONDAY))
        assertEquals(HistoryRules.Group.THIS_MONTH, HistoryRules.group(t, now, utc, DayOfWeek.MONDAY))
    }

    // ── How a date reads ──

    @Test fun todayYesterdayWeekdayDateYear() {
        assertEquals(HistoryRules.Day.TODAY, HistoryRules.day(at("2026-10-21T00:10:00"), now, utc))
        assertEquals(HistoryRules.Day.YESTERDAY, HistoryRules.day(at("2026-10-20T23:59:00"), now, utc))
        assertEquals(HistoryRules.Day.WEEKDAY, HistoryRules.day(at("2026-10-15T08:00:00"), now, utc))
        // A week ago: the date, not a weekday that reads like this week's.
        assertEquals(HistoryRules.Day.DATE, HistoryRules.day(at("2026-10-14T08:00:00"), now, utc))
        assertEquals(HistoryRules.Day.DATE, HistoryRules.day(at("2026-01-02T08:00:00"), now, utc))
        assertEquals(HistoryRules.Day.DATE_WITH_YEAR, HistoryRules.day(at("2025-12-30T08:00:00"), now, utc))
        // Later today / a clock set back: today.
        assertEquals(HistoryRules.Day.TODAY, HistoryRules.day(at("2026-10-22T08:00:00"), now, utc))
    }

    // ── Search ──

    @Test fun searchIgnoresCaseAccentsHyphensAndArabicForms() {
        assertTrue(HistoryRules.matches("El Clásico", "clasico"))
        assertTrue(HistoryRules.matches("Spider-Man: No Way Home", "spider man"))
        assertTrue(HistoryRules.matches("Spider Man", "spiderman"))
        assertTrue(HistoryRules.matches("Ocean's Eleven", "oceans"))
        assertTrue(HistoryRules.matches("الأولى", "الاولى"))
        assertFalse(HistoryRules.matches("Superman", "spiderman"))
    }

    @Test fun aBlankSearchFindsEverythingPunctuationNothing() {
        assertTrue(HistoryRules.matches("Anything", ""))
        assertTrue(HistoryRules.matches("Anything", "   "))
        assertFalse(HistoryRules.matches("Anything", "--"))
    }

    private fun entry(key: String, name: String, at: Long, kind: String = Kind.MOVIE, ep: String? = null) =
        HistoryEntry(key, name, null, kind, ep, at)

    @Test fun groupsInPageOrderNewestFirstEmptyOnesLeftOut() {
        val entries = listOf(
            entry("old", "Old film", at("2026-08-01T10:00:00")),
            entry("mon", "Monday film", at("2026-10-19T10:00:00")),
            entry("tue", "The Bear", at("2026-10-20T10:00:00"), Kind.SERIES, "S2 · E8"),
            entry("oct", "October film", at("2026-10-05T10:00:00")),
        )
        val groups = HistoryRules.groups(entries, now, utc, DayOfWeek.MONDAY, "")
        assertEquals(
            listOf(HistoryRules.Group.THIS_WEEK, HistoryRules.Group.THIS_MONTH, HistoryRules.Group.EARLIER),
            groups.map { it.first },
        )
        assertEquals(listOf("tue", "mon"), groups[0].second.map { it.key })
        assertEquals(listOf("oct"), groups[1].second.map { it.key })
        assertEquals(listOf("old"), groups[2].second.map { it.key })

        val none = HistoryRules.groups(entries.filter { it.key != "oct" }, now, utc, DayOfWeek.MONDAY, "")
        assertEquals(listOf(HistoryRules.Group.THIS_WEEK, HistoryRules.Group.EARLIER), none.map { it.first })
    }

    @Test fun searchNarrowsTheGroups() {
        val entries = listOf(
            entry("a", "The Bear", at("2026-10-20T10:00:00"), Kind.SERIES, "S2 · E8"),
            entry("b", "Bearded Dragons", at("2026-08-20T10:00:00")),
            entry("c", "Heat", at("2026-10-19T10:00:00")),
        )
        val groups = HistoryRules.groups(entries, now, utc, DayOfWeek.MONDAY, "bear")
        assertEquals(listOf("a", "b"), groups.flatMap { g -> g.second.map { it.key } })
        assertTrue(HistoryRules.groups(entries, now, utc, DayOfWeek.MONDAY, "zzz").isEmpty())
    }

    // ── Opening an entry the playlist no longer lists ──

    @Test fun aStremioEntryOpensAsATransientRow() {
        val show = HistoryActions.transientRow(7, entry("stremio:series:tt0141842", "The Sopranos", 0, Kind.SERIES, "S6 · E21"))!!
        assertEquals("stremio:series:tt0141842", show.url)
        assertEquals(Kind.SERIES, show.kind)
        assertEquals(7L, show.playlistId)
        assertEquals("The Sopranos", show.name)
        val film = HistoryActions.transientRow(7, entry("stremio:movie:tt0133093", "The Matrix", 0))!!
        assertEquals(Kind.MOVIE, film.kind)
    }

    @Test fun anIptvEntryHasNoTransientRow() {
        assertNull(HistoryActions.transientRow(3, entry("http://provider.example/movie/u/p/123.mkv", "Film", 0)))
    }
}
