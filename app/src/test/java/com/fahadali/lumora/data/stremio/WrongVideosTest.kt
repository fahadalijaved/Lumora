package com.fahadali.lumora.data.stremio

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WrongVideosTest {
    private val prefs = ApplicationProvider.getApplicationContext<android.app.Application>().getSharedPreferences("wrong", 0)
    private val wrong = WrongVideos(prefs)
    private val film = "stremio:movie:tt1375666"

    private fun source(url: String? = null, hash: String? = null, file: String? = null, name: String = "Addon 1080p", title: String = "A film", idx: Int? = null) =
        StreamItem("Addon", name, title, url, hash, null, null, emptyMap(), null, file, fileIdx = idx)

    private fun flagged(title: String, s: StreamItem) = wrong.flag(title, listOf(s)).single().wrong

    @Test
    fun theSameFileBehindAnotherLinkIsStillWrong() {
        wrong.mark(film, source(url = "https://a/1?token=x", file = "Some.Other.Film.2010.mkv"), true)
        assertTrue(flagged(film, source(url = "https://b/2?token=y", file = "some.other.film.2010.mkv")))
        assertFalse(flagged(film, source(url = "https://b/3", file = "The.Film.2010.1080p.mkv")))
    }

    @Test
    fun onlyForThatTitle() {
        val s = source(hash = "ABCDEF", idx = 3)
        wrong.mark(film, s, true)
        assertTrue(flagged(film, source(hash = "abcdef", idx = 3)))
        assertFalse(flagged(film, source(hash = "abcdef", idx = 4)))
        assertFalse(flagged("stremio:movie:tt0000001", s))
    }

    @Test
    fun takenBack() {
        val s = source(hash = "aa", file = "Some.Other.Film.2010.mkv")
        wrong.mark(film, s, true)
        assertEquals(2, wrong.all().size)
        wrong.mark(film, s, false)
        assertFalse(flagged(film, s))
        assertTrue(wrong.all().isEmpty())
    }

    @Test
    fun aSourceWithoutAFileNameGoesByWhatItSays() {
        wrong.mark(film, source(url = "https://a/1", title = "A film 1080p WEB\n👤 12 💾 2 GB"), true)
        assertTrue(flagged(film, source(url = "https://a/2", title = "A film 1080p WEB\n👤 7 💾 2 GB")))
        assertFalse(flagged(film, source(url = "https://a/2", title = "A film 720p WEB\n👤 7 💾 1 GB")))
    }

    @Test
    fun neverPlayedByItselfAndHiddenUntilAskedFor() {
        val bad = source(url = "https://a/1", file = "Some.Other.Film.2010.mkv").copy(wrong = true)
        val good = source(url = "https://a/2", file = "The.Film.2010.1080p.mkv")
        assertEquals(listOf(good), SourcePrefs.rank(prefs, listOf(bad, good)))
        val list = listOf(bad, good).map { it to StreamInfo.of(it) }
        assertEquals(1, SourcePrefs.visible(prefs, list).second)
        assertEquals(2, SourcePrefs.visible(prefs, list, reveal = true).first.size)
        assertTrue(SourcePrefs.visible(prefs, list.take(1)).first.isEmpty())
    }
}
