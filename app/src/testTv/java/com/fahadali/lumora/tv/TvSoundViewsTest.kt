package com.fahadali.lumora.tv

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Android's own click on OK is off for views made in code too: the theme's switch never reaches them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class TvSoundViewsTest {
    @Test fun aCardAndItsRowAreQuiet() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val row = FrameLayout(context)
        val card = View(context)
        row.addView(card)
        assertTrue("Android clicks for a view made in code", card.isSoundEffectsEnabled)
        TvSound.quiet(card)
        assertFalse(card.isSoundEffectsEnabled)
        assertFalse(row.isSoundEffectsEnabled)
        TvSound.quiet(null)
    }
}
