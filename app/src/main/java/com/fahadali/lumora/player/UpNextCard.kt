package com.fahadali.lumora.player

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.fahadali.lumora.player.cards.UpNextCardContent
import com.fahadali.lumora.player.cards.UpNextSweep
import com.fahadali.lumora.player.cards.UpNextUi
import com.fahadali.lumora.ui.lumen.Roles
import kotlin.math.abs

/**
 * Up next (R1-03, P51): the phone player's card while an episode's credits roll. The next one's
 * 16:9 still (blurred while Hide spoilers keeps an unwatched episode to itself), "Up next · S1 E4",
 * its title, "Play now" and "Watch credits". Only a view: the player decides when it shows, where
 * (lifted over the controls, sized from the padded root: placeUpNext) and what the countdown does.
 *
 * Material 3 Expressive (W1-PLAYER-CARDS): the card itself is Compose ([UpNextCardContent], in the
 * panels' dark scheme, [PanelTheme]) inside this FrameLayout, which stays the slot the player moves
 * (its margins, the lift over the controls). The card has its own enter and exit on the motion
 * scheme's springs, so the lift and the card's animations never cancel each other. "Play now" is a
 * filled M3E button whose fill is the countdown ([hold], [sweep]); "Watch credits" a tonal icon
 * button that puts the card away while the credits play on. A tap on the card plays too.
 *
 * Lumora: [setPalette] (every frame of the player's palette fade) puts the title's glow on Play now's
 * halo and the still's; the rest of the card is the title's M3 scheme, which follows the player's
 * LumenHost by itself.
 */
class UpNextCard(context: Context) : FrameLayout(context) {

    var onPlayNow: (() -> Unit)? = null
    var onWatchCredits: (() -> Unit)? = null

    private val ui = UpNextUi()
    private var boundKey: String? = null

    init {
        visibility = GONE
        // Room for the halos to show past the card's own edge.
        clipChildren = false
        addView(
            ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    PanelTheme {
                        UpNextCardContent(
                            ui,
                            onPlayNow = { onPlayNow?.invoke() },
                            onWatchCredits = { onWatchCredits?.invoke() },
                            onExited = ::exited,
                        )
                    }
                }
            },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
    }

    /** Up, or on its way up (not while it leaves). */
    val showing: Boolean get() = visibility == VISIBLE && ui.shown.targetState

    /** All the way up: the enter animation is over (screen tests wait for it before a capture). */
    val entered: Boolean get() = showing && ui.shown.isIdle && ui.shown.currentState

    /**
     * What it offers. [key]: the next item (the same again reloads nothing). [image]: its still;
     * [blur]: Hide spoilers keeps it to itself (Android 12+: before that the player passes the
     * show's poster instead). [label]: "Up next · S1 E4"; [title]: the episode's name.
     */
    fun bind(key: String, image: String?, blur: Boolean, label: String, title: String) {
        ui.label = label
        ui.title = title
        val bound = "$key|$blur|$image"
        if (bound == boundKey) return
        boundKey = bound
        ui.image = image?.takeIf { it.isNotBlank() }
        ui.blur = blur
    }

    /**
     * Lumora: the title's [art] roles (null: the page's glow). Play now's halo and the still's glow
     * take art.glow. Cheap enough for every frame of a palette fade: one colour, no layout.
     */
    fun setPalette(art: Roles?) {
        ui.glow = art?.let { Color(it.glow) } ?: Color.Unspecified
    }

    /** Width of the card (the player works it out from the padded root, around the centre controls). */
    fun setCardWidth(px: Int) {
        ui.widthPx = px
    }

    /** No still where there's little height (tabletop, the folded phone with the controls up). */
    fun setCompact(compact: Boolean) {
        ui.compact = compact
    }

    fun show() {
        if (showing) return
        ui.instantExit = false
        visibility = VISIBLE
        ui.shown.targetState = true
    }

    fun hide(animate: Boolean = true) {
        if (visibility != VISIBLE) return
        if (animate && !ui.shown.targetState) return
        stopSweep()
        if (!animate) {
            ui.instantExit = true
            ui.shown.targetState = false
            visibility = GONE
            return
        }
        ui.instantExit = false
        ui.shown.targetState = false
    }

    /** Play now's fill held at [fraction] (1: full, no countdown running). */
    fun hold(fraction: Float) {
        stopSweep()
        ui.fill = fraction.coerceIn(0f, 1f)
    }

    /**
     * Play now's fill sweeping from [fraction] to full over [ms]: the countdown running. Called
     * every second; a sweep already on time carries on undisturbed.
     */
    fun sweep(fraction: Float, ms: Long) {
        if (ui.sweeping && ui.sweep != null && abs(ui.fill - fraction) < SWEEP_DRIFT) return
        val f = fraction.coerceIn(0f, 1f)
        ui.fill = f
        ui.sweeping = true
        ui.sweep = UpNextSweep(f, ms.coerceAtLeast(1L))
    }

    private fun stopSweep() {
        ui.sweep = null
        ui.sweeping = false
    }

    /** The card's exit is over: the slot goes too (unless it was asked up again meanwhile). */
    private fun exited() {
        if (!ui.shown.targetState) visibility = GONE
    }

    override fun onDetachedFromWindow() {
        stopSweep()
        super.onDetachedFromWindow()
    }

    companion object {
        /** The card's widest (the player's placeUpNext caps it here). */
        const val DEFAULT_W_DP = 340f
        /** A running sweep this close to where the countdown is (5% of it) is left alone. */
        private const val SWEEP_DRIFT = 0.05f
    }
}

/**
 * A countdown that can pause, timed by the clock on the player's [handler]. Never by an animator:
 * with animations turned off in the phone's settings those finish at once (a 10 s countdown would
 * have played the next episode straight away). The player's onDestroy clears its handler, so a
 * countdown never outlives the screen.
 */
class PlayerCountdown(private val handler: Handler, val totalMs: Long, private val onDone: () -> Unit) {
    private var leftMs = totalMs
    private var runningSince = -1L
    private val done = Runnable {
        runningSince = -1L
        leftMs = 0L
        onDone()
    }

    val running: Boolean get() = runningSince >= 0

    /** Time still to go. */
    fun left(): Long =
        if (running) (leftMs - (SystemClock.uptimeMillis() - runningSince)).coerceAtLeast(0L) else leftMs

    /** How far it has run, 0..1. */
    fun fraction(): Float = if (totalMs <= 0) 1f else 1f - left().toFloat() / totalMs

    fun run() {
        if (running || leftMs <= 0) return
        runningSince = SystemClock.uptimeMillis()
        handler.postDelayed(done, leftMs)
    }

    fun pause() {
        if (!running) return
        leftMs = left()
        runningSince = -1L
        handler.removeCallbacks(done)
    }

    /** Stopped, and back to the start. */
    fun cancel() {
        handler.removeCallbacks(done)
        runningSince = -1L
        leftMs = totalMs
    }
}
