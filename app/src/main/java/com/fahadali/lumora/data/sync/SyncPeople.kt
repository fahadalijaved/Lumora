package com.fahadali.lumora.data.sync

import android.util.Base64
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.FavoriteEntity
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

private fun JsonObject.text(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString
private fun JsonObject.put(k: String, v: String?) { if (v != null) addProperty(k, v) }
private const val ON = "1"

/** [json] without [field], to compare by. */
private fun less(json: String, field: String): String =
    runCatching { JsonParser.parseString(json).asJsonObject.apply { remove(field) }.toString() }.getOrDefault(json)

/** The Stremio profiles by their id between the devices, oldest first. */
internal suspend fun LumoraApp.syncProfiles(ids: SyncIds): Map<String, PlaylistEntity> {
    val all = repository.stremioProfiles()
    val out = LinkedHashMap<String, PlaylistEntity>()
    val taken = all.mapNotNullTo(HashSet()) { ids.known(it.id) }
    val unnamed = getString(com.fahadali.lumora.R.string.profile_default_name)
    for (p in all) out[ids.ofProfile(p, stremioFor(p.id).accountEmail, taken, sync.me.id.takeIf { p.name == unnamed }).also { taken += it }] = p
    return out
}

/**
 * The profiles: name, look, picture, PIN lock, account, and the addons of one without an account (an account has its own list,
 * which both devices follow anyway). A locked one never arrives without its lock: that travels in the profile itself.
 */
internal class ProfilesArea(private val app: LumoraApp, private val ids: SyncIds) : SyncArea {
    override val name = "profiles"

    override suspend fun read(): Map<String, String> {
        val out = HashMap<String, String>()
        for ((id, p) in app.syncProfiles(ids)) {
            val look = app.stremioProfiles.look(p.id, p.name)
            out[SyncKey.of(name, WHO, id)] = JsonObject().apply {
                addProperty("name", p.name)
                addProperty("sign", look.avatar)
                addProperty("colour", look.color)
                addProperty("shape", look.shape)
                // For whoever has to make this profile first: it is never there without its lock. What counts is LOCK.
                put("lock", app.profileLock.carried(p.id))
            }.toString()
            // A thing of its own: one side having none is no reason to take the other's away when they are paired.
            app.profileLock.carried(p.id)?.let { out[SyncKey.of(name, LOCK, id, "")] = it }
            look.photo?.let(::File)?.takeIf { it.length() in 1..MOST }?.let {
                out[SyncKey.of(name, PHOTO, id, "")] = Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)
            }
            val repo = app.stremioFor(p.id)
            val key = repo.accountKey
            val email = repo.accountEmail
            if (key != null && email != null) {
                out[SyncKey.of(name, ACCOUNT, id, "")] = JsonObject().apply { addProperty("key", key); addProperty("email", email) }.toString()
            } else {
                // By what the addon calls itself: set up differently on each, it is still one addon (as StremioRepository.install has it).
                val addons = repo.addons.value
                addons.forEach { out[SyncKey.of(name, ADDON, id, "", it.manifest.id)] = it.manifestUrl }
                if (addons.isNotEmpty()) out[SyncKey.of(name, ORDER, id, "", "", "")] = JsonArray().apply { addons.forEach { add(it.manifest.id) } }.toString()
            }
        }
        return out
    }

    override suspend fun look(): SyncRead {
        val things = read()
        val signedIn = app.syncProfiles(ids).filterValues { app.stremioFor(it.id).accountEmail != null }.keys
        return SyncRead(
            things,
            // Signed in since: its addons are the account's business now, not removed.
            answers = { key -> SyncKey.parts(key).let { it[1] != ADDON && it[1] != ORDER || it[2] !in signedIn } },
            same = { a, b -> less(a, "lock") == less(b, "lock") },
        )
    }

    override suspend fun put(key: String, value: String?): Boolean {
        val part = SyncKey.parts(key)
        val id = part.getOrNull(2) ?: return true
        val here = app.syncProfiles(ids)
        val p = here[id]
        if (part[1] == WHO) return putWho(id, p, value, here.size)
        if (p == null) return value == null
        val repo = app.stremioFor(p.id)
        when (part[1]) {
            LOCK -> if (value != null) app.profileLock.carry(p.id, value) else app.profileLock.clear(p.id)
            PHOTO -> {
                val look = app.stremioProfiles.look(p.id, p.name)
                // The picker's own file (ProfilePicker.saved), under a new name: a picture already shown is kept by its path.
                val file = File(app.filesDir, "profile_${p.id}_${System.currentTimeMillis()}.jpg")
                if (value != null) file.writeBytes(Base64.decode(value, Base64.NO_WRAP))
                app.stremioProfiles.setLook(p.id, look.copy(photo = if (value == null) null else file.path))
                look.photo?.let(::File)?.takeIf { it.parentFile == app.filesDir && it != file }?.delete()
            }
            ACCOUNT -> if (value == null) repo.signOut() else {
                val o = JsonParser.parseString(value).asJsonObject
                repo.adoptAccount(o.text("key") ?: return true, o.text("email") ?: return true)
            }
            // Signed in: the account says which addons there are.
            ADDON -> if (repo.accountEmail == null) {
                val called = part.getOrNull(4) ?: return true
                val has = repo.addons.value.firstOrNull { it.manifest.id == called }
                if (value == null) has?.let(repo::remove) else if (has?.manifestUrl != value) repo.install(value)
            }
            ORDER -> if (repo.accountEmail == null && value != null) {
                val order = JsonParser.parseString(value).asJsonArray.map { it.asString }
                val have = repo.addons.value.associate { it.manifest.id to it.manifestUrl }
                // One that couldn't be fetched yet: its place is kept until it is here.
                if (!have.keys.containsAll(order)) return false
                repo.reorder(order.mapNotNull(have::get))
            }
        }
        return true
    }

    private suspend fun putWho(id: String, p: PlaylistEntity?, value: String?, count: Int): Boolean {
        if (value == null) {
            // The last one stays: Lumora needs somebody to be.
            if (p == null || count <= 1) return true
            app.repository.deletePlaylist(p.id)
            app.stremioProfiles.forget(p.id)
            app.stremioFor(p.id).signOut()
            ids.forget(p.id)
            return true
        }
        val o = JsonParser.parseString(value).asJsonObject
        val called = o.text("name").orEmpty()
        val row = p ?: app.repository.createStremioProfile(called).also {
            ids.set(it.id, id)
            app.stremioFor(it.id).settled()
            // With an account or without: that was answered where it comes from.
            app.settings.prefs.edit().putBoolean(OFFERED + it.id, true).apply()
        }
        if (p == null) o.text("lock")?.let { app.profileLock.carry(row.id, it) }
        if (row.name != called) app.repository.renamePlaylist(row.id, called)
        val look = app.stremioProfiles.look(row.id, called)
        fun int(k: String, or: Int) = o.get(k)?.asInt ?: or
        app.stremioProfiles.setLook(row.id, StremioProfiles.Look(int("sign", look.avatar), int("colour", look.color), look.photo, look.initial, int("shape", look.shape)))
        return true
    }

    private companion object {
        const val WHO = "who"
        /** MainActivity.stremioOfferedKey: "Sign in to Stremio?" was asked. */
        const val OFFERED = "stremio_signin_offered_"
        const val LOCK = "lock"
        const val PHOTO = "photo"
        const val ACCOUNT = "account"
        const val ADDON = "addon"
        const val ORDER = "order"
        const val MOST = 700L * 1024
    }
}

