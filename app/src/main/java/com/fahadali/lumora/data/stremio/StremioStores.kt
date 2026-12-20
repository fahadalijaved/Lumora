package com.fahadali.lumora.data.stremio

import android.content.SharedPreferences

/**
 * The big Stremio values live in files of their own, not in the default settings file: every
 * profile's addon manifests (`stremio_addons_<id>`, `stremio_addons_hidden_<id>`, tens to hundreds
 * of KB of JSON) in [ADDONS_FILE], and the sources remembered per title (`stremio_stream_memory_<id>`)
 * in [STREAMS_FILE]. The default file is read in full at every start and REWRITTEN in full at every
 * settings change (a tab switch wrote the active playlist), so carrying them there made every one
 * of those slow, on the main thread when an activity stopped.
 *
 * Moved once by [migrate] (off the main thread, at start). Until it has run, and in case it was
 * interrupted, [read] still finds a value in the old file: the new file first, then the old one,
 * then the new one again (the migration copies before it removes, so a value is never in neither).
 * Writes go to the new file only ([write]); a stale copy left in the old file is never read again
 * (the new one wins) and goes with the next migration.
 *
 * Both files are ordinary SharedPreferences, so device backups take them just as they took the
 * default file (res/xml/data_extraction_rules.xml only leaves out secrets.xml).
 */
object StremioStores {
    const val ADDONS_FILE = "stremio_addons"
    const val STREAMS_FILE = "stremio_streams"

    private val ADDON_KEY = Regex("""stremio_addons_(hidden_)?-?\d+""")
    private val STREAM_KEY = Regex("""stremio_stream_memory_-?\d+""")

    /** Writes of moved keys and the migration's copy, so a copy never lands on a newer write. */
    private val lock = Any()

    fun isAddonKey(key: String) = ADDON_KEY.matches(key)
    fun isStreamKey(key: String) = STREAM_KEY.matches(key)

    /** [key] from [store], else from the [old] (default) file it used to live in. */
    fun read(store: SharedPreferences, old: SharedPreferences, key: String): String? {
        if (store === old) return old.getString(key, null)
        return store.getString(key, null) ?: old.getString(key, null) ?: store.getString(key, null)
    }

    fun write(store: SharedPreferences, key: String, value: String) {
        synchronized(lock) { store.edit().putString(key, value).apply() }
    }

    /**
     * Moves the addon and stream keys out of [from] into [addons] / [streams]: copied (only when the
     * new file doesn't have the key yet: a value written there is newer), made durable, then removed
     * from [from]. Blocking: call it off the main thread. Returns how many keys left [from].
     */
    fun migrate(from: SharedPreferences, addons: SharedPreferences, streams: SharedPreferences): Int {
        if (from === addons || from === streams) return 0
        val moving = from.all.filter { (k, v) -> v is String && (isAddonKey(k) || isStreamKey(k)) }
        if (moving.isEmpty()) return 0
        synchronized(lock) {
            val a = addons.edit()
            val s = streams.edit()
            var toA = false
            var toS = false
            for ((k, v) in moving) {
                val dest = if (isAddonKey(k)) addons else streams
                if (dest.contains(k)) continue
                if (dest === addons) { a.putString(k, v as String); toA = true } else { s.putString(k, v as String); toS = true }
            }
            // On disk before the old copies go: a kill in between leaves both, never neither.
            if (toA && !a.commit()) return 0
            if (toS && !s.commit()) return 0
        }
        val r = from.edit()
        moving.keys.forEach { r.remove(it) }
        r.commit()
        return moving.size
    }

    /** A profile is deleted: its keys in the moved files go too (StremioProfiles.forget). */
    fun forget(stores: List<SharedPreferences>, profileId: Long) {
        for (p in stores) {
            val gone = p.all.keys.filter { it.endsWith("_$profileId") && it.startsWith("stremio_") }
            if (gone.isEmpty()) continue
            synchronized(lock) {
                val e = p.edit()
                gone.forEach { e.remove(it) }
                e.apply()
            }
        }
    }
}
