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
}
