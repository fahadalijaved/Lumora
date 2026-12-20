package com.fahadali.lumora.ui.home

import com.fahadali.lumora.ui.home.HomeLumenRules.Art
import com.fahadali.lumora.ui.home.HomeLumenRules.MoodPick
import com.fahadali.lumora.ui.home.HomeLumenRules.NowFrom
import com.fahadali.lumora.ui.home.HomeLumenRules.Part
import com.fahadali.lumora.ui.home.HomeLumenRules.Settled
import com.fahadali.lumora.ui.home.HomeLumenRules.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lumora on Home (docs/DESIGN_IDENTITY.md "As built" D.5, F.8, G.4): what the palette follows, the remote's order. */
class HomeLumenRulesTest {

    private val dune = Art("movie:tt1160419", "https://b/dune", "https://p/dune")
    private val sicario = Art("movie:tt3397884", null, "https://p/sicario")

    // ── followTarget ──

    @Test fun theHeroLeadsWhileMostlyOnScreen() {
        assertEquals(Target.Hero(dune), HomeLumenRules.followTarget(1f, dune, null, null, null))
        assertEquals(Target.Hero(dune), HomeLumenRules.followTarget(0.4f, dune, Settled(sicario, 10), null, null))
    }

    @Test fun belowFortyPercentTheSettledCardLeads() {
        assertEquals(Target.Card(sicario), HomeLumenRules.followTarget(0.39f, dune, Settled(sicario, 10), null, Target.Hero(dune)))
    }

    @Test fun verticalScrollAloneKeepsWhatWasFollowed() {
        // The hero scrolled away, no card settled yet: the hero's colours stay.
        assertEquals(Target.Hero(dune), HomeLumenRules.followTarget(0f, dune, null, null, Target.Hero(dune)))
        // No hero at all (the remote far down), a card followed before: it stays.
        assertEquals(Target.Card(sicario), HomeLumenRules.followTarget(0f, null, null, null, Target.Card(sicario)))
    }

    @Test fun scrollingBackUpReturnsToTheHero() {
        val settled = Settled(sicario, 10)
        assertEquals(Target.Card(sicario), HomeLumenRules.followTarget(0.1f, dune, settled, null, null))
        assertEquals(Target.Hero(dune), HomeLumenRules.followTarget(0.8f, dune, settled, null, Target.Card(sicario)))
    }

    @Test fun aMoodPickOverridesUntilACardSettlesAfterIt() {
        val pick = MoodPick("tense", 100)
        assertEquals(Target.Mood("tense"), HomeLumenRules.followTarget(1f, dune, null, pick, Target.Hero(dune)))
        // A card that settled before the pick doesn't end it.
        assertEquals(Target.Mood("tense"), HomeLumenRules.followTarget(0f, dune, Settled(sicario, 50), pick, null))
        // One that settles after it does.
        assertEquals(Target.Card(sicario), HomeLumenRules.followTarget(0f, dune, Settled(sicario, 150), pick, Target.Mood("tense")))
    }

    @Test fun clearingTheMoodGoesBackToTheHeroOrCardRule() {
        assertEquals(Target.Hero(dune), HomeLumenRules.followTarget(0f, dune, null, null, Target.Mood("tense")))
        assertEquals(Target.None, HomeLumenRules.followTarget(0f, null, null, null, Target.Mood("tense")))
    }

    @Test fun nothingAtAllIsTheSystemPalette() {
        assertEquals(Target.None, HomeLumenRules.followTarget(0f, null, null, null, null))
        assertEquals("", Target.None.key)
        assertEquals("mood:cosy", Target.Mood("cosy").key)
        assertEquals(dune.key, Target.Card(dune).key)
    }

    // ── settledIndex / visibleShare ──

    @Test fun theSettledCardIsTheFirstInsideTheStartInset() {
        // The first card half scrolled out under the start edge: the second one is the settled one.
        assertEquals(1, HomeLumenRules.settledIndex(intArrayOf(-80, 140, 360), 48))
        assertEquals(0, HomeLumenRules.settledIndex(intArrayOf(48, 270), 48))
        // A pixel of rounding is fine.
        assertEquals(0, HomeLumenRules.settledIndex(intArrayOf(47, 270), 48))
        assertEquals(-1, HomeLumenRules.settledIndex(IntArray(0), 48))
    }

