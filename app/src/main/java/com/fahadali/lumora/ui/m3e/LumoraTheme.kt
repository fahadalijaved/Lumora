@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Paint
import android.text.TextPaint
import android.util.TypedValue
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.ui.cine.HeaderFace
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow

/**
 * Lumora's Material 3 Expressive theme (docs/M3E_MIGRATION.md): the title is the theme.
 *
 * The seed is the activity's Lumen palette (the title on show: its art accent), turned into a full
 * M3 scheme by material-kolor, so every Compose surface, button, toggle and indicator takes the
 * title's colour as the rest of the page does. No art (or Living art off): Lumora's graphite, the
 * neutral scheme with its warm cast taken out ([lumoraGraphite]: every role at its own tone, no
 * chroma), so the no-art fallback is the same hue-free graphite on every screen (the neutral
 * scheme's sand primary and brown-grey containers read as One UI's sand, player round 1 critics).
 * Never the wallpaper's dynamic colour, never One UI's accent.
 *
 * W5 (perf): the scheme is FINISHED and shared ([LumoraSchemes]: one cached scheme per seed, built
 * off the main thread for the activity's palette), never rebuilt in a frame. How a new scheme
 * comes in ([rememberThemeBlend]):
 * - The shell's chrome (the bottom bar, the rail, the profile FAB, the top strip: [inShellChrome])
 *   follows LumenHost's cross-fade frame by frame (its Frame's t: the same 600 ms STANDARD), so
 *   a control that lays primary over the Frame's fill (the bar's selected pill) moves as one colour.
 * - A fixed seed that changes (a title's palette arriving: the Continue card, a title's page)
 *   cross-fades on M3E's default effects spring, as material-kolor's colour spring did.
 * - A page's palette-following theme switches at once ([PAGES_CROSS_FADE], the owner's call): a
 *   new scheme every frame made the whole page recompose for the fade (on every hero turn), the
 *   choppiness W5 took out. The breathing field and the protections still fade (View side).
 * A palette-following theme on a page that is not shown ([LocalPageShown]) keeps its colours until
 * it is (then a snap); nothing fades while hidden, with animations off or on a first look.
 * Expressive motion everywhere ([MotionScheme.expressive]). Type: the M3 type scale (and its
 * emphasized twins) on Lumora's bundled Roboto Flex, display / headline on the header face
 * ([LumoraTypography], [LumoraHeaders]; sheet and dialog titles too: [sheetTitle]), never the system face.
 */
