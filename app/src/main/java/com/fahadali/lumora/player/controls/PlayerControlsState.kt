package com.fahadali.lumora.player.controls

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewTimeline
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.fahadali.lumora.player.PlayerActions
import com.fahadali.lumora.ui.m3e.components.LumoraSeekState

/**
 * What the player's on-video controls show (M3E, [PlayerControls]): PlayerActivity writes it, the
 * overlay reads it. Plain state: a write that changes nothing recomposes nothing, and the 500 ms
 * progress tick only writes numbers ([seek]) and, once a shown second changes, the two times.
 */
@Stable
class PlayerControlsState {

    // ── Up or down ──

    /** The controls are up (or coming up); false: going or gone. */
    var shown by mutableStateOf(false)

    /**
     * Half-folded on a table with the deck holding the transport (TabletopDeck): the picture's half
     * shows the top bar only, never a second play / pause, seek bar or action row.
     */
    var tabletop by mutableStateOf(false)

    /** Locked, and the way out is offered (in Lock's spot) for a moment. */
    var unlockShown by mutableStateOf(false)

    // ── Top bar ──

    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")

    /** "Ends at 22:41" (or "· Ends at 22:41" after a subtitle); null: not said. */
    var endsAt by mutableStateOf<String?>(null)

    /** What is really playing, as meta text: "4K · DV · 5.1"; null: nothing to say. */
    var badges by mutableStateOf<String?>(null)
    var badgesDescription by mutableStateOf<String?>(null)
    var castConnected by mutableStateOf(false)
    var favoriteShown by mutableStateOf(false)
    var favorite by mutableStateOf(false)

    // ── Centre ──

    /** What the user asked for (playWhenReady), never isPlaying: the morph doesn't stall in a rebuffer. */
    var playing by mutableStateOf(true)

    /** Play / pause steps aside while the stream buffers (the spinner has the centre). */
    var playVisible by mutableStateOf(true)

    /**
     * The player's centre LoadingIndicator is up (activity_player.xml `buffering`): the notice then
     * says its words without a second indicator of its own (one loading affordance on screen).
     */
    var spinnerShown by mutableStateOf(false)

    /**
     * Opening an item that has no loading cover (a plain link, a live channel) until its first
     * frame: the overlay shows the title, a way back and a soft wash of the title's colours around
     * the centre spinner, so the wait never reads as a black, broken screen.
     */
    var opening by mutableStateOf(false)

    /** The sides seek by the step (anything with a timeline); false: previous / next channel. */
    var centreSeeks by mutableStateOf(true)
    var stepSeconds by mutableIntStateOf(10)
    var sidesShown by mutableStateOf(true)

    /** Off (and at 40%) until there is a timeline to seek in. */
    var sidesEnabled by mutableStateOf(false)

    // ── Seek row ──

    var live by mutableStateOf(false)

    /** Live: the programme on now, from the guide (its start and end as shown); null: not known. */
    var programme by mutableStateOf<Programme?>(null)

    /** How far into [programme] it is (0..1), written by the progress tick only when it moves. */
    var programmeProgress by mutableFloatStateOf(0f)
    val seek = LumoraSeekState()
    var position by mutableStateOf("--:--")
    var duration by mutableStateOf("--:--")

    /** The length's label shows the time left instead (a tap switches). */
    var timeLeft by mutableStateOf(false)
    var stepMs by mutableLongStateOf(10_000L)

    // ── The scrub bubble ──

    var scrubTime by mutableStateOf("")
    var scrubJump by mutableStateOf("")
    /** The chapter the finger is in; null: the film has none. */
    var scrubChapter by mutableStateOf<String?>(null)

    /** This title has frame previews (a file on the phone): the frame's box is there from the start. */
    var scrubFrames by mutableStateOf(false)
    var scrubFrame by mutableStateOf<ImageBitmap?>(null)
    /** [scrubFrame] is of the very spot; false: of the nearest one there is, drawn quieter. */
    var scrubFrameExact by mutableStateOf(true)

    // ── Actions ──

    /** The row's slots, start to end; replaced only when what the row shows changes. */
    var actions by mutableStateOf<List<ActionSlot>>(emptyList())

    // ── Error / no-source card ──

    var error by mutableStateOf<ErrorCard?>(null)

    // ── The bottom-end pill (Skip intro, Skip recap, "Resumed at · Start over") ──

    var pill by mutableStateOf<Pill?>(null)
    var pillShown by mutableStateOf(false)

    // ── Focus asks (keys: a keyboard, a remote, DeX) ──

    internal var focusAsk by mutableStateOf<FocusAsk?>(null)
    private var asks = 0

    /** Play / pause takes focus once it's laid out (Enter, Up or Down with the controls down). */
    fun focusPlay() {
        focusAsk = FocusAsk(null, ++asks)
    }

    /** [id]'s action takes focus once it's laid out (the channel list closed: back to Channels). */
    fun focusAction(id: PlayerActions.Id) {
        focusAsk = FocusAsk(id.name, ++asks)
    }

