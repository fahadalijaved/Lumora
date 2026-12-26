package com.fahadali.lumora.data.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class SyncPairingTest {
    /** Both sides at once over a real connection; a side that gives up closes it, as the app does. */
    private fun <A, B> both(phone: (SyncPairing) -> A, tv: (SyncPairing) -> B): Pair<Result<A>, Result<B>> {
        val pool = Executors.newFixedThreadPool(2)
        try {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                fun <T> side(open: () -> Socket, phone: Boolean, talk: (SyncPairing) -> T) = pool.submit(Callable {
                    runCatching { open().use { s -> s.soTimeout = 10_000; talk(SyncPairing(s.getInputStream(), s.getOutputStream(), phone)) } }
                })
                val t = side({ server.accept() }, false, tv)
                val p = side({ Socket(server.inetAddress, server.localPort) }, true, phone)
                return p.get() to t.get()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun theSameNumberGivesTheSameKey() {
        for (n in listOf("000000", "482916", "999999")) {
            val (p, t) = both({ it.byNumber(n) }, { it.byNumber(n) })
            assertArrayEquals(p.getOrThrow(), t.getOrThrow())
            assertEquals(32, p.getOrThrow().size)
        }
    }

    @Test fun aWrongNumberGivesNeitherAKey() {
        // The last bit and the first: found out wherever it differs.
        for (wrong in listOf("482917", "958204")) {
            val (p, t) = both({ it.byNumber(wrong) }, { it.byNumber("482916") })
            assertTrue(p.isFailure)
            assertTrue(t.isFailure)
        }
    }

    @Test fun theQrCodesSecret() {
        val s = ByteArray(16) { it.toByte() }
        val (p, t) = both({ it.bySecret(s) }, { it.bySecret(s) })
        assertArrayEquals(p.getOrThrow(), t.getOrThrow())
        val (p2, t2) = both({ it.bySecret(ByteArray(16)) }, { it.bySecret(s) })
        assertTrue(p2.isFailure && t2.isFailure)
    }

    @Test fun everyPairingHasItsOwnKey() {
        val a = both({ it.byNumber("123456") }, { it.byNumber("123456") }).first.getOrThrow()
        val b = both({ it.byNumber("123456") }, { it.byNumber("123456") }).first.getOrThrow()
        assertFalse(a.contentEquals(b))
    }

    @Test fun pairedDevicesTalkBothWays() {
        val key = ByteArray(32) { 7 }
        val long = ByteArray(300_000) { (it % 251).toByte() }
        val (p, t) = both(
            { it.byKey(key).run { send("hello".toByteArray()); send(long); String(take()) } },
            { it.byKey(key).run { val a = String(take()); val b = take(); send("seen".toByteArray()); a to b } },
        )
        assertEquals("seen", p.getOrThrow())
        assertEquals("hello", t.getOrThrow().first)
        assertArrayEquals(long, t.getOrThrow().second)
    }

    @Test fun aStrangerIsToldNothing() {
        val (p, t) = both({ it.byKey(ByteArray(32) { 1 }) }, { it.byKey(ByteArray(32) { 2 }) })
        assertTrue(p.isFailure)
        assertTrue(t.exceptionOrNull() is NotPaired)
    }
}
