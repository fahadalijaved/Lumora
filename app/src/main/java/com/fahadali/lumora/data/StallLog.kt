package com.fahadali.lumora.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.fahadali.lumora.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Debug builds: what holds the main thread up during ONE moment ("Pick for me gets stuck for a sec before showing", 2026-12-23). It asks the
 * main thread to answer every few ms for as long as it is told to, and while no answer comes it writes down where the thread is. Off
 * otherwise: nothing runs, nothing keeps the looper awake. Read with `adb logcat -s Lumora-Perf`.
 */
object StallLog {
    private val busy = AtomicBoolean(false)

    fun watch(what: String, forMs: Long = 1_800) {
        if (!BuildConfig.DEBUG || !busy.compareAndSet(false, true)) return
        val main = Looper.getMainLooper()
        val h = Handler(main)
        thread(name = "stall-log", isDaemon = true) {
            val t0 = SystemClock.uptimeMillis()
            while (SystemClock.uptimeMillis() - t0 < forMs) {
                val answered = AtomicBoolean(false)
                val sent = SystemClock.uptimeMillis()
                h.post { answered.set(true) }
                val seen = HashMap<String, Int>()
                while (!answered.get() && SystemClock.uptimeMillis() - sent < 4_000) {
                    Thread.sleep(12)
                    if (SystemClock.uptimeMillis() - sent > 40) seen.merge(where(main.thread.stackTrace), 1, Int::plus)
                }
                val took = SystemClock.uptimeMillis() - sent
                if (took >= 90) PerfLog.log("stall $what: ${took}ms at +${sent - t0}ms: " + seen.entries.sortedByDescending { it.value }.take(6).joinToString(" | ") { "${it.value}x ${it.key}" })
                Thread.sleep(8)
            }
            busy.set(false)
        }
    }

    /** The innermost frame, and the innermost ones of ours. */
    private fun where(s: Array<StackTraceElement>): String {
        fun name(e: StackTraceElement) = e.className.substringAfterLast('.') + "." + e.methodName + ":" + e.lineNumber
        val ours = s.filter { it.className.startsWith("com.fahadali") }.take(3).joinToString(" < ") { name(it) }
        val at = s.firstOrNull { !it.className.startsWith("java.") && !it.className.startsWith("dalvik.") } ?: s.firstOrNull()
        return (at?.let(::name) ?: "?") + (if (ours.isEmpty()) "" else " < $ours")
    }
}
