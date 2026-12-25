package com.fahadali.lumora.player.overlays

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.fahadali.lumora.ui.lumen.ArtPalette

/**
 * What the phone player shows over and under its controls besides the controls themselves (M3E
 * wave 2, W2-PLAYER-OVERLAYS): the loading cover, the buffering indicator, the audio-only card,
 * the gesture HUDs (brightness / volume, seek / zap, the double-tap ripple), the last lines said,
 * the recap, "Still watching?" and "That's all for tonight". PlayerActivity writes it, the overlay
 * ([PlayerUnderlay] / [PlayerOverlay], composed with the controls in one ComposeView) reads it.
 * Plain state: a write that changes nothing recomposes nothing; nothing here ticks while idle.
 */
@Stable
class PlayerOverlaysState {

    /** The controls are up: the cover's logo and the audio card step back (they share the centre). */
    var controlsUp by mutableStateOf(false)

    // ── Under the controls ──

    val cover = LoadingCoverState()

    /** The centre LoadingIndicator (buffering, opening without a cover). */
    var buffering by mutableStateOf(false)

    /** Sound but no picture: the art, the name and a little equaliser; null: none. */
    var audio by mutableStateOf<AudioOnly?>(null)

    /** The equaliser moves while sound plays and rests when paused. */
    var audioPlaying by mutableStateOf(false)

    /** The double-tap seek feedback; a new value (its [Ripple.seq]) is a new tap. */
    var ripple by mutableStateOf<Ripple?>(null)
    private var rippleSeq = 0

    /** One more seek step on [forward]'s side ("+20s"), from ([x], [y]) in the overlay's pixels. */
    fun ripple(forward: Boolean, label: String, x: Float, y: Float) {
        ripple = Ripple(forward, label, x, y, ++rippleSeq)
    }

    // ── Over the controls ──

    /** Brightness / volume while a finger drags; [levelShown] false fades it. */
    var level by mutableStateOf<Level?>(null)
    var levelShown by mutableStateOf(false)

    /** Who the film is for, said once as it begins, while the controls are down; null: not (or no longer) said. */
    var age by mutableStateOf<AgeUi?>(null)

    /** [age] ("17+"), the board's own [mark] ("R") and what [kinds] of film it is ("Action · Sci-Fi"; empty: not known). */
    data class AgeUi(val age: String, val mark: String, val kinds: String)

    /** The seek preview and the zap ("Next channel"); null: none. */
    var indicator by mutableStateOf<Indicator?>(null)

    /** The film where a swipe across it would land, over [indicator]'s words; null: none (or not yet). */
    var indicatorFrame by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    var indicatorFrameExact by mutableStateOf(true)

    /** Paused with the controls up: the last lines said (a tap plays from one). Empty: none. */
    var said by mutableStateOf<List<SaidLine>>(emptyList())

    /** The said card's bottom, above the controls' seek row and actions (px from the bottom). */
    var saidBottomPx by mutableIntStateOf(0)

    /** The said card's height as laid out (px; 0: not shown), for what keeps clear of it. */
    var saidHeightPx = 0
        private set

    /** The card's height changed: the notice and the cards around it move. */
    var onSaidMeasured: (() -> Unit)? = null

    companion object {
        /**
         * The said card's width (dp) beside the centre row on a screen too short to hold it above the
         * seek bar; 0: it goes there, in the middle, as everywhere else.
         */
        fun saidBesideDp(widthDp: Int, heightDp: Int): Int {
            if (heightDp >= SHORT_DP) return 0
            val room = (widthDp - CENTRE_ROW_DP) / 2 - 2 * 24
            return if (room >= SAID_MIN_DP) room.coerceAtMost(SAID_BESIDE_MAX_DP) else 0
        }

        private const val SHORT_DP = 480
        private const val CENTRE_ROW_DP = 304
        private const val SAID_MIN_DP = 160
        private const val SAID_BESIDE_MAX_DP = 280
    }

    internal fun saidMeasured(h: Int) {
        if (h == saidHeightPx) return
        saidHeightPx = h
        onSaidMeasured?.invoke()
    }

    /** Back after a few days: what this is and where it was, before it plays; null: none. */
    var recap by mutableStateOf<RecapUi?>(null)

    /** "Still watching?"; null: not asked. */
    var stillWatching by mutableStateOf<StillWatchingUi?>(null)

    /** "That's all for tonight"; null: not up. */
    var tonight by mutableStateOf<TonightUi?>(null)

    /** Keys while "Still watching?" is up and nothing in it has focus: Continue takes it. */
    internal var continueAsk by mutableIntStateOf(0)

    /** A control of "Still watching?" has focus (a key moved it there). */
    var stillWatchingFocused = false
        internal set

