package com.fahadali.lumora.data.sync

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One device's side of keeping things the same: its [areas], and the ledger of what changed when, in [file] (it has the logins
 * in it, so it lives where no backup looks). The same code on the phone and on the TV.
 */
class SyncTalk(private val file: File, private val me: String, private val areas: List<SyncArea>, private val clock: () -> Long = System::currentTimeMillis) {
    private fun load() = SyncLedger(runCatching { fromJson(file.readText()) }.getOrDefault(emptyMap()), me)

    private fun save(ledger: SyncLedger) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(toJson(ledger.items(), whole = true))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /** What this device tells the other one, of the areas both [share]. */
    suspend fun told(share: Set<String>): String {
        val ledger = load()
        look(ledger, share)
        save(ledger)
        return toJson(ledger.told { areaOf(it) in share }, whole = false)
    }

    /** What the other one [told], put in place here; [first]: they have only just been paired. Returns how many things could not be, for now. */
    suspend fun hear(told: String, share: Set<String>, first: Boolean = false): Int {
        val ledger = load()
        ledger.merge(fromJson(told), if (first) clock() else null) { areaOf(it) in share }
        // Written down before anything is touched: cut off half way, the rest is still known to be wanted, not missing.
        save(ledger)
        val byName = areas.associateBy { it.name }
        // A playlist before what belongs to it, a repository before its plugins: the shorter key.
        val waiting = ledger.waiting { areaOf(it) in share }.entries.sortedBy { SyncKey.parts(it.key).size }
        val put = ArrayList<String>()
        for ((key, value) in waiting) {
            val area = byName[areaOf(key)] ?: continue
            val ok = try {
                area.put(key, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (ok) put += key
        }
        val now = areas.filter { it.name in share }.mapNotNull { readOrNull(it) }.fold(HashMap<String, String>()) { all, m -> all.apply { putAll(m) } }
        for (key in put) ledger.done(key, now[key])
        save(ledger)
        return waiting.size - put.size
    }

    private suspend fun look(ledger: SyncLedger, share: Set<String>) {
        val now = HashMap<String, String>()
        val read = HashSet<String>()
        for (a in areas) if (a.name in share) readOrNull(a)?.let { now += it; read += a.name }
        ledger.observe(now, clock()) { areaOf(it) in read }
    }

    private suspend fun readOrNull(a: SyncArea): Map<String, String>? = try {
        a.read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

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
