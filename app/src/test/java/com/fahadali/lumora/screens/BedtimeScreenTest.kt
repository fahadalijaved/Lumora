package com.fahadali.lumora.screens

import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.moods.BedtimeDialog
import com.fahadali.lumora.ui.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Bedtime ("I go to bed at…", W2-POLISH): the kit's M3E time picker in a fold-safe dialog. Opened
 * at the profile's time, a time picked, the activity recreated as by a fold (the dialog and the
 * picked time come back), then Save writes the profile's bedtime and answers with the fragment
 * result; Default clears it. Cover and unfolded, dark.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class BedtimeScreenTest {

    @Test fun bedtimeCover() = bedtime("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun bedtimeUnfolded() = bedtime("unfolded")

    private fun bedtime(size: String) {
        Screens.watchdog("bedtime_$size", 300)
        val pid = Screens.seedStremioProfile()
        val app = Screens.app()
        LumoraPrefs.setBedtime(app, pid, "23:15")
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        val before = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        var after: ActivityController<SettingsActivity>? = null
        try {
            Screens.settle(2000)
            val first = before.get()
            BedtimeDialog.show(first, pid, LumoraPrefs.bedtime(first, pid))
            Screens.settle(1500)
            val open = first.supportFragmentManager.findFragmentByTag(BedtimeDialog.TAG) as BedtimeDialog
            assertEquals("opens at the profile's time", "23:15", open.timeForTest())
            Screens.captureWindows(first, "bedtime_open_${size}_dark")

            // A time picked, then the fold.
            open.setTimeForTest(0, 45)
            Screens.settle(600)
            val saved = Bundle()
            before.pause().stop().saveInstanceState(saved).destroy()
            Screens.settle(300)
            after = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup(saved)
            Screens.settle(2000)
            val second = after.get()
            val back = second.supportFragmentManager.findFragmentByTag(BedtimeDialog.TAG)
            assertTrue("the picker came back: $back", back is BedtimeDialog)
            assertEquals("the picked time survived", "00:45", (back as BedtimeDialog).timeForTest())
            assertEquals("nothing saved yet", "23:15", LumoraPrefs.bedtime(second, pid))
            Screens.captureWindows(second, "bedtime_recreated_${size}_dark")

            var result: Bundle? = null
            second.supportFragmentManager.setFragmentResultListener(BedtimeDialog.KEY_RESULT, second) { _, b -> result = b }
            back.save()
            Screens.settle(600)
            assertEquals("00:45", LumoraPrefs.bedtime(second, pid))
            assertEquals(pid, result?.getLong(BedtimeDialog.RESULT_PROFILE))
            assertEquals("00:45", result?.getString(BedtimeDialog.RESULT_BEDTIME))
            assertNull("closed", second.supportFragmentManager.findFragmentByTag(BedtimeDialog.TAG))

            // Default: cleared, answered with null.
            result = null
            BedtimeDialog.show(second, pid, LumoraPrefs.bedtime(second, pid))
            Screens.settle(1200)
            (second.supportFragmentManager.findFragmentByTag(BedtimeDialog.TAG) as BedtimeDialog).useDefault()
            Screens.settle(600)
            assertNull(LumoraPrefs.bedtime(second, pid))
            assertTrue("answered", result != null && result!!.getString(BedtimeDialog.RESULT_BEDTIME) == null)
        } finally {
            runCatching { if (!before.get().isDestroyed) before.pause().stop().destroy() }
            after?.let { a -> runCatching { a.pause().stop().destroy() } }
            Screens.settle(500)
        }
    }
}
