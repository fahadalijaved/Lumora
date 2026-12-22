package com.fahadali.lumora.ui.main

import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadEvent
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.DownloadSummary
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadTicks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shell's download pill (W6-DLVISIBLE): what it says, when it shows, where it sits beside the
 * bar, the FAB and the collapsed pill, how far it follows the bar down, the room it takes, and the
 * one sampling rule the pill, Library and Downloads share.
 */
class DownloadPillRulesTest {

    private fun summary(active: Int = 0, waiting: Int = 0, paused: Int = 0, failed: Int = 0, done: Int = 0, fraction: Float? = null) =
        DownloadSummary(
            active = active, waitingForWifi = waiting, paused = paused, failed = failed, done = done,
            bytesDone = 0, bytesTotal = 0, fraction = fraction, newest = null,
            hasAny = active + waiting + paused + failed + done > 0,
        )

    // ── What it says ──

    @Test fun nothingRunningNothingSaid() {
        for (s in listOf(DownloadSummary.EMPTY, summary(paused = 2), summary(failed = 1), summary(done = 5), summary(paused = 1, failed = 1, done = 1))) {
            val c = DownloadPillRules.content(s, null)
            assertEquals(DownloadPillRules.Say.NOTHING, c.say)
            assertFalse("paused, failed and finished ones alone: no pill ($s)", DownloadPillRules.visible(c))
        }
    }

    @Test fun oneDownloadingWithItsPercent() {
        val c = DownloadPillRules.content(summary(active = 1, fraction = 0.41f), null)
        assertEquals(DownloadPillRules.Say.DOWNLOADING, c.say)
        assertEquals(41, c.percent)
        assertEquals(DownloadPillRules.Words(R.string.dlv_pill_downloading, args = listOf(41)), DownloadPillRules.words(c))
    }

    @Test fun severalDownloadingSayHowMany() {
        val c = DownloadPillRules.content(summary(active = 2, waiting = 1, fraction = 0.405f), null)
        assertEquals("running ones win over waiting ones", DownloadPillRules.Say.DOWNLOADING, c.say)
        assertEquals(2, c.count)
        assertEquals(41, c.percent)
        assertEquals(DownloadPillRules.Words(R.plurals.dlv_pill_downloading_n, true, 2, listOf(2, 41)), DownloadPillRules.words(c))
    }

    @Test fun noTotalNoFakePercent() {
        val one = DownloadPillRules.content(summary(active = 1, fraction = null), null)
        assertNull(one.percent)
        assertNull(one.fraction)
        assertEquals(DownloadPillRules.Words(R.string.dlv_pill_downloading_plain), DownloadPillRules.words(one))
        val two = DownloadPillRules.content(summary(active = 3), null)
        assertEquals(DownloadPillRules.Words(R.plurals.dlv_pill_downloading_n_plain, true, 3, listOf(3)), DownloadPillRules.words(two))
    }

    @Test fun waitingForWifiWhenThatIsAllThereIs() {
        val c = DownloadPillRules.content(summary(waiting = 1, done = 3), null)
        assertEquals(DownloadPillRules.Say.WAITING, c.say)
        assertTrue(DownloadPillRules.visible(c))
        assertEquals(DownloadPillRules.Words(R.plurals.dlv_pill_waiting_wifi, true, 1, listOf(1)), DownloadPillRules.words(c))
    }

    @Test fun aFailureFlashesFirst() {
        val failed = DownloadPillRules.content(summary(active = 1, fraction = 0.5f), DownloadPillRules.Flash(itemId = "b"))
        assertEquals(DownloadPillRules.Say.FAILED, failed.say)
        assertEquals("a tap opens Downloads at it", "b", failed.itemId)
        assertTrue("a flash shows even with nothing running", DownloadPillRules.visible(DownloadPillRules.content(DownloadSummary.EMPTY, DownloadPillRules.Flash("b"))))
        assertEquals("no name: the plain words", DownloadPillRules.Words(R.string.dlv_pill_failed), DownloadPillRules.words(failed))
        assertEquals("about three seconds", 3_000L, DownloadPillRules.FLASH_MS)
    }