    @Test fun visibleShareOfAViewInTheList() {
        assertEquals(1f, HomeLumenRules.visibleShare(0, 500, 2000), 0.0001f)
        assertEquals(0.5f, HomeLumenRules.visibleShare(-250, 500, 2000), 0.0001f)
        assertEquals(0.2f, HomeLumenRules.visibleShare(1900, 500, 2000), 0.0001f)
        assertEquals(0f, HomeLumenRules.visibleShare(-600, 500, 2000), 0.0001f)
        assertEquals(0f, HomeLumenRules.visibleShare(0, 0, 2000), 0.0001f)
    }

    // ── The remote ──

    @Test fun nowComesFromContinueThenTonightThenTheHero() {
        assertEquals(NowFrom.CONTINUE to "cw", HomeLumenRules.nowSource("cw", "tonight", "hero"))
        assertEquals(NowFrom.TONIGHT to "tonight", HomeLumenRules.nowSource(null, "tonight", "hero"))
        assertEquals(NowFrom.HERO to "hero", HomeLumenRules.nowSource<String>(null, null, "hero"))
        assertEquals(NowFrom.NONE to null, HomeLumenRules.nowSource<String>(null, null, null))
    }

    @Test fun theRemoteOrderIsF8() {
        assertEquals(
            listOf(Part.WORDMARK, Part.NOW, Part.MOOD_DIAL, Part.TONIGHT, Part.CONTINUE, Part.MOOD_ROW, Part.REST),
            HomeLumenRules.remoteOrder(hasNow = true, nowFrom = NowFrom.CONTINUE, hasTonight = true, tonightUsedAsNow = false),
        )
    }

    @Test fun tonightStaysAwayWhenItIsTheNowCard() {
        assertEquals(
            listOf(Part.WORDMARK, Part.NOW, Part.MOOD_DIAL, Part.CONTINUE, Part.MOOD_ROW, Part.REST),
            HomeLumenRules.remoteOrder(hasNow = true, nowFrom = NowFrom.TONIGHT, hasTonight = true, tonightUsedAsNow = false),
        )
        assertEquals(
            listOf(Part.WORDMARK, Part.NOW, Part.MOOD_DIAL, Part.CONTINUE, Part.MOOD_ROW, Part.REST),
            HomeLumenRules.remoteOrder(hasNow = true, nowFrom = NowFrom.CONTINUE, hasTonight = true, tonightUsedAsNow = true),
        )
    }

    @Test fun noNowAndNoTonight() {
        assertEquals(
            listOf(Part.WORDMARK, Part.MOOD_DIAL, Part.CONTINUE, Part.MOOD_ROW, Part.REST),
            HomeLumenRules.remoteOrder(hasNow = false, nowFrom = NowFrom.NONE, hasTonight = false, tonightUsedAsNow = false),
        )
    }

    @Test fun tonightUsedAsNowByTitle() {
        assertTrue(HomeLumenRules.tonightUsedAsNow(NowFrom.TONIGHT, null, null))
        assertTrue(HomeLumenRules.tonightUsedAsNow(NowFrom.CONTINUE, "stremio:series:tt1:2:9", "stremio:series:tt1"))
        assertFalse(HomeLumenRules.tonightUsedAsNow(NowFrom.CONTINUE, "stremio:series:tt1:2:9", "stremio:movie:tt2"))
        assertFalse(HomeLumenRules.tonightUsedAsNow(NowFrom.HERO, "stremio:movie:tt2", null))
    }

    @Test fun continueWatchingLeavesOutTheNowTitle() {
        val urls = listOf("a", "b", "c")
        assertEquals(listOf(1, 2), HomeLumenRules.continueWithoutNow(urls, "a"))
        assertEquals(listOf(0, 1, 2), HomeLumenRules.continueWithoutNow(urls, null))
        assertEquals(listOf(0, 1, 2), HomeLumenRules.continueWithoutNow(urls, "z"))
    }

    @Test fun sameTitleAcrossEpisodesAndShows() {
        assertTrue(HomeLumenRules.sameTitle("stremio:series:tt1:1:1", "stremio:series:tt1:3:4"))
        assertTrue(HomeLumenRules.sameTitle("stremio:series:tmdb:1399:1:3", "stremio:series:tmdb:1399"))
        assertFalse(HomeLumenRules.sameTitle("stremio:series:tt1", "stremio:movie:tt1"))
        assertFalse(HomeLumenRules.sameTitle("http://a/1.mkv", "http://a/2.mkv"))
        assertTrue(HomeLumenRules.sameTitle("http://a/1.mkv", "http://a/1.mkv"))
    }

