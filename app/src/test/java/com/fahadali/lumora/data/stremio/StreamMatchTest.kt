package com.fahadali.lumora.data.stremio

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Last source" and next-episode autoplay used to compare `url`, which is null for every torrent,
 * so `null == null` made any torrent look like the one remembered and a different release opened.
 */
class StreamMatchTest {

    private fun torrent(hash: String, fileIdx: Int? = null, binge: String? = null, addon: String = "Torrentio") =
        StreamItem(
            addonName = addon, name = "x", title = "y", url = null, infoHash = hash, ytId = null,
            externalUrl = null, headers = emptyMap(), bingeGroup = binge, filename = null, fileIdx = fileIdx,
        )

    private fun link(url: String, addon: String = "Comet") = StreamItem(
        addonName = addon, name = "x", title = "y", url = url, infoHash = null, ytId = null,
        externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    @Test fun twoUrllessTorrentsAreNotTheSame() {
        val a = torrent("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
        val b = torrent("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB")
        assertFalse("different torrents must not match", a.sameAs(b))
        assertTrue(a.sameAs(a))
    }

    @Test fun sameTorrentDifferentCaseMatches() {
        val lower = torrent("abcdef0123456789abcdef0123456789abcdef01")
        val upper = torrent("ABCDEF0123456789ABCDEF0123456789ABCDEF01")
        assertTrue(lower.sameAs(upper))
    }

    @Test fun samePackDifferentFileIsNotTheSame() {
        val hash = "abcdef0123456789abcdef0123456789abcdef01"
        assertFalse(torrent(hash, fileIdx = 1).sameAs(torrent(hash, fileIdx = 2)))
        assertTrue(torrent(hash, fileIdx = 2).sameAs(torrent(hash, fileIdx = 2)))
    }

    @Test fun directLinksCompareByUrl() {
        assertTrue(link("https://a/1.mkv").sameAs(link("https://a/1.mkv")))
        assertFalse(link("https://a/1.mkv").sameAs(link("https://a/2.mkv")))
    }

    @Test fun aTorrentNeverMatchesADirectLink() {
        assertFalse(torrent("abcdef0123456789abcdef0123456789abcdef01").sameAs(link("https://a/1.mkv")))
    }

    /** A season pack reused for the next episode: no exact match, so it falls through to bingeGroup. */
    @Test fun seasonPackFallsThroughToBingeGroup() {
        val watched = torrent("aaaa0123456789abcdef0123456789abcdef0101", binge = "torrentio|1080p|S02")
        val nextEpisodeSameePack = torrent("bbbb0123456789abcdef0123456789abcdef0202", binge = "torrentio|1080p|S02")
        assertFalse(watched.sameAs(nextEpisodeSameePack))
        assertEquals(watched.bingeGroup, nextEpisodeSameePack.bingeGroup)
        assertEquals(watched.addonName, nextEpisodeSameePack.addonName)
    }

    @Test fun keyIdentifiesTorrentByHashAndFile() {
        val hash = "ABCdef0123456789abcdef0123456789abcdef01"
        assertEquals("abcdef0123456789abcdef0123456789abcdef01:0", torrent(hash).key())
        assertEquals("abcdef0123456789abcdef0123456789abcdef01:3", torrent(hash, fileIdx = 3).key())
        assertEquals("https://a/1.mkv", link("https://a/1.mkv").key())
    }

    // ── magnet: and ytId answers used to be unplayable ──

    private fun parseOne(streamJson: String): StreamItem {
        val manifest = StremioClient.parseManifest(
            JsonParser.parseString(
                """{"id":"m","name":"Mock","version":"1.0.0","types":["movie"],"resources":["stream"]}""",
            ).asJsonObject,
        )
        // Parsed the same way StremioClient.streams does, without a network call.
        val o = JsonParser.parseString(streamJson).asJsonObject
        val rawUrl = o.get("url")?.takeIf { !it.isJsonNull }?.asString
        val magnet = rawUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
        val ytId = o.get("ytId")?.takeIf { !it.isJsonNull }?.asString
        return StreamItem(
            addonName = manifest.name,
            name = o.get("name")?.takeIf { !it.isJsonNull }?.asString,
            title = null,
            url = if (magnet != null) null else rawUrl,
            infoHash = o.get("infoHash")?.takeIf { !it.isJsonNull }?.asString ?: magnet?.let(::btih),
            ytId = ytId,
            externalUrl = ytId?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/watch?v=$it" },
            headers = emptyMap(),
            bingeGroup = null,
            filename = null,
            trackers = magnet?.let(::magnetTrackers)?.ifEmpty { null },
        )
    }

    @Test fun magnetLinkBecomesAPlayableTorrent() {
        val s = parseOne(
            """{"name":"T","url":"magnet:?xt=urn:btih:ABCDEF0123456789abcdef0123456789abcdef01""" +
                """&tr=udp%3A%2F%2Ftracker.one%3A1337%2Fannounce&tr=udp%3A%2F%2Ftracker.two%3A80"}""",
        )
        assertTrue("a magnet result has to be playable", s.playable)
        assertTrue(s.torrent)
        assertNull("the magnet url itself is not a direct link", s.url)
        assertEquals("ABCDEF0123456789abcdef0123456789abcdef01", s.infoHash)
        assertEquals(listOf("udp://tracker.one:1337/announce", "udp://tracker.two:80"), s.trackers)
    }

    @Test fun ytIdGetsAnOpenableAddress() {
        val s = parseOne("""{"name":"Trailer","ytId":"dQw4w9WgXcQ"}""")
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", s.externalUrl)
        assertFalse("still not something we can play ourselves", s.playable)
    }

    @Test fun btihReadsOnlyTheHash() {
        assertEquals("abc123", btih("magnet:?xt=urn:btih:abc123&dn=Name"))
        assertNull(btih("magnet:?dn=NoHash"))
    }
}
