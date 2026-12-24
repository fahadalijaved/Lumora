package com.fahadali.lumora.screens

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.local.LocalVideos
import com.fahadali.lumora.ui.local.LocalVideosActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/** The videos on the phone: the question before anything is read, and the list by folder. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class LocalVideosScreenTest {

    /** A made-up media library. */
    private class Media : ContentProvider() {
        private val rows = listOf(
            listOf(1L, "VID_20261224_101500.mp4", "Camera", 42_000L, 88_000_000L, 1_766_570_000L),
            listOf(2L, "VID_20261223_201210.mp4", "Camera", 190_000L, 410_000_000L, 1_766_500_000L),
            listOf(3L, "The.Harbour.S01E10.1080p.mkv", "The Harbour", 2_940_000L, 1_900_000_000L, 1_766_300_000L),
            listOf(4L, "The.Harbour.S01E02.1080p.mkv", "The Harbour", 2_710_000L, 1_750_000_000L, 1_766_200_000L),
            listOf(5L, "A.Very.Long.Film.Name.That.Needs.Two.Lines.2024.2160p.WEB-DL.mkv", "Download", 7_830_000L, 18_400_000_000L, 1_766_100_000L),
        )

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
            val at = listOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED,
            )
            return MatrixCursor(projection!!).apply { rows.forEach { r -> addRow(projection.map { r[at.indexOf(it)] }) } }
        }

        override fun onCreate() = true
        override fun getType(uri: Uri) = "video/mp4"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private fun open(name: String) = ActivityScenario.launch<LocalVideosActivity>(LocalVideosActivity.intent(Screens.app())).use { s ->
        Screens.settle(2500)
        s.onActivity { Screens.capture(it, name) }
    }

    @Test fun asksFirst() {
        Screens.watchdog("local_ask", 300)
        assertEquals(LocalVideos.Access.NONE, LocalVideos.access(Screens.app()))
        open("local_ask_cover_dark")
    }

    @Test fun byFolder() {
        Screens.watchdog("local_list", 300)
        shadowOf(Screens.app()).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, Media())
        val got = LocalVideos.folders(LocalVideos.read(Screens.app()))
        assertEquals(listOf("Camera", "The Harbour", "Download"), got.map { it.first })
        assertEquals(listOf("The Harbour S01E02 1080p", "The Harbour S01E10 1080p"), got[1].second.map { it.name })
        open("local_list_cover_dark")
    }

    @Test fun onlySome() {
        Screens.watchdog("local_some", 300)
        shadowOf(Screens.app()).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, Media())
        assertEquals(LocalVideos.Access.SOME, LocalVideos.access(Screens.app()))
        open("local_some_cover_dark")
    }
}