    @Test fun aFailureSaysWhichDownload() {
        // The notice's words ("Couldn't download The Dark Knight"): this profile's failure is never
        // said more vaguely than another profile's (round 1 critics).
        val c = DownloadPillRules.content(summary(active = 1, fraction = 0.5f), DownloadPillRules.Flash("b", "The Dark Knight"))
        assertEquals(DownloadPillRules.Say.FAILED, c.say)
        assertEquals("The Dark Knight", c.title)
        assertEquals(DownloadPillRules.Words(R.string.dlfix_couldnt_download, args = listOf("The Dark Knight")), DownloadPillRules.words(c))
    }

    @Test fun aFinishedDownloadIsNotSaidTwice() {
        // Downloads' own "Downloaded: X · View" notice says it on the main screen: no pill flash too.
        val item = DownloadItem(id = "a", title = "Film", subtitle = null, poster = null, url = "https://example.com/a.mp4")
        assertFalse(DownloadPillRules.flashes(DownloadEvent.Finished(item)))
        assertTrue(DownloadPillRules.flashes(DownloadEvent.Failed(item)))
    }

    @Test fun stepsAsideWhenCoveredBarlessOrUnderTheFabMenu() {
        val c = DownloadPillRules.content(summary(active = 1, fraction = 0.1f), null)
        assertTrue(DownloadPillRules.shows(c, covered = false, barShown = true, fabMenuOpen = false))
        assertFalse("under the curtain / Who's watching? / the question", DownloadPillRules.shows(c, covered = true, barShown = true, fabMenuOpen = false))
        assertFalse("no bar", DownloadPillRules.shows(c, covered = false, barShown = false, fabMenuOpen = false))
        assertFalse("the FAB's menu is open", DownloadPillRules.shows(c, covered = false, barShown = true, fabMenuOpen = true))
        assertFalse("idle", DownloadPillRules.shows(DownloadPillRules.content(DownloadSummary.EMPTY, null), false, true, false))
        assertFalse("a page that doesn't keep its room", DownloadPillRules.shows(c, false, true, false, pageKeepsRoom = false))
        assertFalse("Library with its own Downloads section on screen", DownloadPillRules.shows(c, false, true, false, pageSaysIt = true))
        assertFalse("a hero page's first screen (Home at rest: the Continue row under it)", DownloadPillRules.shows(c, false, true, false, pageTop = true))
    }

    @Test fun theProfileRingStepsBackWhileSomethingElseSaysIt() {
        val c = DownloadPillRules.content(summary(active = 1, fraction = 0.41f), null)
        assertFalse("the pill speaks for the page: no ring (41% once)", DownloadPillRules.profileRing(c, barShown = true, pageKeepsRoom = true, pageSaysIt = false, pageTop = false))
        assertTrue("a hero page's first screen: the pill steps aside, the ring says it", DownloadPillRules.profileRing(c, true, true, pageSaysIt = false, pageTop = true))
        assertFalse("Library's own Downloads section says it: no ring", DownloadPillRules.profileRing(c, true, true, pageSaysIt = true, pageTop = false))
        assertTrue("no bar (no pill): the ring", DownloadPillRules.profileRing(c, barShown = false, pageKeepsRoom = true, pageSaysIt = false, pageTop = false))
        assertTrue("a page that keeps no room (no pill): the ring", DownloadPillRules.profileRing(c, true, pageKeepsRoom = false, pageSaysIt = false, pageTop = false))
        assertTrue("nothing to say: the ring rule doesn't hold it back", DownloadPillRules.profileRing(DownloadPillRules.content(DownloadSummary.EMPTY, null), true, true, false, false))
    }

    @Test fun everyFailureIsSaidOnceOnTheMainScreen() {
        assertEquals("this profile's, the pill can say it: the pill", DownloadPillRules.By.PILL, DownloadPillRules.failureBy(mine = true, canAnnounce = true))
        assertEquals("this profile's, the pill stepped aside: the notice", DownloadPillRules.By.NOTICE, DownloadPillRules.failureBy(mine = true, canAnnounce = false))
        assertEquals("another profile's: the notice (the pill never says it)", DownloadPillRules.By.NOTICE, DownloadPillRules.failureBy(mine = false, canAnnounce = true))
        assertEquals(DownloadPillRules.By.NOTICE, DownloadPillRules.failureBy(mine = false, canAnnounce = false))
    }