@Composable
fun LumoraTheme(
    /** A fixed seed (a preview, a page with its own colour); null: follow the activity's Lumen palette. */
    seed: Color? = null,
    /** Playback surfaces can still request a dark scheme over video. */
    dark: Boolean = isNight(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    remember(context) { LumoraFonts.init(context) }
    val activity = remember(context) { context.findActivity() as? androidx.fragment.app.FragmentActivity }
    // What this theme last put on screen: a hidden page keeps it, a new seed shows it until its scheme is built.
    val applied = remember { AppliedLook() }
    // One structure whatever the seed (null <-> a colour): the content keeps its state when it changes.
    val look = if (seed == null) rememberHostLook(activity, dark, applied) else rememberSeedLook(activity, seed, dark, applied)
    SideEffect { applied.look = look }
    // Soft sounds on: ours is the only one a tap makes. Not by the view's own switch: Compose plays the click through the view its
    // window's context hangs on, which isn't the one a page can see (2026-12-26: both were still heard).
    val ours = com.fahadali.lumora.ui.common.SoftSounds.on(context)
    // The scheme on screen: the look's, or on its way there (a cross-fade from the last one shown).
    val blend = rememberThemeBlend(look.scheme, seed, activity)
    val type = LumoraTypography
    val fromTheRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    CompositionLocalProvider(
        LocalLumoraGlow provides look.glow,
        LocalLumoraPaletteGlow provides look.paletteGlow,
        LocalLumoraSeed provides seed,
        LocalInLumoraTheme provides true,
        LocalLumoraBlend provides blend,
    ) {
        MaterialExpressiveTheme(
            colorScheme = blend.shown,
            motionScheme = LumoraMotion,
            typography = if (fromTheRight) remember(type) { type.fromTheRight() } else type,
        ) { androidx.compose.ui.platform.SoundEffectOnInteraction(enabled = !ours, content = content) }
    }
}

/**
 * THE switch for pages (the owner's call, W5 review): false, a page's palette-following theme (Home,
 * Library, Browse, Search, the guide, an activity's page, its sheets and dialogs) switches at once
 * when the palette changes, and only the shell's chrome cross-fades with LumenHost; true, every
 * palette-following theme cross-fades with the host (a whole page recomposes each frame of the fade).
 */
private const val PAGES_CROSS_FADE = false

/**
 * A theme's colours on screen ([shown]): on their way from [from] to [to] at [progress] (0..1); at
 * rest [from] === [to] === [shown], the finished, shared scheme. Provided by [LumoraTheme] (and
 * [LumoraLightTheme]) so a theme inside follows the same fade instead of judging a mid-fade mix.
 */
@androidx.compose.runtime.Immutable
internal class SchemeBlend(
    val from: androidx.compose.material3.ColorScheme,
    val to: androidx.compose.material3.ColorScheme,
    val progress: Float,
    val shown: androidx.compose.material3.ColorScheme,
)

/** The innermost Lumora theme's [SchemeBlend] (its [SchemeBlend.shown] is that theme's MaterialTheme scheme). */
private val LocalLumoraBlend = androidx.compose.runtime.compositionLocalOf<SchemeBlend?> { null }

/** How a theme's new scheme comes in (null: at once). */
private enum class BlendClock {
    /** In step with LumenHost's cross-fade (its Frame's t): the shell's chrome. */
    HOST,

    /** On its own, M3E's default effects spring: a fixed seed that changed. */
    OWN,
}

/** One way from [from] to [to]; [progress] is 1 at once for a snap. */
private class BlendRun(
    val from: androidx.compose.material3.ColorScheme,
    val to: androidx.compose.material3.ColorScheme,
    val clock: BlendClock?,
) {
    val progress = androidx.compose.runtime.mutableFloatStateOf(if (clock == null || from === to) 1f else 0f)
}

/** What a theme last put on screen (written after a composition is applied, never read as state). */
private class ShownScheme {
    var scheme: androidx.compose.material3.ColorScheme? = null
    var seed: Color? = null
}

/**
 * [target] as this theme shows it: at once (a first look, a page's palette change, hidden, animations
 * off), or a cross-fade from the scheme on screen now: with LumenHost's Frame in the shell's chrome
 * ([BlendClock.HOST], only while the host is fading), on M3E's effects spring when the fixed seed
 * changed ([BlendClock.OWN]). A new target mid-fade starts from the mix on screen. Per frame of a
 * fade: one [LumoraSchemes.blend]; at rest nothing runs and the scheme is the shared instance.
 */
@Composable
private fun rememberThemeBlend(
    target: androidx.compose.material3.ColorScheme,
    seed: Color?,
    activity: androidx.fragment.app.FragmentActivity?,
): SchemeBlend {
    val view = LocalView.current
    val explicitShown = LocalPageShown.current
    val chrome = remember(view) { view.inShellChrome() }
    val host = remember(activity) { activity?.let { com.fahadali.lumora.ui.lumen.LumenHost.of(it) } }
    val last = remember { ShownScheme() }
    val run = remember(target) {
        val from = last.scheme
        val clock = when {
            from == null || from === target -> null
            !android.animation.ValueAnimator.areAnimatorsEnabled() || !(explicitShown ?: view.isShown) -> null
            // A fixed seed changed (or the theme went from one back to the activity's palette).
            seed != null || last.seed != null -> BlendClock.OWN
            !chrome && !PAGES_CROSS_FADE -> null
            host != null && host.frame().t < 1f -> BlendClock.HOST
            else -> null
        }
        BlendRun(from ?: target, target, clock)
    }
    LaunchedEffect(run) { run.drive(host) }
    val p = run.progress.floatValue
    val blend = remember(run, p) { SchemeBlend(run.from, run.to, p, LumoraSchemes.blend(run.from, run.to, p)) }
    SideEffect {
        last.scheme = blend.shown
        last.seed = seed
    }
    return blend
}

/** Runs this way to its end (a snap is already there). Cancelled when a newer target takes over. */
private suspend fun BlendRun.drive(host: com.fahadali.lumora.ui.lumen.LumenHost?) {
    if (progress.floatValue >= 1f) return
    when (clock) {
        BlendClock.OWN -> androidx.compose.animation.core.animate(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = LumoraMotion.defaultEffectsSpec(),
        ) { v, _ -> progress.floatValue = v.coerceIn(0f, 1f) }
        BlendClock.HOST -> if (host != null) {
            val follow = HostFollow(host.frame().t)
            var start = Long.MIN_VALUE
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                if (start == Long.MIN_VALUE) start = now
                // A host that stopped short (its activity going away) never holds a theme mid-way.
                val p = if (now - start > HOST_FOLLOW_MAX_NS) 1f else follow.next(host.frame().t)
                progress.floatValue = p
                if (p >= 1f) break
            }
        }
        null -> Unit
    }
    progress.floatValue = 1f
}

/** The longest a theme follows LumenHost's fade (its 600 ms, with room for a slower animator scale). */
private const val HOST_FOLLOW_MAX_NS = com.fahadali.lumora.ui.lumen.LumenHost.FADE_MS * 4 * 1_000_000L

/**
 * A theme's progress through LumenHost's cross-fade, from the host Frame's t (eased, 0..1) frame by
 * frame. It starts at [startT] (the host's t when the theme's new scheme arrived, a frame or two
 * into the fade) and lands with the host (t = 1). A new host fade (t falls back) is followed on from
 * the progress already reached: never backwards.
 */
internal class HostFollow(startT: Float) {
    private var t0 = startT
    private var lastT = startT
    private var base = 0f

    /** The progress so far (0..1). */
    var progress = 0f
        private set

    /** The progress at the host's [t] now. */
    fun next(t: Float): Float {
        if (t < lastT) {
            base = progress
            t0 = t
        }
        lastT = t
        val span = 1f - t0
        val p = if (t >= 1f || span <= MIN_SPAN) 1f else base + (1f - base) * ((t - t0) / span).coerceIn(0f, 1f)
        progress = maxOf(progress, p)
        return progress
    }

    private companion object {
        const val MIN_SPAN = 0.001f
    }
}

/**
 * Whether [this] (a composition's LocalView) is the shell's chrome: in MainActivity's shell
 * (activity_main's `shell_root`) but not in its sections (`fragment_container`): the bottom bar,
 * the rail, the profile FAB, the top strip. Always on screen over the pages, and small.
 */
internal fun android.view.View.inShellChrome(): Boolean {
    var v: android.view.View? = this
    while (v != null) {
        when (v.id) {
            com.fahadali.lumora.R.id.fragment_container -> return false
            com.fahadali.lumora.R.id.shell_root -> return true
        }
        v = v.parent as? android.view.View
    }
    return false
}

/** The look a [LumoraTheme] wears: its scheme and the page's glow (and the palette's own glow). */
@androidx.compose.runtime.Immutable
private class ThemeLook(val scheme: androidx.compose.material3.ColorScheme, val glow: Color, val paletteGlow: Color)

