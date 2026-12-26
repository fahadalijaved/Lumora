package com.fahadali.lumora.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A lock that goes over to a paired device opens with the same PIN there, and only with it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ProfileLockCarryTest {
    private fun lock(name: String) = ProfileLock(RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE))

    @Test fun theSamePinOpensItOnTheOther() {
        val phone = lock("phone")
        val tv = lock("tv")
        tv.set(9, "0000")
        assertNull(phone.carried(1))
        phone.set(1, "4821")
        val carried = phone.carried(1)!!
        assertFalse("4821" in carried)
        tv.carry(5, carried)
        assertTrue(tv.isLocked(5))
        assertTrue(tv.check(5, "4821"))
        assertFalse(tv.check(5, "4822"))
        // Its own still open as before, and what came goes on unchanged.
        assertTrue(tv.check(9, "0000"))
        assertEquals(carried, tv.carried(5))
        tv.set(5, "1111")
        assertTrue(tv.check(5, "1111"))
        assertFalse(tv.check(5, "4821"))
    }
}
