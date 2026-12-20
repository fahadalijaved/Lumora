package com.fahadali.lumora.ui.common

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.CineType
import kotlin.math.roundToInt

/**
 * One badge vocabulary for every artwork tile (P69): Home cards, the poster grids, the related grid
 * and search mark the same thing the same way, in the same place.
 *
 *  - top-start: ONE status pill ([Status], highest priority wins: LIVE > NEW EPISODE > TOP 10 > NEW);
 *  - top-end: the My List bookmark disc;
 *  - bottom-start: the rating pill ("★ 8.5");
 *  - bottom-end: the watched tick;
 *  - bottom: an inset 3dp progress bar over a baked 32dp shade (bg_r2_tile_scrim), so it reads on
 *    bright art and isn't clipped by the tile's 8dp corner (Lumora Cinematic, CineArt.RADIUS_DP).
 *
 * Every bind sets visibility, text, background and content description, and resets what it doesn't
 * use: holders are recycled, and a badge of the title shown before must never stay behind (the
 * watched tick leaked like that once). Tiles under [COMPACT_DP] wide get the small badges (10sp,
 * 4dp from the edges); pass `compact` when the host knows the width, or it is read off the tile.
 * No elevation shadows: the scrim and the pills' own fill carry the contrast.
 *
 * The phone's Compose screens draw the status badge with `LumoraStatusPill` (ui/m3e/components/
 * LumoraTiles.kt), the ONE badge on posters, wide cards, the Continue card and the title page's
 * callout: a full pill, labelMedium SemiBold; state news (NEW EPISODE, premieres) in capitals on the
 * state colour (colorScheme.primary / onPrimary), quiet facts on black 60% in white. What is left
 * here is the shared vocabulary ([Status], [pick], [compact]) and the View binders.
 *
 * The bar and the bottom badges don't share a tile: a Continue-watching tile has the bar (no
 * rating), a catalog tile the rating and the tick (a finished title keeps no resume point).
 */
object TileBadges {

    enum class Status { LIVE, NEW_EPISODE, TOP10, NEW }

    /** Tiles narrower than this (dp) get the small badges. */
    const val COMPACT_DP = 100f

    /**
     * The LIVE pill's red (the others are the black scrim). The pill itself reads @color/cine_live, the
     * same value; this stays for code that tints with it.
     */
    const val LIVE_RED = 0xFFE5484D.toInt()

    private const val TEXT_SP = 11f
    private const val TEXT_SP_COMPACT = 11f
    private const val EDGE_DP = 6
    private const val EDGE_DP_COMPACT = 4
    private const val DISC_DP = 22
    private const val DISC_DP_COMPACT = 18
    private const val BAR_DP = 3
    private const val BAR_SIDE_DP = 8
    private const val BAR_SIDE_DP_COMPACT = 6

    /**
     * Lumora's Roboto Flex at weight 600 (Lumora Cinematic's CHIP weight; BOLD below API 28).
     * CineType caches it.
     */
    private val bold: Typeface get() = CineType.typeface(600)

    /** The one status a tile shows, highest priority first; null: none. */
    fun pick(live: Boolean = false, newEpisode: Boolean = false, top10: Boolean = false, isNew: Boolean = false): Status? = when {
        live -> Status.LIVE
        newEpisode -> Status.NEW_EPISODE
        top10 -> Status.TOP10
        isNew -> Status.NEW
        else -> null
    }

    /** A tile [frameWidthPx] wide takes the small badges (unknown width, 0: the normal ones). */
    fun compact(frameWidthPx: Int, density: Float): Boolean =
        frameWidthPx > 0 && density > 0f && frameWidthPx / density < COMPACT_DP

