package com.fahadali.lumora.player

import androidx.media3.common.C
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random

/** Pausing live TV: what came in is played in order, all of it, whatever went to disk; and nothing stays behind. */
class LiveQueueTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "live-queue-${System.nanoTime()}")
    private fun queue(memory: Int = 1_000, chunk: Int = 3_000, most: Long = 1_000_000) = LiveQueue(dir, memory, chunk) { most }

    @After fun gone() { dir.deleteRecursively() }

    private fun LiveQueue.takeAll(): ByteArray {
        val out = ByteArrayOutputStream()
        val b = ByteArray(700)
        while (true) { val n = take(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) return out.toByteArray(); out.write(b, 0, n) }
    }

    @Test fun heldGoesToDiskAndComesBackInOrder() {
        val q = queue().apply { holding = true }
        val all = Random(1).nextBytes(20_000)
        all.toList().chunked(500).forEach { assertTrue(q.put(it.toByteArray(), it.size)) }
        q.end(null)
        assertEquals(20_000, q.waiting)
        assertTrue("on disk", dir.listFiles().orEmpty().size > 3)
        assertArrayEquals(all, q.takeAll())
        assertEquals("played is gone", 0, dir.listFiles().orEmpty().size)
    }

    @Test(timeout = 20_000) fun playingOnWhileMoreComesIn() {
        val q = queue().apply { holding = true }
        val all = Random(2).nextBytes(300_000)
        val writer = thread {
            all.toList().chunked(1_111).forEachIndexed { i, c -> if (i == 60) q.holding = false; q.put(c.toByteArray(), c.size) }
            q.end(null)
        }
        Thread.sleep(30)
        assertArrayEquals(all, q.takeAll())
        writer.join(5_000)
        assertFalse(writer.isAlive)
    }

    @Test fun notHeldItIsOnlyABuffer() {
        val q = queue()
        assertTrue(q.put(ByteArray(600), 600))
        val second = thread { q.put(ByteArray(600), 600) }
        second.join(150)
        assertTrue("full: the stream waits", second.isAlive)
        assertFalse("and nothing is written", dir.exists())
        q.take(ByteArray(600), 0, 600)
        second.join(3_000)
        assertFalse(second.isAlive)
        q.close()
    }

    @Test(timeout = 20_000) fun anEmptyQueueTakesAPieceLargerThanItsRoom() {
        val q = queue()
        assertTrue(q.put(ByteArray(1_500), 1_500))
        assertEquals(1_500, q.waiting)
        q.close()
    }

    @Test fun neverMoreThanItMay() {
        val q = queue(most = 5_000).apply { holding = true }
        val writer = thread { repeat(40) { q.put(ByteArray(500), 500) } }
        writer.join(300)
        assertTrue("waits at its limit", writer.isAlive)
        assertTrue("${q.waiting}", q.waiting <= 6_000)
        q.close()
        writer.join(3_000)
        assertFalse("closing lets it go", writer.isAlive)
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test fun leavingTheAppStopsItAtOnce() {
        val q = queue().apply { holding = true }
        repeat(10) { q.put(ByteArray(500), 500) }
        q.holding = false
        q.frozen = true
        val writer = thread { q.put(ByteArray(500), 500) }
        writer.join(200)
        assertTrue("nothing more is taken in", writer.isAlive)
        assertEquals(5_000, q.waiting)
        q.frozen = false
        writer.join(3_000)
        assertFalse(writer.isAlive)
        q.close()
    }

    @Test fun aBrokenStreamIsToldAfterWhatCameBefore() {
        val q = queue().apply { holding = true }
        q.put(ByteArray(2_000) { 7 }, 2_000)
        q.end(IOException("gone"))
        var got = 0
        try {
            while (true) got += q.take(ByteArray(900), 0, 900)
        } catch (e: IOException) {
            assertEquals("gone", e.message)
        }
        assertEquals(2_000, got)
    }

    @Test fun aWaitingReaderThatIsStoppedSaysSoAsAStreamDoes() {
        val q = queue()
        val said = AtomicReference<Throwable>()
        val reader = thread { try { q.take(ByteArray(10), 0, 10) } catch (e: Throwable) { said.set(e) } }
        Thread.sleep(50)
        reader.interrupt()
        reader.join(3_000)
        if (said.get() !is InterruptedIOException) fail("${said.get()}")
        q.close()
    }
}
