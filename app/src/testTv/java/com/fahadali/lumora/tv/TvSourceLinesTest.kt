package com.fahadali.lumora.tv

import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a source's row on the TV says ([TvSourceLines]). */
class TvSourceLinesTest {

    private fun source(name: String, title: String?, hash: String? = null) = StreamItem(
        addonName = "Lantern", name = name, title = title, url = if (hash == null) "https://example.com/a.mkv" else null, infoHash = hash,
        ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    private fun lines(s: StreamItem) = TvSourceLines.of(s, StreamInfo.of(s))

    @Test
    fun qualityAndSizeLeadThenWhatItIsMadeOf() {
        val l = lines(source("Lantern\n[RD+] 4K", "The.Example.2024.2160p.WEB-DL.DDP5.1.Atmos.HDR10+.H.265-FIELD\n\uD83D\uDC64 512 \uD83D\uDCBE 19.7 GB"))
        assertEquals("4K", l.badge)
        assertEquals("19.7 GB", l.size)
        assertEquals("HDR10+ · WEB-DL · Atmos · DD+ 5.1 · HEVC", l.facts)
        assertEquals("The.Example.2024.2160p.WEB-DL.DDP5.1.Atmos.HDR10+.H.265-FIELD", l.release)
        assertFalse(l.cam)
    }

    @Test
    fun aCameraCopySaysSoInTheTileAndNotTwice() {
        val l = lines(source("Lantern 1080p", "The.Example.2024.1080p.HDCAM.x264.AAC-LOUD\n\uD83D\uDCBE 1.9 GB"))
        assertTrue(l.cam)
        assertEquals("CAM", l.badge)
        assertEquals("AAC · H.264", l.facts)
    }

    @Test
    fun aSourceThatOnlyHasANameShowsItOnce() {
        val l = lines(source("Player", "Watch in the browser"))
        assertNull(l.badge)
        assertNull(l.size)
        assertEquals("Watch in the browser", l.facts)
        assertNull(l.release)
    }

    @Test
    fun aTorrentSaysP2p() {
        assertTrue(lines(source("Lantern 720p", "The.Example.720p.WEBRip.x264", hash = "abc")).facts!!.endsWith("P2P"))
    }
}
