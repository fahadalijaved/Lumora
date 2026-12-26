package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvReminderRulesTest {
    private val m = 60_000L
    private fun at(min: Int, title: String = "Show $min") = TvReminderRules.write(7, "http://a/b?c=1", min * m, title)

    @Test fun oneMinuteBeforeAndNotSooner() {
        val all = setOf(at(100), at(200))
        assertNull(TvReminderRules.due(all, 98 * m).first)
        val due = TvReminderRules.due(all, 99 * m).first!!
        assertEquals(listOf("Show 100", "http://a/b?c=1", 7L), listOf(due.title, due.url, due.playlistId))
    }

    @Test fun theTvWasOff() {
        assertEquals("a moment late is still said", "Show 100", TvReminderRules.due(setOf(at(100)), 110 * m).first!!.title)
        val (due, gone) = TvReminderRules.due(setOf(at(100), "nonsense"), 120 * m)
        assertNull(due)
        assertEquals(setOf(at(100), "nonsense"), gone)
    }

    @Test fun theEarliestFirst() = assertEquals("Show 100", TvReminderRules.due(setOf(at(101), at(100)), 101 * m).first!!.title)
}