/** A [LumoraTheme]'s last look on screen (written after a composition is applied, never read as state). */
private class AppliedLook {
    var look: ThemeLook? = null
}

/** Expressive motion: one instance (MotionScheme.expressive() is a singleton; kept here so it never isn't). */
private val LumoraMotion: MotionScheme = MotionScheme.expressive()

/**
 * The activity's palette-following look ([LumoraSchemes.host]: built off the main thread), held
 * while the page is not shown ([LocalPageShown]; null: the host View's isShown) and caught up once
 * when it is shown again.
 */
@Composable
private fun rememberHostLook(
    activity: androidx.fragment.app.FragmentActivity?,
    dark: Boolean,
    applied: AppliedLook,
): ThemeLook {
    val live = if (activity == null) {
        LumoraSchemes.noHost
    } else {
        val flow = remember(activity) { LumoraSchemes.host(activity) }
        flow.collectAsStateWithLifecycle().value
    }
    val scheme = if (dark) live.scheme else remember(live.key) { LumoraSchemes.lightScheme(live.key) }
    val now = remember(scheme, live.glow, live.paletteGlow) { ThemeLook(scheme, live.glow, live.paletteGlow) }
    val held = applied.look ?: return now
    if (held.scheme === now.scheme && held.glow == now.glow && held.paletteGlow == now.paletteGlow) return held
    return if (rememberPageShown()) now else held
}

/**
 * Whether this composition's page is on show: [LocalPageShown] when the page says so, else the host
 * View's isShown, read now (the palette changed) and followed by a global-layout listener (a
 * section hidden or shown again lays the window out), removed with the composition.
 */
@Composable
private fun rememberPageShown(): Boolean {
    LocalPageShown.current?.let { return it }
    val view = LocalView.current
    val shown = remember(view) { mutableStateOf(view.isShown) }
    DisposableEffect(view) {
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener { shown.value = view.isShown }
        val observer = view.viewTreeObserver
        observer.addOnGlobalLayoutListener(listener)
        onDispose {
            (if (observer.isAlive) observer else view.viewTreeObserver).removeOnGlobalLayoutListener(listener)
        }
    }
    // The state read subscribes this theme to the listener; isShown itself is the truth right now.
    shown.value
    return view.isShown
}

/**
 * A fixed seed's look: its finished scheme from [LumoraSchemes] (cached: at once; the first
 * scheme of a theme: built now; a new seed: built on Dispatchers.Default while the last one stays),
 * and the activity palette's own glow, as before.
 */
@Composable
private fun rememberSeedLook(
    activity: androidx.fragment.app.FragmentActivity?,
    seed: Color,
    dark: Boolean,
    applied: AppliedLook,
): ThemeLook {
    val key = remember(seed, dark) { LumoraSchemes.keyFor(seed, dark) }
    val ready = remember(key) { LumoraSchemes.peek(key) ?: if (applied.look == null) LumoraSchemes.scheme(key) else null }
    val scheme = ready ?: produceState<androidx.compose.material3.ColorScheme?>(null, key) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { LumoraSchemes.scheme(key) }
    }.value ?: applied.look?.scheme ?: LumoraSchemes.scheme(key)
    // The page's glow with a fixed seed: the activity palette's art.glow as it is (Unspecified without one).
    val palette = activity?.let { a ->
        val host = remember(a) { com.fahadali.lumora.ui.lumen.LumenHost.of(a) }
        host.palette.collectAsStateWithLifecycle().value
    }
    val glow = palette?.art?.glow?.let { Color(it) } ?: Color.Unspecified
    return remember(scheme, glow) { ThemeLook(scheme, glow, glow) }
}

/**
 * The fixed seed of the innermost [LumoraTheme] (a title's own page: [LumoraTitleTheme]; Lumora's
 * light: [LumoraLightTheme]); null: that theme follows the activity's Lumen palette.
 */
val LocalLumoraSeed = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

/** The activity palette's own art.glow, as a fixed-seed [LumoraTheme] takes it (Lumora light's glow). */
private val LocalLumoraPaletteGlow = androidx.compose.runtime.compositionLocalOf { Color.Unspecified }

/** Inside a [LumoraTheme] (so [LumoraLightTheme] can use the scheme around it as it is). */
private val LocalInLumoraTheme = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Lumora's list pages (Settings and its pages, Playlists, Stremio addons, Explore addons, Edit rows,
 * History): the enclosing scheme when it has a title colour (a title's page, the activity's art),
 * else Lumora's own warm light ([com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED]) instead
 * of the hue-free graphite. The graphite's grey cards, headers and switches sat pasted on the warm
 * page light ([rememberLumoraPageLight]), a checked switch read as disabled, and Explore addons
 * (amber) and the Addons page that opens it (grey) changed colour between them (round 2 critics,
 * 2026-11-02). One structure whatever the colours (the page keeps its state when they arrive); a
 * title's scheme keeps its own glow.
 *
 * W5: with a title colour around it, the enclosing scheme is used as it is (no second
 * palette-following theme inside); without one, Lumora light's cached scheme ([LumoraSchemes.lightKey]).
 * It judges the scheme the theme around it is heading to (never a mid-fade mix, which can pass
 * near grey), and fades with it: from what it showed last to its own target, by the same progress.
 */