    /**
     * The status pill: [status]'s label (or [label], e.g. "NEW · 3"). One badge style
     * (docs/DESIGN_ONE_SYSTEM.md): white 11sp on a black 60% scrim, like the rating; only LIVE keeps
     * its red. No palette, and nothing follows the LumenHost (a per-frame tint on every bound badge,
     * invisible pages too, was one of the sluggish paths). Null: hidden.
     */
    fun bindStatus(pill: TextView, status: Status?, label: CharSequence? = null, compact: Boolean? = null) {
        pill.setTag(R.id.r2k_badge_status, status)
        if (status == null) {
            hide(pill)
            return
        }
        val ctx = pill.context
        val text = label?.takeIf { it.isNotBlank() } ?: ctx.getString(labelOf(status))
        pill.text = text
        pill.contentDescription = text
        if (status == Status.LIVE) {
            pill.setBackgroundResource(R.drawable.bg_r2_status_pill)
            val red = ContextCompat.getColor(ctx, R.color.cine_live)
            if (pill.backgroundTintList?.defaultColor != red) pill.backgroundTintList = ColorStateList.valueOf(red)
        } else {
            pill.setBackgroundResource(R.drawable.bg_r2_rating_pill)
            if (pill.backgroundTintList != null) pill.backgroundTintList = null
        }
        stylePill(pill, isCompact(pill, compact), caps = true)
        pill.visibility = View.VISIBLE
    }

    /** The rating pill: [rating] as [ratingLabel] shows it ("★ 8.5"); missing / zero: hidden. */
    fun bindRating(pill: TextView, rating: String?, compact: Boolean? = null) {
        val text = ratingLabel(rating)
        if (text == null) {
            hide(pill)
            return
        }
        pill.text = text
        pill.contentDescription = pill.context.getString(R.string.r2k_badge_rating, text.removePrefix("★").trim())
        pill.setBackgroundResource(R.drawable.bg_r2_rating_pill)
        if (pill.backgroundTintList != null) pill.backgroundTintList = null
        stylePill(pill, isCompact(pill, compact), caps = false)
        pill.visibility = View.VISIBLE
    }

    /** The My List bookmark disc (replaces the old yellow star). */
    fun bindMyList(view: ImageView, on: Boolean, compact: Boolean? = null) =
        bindDisc(view, on, R.drawable.bg_r2_mylist_disc, R.string.r2k_badge_my_list, compact)

    /** The watched tick. */
    fun bindWatched(view: ImageView, on: Boolean, compact: Boolean? = null) =
        bindDisc(view, on, R.drawable.ic_watched_tick, R.string.r2k_badge_watched, compact)

