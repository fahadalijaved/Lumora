package com.fahadali.lumora.ui.cine

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Lumora Cinematic's type scale (docs/DESIGN_CINEMATIC.md 3.1) on Lumora's bundled face, Roboto Flex
 * ([LumoraFonts], docs/M3E_MIGRATION.md "Type"; it used to be One UI Sans): three or four sizes per
 * screen, far apart, and real weights (400 / 500 / 600 / 700) instead of only regular and bold. The
 * XML twins are the `TextAppearance.Lumora.Cine.*` styles in cine_styles.xml (@font/roboto_flex).
 *
 * Every size is in sp, so it follows the user's font size; hosts give text views `wrap_content`
 * heights (with a minHeight where a row needs one), so nothing clips a step above the default.
 */
object CineType {

    /**
     * A text role: [sp] size, [weight] (100..900), [lineSp] line height, [tracking] in em
     * (letterSpacing), [caps] (textAllCaps) and [tnum] (tabular figures).
     */
    enum class Role(
        val sp: Float,
        val weight: Int,
        val lineSp: Float,
        val tracking: Float = 0f,
        val caps: Boolean = false,
        val tnum: Boolean = false,
    ) {
        /** 34sp 700, line 40, -0.01em: Search's "Find something.", the person sheet's name. */
        DISPLAY_L(34f, 700, 40f, tracking = -0.01f),
        /** 28sp 700, line 34, -0.01em: a text title where there is no logo (hero, title page, loading cover). */
        DISPLAY_M(28f, 700, 34f, tracking = -0.01f),
        /** 22sp 700, line 28: the Library continue card, quick look, sheet and empty-state titles. */
        TITLE_L(22f, 700, 28f),
        /** 20sp 700, line 24: row and section headers (docs/DESIGN_ONE_SYSTEM.md 3). */
        ROW_TITLE(20f, 700, 24f),
        /** 13sp 400, line 18: the line under a row title ("Updated daily"). */
        ROW_SUBTITLE(13f, 400, 18f),
        /** 15sp 600, line 20: list, episode and trending titles, player panel rows. */
        CARD_TITLE(15f, 600, 20f),
        /** 13sp 600, line 18: the title under a grid poster. */
        TILE_TITLE(13f, 600, 18f),
        /** 15sp 400, line 22: synopsis, descriptions. */
        BODY(15f, 400, 22f),
        /** 13sp 500, line 18: meta dot lines, times, card subtitles. */
        META(13f, 500, 18f),
        /** 12sp 500, line 16: action tile labels, player action labels, tab bar labels. */
        LABEL(12f, 500, 16f),
        /** 12sp 600, line 16, 0.01em: chips. */
        CHIP(12f, 600, 16f, tracking = 0.01f),
        /** 12sp 700, line 16, 0.08em, capitals: "POPULAR RIGHT NOW", "MOODS" (ink 50%, docs/DESIGN_ONE_SYSTEM.md). */
        OVERLINE(12f, 700, 16f, tracking = 0.08f, caps = true),
        /** 16sp 600, line 20: the Play pill and text buttons (14sp in compact places: set it after). */
        BUTTON(16f, 600, 20f),
        /** 24sp 500, line 28, tabular figures: the trending ranks 01-10. */
        NUMERAL(24f, 500, 28f, tnum = true),
        /** 17sp 600, line 22: the player's title line. */
        PLAYER_TITLE(17f, 600, 22f),
    }

    /** Roles whose views drop the font padding: one-line labels that must sit exactly centred. */
    private val TIGHT = setOf(Role.CHIP, Role.OVERLINE, Role.LABEL)

    private val faces = HashMap<Int, Typeface>()

    /**
     * Roboto Flex at [weight] (100..900), cached per weight. On API 28+ the nearest weight the
     * bundled family has (400 / 500 / 600 / 700); on API 26-27, 600 and up is BOLD and the rest
     * NORMAL. Before [LumoraFonts] is initialised (no activity created yet) the system sans stands
     * in, uncached, so the real face is used from then on.
     */
    fun typeface(weight: Int): Typeface {
        val w = weight.coerceIn(1, 1000)
        if (LumoraFonts.baseOrNull() == null) return LumoraFonts.typeface(w)
        synchronized(faces) {
            faces[w]?.let { return it }
            val face = LumoraFonts.typeface(w)
            faces[w] = face
            return face
        }
    }

    /**
     * Gives [tv] the [role]: its size in sp, typeface (weight), letter spacing, capitals, tabular
     * figures (NUMERAL) and line height (setLineHeight on API 28+; below, the same through
     * setLineSpacing with the extra worked out from the font's metrics). CHIP, OVERLINE and LABEL
     * drop the font padding; the other roles leave it as the view has it. Never sets a colour.
     */
    fun apply(tv: TextView, role: Role) {
        LumoraFonts.init(tv.context)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, role.sp)
        tv.typeface = typeface(role.weight)
        tv.letterSpacing = role.tracking
        // The setter (API 1), not the isAllCaps property: its getter is API 28.
        tv.setAllCaps(role.caps)
        tv.fontFeatureSettings = if (role.tnum) "tnum" else null
        if (role in TIGHT) tv.includeFontPadding = false
        setLineHeight(tv, role.lineSp)
    }

    /**
     * [tv]'s line height, [lineSp] in sp (it scales with the font size, as the text does). Set after
     * the size and typeface: the extra spacing is measured against them.
     */
    private fun setLineHeight(tv: TextView, lineSp: Float) {
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, lineSp, tv.resources.displayMetrics).roundToInt()
        if (px <= 0) return
        if (Build.VERSION.SDK_INT >= 28) {
            tv.lineHeight = px
        } else {
            val font = tv.paint.getFontMetricsInt(null as Paint.FontMetricsInt?)
            if (px != font) tv.setLineSpacing((px - font).toFloat(), 1f)
        }
    }
}