@Composable
fun LumoraLightTheme(content: @Composable () -> Unit) {
    if (!LocalInLumoraTheme.current) {
        // A bare composition (no LumoraTheme around it): the activity's palette first, then this rule.
        LumoraTheme { LumoraLightTheme(content) }
        return
    }
    val outer = MaterialTheme.colorScheme
    // The Lumora theme around it, when its scheme is the one here (a MaterialTheme in between: none, at rest).
    val around = LocalLumoraBlend.current?.takeIf { it.shown === outer }
    val target = around?.to ?: outer
    val neutral = remember(target) { LumoraSchemes.isNeutralAccent(target.primary) }
    val dark = target.surface.luminance() < 0.5f
    val lightScheme = remember(dark) { LumoraSchemes.scheme(LumoraSchemes.lightKey(dark)) }
    val lit = if (neutral) lightScheme else target
    val last = remember { ShownScheme() }
    // A new way whenever the theme around it starts one (or this target changes): from what is on screen here.
    val from = remember(lit, around?.from, around?.to) { last.scheme ?: lit }
    val p = around?.progress ?: 1f
    // The same way as the theme around it: its own mix, no second one.
    val shown = if (around != null && from === around.from && lit === around.to) outer else LumoraSchemes.blend(from, lit, p)
    val blend = remember(from, lit, p, shown) { SchemeBlend(from, lit, p, shown) }
    SideEffect { last.scheme = shown }
    val outerSeed = LocalLumoraSeed.current
    val outerGlow = LocalLumoraGlow.current
    val paletteGlow = LocalLumoraPaletteGlow.current
    CompositionLocalProvider(
        LocalLumoraGlow provides if (neutral) paletteGlow else outerGlow,
        LocalLumoraSeed provides if (neutral) Color(com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED) else outerSeed,
        LocalLumoraBlend provides blend,
    ) {
        MaterialExpressiveTheme(colorScheme = shown, content = content)
    }
}

/**
 * The accent a small selected control takes (a filter chip's tick and tonal fill): the scheme's
 * primary when it has a colour (a title's, Lumora light's), else Lumora's own amber at the dark
 * primary tone (80), never the graphite's grey. A selected chip on a no-art page read as one flat
 * grey step above the others (kit_bar_expanded, round 2 critics). One remembered value per scheme.
 */
@Composable
fun lumoraAccent(): Color {
    val primary = MaterialTheme.colorScheme.primary
    return remember(primary) {
        if (!LumoraSchemes.isNeutralAccent(primary)) primary
        else LIGHT_ACCENT
    }
}

/** [lumoraAccent] without a title colour: Lumora light's amber at M3's dark-theme primary tone. */
private val LIGHT_ACCENT: Color by lazy {
    Color(com.materialkolor.hct.Hct.fromInt(com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED).withTone(LIGHT_ACCENT_TONE).toInt())
}

/** [lumoraAccent]'s tone without a title colour: M3's dark-theme primary tone. */
private const val LIGHT_ACCENT_TONE = 80.0

/** [this] at its own HCT tone with no chroma (alpha kept): graphite. */
internal fun Color.lumoraGrey(): Color {
    val h = com.materialkolor.hct.Hct.fromInt(toArgb())
    return Color(com.materialkolor.hct.Hct.from(h.hue, 0.0, h.tone).toInt()).copy(alpha = alpha)
}

/**
 * Lumora's graphite: [this] with every colour role at its own HCT tone and its chroma scaled by
 * 1 - [amount] (1: none, hue-free grey). Error roles keep their red. Only the no-art fallback
 * ([LumoraTheme]) uses it; a title's scheme is never greyed.
 */
fun androidx.compose.material3.ColorScheme.lumoraGraphite(amount: Float = 1f): androidx.compose.material3.ColorScheme {
    val keep = (1f - amount).coerceIn(0f, 1f).toDouble()
    fun Color.g(): Color {
        val h = com.materialkolor.hct.Hct.fromInt(toArgb())
        return Color(com.materialkolor.hct.Hct.from(h.hue, h.chroma * keep, h.tone).toInt()).copy(alpha = alpha)
    }
    return copy(
        primary = primary.g(), onPrimary = onPrimary.g(),
        primaryContainer = primaryContainer.g(), onPrimaryContainer = onPrimaryContainer.g(),
        inversePrimary = inversePrimary.g(),
        secondary = secondary.g(), onSecondary = onSecondary.g(),
        secondaryContainer = secondaryContainer.g(), onSecondaryContainer = onSecondaryContainer.g(),
        tertiary = tertiary.g(), onTertiary = onTertiary.g(),
        tertiaryContainer = tertiaryContainer.g(), onTertiaryContainer = onTertiaryContainer.g(),
        background = background.g(), onBackground = onBackground.g(),
        surface = surface.g(), onSurface = onSurface.g(),
        surfaceVariant = surfaceVariant.g(), onSurfaceVariant = onSurfaceVariant.g(),
        surfaceTint = surfaceTint.g(),
        inverseSurface = inverseSurface.g(), inverseOnSurface = inverseOnSurface.g(),
        outline = outline.g(), outlineVariant = outlineVariant.g(),
        surfaceBright = surfaceBright.g(), surfaceDim = surfaceDim.g(),
        surfaceContainer = surfaceContainer.g(), surfaceContainerHigh = surfaceContainerHigh.g(),
        surfaceContainerHighest = surfaceContainerHighest.g(), surfaceContainerLow = surfaceContainerLow.g(),
        surfaceContainerLowest = surfaceContainerLowest.g(),
        primaryFixed = primaryFixed.g(), primaryFixedDim = primaryFixedDim.g(),
        onPrimaryFixed = onPrimaryFixed.g(), onPrimaryFixedVariant = onPrimaryFixedVariant.g(),
        secondaryFixed = secondaryFixed.g(), secondaryFixedDim = secondaryFixedDim.g(),
        onSecondaryFixed = onSecondaryFixed.g(), onSecondaryFixedVariant = onSecondaryFixedVariant.g(),
        tertiaryFixed = tertiaryFixed.g(), tertiaryFixedDim = tertiaryFixedDim.g(),
        onTertiaryFixed = onTertiaryFixed.g(), onTertiaryFixedVariant = onTertiaryFixedVariant.g(),
    )
}