    /**
     * Watch progress, [fraction] 0..1 (null: none, e.g. Up next or not started): the inset 3dp bar
     * in the accent, and [scrim] (the baked bottom shade that is there for the bar; null: none)
     * shown with it. The layout gives the bar `r2_tile_progress` as its progress drawable.
     */
    fun bindProgress(bar: ProgressBar, scrim: View?, fraction: Float?, compact: Boolean? = null) {
        val f = fraction?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f)
        if (f == null) {
            bar.visibility = View.GONE
            bar.contentDescription = null
            scrim?.visibility = View.GONE
            return
        }
        val ctx = bar.context
        if (bar.isIndeterminate) bar.isIndeterminate = false
        if (bar.max != PROGRESS_MAX) bar.max = PROGRESS_MAX
        bar.progress = (f * PROGRESS_MAX).roundToInt()
        // On art: the title palette's glow (E), the neutral graphite's without one.
        val accent = com.fahadali.lumora.ui.lumen.Lumen.art(ctx).glow
        if (bar.progressTintList?.defaultColor != accent) bar.progressTintList = ColorStateList.valueOf(accent)
        // The drawable's own light track: an old layout's grey tint would hide it on dark art.
        if (bar.progressBackgroundTintList != null) bar.progressBackgroundTintList = null
        val d = ctx.resources.displayMetrics.density
        val side = ((if (isCompact(bar, compact)) BAR_SIDE_DP_COMPACT else BAR_SIDE_DP) * d).roundToInt()
        (bar.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            val h = (BAR_DP * d).roundToInt()
            if (lp.height != h || lp.marginStart != side || lp.marginEnd != side || lp.bottomMargin != side) {
                lp.height = h
                lp.marginStart = side
                lp.marginEnd = side
                lp.bottomMargin = side
                bar.layoutParams = lp
            }
        }
        bar.contentDescription = ctx.getString(R.string.r2k_badge_progress, (f * 100).roundToInt())
        bar.visibility = View.VISIBLE
        scrim?.let { s ->
            if (s.background == null) s.setBackgroundResource(R.drawable.bg_r2_tile_scrim)
            s.visibility = View.VISIBLE
        }
    }

    private const val PROGRESS_MAX = 1000

    private fun labelOf(status: Status): Int = when (status) {
        Status.LIVE -> R.string.r2k_badge_live
        Status.NEW_EPISODE -> R.string.r2k_badge_new_episode
        Status.TOP10 -> R.string.r2k_badge_top10
        Status.NEW -> R.string.r2k_badge_new
    }

    private fun hide(pill: TextView) {
        pill.visibility = View.GONE
        pill.text = null
        pill.contentDescription = null
    }

    private fun bindDisc(view: ImageView, on: Boolean, image: Int, description: Int, compact: Boolean?) {
        if (!on) {
            view.visibility = View.GONE
            view.contentDescription = null
            return
        }
        if (view.getTag(R.id.r2k_badge_image) != image) {
            view.setImageResource(image)
            view.setTag(R.id.r2k_badge_image, image)
        }
        // An old layout's tint (the yellow star) or a shadow must not reach the new badge.
        ImageViewCompat.setImageTintList(view, null)
        view.elevation = 0f
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        view.setPadding(0, 0, 0, 0)
        val small = isCompact(view, compact)
        val d = view.resources.displayMetrics.density
        val size = ((if (small) DISC_DP_COMPACT else DISC_DP) * d).roundToInt()
        val edge = ((if (small) EDGE_DP_COMPACT else EDGE_DP) * d).roundToInt()
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            if (lp.width != size || lp.height != size || !edges(lp, edge)) {
                lp.width = size
                lp.height = size
                setEdges(lp, edge)
                view.layoutParams = lp
            }
        }
        view.contentDescription = view.context.getString(description)
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        view.visibility = View.VISIBLE
    }

    /** Text, padding, margins and face of a pill, the same on every tile. */
    private fun stylePill(pill: TextView, small: Boolean, caps: Boolean) {
        val d = pill.resources.displayMetrics.density
        pill.setTextColor(Color.WHITE)
        pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (small) TEXT_SP_COMPACT else TEXT_SP)
        pill.typeface = bold
        // The labels are capitals already; the rating ("★ 8.5") isn't, so no textAllCaps here.
        pill.letterSpacing = if (caps) 0.04f else 0f
        pill.includeFontPadding = false
        if (pill.maxLines != 1) pill.maxLines = 1
        if (pill.shadowRadius != 0f) pill.setShadowLayer(0f, 0f, 0f, 0)
        pill.elevation = 0f
        val h = ((if (small) 4f else 6f) * d).roundToInt()
        val v = ((if (small) 1.5f else 2f) * d).roundToInt()
        pill.setPadding(h, v, h, v)
        val edge = ((if (small) EDGE_DP_COMPACT else EDGE_DP) * d).roundToInt()
        (pill.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            if (!edges(lp, edge)) {
                setEdges(lp, edge)
                pill.layoutParams = lp
            }
        }
    }

    private fun edges(lp: ViewGroup.MarginLayoutParams, px: Int) =
        lp.marginStart == px && lp.marginEnd == px && lp.topMargin == px && lp.bottomMargin == px

    private fun setEdges(lp: ViewGroup.MarginLayoutParams, px: Int) {
        lp.marginStart = px
        lp.marginEnd = px
        lp.topMargin = px
        lp.bottomMargin = px
    }

    /** [compact] as given, else read off the tile the badge sits on (its set width, or its laid-out one). */
    private fun isCompact(v: View, compact: Boolean?): Boolean {
        if (compact != null) return compact
        val frame = v.parent as? View ?: return false
        val w = frame.layoutParams?.width?.takeIf { it > 0 } ?: frame.width
        return compact(w, v.resources.displayMetrics.density)
    }
}
