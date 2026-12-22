package com.fahadali.lumora.ui.lumen

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.fahadali.lumora.R

/**
 * Settings > Appearance > App colour (2026-12-22, asked for on X: "a way to set a fixed app accent colour instead of it
 * changing with the hero carousel"). [Choice.WATCHING], the default, is Lumora as it was: every title brings its own.
 *
 * A fixed colour replaces the titles' colours at the two places they all come through, so no page needs to know:
 * [PaletteStore] (every title's palette) and [LumenHost] / [ArtPalette.system] (what a page wears).
 * - Living art on: the app looks as it does while one title of that colour is on show, breathing backdrop included.
 * - Living art off: the plain neutral pages, with buttons, bar and marks in the colour ([plain]).
 *
 * Process-wide like ThemePrefs.pureBlack: [apply] at start, [set] on a change; an open screen is made again (LumenHost).
 */
object AppColour {
    const val KEY = "lumora_app_colour"

    enum class Choice(val key: String, val seed: Int, @StringRes val label: Int) {
        WATCHING("watching", 0, R.string.app_colour_watching),
        AMBER("amber", 0xFFFFA64A.toInt(), R.string.app_colour_amber),
        RED("red", 0xFFEF5350.toInt(), R.string.app_colour_red),
        PINK("pink", 0xFFF2689F.toInt(), R.string.app_colour_pink),
        PURPLE("purple", 0xFFAB6BFF.toInt(), R.string.app_colour_purple),
        BLUE("blue", 0xFF4F9DFF.toInt(), R.string.app_colour_blue),
        TEAL("teal", 0xFF26C6B4.toInt(), R.string.app_colour_teal),
        GREEN("green", 0xFF62C96B.toInt(), R.string.app_colour_green);

        /** The whole look in this colour, as if a title of it were always on show; null for [WATCHING]. */
        internal val palette: ArtPalette? by lazy {
            if (seed == 0) null else ArtPalette.fromSeed("app:$key", seed, ArtPalette.Source.BACKDROP)
        }

        /** Living art off: the neutral's pages, this colour's accents. */
        internal val plain: ArtPalette? by lazy {
            palette?.let { c ->
                val n = ArtPalette.neutral()
                fun Roles.on(own: Roles) = copy(accent = own.accent, onAccent = own.onAccent, glow = own.glow)
                ArtPalette("app-plain:$key", c.art, n.pageDark.on(c.pageDark), n.pageLight.on(c.pageLight), ArtPalette.Source.SYSTEM, neutral = false)
            }
        }
    }

    @Volatile
    var choice: Choice = Choice.WATCHING
        private set

    /** What stands in for every title's palette; null: the titles' own. */
    val palette: ArtPalette? get() = choice.palette

    fun of(key: String?): Choice = Choice.entries.firstOrNull { it.key == key } ?: Choice.WATCHING

    fun apply(context: Context) {
        choice = of(LumoraPrefs.prefs(context).getString(KEY, null))
    }

    fun set(context: Context, to: Choice) {
        LumoraPrefs.prefs(context).edit { putString(KEY, to.key) }
        choice = to
    }
}