/**
 * [onPrimary] when it already reads on [primary] at [ON_PRIMARY_MIN] or better; else whichever end
 * reads better on it: the primary's own hue at tone 10 (a dark theme's primary is a light tone),
 * plain black when even that falls short, or white on a light theme's dark primary. It only ever
 * went dark, so a light theme's Install and Resume were black on brown at 3.4:1, where M3's own
 * white (about 6.5:1) had been turned down for missing 7 (the owner's Fold, 2026-12-21).
 */
internal fun legibleOnPrimary(primary: Color, onPrimary: Color): Color {
    val p = primary.toArgb() or 0xFF000000.toInt()
    if (wcagContrast(onPrimary.copy(alpha = 1f).toArgb(), p) >= ON_PRIMARY_MIN) return onPrimary
    val hue = com.materialkolor.hct.Hct.fromInt(p).withTone(10.0).toInt()
    val dark = if (wcagContrast(hue, p) >= ON_PRIMARY_MIN) Color(hue) else Color.Black
    return if (wcagContrast(Color.White.toArgb(), p) > wcagContrast(dark.toArgb(), p)) Color.White else dark
}

/** A filled main action's label against its fill: comfortably past AA (4.5:1) for a label. */
private const val ON_PRIMARY_MIN = 7.0

/**
 * [on] when it already reads on [container] at [ON_CONTAINER_MIN] or better; else [on]'s own hue
 * and chroma moved away from the container's tone (lighter on a dark container, darker on a light
 * one) until it does, and plain white / black when even the end of the scale falls short.
 */
internal fun legibleOnContainer(container: Color, on: Color): Color {
    val c = container.toArgb() or 0xFF000000.toInt()
    val o = on.copy(alpha = 1f).toArgb()
    if (wcagContrast(o, c) >= ON_CONTAINER_MIN) return on
    val hct = com.materialkolor.hct.Hct.fromInt(o)
    val lighter = com.materialkolor.hct.Hct.fromInt(c).tone < 50.0
    var tone = hct.tone
    while (if (lighter) tone < 100.0 else tone > 0.0) {
        tone = if (lighter) minOf(100.0, tone + 2.0) else maxOf(0.0, tone - 2.0)
        val t = hct.withTone(tone).toInt()
        if (wcagContrast(t, c) >= ON_CONTAINER_MIN) return Color(t)
    }
    return if (lighter) Color.White else Color.Black
}

/**
 * A dark theme's container as M3 means it: [container] when its HCT tone is at most
 * [DARK_CONTAINER_MAX_TONE], else the same hue and chroma at [DARK_CONTAINER_TONE].
 */
internal fun darkContainer(container: Color): Color {
    val hct = com.materialkolor.hct.Hct.fromInt(container.toArgb() or 0xFF000000.toInt())
    if (hct.tone <= DARK_CONTAINER_MAX_TONE) return container
    return Color(hct.withTone(DARK_CONTAINER_TONE).toInt())
}

private const val DARK_CONTAINER_MAX_TONE = 36.0
private const val DARK_CONTAINER_TONE = 30.0

/** A tonal action's label / glyph against its container: comfortably past AA, like a main action. */
private const val ON_CONTAINER_MIN = 7.0

/**
 * The page's own surface where no breathing field shows through (Living art off, a fixture, a
 * sheet's page): the scheme's `surface`, nothing else. One colour for every always-dark page: a
 * page on surfaceContainer came out warm brown-black next to the neutral surface pages (round 3).
 */
val androidx.compose.material3.ColorScheme.lumoraPage: Color get() = surface

/**
 * The warm page light of Lumora's list pages (Settings, Playlists, Edit rows; the same recipe as
 * Explore addons' / Stremio addons' `rememberAddonsPageBrush`, so going from one to the other never
 * changes the page's colour): with Living art on, the activity's LumenHost page roles' deep base with
 * a soft glow of their mid tone from the top, painted once (a static gradient, nothing per frame);
 * null with Living art off (the scheme's surface then). [top] is the brush's top colour (a bar that
 * collapses over it takes it, so nothing changes colour at its edge).
 */
@androidx.compose.runtime.Immutable
class LumoraPageLight(val brush: androidx.compose.ui.graphics.Brush, val top: Color, val deep: Color)

@Composable
fun rememberLumoraPageLight(): LumoraPageLight? {
    val ctx = LocalContext.current
    val living = remember(ctx) { LumoraPrefs.livingArt(ctx) }
    val roles = remember(ctx, living) { if (living) com.fahadali.lumora.ui.lumen.Lumen.page(ctx) else null }
    return remember(roles) {
        roles?.let { r ->
            val deep = Color(r.deep or OPAQUE_PAGE)
            val top = Color(r.mid).copy(alpha = PAGE_GLOW).compositeOver(deep)
            LumoraPageLight(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to top, PAGE_GLOW_END to deep, 1f to deep),
                top,
                deep,
            )
        }
    }
}

/** [rememberLumoraPageLight]'s brush alone (null: Living art off, the plain surface). */
@Composable
fun rememberLumoraPageBrush(): androidx.compose.ui.graphics.Brush? = rememberLumoraPageLight()?.brush

/** The page light's glow from the top (its mid tone at this strength) and where it has faded (share of the height). */
private const val PAGE_GLOW = 0.38f
private const val PAGE_GLOW_END = 0.55f
private const val OPAQUE_PAGE = -0x1000000 // 0xFF000000

