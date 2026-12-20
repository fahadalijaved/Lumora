@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.DownloadText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/*
 * Downloads' shared pieces (W6-DLVISIBLE, docs/M3E_MIGRATION.md "Shared kit" and "Shell": the
 * download pill): the shell's pill, Library's Downloads section and the Downloads page show a
 * download the same way. Its button in a progress ring, the pill's lead (the glyph in the same
 * wavy ring), the failed row's clear action, the row's picture, its words, and the one rule for how
 * often the numbers move ([LumoraDownloadTicks]).
 */

/**
 * The ring round a download's button (Library's rows, the Downloads page): the button inside, its
 * stroke, its wavelength and the gap to the button. The shell rings' stroke, wavelength and wave
 * depth ([LumoraDownloadIndicatorDefaults]), so one download has one look wherever it shows (round 2
 * critics: M3E's default 4dp ring dipped ~6dp into a 4dp gap and its troughs touched the button).
 * The gap is the wave's depth plus [LumoraDownloadIndicatorDefaults.FaceGap]: no trough ever reaches
 * the button.
 *
 * The button is M3's small tonal icon button ([Button], 40dp) with or without the ring, and the ring's
 * box ([Size]) is the SLOT of every download row's button: a finished row's Play is a ring-less
 * [LumoraDownloadRing] in the same slot (round 2 critics, Library: a paused row's 36dp button in a
 * 52dp ring sat ~6dp left of the finished rows' bare 40dp Play, and its circle read smaller).
 */
object LumoraDownloadRingDefaults {
    /** The button, ring or not: M3's small icon button, as the rows' other actions. */
    val Button: Dp = 40.dp
    val Stroke: Dp = LumoraDownloadIndicatorDefaults.Stroke
    val Wavelength: Dp = LumoraDownloadIndicatorDefaults.Wavelength
    val Gap: Dp = LumoraDownloadIndicatorDefaults.WaveDepth + LumoraDownloadIndicatorDefaults.FaceGap

    /** The ring's box round the [Button], and the slot a download row's button takes, ring or not. */
    val Size: Dp = Button + (Stroke + Gap) * 2
}

/** The rows' ring's wave while it moves: the shell's depth at the ring's size (worked out once). */
private val RingWave: (Float) -> Float = lumoraDownloadWave(LumoraDownloadRingDefaults.Size)

/** The same depth for the turning wave (no total known), whose amplitude is one number. */
private val RingWaveScale: Float = lumoraDownloadWaveScale(LumoraDownloadRingDefaults.Size)

/**
 * A download's button (pause / resume / retry / Download now / play) as a tonal circle, inside a
 * ring filled to how far it is while it is on its way or paused ([ring]). The wave means activity
 * (M3E): [moving] the ring is wavy; paused or queued it lies flat and still. [progress] null: the
 * total isn't known, so no fake percent: a running one's ring turns (the indeterminate wave), a
 * still one shows only its track. [error]: the button in the error container (a failed one).
 * [ring] false: the same button in the same slot ([LumoraDownloadRingDefaults.Size]) with no ring
 * (a finished row's Play, a failed one's Retry), so a column of rows' buttons lines up.
 */
@Composable
fun LumoraDownloadRing(
    progress: Float?,
    moving: Boolean,
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ring: Boolean = true,
    error: Boolean = false,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.size(LumoraDownloadRingDefaults.Size), contentAlignment = Alignment.Center) {
        if (ring) {
            val stroke = with(LocalDensity.current) {
                remember(this) { Stroke(width = LumoraDownloadRingDefaults.Stroke.toPx(), cap = StrokeCap.Round) }
            }
            val wavelength = LumoraDownloadRingDefaults.Wavelength
            if (progress == null && moving) {
                // Unknown total, bytes arriving: the turning wave, never a made-up percent.
                CircularWavyProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    stroke = stroke,
                    trackStroke = stroke,
                    amplitude = RingWaveScale,
                    wavelength = wavelength,
                    waveSpeed = wavelength,
                )
            } else {
                val p by animateFloatAsState((progress ?: 0f).coerceIn(0f, 1f), MaterialTheme.motionScheme.slowEffectsSpec(), label = "dlRing")
                CircularWavyProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxSize(),
                    stroke = stroke,
                    trackStroke = stroke,
                    // Paused / queued: flat (no wave) and still; moving: the shell rings' wave.
                    amplitude = if (moving) RingWave else FlatAmplitude,
                    wavelength = wavelength,
                    waveSpeed = if (moving) wavelength else 0.dp,
                )
            }
        }
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(LumoraDownloadRingDefaults.Button),
            colors = if (error) {
                IconButtonDefaults.filledTonalIconButtonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer)
            } else {
                IconButtonDefaults.filledTonalIconButtonColors()
            },
        ) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
        }
    }
}

