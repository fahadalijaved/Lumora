package com.fahadali.lumora.data.download

import com.fahadali.lumora.data.download.DownloadGate.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W6-DLFIX root cause 1: a direct download is DONE only when the file is the whole title. The old
 * rule (Stremio only, under 20 MiB, and under 60 s or unreadable under 5 MiB) let a ~5 MB file
 * through whenever MediaMetadataRetriever read 60 s or more from it (the head of an MKV names the
 * full runtime), or couldn't read it between 5 and 20 MiB; Xtream skipped it altogether.
 */
class DownloadGateTest {
    private val mb = 1_000_000L
    private val mib = 1024L * 1024
    private val hour = 3_600_000L

    @Test fun theWholeTitleIsOk() {
        assertEquals(Verdict.OK, DownloadGate.judge(2_100 * mb, 2_100 * mb, 2_100 * mb, 2 * hour, null, stremio = true))
        assertEquals(Verdict.OK, DownloadGate.judge(800 * mb, 800 * mb, null, 45 * 60_000L, 44 * 60_000L, stremio = false))
        // A length it can't read, but film-sized: the size alone can't be judged further.
        assertEquals(Verdict.OK, DownloadGate.judge(1_500 * mb, 0, null, null, null, stremio = true))
    }

    @Test fun fiveMegabytesForATwoGigabyteSourceIsNotTheTitle() {
        // The owner's "5.0 MB": the source advertised 2.1 GB.
        assertEquals(Verdict.ERROR_CLIP, DownloadGate.judge(5 * mb, 5 * mb, 2_100 * mb, 2 * hour, null, stremio = true))
        assertEquals(Verdict.BAD_FILE, DownloadGate.judge(5 * mb, 5 * mb, 2_100 * mb, 2 * hour, null, stremio = false))
        assertTrue(DownloadGate.tooSmallFor(5 * mb, 2_100 * mb))
    }

    @Test fun theHeadOfAFilmThatNamesItsRuntimeIsNotTheTitle() {
        // ~5 MB whose header says two hours (5.5 kbps): it passed the old rule (60 s or more).
        assertEquals(Verdict.ERROR_CLIP, DownloadGate.judge(5 * mb, 0, null, 2 * hour, null, stremio = true))
        assertEquals(Verdict.BAD_FILE, DownloadGate.judge(5 * mb, 5 * mb, null, 2 * hour, null, stremio = false))
    }

    @Test fun anUnreadableFileUnder20MibIsNotTheTitle() {
        // 6 MiB, unreadable: the old 5 MiB fallback let it through.
        assertNotEquals(Verdict.OK, DownloadGate.judge(6 * mib, 6 * mib, null, null, null, stremio = true))
        assertNotEquals(Verdict.OK, DownloadGate.judge(19 * mib, 0, null, null, null, stremio = false))
        assertEquals(Verdict.OK, DownloadGate.judge(21 * mib, 21 * mib, null, null, null, stremio = false))
    }

    @Test fun aThirtySecondClipIsAnErrorClipXtreamIncluded() {
        assertEquals(Verdict.ERROR_CLIP, DownloadGate.judge(3 * mb, 3 * mb, null, 30_000, null, stremio = true))
        assertEquals(Verdict.ERROR_CLIP, DownloadGate.judge(3 * mb, 3 * mb, null, 30_000, null, stremio = false))
        // The player's last-run rule: it ran 45 min last time, this is 10 min.
        assertEquals(Verdict.ERROR_CLIP, DownloadGate.judge(300 * mb, 300 * mb, null, 10 * 60_000L, 45 * 60_000L, stremio = true))
    }

    @Test fun aFileOfAnotherSizeThanTheServerSaidIsTruncated() {
        assertEquals(Verdict.TRUNCATED, DownloadGate.judge(1_000 * mb, 2_000 * mb, null, 2 * hour, null, stremio = true))
        assertEquals(Verdict.TRUNCATED, DownloadGate.judge(2_001 * mb, 2_000 * mb, null, 2 * hour, null, stremio = false))
    }

    @Test fun theToleranceIsWide() {
        // "2.1 GB" is read as 2.1e9 even when it meant GiB; a quarter of it is the floor.
        assertFalse(DownloadGate.tooSmallFor(2_254 * mb, 2_100 * mb))
        assertFalse(DownloadGate.tooSmallFor(600 * mb, 2_100 * mb))
        assertTrue(DownloadGate.tooSmallFor(500 * mb, 2_100 * mb))
        // Unknown: nothing to compare with.
        assertFalse(DownloadGate.tooSmallFor(5 * mb, null))
        assertFalse(DownloadGate.tooSmallFor(5 * mb, 0))
    }

    @Test fun aLowBitrateIsNotTheTitle() {
        // 100 MB over two hours: 111 kbps.
        assertNotEquals(Verdict.OK, DownloadGate.judge(100 * mb, 100 * mb, null, 2 * hour, null, stremio = false))
        // 200 MB over two hours: 222 kbps (a small but real encode).
        assertEquals(Verdict.OK, DownloadGate.judge(200 * mb, 200 * mb, null, 2 * hour, null, stremio = false))
    }
}
