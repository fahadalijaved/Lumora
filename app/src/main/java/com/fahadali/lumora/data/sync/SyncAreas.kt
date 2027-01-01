package com.fahadali.lumora.data.sync

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.CategoryPrefs
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.plugins.PluginStore
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.MessageDigest

/**
 * One kind of thing that is kept the same on paired devices, as keys and values ([SyncLedger]). A key never has one of this
 * device's own row ids in it: they are different on the other one.
 */
interface SyncArea {
    /** What its keys start with, and what its switch is stored under. */
    val name: String

    /** Everything there is; null when it can't be said right now (nothing is taken for removed then). */
    suspend fun read(): Map<String, String>?

    /** [read], and what is to be known about it. */
    suspend fun look(): SyncRead? = read()?.let { SyncRead(it) }

    /** Puts [value] in place, or takes [key] away (null). False: not now, try again another time. */
    suspend fun put(key: String, value: String?): Boolean

    /** All of [changes] (what others stand on first): the keys that are in place. An area with thousands of small ones does better. */
    suspend fun putAll(changes: Map<String, String?>): Set<String> = changes.entries
        // Removals last: the only profile replaced by another is not the last one any more by then.
        .sortedWith(compareBy({ it.value == null }, { SyncKey.parts(it.key).size })).mapNotNullTo(HashSet()) { (key, value) ->
        val ok = try {
            put(key, value)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        key.takeIf { ok }
    }
}

/**
 * What an area found. [answers]: whether it can speak for this key at all: a title of somebody who isn't among those it looked
 * at (signed in since, gone) is not "removed". [made]: when a thing was really changed, if it says so itself. [same]: no change.
 */
class SyncRead(
    val things: Map<String, String>, val answers: (String) -> Boolean = { true },
    val made: (String) -> Long? = { null }, val same: (String, String) -> Boolean = { a, b -> a == b },
)

/** The parts of a key, whatever is in them. */
internal object SyncKey {
    private const val SEP = "\u001F"
    fun of(vararg parts: String) = parts.joinToString(SEP)
    fun parts(key: String): List<String> = key.split(SEP)
}

/**
 * What a playlist is called between the devices. Worked out from its server and user the first time (so a login that was typed
 * on both is ONE playlist), then kept: a new password or address later is a change of it, not another playlist.
 */
internal class SyncIds(private val prefs: SharedPreferences) {
    private fun of(p: PlaylistEntity, taken: Set<String>): String = known(p.id) ?: free(from(p.source, p.xtreamUser), taken).also { set(p.id, it) }

    /** [playlists] by their ids. One that moved to another server keeps its id, so a new one at the old address needs its own. */
    fun lists(playlists: List<PlaylistEntity>): Map<String, PlaylistEntity> {
        val mine = playlists.filter { !it.isStremio && !it.isLocalFile }
        val taken = mine.mapNotNullTo(HashSet()) { known(it.id) }
        return mine.associateBy { of(it, taken).also { id -> taken += id } }
    }

    private fun free(base: String, taken: Set<String>) = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { it !in taken }

    /**
     * A Stremio profile's: of the same account, else of the same name, is the same person on both. [taken]: a second one of
     * that name on this device is somebody else. [own]: the name nobody chose ("Me" on every phone) says nothing about who it
     * is: this device's id goes in, or two people's would become one on the TV they share.
     */
    fun ofProfile(p: PlaylistEntity, account: String?, taken: Set<String>, own: String?): String = known(p.id)
        ?: free(from("stremio://" + (account ?: "name/" + p.name.trim() + own?.let { "/$it" }.orEmpty()).lowercase(), null), taken).also { set(p.id, it) }

    /** The one it was given before, if any. */
    fun known(playlistId: Long): String? = prefs.getString(KEY + playlistId, null)

    fun forget(playlistId: Long) = prefs.edit { remove(KEY + playlistId) }