/** Whose titles these are: the IPTV playlists, and the profiles without an account (an account keeps its own Library). */
private suspend fun LumoraApp.syncOwners(ids: SyncIds): Map<String, PlaylistEntity> =
    ids.lists(database.playlists().getAll()) +
        syncProfiles(ids).filterValues { stremioFor(it.id).accountEmail == null }

/** Favourites and My List. */
internal class FavouritesArea(private val app: LumoraApp, private val ids: SyncIds) : SyncArea {
    override val name = "favourites"

    override suspend fun look(): SyncRead {
        // Before and after: somebody who left meanwhile isn't spoken for.
        val before = app.syncOwners(ids).keys
        val things = read()
        val owners = before intersect app.syncOwners(ids).keys
        return SyncRead(things, answers = { SyncKey.parts(it)[1] in owners })
    }

    override suspend fun read(): Map<String, String> {
        val out = HashMap<String, String>()
        val channels = app.database.channels()
        for ((id, p) in app.syncOwners(ids)) {
            val rows = if (p.isStremio) channels.favoriteRows(p.id).associateBy { it.url } else emptyMap()
            for (f in channels.favoritesFor(p.id)) {
                // A Stremio title may be in no catalog over there: enough to draw it goes along.
                val ch = rows[f.url]
                out[SyncKey.of(name, id, f.url)] = if (ch == null) ON else JsonObject().apply {
                    addProperty("name", ch.name); addProperty("kind", ch.kind); put("logo", ch.logo)
                }.toString()
            }
        }
        return out
    }

    override suspend fun put(key: String, value: String?): Boolean {
        val (_, id, url) = SyncKey.parts(key).also { if (it.size < 3) return true }
        val p = app.syncOwners(ids)[id] ?: return value == null
        if (!p.isStremio) {
            // Its channel may still be coming in: the star is there when it is.
            if (value == null) app.repository.setFavorite(p.id, url, false) else app.database.channels().addFavorite(FavoriteEntity(p.id, url))
            return true
        }
        val title = value?.takeIf { it != ON }?.let { JsonParser.parseString(it).asJsonObject }?.let { o ->
            ChannelEntity(playlistId = p.id, position = Int.MAX_VALUE, name = o.text("name").orEmpty(), groupTitle = "", url = url, logo = o.text("logo"), kind = o.text("kind") ?: return true)
        }
        app.repository.setFavorite(p.id, url, value != null, title)
        return true
    }
}

/** Continue watching: where a film or an episode was left. */
internal class WatchingArea(private val app: LumoraApp, private val ids: SyncIds) : SyncArea {
    override val name = "watching"