/** A still ring: no wave. */
private val FlatAmplitude: (Float) -> Float = { 0f }

/**
 * A download's glyph in a small ring, for a face that is already a button (the title page's
 * Download action in its connected group): [LumoraDownloadRing]'s language without a button of its
 * own. [progress] the fraction, null with no total known (a [moving] one's ring turns, a still one
 * shows only its track); wavy while [moving], flat and still when queued or paused. The track is
 * the content colour at [GLYPH_TRACK_ALPHA] (the indicator's default track is secondaryContainer, the
 * tonal button's own fill: only a floating arc showed, like a stuck spinner).
 */
@Composable
fun LumoraDownloadGlyphRing(
    progress: Float?,
    moving: Boolean,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = LocalContentColor.current.copy(alpha = GLYPH_TRACK_ALPHA),
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val scale = size / GLYPH_RING_REFERENCE
        val stroke = with(LocalDensity.current) {
            remember(this, size) { Stroke(width = (LumoraDownloadRingDefaults.Stroke * scale).coerceAtLeast(2.5.dp).toPx(), cap = StrokeCap.Round) }
        }
        val wavelength = WavyProgressIndicatorDefaults.CircularWavelength * scale
        val gap = WavyProgressIndicatorDefaults.CircularIndicatorTrackGapSize * scale
        if (progress == null && moving) {
            CircularWavyProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = color,
                trackColor = trackColor,
                stroke = stroke,
                trackStroke = stroke,
                gapSize = gap,
                wavelength = wavelength,
                waveSpeed = wavelength,
            )
        } else {
            val p by animateFloatAsState((progress ?: 0f).coerceIn(0f, 1f), MaterialTheme.motionScheme.slowEffectsSpec(), label = "dlGlyphRing")
            CircularWavyProgressIndicator(
                progress = { p },
                modifier = Modifier.fillMaxSize(),
                color = color,
                trackColor = trackColor,
                stroke = stroke,
                trackStroke = stroke,
                gapSize = gap,
                amplitude = if (moving) WavyProgressIndicatorDefaults.indicatorAmplitude else FlatAmplitude,
                wavelength = wavelength,
                waveSpeed = if (moving) wavelength else 0.dp,
            )
        }
        Icon(icon, contentDescription = null, modifier = Modifier.size(size * GLYPH_SHARE))
    }
}

/**
 * The ring size a glyph ring's stroke, wavelength and gap are scaled from (the rows' ring's box before
 * its button grew to 40dp: the glyph ring keeps its proportions).
 */
private val GLYPH_RING_REFERENCE = 52.dp

/** The glyph ring's track: the content colour at this alpha, visible on any tonal fill. */
private const val GLYPH_TRACK_ALPHA = 0.24f
/** The glyph inside a glyph ring, as a share of the ring (16dp in 28dp). */
private const val GLYPH_SHARE = 0.57f

/**
 * The shell's download rings (the pill's lead and the profile's ring round the strip's avatar and the
 * profile FAB): one stroke, one wavelength, one wave depth, so one download has one look wherever it
 * shows (round 1 critics: the profile's ring was M3E's default, 4dp and deeper, a second look).
 */
object LumoraDownloadIndicatorDefaults {
    /** The pill's lead. */
    val Size: Dp = 32.dp
    val Stroke: Dp = 3.dp
    val Wavelength: Dp = 10.dp
    val Glyph: Dp = 16.dp

    /**
     * How far the wave swings in from the ring at its fullest, the same on every ring: M3E's circular
     * wave dips to 75% of the ring's radius ([WAVE_DIP], the indicator's star; material3
     * 1.5.0-beta01), so at the lead's 32dp about 3.6dp. A bigger ring gets a gentler amplitude
     * ([lumoraDownloadWave]), never a deeper wave.
     */
    val WaveDepth: Dp = (Size - Stroke) / 2 * WAVE_DIP