    fun focusContinue() {
        continueAsk++
    }

    // ── Pieces ──

    class AudioOnly(val name: String, val art: String?)

    class Ripple(val forward: Boolean, val label: String, val x: Float, val y: Float, val seq: Int)

    enum class LevelKind { BRIGHTNESS, VOLUME, MUTE }

    data class Level(val kind: LevelKind, val percent: Int)

    enum class IndicatorKind { SEEK_BACK, SEEK_FORWARD, PREVIOUS, NEXT }

    /** [percent]: an optional bar under the words (null: none). */
    data class Indicator(val kind: IndicatorKind, val text: String, val percent: Int? = null)

    /** A line said ([text]) and where it starts ([startMs]); [fromMs]: where the card was made. */
    data class SaidLine(val text: String, val startMs: Long, val fromMs: Long)
}

/**
 * A bar that runs from [from] (0..1) to full in [durationMs], linearly (the recap's reading time,
 * "Still watching?"'s minute). The clock decides, not the bar: it only shows it. A new instance
 * restarts it.
 */
class TimerBar(val from: Float, val durationMs: Long)

/** The recap's words; the synopsis and the last lines arrive later (the reading bar restarts then). */
@Stable
class RecapUi(
    /** "You stopped 9 days ago at 1:12:40" / "Last watched 9 days ago". */
    val whenText: String,
    val title: String,
    /** "Replay the last 2 min" is offered (resuming, not "Previously"). */
    val replay: Boolean,
) {
    var synopsis by mutableStateOf<String?>(null)
    var lines by mutableStateOf<List<String>>(emptyList())

    /** The reading bar; null: not running yet (waiting for the stream). */
    var timer by mutableStateOf<TimerBar?>(null)

    /** Words to read, for the reading time (SmartResume.readingMs). */
    fun words(): Int = listOfNotNull(whenText, title, synopsis).sumOf { it.split(' ').size } +
        lines.sumOf { it.split(' ').size }
}

/** "Still watching <Show>?" and the next episode's line; the minute's bar. */
@Stable
class StillWatchingUi(val title: String, val next: String?) {
    var timer by mutableStateOf<TimerBar?>(null)
}

/** "That's all for tonight": [limit] episodes a night; [pinSet]: the PIN unlocks, else "Watch anyway". */
class TonightUi(val limit: Int, val pinSet: Boolean)

/**
 * The loading cover (Stremio films / episodes, IPTV ones with a page): a still field of the title's
 * colours, its backdrop at 38% over it (the poster, blurred, until the backdrop is in), the logo or
 * the name, the episode line, the fill and what's happening.
 */
@Stable
class LoadingCoverState {
    /** Up; going down fades ([fadeOut], once the stream is ready) or snaps. */
    var shown by mutableStateOf(false)
    var fadeOut by mutableStateOf(false)

    var title by mutableStateOf("")
    var episode by mutableStateOf<String?>(null)

    /** What's happening ("Finding peers…"); empty: invisible, never gone (nothing moves when it comes). */
    var status by mutableStateOf("")

    /** The title's logo (decoded, bounded); null: the name instead. */
    var logo by mutableStateOf<ImageBitmap?>(null)

    /** The poster standing in for the backdrop (blurred, API 31+); null: none. */
    var poster by mutableStateOf<ImageBitmap?>(null)

    /** The wide backdrop; [backdropInstant]: it was in memory (no cross-fade). */
    var backdrop by mutableStateOf<ImageBitmap?>(null)
    var backdropInstant by mutableStateOf(false)

    /** The fill: 0 = indeterminate (nothing to go by yet), up to 1 (READY). Only grows. */
    var progress by mutableFloatStateOf(0f)

    /** The logo, the name and the line stand aside (the recap or the error card has the centre). */
    var contentHidden by mutableStateOf(false)

    /** The still field under the art; null: none (Living art off: black). */
    var field by mutableStateOf<CoverField?>(null)
}

/** The field's recipe: [palette] (null: the system's), the art in Coil's cache it's made from. */
data class CoverField(val palette: ArtPalette?, val backdrop: String?, val poster: String?)

/** What the overlays' controls do; PlayerActivity answers. */
interface PlayerOverlaysListener {
    /** A line of the said card: play from there (its words too, subtitles off). */
    fun onSaidLine(line: PlayerOverlaysState.SaidLine)

    /** A tap anywhere on the recap: play now. */
    fun onRecapPlay()
    fun onRecapReplay()
    fun onStillWatchingContinue()
    fun onStillWatchingStop()
    fun onTonightClose()

    /** The PIN (or "Watch anyway" when no PIN is set). */
    fun onTonightWatch()
}
