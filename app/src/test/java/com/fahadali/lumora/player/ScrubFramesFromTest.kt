package com.fahadali.lumora.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which links the timeline's little pictures are read from. */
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

    @Test fun theNearestStandsInUntilTheSpotsOwnIsThere() {
        org.junit.Assert.assertEquals(null, ScrubText.nearest(10, emptyList()))
        org.junit.Assert.assertEquals(12L, ScrubText.nearest(10, listOf(2, 12, 40)))
        org.junit.Assert.assertEquals(10L, ScrubText.nearest(10, listOf(9, 10, 11)))
    }

    @Test fun aFilmIsCoveredEarly() {
        val two = 2 * 60 * 60_000L
        val s = ScrubText.spread(two, 16)
        org.junit.Assert.assertEquals(16, s.toSet().size)
        org.junit.Assert.assertEquals("the middle, then the quarters", listOf(360L, 180L, 540L), s.take(3))
        assertTrue(s.all { it > 0 && it < ScrubText.bucket(two) })
        assertTrue("a short film ends too", ScrubText.spread(60_000, 16).size <= 6)
    }
}
