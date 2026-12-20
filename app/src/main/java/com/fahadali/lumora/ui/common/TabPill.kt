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

    /** The bottom bar: unselected tabs' ink, the bar's fill over the page, its top hairline. */
    const val TAB_REST = 0.60f
    const val BAR_FILL = 0.94f
    const val BAR_HAIRLINE = 0.08f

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

    /** The selected tab's icon and label: the full ink (the glow oval under it is the page's light). */
    fun tabSelected(night: Boolean): Int = ink(night)

    /** The bar's fill: the page's deep colour ([pageDeep], the field's in Living art) at 94%. */
    fun barFill(pageDeep: Int): Int = ShellInk.withAlpha(pageDeep, BAR_FILL)

    /** The bar's top hairline. */
    fun barHairline(night: Boolean): Int = ShellInk.withAlpha(ink(night), BAR_HAIRLINE)

    private const val BLACK = -0x1000000 // 0xFF000000
}

/**
 * The bottom bar's footprint (docs/DESIGN_ONE_SYSTEM.md 4), pure so its numbers are tested
 * (TabPillTest): a full-width bar seated on the screen's bottom edge, [BAR_DP] tall above the
 * gesture bar (padded by its inset), its tabs sharing the page's width equally.
 * Cover screen, 384dp: five tabs of 76.8dp (IPTV's six: 64dp). Unfolded the tabs group in the
 * middle (ShortNavigationBarArrangement.Centered), so [tabWidthDp] is the cover screen's rule.
 */
internal object NavMetrics {
    /** The bar's own height, above the nav-bar inset (M3E ShortNavigationBar: 64dp). */
    const val BAR_DP = 64f

    const val ICON_DP = 24f
    const val LABEL_SP = 11f

    /** The bar's height with the gesture bar's [insetDp] under it. */
    fun heightDp(insetDp: Float): Float = BAR_DP + insetDp.coerceAtLeast(0f)

    /** One tab's width on a page [widthDp] wide. */
    fun tabWidthDp(widthDp: Float, tabs: Int): Float = if (tabs <= 0) 0f else widthDp.coerceAtLeast(0f) / tabs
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
