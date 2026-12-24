package com.fahadali.lumora.tv.player

import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.data.taste.Rating
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TvArt
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvPill
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Because you watched <film>" in a film's credits (R3-09, T56; Netflix / NuvioTV post-play).
 * The picks come from the related engine ([picksFor]: the profile's own similar lists, else the
 * content-ranked fallback), minus what this profile watched or is watching.
 *
 * LOOK (check on the emulator; R3-11 wires it): an OPAQUE card ([TvColors.SURFACE], 20dp corners,
 * no shadow, no scrim) at the bottom end, 48dp in: the heading ([heading], 17sp TEXT), up to three
 * landscape cards in 16:9 (240dp wide, less when the screen is narrower; TvFocus.card: scale and a
 * white outline) each with its title (15sp TEXT) and a line ("2021 · Sci-Fi · IMDb 7.8", 14sp TEXT2)
 * under it, then a "Back to details" pill. A card shows the pick's wide backdrop (MetaHub's small
 * one, card size) when it has one, else its logo on [TvColors.SURFACE_HI], else its name: never a
 * poster as a backdrop (CLAUDE.md). The backdrops load when the card shows (on screen), never
 * before; the logos were warmed by [picksFor]. It slides in from the end edge (220 ms).
 *
 * FOCUS: it takes focus when it shows (the first card), traps it (arrows that would leave are
 * eaten) and gives it back when it goes. OK on a card: onOpen(pick); on the pill: onBack; Back:
 * onDismiss and it hides. onOpen / onBack leave it up (the player finishes); call [hide] if not.
 * Cards are keyed by url: the same picks again rebind nothing.
 *
 * BACK reaches it through the activity's OnBackPressedDispatcher (it adds its own callback while
 * shown, newest first): the player must not eat KEYCODE_BACK in onKeyDown while [isShown].
 *
 * Its view goes into [host] when constructed (on top of what is there). Safe in any order; no
 * picks: no card.
 */
class TvPostPlayCard(private val activity: ComponentActivity, private val host: FrameLayout) {

    /** A pick: its transient row ([ch], for TvDetailsActivity.intent), its card art and its line. */
    data class Pick(val ch: ChannelEntity, val wide: String?, val logo: String?, val line: String?)

    private val ctx = host.context
    private var up = false
    private var picks: List<Pick> = emptyList()
    private var boundKeys: List<String>? = null
    private var onOpen: ((Pick) -> Unit)? = null
    private var onBack: (() -> Unit)? = null
    private var onDismiss: (() -> Unit)? = null
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null
    private var lastTile = 0
    private val back = TvParts.BackKey(activity) { dismiss() }

    val isShown: Boolean get() = up

    private val headingView = ctx.tvText(17f, TvColors.TEXT, bold = true)

