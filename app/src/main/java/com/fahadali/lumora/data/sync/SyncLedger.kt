package com.fahadali.lumora.data.sync

/**
 * What two paired devices know about the things they keep the same (a playlist, a plugin repository, a hidden group: one key
 * each), and when each last changed. Nobody who writes a setting has to tell it: [observe] is handed what is there now and
 * finds out what changed since the last time. Pure, and the same on both devices, so both come to the same end.
 *
 * - The later change wins. "Later" goes by the clock, but never before a change already seen: a TV with a wrong clock
 *   can't lose a change that was made on top of one it knew.
 * - What was there before the pairing has no time ([FOUND]): both sides' things are put together, nothing is removed, and
 *   where both have the same thing differently the phone's stays (its name sorts higher, see [Device]).
 * - Gone only counts as removed when this device really had it. What could not be put in place here (a plugin whose server
 *   is down) is [Item.waiting]: it stays on the other device and is tried again.
 */
class SyncLedger(items: Map<String, Item> = emptyMap(), val me: String) {
    /** [value] null: removed. [here]: how this device reads it back (it may write it differently), to notice its own changes by. */
    data class Item(val value: String?, val at: Long, val by: String, val here: String? = value, val waiting: Boolean = false)

    private val items = HashMap(items)
    fun items(): Map<String, Item> = items.toMap()

    /**
     * [now]: everything there is on this device, of the areas [read] can answer for. An area that is switched off or could not
     * be read is left out of both: its absence says nothing. [made]: when it was really changed, where the thing itself knows
     * (this may be hours after it). [same]: values that differ only in what is this device's own business.
     */
    fun observe(
        now: Map<String, String>, clock: Long, made: (String) -> Long? = { null }, same: (String, String) -> Boolean = { a, b -> a == b },
        read: (String) -> Boolean = { true },
    ) {
        val first = items.isEmpty()
        val at = maxOf(clock, (items.values.maxOfOrNull { it.at } ?: 0L) + 1)
        for ((key, value) in now) {
            val had = items[key]
            when {
                had == null -> items[key] = Item(value, made(key) ?: if (first) FOUND else at, me)
                // Asked for by the other device, and here by now, by whatever way.
                had.waiting && had.value == value -> items[key] = had.copy(here = value, waiting = false)
                had.waiting -> Unit
                had.here == value -> Unit
                had.here != null && same(had.here, value) -> items[key] = had.copy(value = value, here = value)
                // Never before what this device already knew of it.
                else -> items[key] = Item(value, made(key)?.let { maxOf(it, had.at + 1) } ?: at, me)
            }
        }
        for ((key, had) in items.toMap()) {
            if (key in now || had.value == null || had.waiting || !read(key)) continue
            items[key] = Item(null, at, me)
        }
    }

    /** What the other device is told. */
    fun told(share: (String) -> Boolean = { true }): Map<String, Item> =
        items.filterKeys(share).mapValues { (_, i) -> Item(i.value, i.at, i.by) }

    /**
     * Takes in what the other device [told]: what has to change here, by key (null: remove it). Say how it went: [done].
     * [first]: the time now, when the two have only just met. Then nothing is removed on either side: what one of them threw
     * away long before knowing the other says nothing about what the other has.
     */
    fun merge(theirs: Map<String, Item>, first: Long? = null, share: (String) -> Boolean = { true }): Map<String, String?> {
        val change = LinkedHashMap<String, String?>()
        for ((key, new) in theirs) {
            if (!share(key)) continue
            val had = items[key]
            if (first != null) {
                if (new.value == null) continue
                if (had != null && had.value == null) {
                    items[key] = Item(new.value, maxOf(first, had.at + 1, new.at), me, here = had.here, waiting = true)
                    change[key] = new.value
                    continue
                }
            }
            if (had != null && !new.isAfter(had)) continue
            if (had != null && had.value == new.value && !had.waiting) {
                items[key] = had.copy(at = new.at, by = new.by)
                continue
            }
            // Never had it, and it is gone: nothing to do, only to remember.
            if (had?.here == null && new.value == null) {
                items[key] = Item(null, new.at, new.by)
                continue
            }
            items[key] = Item(new.value, new.at, new.by, here = had?.here, waiting = true)
            change[key] = new.value
        }
        return change
    }

    /** What still has to be put in place here: from now, and from the times it did not work. */
    fun waiting(share: (String) -> Boolean = { true }): Map<String, String?> =
        items.filter { (key, i) -> i.waiting && share(key) }.mapValues { it.value.value }

    /** [key] is in place; [here]: how this device reads it now (null: it is gone). Not called: it stays waiting. */
    fun done(key: String, here: String?) {
        val i = items[key] ?: return
        items[key] = i.copy(here = here, waiting = false)
    }

    private fun Item.isAfter(o: Item): Boolean = when {
        at != o.at -> at > o.at
        // Found on both: what is there beats what is not, then the higher name.
        by != o.by -> by > o.by
        else -> false
    }

    companion object {
        /** There before the pairing. */
        const val FOUND = 1L
    }
}
