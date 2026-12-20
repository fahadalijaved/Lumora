package com.fahadali.lumora.tv.player

import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TvPanelRulesTest {

    // ── liveOrder (the player's Sources filling in, T48) ──

    @Test
    fun rowsAboveTheFocusedOneKeepTheirPlaceAndNewOnesGoBelow() {
        val shown = listOf("a", "b", "c", "d")
        // A better source "x" arrives and ranks first; "c" is focused.
        val incoming = listOf("x", "d", "a", "c", "b")
        assertEquals(listOf("a", "b", "c", "x", "d"), TvPanelRules.liveOrder(shown, "c", incoming))
    }

    @Test
    fun theFocusedRowKeepsItsIndexWhenNothingAboveItWent() {
        val shown = listOf("a", "b", "c")
        val out = TvPanelRules.liveOrder(shown, "b", listOf("z", "y", "c", "b", "a"))
        assertEquals(1, out.indexOf("b"))
        assertEquals(listOf("a", "b", "z", "y", "c"), out)
    }

    @Test
    fun aRowAboveThatWentLetsTheFocusedOneMoveUpByOne() {
        val shown = listOf("a", "b", "c")
        assertEquals(listOf("a", "c", "b2"), TvPanelRules.liveOrder(shown, "c", listOf("b2", "c", "a")))
    }

    @Test
    fun withNothingFocusedTheNewOrderIsTakenAsItIs() {
        val incoming = listOf("x", "a", "b")
        assertEquals(incoming, TvPanelRules.liveOrder(listOf("a", "b"), null, incoming))
    }

    @Test
    fun aFocusedRowThatIsGoneMeansTheNewOrder() {
        val incoming = listOf("b", "a")
        assertEquals(incoming, TvPanelRules.liveOrder(listOf("a", "b", "c"), "c", incoming))
    }

    @Test
    fun theFirstRowsAndRepeatedKeys() {
        assertEquals(listOf("a", "b"), TvPanelRules.liveOrder(emptyList(), null, listOf("a", "b", "a")))
        assertEquals(listOf("a", "b", "c"), TvPanelRules.liveOrder(listOf("a", "b"), "b", listOf("c", "b", "b", "a")))
        assertEquals(emptyList<String>(), TvPanelRules.liveOrder(listOf("a"), "a", emptyList()))
    }

    @Test
    fun theTopRowFocusedFreezesNothingAboveIt() {
        assertEquals(listOf("a", "x", "b"), TvPanelRules.liveOrder(listOf("a", "b"), "a", listOf("x", "a", "b")))
    }

    // ── byLanguage (addon subtitles, T45) ──

    private data class Sub(val lang: String?, val url: String)

    private val names = mapOf("en" to "English", "fr" to "French", "ar" to "Arabic", "de" to "German", "pob" to "Portuguese (Brazil)")
    private fun name(code: String) = names[code.lowercase()] ?: code.uppercase()

    @Test
    fun yourLanguageComesFirstWhateverItsCodeStyle() {
        val subs = listOf(
            Sub("fr", "1"), Sub("eng", "2"), Sub("ar", "3"), Sub("en", "4"), Sub("en-US", "5"), Sub("fr", "6"),
        )
        val groups = TvPanelRules.byLanguage(subs, "en", { it.lang }, { name(it) })
        assertEquals(listOf("eng", "ar", "fr"), groups.map { it.language })
        assertEquals(listOf("2", "4", "5"), groups[0].items.map { it.url })
    }

    @Test
    fun countsAndOrderWithinEachLanguage() {
        val subs = listOf(Sub("de", "a"), Sub("ar", "b"), Sub("de", "c"), Sub("ger", "d"), Sub("ar", "e"), Sub("de", "f"))
        val groups = TvPanelRules.byLanguage(subs, "ar", { it.lang }, { name(it) })
        assertEquals(listOf("ar", "de"), groups.map { it.language })
        assertEquals(listOf(2, 4), groups.map { it.items.size })
        assertEquals(listOf("a", "c", "d", "f"), groups[1].items.map { it.url })
    }

    @Test
    fun theOthersByNameAndFilesWithoutALanguageLast() {
        val subs = listOf(Sub(null, "1"), Sub("fr", "2"), Sub("und", "3"), Sub("de", "4"), Sub("", "5"), Sub("ar", "6"), Sub("pob", "7"))
        val groups = TvPanelRules.byLanguage(subs, "xx", { it.lang }, { name(it) })
        assertEquals(listOf("ar", "fr", "de", "pob", ""), groups.map { it.language })
        assertEquals(listOf("1", "3", "5"), groups.last().items.map { it.url })
    }

    @Test
    fun noLanguageWantedAndNothingToGroup() {
        assertEquals(emptyList<TvPanelRules.LangGroup<Sub>>(), TvPanelRules.byLanguage(emptyList<Sub>(), "en", { it.lang }, { name(it) }))
        val groups = TvPanelRules.byLanguage(listOf(Sub("fr", "1"), Sub("en", "2")), null, { it.lang }, { name(it) })
        assertEquals(listOf("en", "fr"), groups.map { it.language })
    }

    @Test
    fun brazilianPortugueseIsItsOwnLanguage() {
        val groups = TvPanelRules.byLanguage(listOf(Sub("pob", "1"), Sub("por", "2"), Sub("pt", "3")), "pt", { it.lang }, { name(it) })
        assertEquals(listOf("por", "pob"), groups.map { it.language })
        assertEquals(listOf("2", "3"), groups[0].items.map { it.url })
    }

    // ── Sync steps (T47) ──

    @Test
    fun aPressMovesAQuarterSecondEitherWay() {
        assertEquals(250L, TvPanelRules.nudge(0L, 1, 0L))
        assertEquals(-250L, TvPanelRules.nudge(0L, -1, 0L))
        assertEquals(1_500L, TvPanelRules.nudge(1_250L, 1, 999L))
        assertEquals(1_000L, TvPanelRules.nudge(1_250L, -5, 0L))
        assertEquals(1_250L, TvPanelRules.nudge(1_250L, 0, 0L))
    }

    @Test
    fun heldForASecondItMovesToWholeSeconds() {
        assertEquals(1_000L, TvPanelRules.nudge(250L, 1, 1_000L))
        assertEquals(2_000L, TvPanelRules.nudge(1_000L, 1, 1_200L))
        assertEquals(0L, TvPanelRules.nudge(250L, -1, 1_500L))
        assertEquals(-1_000L, TvPanelRules.nudge(-250L, -1, 1_500L))
        assertEquals(0L, TvPanelRules.nudge(-250L, 1, 1_500L))
        assertEquals(-3_000L, TvPanelRules.nudge(-2_000L, -1, 5_000L))
    }

    @Test
    fun theDelayStaysWithinAMinute() {
        assertEquals(TvPanelRules.SYNC_MAX_MS, TvPanelRules.nudge(59_750L, 1, 0L))
        assertEquals(TvPanelRules.SYNC_MAX_MS, TvPanelRules.nudge(60_000L, 1, 2_000L))
        assertEquals(-TvPanelRules.SYNC_MAX_MS, TvPanelRules.nudge(-59_900L, -1, 2_000L))
    }

    @Test
    fun heldOkRepeatsArePacedAndCarryHowLongItWasHeld() {
        val press = TvPanelRules.SyncPress()
        val down = 10_000L
        assertEquals(0L, press.accept(down, down, 0))
        // The remote repeats every ~50 ms after ~500 ms: every fourth one counts.
        assertEquals(500L, press.accept(down, down + 500, 1))
        assertNull(press.accept(down, down + 550, 2))
        assertNull(press.accept(down, down + 650, 4))
        assertEquals(700L, press.accept(down, down + 700, 5))
        assertEquals(1_100L, press.accept(down, down + 1_100, 13))
        // A new press starts over.
        assertEquals(0L, press.accept(20_000L, 20_000L, 0))
    }

    @Test
    fun aHeldPressWalksQuartersThenWholeSeconds() {
        val press = TvPanelRules.SyncPress()
        var delay = 0L
        val down = 0L
        for (t in listOf(0L, 500L, 700L, 900L, 1_100L, 1_300L)) {
            val held = press.accept(down, t, if (t == 0L) 0 else 1) ?: continue
            delay = TvPanelRules.nudge(delay, 1, held)
        }
        // 0.25 · 0.5 · 0.75 · 1.0 (presses under a second), then 2 s and 3 s.
        assertEquals(3_000L, delay)
    }

    @Test
    fun resetAndTheLabels() {
        assertEquals("0.0 s", TvPanelRules.delayLabel(0L))
        assertEquals("+1.25 s", TvPanelRules.delayLabel(1_250L))
        assertEquals("+1.5 s", TvPanelRules.delayLabel(1_500L))
        assertEquals("+3.0 s", TvPanelRules.delayLabel(3_000L))
        assertEquals("−0.25 s", TvPanelRules.delayLabel(-250L))
        assertEquals("−12.05 s", TvPanelRules.delayLabel(-12_050L))
        assertEquals("+0.125 s", TvPanelRules.delayLabel(125L))
        // After a reset the next press starts from zero again.
        assertEquals(250L, TvPanelRules.nudge(0L, 1, 0L))
    }

    // ── nowNext (the drawer and the info bar, T49) ──

    private val min = 60_000L
    private fun p(start: Long, end: Long, title: String) =
        ProgrammeEntity(playlistId = 1, channelKey = "bbc", startMs = start * min, endMs = end * min, title = title)

    @Test
    fun whatIsOnAndWhatComesNext() {
        val list = listOf(p(0, 60, "News"), p(60, 90, "Film"), p(90, 120, "Late"))
        val (now, next) = TvPanelRules.nowNext(list, 30 * min)
        assertEquals("News", now?.title)
        assertEquals("Film", next?.title)
    }

    @Test
    fun endedProgrammesAreIgnoredAndOrderDoesNotMatter() {
        val list = listOf(p(90, 120, "Late"), p(0, 30, "Old"), p(60, 90, "Film"), p(30, 60, "Earlier"))
        val (now, next) = TvPanelRules.nowNext(list, 75 * min)
        assertEquals("Film", now?.title)
        assertEquals("Late", next?.title)
    }

    @Test
    fun theBoundaryBelongsToTheProgrammeStarting() {
        val list = listOf(p(0, 60, "News"), p(60, 90, "Film"))
        val (now, next) = TvPanelRules.nowNext(list, 60 * min)
        assertEquals("Film", now?.title)
        assertNull(next)
    }

    @Test
    fun aGapHasNothingOnAndTheNextOneToStart() {
        val list = listOf(p(0, 60, "News"), p(120, 150, "Film"), p(150, 180, "Late"))
        val (now, next) = TvPanelRules.nowNext(list, 90 * min)
        assertNull(now)
        assertEquals("Film", next?.title)
    }

    @Test
    fun overlappingGuidesTakeTheLatestStart() {
        val list = listOf(p(0, 61, "News"), p(59, 120, "Film"), p(120, 150, "Late"))
        val (now, next) = TvPanelRules.nowNext(list, 60 * min)
        assertEquals("Film", now?.title)
        assertEquals("Late", next?.title)
    }

    @Test
    fun emptyAndBrokenGuides() {
        val (now, next) = TvPanelRules.nowNext(emptyList(), 0L)
        assertNull(now)
        assertNull(next)
        val broken = listOf(p(10, 10, "Zero"), p(30, 20, "Backwards"), p(40, 50, "Real"))
        val (n2, x2) = TvPanelRules.nowNext(broken, 15 * min)
        assertNull(n2)
        assertEquals("Real", x2?.title)
        val last = p(0, 60, "Only")
        val (n3, x3) = TvPanelRules.nowNext(listOf(last), 59 * min)
        assertSame(last, n3)
        assertNull(x3)
    }

    @Test
    fun progressThroughAProgramme() {
        val show = p(0, 60, "News")
        assertEquals(0.5f, TvPanelRules.progress(show, 30 * min), 0.0001f)
        assertEquals(0f, TvPanelRules.progress(show, -5 * min), 0.0001f)
        assertEquals(1f, TvPanelRules.progress(show, 90 * min), 0.0001f)
        assertEquals(0f, TvPanelRules.progress(p(10, 10, "Zero"), 10 * min), 0.0001f)
    }
}
