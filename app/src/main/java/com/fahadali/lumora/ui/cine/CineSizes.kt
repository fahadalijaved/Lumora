package com.fahadali.lumora.ui.cine

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Every screen-dependent size of Lumora Cinematic (docs/DESIGN_CINEMATIC.md 2 and 4.5), as formulas
 * on the screen's width in dp (`Configuration.screenWidthDp`), never fixed widths (CLAUDE.md: three
 * fixed 140dp tiles overflowed the 384dp cover screen). Pure Kotlin, no Android: unit-tested in
 * CineSizesTest.
 *
 * Heights that need the screen's height take it as `displayMetrics.heightPixels / density` (the
 * whole display, as HeroCarousel measures it today), not `screenHeightDp` (which leaves out the
 * system bars).
 *
 * Reference screens: the Fold's cover screen, 384 x 896dp (COVER, 16dp inset), and unfolded,
 * 802 x 890dp (UNFOLDED, 24dp inset). The numbers in the KDoc below are for those two.
 */
object CineSizes {

    /** The gap between sibling tiles, chips and buttons: 8dp. */
    const val GAP_DP = 8f

    /** Widths from here up are UNFOLDED (dp). */
    const val UNFOLDED_MIN_DP = 600

    /** Widths from here up are LARGE (dp). */
    const val LARGE_MIN_DP = 840

    /** The most a CONTINUE card is ever wide: 560dp. */
    const val CONTINUE_MAX_DP = 560f

    /** A STILL (episode picture) is 128..220dp wide. */
    const val STILL_MIN_DP = 128f
    const val STILL_MAX_DP = 220f

    /**
     * The screen classes: COVER under 600dp (the Fold's cover screen, phones), UNFOLDED 600-839dp
     * (the Fold's inner screen), LARGE 840dp and up (tablets).
     */
    enum class Tier { COVER, UNFOLDED, LARGE }

    /**
     * The tile shapes (4.5): POSTER 2:3; FEATURED 2:3, bigger; RANKED a Top 10 card (numeral slot +
     * poster); WIDE 16:9 (Continue watching, trailers); LOGO channel plates (w x 0.625); CONTINUE the
     * Library's full-width 16:9 card; STILL an episode picture, 16:9.
     */
    enum class Tile { POSTER, FEATURED, RANKED, WIDE, LOGO, CONTINUE, STILL }

    /** A size in dp. */
    data class Size(val w: Float, val h: Float)

    /** [widthDp]'s class: COVER under 600, UNFOLDED 600-839, LARGE 840 and up. */
    fun tier(widthDp: Int): Tier = when {
        widthDp >= LARGE_MIN_DP -> Tier.LARGE
        widthDp >= UNFOLDED_MIN_DP -> Tier.UNFOLDED
        else -> Tier.COVER
    }

    /**
     * The page's side inset: 16dp (COVER), 24dp (UNFOLDED), 32dp (LARGE). The same number as
     * `PageInset.dp`. Settings pages and One UI card lists keep One UI's own 24dp.
     */
    fun insetDp(widthDp: Int): Int = when (tier(widthDp)) {
        Tier.COVER -> 16
        Tier.UNFOLDED -> 24
        Tier.LARGE -> 32
    }

    /**
     * How many tiles of a row are in view (cover / unfolded / large), so the next one always peeks:
     * POSTER 3.3 / 5.4 / 7.2, FEATURED 2.2 / 3.6 / 4.8, RANKED 1.7 / 2.8 / 3.8, WIDE 1.45 / 2.6 /
     * 3.4, LOGO 2.6 / 4.4 / 5.8. CONTINUE and STILL aren't sized by a count: 1.
     */
    fun visible(tile: Tile, widthDp: Int): Float {
        val t = tier(widthDp)
        fun pick(cover: Float, unfolded: Float, large: Float) = when (t) {
            Tier.COVER -> cover
            Tier.UNFOLDED -> unfolded
            Tier.LARGE -> large
        }
        return when (tile) {
            Tile.POSTER -> pick(3.3f, 5.4f, 7.2f)
            Tile.FEATURED -> pick(2.2f, 3.6f, 4.8f)
            Tile.RANKED -> pick(1.7f, 2.8f, 3.8f)
            Tile.WIDE -> pick(1.45f, 2.6f, 3.4f)
            Tile.LOGO -> pick(2.6f, 4.4f, 5.8f)
            Tile.CONTINUE, Tile.STILL -> 1f
        }
    }

