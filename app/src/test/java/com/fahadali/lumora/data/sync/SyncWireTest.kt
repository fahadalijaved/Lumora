package com.fahadali.lumora.data.sync

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** A phone and a TV over a real connection: pairing, keeping the same, playing there, and being forgotten. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SyncWireTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Things(vararg has: Pair<String, String>) : SyncArea {
        override val name = "plugins"
        val has = java.util.concurrent.ConcurrentHashMap(has.associate { SyncKey.of(name, it.first) to it.second })
        override suspend fun read() = has.toMap()
        @Volatile var slow = 0L
        override suspend fun put(key: String, value: String?): Boolean { if (slow > 0) kotlinx.coroutines.delay(slow); if (value == null) has.remove(key) else has[key] = value; return true }
        fun names() = has.keys.map { SyncKey.parts(it)[1] }.toSet()
    }

    private fun prefs(name: String) = RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE)
    private val phoneHas = Things("a" to "1")
    private val tvHas = Things("b" to "1")
    private val phonePeers = SyncPeers(prefs("phone"))
    private val tvPeers = SyncPeers(prefs("tv"))
    private val shown = java.util.concurrent.LinkedBlockingQueue<String>()
    @Volatile private var played: String? = null
    @Volatile private var opened: String? = null
    // Lazy: the folder is there only once the test runs.
    private val phone by lazy { SyncCaller(SyncMe("1" + "a".repeat(32), "Phone"), phonePeers, SyncTalk(File(tmp.root, "p"), "1phone", listOf(phoneHas))) }
    private val tv by lazy { SyncListener(SyncMe("0" + "b".repeat(32), "Living room"), tvPeers, SyncTalk(File(tmp.root, "t"), "0tv", listOf(tvHas)), events = object : SyncListener.Events {
        override fun number(number: String?) { shown += number ?: "closed" }
        override fun play(what: JsonObject): Boolean { played = what.get("url").asString; return true }
        override fun playing() = "A film"
        override fun unlock(id: String, lock: String): Boolean { opened = lock; return id == "q1" }
    }).apply { start(0) } }

    @After fun stop() = tv.stop()

    private fun fails(block: suspend () -> Unit) = assertTrue(runCatching { runBlocking { block() } }.exceptionOrNull() is IOException)

    @Test fun pairedByTheQrCodeAndKeptTheSame() = runBlocking {
        val (secret, _) = tv.invite()
        val peer = phone.pair(SyncInvite("127.0.0.1", tv.port, secret))
        assertEquals("Living room", peer.name)
        assertEquals(0, phone.sync(peer.id))
        assertEquals(setOf("a", "b"), phoneHas.names())
        assertEquals(setOf("a", "b"), tvHas.names())
        tvHas.has.remove(SyncKey.of("plugins", "a"))
        phone.sync(peer.id)
        assertEquals(setOf("b"), phoneHas.names())
        assertTrue(phonePeers.get(peer.id)!!.met && tvPeers.all().single().met)
        assertEquals("Phone", tvPeers.all().single().name)
    }

    @Test fun playThereAndWhatItPlays() = runBlocking {
        val (_, number) = tv.invite()
        val peer = phone.pair("127.0.0.1", tv.port, number)
        assertEquals("A film", phone.playing(peer.id))
        assertTrue(phone.play(peer.id, JsonObject().apply { addProperty("url", "stremio:movie:tt1") }))
        assertEquals("stremio:movie:tt1", played)
    }

    @Test fun aWaitingPhoneHearsWhatTheTvAsksAndOpensIt() = runBlocking {
        val peer = phone.pair("127.0.0.1", tv.port, tv.invite().second)
        val heard = async(Dispatchers.IO) { phone.waits(peer.id, "") }
        delay(300)
        assertTrue(heard.isActive)
        // Everything else goes on meanwhile.
        assertEquals("A film", phone.playing(peer.id))
        val ask = SyncAsk("q1", "stremio:dad", SyncAsk.proof("q1", "salt:hash"))
        tv.asks.value = ask
        assertEquals(ask, withTimeout(5_000) { heard.await() })
        val over = async(Dispatchers.IO) { phone.waits(peer.id, "q1") }
        assertTrue(phone.unlock(peer.id, "q1", "salt:hash"))
        assertEquals("salt:hash", opened)
        assertFalse(phone.unlock(peer.id, "older", "salt:hash"))
        // The PIN was typed on the TV: the phone's question goes too.
        tv.asks.value = SyncAsk.NONE
        assertEquals(SyncAsk.NONE, withTimeout(5_000) { over.await() })
    }

    @Test fun aNewerWaitLetsTheOlderGo() = runBlocking {
        val peer = phone.pair("127.0.0.1", tv.port, tv.invite().second)
        val older = async(Dispatchers.IO) { phone.waits(peer.id, "") }
        delay(300)
        val newer = async(Dispatchers.IO) { phone.waits(peer.id, "") }
        assertEquals(SyncAsk.NONE, withTimeout(5_000) { older.await() })
        assertTrue(newer.isActive)
        tv.asks.value = SyncAsk("q2", "o", "p")
        assertEquals("q2", withTimeout(5_000) { newer.await() }.id)
    }

    @Test fun nobodyThereIsToldApartFromAWrongNumber() = runBlocking {
        val port = tv.port
        val number = tv.invite().second
        fails { phone.pair("127.0.0.1", port, "%06d".format((number.toInt() + 1) % 1_000_000)) }
        tv.stop()
        assertTrue(runCatching { phone.pair("127.0.0.1", port, number) }.exceptionOrNull() is SyncUnreached)
    }

    @Test fun aNumberIsGoodForOneTryAndFiveWrongOnesCloseTheDoor() = runBlocking {
        val (secret, shownFirst) = tv.invite()
        var number = shownFirst
        repeat(5) { i ->
            val wrong = "%06d".format((number.toInt() + 1) % 1_000_000)
            fails { phone.pair("127.0.0.1", tv.port, wrong) }
            val next = shown.poll(5, java.util.concurrent.TimeUnit.SECONDS)
            assertNotNull(next)
            if (i == 4) assertEquals("closed", next) else { assertNotEquals("closed", next); number = next!! }
        }
        fails { phone.pair("127.0.0.1", tv.port, number) }
        assertTrue(tvPeers.all().isEmpty() && phonePeers.all().isEmpty())
        // Somebody typing nonsense on the Wi-Fi doesn't stop who holds the QR code.
        assertEquals("Living room", phone.pair(SyncInvite("127.0.0.1", tv.port, secret)).name)
    }

    @Test fun nobodyPairsWithoutTheCodesPage() {
        val (secret, number) = tv.invite()
        tv.uninvite()
        fails { phone.pair(SyncInvite("127.0.0.1", tv.port, secret)) }
        fails { phone.pair("127.0.0.1", tv.port, number) }
    }

    @Test fun forgottenOnOneSideIsForgottenOnBoth() = runBlocking {
        val peer = phone.pair("127.0.0.1", tv.port, tv.invite().second)
        phone.remove(peer.id)
        Thread.sleep(300)
        assertTrue(phonePeers.all().isEmpty())
        assertTrue(tvPeers.all().isEmpty())
        // Forgotten by the TV: the phone is a stranger again.
        val again = phone.pair("127.0.0.1", tv.port, tv.invite().second)
        tvPeers.remove(again.id)
        tvPeers.all().forEach { tvPeers.remove(it.id) }
        fails { phone.sync(again.id) }
        assertNull(phone.playing(again.id))
    }

    /** The app is left while something is put in place: that gets done, and nothing crashes. */
    @Test fun stoppedInTheMiddleOfATalk() {
        val peer = runBlocking { phone.pair("127.0.0.1", tv.port, tv.invite().second) }
        tvHas.slow = 700
        val crashed = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val was = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashed.set(e) }
        try {
            val talk = Thread { runBlocking { runCatching { phone.sync(peer.id) } } }.apply { start() }
            Thread.sleep(500)
            tv.stop()
            talk.join(5_000)
            Thread.sleep(700)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(was)
        }
        assertNull(crashed.get())
        assertEquals(setOf("a", "b"), tvHas.names())
    }

    @Test fun aNewListAtAnOldOnesAddressIsAnotherList() {
        val ids = SyncIds(prefs("ids"))
        fun list(id: Long, at: String) = com.fahadali.lumora.data.db.PlaylistEntity(id = id, name = "L$id", source = at, xtreamUser = "u", xtreamPass = "p")
        val first = ids.lists(listOf(list(1, "http://one.example/"))).keys.single()
        val moved = ids.lists(listOf(list(1, "http://two.example/"), list(2, "http://one.example/")))
        assertEquals(2, moved.size)
        assertEquals(1L, moved.getValue(first).id)
    }

    @Test fun thePhonesNobodyNamedAreNotOnePerson() {
        val me = com.fahadali.lumora.data.db.PlaylistEntity(id = 1, name = "Me", source = "stremio://addons")
        fun id(phone: String, own: String?) = SyncIds(prefs(phone)).ofProfile(me, null, emptySet(), own)
        assertNotEquals(id("p1", "1aaa"), id("p2", "1bbb"))
        // A name somebody chose is the same person on both.
        assertEquals(id("p3", null), id("p4", null))
    }

    @Test fun onlyALinkOfThisHomeIsAnInvitation() {
        val good = SyncInvite("192.168.1.20", 47823, ByteArray(16) { it.toByte() })
        assertEquals(good, SyncInvite.of(good.link()))
        assertFalse(good.toString().contains("s="))
        for (bad in listOf("8.8.8.8", "evil.example", "192.168.1.20.evil.example", "127.0.0.1", "1.2.3", "")) assertNull(bad, SyncInvite.of(good.copy(host = bad).link()))
        assertNull(SyncInvite.of("https://pair?h=192.168.1.20&p=47823"))
        assertNull(SyncInvite.of(good.link().dropLast(2)))
        assertTrue(SyncInvite.atHome("10.0.0.4") && SyncInvite.atHome("172.16.3.9") && SyncInvite.atHome("fd00::12"))
        assertFalse(SyncInvite.atHome("172.32.0.1"))
    }
}
