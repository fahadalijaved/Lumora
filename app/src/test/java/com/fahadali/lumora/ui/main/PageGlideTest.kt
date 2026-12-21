package com.fahadali.lumora.ui.main

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Glide's pages: side by side under the finger, and always at rest after it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class PageGlideTest {
    private lateinit var root: FrameLayout
    private val views = HashMap<Int, View>()
    private val peeked = ArrayList<Int>()
    private var rider: View? = null
    private var rests = 0
    private val ids = listOf(10, 20, 30, 40)

    private val glide = PageGlide(object : PageGlide.Host {
        override fun pageOf(id: Int): View? = views[id]
        override fun riderOf(id: Int): View? = rider.takeIf { id == 40 }
        override fun onPeek(id: Int) {
            peeked += id
        }
        override fun onRest() {
            rests++
        }
    })

    @Before fun setUp() {
        root = FrameLayout(ApplicationProvider.getApplicationContext())
        for (id in ids) {
            val v = View(root.context)
            v.visibility = if (id == 20) View.VISIBLE else View.GONE
            views[id] = v
            root.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1000, 2000)
    }

    private fun shown() = ids.filter { views[it]!!.visibility == View.VISIBLE }

    private fun x(id: Int) = views[id]!!.translationX

    @Test fun thePagesFollowTheFingerSideBySide() {
        assertTrue(glide.begin(ids, 1))
        glide.moveTo(1.25f)
        assertEquals(listOf(20, 30), shown())
        assertEquals(-250f, x(20), 0.01f)
        assertEquals(750f, x(30), 0.01f)
        // On over two tabs in one move: the page passed over is out of sight.
        glide.moveTo(2.5f)
        assertEquals(listOf(30, 40), shown())
        assertEquals(-500f, x(30), 0.01f)
        assertEquals(500f, x(40), 0.01f)
        assertEquals("each page is asked to get ready once", listOf(30, 40), peeked)
    }

    @Test fun landedThePagesAreAtRest() {
        glide.begin(ids, 1)
        glide.moveTo(2.5f)
        glide.moveTo(3f)
        glide.rest(3)
        assertFalse(glide.isActive)
        assertEquals(listOf(40), shown())
        for (id in ids) assertEquals("page $id", 0f, x(id), 0f)
    }

    @Test fun droppedMidWayThePageOnScreenStays() {
        glide.begin(ids, 1)
        glide.moveTo(1.6f)
        glide.restOn(20)
        assertEquals(listOf(20), shown())
        for (id in ids) assertEquals("page $id", 0f, x(id), 0f)
        // Nothing left of it: a late frame of the finger moves nothing.
        glide.moveTo(2f)
        assertEquals(listOf(20), shown())
    }

    @Test fun searchsFieldGoesWithItsPage() {
        rider = View(root.context)
        glide.begin(ids, 3)
        glide.moveTo(2.75f)
        assertEquals(x(40), rider!!.translationX, 0f)
        glide.rest(2)
        assertEquals(0f, rider!!.translationX, 0f)
        assertEquals("the shell hears that nothing moves", 1, rests)
    }

    @Test fun rightToLeftTheNextPageComesFromTheLeft() {
        for (v in views.values) v.layoutDirection = View.LAYOUT_DIRECTION_RTL
        glide.begin(ids, 1)
        glide.moveTo(1.25f)
        assertEquals(250f, x(20), 0.01f)
        assertEquals(-750f, x(30), 0.01f)
    }

    @Test fun aPageThatCantBeMadeDoesntStopTheOthers() {
        views.remove(30)
        glide.begin(ids, 1)
        glide.moveTo(1.5f)
        assertEquals(-500f, x(20), 0.01f)
        glide.moveTo(3f)
        assertEquals(View.VISIBLE, views[40]!!.visibility)
        glide.rest(3)
        assertEquals(0f, x(20), 0f)
    }

    @Test fun nothingToMoveIsNoGlide() {
        assertFalse("not a tab's page", glide.begin(ids, -1))
        views.remove(20)
        assertFalse(glide.begin(ids, 1))
        assertFalse(glide.isActive)
    }
}
