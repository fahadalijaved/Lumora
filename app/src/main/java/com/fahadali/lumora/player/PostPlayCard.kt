package com.fahadali.lumora.player

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.fahadali.lumora.player.cards.PostPlayCardContent
import com.fahadali.lumora.player.cards.PostPlayUi
import com.fahadali.lumora.ui.lumen.Roles
import kotlin.math.roundToInt

/**
 * Post-play (R2-08, P59): the end card over the picture when a film (or a show's last episode out)
 * reaches its credits and nothing plays next. "Because you watched <Title>", six related posters
 * (the related engine's, with the rating and the profile's watched tick), "Back to details" and ×.
 * Nothing autoplays: a poster opens that title's page.
 *
 * Only a view. The player decides when it's due, fetches the picks once, sizes it ([fit]) from the
 * padded root (the tabletop split included, so it sits in the picture half) and keeps it out of the
 * controls' way while they're up. Posters only (no backdrop is ever asked for).
 *
 * Material 3 Expressive (W1-PLAYER-CARDS): the card is Compose ([PostPlayCardContent], in the panels'
 * dark scheme, [PanelTheme]) inside this FrameLayout, the slot the player places. Posters are the
 * kit's poster tiles (Lumora's glow in each title's own colour, the press ripple), their loading
 * state the kit's pulsing tile slots (each with the rating line's room, so nothing jumps); "Back to details" a filled M3E button with the main action's halo, ×
 * a tonal icon button. A poster's tap hands the player a still View at the poster's spot (the
 * zoom-out opens the title's page from there), never a moving one.
 */
class PostPlayCard(context: Context) : FrameLayout(context) {
    /** One poster: [key] the title's Stremio key; [rating] as the addon sent it ("8.1"). */
    data class Pick(val key: String, val name: String, val poster: String?, val rating: String?, val watched: Boolean = false)

    var onBack: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    /** A poster was tapped: its place in [setPicks]' list, and a view where it is (for the zoom-out). */
    var onPick: ((Int, View) -> Unit)? = null

    /** "How was it?" was answered (null: taken back). */
    var onRate: ((com.fahadali.lumora.data.taste.Rating?) -> Unit)? = null

    private val ui = PostPlayUi()

    /** Laid out over the tapped poster for the zoom-out (the card's picture is Compose). */
    private val ghost = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        visibility = INVISIBLE
    }

    init {
        visibility = GONE
        clipChildren = false
        addView(
            ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    PanelTheme {
                        PostPlayCardContent(
                            ui,
                            onBack = { onBack?.invoke() },
                            onClose = { onClose?.invoke() },
                            onPick = ::pick,
                            onExited = ::exited,
                            onRate = { r -> ui.rating = r; onRate?.invoke(r) },
                        )
                    }
                }
            },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
        addView(ghost, LayoutParams(0, 0))
    }

    /** Up, or on its way up (not while it leaves). */
    val showing: Boolean get() = visibility == VISIBLE && ui.shown.targetState

    /** Lumora: "Back to details"' halo in the title's glow ([art]; null: the page's). */
    fun setPalette(art: Roles?) {
        ui.glow = art?.let { Color(it.glow) } ?: Color.Unspecified
    }

    /** "Because you watched [name]", and [noteText] under it (null: none). */
    fun bind(name: CharSequence, noteText: CharSequence?) {
        ui.name = name.toString()
        ui.note = noteText?.toString()?.takeIf { it.isNotBlank() }
    }

    /** What was said of the title before (null: nothing yet). */
    fun setRating(r: com.fahadali.lumora.data.taste.Rating?) {
        ui.rating = r
    }

    /** The picks are on their way: the six tiles are loading slots where the posters will be. */
    fun loading() {
        ui.hasPosters = true
        ui.picks = emptyList()
        ui.loading = true
    }

    /** The posters (at most six); none: only "Back to details" and ×. */
    fun setPicks(picks: List<Pick>) {
        ui.hasPosters = picks.isNotEmpty()
        ui.loading = false
        ui.picks = picks.take(PostPlayLayout.PICKS)
    }

    /**
     * Sizes it for a space [maxW] by [maxH] (px; the padded root minus margins). False: no room for
     * the posters there. With no posters to show it always fits.
     */
    fun fit(maxW: Int, maxH: Int): Boolean {
        val d = resources.displayMetrics.density
        val w = maxW / d
        val h = maxH / d
        val chrome = PostPlayLayout.chromeDp(ui.note != null)
        val tile = if (ui.hasPosters) PostPlayLayout.tileDp(w, h, chrome) else null
        if (ui.hasPosters && tile == null) return false
        ui.cardDp = PostPlayLayout.cardDp(tile, w)
        if (tile != null) ui.tileDp = tile
        return true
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
        if (!animate) {
            ui.instantExit = true
            ui.shown.targetState = false
            visibility = GONE
            return
        }
        ui.instantExit = false
        ui.shown.targetState = false
    }

    /** Forgets the posters (another title): nothing of the last one's stays. */
    fun clear() {
        ui.picks = emptyList()
        ui.loading = false
    }

    /** The card's exit is over: the slot goes too (unless it was asked up again meanwhile). */
    private fun exited() {
        if (!ui.shown.targetState) visibility = GONE
    }

    /**
     * Poster [i] was tapped at [at]: the still ghost view is laid out right over it (inside this
     * slot, where the poster is now) and handed over for the zoom-out; without its place, the card.
     */
    private fun pick(i: Int, at: LayoutCoordinates?) {
        val cb = onPick ?: return
        if (at == null || !at.isAttached) {
            cb(i, this)
            return
        }
        val p = at.positionInWindow()
        val me = IntArray(2).also { getLocationInWindow(it) }
        val l = (p.x - me[0]).roundToInt()
        val t = (p.y - me[1]).roundToInt()
        ghost.layout(l, t, l + at.size.width, t + at.size.height)
        cb(i, ghost)
    }
}