/**
 * Lumora light's page rule, for a page inside an activity's [LumoraTheme]: a page ONE title owns
 * (a show's downloads) wears that title's [palette] (its art accent seeds the scheme, its art.glow
 * is the page's glow). A page of many titles (Coming up, New episodes, History, the Downloads list)
 * now takes the LAST title colour the app showed (`rememberLibraryPalette()`, LibraryPalette: the
 * Library page's last title palette, else its lead row's cached one), so it stays in the colour the
 * user came from instead of falling back to graphite; it never picks the first row's colours on its
 * own. null: the activity's palette (the system one where no title is on show). Living art off: the
 * activity's palette either way. The structure never changes with [palette], so the content keeps
 * its state when the colours arrive (they cross-fade).
 */
@Composable
fun LumoraTitleTheme(palette: ArtPalette?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val living = remember(context) { LumoraPrefs.livingArt(context) }
    val p = palette?.takeIf { living && it.source != ArtPalette.Source.SYSTEM }
    val outerGlow = LocalLumoraGlow.current
    LumoraTheme(seed = p?.let { Color(it.art.accent) }) {
        CompositionLocalProvider(LocalLumoraGlow provides (p?.let { Color(it.art.glow) } ?: outerGlow)) { content() }
    }
}

/**
 * A seed whose HCT hue lies in M3's baseline lavender / One UI periwinkle band ([BASELINE_FROM] to
 * [BASELINE_TO]) leaves it: a blue (up to [BASELINE_SPLIT]: a navy title) goes cobalt, a violet
 * goes violet-magenta. Inside that band material-kolor's tone-80 primary is the stock M3 purple whatever
 * the art (Hadestown's navy stage made Movies read as the baseline scheme, round 2 critics). Every
 * other hue, and grey seeds (chroma under [BASELINE_MIN_CHROMA]: the neutral graphite), stay as they are.
 */
internal fun awayFromBaseline(seed: Color): Color {
    val argb = seed.toArgb()
    val out = awayFromBaselineArgb(argb)
    return if (out == argb) seed else Color(out)
}

/**
 * [awayFromBaseline] on an ARGB colour, for the breathing field's pixels (FieldBitmap): the hue
 * leaves the band at the same tone (so the pixel's luminance, and the text contrast on it, hold).
 * [towardBlue]: the side to leave by (the field's tint decides it once, so a navy field never
 * splits into cobalt and magenta patches); null: by the pixel's own hue, as the theme's seed does.
 */
internal fun awayFromBaselineArgb(argb: Int, towardBlue: Boolean? = null): Int {
    val hct = com.materialkolor.hct.Hct.fromInt(argb)
    val h = hct.hue
    if (hct.chroma < BASELINE_MIN_CHROMA || h < BASELINE_FROM || h >= BASELINE_TO) return argb
    val blue = towardBlue ?: (h < BASELINE_SPLIT)
    val to = if (blue) BASELINE_FROM - 8.0 else BASELINE_TO + 8.0
    return hct.withHue(to).toInt()
}

/**
 * The side a field tinted by [tint] leaves the baseline band by: the side the theme's seed takes for
 * a tint inside the band, else the band edge nearer the tint's hue. Null: no tint, or a grey one.
 */
internal fun baselineExitTowardBlue(tint: Int?): Boolean? {
    tint ?: return null
    val hct = com.materialkolor.hct.Hct.fromInt(tint)
    if (hct.chroma < BASELINE_MIN_CHROMA) return null
    val h = hct.hue
    if (h >= BASELINE_FROM && h < BASELINE_TO) return h < BASELINE_SPLIT
    fun dist(a: Double, b: Double): Double = kotlin.math.abs(a - b).let { minOf(it, 360.0 - it) }
    return dist(h, BASELINE_FROM) <= dist(h, BASELINE_TO)
}

/** A title's seed as the theme takes it: out of M3's baseline purple band, then out of the error red. */
internal fun lumoraSeed(seed: Color): Color = awayFromError(awayFromBaseline(seed))

/**
 * A seed in the error band (HCT hue [ERROR_FROM] to [ERROR_TO]: M3's error is ~25) turns warm:
 * its hue moves to [ERROR_WARM] (copper) and its chroma is held at [ERROR_MAX_CHROMA], so a red
 * title's primary (Refresh, Play) and its selected rows read as a warm accent, never as M3's
 * alarm red (a red avatar's playlist sheet: an #FF5545 Refresh and a brick-red selected row read
 * as delete / error, round 3 critics). Grey seeds and every other hue stay as they are.
 */
internal fun awayFromError(seed: Color): Color {
    val hct = com.materialkolor.hct.Hct.fromInt(seed.toArgb())
    val h = hct.hue
    if (hct.chroma < BASELINE_MIN_CHROMA || h < ERROR_FROM || h >= ERROR_TO) return seed
    return Color(com.materialkolor.hct.Hct.from(ERROR_WARM, minOf(hct.chroma, ERROR_MAX_CHROMA), hct.tone).toInt())
}

private const val ERROR_FROM = 8.0
private const val ERROR_TO = 44.0
private const val ERROR_WARM = 50.0
private const val ERROR_MAX_CHROMA = 40.0

private const val BASELINE_FROM = 262.0
private const val BASELINE_TO = 298.0

/** Pure sRGB blue sits at ~282: up to here a hue is a blue (goes cobalt), past it a violet. */
private const val BASELINE_SPLIT = 288.0
private const val BASELINE_MIN_CHROMA = 12.0

/**
 * Lumora's header face: THE one switch. Display*, headline*, the collapsed bars' titles and the
 * [rowHeader] / [pageTitle] / [wordmark] styles follow it; body, label and title* text stays on
 * Roboto Flex. Swapping faces is this one line (the candidates' sheets: FontsScreenTest).
 */
