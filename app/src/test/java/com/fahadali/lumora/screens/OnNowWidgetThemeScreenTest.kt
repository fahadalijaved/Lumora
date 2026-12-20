package com.fahadali.lumora.screens

import android.app.Application
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.Contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The On now widget is always dark Lumora (docs/M3E_MIGRATION.md): the same page-deep card, ink
 * text and neutral progress whatever the system's night mode, and no wallpaper colours. Applied as
 * the launcher does it (RemoteViews.apply) under notnight and under night.
 *
 * Robolectric, so it lives with the screen renders and runs with them (-Pscreens: only that run
 * gives Robolectric the JDK's internals it needs); ui/widget/OnNowWidgetThemeTest holds the same
 * resources to the palette in every unit run.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class OnNowWidgetThemeScreenTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test @Config(qualifiers = "notnight")
    fun darkInLightMode() = checkDark()

    @Test @Config(qualifiers = "night")
    fun darkInDarkMode() = checkDark()

    private fun checkDark() {
        val ctx = context
        val neutral = ArtPalette.system(ctx).pageDark
        val parent = FrameLayout(ctx)

        val card = RemoteViews(ctx.packageName, R.layout.widget_on_now).apply(ctx, parent)
        val bg = ((card.background as GradientDrawable).color ?: error("no card colour")).defaultColor
        assertEquals("opaque", 0xFF, bg ushr 24)
        assertNear("the card is the neutral page's deep", neutral.deep, bg)
        assertTrue("dark: luminance ${Contrast.luminance(bg)}", Contrast.luminance(bg) < 0.03)

        val title = card.findViewById<TextView>(R.id.widget_title)
        assertEquals("ink", hex(0xFFFFFFFF.toInt()), hex(title.currentTextColor))
        assertTrue("title contrast", Contrast.ratio(title.currentTextColor, bg) >= 7.0)
        val empty = card.findViewById<TextView>(R.id.widget_empty)
        assertEquals("white 70%", hex(0xB3FFFFFF.toInt()), hex(empty.currentTextColor))
        assertTrue("secondary contrast", Contrast.ratio(Contrast.over(empty.currentTextColor, bg), bg) >= 4.5)

        val row = RemoteViews(ctx.packageName, R.layout.widget_on_now_row).apply(ctx, parent)
        val channel = row.findViewById<TextView>(R.id.widget_channel)
        val now = row.findViewById<TextView>(R.id.widget_now)
        assertEquals(hex(0xB3FFFFFF.toInt()), hex(channel.currentTextColor))
        assertEquals(hex(0xFFFFFFFF.toInt()), hex(now.currentTextColor))
        val progress = row.findViewById<ProgressBar>(R.id.widget_progress)
        val accent = progress.progressTintList?.defaultColor ?: error("no progress tint")
        assertNear("a neutral accent (the neutral page's)", neutral.accent, accent)
        assertTrue("progress on the card", Contrast.ratio(accent, bg) >= 3.0)

        // The live-TV stand-in for a channel without a logo is the app's own glyph.
        val logo = row.findViewById<android.widget.ImageView>(R.id.widget_logo)
        RemoteViews(ctx.packageName, R.layout.widget_on_now_row).apply {
            setImageViewResource(R.id.widget_logo, R.drawable.ic_widget_live)
        }.reapply(ctx, row)
        assertTrue(logo.drawable != null)
        assertEquals(View.VISIBLE, logo.visibility)

        // No wallpaper colour, no light variant: the resources themselves.
        assertEquals(hex(bg), hex(ContextCompat.getColor(ctx, R.color.widget_bg)))
        assertEquals(hex(accent), hex(ContextCompat.getColor(ctx, R.color.widget_accent)))
    }

    private fun hex(c: Int) = "#%08X".format(c)

    /** [actual] is [expected] give or take one step per channel (the palette's float maths rounds either way), opaque. */
    private fun assertNear(what: String, expected: Int, actual: Int) {
        val near = actual ushr 24 == 0xFF && intArrayOf(16, 8, 0).all { kotlin.math.abs((actual shr it and 0xFF) - (expected shr it and 0xFF)) <= 1 }
        assertTrue("$what: ${hex(actual)} is not ${hex(expected)}", near)
    }
}
