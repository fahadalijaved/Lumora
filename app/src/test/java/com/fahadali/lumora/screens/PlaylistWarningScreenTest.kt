package com.fahadali.lumora.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import com.fahadali.lumora.ui.playlists.warningTone
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * Settings › Playlists as drawn (round 2 critics, 2026-11-06): the in-use playlist's "Ends in 3 days"
 * must be in the warning tone of the page's OWN scheme (Lumora light, no title colour here), and a
 * failed update in that scheme's error colour. The bug: the page took both from the scheme around
 * SettingsPage (the graphite), so the warning came out the pale amber of the page's subheaders and
 * in-use badge. PlaylistWarningToneTest checks [warningTone] itself; this checks the row's pixels.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class PlaylistWarningScreenTest {

    private val day = 24 * 60 * 60 * 1000L

    /** Screens.settle leaves the Choreographer paused for the next test in the JVM: start free-running. */
    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
    }

    @Test fun endingWarningIsTheWarningToneNotTheAccent() {
        Screens.watchdog("list_playlists_warning", 300)
        runBlocking {
            val app = Screens.app()
            Screens.seedStremioProfile()
            val dao = app.database.playlists()
            val now = System.currentTimeMillis()
            val gold = app.repository.addXtream("Gold IPTV", "http://gold.example.com:8080", "fahad", "secret", null)
            dao.get(gold)?.let {
                dao.update(it.copy(channelCount = 12450, updatedAt = now - 2 * 60 * 60 * 1000L, expiresAt = now + 3 * day, maxConnections = 2, accountStatus = "Active"))
            }
            val sports = app.repository.addPlaylist("Sports", "content://downloads/sports.m3u", null)
            dao.get(sports)?.let { dao.update(it.copy(lastError = "HTTP 404")) }
            app.settings.activePlaylistId = gold
        }
        val light = LumoraSchemes.scheme(LumoraSchemes.lightKey())
        val warning = warningTone(light.primary, com.fahadali.lumora.ui.m3e.settings.settingsCardOf(light)).toArgb()
        val error = light.error.toArgb()
        val accent = light.primary.toArgb()
        // The page's two warm colours must be apart to begin with, or this proves nothing.
        assertTrue("warning ${hex(warning)} vs accent ${hex(accent)}", !near(warning, accent, 24))

        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.PLAYLISTS.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2500)
            scenario.onActivity { a ->
                val v = a.window.decorView
                val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(bmp))
                File(Screens.out).mkdirs()
                File(Screens.out, "list_playlists_warning_cover_dark.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                var warn = 0
                var err = 0
                for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
                    val p = bmp.getPixel(x, y)
                    if (near(p, warning, 10)) warn++
                    if (near(p, error, 10)) err++
                }
                bmp.recycle()
                // A line of medium-weight text at 450 dpi has hundreds of solid glyph pixels.
                assertTrue("\"Ends in 3 days\" in the warning tone ${hex(warning)}: $warn pixels", warn >= 60)
                assertTrue("\"Error: HTTP 404\" in the page's error ${hex(error)}: $err pixels", err >= 60)
            }
        }
    }

    private fun near(a: Int, b: Int, tolerance: Int): Boolean =
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) <= tolerance &&
            abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) <= tolerance &&
            abs((a and 0xFF) - (b and 0xFF)) <= tolerance

    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
}
