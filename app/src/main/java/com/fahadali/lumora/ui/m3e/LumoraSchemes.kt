package com.fahadali.lumora.ui.m3e

import android.app.Activity
import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.util.WeakHashMap

/**
 * Lumora's FINISHED colour schemes (W5-AOT, docs/M3E_MIGRATION.md "Performance (W5)"): every
 * [LumoraTheme] takes its scheme from here, built once and shared, never per frame.
 *
 * - A process-wide LRU of [CAPACITY] schemes keyed by [Key]: the seed as the theme takes it (after
 *   [lumoraSeed]), the material-kolor style and dark / light. The same key always gives the same
 *   instance while it is cached, so MaterialTheme's static locals see no change.
 * - A build ([build]) is material-kolor's plain (non-composable) [dynamicColorScheme] on SPEC_2025,
 *   then the theme's rules, checked once per entry: Neutral = hue-free graphite ([lumoraGraphite],
 *   error roles red); onPrimary at [legibleOnPrimary]; the secondary / tertiary containers' ink at
 *   [legibleOnContainer]; a dark theme's primaryContainer kept dark ([darkContainer], tone 30) with
 *   its ink lifted to read on it.
 * - The activity's palette-following look ([host]): one StateFlow per activity derived from its
 *   [LumenHost.palette] (Living art off or the system palette: the graphite), built OFF the main
 *   thread (mapLatest + flowOn(Default)); its first value is computed at once, so a first frame
 *   (and a Robolectric render) already wears the right colours.
 * - A theme's cross-fade between two finished schemes ([blend]): plain lerps, no HCT.
 *
 * Thread-safe ([scheme] may run on any thread); [host] is for the main thread.
 */
object LumoraSchemes {

    /** Finished schemes kept app-wide (each is ~50 colours: a few hundred bytes). */
    const val CAPACITY = 32

    /**
     * A scheme's identity: [seed] as the theme takes it (ARGB, after [lumoraSeed]), [style], [dark],
     * and [pure]: a dark scheme with Pure black on (ThemePrefs.pureBlack), taken when the key is made.
     */
    data class Key(
        val seed: Int,
        val style: PaletteStyle,
        val dark: Boolean,
        val pure: Boolean = dark && com.fahadali.lumora.data.ThemePrefs.pureBlack,
        /** The colour is on the controls only: the pages and cards are the no-art look's (App colour with Living art off). */
        val plain: Boolean = false,
    )

