package com.fahadali.lumora.player

import com.fahadali.lumora.player.PlayerActions.Id
import com.fahadali.lumora.player.PlayerActions.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lumora Cinematic, D-07: the phone player's labelled action row and its More. */
class PlayerActionsTest {

    /** What a queued Stremio episode offers (several qualities, autoplay's Next episode). */
    private val episode = listOf(
        Id.NEXT, Id.EPISODES, Id.SUBTITLES, Id.AUDIO, Id.SOURCES, Id.SPEED, Id.QUALITY,
        Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.ASPECT,
    )

    @Test fun aQueueEpisodeUnfoldedOrOnItsSideTakesSixThenMore() {
        val s = PlayerActions.split(episode, 900)
        assertEquals(listOf(Id.NEXT, Id.EPISODES, Id.SUBTITLES, Id.AUDIO, Id.SOURCES, Id.SPEED), s.row)
        assertEquals(listOf(Id.QUALITY, Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.ASPECT), s.more)
    }

    @Test fun aQueueEpisodeOnTheCoverScreenTakesFourThenMore() {
        val s = PlayerActions.split(episode, 384)
        assertEquals(listOf(Id.NEXT, Id.EPISODES, Id.SUBTITLES, Id.AUDIO), s.row)
        // What didn't fit comes first in More, in priority order, then the ones that always live there.
        assertEquals(listOf(Id.SOURCES, Id.SPEED, Id.QUALITY, Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.ASPECT), s.more)
    }

    @Test fun theOrderIsThePriorityWhateverOrderTheyComeIn() {
        val s = PlayerActions.split(episode.reversed() + Id.AUDIO, 900)
        assertEquals(PlayerActions.split(episode, 900), s)
    }

    @Test fun aFilmWithOneQualityHasNoQualityAction() {
        val film = listOf(Id.SUBTITLES, Id.AUDIO, Id.SOURCES, Id.SPEED, Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.ASPECT)
        val narrow = PlayerActions.split(film, 384)
        assertEquals(listOf(Id.SUBTITLES, Id.AUDIO, Id.SOURCES, Id.SPEED), narrow.row)
        assertFalse(Id.QUALITY in narrow.row || Id.QUALITY in narrow.more)
        val wide = PlayerActions.split(film, 854)
        assertEquals(listOf(Id.SUBTITLES, Id.AUDIO, Id.SOURCES, Id.SPEED), wide.row)
        assertEquals(listOf(Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.ASPECT), wide.more)
    }

    @Test fun liveWithAGuideAndALastChannel() {
        val live = listOf(
            Id.CHANNELS, Id.SUBTITLES, Id.AUDIO, Id.GUIDE, Id.LAST_CHANNEL,
            Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.MULTIVIEW, Id.ASPECT,
        )
        val wide = PlayerActions.split(live, 854)
        assertEquals(listOf(Id.CHANNELS, Id.SUBTITLES, Id.AUDIO, Id.GUIDE, Id.LAST_CHANNEL), wide.row)
        assertEquals(listOf(Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.OPEN_IN, Id.MULTIVIEW, Id.ASPECT), wide.more)
        val narrow = PlayerActions.split(live, 384)
        assertEquals(listOf(Id.CHANNELS, Id.SUBTITLES, Id.AUDIO, Id.GUIDE), narrow.row)
        assertEquals(Id.LAST_CHANNEL, narrow.more.first())
    }

    @Test fun catchUpPutsFromStartAndBackToLiveBeforeTheLastChannel() {
        val s = PlayerActions.split(listOf(Id.LAST_CHANNEL, Id.BACK_TO_LIVE, Id.FROM_START, Id.SUBTITLES), 900)
        assertEquals(listOf(Id.SUBTITLES, Id.FROM_START, Id.BACK_TO_LIVE, Id.LAST_CHANNEL), s.row)
    }

    @Test fun everythingFittingHasNoMore() {
        val s = PlayerActions.split(listOf(Id.AUDIO, Id.SUBTITLES), 384)
        assertEquals(listOf(Id.SUBTITLES, Id.AUDIO), s.row)
        assertTrue(s.more.isEmpty())
        assertEquals(listOf(Slot.Action(Id.SUBTITLES), Slot.Action(Id.AUDIO)), PlayerActions.slots(s))
        // Exactly the row's room is still no More.
        val four = PlayerActions.split(listOf(Id.NEXT, Id.EPISODES, Id.SUBTITLES, Id.AUDIO), 384)
        assertTrue(four.more.isEmpty())
        assertFalse(Slot.More in PlayerActions.slots(four))
    }