/** The post-play card's sizes (dp). Pure: unit-tested. */
object PostPlayLayout {
    /** Posters on the card. */
    const val PICKS = 6
    const val PAD_DP = 16f
    /** Above the header: less, the × has its own padding. */
    const val TOP_PAD_DP = 12f
    const val GAP_DP = 8f
    const val HEADER_DP = 44f
    const val NOTE_DP = 18f
    const val ROW_TOP_DP = 10f
    /** "How was it?" and its three buttons, with the room above them. */
    const val RATE_DP = 48f
    /** Under each poster: its rating and the watched tick (off the art). */
    const val LABEL_DP = 20f
    /** Between the header and "Back to details" on the card without posters. */
    const val ROW_BOTTOM_DP = 14f
    /** "Back to details" (the CARD Play pill) and ×'s glass circle: 40dp (Lumora Cinematic). */
    const val BUTTON_DP = 40f
    /** Smaller than this a poster is a stamp: no posters there (see [tileDp]). */
    const val MIN_TILE_DP = 64f
    /** Wider than this the six get too big for a card over the picture (the unfolded screen). */
    const val MAX_TILE_DP = 104f
    /** The card's narrowest: room for the title, × and "Back to details". */
    const val MIN_CARD_DP = 300f

    /**
     * Everything on the card with posters but the posters, top to bottom ("Back to details" sits
     * in the header beside x there; the line under each poster holds its rating and tick).
     */
    fun chromeDp(note: Boolean): Float =
        TOP_PAD_DP + HEADER_DP + (if (note) NOTE_DP else 0f) + RATE_DP + ROW_TOP_DP + LABEL_DP + PAD_DP

    /**
     * A poster's width for a card at most [maxW] wide and [maxH] tall with [chrome] of the rest;
     * 2:3 posters. Null: smaller than [MIN_TILE_DP] would be needed.
     */
    fun tileDp(maxW: Float, maxH: Float, chrome: Float): Float? {
        val byWidth = (maxW - 2 * PAD_DP - (PICKS - 1) * GAP_DP) / PICKS
        val byHeight = (maxH - chrome) / 1.5f
        val w = minOf(byWidth, byHeight, MAX_TILE_DP)
        return w.takeIf { it >= MIN_TILE_DP }
    }

    /** The card's width: the six posters and the padding around them, never under [MIN_CARD_DP] or over [maxW]. */
    fun cardDp(tile: Float?, maxW: Float): Float {
        val posters = tile?.let { PICKS * it + (PICKS - 1) * GAP_DP + 2 * PAD_DP } ?: 0f
        return maxOf(posters, MIN_CARD_DP).coerceAtMost(maxW)
    }
}
