@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R

/**
 * What [LumoraSeekSlider] shows: the playback position, how far the stream is buffered, the length,
 * and marks (intro / credits, as fractions of the length: SeekMarkMath.marks gives them).
 *
 * The player writes it from its ticker ([update], every 500 ms): plain number writes, nothing is
 * allocated and nothing recomposes (the track is redrawn, the thumb is laid out again). While the
 * finger is on the bar ([scrubbing]) the position updates do not move the thumb.
 */
@Stable
class LumoraSeekState {
    internal val slider = SliderState(0f, 0, 0f..1f)

    /** The length (ms); 0 or less: no timeline (live TV, not known yet). */
    var durationMs by mutableLongStateOf(0L)
        private set

    var positionMs by mutableLongStateOf(0L)
        private set

    var bufferedMs by mutableLongStateOf(0L)
        private set

    /** Whether there is a timeline to seek in (a length). Changes only when that flips. */
    var hasTimeline by mutableStateOf(false)
        private set

    /** True while a finger drags (or presses) the bar. */
    var scrubbing by mutableStateOf(false)
        internal set

    /** Where the thumb is (ms): the drag's spot while [scrubbing], else the position. */
    val thumbMs: Long get() = (slider.value * durationMs.coerceAtLeast(0L)).toLong()

    internal var marks: FloatArray by mutableStateOf(NoMarks)
        private set

    /** Where the film's chapters start, as fractions: the track is cut there. */
    internal var cuts: List<Float> by mutableStateOf(emptyList())
        private set

    fun setChapters(fractions: List<Float>) {
        if (cuts != fractions) cuts = fractions
    }

    /** The player's tick. Allocation-free. */
    fun update(positionMs: Long, bufferedMs: Long, durationMs: Long) {
        this.durationMs = durationMs
        this.positionMs = positionMs
        this.bufferedMs = bufferedMs
        val timeline = durationMs > 0
        if (hasTimeline != timeline) hasTimeline = timeline
        if (!scrubbing) slider.value = fractionOf(positionMs)
    }

    /** The marks, as fractions of the length (0..1). Replaced only when they change. */
    fun setMarks(fractions: List<Float>) {
        val now = marks
        if (now.size == fractions.size && fractions.indices.all { now[it] == fractions[it] }) return
        marks = if (fractions.isEmpty()) NoMarks else FloatArray(fractions.size) { fractions[it].coerceIn(0f, 1f) }
    }

    internal fun fractionOf(ms: Long): Float {
        val d = durationMs
        return if (d > 0) (ms.toFloat() / d).coerceIn(0f, 1f) else 0f
    }

    private companion object {
        val NoMarks = FloatArray(0)
    }
}

/**
 * Where things may float over the bar's handle while a finger drags it (the kit's time label here,
 * the player's ScrubBubble): clear of the grown handle AND of the fingertip on it. Round 4 critics:
 * a bubble 18dp over the bar's centre sat 2dp from the 32dp handle's top, under the finger.
 */
object LumoraSeekSliderDefaults {
    /** The handle's height while scrubbing (it is centred on the bar). */
    val ScrubThumbHeight: Dp = 32.dp

    /** From the grown handle's top to the bottom of anything floated over it. */
    val ScrubClearance: Dp = 16.dp

    /** From the bar's centre to the bottom of anything floated over the handle: half the handle, then the clearance. */
    val ScrubFloatGap: Dp = ScrubThumbHeight / 2 + ScrubClearance
}

/** A [LumoraSeekState] for this composition (the player keeps one per screen). */
@Composable
fun rememberLumoraSeekState(): LumoraSeekState = remember { LumoraSeekState() }

