package com.fahadali.lumora.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLedgerTest {
    /** A device: what is on it, and its ledger (kept between two talks). */
    private class Device(name: String, vararg has: Pair<String, String>) {
        val has = hashMapOf(*has)
        val ledger = SyncLedger(me = name)
        /** Keys that can't be put in place right now. */
        val broken = HashSet<String>()
        /** How this device writes a value of its own. */
        var form: (String) -> String = { it }

        fun apply() {
            for ((k, v) in ledger.waiting()) {
                if (k in broken) continue
                if (v == null) has.remove(k) else has[k] = form(v)
                ledger.done(k, has[k])
            }
        }
    }

    private val phone = Device("1phone", "addon a" to "on", "name" to "Phone's")
    private val tv = Device("0tv", "addon b" to "on", "name" to "TV's")

    private fun talk(clock: Long, tvClock: Long = clock) {
        phone.ledger.observe(phone.has, clock)
        tv.ledger.observe(tv.has, tvClock)
        val p = phone.ledger.told()
        val t = tv.ledger.told()
        phone.ledger.merge(t)
        tv.ledger.merge(p)
        phone.apply()
        tv.apply()
    }

    @Test fun thePairingPutsBothTogetherAndRemovesNothing() {
        talk(1000)
        assertEquals(mapOf("addon a" to "on", "addon b" to "on", "name" to "Phone's"), phone.has.toMap())
        assertEquals(phone.has, tv.has)
    }

    @Test fun addedChangedAndRemovedGoBothWays() {
        talk(1000)
        phone.has["plugin"] = "x"
        tv.has.remove("addon a")
        tv.has["name"] = "Den"
        talk(2000)
        assertEquals(mapOf("addon b" to "on", "plugin" to "x", "name" to "Den"), phone.has.toMap())
        assertEquals(phone.has, tv.has)
        // And it stays that way: nothing comes back, nothing is sent around.
        talk(3000)
        assertEquals(phone.has, tv.has)
        assertEquals(3, phone.has.size)
    }

    @Test fun theLaterChangeWins() {
        talk(1000)
        phone.has["name"] = "first"
        phone.ledger.observe(phone.has, 2000)
        tv.has["name"] = "second"
        tv.ledger.observe(tv.has, 3000)
        talk(4000)
        assertEquals("second", phone.has["name"])
        assertEquals("second", tv.has["name"])
    }

    @Test fun aTvWithAWrongClockDoesNotLoseItsChange() {
        talk(50_000, tvClock = 5)
        phone.has["name"] = "new"
        talk(60_000, tvClock = 10)
        tv.has["name"] = "newer"
        talk(70_000, tvClock = 20)
        assertEquals("newer", phone.has["name"])
        assertEquals("newer", tv.has["name"])
    }

    @Test fun whatCouldNotBePutInPlaceIsNotTakenForRemoved() {
        talk(1000)
        tv.broken += "plugin"
        phone.has["plugin"] = "x"
        talk(2000)
        talk(3000)
        assertEquals("x", phone.has["plugin"])
        assertNull(tv.has["plugin"])
        tv.broken.clear()
        talk(4000)
        assertEquals("x", tv.has["plugin"])
    }

    @Test fun aNewPhoneLosesNothingToWhatWasThrownAwayBefore() {
        talk(1000)
        tv.has.remove("addon a")
        talk(2000)
        assertNull(phone.has["addon a"])
        val second = Device("1second", "addon a" to "on", "addon c" to "on")
        second.ledger.observe(second.has, 3000)
        tv.ledger.observe(tv.has, 3000)
        val s = second.ledger.told()
        second.ledger.merge(tv.ledger.told(), first = 3000)
        tv.ledger.merge(s, first = 3000)
        second.apply()
        tv.apply()
        assertEquals(mapOf("addon a" to "on", "addon b" to "on", "addon c" to "on", "name" to "Phone's"), second.has.toMap())
        assertEquals(second.has, tv.has)
        // And from there it goes on to the first phone.
        talk(4000)
        assertEquals("on", phone.has["addon a"])
    }

    @Test fun anAreaThatCouldNotBeReadSaysNothing() {
        talk(1000)
        tv.ledger.observe(emptyMap(), 2000) { false }
        phone.ledger.merge(tv.ledger.told())
        assertTrue(phone.ledger.waiting().isEmpty())
    }

    @Test fun aValueWrittenAnotherWayHereIsNoChange() {
        tv.form = { it.uppercase() }
        talk(1000)
        phone.has["name"] = "den"
        talk(2000)
        talk(3000)
        talk(4000)
        assertEquals("den", phone.has["name"])
        assertEquals("DEN", tv.has["name"])
    }

    /** Watched on the TV at 20:00 with no phone around, on the phone at 21:00, and the TV is asked at 22:00. */
    @Test fun whatWasWatchedLastWinsNotWhatWasNoticedLast() {
        val p = SyncLedger(me = "1p")
        val t = SyncLedger(me = "0t")
        p.observe(mapOf("film" to "21:00 at 1:40"), 2101, made = { 2100L })
        t.observe(mapOf("film" to "20:00 at 1:20"), 2200, made = { 2000L })
        val fromPhone = p.told()
        assertTrue(p.merge(t.told(), first = 2200).isEmpty())
        assertEquals("21:00 at 1:40", t.merge(fromPhone, first = 2200)["film"])
        // And from then on: seen on the phone, then further on the TV, though the phone is asked later.
        t.done("film", "21:00 at 1:40")
        t.observe(mapOf("film" to "23:00 at 1:55"), 2301, made = { 2300L })
        p.observe(mapOf("film" to "22:30 at 1:45"), 2400, made = { 2230L })
        assertEquals("23:00 at 1:55", p.merge(t.told())["film"])
    }

    @Test fun whatIsOnlyThisDevicesBusinessIsNoChange() {
        val p = SyncLedger(me = "1p")
        val same = { a: String, b: String -> a.substringBefore('|') == b.substringBefore('|') }
        p.observe(mapOf("film" to "1:40|page"), 1000, same = same)
        val before = p.told().getValue("film").at
        p.observe(mapOf("film" to "1:40|"), 2000, same = same)
        assertEquals(before, p.told().getValue("film").at)
        p.observe(mapOf("film" to "1:50|"), 3000, same = same)
        assertTrue(p.told().getValue("film").at > before)
    }

    /** Locked on the TV, never on the phone: paired, it is locked on both. */
    @Test fun pairingTakesNoLockAway() {
        tv.has["lock"] = "salt:hash"
        talk(1000)
        assertEquals("salt:hash", phone.has["lock"])
        assertEquals("salt:hash", tv.has["lock"])
        phone.has.remove("lock")
        talk(2000)
        assertNull(tv.has["lock"])
    }

    @Test fun removedHereWhileStillWaitingThereIsRemoved() {
        talk(1000)
        tv.broken += "plugin"
        phone.has["plugin"] = "x"
        talk(2000)
        phone.has.remove("plugin")
        tv.broken.clear()
        talk(3000)
        talk(4000)
        assertNull(phone.has["plugin"])
        assertNull(tv.has["plugin"])
    }
}
