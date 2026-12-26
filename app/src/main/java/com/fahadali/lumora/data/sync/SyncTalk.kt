package com.fahadali.lumora.data.sync

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One device's side of keeping things the same: its [areas], and the ledger of what changed when, in [file] (it has the logins
 * in it, so it lives where no backup looks). The same code on the phone and on the TV.
 */
class SyncTalk(private val file: File, private val me: String, private val areas: List<SyncArea>, private val clock: () -> Long = System::currentTimeMillis) {
    /** One at a time: the TV also looks by itself. */
    private val one = kotlinx.coroutines.sync.Mutex()

    private fun load() = SyncLedger(runCatching { fromJson(file.readText()) }.getOrDefault(emptyMap()), me)

    private fun save(ledger: SyncLedger) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(toJson(ledger.items(), whole = true))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /** What this device tells the other one, of the areas both [share]. */
    suspend fun told(share: Set<String>): String = one.withLock {
        val ledger = load()
        look(ledger, share)
        save(ledger)
        toJson(ledger.told { areaOf(it) in share }, whole = false)
    }

    /** Only writes down what changed, near the time it did: a TV may not be asked for hours. */
    suspend fun note(share: Set<String>) = one.withLock {
        val ledger = load()
        val before = ledger.items()
        look(ledger, share)
        if (ledger.items() != before) save(ledger)
    }

    /** What the other one [told], put in place here; [first]: they have only just been paired. Returns how many things could not be, for now. */
    suspend fun hear(told: String, share: Set<String>, first: Boolean = false): Int = one.withLock {
        val ledger = load()
        // What was changed here while the two were talking is not overwritten unseen.
        look(ledger, share)
        ledger.merge(fromJson(told), if (first) clock() else null) { areaOf(it) in share }
        // Written down before anything is touched: cut off half way, the rest is still known to be wanted, not missing.
        save(ledger)
        // In the areas' order: playlists and profiles before what belongs to them.
        val waiting = ledger.waiting { areaOf(it) in share }
        val put = HashSet<String>()
        for (area in areas) {
            val mine = waiting.filterKeys { areaOf(it) == area.name }
            if (mine.isNotEmpty()) put += area.putAll(mine)
        }
        val now = areas.filter { it.name in share }.mapNotNull { readOrNull(it) }.fold(HashMap<String, String>()) { all, m -> all.apply { putAll(m) } }
        for (key in put) ledger.done(key, now[key])
        save(ledger)
        waiting.size - put.size
    }

    private suspend fun look(ledger: SyncLedger, share: Set<String>) {
        val reads = areas.filter { it.name in share }.mapNotNull { a -> lookOrNull(a)?.let { a.name to it } }.toMap()
        ledger.observe(
            reads.values.fold(HashMap()) { all, r -> all.apply { putAll(r.things) } }, clock(),
            made = { key -> reads[areaOf(key)]?.made?.invoke(key) },
            // (Only values of one key are ever compared: any area that has a view of its own on it.)
            same = { a, b -> a == b || reads.values.any { it.same(a, b) } },
        ) { key -> reads[areaOf(key)]?.answers?.invoke(key) == true }
    }

    private suspend fun lookOrNull(a: SyncArea): SyncRead? = try {
        a.look()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun readOrNull(a: SyncArea): Map<String, String>? = lookOrNull(a)?.things

    private fun areaOf(key: String) = SyncKey.parts(key).first()

    internal companion object {
        /** [whole]: with what only this device needs to know. */
        fun toJson(items: Map<String, SyncLedger.Item>, whole: Boolean): String = JsonObject().apply {
            for ((key, i) in items) add(key, JsonObject().apply {
                i.value?.let { addProperty("v", it) }
                addProperty("at", i.at)
                addProperty("by", i.by)
                if (whole) {
                    i.here?.let { addProperty("here", it) }
                    if (i.waiting) addProperty("waiting", true)
                }
            })
        }.toString()

        fun fromJson(json: String): Map<String, SyncLedger.Item> = JsonParser.parseString(json).asJsonObject.entrySet().associate { (key, e) ->
            val o = e.asJsonObject
            key to SyncLedger.Item(o.get("v")?.asString, o.get("at").asLong, o.get("by").asString, o.get("here")?.asString, o.has("waiting"))
        }
    }
}
