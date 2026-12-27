package com.fahadali.lumora.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A finger opens only the lock whose PIN was typed: a new PIN, here or from the TV, has to be typed first. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ProfileFingerTest {
    private fun prefs(name: String) = RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test fun onlyForTheLockItWasSetFor() {
        val lock = ProfileLock(prefs("settings"))
        val finger = ProfileFinger(prefs("secrets"), lock)
        finger.set(1, true)
        assertFalse("no lock, nothing to open", finger.opens(1))
        lock.set(1, "4821")
        lock.set(2, "4821")
        assertFalse(finger.opens(1))
        finger.set(1, true)
        assertTrue(finger.opens(1))
        assertFalse(finger.opens(2))
        lock.set(1, "1111")
        assertFalse(finger.opens(1))
        finger.set(1, true)
        lock.carry(1, "othersalt:otherhash")
        assertFalse(finger.opens(1))
        finger.set(1, true)
        finger.set(1, false)
        assertFalse(finger.opens(1))
    }
}