    private val cache = object : LinkedHashMap<Key, ColorScheme>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ColorScheme>?): Boolean = size > CAPACITY
    }

    private val buildCount = java.util.concurrent.atomic.AtomicInteger()

    /** How many schemes were built so far (tests: a cached key is never built again). */
    internal val builds: Int get() = buildCount.get()

    /** The no-art scheme: Lumora's hue-free graphite. */
    fun neutralKey(dark: Boolean = true): Key = Key(ArtPalette.NEUTRAL_SEED, PaletteStyle.Neutral, dark)

    /** A fixed seed's key (a title's own page, Lumora light, the brand's amber): out of the baseline / error bands. */
    fun keyFor(seed: Color, dark: Boolean = true): Key {
        // The hero card and a title's page are seeded with their title's accent, which is the App colour's when one is picked.
        val fixed = com.fahadali.lumora.ui.lumen.AppColour.choice
        if (fixed == com.fahadali.lumora.ui.lumen.AppColour.Choice.RED && seed.toArgb() == fixed.palette?.art?.accent) return fixedKey(fixed, dark, plain = false)
        return Key(lumoraSeed(seed).toArgb(), PaletteStyle.Content, dark)
    }

    /**
     * Lumora light's key ([LUMORA_LIGHT_SEED]): the list pages and dialogs with no title colour, and
     * the start screens (their brand seed is the same amber, so they share this one scheme).
     */
    fun lightKey(dark: Boolean = true): Key = keyFor(Color(LUMORA_LIGHT_SEED), dark)

    /**
     * The key a palette-following theme wears for [palette]: its art accent (Content) with Living
     * art on and a title palette, else the graphite ([neutralKey]).
     */
    fun keyFor(palette: ArtPalette?, livingArt: Boolean, dark: Boolean = true): Key {
        val fixed = com.fahadali.lumora.ui.lumen.AppColour.choice
        if (fixed.seed != 0) return fixedKey(fixed, dark, plain = !livingArt)
        val art = palette?.takeIf { livingArt && it.source != ArtPalette.Source.SYSTEM } ?: return neutralKey(dark)
        return keyFor(Color(art.art.accent), dark)
    }

    /**
     * A picked App colour's key. Red stays red: a title's red is steered to orange so that it doesn't pass for the error
     * colour ([keyFor]), but red picked by hand is meant (its Play button came out orange, 2026-12-22).
     */
    internal fun fixedKey(c: com.fahadali.lumora.ui.lumen.AppColour.Choice, dark: Boolean, plain: Boolean): Key =
        if (c == com.fahadali.lumora.ui.lumen.AppColour.Choice.RED) Key(c.seed, PaletteStyle.Content, dark, plain = plain)
        else keyFor(Color(c.seed), dark).copy(plain = plain)

    /** [key]'s finished scheme: the cached one, else built now (on the calling thread) and kept. */
    fun scheme(key: Key): ColorScheme {
        synchronized(cache) { cache[key]?.let { return it } }
        // Built outside the lock (a few ms); two threads building one key keep the first one in.
        val built = build(key)
        synchronized(cache) { return cache.getOrPut(key) { built } }
    }

    /**
     * [key]'s light scheme. With no hue of its own (no art, a black-and-white title) it is Lumora's
     * warm light, never the graphite: a light page is warm then (ArtPalette `warmed`), and the grey
     * main buttons, cards and chips on it looked switched off (2026-12-22). Dark keeps its graphite.
     */
    fun lightScheme(key: Key): ColorScheme {
        val own = scheme(key.copy(dark = false))
        return if (isNeutralAccent(own.primary)) scheme(lightKey(dark = false)) else own
    }

    /** A fixed seed's finished scheme ([keyFor]). */
    fun scheme(seed: Color, dark: Boolean = true): ColorScheme = scheme(keyFor(seed, dark))

    /** [key]'s scheme when it is cached; null: it has to be built. */
    fun peek(key: Key): ColorScheme? = synchronized(cache) { cache[key] }

    /**
     * A scheme with LumoraTheme's rules, uncached. Each rule runs once here, never in a frame:
     * the HCT work (graphite, legibility walks) is a few milliseconds per scheme.
     */
    internal fun build(key: Key): ColorScheme {
        buildCount.incrementAndGet()
        val raw = dynamicColorScheme(
            seedColor = Color(key.seed),
            isDark = key.dark,
            isAmoled = false,
            style = key.style,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
        // No title colour: graphite (every role at its own tone, no chroma; error roles keep their red).
        val cs = if (key.style == PaletteStyle.Neutral) raw.lumoraGraphite(1f) else raw
        // Main actions (a filled Play) must read as enabled: the graphite's onPrimary came out a muted
        // grey on a pale primary (~3.5:1, round 4). Tonal labels too: SPEC_2025's dark
        // onSecondaryContainer came out dim ("Stop" read as disabled, round 2), so each is lifted.
        // Dark primaryContainer stays a DARK container with light ink (M3's dark tone 30): a red
        // title's mid-tone container flipped its ink to black (round 3).
        val priC = if (key.dark) darkContainer(cs.primaryContainer) else cs.primaryContainer
        // The graphite stays hue-free after the fixes: a grey's HCT keeps a little CAM16 chroma, so
        // a tone walk from it (legibleOnPrimary's tone 10) came out faintly tinted (#1A1C1C). Greyed
        // again at the same tone: the contrast holds.
        val neutral = key.style == PaletteStyle.Neutral
        fun Color.inGraphite(): Color = if (neutral) lumoraGrey() else this
        val finished = cs.copy(
            onPrimary = legibleOnPrimary(cs.primary, cs.onPrimary).inGraphite(),
            onSecondaryContainer = legibleOnContainer(cs.secondaryContainer, cs.onSecondaryContainer).inGraphite(),
            onTertiaryContainer = legibleOnContainer(cs.tertiaryContainer, cs.onTertiaryContainer).inGraphite(),
            primaryContainer = priC.inGraphite(),
            onPrimaryContainer = legibleOnContainer(priC, cs.onPrimaryContainer).inGraphite(),
        )
        val placed = if (key.plain) finished.onPagesOf(scheme(if (key.dark) neutralKey() else lightKey(dark = false))) else finished
        return if (key.pure && key.dark) placed.pureBlack() else placed
    }

    /** This scheme's colours on [page]'s surfaces and ink. */
    private fun ColorScheme.onPagesOf(page: ColorScheme): ColorScheme = copy(
        background = page.background, onBackground = page.onBackground,
        surface = page.surface, onSurface = page.onSurface,
        surfaceVariant = page.surfaceVariant, onSurfaceVariant = page.onSurfaceVariant,
        surfaceBright = page.surfaceBright, surfaceDim = page.surfaceDim,
        surfaceContainer = page.surfaceContainer, surfaceContainerHigh = page.surfaceContainerHigh,
        surfaceContainerHighest = page.surfaceContainerHighest, surfaceContainerLow = page.surfaceContainerLow,
        surfaceContainerLowest = page.surfaceContainerLowest,
        inverseSurface = page.inverseSurface, inverseOnSurface = page.inverseOnSurface,
        outline = page.outline, outlineVariant = page.outlineVariant,
    )

    /**
     * Pure black: the page itself (background, surface and the lowest steps) is #000; every
     * container above it keeps its tone, so a card, a sheet or a menu still stands off the page
     * (material-kolor's own AMOLED mode darkens the containers too, and rows sank into the page).
     * Ink is untouched: it was legible on the dark surface and is more so on black.
     */
    internal fun ColorScheme.pureBlack(): ColorScheme = copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
    )

    /** Clears the cache (tests). */
    internal fun clear() {
        synchronized(cache) { cache.clear() }
    }

    /**
     * [from] on its way to [to] at [t] (0..1), for a theme's cross-fade (LumoraTheme): every colour
     * role mixed in OKLab, as LumenHost mixes the View side's roles, so a control that lays the
     * theme's primary over the Frame's fill moves as one colour. The ends (t <= 0, t >= 1, or
     * from === to) are the finished schemes themselves: a theme at rest keeps the shared instance.
     * A few dozen lerps: cheap enough for every frame of a fade, never run at rest.
     */
    fun blend(from: ColorScheme, to: ColorScheme, t: Float): ColorScheme {
        if (from === to || t >= 1f) return to
        if (t <= 0f) return from
        fun m(a: Color, b: Color): Color = if (a == b) b else androidx.compose.ui.graphics.lerp(a, b, t)
        return to.copy(
            primary = m(from.primary, to.primary), onPrimary = m(from.onPrimary, to.onPrimary),
            primaryContainer = m(from.primaryContainer, to.primaryContainer),
            onPrimaryContainer = m(from.onPrimaryContainer, to.onPrimaryContainer),
            inversePrimary = m(from.inversePrimary, to.inversePrimary),
            secondary = m(from.secondary, to.secondary), onSecondary = m(from.onSecondary, to.onSecondary),
            secondaryContainer = m(from.secondaryContainer, to.secondaryContainer),
            onSecondaryContainer = m(from.onSecondaryContainer, to.onSecondaryContainer),
            tertiary = m(from.tertiary, to.tertiary), onTertiary = m(from.onTertiary, to.onTertiary),
            tertiaryContainer = m(from.tertiaryContainer, to.tertiaryContainer),
            onTertiaryContainer = m(from.onTertiaryContainer, to.onTertiaryContainer),
            background = m(from.background, to.background), onBackground = m(from.onBackground, to.onBackground),
            surface = m(from.surface, to.surface), onSurface = m(from.onSurface, to.onSurface),
            surfaceVariant = m(from.surfaceVariant, to.surfaceVariant),
            onSurfaceVariant = m(from.onSurfaceVariant, to.onSurfaceVariant),
            surfaceTint = m(from.surfaceTint, to.surfaceTint),
            inverseSurface = m(from.inverseSurface, to.inverseSurface),
            inverseOnSurface = m(from.inverseOnSurface, to.inverseOnSurface),
            error = m(from.error, to.error), onError = m(from.onError, to.onError),
            errorContainer = m(from.errorContainer, to.errorContainer),
            onErrorContainer = m(from.onErrorContainer, to.onErrorContainer),
            outline = m(from.outline, to.outline), outlineVariant = m(from.outlineVariant, to.outlineVariant),
            scrim = m(from.scrim, to.scrim),
            surfaceBright = m(from.surfaceBright, to.surfaceBright), surfaceDim = m(from.surfaceDim, to.surfaceDim),
            surfaceContainer = m(from.surfaceContainer, to.surfaceContainer),
            surfaceContainerHigh = m(from.surfaceContainerHigh, to.surfaceContainerHigh),
            surfaceContainerHighest = m(from.surfaceContainerHighest, to.surfaceContainerHighest),
            surfaceContainerLow = m(from.surfaceContainerLow, to.surfaceContainerLow),
            surfaceContainerLowest = m(from.surfaceContainerLowest, to.surfaceContainerLowest),
            primaryFixed = m(from.primaryFixed, to.primaryFixed), primaryFixedDim = m(from.primaryFixedDim, to.primaryFixedDim),
            onPrimaryFixed = m(from.onPrimaryFixed, to.onPrimaryFixed),
            onPrimaryFixedVariant = m(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant),
            secondaryFixed = m(from.secondaryFixed, to.secondaryFixed),
            secondaryFixedDim = m(from.secondaryFixedDim, to.secondaryFixedDim),
            onSecondaryFixed = m(from.onSecondaryFixed, to.onSecondaryFixed),
            onSecondaryFixedVariant = m(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant),
            tertiaryFixed = m(from.tertiaryFixed, to.tertiaryFixed), tertiaryFixedDim = m(from.tertiaryFixedDim, to.tertiaryFixedDim),
            onTertiaryFixed = m(from.onTertiaryFixed, to.onTertiaryFixed),
            onTertiaryFixedVariant = m(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant),
        )
    }

    // ── The activity's palette-following look ──

    /**
     * What a palette-following [LumoraTheme] wears: [scheme] (dark, for [key]), the page's [glow]
     * (the palette's art.glow, the same hue-free graphite as the scheme when it has no title
     * colour; Unspecified without a palette) and [paletteGlow] (the palette's art.glow as it is: a
     * fixed-seed theme's glow, Lumora light's).
     */
    @Immutable
    data class HostLook(val key: Key, val scheme: ColorScheme, val glow: Color, val paletteGlow: Color)

    /** The look with no activity palette at all (a bare ComposeView, a preview). */
    val noHost: HostLook by lazy { look(null, livingArt = false) }

    /** [palette]'s look (any thread; the scheme comes from the cache). */
    fun look(palette: ArtPalette?, livingArt: Boolean): HostLook {
        val key = keyFor(palette, livingArt)
        val raw = palette?.art?.glow?.let { Color(it) } ?: Color.Unspecified
        val glow = if (key.style == PaletteStyle.Neutral && raw.isSpecified) raw.lumoraGrey() else raw
        return HostLook(key, scheme(key), glow, raw)
    }

    private val hosts = WeakHashMap<Activity, StateFlow<HostLook>>()

    /**
     * [activity]'s palette-following look, one StateFlow per activity (dropped on ON_DESTROY, as
     * LumenHost does: the flow holds the activity, so a WeakHashMap value kept after it would leak
     * it). Each palette change is built on Dispatchers.Default (mapLatest: a newer palette cancels
     * an older build); the first value is computed here, at once.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun host(activity: FragmentActivity): StateFlow<HostLook> {
        synchronized(hosts) { hosts[activity]?.let { return it } }
        val lumen = LumenHost.of(activity)
        val app: Context = activity.applicationContext
        val initial = look(lumen.palette.value, LumoraPrefs.livingArt(app))
        if (activity.lifecycle.currentState == Lifecycle.State.DESTROYED) {
            // Going away: a still look, never kept (its scope is already cancelled).
            return MutableStateFlow(initial).asStateFlow()
        }
        val flow = lumen.palette
            .mapLatest { look(it, LumoraPrefs.livingArt(app)) }
            .flowOn(Dispatchers.Default)
            .stateIn(activity.lifecycleScope, SharingStarted.Eagerly, initial)
        synchronized(hosts) { hosts[activity] = flow }
        activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) synchronized(hosts) { hosts.remove(activity) }
        })
        return flow
    }

    /** Whether [primary] is an accent with (almost) no chroma: the no-art graphite (Discover's isNeutralAccent). */
    fun isNeutralAccent(primary: Color): Boolean =
        com.materialkolor.hct.Hct.fromInt(primary.toArgb()).chroma < NEUTRAL_ACCENT_CHROMA

    /** [isNeutralAccent]'s line. */
    internal const val NEUTRAL_ACCENT_CHROMA = 16.0
}
