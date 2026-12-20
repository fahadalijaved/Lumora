package com.fahadali.lumora.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

/**
 * Night mode, process-wide (AppCompatDelegate). Lumora is always dark ([get]); [apply] runs at
 * process start so the first screen is already right, and [syncSystem] makes the launch splash
 * dark too.
 */
object ThemePrefs {
    enum class Mode(val nightMode: Int) {
        SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
        LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
        DARK(AppCompatDelegate.MODE_NIGHT_YES),
    }

    private const val PREFS_NAME = "theme_prefs"
    private const val KEY_MODE = "mode"

    /**
     * Always [Mode.DARK] (the owner, 2026-10-29: "Always dark."). Lumora is a dark cinema app: no
     * light mode and no following the system's schedule, which had a title page come up light
     * next to a dark Home at sunrise. A choice saved by an older build is ignored.
     */
    @Suppress("UNUSED_PARAMETER")
    fun get(context: Context): Mode = Mode.DARK

    fun set(context: Context, mode: Mode) {
        prefs(context).edit { putString(KEY_MODE, mode.name) }
        apply(context)
        syncSystem(context)
    }

    /**
     * The app's own mode, process-wide (AppCompatDelegate): synchronous, so the first screen is
     * already right. The system's copy (for the launch splash) is [syncSystem], off the main thread.
     */
    fun apply(context: Context) {
        AppCompatDelegate.setDefaultNightMode(get(context).nightMode)
    }

    /**
     * The launch splash is drawn by the system before any app code runs, from the system's
     * setting. Tells the system the app's own choice so the splash matches it too. The system keeps
     * it (per app, across restarts), so the binder call is only made when the choice differs from
     * the one last told ([SYSTEM_TOLD], in noBackupFilesDir: a backup restored on another phone
     * must tell that phone's system again). Blocking (a file and a binder call): off main at start.
     */
    fun syncSystem(context: Context) {
        // setApplicationNightMode is Android 12+; before it the splash follows the system.
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return
        val mode = get(context)
        val told = java.io.File(context.noBackupFilesDir, SYSTEM_TOLD)
        if (runCatching { told.readText() }.getOrNull() == mode.name) return
        val ok = runCatching {
            context.getSystemService(android.app.UiModeManager::class.java)?.setApplicationNightMode(
                when (mode) {
                    Mode.SYSTEM -> android.app.UiModeManager.MODE_NIGHT_AUTO
                    Mode.LIGHT -> android.app.UiModeManager.MODE_NIGHT_NO
                    Mode.DARK -> android.app.UiModeManager.MODE_NIGHT_YES
                }
            ) != null
        }.getOrDefault(false)
        // Not remembered when the call failed or doesn't exist (before Android 12): asked next start.
        if (ok) runCatching { told.writeText(mode.name) }
    }

    private const val SYSTEM_TOLD = "theme_system_told"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
