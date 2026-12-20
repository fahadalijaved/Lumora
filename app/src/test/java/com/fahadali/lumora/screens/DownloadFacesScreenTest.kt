package com.fahadali.lumora.screens

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.details.DownloadFaceRules
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * W6-POLISH: a film's title page (Inception) with its Download action FAILED (from the store, as
 * W6-DLFIX leaves a download whose link expired: the error glyph in the error role on the group's
 * tonal fill, "New source" on one line, the reason in its description), then RUNNING (the kit's
 * glyph ring at 42% with its track; "Downloading" whole at the group's one label size, the button
 * a little wider) and DONE (the tick in the accent, never a checked circle), on the cover screen
 * and unfolded.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class DownloadFacesScreenTest {

    private val key = "stremio:movie:tt1375666"
    private val link = "https://dl.example.com/inception.mkv"

    private fun download(pid: Long, state: DownloadItem.State, done: Long = 0, kind: DownloadItem.ErrorKind? = null) = DownloadItem(
        id = "$key|$link", title = "Inception", subtitle = "4K · 3.1 GB",
        poster = "https://images.metahub.space/poster/medium/tt1375666/img",
        url = link, total = 3_100_000_000L, done = done, state = state, errorKind = kind?.name,
        createdAt = System.currentTimeMillis() - 3_600_000L, progressKey = key, playlistId = pid,
    )

    private fun run(shot: String) {
        Screens.watchdog(shot, 300)
        val pid = Screens.seedStremioProfile()
        val app = Screens.app()
        // The store before anything reads it: this profile's download of the film failed (its link expired).
        File(app.filesDir, "downloads.json").writeText(
            Gson().toJson(listOf(download(pid, DownloadItem.State.FAILED, kind = DownloadItem.ErrorKind.LINK_EXPIRED))),
        )
        val intent = Intent(app, DetailsActivity::class.java)
            .putExtra("channel_id", -1L)
            .putExtra("playlist_id", pid)
            .putExtra("fallback_url", key)
            .putExtra("fallback_name", "Inception")
            .putExtra("fallback_poster", "https://images.metahub.space/poster/medium/tt1375666/img")
        ActivityScenario.launch<DetailsActivity>(intent).use { scenario ->
            Screens.settle(6000)
            scenario.onActivity {
                val face = it.debugDownloadFace()
                println("DOWNLOAD FACE failed: $face")
                assertEquals(DownloadFaceRules.FAILED, face.state)
                assertEquals("New source", face.label)
                assertTrue(face.description, face.description.startsWith("Download failed."))
                Screens.capture(it, "${shot}_1_failed")
            }
            scenario.onActivity { it.debugMovieDownload(download(pid, DownloadItem.State.RUNNING, done = 1_302_000_000L)) }
            Screens.settle(1200)
            scenario.onActivity {
                println("DOWNLOAD FACE running: ${it.debugDownloadFace()}")
                assertEquals(DownloadFaceRules.ON_ITS_WAY, it.debugDownloadFace().state)
                // What it says if "Downloading" can't fit even shrunk (a large font size).
                assertEquals("42%", it.debugDownloadFace().short)
                Screens.capture(it, "${shot}_2_running")
            }
            scenario.onActivity { it.debugMovieDownload(download(pid, DownloadItem.State.DONE, done = 3_100_000_000L)) }
            Screens.settle(1200)
            scenario.onActivity {
                println("DOWNLOAD FACE done: ${it.debugDownloadFace()}")
                assertEquals(DownloadFaceRules.DONE, it.debugDownloadFace().state)
                Screens.capture(it, "${shot}_3_done")
            }
        }
    }

    @Test fun filmCover() = run("download_faces_cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun filmUnfolded() = run("download_faces_unfolded")
}
