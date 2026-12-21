package com.fahadali.lumora.ui.common

/**
 * The shell's colours (docs/DESIGN_ONE_SYSTEM.md 1 and 4), pure so they are unit-tested
 * (ShellPaletteTest). Chrome is monochrome: one ink (white in dark mode, near-black #0E0E12 in
 * light mode) at a few fixed strengths. The title's colour only ever reaches the shell through the
 * page's deep colour under the bottom bar and the top band (the "light", never a control).
 */
internal object ShellPalette {
    const val INK_DARK = -0x1 // 0xFFFFFFFF
    const val INK_LIGHT = -0xf1f1ee // 0xFF0E0E12

    /** Secondary ink (body, meta, a search field's hint). */
    const val SECONDARY = 0.70f

    /** Tertiary ink. */
    const val TERTIARY = 0.50f

    /** Fills (secondary buttons, tags, the search field in dark mode) and their pressed state. */
    const val FILL = 0.12f
    const val FILL_PRESSED = 0.20f

    /** The search field's fill in light mode (black 6%: 12% read as a grey slab on the light page). */
    const val FILL_LIGHT_FIELD = 0.06f

    /** Hairlines (the avatar's ring, the band's line). */
    const val HAIRLINE = 0.10f

    /** The bottom bar: unselected tabs' ink. */
    const val TAB_REST = 0.60f

    /** The floating bar's lift over the page's deep colour, and its outline: dark, light. */
    const val FLOAT_LIFT = 0.09f
    const val FLOAT_LIFT_LIGHT = 0.72f
    const val FLOAT_OUTLINE = 0.16f
    const val FLOAT_OUTLINE_LIGHT = 0.10f

    fun ink(night: Boolean): Int = if (night) INK_DARK else INK_LIGHT

    fun secondary(night: Boolean): Int = ShellInk.withAlpha(ink(night), SECONDARY)

    fun tertiary(night: Boolean): Int = ShellInk.withAlpha(ink(night), TERTIARY)

    fun fill(night: Boolean): Int = ShellInk.withAlpha(ink(night), FILL)

    fun fillPressed(night: Boolean): Int = ShellInk.withAlpha(ink(night), FILL_PRESSED)

    fun hairline(night: Boolean): Int = ShellInk.withAlpha(ink(night), HAIRLINE)

    /** The search field's fill: white 12% (dark), black 6% (light), no stroke. */
    fun fieldFill(night: Boolean): Int =
        if (night) ShellInk.withAlpha(INK_DARK, FILL) else ShellInk.withAlpha(BLACK, FILL_LIGHT_FIELD)

    /** An unselected tab's icon and label. */
    fun tabRest(night: Boolean): Int = ShellInk.withAlpha(ink(night), TAB_REST)

    /** The selected tab's icon and label: the full ink (the selection under them is the page's accent). */
    fun tabSelected(night: Boolean): Int = ink(night)

    /**
     * The floating bar's own surface over the page's deep colour (opaque: nothing of the page ghosts
     * behind the names): a step lighter than the page in both themes, as a container raised off it.
     */
    fun floatFill(pageDeep: Int, night: Boolean): Int =
        ShellInk.over(ShellInk.withAlpha(INK_DARK, if (night) FLOAT_LIFT else FLOAT_LIFT_LIGHT), pageDeep or BLACK)

    /** Its 1dp outline: what keeps its shape over a dark picture as over the plain page. */
    fun floatOutline(night: Boolean): Int = ShellInk.withAlpha(ink(night), if (night) FLOAT_OUTLINE else FLOAT_OUTLINE_LIGHT)

    private const val BLACK = -0x1000000 // 0xFF000000
}

/**
 * The floating bottom bar's footprint (2026-12-21, the owner: "rounded floating bottombar", "matching
 * our hero cards shape"), pure so its numbers are tested (TabPillTest): M3E's floating toolbar, 64dp
 * tall, in from the page's sides by the hero card's own margin and with the hero card's corners, a
 * little above the gesture bar. Its tabs share its width equally, name under icon.
 */
