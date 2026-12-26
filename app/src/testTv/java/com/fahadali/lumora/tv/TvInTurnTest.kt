package com.fahadali.lumora.tv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class TvInTurnTest {
    @Test fun noMoreThanTheirShareAtOnceAndAllGetTheirTurn() = runBlocking {
        val turns = Semaphore(2)
        val go = CompletableDeferred<Unit>()
        var running = 0
        var most = 0
        val all = List(6) { i ->
            launch {
                val got = flow {
                    running++
                    most = maxOf(most, running)
                    go.await()
                    running--
                    emit(i)
                    emit(i + 10)
                }.inTurn(turns).toList()
                assertEquals(listOf(i, i + 10), got)
            }
        }
        repeat(20) { yield() }
        assertEquals(2, running)
        go.complete(Unit)
        all.forEach { it.join() }
        assertEquals(2, most)
        assertEquals(2, turns.availablePermits)
    }

    @Test fun aPageThatIsLeftGivesItsTurnBack() = runBlocking {
        val turns = Semaphore(1)
        val left = launch { flow<Int> { CompletableDeferred<Unit>().await() }.inTurn(turns).first() }
        repeat(5) { yield() }
        assertEquals(0, turns.availablePermits)
        left.cancel()
        left.join()
        assertEquals(1, turns.availablePermits)
        assertEquals(7, flow { emit(7) }.inTurn(turns).first())
    }
}