    @Test fun theMoodRowSaysTonightInTheEvening() {
        assertFalse(HomeLumenRules.moodRowTonight(9))
        assertFalse(HomeLumenRules.moodRowTonight(16))
        assertTrue(HomeLumenRules.moodRowTonight(17))
        assertTrue(HomeLumenRules.moodRowTonight(23))
        assertTrue(HomeLumenRules.moodRowTonight(1))
        assertFalse(HomeLumenRules.moodRowTonight(5))
    }

    @Test fun theFocusedRowIsTheFirstWholeOneUnderTheBand() {
        // Rows at 0..300 (cut by the 120px band), 400..700, 800..1100; the list shows 120..1000.
        val tops = intArrayOf(0, 400, 800)
        val bottoms = intArrayOf(300, 700, 1100)
        assertEquals(1, HomeLumenRules.focusedRow(tops, bottoms, 120, 1000))
        // None whole: the one with the most on screen.
        assertEquals(0, HomeLumenRules.focusedRow(intArrayOf(0, 300), intArrayOf(900, 1400), 120, 1000))
        // Nothing on screen, or no room.
        assertEquals(-1, HomeLumenRules.focusedRow(intArrayOf(), intArrayOf(), 120, 1000))
        assertEquals(-1, HomeLumenRules.focusedRow(tops, bottoms, 500, 400))
    }

    // ── A change the scroll held back (W5-HOME): at the stop, or left to the vertical settle ──

    @Test fun aHeldChangeIsMadeAtTheStopOnlyWhenTheSettleWontPickACard() {
        // Back on the hero, or a mood kept: the settle picks nothing, so the change is made now.
        assertTrue(HomeLumenRules.changeAtStop(heroLeads = true, moodPicked = false))
        assertTrue(HomeLumenRules.changeAtStop(heroLeads = false, moodPicked = true))
        assertTrue(HomeLumenRules.changeAtStop(heroLeads = true, moodPicked = true))
        // Down in the rows: the settled card known now may be a row the page has left (back to the
        // hero, then flung to another row). Following it now, then the row stopped on, is two
        // fades at rest: the settle makes the ONE change.
        assertFalse(HomeLumenRules.changeAtStop(heroLeads = false, moodPicked = false))
        // What a change at that stop would have followed: the stale card, not the row stopped on.
        val stale = Settled(sicario, 10)
        assertEquals(Target.Card(sicario), HomeLumenRules.followTarget(0.1f, dune, stale, null, Target.Hero(dune)))
    }

    // ── The page's scroll signal (W5-HOME): one Long per frame, constant once the hero is gone ──

    @Test fun theScrollSignalFollowsTheHeroThenGoesQuiet() {
        val a = scrollSignalOf(heroShown = true, index = 0, offset = 0, size = 900)
        val b = scrollSignalOf(heroShown = true, index = 0, offset = -1, size = 900)
        val grown = scrollSignalOf(heroShown = true, index = 0, offset = 0, size = 940)
        assertTrue("a pixel of scroll is a change", a != b)
        assertTrue("the hero growing (its picks, the pull) is a change", a != grown)
        // Past the hero: one value, whatever row is first, so a scroll frame emits nothing.
        assertEquals(SIGNAL_PAST_HERO, scrollSignalOf(true, 3, -40, 600))
        assertEquals(SIGNAL_PAST_HERO, scrollSignalOf(true, 7, -300, 600))
        // A cached box (-128..127): no allocation per frame once quiet.
        assertTrue(SIGNAL_PAST_HERO in -128L..127L && SIGNAL_PAST_TOP in -128L..127L && SIGNAL_EMPTY in -128L..127L)
    }

    @Test fun withoutAHeroTheFirstRowsTopIsTheSignalUntilItHasGone() {
        // The wordmark's room (item 0, 120 px) then the first row: the row's top either way.
        assertEquals(scrollSignalOf(false, 0, -20, 120), scrollSignalOf(false, 1, 100, 400))
        assertTrue(scrollSignalOf(false, 0, 0, 120) != scrollSignalOf(false, 0, -1, 120))
        assertEquals(SIGNAL_PAST_TOP, scrollSignalOf(false, 2, -10, 400))
        // A page with and without its hero never reads as the same frame.
        assertTrue(scrollSignalOf(false, 0, 0, 120) != scrollSignalOf(true, 0, 120, 0))
        assertTrue(scrollSignalOf(false, 1, 0, 400) != SIGNAL_PAST_HERO)
    }
}
