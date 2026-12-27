package com.fahadali.lumora.data.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fahadali.lumora.data.update.UpdateInstaller.Phase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Install unknown apps" ends the app when it is switched (the owner's TV, 2026-12-27): the install that waited was forgotten,
 * and the update asked for the permission again and again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpdateWaitsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val apk by lazy { File(app.cacheDir, "u.apk").apply { writeText("apk") } }

    private fun allowed(yes: Boolean) = shadowOf(app.packageManager).setCanRequestPackageInstalls(yes)

    @Before @After fun idle() {
        UpdateInstaller.forget(app)
        UpdateInstaller.finished()
    }

    @Test fun whatWaitsIsWrittenDownAndGoesOnAfterARestart() = runBlocking<Unit> {
        allowed(false)
        assertFalse(UpdateInstaller.start(app, apk, "9.9"))
        assertEquals("9.9", Updates.wanted(app))

        UpdateInstaller.finished() // a new process knows only what was written
        allowed(true)
        UpdateInstaller.carryOn(app, apk, "9.9")
        assertNull("handed to the system", Updates.wanted(app))
        assertFalse(UpdateInstaller.state.value is Phase.NeedsPermission)
    }

    @Test fun stillNotAllowedIsSaidAndNothingOpensByItself() = runBlocking<Unit> {
        allowed(false)
        UpdateInstaller.start(app, apk, "9.9")
        shadowOf(app).clearNextStartedActivities()
        UpdateInstaller.finished()
        UpdateInstaller.carryOn(app, apk, "9.9")
        assertTrue((UpdateInstaller.state.value as Phase.NeedsPermission).still)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("9.9", Updates.wanted(app))
    }

    @Test fun laterForgetsItAndAnotherVersionIsLeftAlone() = runBlocking<Unit> {
        allowed(false)
        UpdateInstaller.start(app, apk, "9.9")
        UpdateInstaller.forget(app)
        assertNull(Updates.wanted(app))
        assertEquals(Phase.Idle, UpdateInstaller.state.value)
        allowed(true)
        UpdateInstaller.carryOn(app, apk, "9.9")
        assertEquals(Phase.Idle, UpdateInstaller.state.value)
    }

    @Test fun aVersionOffersItselfOnceAndAgainADayAfterLater() {
        val now = 1_800_000_000_000L
        assertTrue(Updates.offerDue(app, "9.9", now))
        Updates.markOffered(app, "9.9", now)
        assertFalse(Updates.offerDue(app, "9.9", now + TimeUnit.HOURS.toMillis(23)))
        assertTrue(Updates.offerDue(app, "9.9", now + TimeUnit.HOURS.toMillis(24)))
        assertTrue("a newer one doesn't wait", Updates.offerDue(app, "9.10", now + 1))
    }
}