    fun set(playlistId: Long, id: String) = prefs.edit { putString(KEY + playlistId, id) }

    companion object {
        private const val KEY = "id_"

        /** http or https, a slash more or less: the same server. */
        fun from(source: String, user: String?): String {
            val address = source.trim().substringAfter("://").trimEnd('/')
            // The server's name in any letters; what comes after it (a path, a token) exactly.
            val host = address.substringBefore('/')
            val plain = host.lowercase() + address.removePrefix(host)
            return MessageDigest.getInstance("SHA-256").digest("$plain\n${user.orEmpty()}".toByteArray())
                .take(12).joinToString("") { "%02x".format(it) }
        }
    }
}

/** The IPTV playlists: logins and names, and what was set for them (hidden and pinned groups, channel names, what loads). */
internal class ListsArea(private val app: LumoraApp, private val ids: SyncIds, private val refresh: (Long) -> Unit) : SyncArea {
    override val name = "lists"

    private suspend fun mine(): Map<String, PlaylistEntity> =
        // (Not a file of this phone: of no use on a TV.)
        ids.lists(app.database.playlists().getAll())

    override suspend fun read(): Map<String, String> {
        val out = HashMap<String, String>()
        for ((id, p) in mine()) {
            out[SyncKey.of(name, LIST, id)] = JsonObject().apply {
                addProperty("name", p.name)
                addProperty("source", p.source)
                p.userAgent?.let { addProperty("agent", it) }
                p.xtreamUser?.let { addProperty("user", it) }
                p.xtreamPass?.let { addProperty("pass", it) }
                p.epgOverride?.let { addProperty("guide", it) }
            }.toString()
            val look = app.stremioProfiles.look(p.id, p.name)
            out[SyncKey.of(name, LOOK, id)] = JsonObject().apply {
                addProperty("sign", look.avatar)
                addProperty("colour", look.color)
                addProperty("shape", look.shape)
            }.toString()
            for (kind in Kind.ALL + CategoryPrefs.ONE) {
                for (g in app.categoryPrefs.hidden(p.id, kind)) out[SyncKey.of(name, HIDDEN, id, kind, g)] = ON
                val pinned = app.categoryPrefs.pinned(p.id, kind)
                if (pinned.isNotEmpty()) out[SyncKey.of(name, PINNED, id, kind)] = JsonArray().apply { pinned.forEach(::add) }.toString()
            }
            for ((url, called) in app.channelNames.of(p.id)) out[SyncKey.of(name, CALLED, id, url)] = called
            for (kind in app.listParts.leftOut(p.id)) out[SyncKey.of(name, LEFT_OUT, id, kind)] = ON
        }
        return out
    }

    override suspend fun put(key: String, value: String?): Boolean {
        val part = SyncKey.parts(key)
        val what = part.getOrNull(1) ?: return true
        val id = part.getOrNull(2) ?: return true
        val p = mine()[id]
        if (what == LIST) return putList(id, p, value)
        // Its playlist isn't here: taken away is then taken away, anything else waits for it.
        if (p == null) return value == null
        if (what == LOOK) {
            val o = value?.let { JsonParser.parseString(it).asJsonObject } ?: return true
            val look = app.stremioProfiles.look(p.id, p.name)
            app.stremioProfiles.setLook(p.id, look.copy(avatar = o.get("sign").asInt, color = o.get("colour").asInt, shape = o.get("shape").asInt))
            return true
        }
        val kind = part.getOrNull(3) ?: return true
        when (what) {
            HIDDEN -> app.categoryPrefs.setHidden(p.id, kind, part.getOrNull(4) ?: return true, value != null)
            PINNED -> app.categoryPrefs.setPinnedOrder(p.id, kind, value?.let(::strings).orEmpty())
            CALLED -> app.database.channels().byUrl(p.id, kind)?.let { app.repository.renameChannel(it, value.orEmpty()) }
                ?: app.channelNames.set(p.id, kind, value.orEmpty())
            LEFT_OUT -> {
                val changed = (kind in app.listParts.leftOut(p.id)) != (value != null)
                if (changed && app.listParts.set(p.id, kind, load = value == null)) refresh(p.id)
            }
        }
        return true
    }

