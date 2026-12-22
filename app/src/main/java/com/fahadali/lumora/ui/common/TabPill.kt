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

    /** The bottom bar: unselected tabs' ink (0.60 on the opaque bar; frosted, a bright poster can be behind it). */
    const val TAB_REST = 0.66f

    /** The selection's shape: the page's accent at this strength over the bar's surface. */
    const val TAB_INDICATOR = 0.27f

    /** The floating bar's lift over the page's deep colour, and its outline: dark, light. */
    const val FLOAT_LIFT = 0.09f
    const val FLOAT_LIFT_LIGHT = 0.72f
    const val FLOAT_OUTLINE = 0.16f
    const val FLOAT_OUTLINE_LIGHT = 0.10f

    /**
     * The frosted bar (2026-12-22): its surface ([floatFill]) at this strength over the blurred page,
     * and the page behind it at this much of its range (toward black in dark mode, white in light)
     * with its colours a little stronger ([frostMatrix]). Together they keep every name at 4.5:1 or
     * more over ANY picture, pure white and pure black included (ShellPaletteTest).
     */
    const val FROST_FILL = 0.64f
    const val FROST_RANGE = 0.42f
    const val FROST_RANGE_LIGHT = 0.5f
    const val FROST_COLOUR = 1.8f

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
     * The floating bar's own surface over the page's deep colour, opaque (frosted it is laid at
     * [FROST_FILL] over the blurred page): a step lighter than the page in both themes, as a
     * container raised off it.
     */
    fun floatFill(pageDeep: Int, night: Boolean): Int =
        ShellInk.over(ShellInk.withAlpha(INK_DARK, if (night) FLOAT_LIFT else FLOAT_LIFT_LIGHT), pageDeep or BLACK)

    /** What the blur's colours go through, as a 4 x 5 colour matrix (offsets in 0..255). */
    fun frostMatrix(night: Boolean): FloatArray {
        val s = FROST_COLOUR
        val k = if (night) FROST_RANGE else FROST_RANGE_LIGHT
        val add = if (night) 0f else 255f * (1f - k)
        val r = LUMA_R * (1f - s)
        val g = LUMA_G * (1f - s)
        val b = LUMA_B * (1f - s)
        return floatArrayOf(
            k * (r + s), k * g, k * b, 0f, add,
            k * r, k * (g + s), k * b, 0f, add,
            k * r, k * g, k * (b + s), 0f, add,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private const val LUMA_R = 0.213f
    private const val LUMA_G = 0.715f
    private const val LUMA_B = 0.072f

    /** Its 1dp outline: what keeps its shape over a dark picture as over the plain page. */
    fun floatOutline(night: Boolean): Int = ShellInk.withAlpha(ink(night), if (night) FLOAT_OUTLINE else FLOAT_OUTLINE_LIGHT)

    private const val BLACK = -0x1000000 // 0xFF000000
}

/**
 * The floating bottom bar's footprint (2026-12-21, the owner: "rounded floating bottombar"), pure so
 * its numbers are tested (TabPillTest): M3E's floating toolbar, 64dp tall, in from the page's sides by
 * the hero card's own margin, a little above the gesture bar, a full pill (2026-12-22, the owner: "as
 * rounded as" Claude Duet's; the hero card's 28dp corners before). Its tabs share its width equally,
 * name under icon.
 */
internal object NavMetrics {
    /** The bar's own height, and once shrunk to its icons (its foot stays where it was). */
    const val BAR_DP = 64f
    const val COMPACT_DP = 48f

    /** Its corners: half its height, a full pill. */
    const val RADIUS_DP = BAR_DP / 2f

    /** From the bar's outline to the selection inside it (a pill too, concentric with the bar). */
    const val PAD_DP = 6f

    /** In from the page's sides while its tabs are at ease: the hero card's margin. */
    const val SIDE_DP = 16f

    /** The least it keeps beside it, once its tabs need the room: the same air as under it ([GAP_DP]). */
    const val SIDE_MIN_DP = 8f

    /** A tab with this much is at ease; with less the bar grows toward the screen's sides first. */
    const val TAB_EASE_DP = 66f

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

    /**
     * The bar's width on a page [widthDp] wide: [SIDE_DP] in from its sides, or further out when its
     * [tabs] are cramped (IPTV's six on a phone, or a narrow phone; the owner, 2026-12-22: "too
     * squeezed, why can't it expand to the sides if there is more stuff in the bar"), to
     * [SIDE_MIN_DP]; never wider than its tabs can use.
     */
    fun barWidthDp(widthDp: Float, tabs: Int): Float {
        if (tabs <= 0) return 0f
        val ease = tabs * TAB_EASE_DP + 2f * PAD_DP
        val room = maxOf(widthDp - 2f * SIDE_DP, minOf(ease, widthDp - 2f * SIDE_MIN_DP))
        return minOf(room, tabs * TAB_MAX_DP + 2f * PAD_DP).coerceAtLeast(0f)
    }

    /** One tab's width on a page [widthDp] wide. */
    fun tabWidthDp(widthDp: Float, tabs: Int): Float =
        if (tabs <= 0) 0f else (barWidthDp(widthDp, tabs) - 2f * PAD_DP).coerceAtLeast(0f) / tabs

    /**
     * How wide a name can be in a tab [tabDp] wide: the selection's round ends come in under the
     * icon, and the name sits low in it ([footDp]: its letters' foot, under the tab's middle).
     */
    fun nameRoomDp(tabDp: Float, footDp: Float): Float {
        val r = minOf((BAR_DP - 2f * PAD_DP) / 2f, tabDp / 2f)
        if (r <= 0f || footDp >= r) return 0f
        return (tabDp - 2f * (r - kotlin.math.sqrt(r * r - footDp * footDp))).coerceAtLeast(0f)
    }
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

    /**
     * How lit a tab is: with the selection's nearness while a finger carries it ([byFinger]), else
     * wholly on or off by which tab is [selected], wherever the selection's shape still is.
     */
    fun lit(byFinger: Boolean, nearness: Float, selected: Boolean): Float =
        if (byFinger) nearness else if (selected) 1f else 0f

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
