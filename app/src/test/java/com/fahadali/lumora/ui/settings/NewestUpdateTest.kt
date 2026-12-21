package com.fahadali.lumora.ui.settings

import com.fahadali.lumora.data.update.Updates
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

/**
 * About shows the NEWER of a download job and the last check (2026-12-21). A finished download for
 * 0.1.1.69 stays in WorkManager, and taken first it kept offering 69 after 70 was out.
 */
class NewestUpdateTest {

    private fun release(v: String) = Updates.Release("nightly", v, "", emptyList(), "")
    private fun asset() = Updates.Asset("Lumora-debug.apk", "https://x/a", 1)

    @Test fun aNewerCheckBeatsAStaleDownload() {
        val stale = UpdateUi.Ready(release("0.1.1.69"), File("x.apk"))
        val found = UpdateUi.Found(release("0.1.1.70"), asset())
        assertSame(found, newestUpdate(stale, found))
    }

    @Test fun theJobWinsForTheSameVersion() {
        val running = UpdateUi.Downloading(release("0.1.1.70"), 10, 100)
        val found = UpdateUi.Found(release("0.1.1.70"), asset())
        assertSame(running, newestUpdate(running, found))
    }

    @Test fun theJobWinsOverAPlainState() {
        val ready = UpdateUi.Ready(release("0.1.1.70"), File("x.apk"))
        assertSame(ready, newestUpdate(ready, UpdateUi.Idle))
        assertSame(ready, newestUpdate(ready, UpdateUi.UpToDate))
    }

    @Test fun noJobShowsTheCheck() {
        assertSame(UpdateUi.UpToDate, newestUpdate(null, UpdateUi.UpToDate))
    }
}
