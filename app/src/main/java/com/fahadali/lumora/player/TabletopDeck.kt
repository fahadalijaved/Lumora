package com.fahadali.lumora.player

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.isVisible
import com.fahadali.lumora.data.Transcript
import com.fahadali.lumora.player.controls.DeckContent
import com.fahadali.lumora.player.controls.DeckState
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.Roles
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme

/**
 * Tabletop deck (Samsung's Flex mode): the phone half-folded on a table, the picture on the top
 * half and this on the bottom one. Live: the channel list with what's on (ChannelDrawer's header
 * and rows together, docked in [listSlot]: its group switch and search come along and keep what
 * they hold, R3-06; a tap zaps). Films and episodes ([DeckContent], M3E in Compose): the same
 * transport as the controls, the kit's seek bar, the labelled actions, the episodes, "What was
 * that?" and the last lines said (a tap goes back to one). It sits in the window's content frame,
 * under the player's padded root.
 *
 * Lumora: always dark, in the title's scheme (LumoraTheme follows the player's palette by itself;
 * LumoraLightTheme gives the no-art case Lumora's amber, as the controls over the picture);
 * the deck's half is one vertical gradient from the title's deep colour to black ([setPalette]
 * repaints it, colours only, so the player's 600 ms palette fade can drive it frame by frame), and
 * the Compose part washes the title's primary down from the hinge over it, with the main-action
 * halo on play / pause. While the deck shows films and episodes it owns the transport: the
 * controls over the picture keep their top bar only (PlayerControlsState.tabletop).
 */
class TabletopDeck(private val host: FrameLayout) {
    class Action(val icon: ImageVector, val label: CharSequence, val hold: (() -> Unit)? = null, val run: () -> Unit)

    private val ctx = host.context
    private val d = ctx.resources.displayMetrics.density

    /** The colours on the deck now (the title's art roles, or the system's). */
    private var roles: Roles = ArtPalette.system(ctx).art

    /** Where the docked channel list goes (live). */
    val listSlot = FrameLayout(ctx)

    /** A seek from the scrubber (a drag let go, or one of its own key presses). */
    var onScrub: ((Long) -> Unit)? = null

    /** A tap on "What was that?". */
    var onWhatWasThat: (() -> Unit)? = null

    private val ui = DeckState().apply {
        onScrub = { ms -> this@TabletopDeck.onScrub?.invoke(ms) }
        onWhatWasThat = { this@TabletopDeck.onWhatWasThat?.invoke() }
    }

    private val vod = ComposeView(ctx).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Lumora light as the controls over the picture (PlayerControls.setPlayerControls): with no
        // title colour the deck takes the same amber fallback as the top bar and the notices, the
        // halo on play included, never the hue-free graphite (two colour families on one screen).
        setContent { LumoraTheme(dark = true) { LumoraLightTheme { DeckContent(ui) } } }
    }

    /** One vertical gradient, the title's deep colour at the top to black, over the deck's half only. */
    private val backdrop = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(roles.deep, Color.BLACK))

    val view = FrameLayout(ctx).apply {
        background = backdrop
        // Taps on the deck never reach the video.
        isClickable = true
        isVisible = false
        addView(listSlot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(vod, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    init {
        host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
    }

    val isShown get() = view.isVisible

    /** Below the hinge: from [top], [height] tall (the window's own pixels). */
    fun show(top: Int, height: Int) {
        val lp = view.layoutParams as FrameLayout.LayoutParams
        if (lp.topMargin != top || lp.height != height) {
            lp.topMargin = top
            lp.height = height
            view.layoutParams = lp
        }
        if (view.isVisible) return
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = 24 * d
        view.isVisible = true
        view.animate().alpha(1f).translationY(0f).setDuration(com.fahadali.lumora.ui.main.SectionMotion.DURATION_MS)
            .setInterpolator(com.fahadali.lumora.ui.main.SectionMotion.SPATIAL).start()
    }

    fun hide() {
        if (!view.isVisible) return
        view.animate().cancel()
        view.animate().alpha(0f).setDuration(200).withEndAction {
            view.isVisible = false
            view.alpha = 1f
            view.translationY = 0f
        }.start()
    }

    /** Live: the channel list fills it. */
    fun live() {
        listSlot.isVisible = true
        vod.isVisible = false
    }

    /**
     * Films and episodes: [seekLabel] non-null when there is a timeline ("10 s"; null: no skipping,
     * a live stream, and then no scrubber and no "What was that?" either; the skips draw the
     * controls' round-arrow glyph with [stepMs]'s seconds in it), [actions] as labelled buttons,
     * [episodeNames] as a rail with [current] marked. [stepMs]: what a key press on the scrubber seeks.
     */
    fun vod(
        seekLabel: String?,
        onSeek: (forward: Boolean) -> Unit,
        onPlayPause: () -> Unit,
        actions: List<Action>,
        episodeNames: List<CharSequence>,
        current: Int,
        onEpisode: (Int) -> Unit,
        stepMs: Long = 10_000L,
    ) {
        listSlot.isVisible = false
        vod.isVisible = true
        ui.seekLabel = seekLabel
        ui.stepMs = stepMs
        ui.onSeekSide = onSeek
        ui.onPlayPause = onPlayPause
        ui.onEpisode = onEpisode
        ui.actions = actions.map { DeckState.Action(it.icon, it.label.toString(), it.hold, it.run) }
        ui.episodes = episodeNames.map { it.toString() }
        ui.current = current
    }

    fun setPlaying(playing: Boolean) {
        ui.playing = playing
    }

    /** The seconds the times last showed (-2: nothing yet): a new string only when one changes. */
    private var startS = -2L
    private var endS = -2L

    /**
     * The scrubber follows the player: [positionMs] of [durationMs] (0 or less: not known yet, the
     * bar waits disabled with "--:--", and the skips and "What was that?" wait dimmed and off with
     * it, as the controls' side buttons), [bufferedMs] in the buffered tint. A drag in progress keeps
     * the finger's spot. Nothing is allocated unless a shown second changes.
     */
    fun setProgress(positionMs: Long, durationMs: Long, bufferedMs: Long) {
        val known = durationMs > 0
        val dur = durationMs.coerceAtLeast(0L)
        ui.seek.update(if (known) positionMs.coerceIn(0L, dur) else 0L, if (known) bufferedMs.coerceIn(0L, dur) else 0L, dur)
        val s = if (known) positionMs.coerceIn(0L, dur) / 1000 else -1L
        val e = if (known) dur / 1000 else -1L
        if (s != startS) {
            startS = s
            ui.start = ScrubText.clock(if (known) positionMs.coerceIn(0L, dur) else -1L)
        }
        if (e != endS) {
            endS = e
            ui.end = ScrubText.clock(if (known) dur else -1L)
        }
    }

    /** "What was that?" while it catches up says so ("Catching up"); a tap then goes back another 10 s. */
    fun setCatchingUp(on: Boolean) {
        ui.catchingUp = on
    }

    /** The last lines said; a tap goes back to one. */
    fun lines(list: List<Transcript.Line>, onLine: (Transcript.Line) -> Unit) {
        ui.onLine = onLine
        if (list == ui.lines) return
        ui.lines = list
    }

    /**
     * The title's [art] roles (the player's palette, mid-fade included): the deck's gradient. The
     * Compose part follows the activity's palette by itself (LumoraTheme).
     */
    fun setPalette(art: Roles) {
        if (art == roles) return
        roles = art
        backdrop.colors = intArrayOf(art.deep, Color.BLACK)
    }
}