    @Test fun everyMainTabKeepsItsRoom() {
        // Their lists add FloatingBarHider.extraRoom: padForFloatingBar, rememberShellBarPadding, and
        // SearchFragment / BrowseFragment.updateBarPad (Search, Live TV, the categories).
        for (id in listOf(
            R.id.nav_home, R.id.nav_movies, R.id.nav_series, R.id.nav_library, R.id.nav_guide,
            R.id.nav_search_results, R.id.nav_live, R.id.nav_movie_categories, R.id.nav_series_categories,
        )) {
            assertTrue(DownloadPillRules.keepsRoom(id))
        }
    }

    // ── Where it sits ──

    @Test fun placeBesideEverythingElse() {
        val end = DownloadPillRules.Place(DownloadPillRules.Side.END, onBarLine = false)
        assertEquals("the labelled bar: end, above it", end, DownloadPillRules.place(rail = false, collapsed = false, fab = false))
        assertEquals(
            "the profile FAB holds the end: the start",
            DownloadPillRules.Place(DownloadPillRules.Side.START, onBarLine = false),
            DownloadPillRules.place(rail = false, collapsed = false, fab = true),
        )
        val line = DownloadPillRules.Place(DownloadPillRules.Side.END, onBarLine = true)
        assertEquals("collapsed to one: the other edge, on the pill's line", line, DownloadPillRules.place(rail = false, collapsed = true, fab = false))
        assertEquals(
            "collapsed with the FAB beside the pill: it stays at the start, over them",
            DownloadPillRules.Place(DownloadPillRules.Side.START, onBarLine = false),
            DownloadPillRules.place(rail = false, collapsed = true, fab = true),
        )
        assertEquals("the rail: bottom end", end, DownloadPillRules.place(rail = true, collapsed = false, fab = false))
        val railFab = DownloadPillRules.place(rail = true, collapsed = false, fab = true)
        assertEquals("the rail with the FAB in the corner: the end, just before the FAB", DownloadPillRules.Place(DownloadPillRules.Side.END, false, besideFab = true), railFab)
        // 890dp at 2.8125x: the FAB's 80dp (225 px) at the end, an 8dp gap: the pill ends left of it.
        val w = 2503
        val maxW = DownloadPillRules.maxWidthPx(w, 45, 22, railFab, fab = true, fabPx = 225, pillEndPx = 0, maxPx = 1012)
        val right = w - DownloadPillRules.endInsetPx(railFab, 45, 22, 225)
        assertTrue("never over the FAB (ends at $right, the FAB starts at ${w - 225})", right <= w - 225 - 22)
        assertTrue("and fits", right - maxW >= 45)
        assertEquals("no FAB: the plain edge", 45, DownloadPillRules.endInsetPx(end, 45, 22, 225))
    }

    @Test fun bottomAboveTheBarWithAGap() {
        val above = DownloadPillRules.Place(DownloadPillRules.Side.END, false)
        // A 64dp bar over a 16dp gesture bar at 3x: 240 px of room; 8dp gap.
        assertEquals(240 + 24, DownloadPillRules.bottomPx(above, rail = false, barPx = 240, dropPx = 0, insetPx = 48, gapPx = 24, railGapPx = 48, linePx = 108, pillPx = 144))
        assertEquals("shrunk to icons: it sinks with the bar's settled top", 240 - 60 + 24, DownloadPillRules.bottomPx(above, false, 240, 60, 48, 24, 48, 108, 144))
        val line = DownloadPillRules.Place(DownloadPillRules.Side.END, true)
        assertEquals("on the collapsed line: centred on it", 48 + 108 - 72, DownloadPillRules.bottomPx(line, false, 240, 0, 48, 24, 48, 108, 144))
        val fabRow = DownloadPillRules.Place(DownloadPillRules.Side.START, false)
        assertEquals("beside the FAB, over the full bar: on the FAB's line", 240 + 132 - 72, DownloadPillRules.bottomPx(fabRow, false, 240, 0, 48, 24, 48, 108, 144, fabLinePx = 132))
        assertEquals("and over a compact bar: the gap over its top", 240 - 48 + 24, DownloadPillRules.bottomPx(fabRow, false, 240, 48, 48, 24, 48, 108, 144, fabLinePx = 132, compactSunkPx = 48))
        assertEquals("the rail: above the gesture bar", 48 + 48, DownloadPillRules.bottomPx(above, true, 48, 0, 48, 24, 48, 108, 144))
        assertEquals("never under the gesture bar", 48 + 24, DownloadPillRules.bottomPx(above, false, 0, 0, 48, 24, 48, 108, 144))
    }

