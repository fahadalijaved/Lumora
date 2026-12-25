package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which films follow the finger on the timeline, and how ([LiveScrub]). */
class ScrubFramesFromTest {
    @Test fun aFilmsOwnFile() {
        for (u in listOf("https://host.example/dl/film.mkv", "http://host.example:8080/a/b?token=x.m3u8", "https://user:pw@host.example/film.mp4#t"))
            assertTrue(u, ScrubText.framesFrom(u))
    }

    @Test fun notPiecesNotOurTorrentsNotFiles() {
        for (u in listOf(
            "https://host.example/live/index.m3u8?x=1", "https://host.example/film.mpd", "https://host.example/film.ism/manifest",
            "http://127.0.0.1:39087/abc/film.mkv", "http://localhost:80/film.mkv", "http://[::1]/film.mkv", "/storage/film.mkv", "content://x/1", "rtsp://host/film",
        )) assertFalse(u, ScrubText.framesFrom(u))
    }

    @Test fun aDragNeverEndsTheFilm() {
        val dur = 100 * 60_000L
        assertEquals(dur - LiveScrub.END_ROOM_MS, LiveScrub.spot(dur, dur))
        assertEquals(0L, LiveScrub.spot(-9, dur))
        assertEquals("shorter than the room kept", 0L, LiveScrub.spot(2_000, 3_000))
    }

    @Test fun aPictureOnlyWhenTheFingerWentSomewhere() {
        val dur = 100 * 60_000L
        assertTrue("the first one always", LiveScrub.moves(-1, 0, dur))
        assertFalse(LiveScrub.moves(600_000, 605_000, dur))
        assertTrue(LiveScrub.moves(600_000, 590_000, dur))
        assertFalse("a second at least", LiveScrub.moves(10_000, 10_500, 60_000))
    }
}
