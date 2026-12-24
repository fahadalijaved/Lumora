package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamInfoTest {
    private fun torrent(name: String, title: String, addon: String = "Addon") = StreamItem(
        addonName = addon, name = name, title = title, url = null, infoHash = "a".repeat(40),
        ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    private fun link(name: String, title: String, addon: String = "Addon") = StreamItem(
        addonName = addon, name = name, title = title, url = "https://debrid.example/${title.hashCode()}.mkv", infoHash = null,
        ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    private fun ranked(list: List<StreamItem>) = list.map { it to StreamInfo.of(it) }.sortedWith(StreamInfo.BEST_FIRST).map { it.first }

    @Test fun readsReleaseDetails() {
        val i = StreamInfo.of(torrent("Addon\n2160p", "Movie.2024.2160p.BluRay.REMUX.HDR.DV.Atmos 👤 120 💾 58.3 GB ⚙️ Site"))
        assertEquals("4K", i.quality)
        assertEquals(6, i.release)
        assertTrue(i.tags.containsAll(listOf("DV", "HDR", "REMUX", "Atmos")))
        assertEquals(120, i.seeds)
        assertEquals(58_300_000_000L, i.sizeBytes)
        assertEquals("Movie.2024.2160p.BluRay.REMUX.HDR.DV.Atmos", i.title)
        assertEquals("Site", i.origin)
    }

    @Test fun ordersBestFirst() {
        val list = listOf(
            torrent("A\n1080p", "Movie.1080p.WEBRip 👤 900 💾 2.1 GB"),
            torrent("A\n1080p", "Movie.1080p.BluRay 👤 40 💾 5 GB"),
            torrent("A\n720p", "Movie.720p.BluRay 👤 2000 💾 1.2 GB"),
            torrent("A\n1080p", "Movie.1080p.BluRay 👤 30 💾 15 GB"),
            torrent("A\n2160p", "Movie.2160p.WEB-DL 👤 10 💾 20 GB"),
        )
        val sorted = ranked(list).map { StreamInfo.of(it) }
        assertEquals(listOf(4, 3, 3, 3, 2), sorted.map { it.resolution })
        // Same resolution and release: the better-seeded torrent first (40 before 30), then WEBRip.
        assertEquals(listOf(40, 30, 900), sorted.drop(1).take(3).map { it.seeds })
    }

    @Test fun readsTheDebridCacheMarks() {
        assertEquals(true, StreamInfo.cachedOf("[RD+] Torrentio\n4k"))
        assertEquals(false, StreamInfo.cachedOf("[RD download] Torrentio\n4k"))
        assertEquals(true, StreamInfo.cachedOf("[TB+] Torrentio\n1080p"))
        assertEquals(true, StreamInfo.cachedOf("[RD⚡] Comet 2160p"))
        assertEquals(false, StreamInfo.cachedOf("[RD⬇️] Comet 2160p"))
        assertEquals(false, StreamInfo.cachedOf("MediaFusion | RD ⏳ 4K"))
        assertNull(StreamInfo.cachedOf("Torrentio\n4k"))
    }

    @Test fun anUncachedDebridLinkAndAPoorlySeededTorrentSink() {
        val uncached4k = link("[RD download] Torrentio\n4k", "Movie.2160p.BluRay.REMUX 💾 60 GB")
        val cached1080 = link("[RD+] Torrentio\n1080p", "Movie.1080p.BluRay 💾 12 GB")
        val dying4k = torrent("Torrentio\n4k", "Movie.2160p.BluRay 👤 2 💾 50 GB")
        val healthy720 = torrent("Torrentio\n720p", "Movie.720p.WEB-DL 👤 300 💾 2 GB")
        val order = ranked(listOf(uncached4k, dying4k, healthy720, cached1080))
        assertEquals(listOf(cached1080, healthy720, dying4k, uncached4k), order)
    }

    @Test fun theOneOrderPutsTheCapAndThePinsFirst() {
        val p = FakePrefs()
        p.edit().putString(SourcePrefs.KEY_MAX_QUALITY, "1080").putStringSet(SourcePrefs.KEY_PINNED, setOf("Comet")).apply()
        val fourK = link("[RD+] Torrentio\n4k", "Movie.2160p.BluRay", addon = "Torrentio")
        val hd = link("[RD+] Torrentio\n1080p", "Movie.1080p.BluRay", addon = "Torrentio")
        val pinnedHd = link("[RD⚡] Comet 1080p", "Movie.1080p.WEBRip", addon = "Comet")
        val cam = link("[RD+] Torrentio\n1080p", "Movie.1080p.CAM", addon = "Torrentio")
        assertEquals("within 1080p first, the pinned addon first in it, camera copies out",
            listOf(pinnedHd, hd), SourcePrefs.rank(p, listOf(fourK, cam, hd, pinnedHd)))
        // Pinned first is a switch.
        p.edit().putBoolean(SourcePrefs.KEY_PREFER_PINNED, false).apply()
        assertEquals(listOf(hd, pinnedHd), SourcePrefs.rank(p, listOf(fourK, cam, hd, pinnedHd)))
        assertTrue(SourcePrefs.rank(p, listOf(fourK)).isEmpty())
        assertTrue(!SourcePrefs.automatic(p, fourK, false))
        assertTrue(SourcePrefs.rank(p, listOf(cam)).isEmpty())
        val (shown, hidden) = SourcePrefs.visible(p, listOf(cam).map { it to StreamInfo.of(it) })
        assertTrue(shown.isEmpty())
        assertEquals(1, hidden)
        assertEquals(cam, SourcePrefs.visible(p, listOf(cam to StreamInfo.of(cam)), reveal = true).first.single().first)
        p.edit().putBoolean(SourcePrefs.KEY_HIDE_CAM, false).apply()
        assertEquals(listOf(cam), SourcePrefs.rank(p, listOf(cam)))
    }

    @Test fun presentationKeepsTheEpisodeAndLeavesTheSourceIntact() {
        val info = StreamInfo.of(link("4K", "Film.S01E05.2160p.BluRay.Group"))
        assertEquals("Film S01E05 Group", info.displayTitle)
        assertEquals("Film.S01E05.2160p.BluRay.Group", info.title)
    }

    @Test fun theOrderKeepsTheSortContract() {
        // Torrents, direct links and app links mixed: TimSort throws if the order isn't consistent.
        val mixed = (1..60).map { n ->
            when (n % 3) {
                0 -> torrent("A\n1080p", "Movie.1080p.BluRay 👤 ${n * 7 % 50} 💾 ${n % 9 + 1} GB")
                1 -> link("[RD+] A\n1080p", "Movie.1080p.BluRay 💾 ${n % 7 + 1} GB")
                else -> StreamItem(
                    addonName = "A", name = "A\n1080p", title = "Movie.1080p.BluRay 💾 ${n % 5 + 1} GB", url = null, infoHash = null,
                    ytId = null, externalUrl = "https://app.example/$n", headers = emptyMap(), bingeGroup = null, filename = null,
                )
            }
        }
        repeat(20) { ranked(mixed.shuffled()) }
    }

    @Test fun `codec, audio, channels, languages and 3D are read from the release`() {
        val a = StreamInfo.of(link("Torrentio\n4k HDR", "Show.S01E01.2160p.WEB-DL.DDP5.1.Atmos.HEVC-GRP\n👤 54 💾 6.1 GB\n🇬🇧 / 🇮🇹"))
        assertEquals("HEVC", a.codec)
        assertEquals("DD+", a.audio)
        assertEquals("5.1", a.channels)
        assertEquals(listOf("en", "it"), a.languages)
        assertTrue(a.hdr)
        val b = StreamInfo.of(link("Comet", "Film.2019.1080p.BluRay.x264.TrueHD.7.1.MULTi.3D.HSBS"))
        assertEquals("H.264", b.codec)
        assertEquals("TrueHD", b.audio)
        assertEquals("7.1", b.channels)
        assertEquals(listOf("multi"), b.languages)
        assertTrue(b.threeD)
        val c = StreamInfo.of(link("X", "Film.2020.720p.WEBRip.AV1.Opus"))
        assertEquals("AV1", c.codec)
        assertEquals("Opus", c.audio)
        assertNull(c.channels)
        assertFalse(c.threeD)
    }

    @Test fun filtersSortAndTorrentRulesApplyToEveryPick() {
        val p = FakePrefs()
        val big = link("[RD+] A\n4k", "Movie.2160p.BluRay.REMUX.HEVC 💾 60 GB")
        val hevc = link("[RD+] A\n1080p", "Movie.1080p.BluRay.x265 💾 4 GB")
        val dubbed = link("[RD+] A\n1080p", "Movie.1080p.WEB-DL.Hindi 💾 3 GB")
        val seeded = torrent("A\n1080p", "Movie.1080p.WEB-DL 👤 900 💾 2 GB")
        val all = listOf(big, hevc, dubbed, seeded)
        // Torrents on (the phone's default; the TV app's default is off, so the test says it).
        p.edit().putBoolean(SourcePrefs.KEY_TORRENTS, true)
            .putString(SourcePrefs.KEY_MAX_SIZE, "20").putStringSet(SourcePrefs.KEY_HIDE, setOf("hevc"))
            .putString(SourcePrefs.KEY_EXCLUDE_WORDS, "hindi").apply()
        assertEquals(listOf(seeded), SourcePrefs.rank(p, all))
        // Torrents off: they never come back, even with nothing else left (the filters then give way).
        p.edit().putBoolean(SourcePrefs.KEY_TORRENTS, false).apply()
        assertEquals(setOf(big, hevc, dubbed), SourcePrefs.rank(p, all).toSet())
        // Wi-Fi only: off on mobile data, on at home.
        p.edit().putBoolean(SourcePrefs.KEY_TORRENTS, true).putBoolean(SourcePrefs.KEY_TORRENTS_WIFI_ONLY, true).apply()
        assertEquals(listOf(seeded), SourcePrefs.rank(p, all, metered = false))
        assertTrue(SourcePrefs.rank(p, all, metered = true).none { it.torrent })
        // Sort by size: the largest first (filters off).
        p.edit().clear().apply()
        p.edit().putString(SourcePrefs.KEY_SORT, SourcePrefs.SORT_SIZE).apply()
        assertEquals(big, SourcePrefs.rank(p, all).first())
    }

    @Test fun aTorrentThatDoesntFitComesLastAndIsNeverPicked() {
        val big = torrent("4K", "Film 2160p WEB-DL\n💾 20 GB"); val small = torrent("1080p", "Film 1080p WEB-DL\n💾 700 MB"); val bigLink = link("4K", "Film 2160p WEB-DL\n💾 20 GB")
        val before = SourcePrefs.freeBytes
        try {
            val p = FakePrefs()
            SourcePrefs.freeBytes = { 5_000_000_000L }
            assertTrue("a part of it at a time", SourcePrefs.automatic(p, big, metered = false))
            // No room even for a part of the big one; the small one fits.
            SourcePrefs.freeBytes = { 900_000_000L }
            val order = listOf(big, small).map { it to StreamInfo.of(it) }.sortedWith(SourcePrefs.comparator(p, emptySet())).map { it.first }
            assertEquals(listOf(small, big), order)
            assertFalse(SourcePrefs.automatic(p, big, metered = false))
            assertTrue(SourcePrefs.automatic(p, small, metered = false))
            assertTrue("a link streams, whatever its size", SourcePrefs.automatic(p, bigLink, metered = false))
            assertTrue("a size nobody gave", SourcePrefs.fits(torrent("1080p", "Film 1080p"), StreamInfo.of(torrent("1080p", "Film 1080p"))))
            SourcePrefs.freeBytes = { null }
            assertTrue("free space not known", SourcePrefs.automatic(p, big, metered = false))
        } finally {
            SourcePrefs.freeBytes = before
        }
    }
}
