package com.fahadali.lumora.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

/**
 * Night mode, process-wide (AppCompatDelegate). [apply] runs at
 * process start so the first screen is already right, and [syncSystem] makes the launch splash
 * dark too.
 */
object ThemePrefs {
    enum class Mode(val nightMode: Int) {
        SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
        LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
        DARK(AppCompatDelegate.MODE_NIGHT_YES),
    }

    const val KEY_MODE = "lumora_theme_mode"

    /**
     * Pure black (2026-12-21, asked for on X: "an AMOLED black theme"): in dark mode the page and the
     * theme's surfaces are true black (#000), which an OLED screen leaves unlit. The title's colours,
     * the glow and the breathing art stay; cards and sheets keep their lift off the page.
     */
    const val KEY_PURE_BLACK = "lumora_pure_black"

    /**
     * The switch as the whole process reads it ([apply] sets it at start, [setPureBlack] on a change):
     * ArtPalette.page and LumoraSchemes' keys read it on every call, from any thread.
     */
    @Volatile
    var pureBlack: Boolean = false
        private set

    fun setPureBlack(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(KEY_PURE_BLACK, on) }
        pureBlack = on
    }

    /** Preserve the current dark appearance until the viewer makes a choice. */
    fun get(context: Context): Mode {
        val saved = prefs(context).getString(KEY_MODE, null)
        return Mode.entries.firstOrNull { it.name == saved } ?: Mode.DARK
    }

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
        pureBlack = prefs(context).getBoolean(KEY_PURE_BLACK, false)
        com.fahadali.lumora.ui.lumen.AppColour.apply(context)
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
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
}