    private inner class Tile(val index: Int) {
        val wide = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val logo = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val name = ctx.tvText(16f, TvColors.TEXT2, bold = true, lines = 3).apply { gravity = Gravity.CENTER }
        val frame = FrameLayout(ctx).apply {
            background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::card).apply { cornerRadius = ctx.dp(12).toFloat() }
            clipToOutline = true
            addView(name, FrameLayout.LayoutParams(-1, -1).apply { val m = ctx.dp(14); setMargins(m, m, m, m) })
            addView(logo, FrameLayout.LayoutParams(-1, -1).apply { val m = ctx.dp(22); setMargins(m, m, m, m) })
            addView(wide, FrameLayout.LayoutParams(-1, -1))
        }
        val title = ctx.tvText(15f, TvColors.TEXT, bold = true)
        val line = ctx.tvText(14f, TvColors.TEXT2)
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(frame, LinearLayout.LayoutParams(ctx.dp(TILE_W_DP), ctx.dp(TILE_W_DP) * 9 / 16))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(12) })
            addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(4) })
        }
        var pick: Pick? = null

        init {
            TvFocus.card(frame, radiusDp = 12f, scale = 1.06f) { has -> if (has) lastTile = index }
            frame.setOnClickListener { pick?.let { p -> onOpen?.invoke(p) } }
            frame.setOnKeyListener { v, code, e ->
                if (code == KeyEvent.KEYCODE_DPAD_DOWN && e.action == KeyEvent.ACTION_DOWN) {
                    backPill.requestFocus()
                    true
                } else TvParts.edge(v, code, e, card)
            }
        }

        fun bind(p: Pick) {
            pick = p
            val label = Titles.clean(p.ch.name)
            frame.contentDescription = listOfNotNull(label, p.line).joinToString(", ")
            name.text = label
            title.text = label
            line.text = p.line
            line.isVisible = !p.line.isNullOrBlank()
            clearArt()
            // The backdrop first (on screen now: it loads at once); its logo, then its name, while it comes or when it fails.
            showLogo(p)
            val url = p.wide
            if (!url.isNullOrBlank()) wide.load(url) {
                size(WIDE_W_PX, WIDE_H_PX)
                scale(Scale.FILL)
                precision(Precision.INEXACT)
                crossfade(false)
                listener(
                    onSuccess = { _, _ -> if (pick === p) { logo.isVisible = false; name.isVisible = false } },
                    onError = { _, _ -> wide.setImageDrawable(null) },
                )
            }
        }

        private fun showLogo(p: Pick) {
            name.isVisible = true
            logo.isVisible = true
            TvArt.loadLogo(logo, p.logo) { ok ->
                if (pick !== p) return@loadLogo
                logo.isVisible = ok
                name.isVisible = !ok && wide.drawable == null
            }
        }

        fun clearArt() {
            wide.dispose()
            wide.setImageDrawable(null)
            logo.dispose()
            logo.setImageDrawable(null)
        }

        fun size(w: Int) {
            val lp = frame.layoutParams
            if (lp.width != w) {
                lp.width = w
                lp.height = w * 9 / 16
                frame.layoutParams = lp
            }
            val clp = column.layoutParams
            if (clp != null && clp.width != w) {
                clp.width = w
                column.layoutParams = clp
            }
        }
    }

    private val tiles = List(PICKS) { Tile(it) }

    private val tileRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        clipToPadding = false
        tiles.forEachIndexed { i, t ->
            addView(t.column, LinearLayout.LayoutParams(ctx.dp(TILE_W_DP), -2).apply { if (i > 0) marginStart = ctx.dp(GAP_DP) })
        }
    }

    private val backPill: TextView = ctx.tvPill(ctx.getString(R.string.tv_r3pp_back_to_details), R.drawable.tv_ic_info).apply {
        setOnClickListener { onBack?.invoke() }
        upToTiles()
    }

    private fun View.upToTiles() = setOnKeyListener { v, code, e ->
        if (code == KeyEvent.KEYCODE_DPAD_UP && e.action == KeyEvent.ACTION_DOWN) {
            (tiles.getOrNull(lastTile)?.takeIf { it.column.isVisible } ?: tiles.first()).frame.requestFocus()
            true
        } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT && v === foot.getChildAt(foot.childCount - 1)) {
            true // The row's end: it went up to a film.
        } else TvParts.edge(v, code, e, card)
    }

    /** "Back to details", then "How was it?": the answer given is lit, and a second OK takes it back. */
    private val foot = com.fahadali.lumora.tv.TvHaloRow(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(backPill, LinearLayout.LayoutParams(-2, ctx.dp(52)))
    }
    private var rating: Rating? = null
    private var onRate: ((Rating?) -> Unit)? = null

    private fun showRating(now: Rating?) {
        val at = (1 until foot.childCount).firstOrNull { foot.getChildAt(it).isFocused }
        // The first pill holds the focus while the answers are made again (a removed one loses it to anything).
        if (at != null) backPill.requestFocus()
        while (foot.childCount > 1) foot.removeViewAt(1)
        rating = now
        for ((r, label, icon) in ANSWERS) {
            val pill = ctx.tvPill(ctx.getString(label), icon, primary = r == now, accent = com.fahadali.lumora.tv.TvLight.accent).apply {
                setOnClickListener {
                    val next = r.takeIf { it != rating }
                    onRate?.invoke(next)
                    showRating(next)
                }
                upToTiles()
            }
            foot.addView(pill, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { marginStart = ctx.dp(12) })
        }
        if (at != null) foot.getChildAt(at)?.requestFocus()
    }

    private val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply { cornerRadius = ctx.dp(20).toFloat() }
        setPadding(ctx.dp(PAD_DP), ctx.dp(22), ctx.dp(PAD_DP), ctx.dp(24))
        clipChildren = false
        clipToPadding = false
        isClickable = true
        visibility = View.GONE
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(headingView, LinearLayout.LayoutParams(-1, -2))
        addView(tileRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(16) })
        addView(foot, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { topMargin = ctx.dp(20) })
    }

    init {
        host.addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = ctx.dp(EDGE_DP)
            bottomMargin = ctx.dp(EDGE_DP)
        })
    }

    /**
     * Shows [picks] (the first three) under [heading]. OK on a card -> [onOpen], "Back to details"
     * -> [onBack], Back -> [onDismiss] (after it hides). No picks: no card (and one up goes).
     */
    fun show(heading: CharSequence, picks: List<Pick>, onOpen: (Pick) -> Unit, onBack: () -> Unit, onDismiss: () -> Unit,
             rated: Rating? = null, onRate: (Rating?) -> Unit = {}) {
        this.onRate = onRate
        if (!up) showRating(rated)
        this.onOpen = onOpen
        this.onBack = onBack
        this.onDismiss = onDismiss
        val shown = picks.distinctBy { it.ch.url }.take(PICKS)
        if (shown.isEmpty()) {
            hide()
            return
        }
        headingView.text = heading
        this.picks = shown
        val keys = shown.map { it.ch.url }
        sizeTiles()
        if (keys != boundKeys) {
            boundKeys = keys
            tiles.forEachIndexed { i, t ->
                val p = shown.getOrNull(i)
                t.column.isVisible = p != null
                t.frame.isFocusable = p != null
                if (p != null) t.bind(p) else { t.pick = null; t.clearArt() }
            }
            lastTile = lastTile.coerceAtMost(shown.lastIndex)
            // Fewer picks than before under the remote: focus stays on the card.
            if (up && card.findFocus() == null) tiles.first().frame.requestFocus()
        }
        if (up) return
        up = true
        opener = host.findFocus()?.takeIf { !TvParts.inside(it, card) }
        releaseTrap?.invoke()
        releaseTrap = RemoteFocus.trap(host, card)
        back.arm()
        card.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        TvParts.slideIn(card, ctx.dp(TILE_W_DP * PICKS))
        lastTile = 0
        if (!tiles.first().frame.requestFocus()) card.post { if (up) tiles.first().frame.requestFocus() }
    }

    /** Takes it away (no callback); focus goes back to where it was. Safe when not shown. */
    fun hide() {
        if (!up) return
        up = false
        back.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        // Out of reach first (it is still on screen while it slides away), then focus goes back.
        card.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (o != null && o.isShown) o.requestFocus() else card.findFocus()?.clearFocus()
        TvParts.slideOut(card, stillWanted = { up }) {
            if (up) return@slideOut
            // Gone: the pictures are let go (shown again, they load again).
            tiles.forEach { it.clearArt() }
            boundKeys = null
        }
    }

    private fun dismiss() {
        val cb = onDismiss
        hide()
        cb?.invoke()
    }

    /** Card width from the screen: three cards and their gaps inside the card, the card 48dp in. */
    private fun sizeTiles() {
        val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val room = screen - 2 * ctx.dp(EDGE_DP) - 2 * ctx.dp(PAD_DP) - (PICKS - 1) * ctx.dp(GAP_DP)
        val w = minOf(ctx.dp(TILE_W_DP), room / PICKS).coerceAtLeast(ctx.dp(120))
        tiles.forEach { it.size(w) }
    }

    companion object {
        /** "Because you watched Dune". */
        fun heading(context: Context, title: CharSequence): CharSequence =
            context.getString(R.string.tv_r3pp_because_you_watched, Titles.clean(title.toString()))

        /**
         * Three titles like [meta]'s for profile [playlistId] ([Related]: the row kept from an
         * earlier visit when it still has three, else asked for now), minus the title itself and
         * what this profile watched or is watching, with their card art; their logos are warmed
         * (ArtPrefetch.logoRequest bounds), their backdrops are not (they load when the card shows).
         * Empty when nothing answered or nothing is related: then there is no card. Call it off the
         * loading path (after READY); it never throws but for cancellation.
         */
        suspend fun picksFor(app: LumoraApp, playlistId: Long, meta: Meta): List<Pick> {
            val t = PerfLog.now()
            val p = meta.preview
            val seedKey = Stremio.key(p.type, p.id)
            return try {
                val engine = Related.engine(app, playlistId)
                val exclude = Related.defaultExclude(app, playlistId)
                val seedImdb = (meta.imdbId ?: p.imdbId)?.let { Stremio.key(p.type, it) }
                fun usable(m: MetaPreview): Boolean {
                    val key = Stremio.key(m.type, m.id)
                    val imdb = m.imdbId?.let { Stremio.key(m.type, it) }
                    if (key == seedKey || key == seedImdb || key in exclude) return false
                    return imdb == null || (imdb != seedKey && imdb != seedImdb && imdb !in exclude)
                }
                val saved = withContext(Dispatchers.IO) { engine.cached(seedKey) }?.filter(::usable)
                // Asked for a full row (it is kept for the title page too, which needs more than three).
                val found = if (saved != null && saved.size >= PICKS) saved
                else engine.forTitle(meta, exclude, ASK_LIMIT, app.isMetered())?.filter(::usable) ?: saved
                val picks = found.orEmpty().distinctBy { Stremio.key(it.type, it.id) }.take(PICKS)
                    .mapIndexed { i, m -> pickOf(app, playlistId, m, i) }
                picks.forEach { pick -> ArtPrefetch.logo(app, pick.logo) }
                PerfLog.log("tv post-play $seedKey: ${picks.size} picks${if (saved != null && saved.size >= PICKS) " (saved row)" else ""}, +${PerfLog.now() - t}ms")
                picks
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TvPostPlay", "no picks for $seedKey", e)
                emptyList()
            }
        }

        private fun pickOf(context: Context, playlistId: Long, m: MetaPreview, i: Int): Pick {
            val ch = m.toTransientRow(playlistId, i)
            val key = ch.url
            val imdb = TitleArt.imdbId(key) ?: m.imdbId?.takeIf { it.startsWith("tt") }
            // Card size (MetaHub's small background, ~20 KB) for IMDb titles; else the addon's own.
            val wide = imdb?.let { TvArt.backdropSmall(Stremio.key(m.type, it)) } ?: TitleArt.backdrop(key, m.background)
            val logo = TitleArt.logo(key, m.logo) ?: imdb?.let(TitleArt::metahubLogo)
            val year = m.releaseInfo?.let { Regex("""\d{4}""").find(it)?.value }
            val rating = m.imdbRating?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
                ?.let { context.getString(R.string.tv_r3pp_imdb, it) }
            val line = listOfNotNull(year, m.genres.firstOrNull()?.takeIf { it.isNotBlank() }, rating)
                .joinToString(" · ").takeIf { it.isNotEmpty() }
            return Pick(ch, wide, logo, line)
        }

        private val ANSWERS = listOf(
            Triple(Rating.LOVED, R.string.rate_loved, R.drawable.tv_ic_loved),
            Triple(Rating.FINE, R.string.rate_fine, R.drawable.tv_ic_fine),
            Triple(Rating.NOT_FOR_ME, R.string.not_for_me, R.drawable.tv_ic_not_for_me),
        )

        private const val PICKS = 3
        /** The engine is asked for a full row (the title page's size), of which three are shown. */
        private const val ASK_LIMIT = 20
        private const val TILE_W_DP = 240
        private const val GAP_DP = 20
        private const val PAD_DP = 28
        private const val EDGE_DP = 48
        private const val WIDE_W_PX = 480
        private const val WIDE_H_PX = 270
    }
}
