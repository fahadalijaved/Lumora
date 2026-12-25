package com.fahadali.lumora.tv.player

import android.view.KeyEvent
import com.fahadali.lumora.tv.player.TvPlayerActions.Action
import com.fahadali.lumora.tv.player.TvPlayerActions.MoreItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R3-11: the TV player's controls, keys and the rules the activity follows (TvPlayerActions). */
class TvPlayerActionsTest {

    // ── The row ──

    @Test fun aChannelBehindLiveOffersTheWayBackFirst() {
        val row = TvPlayerActions.order(live = true, series = false, hasNext = false, stremio = false, hasLast = true, behind = true)
        org.junit.Assert.assertEquals(TvPlayerActions.Action.BACK_TO_LIVE, row.first())
        org.junit.Assert.assertTrue("${row.size + 1} stops", row.size + 1 <= TvPlayerActions.MAX_STOPS)
    }

    @Test
    fun aStremioEpisodeWithMoreToComeHasEveryVodPill() {
        val row = TvPlayerActions.order(live = false, series = true, hasNext = true, stremio = true, hasLast = false)
        assertEquals(listOf(Action.EPISODES, Action.NEXT_EPISODE, Action.AUDIO_SUBS, Action.SOURCES, Action.MORE), row)
    }

    @Test
    fun theLastEpisodeLosesNextEpisode() {
        val row = TvPlayerActions.order(live = false, series = true, hasNext = false, stremio = true, hasLast = false)
        assertEquals(listOf(Action.EPISODES, Action.AUDIO_SUBS, Action.SOURCES, Action.MORE), row)
    }

    @Test
    fun anIptvFilmHasAudioSubtitlesAndMoreOnly() {
        val row = TvPlayerActions.order(live = false, series = false, hasNext = false, stremio = false, hasLast = true)
        // hasLast means nothing for a film.
        assertEquals(listOf(Action.AUDIO_SUBS, Action.MORE), row)
    }

    @Test
    fun aStremioFilmHasSources() {
        val row = TvPlayerActions.order(live = false, series = false, hasNext = false, stremio = true, hasLast = false)
        assertEquals(listOf(Action.AUDIO_SUBS, Action.SOURCES, Action.MORE), row)
    }

    @Test
    fun liveTvHasChannelsBackToFavouriteAndAudioSubtitles() {
        val row = TvPlayerActions.order(live = true, series = true, hasNext = true, stremio = false, hasLast = true)
        // series / hasNext mean nothing for live TV.
        assertEquals(listOf(Action.CHANNELS, Action.LAST_CHANNEL, Action.FAVOURITE, Action.AUDIO_SUBS, Action.MORE), row)
    }

    @Test
    fun liveTvWithoutALastChannel() {
        val row = TvPlayerActions.order(live = true, series = false, hasNext = false, stremio = false, hasLast = false)
        assertEquals(listOf(Action.CHANNELS, Action.FAVOURITE, Action.AUDIO_SUBS, Action.MORE), row)
    }

    @Test
    fun aPastedLinkCanBeNeitherAFavouriteNorAListWhenAlone() {
        val row = TvPlayerActions.order(live = true, series = false, hasNext = false, stremio = false, hasLast = false, favourite = false, channels = false)
        assertEquals(listOf(Action.AUDIO_SUBS, Action.MORE), row)
    }

    @Test
    fun moreIsAlwaysLastAndTheRowNeverPassesSevenStops() {
        for (live in listOf(true, false)) for (series in listOf(true, false)) for (next in listOf(true, false))
            for (stremio in listOf(true, false)) for (last in listOf(true, false)) for (fav in listOf(true, false)) {
                val row = TvPlayerActions.order(live, series, next, stremio, last, fav)
                assertEquals(Action.MORE, row.last())
                assertEquals(1, row.count { it == Action.MORE })
                assertEquals(row.size, row.distinct().size)
                // + the play / pause circle
                assertTrue("${row.size + 1} stops", row.size + 1 <= TvPlayerActions.MAX_STOPS)
            }
    }

    // ── More ──

    @Test
    fun moreHoldsTheRestWithSpeedOnlyForVodAndCastOnlyWhenTheTvCan() {
        assertEquals(
            listOf(MoreItem.QUALITY, MoreItem.SOUND, MoreItem.SPEED, MoreItem.PICTURE_SHAPE, MoreItem.SLEEP_TIMER, MoreItem.STREAM_INFO),
            TvPlayerActions.more(live = false, cast = false),
        )
        assertEquals(
            listOf(MoreItem.QUALITY, MoreItem.SOUND, MoreItem.PICTURE_SHAPE, MoreItem.SLEEP_TIMER, MoreItem.STREAM_INFO, MoreItem.CAST),
            TvPlayerActions.more(live = true, cast = true),
        )
        assertEquals(MoreItem.CHAPTERS, TvPlayerActions.more(live = false, cast = false, chapters = true).first())
    }