object LumoraHeaders {
    val FACE = HeaderFace.GOOGLE_SANS_ROUNDED /* THE one switch */

    /**
     * A View paint that measures like [rowHeader] in the app's type scale (the same face, SemiBold,
     * titleLarge's size times [HeaderTuning.scale], the same tracking), for code that fits text to one
     * row-header line before Compose draws it (HomeRowsModel's mood "Because you watched" titles,
     * MoodTitles.becauseOrNull). A fitter measuring with any other paint lets the header cut the
     * phrase. Cheap: the typeface is cached ([LumoraFonts.headerTypeface]).
     */
    fun rowHeaderPaint(context: Context): TextPaint {
        val style = LumoraTypography.rowHeader
        return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                style.fontSize.value,
                context.resources.displayMetrics,
            )
            typeface = LumoraFonts.headerTypeface(context, FACE, 600) ?: LumoraFonts.typeface(600)
            if (style.letterSpacing.isEm) letterSpacing = style.letterSpacing.value
        }
    }
}

/**
 * M3's type scale (sizes, line heights, weights and tracking as Material defines them, the
 * emphasized styles too) on Roboto Flex ([LumoraFonts.family]), with display* and headline* on
 * [LumoraHeaders.FACE]'s family, sized and tracked for that face ([HeaderTuning]) so the M3 sizes
 * still fit the 384dp cover screen.
 */
private val defaultType by lazy { LumoraTypography(LumoraHeaders.FACE) }
private val customTypes = java.util.concurrent.ConcurrentHashMap<String, Typography>()
val LumoraTypography: Typography
    get() = if (LumoraFonts.selected == LumoraFonts.DEFAULT) defaultType
    else customTypes.getOrPut(LumoraFonts.selected) { Typography().withFamily(LumoraFonts.family) }

/**
 * The type scale with [face] as the header face. The app takes [LumoraTypography] (FACE); the
 * comparison sheets (FontsScreenTest) pass each face here, so no face is ever picked by editing.
 */
fun LumoraTypography(face: HeaderFace): Typography {
    val body = Typography().withFamily(LumoraFonts.family)
    if (face == HeaderFace.ROBOTO_FLEX) return body
    val f = LumoraFonts.headerFamily(face)
    val t = HeaderTuning.of(face)
    fun TextStyle.head(weight: FontWeight): TextStyle = copy(
        fontFamily = f,
        fontWeight = weight,
        fontSize = fontSize * t.scale,
        lineHeight = lineHeight * t.scale,
        letterSpacing = t.tracking,
    )
    fun r(s: TextStyle, w: FontWeight) = s.head(w)
    return Typography(
        displayLarge = r(body.displayLarge, FontWeight.SemiBold),
        displayMedium = r(body.displayMedium, FontWeight.SemiBold),
        displaySmall = r(body.displaySmall, FontWeight.SemiBold),
        headlineLarge = r(body.headlineLarge, FontWeight.SemiBold),
        headlineMedium = r(body.headlineMedium, FontWeight.SemiBold),
        headlineSmall = r(body.headlineSmall, FontWeight.SemiBold),
        titleLarge = body.titleLarge,
        titleMedium = body.titleMedium,
        titleSmall = body.titleSmall,
        bodyLarge = body.bodyLarge,
        bodyMedium = body.bodyMedium,
        bodySmall = body.bodySmall,
        labelLarge = body.labelLarge,
        labelMedium = body.labelMedium,
        labelSmall = body.labelSmall,
        displayLargeEmphasized = r(body.displayLargeEmphasized, FontWeight.Bold),
        displayMediumEmphasized = r(body.displayMediumEmphasized, FontWeight.Bold),
        displaySmallEmphasized = r(body.displaySmallEmphasized, FontWeight.Bold),
        headlineLargeEmphasized = r(body.headlineLargeEmphasized, FontWeight.Bold),
        headlineMediumEmphasized = r(body.headlineMediumEmphasized, FontWeight.Bold),
        headlineSmallEmphasized = r(body.headlineSmallEmphasized, FontWeight.Bold),
        titleLargeEmphasized = body.titleLargeEmphasized,
        titleMediumEmphasized = body.titleMediumEmphasized,
        titleSmallEmphasized = body.titleSmallEmphasized,
        bodyLargeEmphasized = body.bodyLargeEmphasized,
        bodyMediumEmphasized = body.bodyMediumEmphasized,
        bodySmallEmphasized = body.bodySmallEmphasized,
        labelLargeEmphasized = body.labelLargeEmphasized,
        labelMediumEmphasized = body.labelMediumEmphasized,
        labelSmallEmphasized = body.labelSmallEmphasized,
    )
}

/**
 * How a header face sits at M3's sizes: [scale] on the size and line height (a wide face is set
 * smaller so "Who's watching?" stays one line at 384dp), [tracking] on display / headline / row
 * headers, [wordmarkTracking] on the tracked caps of the wordmark.
 */
internal class HeaderTuning(val scale: Float, val tracking: TextUnit, val wordmarkTracking: TextUnit) {
    companion object {
        private val bricolage = HeaderTuning(1f, (-0.01).em, 0.28.em)
        private val unbounded = HeaderTuning(0.76f, (-0.02).em, 0.2.em)
        private val syne = HeaderTuning(0.86f, 0.em, 0.24.em)
        private val roboto = HeaderTuning(1f, 0.em, 0.28.em)
        private val googleSansRounded = HeaderTuning(1f, 0.em, 0.26.em)
        fun of(face: HeaderFace): HeaderTuning = when (face) {
            HeaderFace.BRICOLAGE -> bricolage
            HeaderFace.UNBOUNDED -> unbounded
            HeaderFace.SYNE -> syne
            HeaderFace.GOOGLE_SANS_ROUNDED -> googleSansRounded
            HeaderFace.ROBOTO_FLEX -> roboto
        }
    }
}

