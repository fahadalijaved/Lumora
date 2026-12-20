package com.fahadali.lumora.ui.common

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom bar's "Navigation bar on scroll" modes (W4-NAVBAR) and the room lists keep for it:
 * hide / shrink / collapse parsing, both compact modes count as "shrink" for the top strip, and the
 * settled room changes only when the bar settles, never per frame of its animation.
 */
class FloatingBarHiderModeTest {

    @Test fun modesParse() {
        assertEquals(FloatingBarHider.MODE_HIDE, FloatingBarHider.modeOf("hide"))
        assertEquals(FloatingBarHider.MODE_SHRINK, FloatingBarHider.modeOf("shrink"))
        assertEquals(FloatingBarHider.MODE_COLLAPSE, FloatingBarHider.modeOf("collapse"))
        assertEquals("the stored value", "collapse", FloatingBarHider.MODE_COLLAPSE)
        assertEquals("missing: hide (the default)", FloatingBarHider.MODE_HIDE, FloatingBarHider.modeOf(null))
        assertEquals("unknown: hide", FloatingBarHider.MODE_HIDE, FloatingBarHider.modeOf("bounce"))
    }

    @Test fun shrinkModeForBothCompactModes() {
        assertTrue(FloatingBarHider.isCompactMode(FloatingBarHider.MODE_SHRINK))
        assertTrue(FloatingBarHider.isCompactMode(FloatingBarHider.MODE_COLLAPSE))
        assertFalse(FloatingBarHider.isCompactMode(FloatingBarHider.MODE_HIDE))
        assertFalse(FloatingBarHider.isCompactMode(null))
    }

    @Test fun settledRoomFollowsTheFullBarWhileExpanded() {
        val room = FloatingBarRoom()
        assertTrue(room.setFull(240))
        assertEquals(240, room.settled)
        assertTrue("the gesture bar's inset grew", room.setFull(260))
        assertEquals(260, room.settled)
        assertFalse("same height: no change", room.setFull(260))
    }

    @Test fun shrinkChangesTheRoomOnlyOnSettle() {
        val room = FloatingBarRoom()
        room.setFull(240)
        // The shrink runs (frames of the bar's own animation): nothing here is told, nothing moves.
        repeat(20) { assertEquals("mid-shrink frame $it", 240, room.settled) }
        assertTrue("settled shrunk: one step", room.settle(compact = true, dropPx = 60))
        assertEquals(180, room.settled)
        assertTrue(room.compact)
        // The full height reported again by a layout while shrunk: still the shrunk bar's room.
        assertFalse(room.setFull(240))
        assertEquals(180, room.settled)
        // Back to full size: again one step, on the settle.
        assertTrue(room.settle(compact = false))
        assertEquals(240, room.settled)
        assertFalse(room.compact)
    }

    @Test fun collapseKeepsTheBarsTop() {
        val room = FloatingBarRoom()
        room.setFull(240)
        // The collapsed pill keeps the host's top: the room is the same, and nothing re-pads.
        assertFalse(room.settle(compact = true, dropPx = 0))
        assertEquals(240, room.settled)
        assertTrue(room.compact)
    }

    @Test fun modeFollowsAPrefsChange() {
        val prefs = FakePrefs()
        val setting = FloatingBarModeSetting(prefs)
        assertEquals("nothing stored: hide", FloatingBarHider.MODE_HIDE, setting.mode)
        prefs.edit().putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_COLLAPSE).apply()
        assertEquals("changed in Settings: collapse at once", FloatingBarHider.MODE_COLLAPSE, setting.mode)
        prefs.edit().putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_SHRINK).commit()
        assertEquals(FloatingBarHider.MODE_SHRINK, setting.mode)
        prefs.edit().putString(FloatingBarHider.KEY_SCROLL_MODE, "bounce").apply()
        assertEquals("unknown: hide", FloatingBarHider.MODE_HIDE, setting.mode)
        prefs.edit().putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_COLLAPSE).apply()
        prefs.edit().clear().apply()
        assertEquals("cleared: hide", FloatingBarHider.MODE_HIDE, setting.mode)
    }

    @Test fun modeIsCachedNotReadPerCall() {
        val prefs = FakePrefs()
        prefs.edit().putString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_SHRINK).apply()
        val setting = FloatingBarModeSetting(prefs)
        val reads = prefs.reads
        repeat(100) { assertEquals(FloatingBarHider.MODE_SHRINK, setting.mode) }
        assertEquals("no prefs read per call", reads, prefs.reads)
        prefs.edit().putString("living_art", "x").apply()
        assertEquals("another key: not read again", reads, prefs.reads)
        assertEquals(FloatingBarHider.MODE_SHRINK, setting.mode)
    }

    @Test fun dropNeverMakesNegativeRoom() {
        val room = FloatingBarRoom()
        room.setFull(30)
        room.settle(compact = true, dropPx = 60)
        assertEquals(0, room.settled)
    }

    /**
     * A SharedPreferences that tells its listeners on apply / commit (the key, or null on a clear,
     * as API 30+ does) and keeps them weakly, as the real one does.
     */
    private class FakePrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()
        private val listeners = java.util.WeakHashMap<SharedPreferences.OnSharedPreferenceChangeListener, Any>()
        var reads = 0
            private set

        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String?, defValue: String?): String? {
            reads++
            return values[key] as? String ?: defValue
        }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {
            listeners[l] = Any()
        }
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {
            listeners.remove(l)
        }

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val puts = HashMap<String, Any?>()
            private val removes = HashSet<String>()
            private var clear = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                puts[key] = value
                return this
            }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor {
                puts[key] = values
                return this
            }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                puts[key] = value
                return this
            }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                puts[key] = value
                return this
            }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
                puts[key] = value
                return this
            }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                puts[key] = value
                return this
            }
            override fun remove(key: String): SharedPreferences.Editor {
                removes += key
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                clear = true
                return this
            }
            override fun commit(): Boolean {
                write()
                return true
            }
            override fun apply() = write()

            private fun write() {
                val changed = ArrayList<String?>()
                if (clear) {
                    values.clear()
                    changed += null
                }
                for (k in removes) {
                    values.remove(k)
                    changed += k
                }
                for ((k, v) in puts) {
                    values[k] = v
                    changed += k
                }
                for (k in changed) for (l in listeners.keys.toList()) l.onSharedPreferenceChanged(this@FakePrefs, k)
            }
        }
    }
}