    // ── Focus after a rebuild ──

    @Test
    fun theFocusedPillKeepsFocusWhileItIsThere() {
        val row = listOf(Action.CHANNELS, Action.FAVOURITE, Action.AUDIO_SUBS, Action.MORE)
        assertEquals(Action.FAVOURITE, TvPlayerActions.refocus(Action.FAVOURITE, row))
        // Next episode went (the finale is playing now): play / pause takes it.
        assertNull(TvPlayerActions.refocus(Action.NEXT_EPISODE, listOf(Action.AUDIO_SUBS, Action.MORE)))
        assertNull(TvPlayerActions.refocus(null, row))
    }

    // ── Channel numbers ──

    @Test
    fun digitsComeFromTheRemoteAndTheNumberPad() {
        assertEquals(0, TvPlayerActions.digitOf(KeyEvent.KEYCODE_0))
        assertEquals(7, TvPlayerActions.digitOf(KeyEvent.KEYCODE_7))
        assertEquals(9, TvPlayerActions.digitOf(KeyEvent.KEYCODE_NUMPAD_9))
        assertNull(TvPlayerActions.digitOf(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(TvPlayerActions.digitOf(KeyEvent.KEYCODE_MEDIA_NEXT))
    }

    @Test
    fun typingBuildsANumberAndAFifthDigitStartsAgain() {
        var t = ""
        t = TvPlayerActions.typeDigit(t, 1)
        t = TvPlayerActions.typeDigit(t, 2)
        assertEquals("12", t)
        t = TvPlayerActions.typeDigit("1234", 5)
        assertEquals("5", t)
    }

    @Test
    fun aNumberNamesItsPlaceInTheList() {
        assertEquals(11, TvPlayerActions.channelIndex("12", 120))
        assertEquals(0, TvPlayerActions.channelIndex("01", 120))
        assertNull(TvPlayerActions.channelIndex("0", 120))
        assertNull(TvPlayerActions.channelIndex("121", 120))
        assertNull(TvPlayerActions.channelIndex("", 120))
    }

    @Test
    fun aNumberIsCompleteWhenNoLongerOneExists() {
        // 1 could still be 1x or 1xx in a list of 120.
        assertFalse(TvPlayerActions.numberComplete("1", 120))
        assertFalse(TvPlayerActions.numberComplete("12", 120))
        // 13x doesn't exist.
        assertTrue(TvPlayerActions.numberComplete("13", 120))
        assertTrue(TvPlayerActions.numberComplete("120", 120))
        assertTrue(TvPlayerActions.numberComplete("5", 9))
        assertTrue(TvPlayerActions.numberComplete("1000", 50_000))
        assertFalse(TvPlayerActions.numberComplete("", 120))
    }

    // ── The next card's countdown ──

    @Test
    fun noCountdownWithAutoplayOff() {
        assertEquals(0L, TvPlayerActions.nextCountdownMs(autoplay = false, creditsKnown = true, leftMs = 90_000, speed = 1f))
    }

    @Test
    fun knownCreditsCountTenSeconds() {
        assertEquals(10_000L, TvPlayerActions.nextCountdownMs(autoplay = true, creditsKnown = true, leftMs = 90_000, speed = 1f))
        // Less left than that: what is left.
        assertEquals(6_000L, TvPlayerActions.nextCountdownMs(autoplay = true, creditsKnown = true, leftMs = 6_000, speed = 1f))
    }

    @Test
    fun guessedCreditsCountToTheEndAtThePlayingSpeed() {
        assertEquals(60_000L, TvPlayerActions.nextCountdownMs(autoplay = true, creditsKnown = false, leftMs = 60_000, speed = 1f))
        assertEquals(30_000L, TvPlayerActions.nextCountdownMs(autoplay = true, creditsKnown = false, leftMs = 60_000, speed = 2f))
        // Never so short it can't be read.
        assertEquals(3_000L, TvPlayerActions.nextCountdownMs(autoplay = true, creditsKnown = false, leftMs = 500, speed = 1f))
    }

    // ── Next season, finished saves ──

    @Test
    fun aFinaleOffersTheNextSeason() {
        assertTrue(TvPlayerActions.opensNextSeason(1, 2))
        assertFalse(TvPlayerActions.opensNextSeason(2, 2))
        // Specials (season 0) after a season, or seasons not known: "Next episode".
        assertFalse(TvPlayerActions.opensNextSeason(3, 0))
        assertFalse(TvPlayerActions.opensNextSeason(null, 2))
        assertFalse(TvPlayerActions.opensNextSeason(1, null))
    }

    @Test
    fun leavingAtTheKnownCreditsCountsAsFinished() {
        // 44 min of a 50 min episode, credits from 43:00.
        assertTrue(TvPlayerActions.savesAsFinished(44 * 60_000L, 50 * 60_000L, 43 * 60_000L, finished = false, dozing = false))
        // Before the credits: a resume point as usual.
        assertFalse(TvPlayerActions.savesAsFinished(40 * 60_000L, 50 * 60_000L, 43 * 60_000L, finished = false, dozing = false))
        // No credits known.
        assertFalse(TvPlayerActions.savesAsFinished(44 * 60_000L, 50 * 60_000L, null, finished = false, dozing = false))
    }

    @Test
    fun rollingOnFromTheCardCountsAsFinished() {
        // Play now on a guessed card (no credits known), 93% in.
        assertTrue(TvPlayerActions.savesAsFinished(46_500L, 50_000L, null, finished = true, dozing = false))
        // The last 5% the repository already counts: nothing to change.
        assertFalse(TvPlayerActions.savesAsFinished(48_000L, 50_000L, null, finished = true, dozing = false))
    }

    @Test
    fun aDozeKeepsThePlaceAsLeft() {
        assertFalse(TvPlayerActions.savesAsFinished(44 * 60_000L, 50 * 60_000L, 43 * 60_000L, finished = true, dozing = true))
        assertFalse(TvPlayerActions.savesAsFinished(1_000L, 0L, null, finished = true, dozing = false))
    }

    // ── Up next ──

    @Test
    fun upNextIsSavedForAShowRowOrAStremioEpisode() {
        assertTrue(TvPlayerActions.savesUpNext("http://x/series/u/p/12.mkv", 42L))
        // Opened from TV Search: no row, but the key finds the show.
        assertTrue(TvPlayerActions.savesUpNext("stremio:series:tt0944947:1:2", null))
        assertTrue(TvPlayerActions.savesUpNext("stremio:series:kitsu:7442:5", null))
        assertFalse(TvPlayerActions.savesUpNext("stremio:movie:tt0111161", null))
        assertFalse(TvPlayerActions.savesUpNext("http://x/movie/u/p/1.mkv", null))
    }

    @Test
    fun stremioEpisodesAreToldFromShows() {
        assertTrue(TvPlayerActions.isStremioEpisode("stremio:series:tt0944947:1:2"))
        assertTrue(TvPlayerActions.isStremioEpisode("stremio:series:tmdb:1399:1:2"))
        assertTrue(TvPlayerActions.isStremioEpisode("stremio:series:kitsu:7442:5"))
        assertFalse(TvPlayerActions.isStremioEpisode("stremio:series:tt0944947"))
        assertFalse(TvPlayerActions.isStremioEpisode("stremio:series:kitsu:7442"))
        assertFalse(TvPlayerActions.isStremioEpisode("stremio:movie:tt0111161"))
        assertFalse(TvPlayerActions.isStremioEpisode("http://x/1.ts"))
    }

    // ── The header's line ──

    @Test
    fun liveShowsWhatIsOnElseTheGroup() {
        assertEquals("News at Nine", TvPlayerActions.headerLine(true, null, false, null, "UK | News", "News at Nine"))
        assertEquals("UK | News", TvPlayerActions.headerLine(true, null, false, null, "UK | News", null))
    }

    @Test
    fun anEpisodeShowsItsCode() {
        assertEquals("S1 E3 · Pilot", TvPlayerActions.headerLine(false, "S1 E3 · Pilot", false, "4K · Torrentio", "Show · Season 1", null))
    }

    @Test
    fun aStremioFilmShowsTheSourcePlayingNotTheStaleQueueLine() {
        assertEquals("1080p · WEB-DL · Comet", TvPlayerActions.headerLine(false, null, true, "1080p · WEB-DL · Comet", "4K · Torrentio", null))
        // Not known yet: its queue line.
        assertEquals("2021 · 2h 35m · Sci-Fi", TvPlayerActions.headerLine(false, null, true, null, "2021 · 2h 35m · Sci-Fi", null))
    }

    @Test
    fun anIptvFilmShowsItsLineAndBlankIsNone() {
        assertEquals("Action", TvPlayerActions.headerLine(false, null, false, "ignored", "Action", null))
        assertNull(TvPlayerActions.headerLine(false, null, false, null, "  ", null))
    }

    @Test
    fun speedsReadWithoutTrailingZeros() {
        assertEquals("1", TvPlayerActions.speedText(1f))
        assertEquals("1.25", TvPlayerActions.speedText(1.25f))
        assertEquals("0.5", TvPlayerActions.speedText(0.5f))
        assertEquals("2", TvPlayerActions.speedText(2f))
    }
}