internal object NavMetrics {
    /** The bar's own height, and once shrunk to its icons (its foot stays where it was). */
    const val BAR_DP = 64f
    const val COMPACT_DP = 48f

    /** Its corners: the hero card's (HeroCardRadius). */
    const val RADIUS_DP = 28f

    /** From the bar's outline to the selection inside it (whose corners are concentric with it). */
    const val PAD_DP = 6f

    /** In from the page's sides (the hero card's margin); a very narrow phone gives the tabs the room. */
    const val SIDE_DP = 16f
    const val SIDE_NARROW_DP = 8f
    const val NARROW_DP = 340f

    /** The air under it: over the gesture bar, and at least this much over the screen's edge. */
    const val GAP_DP = 8f
    const val GAP_MIN_DP = 16f

    /** The widest a tab gets (a wide window: the bar stays a group in the middle). */
    const val TAB_MAX_DP = 104f

    /** "Collapse to one": the pill's height. */
    const val PILL_DP = 56f

    /** From the bar's foot to the screen's bottom edge. */
    fun gapDp(insetDp: Float): Float = maxOf(insetDp.coerceAtLeast(0f) + GAP_DP, GAP_MIN_DP)

    /** The room the bar takes at the bottom of the screen, gesture bar included. */
    fun heightDp(insetDp: Float): Float = BAR_DP + gapDp(insetDp)

    fun sideDp(widthDp: Float): Float = if (widthDp < NARROW_DP) SIDE_NARROW_DP else SIDE_DP

    /** The bar's width on a page [widthDp] wide. */
    fun barWidthDp(widthDp: Float, tabs: Int): Float =
        if (tabs <= 0) 0f else minOf(widthDp - 2f * sideDp(widthDp), tabs * TAB_MAX_DP + 2f * PAD_DP).coerceAtLeast(0f)

    /** One tab's width on a page [widthDp] wide. */
    fun tabWidthDp(widthDp: Float, tabs: Int): Float =
        if (tabs <= 0) 0f else (barWidthDp(widthDp, tabs) - 2f * PAD_DP).coerceAtLeast(0f) / tabs
}

/**
 * Glide (XGram's, 2026-12-21): a finger along the bar carries the selection, one to one, and the
 * pages with it. A "place" is where the selection is, in tabs from the first (1.5: half way between
 * the second and the third). Pure, so its rules are tested (TabPillTest).
 */
internal object GlideRules {
    /** Thrown this fast along the bar (tabs per second), it goes on to the next tab. */
    const val FLING = 2f

    /** This close to a tab it is ON it: a throw from there doesn't count the tab as passed. */
    const val ON_TAB = 0.02f

    /** Pulled past the first or the last tab: how far the selection gives way at most (of a tab). */
    const val PULL = 0.35f
    const val PULL_EASE = 1.3f

    fun clamp(place: Float, tabs: Int): Float = place.coerceIn(0f, (tabs - 1).coerceAtLeast(0).toFloat())

    /** The tab a glide let go at [place], moving at [velocity] tabs per second, settles on. */
    fun target(place: Float, velocity: Float, tabs: Int): Int {
        val at = clamp(place, tabs)
        val near = Math.round(at)
        val on = kotlin.math.abs(at - near) <= ON_TAB
        return when {
            on -> near
            velocity >= FLING -> kotlin.math.ceil(at).toInt()
            velocity <= -FLING -> kotlin.math.floor(at).toInt()
            else -> near
        }
    }

    /** How far the selection gives way (in tabs) when pulled [past] an end (in tabs, signed). */
    fun give(past: Float): Float =
        if (past == 0f) 0f else kotlin.math.sign(past) * (1f - kotlin.math.exp(-kotlin.math.abs(past) * PULL_EASE)) * PULL

