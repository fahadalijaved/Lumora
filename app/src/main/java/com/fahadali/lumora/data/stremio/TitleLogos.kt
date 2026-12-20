package com.fahadali.lumora.data.stremio

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a title's artwork lives, for titles whose ids are NOT IMDb ids.
 *
 * IMDb titles don't need this: MetaHub serves their logo and backdrop at addresses built from the
 * id, so they are known the moment a card exists. Titles from TMDB-keyed catalogs have no such
 * address: theirs only came with the title's meta, ~0.4 s after the page opened - so their logo
 * arrived late and their page opened on the sharp poster, then swapped to the backdrop. The catalogs
 * DO send both with each item; the import was throwing them away.
 *
 * Filled from the catalogs at import and from every meta; kept in a small file so it is known
 * straight after a restart. Not the database on purpose: no schema change for a lookup table.
 */
open class ArtDirectory(private val fileName: String) {
    private val map = ConcurrentHashMap<String, String>()
    private var file: File? = null
    private val gson = Gson()
    @Volatile private var saveQueued = false

    /** Loads the saved directory (off the main thread; lookups simply miss until it's in). */
    fun init(context: Context) {
        val f = File(context.filesDir, fileName).also { file = it }
        io.execute {
            runCatching {
                if (!f.exists()) return@runCatching
                val saved: Map<String, String> = gson.fromJson(
                    f.readText(), object : TypeToken<Map<String, String>>() {}.type,
                ) ?: return@runCatching
                // What was learned since start-up wins over what was saved.
                saved.forEach { (k, v) -> map.putIfAbsent(k, v) }
            }
        }
    }

    /**
     * The address for a title or episode key. An episode ("stremio:series:tmdb:123:1:2") falls back
     * to its title ("stremio:series:tmdb:123") by dropping trailing ":number" parts.
     */
    fun get(url: String?): String? {
        var key = url ?: return null
        repeat(3) {
            map[key]?.let { return it }
            val cut = key.lastIndexOf(':')
            if (cut <= 0 || key.substring(cut + 1).toIntOrNull() == null) return null
            key = key.substring(0, cut)
        }
        return map[key]
    }

    fun put(url: String, address: String?) {
        if (!usable(address)) return
        if (map.put(url, address!!) != address) scheduleSave()
    }

    fun putAll(entries: Map<String, String>) {
        var changed = false
        entries.forEach { (k, v) -> if (usable(v) && map.put(k, v) != v) changed = true }
        if (changed) scheduleSave()
    }

    private fun usable(address: String?) = !address.isNullOrBlank()

    /** Written at most every couple of seconds, in the background (an import adds thousands at once). */
    private fun scheduleSave() {
        val f = file ?: return
        if (saveQueued) return
        saveQueued = true
        io.schedule({
            saveQueued = false
            runCatching {
                val tmp = File(f.path + ".tmp")
                tmp.writeText(gson.toJson(HashMap(map)))
                tmp.renameTo(f)
            }
        }, 2, java.util.concurrent.TimeUnit.SECONDS)
    }

    private companion object {
        /** One background thread for every directory's reads and writes. */
        val io: java.util.concurrent.ScheduledExecutorService =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "title-art").apply { isDaemon = true }
            }
    }
}

/** Each title's logo (the name drawn as a picture). */
object TitleLogos : ArtDirectory("title_logos.json")

/** Each title's wide backdrop (the details page's wall, the hero, the player's loading cover). */
object TitleBackdrops : ArtDirectory("title_backdrops.json")
