package com.fahadali.lumora.data

import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.concurrent.thread

/** Test builds only: says where the screen's thread is when it hasn't answered for [WAIT_MS] (a freeze leaves nothing behind otherwise). */
object StuckLog {
    private const val WAIT_MS = 4_000L

    fun start() {
        val main = Handler(Looper.getMainLooper())
        thread(name = "stuck-log", isDaemon = true) {
            while (true) {
                val answered = java.util.concurrent.atomic.AtomicBoolean()
                main.post { answered.set(true) }
                Thread.sleep(WAIT_MS)
                if (answered.get()) continue
                repeat(3) {
                    Log.w("Lumora-Stuck", Looper.getMainLooper().thread.stackTrace.joinToString("\n  ", "the screen's thread is at\n  "))
                    Thread.sleep(300)
                }
                while (!answered.get()) Thread.sleep(1_000)
            }
        }
    }
}
