package com.fahadali.lumora.ui.lumen.moments

import com.fahadali.lumora.ui.lumen.moments.MomentPolicy.Block
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MomentPolicyTest {

    /** Everything allowed, unless a test turns one thing off. */
    private fun decide(
        settingOn: Boolean = true,
        id: String? = "dQw4w9WgXcQ",
        failed: Boolean = false,
        online: Boolean = true,
        unmetered: Boolean = true,
        validated: Boolean = true,
        powerSave: Boolean = false,
        animators: Boolean = true,
    ): Block? = MomentPolicy.decide(settingOn, id, failed, online, unmetered, validated, powerSave, animators)

    @Test
    fun allowedOnUnmeteredValidatedWifi() {
        assertNull(decide())
    }

    @Test
    fun eachBlockAlone() {
        assertEquals(Block.SETTING, decide(settingOn = false))
        assertEquals(Block.NO_TRAILER, decide(id = null))
        assertEquals(Block.NO_TRAILER, decide(id = ""))
        assertEquals(Block.NO_TRAILER, decide(id = "   "))
        assertEquals(Block.FAILED, decide(failed = true))
        assertEquals(Block.OFFLINE, decide(online = false))
        assertEquals(Block.METERED, decide(unmetered = false))
        assertEquals(Block.METERED, decide(validated = false))
        assertEquals(Block.POWER_SAVE, decide(powerSave = true))
        assertEquals(Block.NO_MOTION, decide(animators = false))
    }

    @Test
    fun theFirstBlockWinsInOrder() {
        // All of them at once: the setting first ...
        val all = { setting: Boolean, id: String?, failed: Boolean, online: Boolean, metered: Boolean, power: Boolean ->
            decide(setting, id, failed, online, !metered, !metered, power, animators = false)
        }
        assertEquals(Block.SETTING, all(false, null, true, false, true, true))
        // ... then no trailer, failed, offline, metered, power save, no motion.
        assertEquals(Block.NO_TRAILER, all(true, null, true, false, true, true))
        assertEquals(Block.FAILED, all(true, "id12345", true, false, true, true))
        assertEquals(Block.OFFLINE, all(true, "id12345", false, false, true, true))
        assertEquals(Block.METERED, all(true, "id12345", false, true, true, true))
        assertEquals(Block.POWER_SAVE, all(true, "id12345", false, true, false, true))
        assertEquals(Block.NO_MOTION, all(true, "id12345", false, true, false, false))
    }

    @Test
    fun meteredNeedsBothUnmeteredAndValidated() {
        assertEquals(Block.METERED, decide(unmetered = false, validated = true))
        assertEquals(Block.METERED, decide(unmetered = true, validated = false))
        assertEquals(Block.METERED, decide(unmetered = false, validated = false))
        assertNull(decide(unmetered = true, validated = true))
    }

    @Test
    fun failedSetIsSessionWide() {
        val id = "policyTest_1"
        assertEquals(false, MomentPolicy.hasFailed(id))
        MomentPolicy.markFailed("  $id ")
        assertEquals(true, MomentPolicy.hasFailed(id))
        assertEquals(false, MomentPolicy.hasFailed(""))
        assertEquals(false, MomentPolicy.hasFailed(null))
    }
}
