package com.fahadali.lumora.ui.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVideosTest {
    private fun v(name: String, folder: String = "Show", added: Long = 0) = LocalVideo("content://media/$folder/$name", name, folder, 1, 1, added)

    @Test fun aFilesNameIsReadable() {
        assertEquals("The Film 2024 1080p", LocalVideos.title("The.Film.2024.1080p.mkv"))
        assertEquals("My day v1.2", LocalVideos.title("My day v1.2.mp4"))
        assertEquals("VID 20261224 101500", LocalVideos.title("VID_20261224_101500.mp4"))
        assertEquals(".mp4", LocalVideos.title(".mp4"))
    }

    @Test fun numbersCountAsNumbers() {
        assertTrue(LocalVideos.natural("Show E2", "Show E10") < 0)
        assertTrue(LocalVideos.natural("Show S2E1", "Show S1E9") > 0)
        assertEquals(0, LocalVideos.natural("a 07", "A 7"))
    }

    @Test fun aSeasonIsInOrderAndTheCameraNewestFirst() {
        val season = listOf(v("Show S01E10", added = 5), v("Show S01E2", added = 4), v("Show S01E1", added = 9))
        val camera = listOf(v("VID 3", "Camera", 30), v("VID 2", "Camera", 20))
        val got = LocalVideos.folders(season + camera)
        assertEquals(listOf("Camera", "Show"), got.map { it.first })
        assertEquals(listOf("VID 3", "VID 2"), got[0].second.map { it.name })
        assertEquals(listOf("Show S01E1", "Show S01E2", "Show S01E10"), got[1].second.map { it.name })
    }
}