    /** The air between a ring's deepest trough and the face inside it. */
    val FaceGap: Dp = 1.5.dp

    /**
     * How far a face inside a profile ring is inset from the ring's box on every side while the ring
     * shows: the stroke, the wave's depth and [FaceGap], so no trough ever reaches the face (round 1
     * critics: the avatar's 9-sided cookie ran into the troughs with 5dp of room).
     */
    val RingRoom: Dp = Stroke + WaveDepth + FaceGap
}

/** M3E's circular wave at full amplitude dips this share of the ring's radius (to the stroke's middle). */
private const val WAVE_DIP = 0.25f

/**
 * The amplitude for a download ring drawn in a [box]: M3E's own (flat near the start and the end)
 * scaled so the wave is [LumoraDownloadIndicatorDefaults.WaveDepth] deep whatever the box. Worked
 * out once per box (a constant target: the indicator animates its amplitude only when that changes).
 */
private fun lumoraDownloadWave(box: Dp): (Float) -> Float {
    val k = lumoraDownloadWaveScale(box)
    return { p -> WavyProgressIndicatorDefaults.indicatorAmplitude(p) * k }
}

/**
 * The share of M3E's full amplitude that makes a ring drawn in a [box] (with the shell's stroke)
 * [LumoraDownloadIndicatorDefaults.WaveDepth] deep: never more than M3E's own (1).
 */
private fun lumoraDownloadWaveScale(box: Dp): Float {
    val full = (box - LumoraDownloadIndicatorDefaults.Stroke) / 2 * WAVE_DIP
    return if (full > 0.dp) (LumoraDownloadIndicatorDefaults.WaveDepth / full).coerceIn(0f, 1f) else 1f
}

/**
 * The wave every shell ring draws: M3E's wavy progress ring at [fraction] with the lead's stroke,
 * wavelength and depth ([LumoraDownloadIndicatorDefaults]), [color] on [track]. It holds still (no
 * travel, waveSpeed 0): the pill and the profile's ring can sit on screen for a whole download, so
 * nothing runs on its own between two updates; it moves only when the percent does.
 */
@Composable
private fun DownloadWave(fraction: Float, color: Color, track: Color, box: Dp, modifier: Modifier) {
    val density = LocalDensity.current
    val stroke = remember(density) { with(density) { Stroke(width = LumoraDownloadIndicatorDefaults.Stroke.toPx(), cap = StrokeCap.Round) } }
    val amplitude = remember(box) { lumoraDownloadWave(box) }
    val p by animateFloatAsState(fraction.coerceIn(0f, 1f), MaterialTheme.motionScheme.slowEffectsSpec(), label = "dlWave")
    CircularWavyProgressIndicator(
        progress = { p },
        modifier = modifier,
        color = color,
        trackColor = track,
        stroke = stroke,
        trackStroke = stroke,
        amplitude = amplitude,
        wavelength = LumoraDownloadIndicatorDefaults.Wavelength,
        waveSpeed = 0.dp,
    )
}

/**
 * The shell pill's lead: the download glyph inside M3E's wavy progress ring filled to [fraction],
 * the same wave as the profile's ring on the strip and the FAB ([LumoraDownloadProfileRing]) and the
 * language of a download's ring in Library and on the Downloads page ([LumoraDownloadRing]): one
 * download, one look (round 1 critics: a determinate LoadingIndicator read as a status dot, and
 * LoadingIndicator is for short waits). The wave holds still ([DownloadWave]). With no total
 * known: the glyph in the bare track, never a made-up percent and never an endless spinner on the
 * shell. [color]: the ring; [glyph]: the pill's ink; [track]: the ring's track, visible on the
 * pill's tonal container (the default track colour is that container).
 */
