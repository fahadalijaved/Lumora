@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme

/*
 * The TV's Lumora themes (TV wave 1, W1-LOOK). Lumora and Material 3 Expressive, always dark, with
 * the TV's 10-foot type ([TvTypography]) and no overscroll stretch layer.
 *
 * This is the ONLY file in src/tv that calls the phone's LumoraTheme / LumoraTitleTheme /
 * LumoraLightTheme (TvComposeRulesTest): the phone themes always install the phone's type scale, so
 * every TV wrapper re-applies [TvTypography] INSIDE them ([TvTypeScope]). Colour and motion stay
 * Lumora's (the finished, cached schemes; M3E's expressive motion).
 *
 * SCHEME POLICY (the TV CPU):
 * - Browse screens (TvMainActivity, TvGridActivity: their pages, the rail, overlays, sheets and
 *   notices) wear [TvLumoraLightTheme]: Lumora light, the amber seed, FIXED. Their activity's Lumen
 *   host is never given a title palette, so the page glow (LocalLumoraGlow) never changes, so a
 *   focus move never rebuilds MaterialTheme and never recomposes the other cards (every lumoraGlow
 *   tile reads the page glow in composition: a host change recomposes every card).
 * - On those screens the focused title's colour reaches three places only: the baked backdrop and
 *   its field, the focus halo (lumoraGlow keyed by the tile's own PaletteStore key) and
 *   [TvPageAccent] (a State read only in draw / graphicsLayer lambdas). Never a per-focus seed.
 * - Title-owned screens (the title page, the player and its panels, Sources while it is open) show
 *   their title once through TvPalette.show, and their content wears [TvLumoraTitleTheme], or
 *   [TvLumoraTheme] / [TvLumoraLightTheme] following that host.
 * - Hidden pages provide LocalPageShown = false (they freeze).
 */

/**
 * Lumora's M3E theme on the TV: [LumoraTheme] (always dark), with [TvTypography] inside.
 * [seed]: a fixed seed; null follows the activity's Lumen palette (the player's overlay, whose
 * host TvPalette.show set to the title).
 */
@Composable
fun TvLumoraTheme(seed: Color? = null, content: @Composable () -> Unit) {
    LumoraTheme(seed = seed, dark = true) { TvTypeScope(content) }
}

/**
 * A screen ONE title owns (the title page, Sources, the player's panels): [LumoraTitleTheme] (the
 * title's art accent seeds the scheme, its art.glow is the page glow; null or Living art off: the
 * activity's palette), with [TvTypography] inside.
 */
@Composable
fun TvLumoraTitleTheme(palette: ArtPalette?, content: @Composable () -> Unit) {
    LumoraTitleTheme(palette) { TvTypeScope(content) }
}

/**
 * Lumora light on the TV: [LumoraLightTheme] with [TvTypography] inside. Where the host has no title
 * colour (TvMainActivity, TvGridActivity: always) it is Lumora's own amber light, FIXED; where it
 * has one (the title page, the player) it is that title's scheme. THE theme of the browse pages, the
 * rail, overlays, sheets and notices. Never the hue-free graphite (it read as disabled).
 */
@Composable
fun TvLumoraLightTheme(content: @Composable () -> Unit) {
    LumoraLightTheme { TvTypeScope(content) }
}

/**
 * The step every TV theme ends with: the scheme and motion around it as they are, [TvTypography] as
 * the type, and no overscroll effect (no stretch layer on a remote-driven list). Use one of the three
 * themes; this is public only for a TV surface that already sits inside one and lost the scale.
 */
@Composable
fun TvTypeScope(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = MaterialTheme.colorScheme,
        motionScheme = MaterialTheme.motionScheme,
        typography = TvTypography,
    ) {
        CompositionLocalProvider(LocalOverscrollFactory provides null, content = content)
    }
}

/**
 * The focused title's colour on a browse page (Home, Movies, Series, Library, Search, the grid): a
 * State the page fills from TvBackdrop's onPalette and provides here once
 * (`CompositionLocalProvider(TvPageAccent provides state)`). Read it ONLY in draw / graphicsLayer
 * lambdas ([accentOr]): a focus move then redraws the few things that wear it (a row header's bar,
 * the Top 10 numerals, a progress line), never recomposes the page, and never changes MaterialTheme
 * or the page glow (see the scheme policy above). Unspecified: no title colour yet (use the scheme's
 * primary).
 */
val TvPageAccent: ProvidableCompositionLocal<State<Color>> = staticCompositionLocalOf { NoPageAccent }

/** A page's own [TvPageAccent] state, remembered once (its value changes, the State never does). */
@Composable
fun rememberTvPageAccent(initial: Color = Color.Unspecified): MutableState<Color> = remember { mutableStateOf(initial) }

/** The accent now, else [fallback] (the scheme's primary, read in composition). Call it in draw only. */
fun State<Color>.accentOr(fallback: Color): Color = value.takeOrElse { fallback }

/** No page accent provided: always Unspecified. */
private object NoPageAccent : State<Color> {
    override val value: Color get() = Color.Unspecified
}