    /**
     * A tile's size in dp.
     *
     * Row tiles (rows scroll under the screen's end edge, so only the START inset counts):
     * `w = (W - inset) / visible - 8`.
     *  - POSTER: w x 1.5. Cover 104 x 155, unfolded 136 x 204.
     *  - FEATURED: w x 1.5. Cover 159 x 239, unfolded 208 x 312.
     *  - RANKED: the POSTER inside a Top 10 card ([rankedCardWidth] / 1.5 wide, as tall as the card
     *    is wide). Cover 139 x 208, unfolded 180 x 270.
     *  - WIDE: w x 9/16. Cover 246 x 138, unfolded 291 x 164.
     *  - LOGO: w x 0.625. Cover 134 x 83.5, unfolded 169 x 105.5.
     *
     * Column tiles ([columnDp]: the content column, default `W - 2 x inset`):
     *  - CONTINUE: `min(column, 560)` x 9/16. Cover 352 x 198, unfolded 560 x 315.
     *  - STILL: `clamp(column x 0.38, 128, 220)` x 9/16. Cover 134 x 75.
     *
     * [insetDp] defaults to [insetDp] of the width; never negative.
     */
    fun tile(tile: Tile, widthDp: Int, insetDp: Int = this.insetDp(widthDp), columnDp: Float? = null): Size = when (tile) {
        Tile.POSTER, Tile.FEATURED -> rowWidth(tile, widthDp, insetDp).let { Size(it, it * 1.5f) }
        Tile.RANKED -> rankedCardWidth(widthDp, insetDp).let { Size(it / 1.5f, it) }
        Tile.WIDE -> rowWidth(tile, widthDp, insetDp).let { Size(it, it * 9f / 16f) }
        Tile.LOGO -> rowWidth(tile, widthDp, insetDp).let { Size(it, it * 0.625f) }
        Tile.CONTINUE -> {
            val w = min(column(widthDp, insetDp, columnDp), CONTINUE_MAX_DP)
            Size(w, w * 9f / 16f)
        }
        Tile.STILL -> {
            val w = (column(widthDp, insetDp, columnDp) * 0.38f).coerceIn(STILL_MIN_DP, STILL_MAX_DP)
            Size(w, w * 9f / 16f)
        }
    }

    /**
     * A Top 10 card's width (the numeral slot plus the poster that covers its end half, 1.5 x the
     * poster): `(W - inset) / visible - 8`. Cover 208dp, unfolded 270dp.
     */
    fun rankedCardWidth(widthDp: Int, insetDp: Int = this.insetDp(widthDp)): Float = rowWidth(Tile.RANKED, widthDp, insetDp)

    /**
     * Columns of a poster grid over [contentDp] of width: `max(2, floor((content + 8) / (min + 8)))`,
     * with the smallest tile 104dp on COVER and 128dp wider. Cover (352dp of content) 3 columns of
     * about 112dp; unfolded (754dp) 5 columns of about 144dp.
     */
    fun gridColumns(contentDp: Float, widthDp: Int): Int {
        val min = if (tier(widthDp) == Tier.COVER) 104f else 128f
        return max(2, floor((contentDp + GAP_DP) / (min + GAP_DP)).toInt())
    }

    /**
     * The Home hero's height, [heightDp] being `heightPixels / density`:
     *  - COVER: `min(H x 0.62, W x 1.45)` clamped to 420..640. 384 x 896: 555dp (62%).
     *  - UNFOLDED: `min(H x 0.56, W x 0.64)` clamped to 400..560. 802 x 890: 498dp.
     *  - LARGE: `min(H x 0.55, W x 0.5)` clamped to 400..600.
     *  - a window under [SHORT_WINDOW_DP]: at most `H - bottomDp` (never under 200).
     */
    fun heroHeightDp(widthDp: Int, heightDp: Float, bottomDp: Float = SHORT_BOTTOM_DP): Float {
        val base = when (tier(widthDp)) {
            Tier.COVER -> min(heightDp * 0.62f, widthDp * 1.45f).coerceIn(420f, 640f)
            Tier.UNFOLDED -> min(heightDp * 0.56f, widthDp * 0.64f).coerceIn(400f, 560f)
            Tier.LARGE -> min(heightDp * 0.55f, widthDp * 0.5f).coerceIn(400f, 600f)
        }
        // A short window (the cover screen turned sideways, 896 x 384): the clamps above made the
        // hero taller than the window and the tab bar covered its buttons. At most the window less
        // the bar and some air ([bottomDp]), so the buttons always sit above the bar.
        if (heightDp >= SHORT_WINDOW_DP) return base
        return min(base, max(SHORT_HERO_MIN_DP, heightDp - bottomDp))
    }

    /** A window shorter than this (dp) is "short": the hero and its logo are capped to it. */
    const val SHORT_WINDOW_DP = 480f

    /** Under a short hero: the floating tab bar (~64dp) and 24dp of air (the nav inset is added). */
    const val SHORT_BOTTOM_DP = 88f

    private const val SHORT_HERO_MIN_DP = 200f