@Composable
fun LumoraDownloadIndicator(
    fraction: Float?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    glyph: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    track: Color = glyph.copy(alpha = TRACK_ALPHA),
) {
    val density = LocalDensity.current
    val stroke = remember(density) { with(density) { Stroke(width = LumoraDownloadIndicatorDefaults.Stroke.toPx(), cap = StrokeCap.Round) } }
    Box(modifier.size(LumoraDownloadIndicatorDefaults.Size), contentAlignment = Alignment.Center) {
        if (fraction == null) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(track, radius = (size.minDimension - stroke.width) / 2f, style = stroke)
            }
        } else {
            DownloadWave(fraction, color, track, LumoraDownloadIndicatorDefaults.Size, Modifier.fillMaxSize())
        }
        Icon(LumoraIcons.download, contentDescription = null, tint = glyph, modifier = Modifier.size(LumoraDownloadIndicatorDefaults.Glyph))
    }
}

/** The shell rings' track: their ink, faint (24%). */
private const val TRACK_ALPHA = 0.24f

/**
 * The profile's download ring (the top strip's avatar or its last action, the profile FAB): the
 * pill lead's wave ([DownloadWave]: its stroke, wavelength and depth, still) round a face, while
 * [fraction] is not null (this profile's running downloads where nothing else on the page says
 * them: DownloadPillRules.profileRing). It fades in and out on the motion scheme's fast effects
 * spec, keeping its last percent while it fades. The face inside keeps
 * [LumoraDownloadIndicatorDefaults.RingRoom] from the ring's box while it shows. [box]: the size the
 * ring is drawn at at rest (its wave's amplitude is worked out for it once, never per frame of a
 * resize: the strip's fold). [track]: the ink of what is around it (white on the dark shell), 24%.
 */
@Composable
fun LumoraDownloadProfileRing(
    fraction: Float?,
    box: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = TRACK_ALPHA),
) {
    val last = remember { floatArrayOf(0f) }
    fraction?.let { last[0] = it }
    AnimatedVisibility(
        visible = fraction != null,
        modifier = modifier,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        DownloadWave(fraction ?: last[0], color, track, box, Modifier.fillMaxSize())
    }
}

/**
 * A failed download's clear action, in words: Retry ([chooseSource] false: the network, no peers,
 * a full phone, any IPTV failure) or Choose another source (a Stremio link that expired, an error
 * clip, a file gone). A small tonal M3E button with its glyph (48dp touch target).
 */
@Composable
fun LumoraDownloadFailedAction(chooseSource: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        modifier = modifier.height(36.dp),
    ) {
        Icon(if (chooseSource) Icons.Rounded.SwapHoriz else Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (chooseSource) R.string.dlv_choose_another else R.string.download_retry), maxLines = 1)
    }
}

/**
 * A download's picture in a row: a 2:3 poster ([wide] false, 44 x 66) or a 16:9 still ([wide]
 * true, 96 x 54), the kit's poster / wide shape. Lumora light: [lumoraGlow] BEFORE the clip, in
 * the title's colour ([glowKey]; its [poster] read from Coil's cache the first time it lights up),
 * lit while the row ([interaction]) is pressed or focused; the small halo (it sits in a card).
 * No picture: the title's own gradient ([lumoraTitleBrush]). [dim]: a failed one.
 */