    /** How much the selection is on [tab] (1: right on it, 0: a tab or more away). */
    fun nearness(place: Float, tab: Int): Float = (1f - kotlin.math.abs(place - tab)).coerceIn(0f, 1f)

    /** Where [tab]'s page lies (px from its place) on a page [width] px wide. */
    fun pageOffset(place: Float, tab: Int, width: Int, rtl: Boolean): Float =
        (tab - place) * width * (if (rtl) -1f else 1f)
}

/**
 * The shell's colour arithmetic, pure so it is unit-tested (ShellInkTest): WCAG contrast and alpha
 * compositing. The shell's colours themselves are [ShellPalette]'s. (The Samsung frost numbers went
 * with the old frosted bar in W2-SHELL.)
 */
internal object ShellInk {
    /** WCAG AA for text and icons. */
    const val MIN_CONTRAST = 4.5

    /** [color] with its alpha set to [fraction] (0..1) of full. */
    fun withAlpha(color: Int, fraction: Float): Int =
        (color and 0x00FFFFFF) or ((fraction.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24)

    /** [top] painted over [bottom] (source-over). */
    fun over(top: Int, bottom: Int): Int {
        val ta = (top ushr 24) / 255f
        val ba = (bottom ushr 24) / 255f
        val outA = ta + ba * (1f - ta)
        if (outA <= 0f) return 0
        fun channel(shift: Int): Int {
            val t = ((top shr shift) and 0xFF) / 255f
            val b = ((bottom shr shift) and 0xFF) / 255f
            return (((t * ta + b * ba * (1f - ta)) / outA) * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
        return ((outA * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or
            (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** WCAG relative luminance (0..1) of a colour's RGB. */
    fun luminance(color: Int): Double {
        fun linear(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear((color shr 16) and 0xFF) + 0.7152 * linear((color shr 8) and 0xFF) + 0.0722 * linear(color and 0xFF)
    }

    /** WCAG contrast (1..21) of [fg] over [bg]; [bg] is made opaque, a see-through [fg] is laid on it first. */
    fun contrast(fg: Int, bg: Int): Double {
        val base = bg or OPAQUE
        val f = luminance(over(fg, base))
        val b = luminance(base)
        return (maxOf(f, b) + 0.05) / (minOf(f, b) + 0.05)
    }

    private const val OPAQUE = -0x1000000 // 0xFF000000
}

/**
 * How far the status bar's protection fills in behind the top strip on hero pages (P77), pure so
 * it is unit-tested (TabPillTest): it comes in only once the page's art has passed fully under the
 * strip, and it leaves with the strip when it tucks away on scroll.
 */
internal object HeroBand {
    /**
     * How far the band is in (0..1) for a page whose art ends at window y [artBottomPx]: 0 while
     * any of the art is still at or under the strip's band ([bandBottomPx]), then in over the
     * next [rampPx] of scroll.
     */
    fun progress(bandBottomPx: Int, artBottomPx: Int, rampPx: Float): Float {
        val past = (bandBottomPx - artBottomPx).toFloat()
        if (rampPx <= 0f) return if (past > 0f) 1f else 0f
        return (past / rampPx).coerceIn(0f, 1f)
    }

    /** How far the strip has tucked away up (0..1): [hideOffsetPx] (negative, up) over [fullPx]. */
    fun hideFraction(hideOffsetPx: Float, fullPx: Float): Float =
        if (fullPx <= 0f || hideOffsetPx >= 0f) 0f else (-hideOffsetPx / fullPx).coerceIn(0f, 1f)

    /** The band shown: the page's [heroBand], leaving with the strip; none without a button on it. */
    fun shown(heroBand: Float, hideFraction: Float, chipsThere: Boolean): Float =
        if (!chipsThere) 0f else heroBand.coerceIn(0f, 1f) * (1f - hideFraction.coerceIn(0f, 1f))
}
