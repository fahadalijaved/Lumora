package com.fahadali.lumora.data

/**
 * Debug builds only: how long things take, in logcat (`adb logcat -s Lumora-Perf`). Every page and
 * fetch that matters writes here, one stream, so a slow open can be read off the phone as a
 * timeline instead of guessed at. Free in release builds.
 */
object PerfLog {
    fun log(message: String) {
        if (!com.fahadali.lumora.BuildConfig.DEBUG) return
        // JVM unit tests run the data layer without Android: there is no Log to write to.
        try { android.util.Log.i("Lumora-Perf", message) } catch (_: RuntimeException) { }
    }

    /** A clock that works in unit tests too (android.os.SystemClock doesn't). */
    fun now(): Long = System.nanoTime() / 1_000_000L
}
