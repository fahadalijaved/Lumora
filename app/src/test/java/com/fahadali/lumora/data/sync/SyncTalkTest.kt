package com.fahadali.lumora.data.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncTalkTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Things(override val name: String, vararg has: Pair<String, String>) : SyncArea {
        val has = hashMapOf(*has.map { SyncKey.of(name, it.first) to it.second }.toTypedArray())
        var broken = false
        var unreadable = false
        operator fun get(k: String) = has[SyncKey.of(name, k)]
        operator fun set(k: String, v: String?) { if (v == null) has.remove(SyncKey.of(name, k)) else has[SyncKey.of(name, k)] = v }
        /** Whoever isn't there any more isn't spoken for. */
        var gone: String? = null
        override suspend fun read() = if (unreadable) null else has.toMap()
        override suspend fun look() = read()?.let { all -> SyncRead(all, answers = { key -> gone == null || !SyncKey.parts(key)[1].startsWith(gone!!) }) }
        override suspend fun put(key: String, value: String?): Boolean {
            if (broken) throw java.io.IOException("server down")
            if (value == null) has.remove(key) else has[key] = value
            return true
        }
    }

    private var now = 1000L
    private val onPhone = Things("plugins", "a" to "1")
    private val onTv = Things("plugins", "b" to "1")
    private val lists = Things("lists", "home" to "secret")
    private val tvLists = Things("lists")

    /** Made anew every time, as after a restart: everything it knows is in its file. */
    private fun talk(share: Set<String> = setOf("plugins", "lists")): Pair<Int, Int> = runBlocking {
        now += 1000
        val phone = SyncTalk(java.io.File(tmp.root, "phone"), "1phone", listOf(onPhone, lists)) { now }
        val tv = SyncTalk(java.io.File(tmp.root, "tv"), "0tv", listOf(onTv, tvLists)) { now }
        val p = phone.told(share)
        val t = tv.told(share)
        phone.hear(t, share) to tv.hear(p, share)
    }

    @Test fun bothWaysAndAfterARestart() {
        talk()
        assertEquals(onPhone.has, onTv.has)
        assertEquals("secret", tvLists["home"])
        onTv["b"] = null
        onPhone["c"] = "1"
        assertEquals(0 to 0, talk())
        assertEquals(setOf(SyncKey.of("plugins", "a"), SyncKey.of("plugins", "c")), onPhone.has.keys)
        assertEquals(onPhone.has, onTv.has)
    }

    @Test fun anAreaSwitchedOffStaysHere() {
        talk(setOf("plugins"))
        assertNull(tvLists["home"])
        assertEquals("1", onTv["a"])
    }

    @Test fun switchedOffAndOnAgainRemovesNothing() {
        talk()
        talk(setOf("plugins"))
        talk()
        assertEquals("secret", lists["home"])
        assertEquals("secret", tvLists["home"])
    }

    @Test fun aServerThatIsDownIsTriedAgainAndLosesNothing() {
        talk()
        onTv.broken = true
        onPhone["c"] = "1"
        assertEquals(0 to 1, talk())
        assertEquals(0 to 1, talk())
        assertEquals("1", onPhone["c"])
        onTv.broken = false
        assertEquals(0 to 0, talk())
        assertEquals("1", onTv["c"])
    }

    @Test fun whatCantBeReadIsNotRemoved() {
        talk()
        onTv.unreadable = true
        talk()
        onTv.unreadable = false
        talk()
        assertEquals("1", onPhone["a"])
        assertEquals("1", onPhone["b"])
    }

    /** Signed in on the phone (its list is the account's then): the TV's profile without the account keeps its favourites. */
    @Test fun whatNobodySpeaksForIsNotRemoved() {
        onPhone["dad film"] = "1"
        onPhone["mum film"] = "1"
        talk()
        onPhone.gone = "dad"
        onPhone["dad film"] = null
        onPhone["mum film"] = null
        talk()
        assertEquals("1", onTv["dad film"])
        assertNull(onTv["mum film"])
    }

    @Test fun whatAChangeStandsOnComesFirstAndRemovalsLast() = runBlocking {
        val order = ArrayList<String>()
        val area = object : SyncArea {
            override val name = "profiles"
            override suspend fun read() = emptyMap<String, String>()
            override suspend fun put(key: String, value: String?): Boolean { order += SyncKey.parts(key).drop(1).joinToString("/") + if (value == null) " gone" else ""; return true }
        }
        area.putAll(mapOf(SyncKey.of("profiles", "who", "x") to null, SyncKey.of("profiles", "addon", "y", "", "a") to "u", SyncKey.of("profiles", "who", "y") to "{}"))
        assertEquals(listOf("who/y", "addon/y//a", "who/x gone"), order)
    }

    @Test fun oneLoginTypedOnBothIsOnePlaylist() {
        val id = SyncIds.from("http://Tv.Example:8080/", "me")
        assertEquals(id, SyncIds.from("https://tv.example:8080", "me"))
        assertNotEquals(id, SyncIds.from("http://tv.example:8080/", "you"))
        assertNotEquals(SyncIds.from("http://tv.example/A.m3u", null), SyncIds.from("http://tv.example/a.m3u", null))
    }
}