@Composable
fun LumoraDownloadArt(
    url: String?,
    name: String,
    wide: Boolean,
    modifier: Modifier = Modifier,
    interaction: InteractionSource? = null,
    glowKey: String? = null,
    poster: String? = null,
    dim: Boolean = false,
) {
    val w = if (wide) 96.dp else 44.dp
    val h = if (wide) 54.dp else 66.dp
    val density = LocalDensity.current
    val u = url?.takeIf { it.isNotBlank() }
    val art = rememberArt(u, with(density) { w.roundToPx() }, with(density) { h.roundToPx() })
    val shape = if (wide) LumoraTileDefaults.WideShape else LumoraTileDefaults.PosterShape
    Box(
        modifier
            .size(w, h)
            .lumoraGlow(shape, interaction, key = glowKey, poster = poster?.takeIf { it.isNotBlank() }, halo = LumoraGlowDefaults.HaloSmall)
            .clip(shape)
            .then(if (dim) Modifier.graphicsLayer { alpha = FAILED_DIM } else Modifier)
            .then(if (u == null) Modifier.background(lumoraTitleBrush(name)) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)),
    ) {
        if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** A failed download's picture is dimmed to this. */
private const val FAILED_DIM = 0.45f

/**
 * A download in words, the same on the pill, in Library and on the Downloads page. Pure enough
 * (a Context for the strings and the sizes).
 */
object LumoraDownloadText {
    /** "5.2 MB/s"; null while nothing is measured yet (just started, or stalled). */
    fun speed(context: Context, bytesPerSecond: Long?): String? =
        bytesPerSecond?.takeIf { it > 0 }?.let { context.getString(R.string.dlv_speed, Formatter.formatShortFileSize(context, it)) }

    /** "0.3%" while small (a 24 GB file moves slowly), whole numbers after (never one ahead of what arrived). */
    fun percent(fraction: Float): String {
        // A hair over the float's error: 0.41f * 100 is 40.999998, which is 41%.
        val p = fraction.coerceIn(0f, 1f) * 100f + 0.0005f
        return if (p < 10f) String.format(java.util.Locale.getDefault(), "%.1f%%", kotlin.math.floor(p * 10f) / 10f) else "${p.toInt()}%"
    }

    /**
     * A running download's line. [sizes] (the Downloads page): "1.2 GB of 24 GB · 5% · 5.2 MB/s";
     * else (Library): "41% · 3.2 MB/s". With no total known: what has arrived and the speed
     * ("1.2 GB · 3.2 MB/s"), no fake percent. Parts joined by [sep].
     */
    fun progressLine(context: Context, item: DownloadItem, bytesPerSecond: Long?, sizes: Boolean, sep: String = SEP): String {
        fun size(v: Long) = Formatter.formatShortFileSize(context, v.coerceAtLeast(0))
        val parts = ArrayList<String>(3)
        if (item.total > 0) {
            if (sizes) parts += context.getString(R.string.download_of, size(item.done), size(item.total))
            parts += percent(item.progress)
        } else {
            parts += size(item.done)
        }
        speed(context, bytesPerSecond)?.let { parts += it }
        return parts.joinToString(sep)
    }

    /**
     * Why it failed, short: [DownloadText.reason] without its "· tap to …" tail (the row has a
     * clear button for that now).
     */
    fun shortReason(context: Context, item: DownloadItem): String =
        DownloadText.reason(context, item).substringBefore(" · ").trim()

    /** [parts] that say something, joined by [sep]; null when none does. */
    fun join(sep: String, vararg parts: String?): String? =
        parts.filterNot { it.isNullOrBlank() }.joinToString(sep).ifEmpty { null }

    const val SEP = " · "

    /**
     * The Downloads page's rows' separator: the dot is held to what FOLLOWS it (no-break spaces
     * after it), so a line that has to wrap breaks before the dot and never leaves one hanging at
     * the end of a line ("820 MB of 2.0 GB · 41% ·" over "3.4 MB/s" on the cover screen).
     */
    const val ROW_SEP = "  \u00B7\u00A0\u00A0"
}

/**
 * How often download numbers move on screen (W6-DLVISIBLE): a running download reports many times a
 * second, the pages need at most [PERIOD_MS]. [sampled] lets a value through at once when its
 * [structure] changed (a download added, gone, started, paused, failed, finished: never held
 * back), and otherwise at most once per period, the latest one (progress and speed). The value
 * last held back is never lost: it goes out when the period ends. Collect it on one thread (the
 * main one): its state is not shared across threads.
 */
object LumoraDownloadTicks {
    /** Pill and Library: about two updates a second. */
    const val PERIOD_MS = 500L

    fun <T> sampled(source: Flow<T>, periodMs: Long = PERIOD_MS, structure: (T) -> Any?): Flow<T> = channelFlow {
        var last: Any? = Unset
        var held: Any? = Unset
        var cooldown: Job? = null
        fun cool() {
            cooldown = launch {
                while (true) {
                    delay(periodMs)
                    val h = held
                    if (h === Unset) break
                    held = Unset
                    @Suppress("UNCHECKED_CAST")
                    val v = h as T
                    last = structure(v)
                    send(v)
                }
                cooldown = null
            }
        }
        source.collect { v ->
            val s = structure(v)
            if (cooldown == null || s != last) {
                // A first value, or a change of state: now, and the period starts again.
                cooldown?.cancel()
                held = Unset
                last = s
                send(v)
                cool()
            } else {
                held = v
            }
        }
        // The source ended (a test's list): what was held back still goes out.
        cooldown?.join()
    }

    private object Unset
}