    @Test fun followsTheBarDownButStaysAboveTheGestureBar() {
        assertEquals(0f, DownloadPillRules.followPx(0f, 240, 48), 0f)
        assertEquals("mid-hide: with the bar", 100f, DownloadPillRules.followPx(100f, 240, 48), 0f)
        assertEquals("hidden: clamped above the gesture bar", 192f, DownloadPillRules.followPx(264f, 240, 48), 0f)
        assertEquals("never up", 0f, DownloadPillRules.followPx(-30f, 240, 48), 0f)
        assertEquals("the rail (the host is only the gesture bar): stays", 0f, DownloadPillRules.followPx(56f, 48, 48), 0f)
    }

    @Test fun neverReachesTheFabOrTheCollapsedPill() {
        val w = 1152 // 384dp at 3x
        val start = DownloadPillRules.Place(DownloadPillRules.Side.START, false)
        val maxBesideFab = DownloadPillRules.maxWidthPx(w, 48, 24, start, fab = true, fabPx = 240, pillEndPx = 0, maxPx = 1080)
        assertTrue("start + width + gap stays left of the FAB's room", 48 + maxBesideFab + 24 <= w - 240)
        val line = DownloadPillRules.Place(DownloadPillRules.Side.END, true)
        val pillEnd = 48 + 360
        val maxBesidePill = DownloadPillRules.maxWidthPx(w, 48, 24, line, fab = false, fabPx = 240, pillEndPx = pillEnd, maxPx = 1080)
        assertTrue("its start stays a gap after the collapsed pill", w - 48 - maxBesidePill >= pillEnd + 24)
        assertEquals("capped", 1080, DownloadPillRules.maxWidthPx(3000, 48, 24, DownloadPillRules.Place(DownloadPillRules.Side.END, false), false, 240, 0, 1080))
        assertEquals("never negative", 0, DownloadPillRules.maxWidthPx(100, 48, 24, line, false, 240, 400, 1080))
    }

    @Test fun roomAndLift() {
        assertEquals("lists keep its height and gap while it has something to say", 144 + 24, DownloadPillRules.roomPx(true, 144, 24))
        assertEquals(0, DownloadPillRules.roomPx(false, 144, 24))
        // The room follows what it says, never its stepping aside: the FAB's menu, a cover or a page
        // that says it itself hide the pill, and the room stays (a list parked at its end keeps its last row clear).
        val c = DownloadPillRules.content(summary(active = 1, fraction = 0.4f), null)
        for ((covered, fabMenu, says) in listOf(Triple(true, false, false), Triple(false, true, false), Triple(false, false, true))) {
            assertFalse(DownloadPillRules.shows(c, covered, barShown = true, fabMenuOpen = fabMenu, pageSaysIt = says))
            assertEquals(144 + 24, DownloadPillRules.roomPx(DownloadPillRules.visible(c), 144, 24))
        }
        assertEquals("a notice clears it", 200, DownloadPillRules.liftOver(1800, 1600))
        assertEquals("on the bar's line: nothing more", 0, DownloadPillRules.liftOver(1800, 1900))
        assertEquals("gone", 0, DownloadPillRules.liftOver(1800, null))
    }

    // ── Sampling (pill, Library, Downloads) ──

    @Test fun progressIsSampledStateChangesAreNot() = runBlocking {
        data class V(val state: String, val n: Int)
        val source = flow {
            emit(V("a", 1))
            emit(V("a", 2))
            emit(V("a", 3))
            delay(450)
            emit(V("b", 4))
        }
        val out = LumoraDownloadTicks.sampled(source, 200) { it.state }.toList()
        assertEquals("the first at once, the latest of a burst after the period, a new state at once", listOf(1, 3, 4), out.map { it.n })
    }

    @Test fun aQuietValuePassesAtOnce() = runBlocking {
        val source = flow {
            emit(1)
            delay(600)
            emit(2)
        }
        assertEquals(listOf(1, 2), LumoraDownloadTicks.sampled(source, 200) { "same" }.toList())
    }

    @Test fun nothingHeldBackIsLost() = runBlocking {
        val source = flow {
            emit(1)
            emit(2)
        }
        assertEquals("the last one goes out when the source ends", listOf(1, 2), LumoraDownloadTicks.sampled(source, 100) { "same" }.toList())
    }
}
