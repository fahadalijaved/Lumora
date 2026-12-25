package com.fahadali.lumora.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Pausing live TV with providers that don't behave: pieces without a length, one connection only, mobile data halfway, keys that go. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class LiveHoldTest {
    @get:Rule val folder = TemporaryFolder()

    private val list = "https://tv.example.com/7/index.m3u8"
    private var first = 10
    private var tag = ""
    private val asked = CopyOnWriteArrayList<String>()
    private val open = AtomicInteger()
    private val mostOpen = AtomicInteger()
    /** Milliseconds a piece takes. */
    @Volatile private var slow = 0L
    @Volatile private var free = true
    private val gone = ConcurrentHashMap.newKeySet<String>()
    private lateinit var hold: LiveHold

    private inner class Provider : DataSource {
        private var body = ByteArray(0)
        private var at = 0
        private var uri: Uri? = null
        private var endless = false
        private var isOpen = false
        override fun addTransferListener(listener: TransferListener) = Unit
        override fun open(spec: DataSpec): Long {
            val name = spec.uri.lastPathSegment!!
            asked += name
            if (name in gone) throw IOException("404 $name")
            isOpen = true
            mostOpen.accumulateAndGet(open.incrementAndGet(), ::maxOf)
            uri = spec.uri
            at = 0
            endless = name == "endless"
            body = when {
                name.endsWith("m3u8") -> ("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:$first\n$tag" + (first until first + 3).joinToString("") { "#EXTINF:6,\np$it.ts\n" }).toByteArray()
                else -> { if (slow > 0) Thread.sleep(slow); name.toByteArray() }
            }
            return C.LENGTH_UNSET.toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (endless) { Thread.sleep(5); return minOf(length, 188) }
            if (at == body.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, body.size - at)
            body.copyInto(buffer, offset, at, at + n)
            at += n
            return n
        }
        override fun getUri() = uri
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun close() { if (isOpen) { isOpen = false; open.decrementAndGet() } }
    }

    private lateinit var player: DataSource.Factory

    @Before fun set() {
        hold = LiveHold(folder.newFolder("live-hold"), unmetered = { free })
        player = hold.factory { Provider() }
    }

    @After fun end() = hold.leave()

    private fun load(uri: String): String {
        val s = player.createDataSource()
        s.open(DataSpec(Uri.parse(uri)))
        return try { String(HlsHold.readAll(s)) } finally { s.close() }
    }

    private fun piece(n: Int) = load("https://tv.example.com/7/p$n.ts")
    private fun count(name: String) = asked.count { it == name }
    private fun until(what: String, test: () -> Boolean) {
        repeat(300) { if (test()) return; Thread.sleep(10) }
        throw AssertionError(what)
    }

    @Test fun aPieceWithoutALengthIsNotTheEndlessStream() {
        load(list)
        val loading = player.createDataSource()
        loading.open(DataSpec(Uri.parse("https://tv.example.com/7/p10.ts")))
        hold.hold()
        assertTrue(hold.held)
        loading.close()
        assertTrue("still paused once that piece is in", hold.held)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(100))
        hold.release()
        val behind = hold.behindMs
        assertTrue(behind >= 100_000)
        piece(11)
        assertEquals("a piece says nothing about how far behind it is", behind, hold.behindMs)
    }

    @Test fun whatTheProviderThrowsAwayIsStillPlayed() {
        load(list)
        hold.hold()
        tag = "#EXT-X-KEY:METHOD=AES-128,URI=\"k1.key\"\n"
        for (n in 10..20) { first = n; load(list) }
        until("all kept") { (10..22).all { count("p$it.ts") == 1 } && open.get() == 0 }
        (10..19).forEach { gone += "p$it.ts" }
        gone += "k1.key"
        hold.release()
        assertEquals("p11.ts", piece(11))
        assertEquals("its key too", "k1.key", load("https://tv.example.com/7/k1.key"))
        assertEquals("asked for once", 1, count("p11.ts"))
    }

    @Test fun afterAShortPauseNothingIsLoadedTwice() {
        load(list)
        hold.hold()
        load(list)
        until("kept") { count("p12.ts") == 1 && open.get() == 0 }
        hold.release()
        slow = 150
        first = 11
        load(list)
        // The player wants the new piece at the same moment.
        assertEquals("p13.ts", piece(13))
        until("quiet") { open.get() == 0 }
        assertEquals(1, count("p13.ts"))
    }

    @Test fun mobileDataDuringAPauseEndsIt() {
        load(list)
        hold.hold()
        load(list)
        until("kept") { count("p12.ts") == 1 && open.get() == 0 }
        free = false
        first = 15
        val given = load(list)
        Thread.sleep(150)
        assertEquals("nothing fetched unseen", 0, count("p15.ts") + count("p16.ts") + count("p17.ts"))
        assertFalse("the provider's own list again", "p10.ts" in given)
    }

    @Test fun theOldConnectionIsClosedBeforeTheNextOpens() {
        repeat(5) {
            val s = player.createDataSource()
            s.open(DataSpec(Uri.parse("https://tv.example.com/endless")))
            s.read(ByteArray(188), 0, 188)
            // As the player's loader does it: told to stop, and closing.
            val loader = thread { Thread.currentThread().interrupt(); s.close(); assertTrue("still told", Thread.currentThread().isInterrupted) }
            loader.join()
            assertEquals(0, open.get())
        }
        assertEquals("never two at once", 1, mostOpen.get())
    }

    @Test fun thePauseOfOneChannelIsntTheNextOnes() {
        val s = player.createDataSource()
        s.open(DataSpec(Uri.parse("https://tv.example.com/endless")))
        hold.hold()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        player = hold.factory { Provider() }
        hold.release()
        load(list)
        assertEquals(0, hold.behindMs)
        s.close()
    }
}
