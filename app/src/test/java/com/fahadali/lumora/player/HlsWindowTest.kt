package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pausing a channel that comes as a playlist: what its list forgets stays in ours, said as a player needs it. */
class HlsWindowTest {
    private val url = "https://tv.example.com/live/7/index.m3u8?token=a"

    private fun list(from: Int, count: Int = 3, extra: (Int) -> String = { "" }, head: String = "") =
        "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:$from\n$head" +
            (from until from + count).joinToString("") { "${extra(it)}#EXTINF:6.0,\npiece$it.ts\n" }

    private fun numbers(text: String) = HlsWindow.read(text, url).map { it.sequence.toInt() }

    @Test fun untilPausedTheListIsPassedOnAsItIs() {
        val w = HlsWindow()
        for (n in 10..14) { val t = list(n); assertSame(t, w.merge(t, url)) }
        assertEquals(listOf(14L, 15L, 16L), w.all.map { it.sequence })
    }

    @Test fun pausedTheForgottenPiecesStay() {
        val w = HlsWindow()
        w.merge(list(10), url)
        w.keeping = true
        w.merge(list(11), url)
        val given = w.merge(list(13), url)
        assertEquals((10..15).toList(), numbers(given))
        assertTrue(given, "#EXT-X-MEDIA-SEQUENCE:10\n" in given)
        assertTrue("one count only", Regex("#EXT-X-MEDIA-SEQUENCE").findAll(given).count() == 1)
        assertTrue("full addresses", "https://tv.example.com/live/7/piece10.ts" in given)
        assertTrue("#EXT-X-TARGETDURATION:6\n" in given)
    }

    @Test fun aKeySaidOnceIsSaidAgainForWhatItOpens() {
        val key = "#EXT-X-KEY:METHOD=AES-128,URI=\"k1.key\",IV=0x01\n"
        val w = HlsWindow()
        w.merge(list(10, extra = { if (it == 10) key else "" }), url)
        w.keeping = true
        val given = w.merge(list(13, extra = { if (it == 13) key.replace("k1", "k2") else "" }), url)
        val back = HlsWindow.read(given, url)
        assertEquals(listOf("k1", "k1", "k1", "k2", "k2", "k2"), back.map { Regex("/(k\\d)\\.key").find(it.key!!)!!.groupValues[1] })
        assertTrue("https://tv.example.com/live/7/k1.key" in given)
    }

    @Test fun breaksAreCountedOn() {
        val w = HlsWindow()
        w.merge(list(10, head = "#EXT-X-DISCONTINUITY-SEQUENCE:4\n", extra = { if (it == 11) "#EXT-X-DISCONTINUITY\n" else "" }), url)
        w.keeping = true
        // The break before piece 11 has left the provider's list: it is counted there now.
        val given = w.merge(list(12, head = "#EXT-X-DISCONTINUITY-SEQUENCE:5\n"), url)
        assertTrue(given, "#EXT-X-DISCONTINUITY-SEQUENCE:4\n" in given)
        assertEquals(listOf(4L, 5L, 5L, 5L, 5L), HlsWindow.read(given, url).map { it.breaks })
    }

    @Test fun aHoleOrANewCountStartsAfresh() {
        val w = HlsWindow().apply { keeping = true }
        w.merge(list(10), url)
        assertEquals("a hole", listOf(20, 21, 22), numbers(w.merge(list(20), url)))
        assertEquals("counted anew", listOf(1, 2, 3), numbers(w.merge(list(1), url)))
    }

    @Test fun onlyAsMuchAsIsStillNeeded() {
        val w = HlsWindow().apply { keeping = true }
        w.merge(list(10, count = 20), url)
        assertEquals((10..19).toList(), w.trim(60.0).map { it.sequence.toInt() })
        assertEquals(10, w.all.size)
    }

    @Test fun aServerThatLagsBehindLosesNothing() {
        val w = HlsWindow().apply { keeping = true }
        w.merge(list(10), url)
        w.merge(list(13), url)
        assertEquals("the older list adds nothing and takes nothing", (10..15).toList(), numbers(w.merge(list(12), url)))
        assertEquals((10..16).toList(), numbers(w.merge(list(14), url)))
    }

    @Test fun aPieceKeepsItsAddressWhenEveryListIsSignedAnew() {
        fun signed(from: Int, token: String) = list(from).replace(".ts", ".ts?sig=$token")
        val w = HlsWindow().apply { keeping = true }
        w.merge(signed(10, "a"), url)
        val given = HlsWindow.read(w.merge(signed(11, "b"), url), url)
        assertEquals(listOf("a", "a", "a", "b"), given.map { it.uri.substringAfter("sig=") })
    }

    @Test fun theTargetDurationIsFoundBehindTagsWeDontKnow() {
        val text = "#EXTM3U\n# made by a server\n#EXT-X-SERVER-CONTROL:HOLD-BACK=18\n#EXT-X-PROGRAM-DATE-TIME:2026-12-25T20:00:00Z\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:5\n#EXTINF:6,\na.ts\n"
        val w = HlsWindow().apply { keeping = true }
        val given = w.merge(text, url)
        assertTrue(given, "#EXT-X-TARGETDURATION:6\n" in given)
        assertTrue("before the first piece", given.indexOf("TARGETDURATION") < given.indexOf("EXTINF"))
        assertFalse(given, "SERVER-CONTROL" in given)
    }

    @Test fun whatCannotBeKeptIsLeftAlone() {
        assertFalse(HlsWindow.plainLive("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n"))
        assertFalse("a film", HlsWindow.plainLive(list(1) + "#EXT-X-ENDLIST\n"))
        assertFalse("low latency", HlsWindow.plainLive(list(1) + "#EXT-X-PART:DURATION=1,URI=\"p.ts\"\n"))
        assertTrue(HlsWindow.plainLive(list(1)))
        assertEquals(2, HlsWindow.qualities("#EXTM3U\n#EXT-X-STREAM-INF:B=1\na\n#EXT-X-STREAM-INF:B=2\nb\n"))
    }
}
