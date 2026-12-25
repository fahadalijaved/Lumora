package com.fahadali.lumora.tv.player

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The banner of a channel change: "Next: 8:45 PM Quiz Night" was cut in half at the bar's foot. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class TvLiveInfoBarTest {
    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** The bar with [now] and [next], laid out on a TV's screen. */
    private fun bar(now: String?, next: String?): ViewGroup {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val host = FrameLayout(context)
        val t = System.currentTimeMillis()
        fun programme(title: String, from: Long) = ProgrammeEntity(playlistId = 1, channelKey = "a", startMs = from, endMs = from + 1_800_000, title = title)
        TvLiveInfoBar(host).show(
            ChannelEntity(playlistId = 1, position = 0, name = "Studio Nine HD", groupTitle = "Entertainment", url = "http://a/1"), 29,
            now?.let { programme(it, t - 600_000) }, next?.let { programme(it, t + 1_200_000) }, null,
        )
        host.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, 1920, 1080)
        return host.getChildAt(0) as ViewGroup
    }

    private fun whole(bar: ViewGroup) = texts(bar).filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() }.forEach { line ->
        var bottom = line.bottom
        var top = line.top
        var up = line.parent as View
        while (up !== bar) { top += up.top; bottom += up.top; up = up.parent as View }
        assertTrue("\"${line.text}\" is cut at the foot: $bottom of ${bar.height - bar.paddingBottom}", bottom <= bar.height - bar.paddingBottom)
        assertTrue("\"${line.text}\" is cut at the top", top >= bar.paddingTop)
        assertTrue("\"${line.text}\" has its full height", line.height >= line.layout.height)
    }

    @Test fun everyLineIsWhole() = whole(bar("Studio Nine Tonight", "Quiz Night"))

    @Test fun tallLettersAreWholeToo() = whole(bar("आज रात का समाचार", "اگلا پروگرام"))

    @Test fun withoutAGuideItKeepsItsHeight() {
        val b = bar(null, null)
        whole(b)
        assertEquals(240, b.height)
    }
}
