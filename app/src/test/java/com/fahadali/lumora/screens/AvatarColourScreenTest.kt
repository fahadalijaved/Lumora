package com.fahadali.lumora.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.main.AvatarDrawable
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Every avatar in the profile's own colour (W4-PROFILE; the bug: every profile showed on the theme's
 * blue): "Who's watching?" with three profiles in three colours, the strip's avatar, Settings'
 * account card, and an IPTV playlist's letter avatar on the page scheme's container. Cover and unfolded.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class AvatarColourScreenTest {

    /** Screens.settle leaves the Choreographer paused for the next test in the JVM: start free-running. */
    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
    }

    /**
     * One test, both sizes (RuntimeEnvironment.setQualifiers): a second test method in this JVM drew
     * stale Compose frames (the picker stuck loading, the strip still on its placeholder) although
     * the model was right, so the sizes run in sequence here. Settings' cards come last.
     */
    @Test fun everyAvatarInItsOwnColour() {
        Screens.watchdog("avatar_colour", 900)
        val app = Screens.app()
        val me = Screens.seedStremioProfile()
        val others = runBlocking { listOf(app.repository.createStremioProfile("Sara"), app.repository.createStremioProfile("Kids")) }
        val looks = listOf(me to StremioProfiles.Look(0, ORANGE, shape = 0), others[0].id to StremioProfiles.Look(2, GREEN, shape = 1), others[1].id to StremioProfiles.Look(9, PINK, shape = 2))
        looks.forEach { (id, look) -> app.stremioProfiles.setLook(id, look) }
        for ((size, q) in SIZES) {
            RuntimeEnvironment.setQualifiers(q)
            picker(size, looks)
            stremioStrip(size)
        }

        // IPTV: the playlist's initial on the playlist's colour.
        val id = Screens.seedIptvPlaylist()
        for ((size, q) in SIZES) {
            RuntimeEnvironment.setQualifiers(q)
            iptvStrip(size, id)
        }

        // Settings' account card: the IPTV playlist, then the Stremio profile.
        for ((size, q) in SIZES) {
            RuntimeEnvironment.setQualifiers(q)
            settingsCard("avatar_colour_settings_iptv_${size}_dark")
        }
        app.settings.activePlaylistId = me
        for ((size, q) in SIZES) {
            RuntimeEnvironment.setQualifiers(q)
            settingsCard("avatar_colour_settings_stremio_${size}_dark")
        }
    }

    /** "Who's watching?" at the start: three tiles in three colours. */
    private fun picker(size: String, looks: List<Pair<Long, StremioProfiles.Look>>) {
        val app = Screens.app()
        app.settings.prefs.edit().putBoolean(MainActivity.KEY_ASK_PROFILE, true).commit()
        val picker = launch()
        try {
            Screens.settle(3000)
            fakeBars(picker.get())
            val full = { b: Bitmap -> Rect(0, 0, b.width, b.height) }
            val ok = eventually(picker.get()) { b -> looks.all { (_, look) -> lit(b, full(b), look.color) > 0.002f } }
            Screens.captureWindows(picker.get(), "avatar_colour_picker_${size}_dark")
            val shot = draw(picker.get())
            for ((id, look) in looks) {
                assertTrue("a tile in profile $id's own colour, $size (waited: $ok)", lit(shot, full(shot), look.color) > 0.002f)
            }
            shot.recycle()
        } finally {
            picker.pause().stop().destroy()
            app.settings.prefs.edit().putBoolean(MainActivity.KEY_ASK_PROFILE, false).commit()
        }
    }

    /** The strip's avatar (the profile in use, "Me"): in the page's light, its own orange where the page has none (MainActivity.profileLight). */
    private fun stremioStrip(size: String) {
        val home = launch()
        try {
            Screens.settle(3000)
            val a = home.get()
            fakeBars(a)
            eventually(a) { b -> a.topStrip.profileBounds()?.let { lit(b, it, a.profileLight(ORANGE)) > 0.25f } == true }
            Screens.captureWindows(a, "avatar_colour_strip_stremio_${size}_dark")
            val r = a.topStrip.profileBounds()
            assertNotNull("the strip's avatar", r)
            val shot = draw(a)
            val s = lit(shot, r!!, a.profileLight(ORANGE))
            System.err.println("AvatarColourScreenTest: $size strip avatar share of the page's light = $s")
            assertTrue("the strip's avatar is in the page's light, $size ($s)", s > 0.25f)
            shot.recycle()
        } finally {
            home.pause().stop().destroy()
        }
    }

    /**
     * An IPTV playlist's initial sits on the page's scheme (ShellProfileTint: the scheme's
     * primaryContainer, the same colour the FAB and the flight use), not a palette colour by id.
     */
    private fun iptvStrip(size: String, @Suppress("UNUSED_PARAMETER") id: Long) {
        val home = launch()
        try {
            Screens.settle(3000)
            val a = home.get()
            fakeBars(a)
            fun container(): Int? = a.topStrip.bar.anchor?.takeIf { it.avatar }?.tint?.first
            eventually(a) { b ->
                val c = container()
                c != null && a.topStrip.profileBounds()?.let { share(b, it, c) > 0.25f } == true
            }
            Screens.captureWindows(a, "avatar_colour_strip_iptv_${size}_dark")
            val r = a.topStrip.profileBounds()
            assertNotNull("the strip's avatar", r)
            val colour = container()
            assertNotNull("the IPTV initial has the scheme's container under it", colour)
            val shot = draw(a)
            val s = share(shot, r!!, colour!!)
            System.err.println("AvatarColourScreenTest: $size IPTV letter avatar share of #${Integer.toHexString(colour)} = $s (active ${a.activePlaylist.value?.id})")
            assertTrue("the IPTV letter avatar is on the scheme's container, $size ($s)", s > 0.25f)
            shot.recycle()
        } finally {
            home.pause().stop().destroy()
        }
    }

    private fun launch(): org.robolectric.android.controller.ActivityController<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        // A launch needs free-running frames (Screens.settle pauses them).
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        return Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun settingsCard(name: String) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        // Built like MainActivity above (an ActivityScenario after a built activity threw in
        // Robolectric's window focus).
        // A launch needs free-running frames (Screens.settle pauses them, also across tests).
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val c = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        try {
            Screens.settle(2500)
            fakeBars(c.get())
            Screens.captureNow(c.get(), name)
        } finally {
            c.pause().stop().destroy()
        }
    }

    /**
     * Settles (up to ~20 s) until [done] holds for a drawing of [a]'s window: the first screen of a
     * run starts cold (the playlist, the profiles and the strip arrive later than on a warm one).
     */
    private fun eventually(a: android.app.Activity, done: (Bitmap) -> Boolean): Boolean {
        repeat(40) {
            val b = draw(a)
            val ok = try { done(b) } finally { b.recycle() }
            if (ok) return true
            Screens.settle(500)
        }
        return false
    }

    private fun draw(a: android.app.Activity): Bitmap {
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    /** How much of [r] is in [colour]'s tones: its hue, strong enough to be the shape or its light. */
    private fun lit(bmp: Bitmap, r: Rect, colour: Int): Float {
        val want = FloatArray(3).also { Color.colorToHSV(colour, it) }[0]
        val box = Rect(r).apply { intersect(0, 0, bmp.width, bmp.height) }
        if (box.isEmpty) return 0f
        val hsv = FloatArray(3)
        var hit = 0
        var all = 0
        for (y in box.top until box.bottom step 2) for (x in box.left until box.right step 2) {
            Color.colorToHSV(bmp.getPixel(x, y), hsv)
            all++
            val d = abs(hsv[0] - want)
            if (minOf(d, 360f - d) < 14f && hsv[1] > 0.35f && hsv[2] > 0.3f) hit++
        }
        return hit.toFloat() / all
    }

    /** How much of [r] is [colour]'s gradient (the colour to its shade), 0..1. */
    private fun share(bmp: Bitmap, r: Rect, colour: Int): Float {
        val shade = AvatarDrawable.shade(colour)
        val box = Rect(r).apply { intersect(0, 0, bmp.width, bmp.height) }
        if (box.isEmpty) return 0f
        var hit = 0
        var all = 0
        for (y in box.top until box.bottom step 2) for (x in box.left until box.right step 2) {
            val p = bmp.getPixel(x, y)
            all++
            if (near(p, colour) || near(p, shade) || near(p, mid(colour, shade))) hit++
        }
        return hit.toFloat() / all
    }

    private fun mid(a: Int, b: Int) = Color.rgb((Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

    private fun near(p: Int, c: Int) =
        abs(Color.red(p) - Color.red(c)) + abs(Color.green(p) - Color.green(c)) + abs(Color.blue(p) - Color.blue(c)) < 60

    private companion object {
        val ORANGE = 0xFFFF9F43.toInt()
        val GREEN = 0xFF1DD1A1.toInt()
        val PINK = 0xFFF368E0.toInt()
        val SIZES = listOf("cover" to Screens.COVER, "unfolded" to Screens.UNFOLDED)
    }
}