/** The header face this type scale was built with ([LumoraTypography]); Roboto Flex for any other scale. */
internal val Typography.headerFace: HeaderFace
    get() = LumoraFonts.headerFaceOf(headlineSmall.fontFamily)?.takeIf { it != HeaderFace.ROBOTO_FLEX }
        ?: HeaderFace.ROBOTO_FLEX

/**
 * A row's header (Home, Library, the collapsed bar's title): titleLarge's size on the header face,
 * SemiBold, one line. A contract other packages use: change the numbers, not the name.
 */
val Typography.rowHeader: TextStyle
    get() {
        val face = headerFace
        val t = HeaderTuning.of(face)
        return titleLarge.copy(
            fontFamily = LumoraFonts.headerFamily(face),
            fontWeight = FontWeight.SemiBold,
            fontSize = titleLarge.fontSize * t.scale,
            lineHeight = titleLarge.lineHeight * t.scale,
            letterSpacing = t.tracking,
        )
    }

/** A page's own title (Live TV, the guide): headlineSmall on the header face, SemiBold. A contract. */
val Typography.pageTitle: TextStyle
    get() = headlineSmall.copy(fontFamily = LumoraFonts.headerFamily(headerFace), fontWeight = FontWeight.SemiBold)

/**
 * A sheet's or dialog's own title (ChoiceSheet's "Category", a long-press sheet's title name, "Delete
 * Gold IPTV?"): headlineSmall on the header face, the style FormDialog gives its titles. A contract:
 * every kit sheet and dialog takes it, so a sheet never looks like it came from another kit than the
 * dialog beside it (round 1 critics: sheets on Roboto Flex titleLarge, dialogs on the header face).
 */
val Typography.sheetTitle: TextStyle
    get() = headlineSmall

/**
 * The LUMORA wordmark: 18sp (13sp until 2026-12-25: "slightly small") tracked caps on the header face, SemiBold (the text is written in caps;
 * this style doesn't capitalise). A contract: every LUMORA wordmark takes it (Home's remote, the
 * hero's mark in HeroShowcase, the profile picker, Welcome), so the brand mark is one face app-wide.
 */
val Typography.wordmark: TextStyle
    get() {
        val face = headerFace
        return labelLarge.copy(
            fontFamily = LumoraFonts.headerFamily(face),
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            lineHeight = 22.sp,
            letterSpacing = HeaderTuning.of(face).wordmarkTracking,
        )
    }

private fun Typography.withFamily(f: FontFamily): Typography = each { copy(fontFamily = f) }

/**
 * The scale for a page read from the right (Arabic, Urdu). Titles and synopses mostly stay English there, and an
 * English line laid out right to left loses its order at the ends (".Say my name"): each paragraph now takes its
 * direction from its own first letter, and still stands at the page's side.
 */
private fun Typography.fromTheRight(): Typography =
    each { copy(textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Right) }

private fun Typography.each(on: TextStyle.() -> TextStyle): Typography {
    return Typography(
        displayLarge = displayLarge.on(),
        displayMedium = displayMedium.on(),
        displaySmall = displaySmall.on(),
        headlineLarge = headlineLarge.on(),
        headlineMedium = headlineMedium.on(),
        headlineSmall = headlineSmall.on(),
        titleLarge = titleLarge.on(),
        titleMedium = titleMedium.on(),
        titleSmall = titleSmall.on(),
        bodyLarge = bodyLarge.on(),
        bodyMedium = bodyMedium.on(),
        bodySmall = bodySmall.on(),
        labelLarge = labelLarge.on(),
        labelMedium = labelMedium.on(),
        labelSmall = labelSmall.on(),
        displayLargeEmphasized = displayLargeEmphasized.on(),
        displayMediumEmphasized = displayMediumEmphasized.on(),
        displaySmallEmphasized = displaySmallEmphasized.on(),
        headlineLargeEmphasized = headlineLargeEmphasized.on(),
        headlineMediumEmphasized = headlineMediumEmphasized.on(),
        headlineSmallEmphasized = headlineSmallEmphasized.on(),
        titleLargeEmphasized = titleLargeEmphasized.on(),
        titleMediumEmphasized = titleMediumEmphasized.on(),
        titleSmallEmphasized = titleSmallEmphasized.on(),
        bodyLargeEmphasized = bodyLargeEmphasized.on(),
        bodyMediumEmphasized = bodyMediumEmphasized.on(),
        bodySmallEmphasized = bodySmallEmphasized.on(),
        labelLargeEmphasized = labelLargeEmphasized.on(),
        labelMediumEmphasized = labelMediumEmphasized.on(),
        labelSmallEmphasized = labelSmallEmphasized.on(),
    )
}

/** The app's own night mode (AppCompat's, which can differ from the system's). */
@Composable
fun isNight(): Boolean =
    (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}

/**
 * WCAG contrast of two opaque ARGB colours (what ColorUtils.calculateContrast gives for opaque
 * pairs), in plain Kotlin so the theme's legibility fixes run in JVM unit tests too.
 */
internal fun wcagContrast(a: Int, b: Int): Double {
    fun ch(c: Int): Double { val s = c / 255.0; return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
    fun lum(x: Int) = 0.2126 * ch(x shr 16 and 0xFF) + 0.7152 * ch(x shr 8 and 0xFF) + 0.0722 * ch(x and 0xFF)
    val x = lum(a); val y = lum(b)
    return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
}
