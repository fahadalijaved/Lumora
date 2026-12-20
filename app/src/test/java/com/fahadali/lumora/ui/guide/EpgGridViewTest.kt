package com.fahadali.lumora.ui.guide

import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "mdpi")
class EpgGridViewTest {
    @Test fun gapDoesNotTuneAndProgrammeHasItsOwnActions() {
        val grid = EpgGridView(ApplicationProvider.getApplicationContext())
        grid.layout(0, 0, 500, 300)
        grid.setWindow(0, 7200000)
        grid.scrollToTime(0, animate = false)
        grid.setChannels(listOf(ChannelEntity(1, 1, 0, "Station", "", url = "")))
        val show = ProgrammeEntity(1, 1, "station", 0, 600000, "News")
        grid.source = object : EpgGridView.Source {
            override fun programmes(index: Int) = listOf(show)
            override fun logo(index: Int) = null
            override fun onVisibleRows(first: Int, last: Int) {}
        }
        val actions = mutableListOf<String>()
        grid.listener = object : EpgGridView.Listener {
            override fun onChannelClick(index: Int) { actions += "channel" }
            override fun onProgrammeClick(index: Int, programme: ProgrammeEntity) { actions += programme.title }
            override fun onProgrammeLongClick(index: Int, programme: ProgrammeEntity) { actions += "details" }
        }
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 10, action, 480f, 65f, 0)
            grid.onTouchEvent(event)
            event.recycle()
        }
        assertTrue(actions.isEmpty())
        val provider = requireNotNull(grid.accessibilityNodeProvider)
        val node = requireNotNull(provider.createAccessibilityNodeInfo(2))
        assertTrue(node.contentDescription.contains("News"))
        assertTrue(node.contentDescription.contains("Station"))
        assertTrue(provider.performAction(2, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(provider.performAction(2, AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertTrue(provider.performAction(1, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf("News", "details", "channel"), actions)
    }
}