    /** The hero's logo box in a window [heightDp] tall: a short one caps the logo at 25% of it. */
    fun heroLogoBox(columnDp: Float, widthDp: Int, heightDp: Float): Size {
        val box = logoBox(columnDp, widthDp, title = false)
        return if (heightDp >= SHORT_WINDOW_DP) box else Size(box.w, min(box.h, heightDp * 0.25f))
    }

    /**
     * The title page's dark header, [heightDp] being `heightPixels / density`:
     *  - COVER: `max(480, min(H x 0.64, 600))`. 384 x 896: 573dp.
     *  - UNFOLDED: `min(H x 0.56, 540)`, at least 400. 802 x 890: 498dp.
     *  - LARGE: `min(H x 0.6, 560)`.
     */
    fun titleHeaderHeightDp(widthDp: Int, heightDp: Float): Float = when (tier(widthDp)) {
        Tier.COVER -> max(480f, min(heightDp * 0.64f, 600f))
        Tier.UNFOLDED -> max(400f, min(heightDp * 0.56f, 540f))
        Tier.LARGE -> min(heightDp * 0.6f, 560f)
    }

    /**
     * How tall the title page's picture (the backdrop, or its soft stand-in) is drawn over
     * [artWidthDp] of width in a header [headerDp] tall: the header's height, but never more than
     * `width x` [TITLE_ART_MAX_RATIO], so a 16:9 backdrop always shows at least ~70% of its width.
     * Drawn as tall as the cover screen's header (384 x 896: 555dp), a centre crop kept only the
     * middle 39% of the picture (South Park lost Stan and most of Cartman, over 125dp of plain sky).
     * Cover 384 x 896: 307dp, the title block under it. Only the full-width picture (COVER) is
     * capped: wider, the picture stands beside the title column (unfolded 538 x 445dp, ~68% of a
     * 16:9 backdrop) and keeps the header's height. Never negative.
     */
    fun titleArtHeightDp(artWidthDp: Float, headerDp: Float): Float =
        max(0f, min(headerDp, artWidthDp * TITLE_ART_MAX_RATIO))

    /**
     * The title page's header on the cover screen, [fullDp] being [titleHeaderHeightDp]'s: no taller
     * than its picture ([artDp]) and what the title block needs under it. The picture was capped and
     * the header wasn't, so ~100dp of plain black stood between Inception's street and its name, and
     * Play sat below the middle of the screen (2026-12-21). The badge and a tall logo reach up over
     * the picture's faded foot. 384 x 896: 457dp (was 555).
     */
    fun titleCoverHeaderDp(fullDp: Float, artDp: Float): Float =
        if (artDp >= fullDp) fullDp else min(fullDp, artDp + TITLE_UNDER_ART_DP)

    /** How far the title page's header goes on under its picture (the cover screen). */
    const val TITLE_UNDER_ART_DP = 150f

    /** The tallest the title page's picture is, as a share of its width (5:4). */
    const val TITLE_ART_MAX_RATIO = 0.8f

    /**
     * The hero's and the title page's text / action column, start-aligned: COVER the full width less
     * the insets (352dp at 384); UNFOLDED `min(W x 0.5, 520)` (401dp at 802); LARGE
     * `min(W x 0.45, 560)`.
     */
    fun columnDp(widthDp: Int): Float = when (tier(widthDp)) {
        Tier.COVER -> max(0f, widthDp - 2f * insetDp(widthDp))
        Tier.UNFOLDED -> min(widthDp * 0.5f, 520f)
        Tier.LARGE -> min(widthDp * 0.45f, 560f)
    }

    /**
     * The clear-logo's box (FIT, start-aligned) in a [columnDp] column:
     *  - the hero ([title] false): `min(column x 0.62, 300)` wide, 96dp tall on COVER and 120dp
     *    wider. Cover: 218 x 96.
     *  - the title page ([title] true): `min(column x 0.7, 320)` x 100. Cover: 246 x 100.
     */
    fun logoBox(columnDp: Float, widthDp: Int, title: Boolean): Size =
        if (title) Size(min(columnDp * 0.7f, 320f), 100f)
        else Size(min(columnDp * 0.62f, 300f), if (tier(widthDp) == Tier.COVER) 96f else 120f)

    /** `(W - inset) / visible - 8`, never negative. */
    private fun rowWidth(tile: Tile, widthDp: Int, insetDp: Int): Float =
        max(0f, (widthDp - insetDp) / visible(tile, widthDp) - GAP_DP)

    /** [columnDp] when given, else the full width less both insets; never negative. */
    private fun column(widthDp: Int, insetDp: Int, columnDp: Float?): Float =
        max(0f, columnDp ?: (widthDp - 2f * insetDp))
}