/**
 * THE seek bar: the player's, the tabletop deck's and the Cast remote's (pages use the kit, no
 * private copies). An M3E Slider with Lumora's track: played in the scheme's primary, buffered in
 * white 45%, the rest white 20%, marks as dots on the part still to come; the M3E handle in primary with a gap around it.
 *
 * - Always 48dp tall (the touch height), as wide as it is given: never fills an AT_MOST parent
 *   (SeekMarks stretched the player's seek row to the whole screen, 2026-10-26).
 * - Seeks ONLY when the finger lifts: [onSeek] with the spot (ms). [onScrub] follows the drag (ms),
 *   for a time bubble; [LumoraSeekState.scrubbing] says when one is under way.
 * - Key / D-pad Left and Right seek at once by [stepMs] (the remote rule: a key press seeks itself,
 *   the bar would only seek on a finger lift). Left goes back (forward in right-to-left).
 * - With [enabled] false it is at 40% and takes no input.
 * - Without a timeline it takes no input and shows a deliberate state, never a stub thumb on an
 *   empty track (round 1 critics): no handle, one whole quiet track (the length is not known yet);
 *   with [live] the whole track is lit in primary and a LIVE pill sits at its end (the live edge).
 * - While a finger is on it the handle grows (M3E's pressed handle), lights with the
 *   page's glow (Lumora light) and the track thickens; [timeLabel]: the time you would jump to
 *   rides above the handle in an M3 value-indicator pill (inverse surface). On by default for hosts
 *   that don't follow the drag themselves (no [onScrub]: the tabletop deck, the Cast remote); the
 *   player passes [onScrub] for its own ScrubBubble (time, jump, frame), so it shows that one only.
 */
@Composable
fun LumoraSeekSlider(
    state: LumoraSeekState,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onScrub: ((Long) -> Unit)? = null,
    stepMs: Long = 10_000L,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    timeLabel: Boolean = onScrub == null,
    /** A stream with no timeline is live: the whole track lit, LIVE at its end (see above). */
    live: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val timeline = state.hasTimeline
    val active = enabled && timeline
    val liveEdge = live && !timeline
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val step by rememberUpdatedState(stepMs)
    val label = stringResource(R.string.kit_seek_bar)

    val played = cs.primary
    val rest = remember(cs.surface, cs.onSurface) { seekRest(cs.surface, cs.onSurface) }
    val colors = SliderDefaults.colors(
        thumbColor = played,
        activeTrackColor = played,
        inactiveTrackColor = rest.track,
        disabledThumbColor = played,
        disabledActiveTrackColor = played,
        disabledInactiveTrackColor = rest.track,
    )

    if (liveEdge) {
        // The pill over the track's end; the caller's modifier goes on the whole (it is the bar).
        Box(modifier.fillMaxWidth().height(TouchHeight), contentAlignment = Alignment.CenterEnd) {
            SeekSliderBody(state, Modifier, enabled, timeline, active, true, rtl, seek, scrub, step, label, played, rest, colors, interactionSource, timeLabel)
            LivePill()
        }
    } else {
        SeekSliderBody(state, modifier, enabled, timeline, active, false, rtl, seek, scrub, step, label, played, rest, colors, interactionSource, timeLabel)
    }
}

@Composable
private fun SeekSliderBody(
    state: LumoraSeekState,
    modifier: Modifier,
    enabled: Boolean,
    timeline: Boolean,
    active: Boolean,
    liveEdge: Boolean,
    rtl: Boolean,
    seek: (Long) -> Unit,
    scrub: ((Long) -> Unit)?,
    step: Long,
    label: String,
    played: Color,
    rest: SeekRest,
    colors: androidx.compose.material3.SliderColors,
    interactionSource: MutableInteractionSource,
    timeLabel: Boolean,
) {
    Slider(
        state = state.slider,
        onValueChange = { f ->
            state.scrubbing = true
            state.slider.value = f
            scrub?.invoke(state.thumbMs)
        },
        modifier = modifier
            .fillMaxWidth()
            .height(TouchHeight)
            // Dimmed only when switched off: a missing timeline has its own look (below).
            .alpha(if (enabled || !timeline) 1f else DisabledAlpha)
            .semantics { contentDescription = label }
            .onPreviewKeyEvent { e ->
                val left = e.key == Key.DirectionLeft
                if (!left && e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                if (!active) return@onPreviewKeyEvent false
                // Both halves are ours: the Slider's own key-up would report a finished change.
                if (e.type == KeyEventType.KeyDown) {
                    val back = left != rtl
                    val d = state.durationMs
                    // From the thumb (moved by the last press already), so held or quick presses add up.
                    val target = (state.thumbMs + if (back) -step else step).coerceIn(0L, d)
                    state.slider.value = state.fractionOf(target)
                    seek(target)
                }
                true
            },
        enabled = active,
        onValueChangeFinished = {
            state.scrubbing = false
            seek(state.thumbMs)
        },
        colors = colors,
        interactionSource = interactionSource,
        // No timeline: no handle (an empty slot of the same size keeps the track's geometry).
        thumb = {
            if (timeline) ScrubThumb(state, played, timeLabel) else Spacer(Modifier.size(ThumbSize.width, ThumbScrubHeight))
        },
        track = { s ->
            // Thicker while a finger is on it (with the thumb's change: a scrub shows in a still).
            val trackHeight by animateDpAsState(
                if (state.scrubbing) TrackScrubHeight else TrackHeight,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "seekTrack",
            )
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .drawWithCache {
                        val r = size.height / 2f
                        val whole = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
                        val pill = chapterCuts(state.cuts, size.width, ChapterCut.toPx(), ChapterLeast.toPx()).let { cuts ->
                            if (cuts.isEmpty()) return@let whole
                            val gaps = Path().apply { cuts.forEach { addRect(Rect(it, 0f, it + ChapterCut.toPx(), size.height)) } }
                            Path.combine(PathOperation.Difference, whole, gaps)
                        }
                        val gap = ThumbGap.toPx()
                        val inner = CornerRadius(InnerCorner.toPx())
                        val dot = MarkRadius.toPx()
                        onDrawBehind {
                            if (!state.hasTimeline) {
                                // One whole track: lit at the live edge, else quiet (the length is not known yet).
                                drawRoundRect(if (liveEdge) played else rest.track, Offset.Zero, size, CornerRadius(r))
                                return@onDrawBehind
                            }
                            // Read here, in the draw phase: a tick redraws the track, nothing recomposes.
                            val f = s.coercedValueAsFraction
                            val buffered = state.fractionOf(state.bufferedMs)
                            val marks = state.marks
                            if (rtl) {
                                scale(scaleX = -1f, scaleY = 1f) {
                                    clipPath(pill) { drawTrack(f, buffered, marks, gap, inner, dot, played, rest) }
                                }
                            } else {
                                clipPath(pill) { drawTrack(f, buffered, marks, gap, inner, dot, played, rest) }
                            }
                        }
                    },
            )
        },
    )
}

