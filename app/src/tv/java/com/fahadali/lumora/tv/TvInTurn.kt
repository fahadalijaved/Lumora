package com.fahadali.lumora.tv

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore

/**
 * A long playlist's page reads the whole list for each of its rows, for seconds each on a TV, and all of them together had every
 * connection of the database: over to Stremio, its own small queries waited a minute behind them (the owner, 2026-12-26). So
 * they take turns, and somebody else always gets through. A turn ends with the first answer: a flow that only follows holds none.
 */
internal fun <T> Flow<T>.inTurn(turns: Semaphore = heavy): Flow<T> = flow {
    turns.acquire()
    var mine = true
    try {
        collect {
            if (mine) {
                mine = false
                turns.release()
            }
            emit(it)
        }
    } finally {
        if (mine) turns.release()
    }
}

/** One at a time: a TV with little memory may have no more than two connections for reading. */
private val heavy = Semaphore(1)