    /** The slot of [key] ([ActionSlot.key]: an action, or More) takes focus once it's laid out. */
    fun focusSlot(key: String) {
        focusAsk = FocusAsk(key, ++asks)
    }

    // ── What the activity places around the bars (the banner, the level pill, the cards) ──

    /** The top bar's bottom, in the overlay's pixels (0 until it's laid out). */
    var topBarBottomPx = 0
        internal set

    /** The bottom area's height (the seek row and the actions), in pixels. */
    var bottomAreaPx = 0
        internal set

    /** [bottomAreaPx] for the overlay's own pill (read in composition: it follows a new height). */
    internal var bottomAreaObserved by mutableFloatStateOf(0f)
        private set

    /** Either measure changed: things placed around the bars move. */
    var onBarsMeasured: (() -> Unit)? = null

    internal fun measured(top: Int = topBarBottomPx, bottom: Int = bottomAreaPx) {
        if (top == topBarBottomPx && bottom == bottomAreaPx) return
        topBarBottomPx = top
        bottomAreaPx = bottom
        bottomAreaObserved = bottom.toFloat()
        onBarsMeasured?.invoke()
    }

    // ── Pieces ──

    /**
     * One place in the action row: an action ([id]) or More ([id] null). [labels]: the fullest first
     * ("Subtitles · EN", then "EN"); the slot shows the first that fits. [description]: what TalkBack
     * reads (full words).
     */
    class ActionSlot(
        val id: PlayerActions.Id?,
        val icon: ImageVector,
        val labels: List<String>,
        val description: String,
        val run: () -> Unit,
    ) {
        /** Who it is across rebuilds (an action keeps its place and its entrance). */
        val key: String get() = id?.name ?: MORE_KEY
    }

    /** The error card: what happened, its first button (Retry, or what replaces it) and an optional second. */
    class ErrorCard(
        val text: String,
        val primaryLabel: String,
        val primary: () -> Unit,
        val otherLabel: String? = null,
        val other: (() -> Unit)? = null,
    )

    /**
     * The pill's words: [lead] said quietly first ("Resumed at 42:10"), then [action] ("Start over",
     * "Skip intro"); [startOver] picks its glyph. [description]: what TalkBack reads.
     */
    data class Pill(val lead: String?, val action: String, val startOver: Boolean, val description: String)

    /** Live: the programme on now ("13:00", "13:30" as the phone shows times), and its span for the bar. */
    class Programme(val startMs: Long, val endMs: Long, val start: String, val end: String)

    /** [key]: an action slot's ([ActionSlot.key]); null: play / pause. */
    internal class FocusAsk(val key: String?, val seq: Int)

    companion object {
        const val MORE_KEY = "more"
    }
}

/** What the overlay's controls do; PlayerActivity answers. */
interface PlayerControlsListener {
    fun onBack()
    fun onPlayPause()

    /** A side of the centre row: seek by the step, or the channel. [xInWindow] / [yInWindow]: its centre. */
    fun onSide(forward: Boolean, xInWindow: Float, yInWindow: Float)

    /** The bar let go (or a key press on it) at [ms]. */
    fun onSeek(ms: Long)

    /** A finger drags the bar: it's over [ms] now (nothing seeks until it lifts). */
    fun onScrub(ms: Long)
    fun onTimeToggle()
    fun onCast()
    fun onFavorite()
    fun onLock()
    fun onUnlock()
    fun onAction(slot: PlayerControlsState.ActionSlot)
    fun onPill()
}

/**
 * The player's own glyphs for meanings the kit's [com.fahadali.lumora.ui.m3e.components.LumoraIcons]
 * has no word for (Material Symbols, Rounded). Never One UI's drawables.
 */
object PlayerIcons {
    val chapters: ImageVector get() = Icons.Rounded.Bookmarks
    val episodes: ImageVector get() = Icons.Rounded.VideoLibrary
    val channels: ImageVector get() = Icons.AutoMirrored.Rounded.FormatListBulleted
    val sources: ImageVector get() = Icons.Rounded.Link
    val quality: ImageVector get() = Icons.Rounded.HighQuality
    val fromStart: ImageVector get() = Icons.Rounded.RestartAlt
    val lastChannel: ImageVector get() = Icons.Rounded.SwapHoriz

    /**
     * The TV guide (EPG) in the action row. The Rounded timeline, like the row's other glyphs:
     * [com.fahadali.lumora.ui.m3e.components.LumoraIcons.guide] is the outlined one the menus and the
     * top bar use, and it read as a glyph from another set beside Channels and Subtitles.
     */
    val guide: ImageVector get() = Icons.Rounded.ViewTimeline
    val boost: ImageVector get() = Icons.Rounded.BrightnessHigh

    /** The screen's brightness (the left side's drag). */
    val brightness: ImageVector get() = Icons.Rounded.BrightnessMedium
    val openIn: ImageVector get() = Icons.AutoMirrored.Rounded.OpenInNew
    val multiview: ImageVector get() = Icons.Rounded.GridView

    /** The round arrow the seek step is written in (mirrored for forward). */
    val seekRing: ImageVector get() = Icons.Rounded.Replay
}