    @Test fun moreIsAlwaysLastAndOnlyOnce() {
        val inputs = listOf(
            episode to 384, episode to 900,
            listOf(Id.SUBTITLES, Id.BOOST) to 900,
            listOf(Id.ASPECT) to 384,
            Id.entries.toList() to 639, Id.entries.toList() to 640,
        )
        for ((available, width) in inputs) {
            val split = PlayerActions.split(available, width)
            val slots = PlayerActions.slots(split)
            assertEquals(1, slots.count { it == Slot.More })
            assertEquals(Slot.More, slots.last())
            assertTrue(slots.size - 1 <= PlayerActions.capacity(width))
        }
    }

    @Test fun aspectBoostAndSleepAreAlwaysInMoreEvenWithRoom() {
        val s = PlayerActions.split(listOf(Id.ASPECT, Id.SUBTITLES, Id.SLEEP, Id.BOOST), 900)
        assertEquals(listOf(Id.SUBTITLES), s.row)
        assertEquals(listOf(Id.BOOST, Id.SLEEP, Id.ASPECT), s.more)
        for (id in PlayerActions.ALWAYS_MORE) {
            val alone = PlayerActions.split(listOf(id), 2000)
            assertTrue(alone.row.isEmpty())
            assertEquals(listOf(id), alone.more)
            assertEquals(listOf<Slot>(Slot.More), PlayerActions.slots(alone))
        }
    }

    /** R3-06 (P64): a torrent offers no Open in (its link is Lumora's own server); More keeps the rest in order. */
    @Test fun aTorrentHasNoOpenInAndMoreKeepsItsOrder() {
        val torrent = episode - Id.OPEN_IN
        val s = PlayerActions.split(torrent, 384)
        assertFalse(Id.OPEN_IN in s.row || Id.OPEN_IN in s.more)
        assertEquals(listOf(Id.SOURCES, Id.SPEED, Id.QUALITY, Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.ASPECT), s.more)
    }

    /** R3-06 (P66): a channel alone in its group still offers Channels (the list switches groups), first in the row. */
    @Test fun aChannelAloneInItsGroupStillHasChannelsFirst() {
        val alone = listOf(Id.SUBTITLES, Id.AUDIO, Id.CHANNELS, Id.STREAM_INFO, Id.OPEN_IN, Id.MULTIVIEW)
        val s = PlayerActions.split(alone, 384)
        assertEquals(listOf(Id.CHANNELS, Id.SUBTITLES, Id.AUDIO), s.row)
        assertEquals(listOf(Id.STREAM_INFO, Id.OPEN_IN, Id.MULTIVIEW), s.more)
    }

    @Test fun sixFromSixHundredFortyDpFourBelow() {
        assertEquals(4, PlayerActions.capacity(639))
        assertEquals(6, PlayerActions.capacity(640))
        assertEquals(4, PlayerActions.capacity(384))
        assertEquals(6, PlayerActions.capacity(802))
    }

    @Test fun nothingAvailableIsAnEmptyRow() {
        val s = PlayerActions.split(emptyList(), 384)
        assertTrue(s.row.isEmpty() && s.more.isEmpty())
        assertTrue(PlayerActions.slots(s).isEmpty())
    }

    @Test fun theFullestLabelThatFitsElseTheLast() {
        // "Subtitles · EN" (92px) is too wide for a 70px slot; "EN" (16px) fits.
        assertEquals(1, PlayerActions.fitting(floatArrayOf(92f, 16f), 70f))
        assertEquals(0, PlayerActions.fitting(floatArrayOf(92f, 16f), 120f))
        assertEquals(0, PlayerActions.fitting(floatArrayOf(70f, 16f), 70f))
        // Nothing fits: the shortest (last) one, which ellipsizes.
        assertEquals(1, PlayerActions.fitting(floatArrayOf(92f, 80f), 40f))
        assertEquals(0, PlayerActions.fitting(floatArrayOf(), 40f))
    }

    @Test fun slotsShareTheRowButNeverGoUnderTheirNarrowest() {
        // The cover screen on its side: 822dp of row at density 2.8125, seven slots.
        assertEquals(330, PlayerActions.slotWidth(2312, 7, 180))
        // A narrow window: the slots keep their 64dp and the row is as wide as they are.
        assertEquals(180, PlayerActions.slotWidth(900, 7, 180))
        assertEquals(180, PlayerActions.slotWidth(900, 0, 180))
        // Three actions on the unfolded screen stay a centred group: capped (120dp at 2.8125 = 337px).
        assertEquals(337, PlayerActions.slotWidth(2188, 3, 180, 337))
        // The cap never takes a slot under its narrowest.
        assertEquals(180, PlayerActions.slotWidth(900, 7, 180, 100))
    }
}
