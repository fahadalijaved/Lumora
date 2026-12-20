package com.fahadali.lumora.ui.common

import com.fahadali.lumora.BuildConfig

/** Debug-only switches set with `adb shell setprop debug.lumora.<name> 1` (for A/B perf runs). */
object DebugFlags {
    private fun prop(name: String): Boolean = BuildConfig.DEBUG && runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, "debug.lumora.$name") == "1"
    }.getOrDefault(false)

    val noBlur: Boolean get() = prop("noblur")
    val noPreload: Boolean get() = prop("nopreload")
}
