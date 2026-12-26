package com.fahadali.lumora.data.sync

import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** A device this one is paired with. [key]: only the two of them have it. [host], [port]: where it was last. [share]: the areas kept the same. */
data class SyncPeer(
    val id: String, val name: String, val key: ByteArray, val tv: Boolean, val host: String? = null, val port: Int = 0,
    val share: Set<String> = AREAS, val syncedAt: Long = 0, val met: Boolean = false,
) {
    override fun equals(other: Any?) = other is SyncPeer && other.toString() == toString() && other.key.contentEquals(key)
    override fun hashCode() = id.hashCode()
    /** Never the key: this ends up in logs. */
    override fun toString() = "SyncPeer($name, $id, tv=$tv, $host:$port, $share, $syncedAt, $met)"

    companion object {
        val AREAS = setOf("lists", "plugins", "profiles", "favourites", "watching")
    }
}

/** The paired devices, in the prefs no backup takes (`secrets`): a key belongs to this one device. */
class SyncPeers(private val prefs: SharedPreferences) {
    @Synchronized fun all(): List<SyncPeer> = runCatching {
        JsonParser.parseString(prefs.getString(KEY, "[]")).asJsonArray.map { e ->
            val o = e.asJsonObject
            SyncPeer(
                o.get("id").asString, o.get("name").asString, unhex(o.get("key").asString), o.get("tv").asBoolean, o.get("host")?.asString, o.get("port")?.asInt ?: 0,
                o.getAsJsonArray("share").map { it.asString }.toSet(), o.get("synced")?.asLong ?: 0, o.get("met")?.asBoolean ?: false,
            )
        }
    }.getOrDefault(emptyList())

    fun get(id: String) = all().firstOrNull { it.id == id }

    @Synchronized fun put(p: SyncPeer) = write(all().filterNot { it.id == p.id } + p)

    /** Changes it if it is still there: one removed meanwhile stays removed. */
    @Synchronized fun change(id: String, how: (SyncPeer) -> SyncPeer) {
        val all = all()
        if (all.any { it.id == id }) write(all.map { if (it.id == id) how(it) else it })
    }

    @Synchronized fun remove(id: String) = write(all().filterNot { it.id == id })

    private fun write(all: List<SyncPeer>) = prefs.edit(commit = true) {
        putString(KEY, JsonArray().apply {
            for (p in all) add(JsonObject().apply {
                addProperty("id", p.id); addProperty("name", p.name); addProperty("key", hex(p.key)); addProperty("tv", p.tv)
                p.host?.let { addProperty("host", it) }
                addProperty("port", p.port); add("share", Gson().toJsonTree(p.share)); addProperty("synced", p.syncedAt); addProperty("met", p.met)
            })
        }.toString())
    }

    companion object {
        private const val KEY = "sync_peers"
        internal fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        internal fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** What the TV's QR code says: a link the phone's camera opens in Lumora. */
data class SyncInvite(val host: String, val port: Int, val secret: ByteArray) {
    fun link() = "$SCHEME://$PAIR?h=$host&p=$port&s=${SyncPeers.hex(secret)}"
    override fun equals(other: Any?) = other is SyncInvite && other.link() == link()
    override fun hashCode() = link().hashCode()
    override fun toString() = "SyncInvite($host:$port)"

    companion object {
        const val SCHEME = "lumora"
        const val PAIR = "pair"

        /**
         * Null: not one of ours, or not of this home. Anybody can put such a link on a web page, and what is paired gets the
         * logins: only an address of the home network counts, and the phone asks before it goes there.
         */
        fun of(link: String): SyncInvite? {
            val rest = link.removePrefix("$SCHEME://$PAIR?").takeIf { it != link } ?: return null
            val q = rest.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val host = q["h"]?.takeIf(::atHome) ?: return null
            val port = q["p"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
            val secret = q["s"]?.takeIf { it.length == 32 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } ?: return null
            return SyncInvite(host, port, SyncPeers.unhex(secret))
        }

        /** An address (never a name: that would ask the internet) of a home network. */
        fun atHome(host: String): Boolean {
            if (!host.matches(Regex("[0-9.]{7,15}|[0-9a-fA-F:]{2,39}")) || ('.' in host && host.count { it == '.' } != 3)) return false
            val a = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            return when (a) {
                is Inet4Address -> a.isSiteLocalAddress || a.isLinkLocalAddress
                is Inet6Address -> a.isLinkLocalAddress || (a.address[0].toInt() and 0xfe) == 0xfc
                else -> false
            }
        }
    }
}