    private suspend fun putList(id: String, p: PlaylistEntity?, value: String?): Boolean {
        val repo = app.repository
        if (value == null) {
            p?.let { repo.deletePlaylist(it.id) }
            return true
        }
        val o = JsonParser.parseString(value).asJsonObject
        fun text(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
        val source = text("source") ?: return true
        val called = text("name").orEmpty()
        val user = text("user")
        val pass = text("pass")
        val row = if (p == null) {
            val new = if (user != null && pass != null) repo.addXtream(called, source, user, pass, text("agent")) else repo.addPlaylist(called, source, text("agent"))
            ids.set(new, id)
            new
        } else p.id
        val changed = p == null || repo.editPlaylist(row, called, source, text("agent"), user, pass)
        val guide = repo.setEpgOverride(row, text("guide"))
        if (changed || guide) refresh(row)
        return true
    }

    private fun strings(json: String) = JsonParser.parseString(json).asJsonArray.map { it.asString }

    private companion object {
        const val LIST = "list"
        const val LOOK = "look"
        const val HIDDEN = "hidden"
        const val PINNED = "pinned"
        const val CALLED = "called"
        const val LEFT_OUT = "left out"
        const val ON = "1"
    }
}

/**
 * The plugin repositories and which of their plugins are on. Only the addresses: each device downloads the code itself.
 * With them the sources marked "Wrong video" ([wrong]).
 */
internal class PluginsArea(private val wrong: com.fahadali.lumora.data.stremio.WrongVideos? = null, private val store: () -> PluginStore?) : SyncArea {
    override val name = "plugins"

    override suspend fun read(): Map<String, String>? {
        val s = store()?.also { it.ensureLoaded() }?.state?.value ?: return null
        val out = HashMap<String, String>()
        for (r in s.repos) {
            out[SyncKey.of(name, REPO, r.url)] = ON
            for (p in r.scrapers) s.switched[p.key]?.let { out[SyncKey.of(name, PLUGIN, r.url, p.id)] = if (it) ON else OFF }
        }
        if (!s.enabled) out[SyncKey.of(name, ALL)] = OFF
        wrong?.all()?.forEach { (title, file) -> out[SyncKey.of(name, WRONG, title, file)] = ON }
        return out
    }

    override suspend fun put(key: String, value: String?): Boolean {
        SyncKey.parts(key).let { p ->
            if (p.getOrNull(1) == WRONG) {
                if (p.size == 4) wrong?.put(p[2], p[3], value != null)
                return true
            }
        }
        val store = store()?.also { it.ensureLoaded() } ?: return false
        val part = SyncKey.parts(key)
        when (part.getOrNull(1)) {
            ALL -> store.setEnabled(value != OFF)
            REPO -> {
                val url = part.getOrNull(2) ?: return true
                val here = store.state.value.repos.any { it.url == url }
                if (value == null) { if (here) store.remove(url) } else if (!here) return store.add(url).isSuccess
            }
            PLUGIN -> {
                val repo = store.state.value.repos.firstOrNull { it.url == part.getOrNull(2) } ?: return value == null
                // Switched back to what the repository says is never stored: only a switch is.
                val plugin = repo.scrapers.firstOrNull { it.id == part.getOrNull(3) } ?: return value == null
                store.setOn(plugin, if (value == null) plugin.defaultOn else value == ON)
            }
        }
        return true
    }

    private companion object {
        const val WRONG = "wrong"
        const val REPO = "repo"
        const val PLUGIN = "plugin"
        const val ALL = "all"
        const val ON = "1"
        const val OFF = "0"
    }
}
