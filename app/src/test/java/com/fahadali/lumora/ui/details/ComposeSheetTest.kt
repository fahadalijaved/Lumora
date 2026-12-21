package com.fahadali.lumora.ui.details

import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ComposeSheetTest {

    /** A fold destroys the page with the sheet still up: its "one at a time" flag has to clear, or it never opens again. */
    @Test fun aPageDestroyedUnderItsSheetClosesIt() {
        val page = Robolectric.buildActivity(AppCompatActivity::class.java)
        page.get().setTheme(R.style.Theme_Lumora)
        page.create()
        var closed = 0
        ComposeSheet.show(page.get(), onClosed = { closed++ }) { }
        assertEquals("still up", 0, closed)
        page.destroy()
        assertEquals("told once", 1, closed)
    }
}