/**
 * The handle: the M3E bar in primary, in a fixed slot (the track's geometry never moves). While
 * scrubbing it grows to 32dp, with the page's glow; [timeLabel] adds the time
 * above it (a zero-size layout, so it never widens the slot).
 */
@Composable
private fun ScrubThumb(state: LumoraSeekState, color: Color, timeLabel: Boolean) {
    val on = state.scrubbing
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val w by animateDpAsState(if (on) ThumbScrubWidth else ThumbSize.width, spec, label = "thumbW")
    val h by animateDpAsState(if (on) ThumbScrubHeight else ThumbSize.height, spec, label = "thumbH")
    Box(Modifier.size(ThumbSize.width, ThumbScrubHeight), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(w, h)
                .lumoraGlow(ThumbShape, selected = on, halo = LumoraGlowDefaults.HaloSmall, rim = false)
                .background(color, ThumbShape),
        )
        if (timeLabel && on) {
            val cs = MaterialTheme.colorScheme
            val gap = TimeLabelGap
            // M3's slider value indicator: an inverse-surface pill over the handle, tabular figures
            // so the label doesn't shimmer as the digits change.
            Text(
                formatScrub(state.thumbMs),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = cs.inverseOnSurface,
                maxLines = 1,
                modifier = Modifier
                    .layout { m, _ ->
                        val p = m.measure(Constraints())
                        // Placed from the grown handle's top (this slot is the handle's height, centred
                        // on the bar), kept clear of it and of the finger on it.
                        layout(0, 0) { p.place(-p.width / 2, -(ThumbScrubHeight / 2 + gap).roundToPx() - p.height) }
                    }
                    .background(cs.inverseSurface, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** LIVE at the track's end: the player's live badge language (primary, a dot before the word). */
@Composable
private fun LivePill() {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        Modifier
            .background(cs.primary, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(cs.onPrimary, CircleShape))
        Spacer(Modifier.size(6.dp))
        Text(stringResource(R.string.live), style = MaterialTheme.typography.labelMedium, color = cs.onPrimary, maxLines = 1)
    }
}

/** h:mm:ss or m:ss. */
private fun formatScrub(ms: Long): String {
    val t = (ms.coerceAtLeast(0L) / 1000L)
    val h = t / 3600
    val m = (t % 3600) / 60
    val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/**
 * The three parts of the track and the marks, left to right; the thumb's gap is left empty.
 *
 * - The played part is solid up to the buffered end; past it (a drag ahead of what is loaded) it is
 *   [UnbufferedPlayedAlpha] of the colour, so the buffered end stays readable while scrubbing (the
 *   buffered segment vanished under the drag, round 2 critics).
 * - Marks (intro / credits) are drawn on the part still to come only: dots on the played pill read as
 *   a glitch ("••" at the start of the bar, round 2 critics), and a mark already passed tells nothing.
 *
 * Internal (TV wave 1): the TV player's bar (src/tv) draws THIS track rather than a private copy
 * (docs/M3E_MIGRATION.md "Shared kit": no private copies). A TV contract: keep the signature.
 */
internal fun DrawScope.drawTrack(
    f: Float,
    buffered: Float,
    marks: FloatArray,
    gap: Float,
    inner: CornerRadius,
    dot: Float,
    played: Color,
    rest: SeekRest,
) {
    val w = size.width
    val h = size.height
    val x = f * w
    val playedEnd = x - gap
    val restStart = x + gap
    val bufferedEnd = buffered * w
    if (playedEnd > 0f) {
        // A short piece past the buffered end stays solid: a sliver at half strength next to the
        // handle read as a second thumb (round 4 critics).
        if (bufferedEnd > 0f && bufferedEnd < playedEnd - MinUnbufferedPiece.toPx()) {
            drawRoundRect(played, Offset.Zero, Size(bufferedEnd, h), inner)
            drawRoundRect(played.copy(alpha = played.alpha * UnbufferedPlayedAlpha), Offset(bufferedEnd, 0f), Size(playedEnd - bufferedEnd, h), inner)
        } else {
            drawRoundRect(played, Offset.Zero, Size(playedEnd, h), inner)
        }
    }
    if (restStart < w) {
        drawRoundRect(rest.track, Offset(restStart, 0f), Size(w - restStart, h), inner)
        if (bufferedEnd > restStart) drawRoundRect(rest.buffered, Offset(restStart, 0f), Size(bufferedEnd - restStart, h), inner)
    }
    val cy = h / 2f
    for (m in marks) {
        val mx = m * w
        // Only ahead of the handle and clear of its gap.
        if (mx < restStart + dot * 2f) continue
        drawCircle(rest.mark, dot, Offset(mx.coerceIn(dot, w - dot), cy))
    }
}

/** Where the track is cut (px, each cut's left edge): chapters whose piece would be shorter than [least] run into the one before. */
internal fun chapterCuts(fractions: List<Float>, width: Float, cut: Float, least: Float): List<Float> {
    val out = ArrayList<Float>()
    var last = 0f
    for (f in fractions) {
        val x = f * width - cut / 2f
        if (x - last < least || width - (x + cut) < least) continue
        out += x
        last = x + cut
    }
    return out
}

private val ChapterCut = 2.dp
private val ChapterLeast = 6.dp
private val TouchHeight = 48.dp
private val TrackHeight = 8.dp
private val TrackScrubHeight = 12.dp
private val ThumbSize = DpSize(4.dp, 28.dp)
// While scrubbing the handle keeps its width and grows a little: ONE handle, within the row (a
// 2 x 44dp line ran down towards the actions and read as a glitch, round 4 critics).
private val ThumbScrubWidth = 4.dp
private val ThumbScrubHeight = LumoraSeekSliderDefaults.ScrubThumbHeight

/** The played part past the buffered end is dimmed only from this long (shorter: solid). */
private val MinUnbufferedPiece = 24.dp
private val ThumbShape = RoundedCornerShape(50)
private val TimeLabelGap = LumoraSeekSliderDefaults.ScrubClearance

/** From the thumb's centre to where the track starts again (M3E: a gap on each side of the handle). */
private val ThumbGap = 6.dp
private val InnerCorner = 2.dp
private val MarkRadius = 2.dp
private const val DisabledAlpha = 0.4f

/** What is still to play: the track, its buffered part, the marks on it. */
internal class SeekRest(val track: Color, val buffered: Color, val mark: Color)

/**
 * White over the picture and on a dark page; on a light page (the cast remote) the page's own ink,
 * a little stronger, or the rest of the bar isn't there at all (2026-12-22).
 */
internal fun seekRest(surface: Color, onSurface: Color): SeekRest =
    if (surface.luminance() > 0.5f) SeekRest(onSurface.copy(alpha = 0.24f), onSurface.copy(alpha = 0.42f), onSurface.copy(alpha = 0.70f))
    else SeekRest(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.70f))

/** The played part past the buffered end (a drag ahead of what is loaded): this share of its colour. */
private const val UnbufferedPlayedAlpha = 0.7f
