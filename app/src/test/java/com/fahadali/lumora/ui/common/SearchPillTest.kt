package com.fahadali.lumora.ui.common

import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** The Search tab shows its page; the keyboard comes only when typing was asked for. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SearchPillTest {
    private lateinit var page: ActivityController<AppCompatActivity>
    private lateinit var pill: SearchPill

    @Before fun setUp() {
        // Compose's dispatcher outlives a test: without this only the first test of a JVM recomposes.
        com.fahadali.lumora.screens.Screens.unstickCompose()
        page = Robolectric.buildActivity(AppCompatActivity::class.java)
        page.get().setTheme(R.style.Theme_Lumora)
        page.setup()
        // The window's owners (Compose's lifecycle) come with its content.
        page.get().setContentView(android.widget.FrameLayout(page.get()))
        pill = SearchPill(page.get(), onQuery = {}, onClose = {})
        settle()
    }

    @After fun tearDown() {
        page.pause().stop().destroy()
    }

    /** A second of frames, with the state written outside Compose handed to it. */
    private fun settle() = repeat(60) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    @Test fun theTabOpensThePageWithoutTheKeyboard() {
        pill.open(startWidth = 200, typing = false)
        settle()
        assertTrue("the field is there", pill.isOpen)
        assertFalse("nothing typed into it yet", pill.isTyping)
    }

    @Test fun askingToTypePutsTheCursorInTheField() {
        pill.open(startWidth = 200, typing = false)
        settle()
        pill.focus()
        settle()
        assertTrue("Search tapped again: typing", pill.isTyping)
    }

    @Test fun aFingerOnTheResultsEndsTypingAndKeepsTheField() {
        pill.open(startWidth = 200, typing = true)
        settle()
        assertTrue("opened to type: the cursor is in it", pill.isTyping)
        pill.setQuery("dune")
        pill.rest()
        settle()
        assertFalse("the keyboard is away", pill.isTyping)
        assertTrue("the field stays", pill.isOpen)
        assertEquals("with what was typed", "dune", pill.query)
    }

    @Test fun besideAnotherPageTheFieldIsThereWithoutBeingOpen() {
        pill.setLift(120, animate = true)
        pill.peek()
        settle()
        assertTrue("drawn on its page", pill.view.isVisible)
        assertEquals("where the page has it", 120f, pill.view.translationY, 0.5f)
        assertFalse("Back isn't its", pill.isOpen)
        pill.gone()
        settle()
        assertFalse("out of sight with its page", pill.view.isVisible)
    }

    @Test fun aGlideThatLandsOnSearchOpensTheFieldItBrought() {
        pill.peek()
        settle()
        pill.gone()
        pill.open(startWidth = 200, typing = false, instant = true)
        settle()
        assertTrue(pill.isOpen)
        assertTrue(pill.view.isVisible)
        assertFalse("no keyboard", pill.isTyping)
    }

    @Test fun leavingItsPageTheFieldKeepsItsWordsUntilItIsOutOfSight() {
        pill.open(startWidth = 200, typing = true)
        settle()
        assertTrue(pill.isTyping)
        pill.setQuery("dune")
        pill.leave()
        settle()
        assertFalse(pill.isOpen)
        assertFalse("the keyboard goes at once", pill.isTyping)
        assertTrue(pill.view.isVisible)
        assertEquals("dune", pill.query)
        pill.gone()
        settle()
        assertFalse(pill.view.isVisible)
        assertEquals("", pill.query)
    }
}