    override suspend fun look(): SyncRead {
        val before = app.syncOwners(ids).keys
        val people = app.syncProfiles(ids).keys
        val things = read()
        val owners = before intersect app.syncOwners(ids).keys
        val profiles = people intersect app.syncProfiles(ids).keys
        fun isTick(key: String) = SyncKey.parts(key).let { it.size == 4 && (it[2] == TICK || it[2] == LISTED) }
        return SyncRead(
            things,
            answers = { key -> SyncKey.parts(key)[1].let { if (isTick(key)) it.isEmpty() || it in profiles else it in owners } },
            // When it was watched, not when somebody asked: the film seen on the phone since then is the newer one.
            made = { key -> if (isTick(key)) null else things[key]?.let { runCatching { JsonParser.parseString(it).asJsonObject.get("when").asLong }.getOrNull() } },
            // Its page's row came or went with a catalog: nobody watched anything.
            same = { a, b -> less(a, "page") == less(b, "page") },
        )
    }

    override suspend fun read(): Map<String, String> {
        val out = HashMap<String, String>()
        for ((id, p) in app.syncOwners(ids)) for (w in app.database.progress().allFor(p.id)) {
            out[SyncKey.of(name, id, w.url)] = JsonObject().apply {
                addProperty("at", w.positionMs); addProperty("of", w.durationMs); addProperty("when", w.updatedAt)
                put("title", w.title); put("line", w.subtitle); put("poster", w.poster)
                // The page it opens, by its address: the row's number is another one over there.
                put("page", w.detailsChannelId?.let { app.database.channels().get(it) }?.url)
            }.toString()
        }
        // The ticks: a profile's own, and one set for all the IPTV playlists (WatchedStores).
        for ((id, p) in app.syncProfiles(ids)) for (url in app.watchedFor(p.id).keys.value) if (url.startsWith("stremio:")) out[tick(id, url)] = ON
        // Where My List's titles were put by hand (ListStates).
        for ((id, p) in app.syncProfiles(ids)) for ((url, m) in app.listStates.of(p.id)) if (url.startsWith("stremio:")) {
            out[SyncKey.of(name, id, LISTED, url)] = com.fahadali.lumora.data.ListStates.write(m)
        }
        for (url in app.watchedFor(NOBODY).keys.value) if (!url.startsWith("stremio:")) out[tick("", url)] = ON
        return out
    }

    private fun tick(owner: String, url: String) = SyncKey.of(name, owner, TICK, url)

    /** Thousands of ticks at the first talk: a profile's in one go, not one file written per tick. */
    override suspend fun putAll(changes: Map<String, String?>): Set<String> {
        val (ticks, rest) = changes.entries.partition { SyncKey.parts(it.key).let { p -> p.size == 4 && p[2] == TICK } }
        val done = HashSet(super.putAll(rest.associate { it.key to it.value }))
        val profiles = app.syncProfiles(ids)
        for ((owner, of) in ticks.groupBy { SyncKey.parts(it.key)[1] }) {
            val whose = if (owner.isEmpty()) NOBODY else profiles[owner]?.id
            if (whose == null) {
                // Nobody here to take a tick from any more; one to give waits for them.
                of.filter { it.value == null }.mapTo(done) { it.key }
                continue
            }
            val store = app.watchedFor(whose)
            val (on, off) = of.partition { it.value != null }
            if (on.isNotEmpty()) store.setAll(on.map { SyncKey.parts(it.key)[3] }, true)
            if (off.isNotEmpty()) store.setAll(off.map { SyncKey.parts(it.key)[3] }, false)
            of.mapTo(done) { it.key }
        }
        return done
    }

    private companion object {
        const val TICK = "tick"
        const val LISTED = "list"
        /** No profile: the ticks all IPTV playlists share. */
        const val NOBODY = 0L
    }

    override suspend fun put(key: String, value: String?): Boolean {
        val part = SyncKey.parts(key)
        if (part.size == 4 && part[2] == LISTED) {
            val whose = app.syncProfiles(ids)[part[1]] ?: return value == null
            app.listStates.set(whose.id, part[3], value?.let { com.fahadali.lumora.data.ListStates.read(it) })
            return true
        }
        val (_, id, url) = part.also { if (it.size < 3) return true }
        val p = app.syncOwners(ids)[id] ?: return value == null
        val rows = app.database.progress()
        if (value == null) { rows.clear(p.id, url); return true }
        val o = JsonParser.parseString(value).asJsonObject
        val page = o.text("page")?.let { app.database.channels().byUrl(p.id, it) }
        // An IPTV list still coming in: later. A Stremio title that is in no catalog here opens by its own address.
        if (page == null && o.has("page") && !p.isStremio) return false
        rows.save(
            WatchProgressEntity(
                url = url, positionMs = o.get("at").asLong, durationMs = o.get("of").asLong, updatedAt = o.get("when").asLong, playlistId = p.id,
                title = o.text("title"), subtitle = o.text("line"), poster = o.text("poster"), detailsChannelId = page?.id,
            ),
        )
        return true
    }
}
