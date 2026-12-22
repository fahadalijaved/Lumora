package com.fahadali.lumora.ui.lumen

import android.content.Context
import kotlin.math.min

/**
 * One set of a title's colours (docs/DESIGN_IDENTITY.md "As built" B.1), opaque ARGB:
 * - [deep]: the field's base, the deck's background, the Play pill's label;
 * - [mid]: surfaces (the remote's Now panel, the bar's tint, the deck's discs);
 * - [glow]: the glow edge, progress on art, the seek bar, selected rows in panels;
 * - [ink]: text on [deep] and [mid];
 * - [accent]: ACCENT chips, progress on the page, row-header bars, Top 10 numerals;
 * - [onAccent]: text on [accent] (#FFFFFF or #0B0B0C).
 */
data class Roles(val deep: Int, val mid: Int, val glow: Int, val ink: Int, val accent: Int, val onAccent: Int)

/**
 * A title's palette (B.1): [art] for things over artwork or on dark surfaces (the same in both
 * themes), [pageDark] / [pageLight] for things on the page ([page]). Every set has passed the
 * contrast checks of B.4 (fallbacks applied), so callers use the roles as they are.
 *
 * Built from the two swatches the store keeps ([fromSwatches]), from one seed colour (a mood,
 * [fromSeed]) or from One UI's accent when there is no art ([system]). Deriving is microseconds:
 * the store keeps swatches, never roles, so tuning the roles never needs a re-extraction.
 */
class ArtPalette(
    val key: String,
    val art: Roles,
    val pageDark: Roles,
    val pageLight: Roles,
    val source: Source,
    val neutral: Boolean,
) {
    enum class Source { BACKDROP, POSTER, MOOD, SYSTEM }

    /**
     * The page roles of the theme: [pageDark] when [dark], else [pageLight]. With Pure black on
     * (ThemePrefs.pureBlack) the dark page's [Roles.deep] is #000. Nothing else moves: every dark
     * role's contrast was already checked over black (SESL_PAGE_DARK is #000 in [derive]).
     */
    fun page(dark: Boolean): Roles = when {
        !dark -> pageLight
        com.fahadali.lumora.data.ThemePrefs.pureBlack -> pureDark
        else -> pageDark
    }

    private val pureDark: Roles by lazy { pageDark.copy(deep = SESL_PAGE_DARK) }

    /** The Play pill's label and glyph colour (E, M.2): [Roles.deep] of [art] when it is 7:1 on white, else #0B0B0C. */
    fun playLabel(): Int = playLabelOf(art)

    override fun toString(): String = "ArtPalette($key, $source, neutral=$neutral)"

    companion object {
        /** The kit's near-black (cine_play_fg): the Play label's fallback and the dark onAccent. */
        const val NEAR_BLACK = 0xFF0B0B0C.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()

        /** The Play label for [art] roles (see [playLabel]). */
        fun playLabelOf(art: Roles): Int =
            if (Contrast.ratio(art.deep, WHITE) >= 7.0) art.deep else NEAR_BLACK

        /**
         * The palette of art whose dominant and vivid swatches are given in OKLab (B.1, B.3, B.4).
         * Hue D is the dominant's hue (V's at 75% of its chroma when the dominant is nearly grey, V's
         * at the dominant's chroma when the two are more than [HUE_SPLIT] apart), hue V the vivid's; each role's chroma is min(max(source C x [CHROMA_GAIN], the role's max C x
         * [CHROMA_FLOOR]), the role's max C) (the floor only for art with colour). Art with no hue at
         * all (both swatches under [FLOOR_FROM_C]) gets silver glow and accent (C = 0); muted art
         * that has one ([neutral] from the quantiser) takes that hue at the floor. Then every
         * fallback of B.4, in order.
         */
        @Suppress("UNUSED_PARAMETER")
        fun fromSwatches(
            key: String,
            dominantLab: FloatArray,
            dominantShare: Float,
            vividLab: FloatArray,
            vividShare: Float,
            neutral: Boolean,
            source: Source,
        ): ArtPalette {
            val cDom = Oklch.chroma(dominantLab)
            val cViv = Oklch.chroma(vividLab)
            val hV = Oklch.hue(vividLab)
            val hD: Float
            val cD: Float
            if (cDom < GREY_DOMINANT_C) {
                hD = hV
                cD = cViv * GREY_DOMINANT_SHARE
            } else if (!neutral && cViv >= FLOOR_FROM_C && hueGap(Oklch.hue(dominantLab), hV) > HUE_SPLIT) {
                // ONE title colour: two swatches far apart in hue (South Park's green sky and its
                // peach faces) painted the breathing field (deep, hue D) green while the M3 scheme
                // (seeded from the accent, hue V) made every control and card peach / brown, two
                // palettes on one page (details round 4 critics). The deep roles take the vivid
                // hue, at the dominant's own chroma, as a greyish dominant already does.
                hD = hV
                cD = cDom
            } else {
                hD = Oklch.hue(dominantLab)
                cD = cDom
            }
            // Muted art that still has a hue (Person of Interest's navy night: every swatch under
            // the quantiser's neutral line, yet clearly blue) is NOT silver: its glow and accent take
            // that hue with the chroma floor, as its deep and mid already do. Only art with no hue
            // at all (C under FLOOR_FROM_C: black and white, grey) keeps silver roles. A silver
            // accent made Play a light grey that read as disabled on a blue page.
            val silver = neutral && (source == Source.SYSTEM || maxOf(cViv, cDom) < FLOOR_FROM_C)
            val cV = when {
                silver -> 0f
                neutral -> maxOf(cViv, cD)
                else -> cViv
            }
            val hVivid = if (neutral && !silver && cDom >= cViv) hD else hV
            val mood = source == Source.MOOD
            return ArtPalette(
                key = key,
                art = derive(ART, hD, cD, hVivid, cV, Kind.ART, mood, silver),
                pageDark = derive(PAGE_DARK, hD, cD, hVivid, cV, Kind.DARK, mood, silver),
                pageLight = derive(PAGE_LIGHT, hD, cD, hVivid, cV, Kind.LIGHT, mood, silver),
                source = source,
                neutral = neutral,
            )
        }

        /** A palette from one colour (a mood's seed, One UI's accent): the seed is both D and V, share 1. */
        fun fromSeed(key: String, seed: Int, source: Source = Source.MOOD): ArtPalette {
            val lab = Oklch.toLab(seed)
            return fromSwatches(key, lab, 1f, lab, 1f, Oklch.chroma(lab) < PaletteQuantizer.NEUTRAL_C, source)
        }

        /**
         * No art, or Living art off (B.7): Lumora's own neutral, a warm graphite. It used to be One
         * UI's accent (the wallpaper colour), which painted art-less pages (Search) Samsung blue next
         * to the art-coloured ones (docs/DESIGN_ONE_SYSTEM.md 0: no One UI blue on the main screens).
         */
        fun system(context: Context): ArtPalette {
            // A fixed App colour is what a page wears with no title on it, too.
            val fixed = AppColour.choice
            return (if (LumoraPrefs.livingArt(context)) fixed.palette else fixed.plain) ?: neutral()
        }

        /** The warm graphite itself, whatever the settings say. */
        internal fun neutral(): ArtPalette {
            val seed = NEUTRAL_SEED
            synchronized(systemCache) {
                systemCache[seed]?.let { return it }
            }
            val p = fromSeed("system:%08x".format(seed), seed, Source.SYSTEM)
            synchronized(systemCache) { systemCache[seed] = p }
            return p
        }

        private val systemCache = HashMap<Int, ArtPalette>()

        /** The neutral the art-less pages take: a warm graphite (low chroma, never a hue of its own). */
        const val NEUTRAL_SEED = 0xFF7D756F.toInt()

        // ---- B.1 targets ----

        /**
         * A dominant swatch under this chroma is "greyish": the deep roles take the vivid swatch's
         * hue at [GREY_DOMINANT_SHARE] of its chroma (a steel-grey poster with one red coat paints
         * the app red, not grey-blue).
         */
        internal const val GREY_DOMINANT_C = 0.04f
        internal const val GREY_DOMINANT_SHARE = 0.75f

        /**
         * Dominant and vivid hues further apart than this (degrees, OKLCH) are two colours, not
         * one: every role then takes the vivid hue (the accent's, which seeds the M3 scheme).
         * Close hues (Inception's cyan on teal, Person of Interest's blues) keep both.
         */
        internal const val HUE_SPLIT = 45f

        /** The shortest distance between two hues, 0..180 degrees. */
        internal fun hueGap(a: Float, b: Float): Float {
            val d = kotlin.math.abs(a - b) % 360f
            return minOf(d, 360f - d)
        }

        /** Source chroma x this, then at most the role's max C (the bold pass: was 1.1). */
        internal const val CHROMA_GAIN = 2.0f

        /**
         * A source with any colour at all (C >= [FLOOR_FROM_C]) gets at least this share of the role's
         * max C: a muted film is still unmistakably its own hue. Neutral art (C = 0 for the vivid
         * roles) stays silver.
         */
        internal const val CHROMA_FLOOR = 0.55f
        internal const val FLOOR_FROM_C = 0.015f

        /** L / max C of one role; [vivid] roles take hue V, the others hue D. */
        private class Target(val l: Float, val maxC: Float, val vivid: Boolean)

        private class Targets(val deep: Target, val mid: Target, val glow: Target, val ink: Target, val accent: Target)

        // The bold pass (2026-10-28, "As built" O): deep and mid carry the title's hue at real
        // chroma (a red poster makes a red-tinted app), glow and accent are saturated. Every set
        // still goes through the B.4 fallbacks below, so the numbers can only make it bolder where
        // the text keeps its contrast.
        private val ART = Targets(
            deep = Target(0.20f, 0.10f, false),
            mid = Target(0.30f, 0.13f, false),
            glow = Target(0.84f, 0.19f, true),
            ink = Target(0.97f, 0.015f, false),
            accent = Target(0.66f, 0.21f, true),
        )
        private val PAGE_DARK = Targets(
            deep = Target(0.19f, 0.09f, false),
            mid = Target(0.27f, 0.12f, false),
            glow = Target(0.84f, 0.19f, true),
            ink = Target(0.97f, 0.015f, false),
            accent = Target(0.70f, 0.20f, true),
        )
        // 2026-12-21: the light page carries the title's colour, like the dark one does (the
        // owner: "why only accent changes to top/bottom bar and not [the page]"). It was tuned by
        // halving the dark page's chroma, which is backwards: the SAME chroma reads far weaker at
        // L 0.94 than at L 0.19, so the chrome (mid, accent) came out coloured and the page under
        // it came out white. deep and mid now carry about the chroma the dark page's do. Every set
        // still goes through the B.4 fallbacks below, so ink keeps 7:1 on deep and 4.5:1 on mid.
        private val PAGE_LIGHT = Targets(
            deep = Target(0.94f, 0.085f, false),
            mid = Target(0.885f, 0.115f, false),
            glow = Target(0.55f, 0.19f, true),
            ink = Target(0.20f, 0.04f, false),
            accent = Target(0.52f, 0.20f, true),
        )

        private enum class Kind { ART, DARK, LIGHT }

        // ---- B.4 minimums ----

        internal const val INK_ON_DEEP = 7.0
        internal const val INK_ON_MID = 4.5
        internal const val ON_ACCENT = 4.5
        internal const val GRAPHIC = 3.0
        internal const val TEXT = 4.5
        private const val STEP = 0.02f

        /** Black 76% over white: the lightest the hero's bottom scrim can be (art.glow is checked on it). */
        internal val SCRIM_WORST = Contrast.over(0xC2000000.toInt(), WHITE)

        /** A progress track on art: white 24%. */
        internal const val TRACK_ON_ART = 0x3DFFFFFF

        /** cine_hairline_strong (values / values-night): the progress track on the page. */
        internal const val TRACK_LIGHT = 0x24000000
        internal const val TRACK_DARK = 0x29FFFFFF

        /** A grey at the dark breathing field's brightest (Y >= FieldBitmap.MAX_DARK_Y): text accents are checked on it. */
        internal const val FIELD_DARK_WORST = 0xFF3A3A3A.toInt()

        /** SESL's own pages, where a page accent can sit without the field. */
        internal const val SESL_PAGE_LIGHT = 0xFFF3F3F5.toInt()
        internal const val SESL_PAGE_DARK = 0xFF000000.toInt()

        /** A role being derived: its OKLCH, turned into ARGB (gamut-mapped) on demand. */
        private class Lch(var l: Float, var c: Float, val h: Float) {
            fun argb(): Int = Oklch.fromLch(l, c, h)
        }

        /** Next to no colour: the warm neutral's hue, at the field's own strength for such art. */
        private fun Lch.warmed(): Lch =
            if (c >= FieldBitmap.NEUTRAL_C) this else Lch(l, FieldBitmap.NEUTRAL_C, WARM_HUE)

        private val WARM_HUE: Float by lazy { Oklch.hue(Oklch.toLab(NEUTRAL_SEED)) }

        private fun role(t: Target, hD: Float, cD: Float, hV: Float, cV: Float, neutral: Boolean): Lch {
            val src = if (t.vivid) cV else cD
            val floor = if (!neutral && src >= FLOOR_FROM_C) t.maxC * CHROMA_FLOOR else 0f
            return Lch(t.l, min(maxOf(src * CHROMA_GAIN, floor), t.maxC), if (t.vivid) hV else hD)
        }

        private fun derive(t: Targets, hD: Float, cD: Float, hV: Float, cV: Float, kind: Kind, mood: Boolean, neutral: Boolean): Roles {
            // Black-and-white art on a light page: a grey page read as unfinished next to the field,
            // which was warm there (2026-12-22, the Fold: a cream page between two grey strips). Both
            // take Lumora's warm neutral, at one strength ([BreathingField] reads it off this role).
            val warm = neutral && kind == Kind.LIGHT
            val deep = role(t.deep, hD, cD, hV, cV, neutral).let { if (warm) it.warmed() else it }
            val mid = role(t.mid, hD, cD, hV, cV, neutral).let { if (warm) it.warmed() else it }
            val glow = role(t.glow, hD, cD, hV, cV, neutral)
            val ink = role(t.ink, hD, cD, hV, cV, neutral)
            val accent = role(t.accent, hD, cD, hV, cV, neutral)
            val light = kind == Kind.LIGHT

            // 1, 2. ink on deep 7:1, ink on mid 4.5:1: ink to L 0.99 / C 0 (light: L 0.10 / C 0), then
            // the surface darker (light: lighter) by L 0.02 at a time.
            fixInk(ink, deep, INK_ON_DEEP, light, minDarkL = 0.08f)
            fixInk(ink, mid, INK_ON_MID, light, minDarkL = 0.16f)

            // Mood chips (G.1): white labels on both ends of the deep -> accent gradient, 4.5:1.
            if (mood && kind == Kind.ART) {
                while (Contrast.ratio(WHITE, accent.argb()) < ON_ACCENT && accent.l > MOOD_MIN_L) accent.l -= STEP
                while (Contrast.ratio(WHITE, deep.argb()) < ON_ACCENT && deep.l > 0.04f) deep.l -= STEP
            }

            // 3. onAccent on accent 4.5:1.
            var onAccent = onAccentFor(accent)

            // 4. art.glow on art.deep, on the scrim at its lightest and on its track, 3:1: L up to 0.88.
            //    The dark page's glow (the edge in dark mode) gets the same check on its deep.
            if (kind != Kind.LIGHT) {
                val deepArgb = deep.argb()
                val behind = if (kind == Kind.ART) {
                    intArrayOf(deepArgb, SCRIM_WORST, Contrast.over(TRACK_ON_ART, deepArgb), Contrast.over(TRACK_ON_ART, 0xFF000000.toInt()))
                } else intArrayOf(deepArgb, SESL_PAGE_DARK)
                raise(glow, behind, GRAPHIC, maxL = 0.88f)
            } else {
                // 5. pageLight.glow on the light wash 3:1: L down to 0.40.
                lower(glow, intArrayOf(deep.argb(), SESL_PAGE_LIGHT), GRAPHIC, minL = 0.40f)
            }

            // 6. page accents as progress on their tracks (cine_hairline_strong over the page), 3:1.
            if (kind == Kind.DARK) {
                val d = deep.argb()
                raise(accent, intArrayOf(Contrast.over(TRACK_DARK, d), Contrast.over(TRACK_DARK, SESL_PAGE_DARK)), GRAPHIC, maxL = 0.88f)
                // 7. The dark page accent is also text (the selected section / season tab) on the
                //    breathing field, whose brightest pixel is Y 0.042 (D.3): 4.5:1 there too.
                raise(accent, intArrayOf(FIELD_DARK_WORST, d, SESL_PAGE_DARK), TEXT, maxL = 0.88f)
                onAccent = onAccentFor(accent)
            } else if (kind == Kind.LIGHT) {
                val d = deep.argb()
                lower(accent, intArrayOf(Contrast.over(TRACK_LIGHT, d), Contrast.over(TRACK_LIGHT, SESL_PAGE_LIGHT)), GRAPHIC, minL = 0.40f)
                onAccent = onAccentFor(accent)
            }

            return Roles(
                deep = deep.argb(),
                mid = mid.argb(),
                glow = glow.argb(),
                ink = ink.argb(),
                accent = accent.argb(),
                onAccent = onAccent,
            )
        }

        private const val MOOD_MIN_L = 0.30f

        private fun fixInk(ink: Lch, surface: Lch, min: Double, light: Boolean, minDarkL: Float) {
            if (Contrast.ratio(ink.argb(), surface.argb()) >= min) return
            if (!light) {
                ink.l = 0.99f
                ink.c = 0f
                while (Contrast.ratio(ink.argb(), surface.argb()) < min && surface.l > minDarkL) {
                    surface.l = (surface.l - STEP).coerceAtLeast(minDarkL)
                }
            } else {
                ink.l = 0.10f
                ink.c = 0f
                while (Contrast.ratio(ink.argb(), surface.argb()) < min && surface.l < 0.995f) {
                    surface.l = (surface.l + STEP).coerceAtMost(0.995f)
                }
            }
        }

        /**
         * The better of white and #0B0B0C on [accent]; when neither reaches 4.5:1, [accent]'s L goes
         * down 0.02 at a time (min 0.38) until white does, and the label is white.
         */
        private fun onAccentFor(accent: Lch): Int {
            val a = accent.argb()
            val white = Contrast.ratio(WHITE, a)
            val black = Contrast.ratio(NEAR_BLACK, a)
            if (white >= ON_ACCENT || black >= ON_ACCENT) return if (white >= black) WHITE else NEAR_BLACK
            while (Contrast.ratio(WHITE, accent.argb()) < ON_ACCENT && accent.l > 0.38f) {
                accent.l = (accent.l - STEP).coerceAtLeast(0.38f)
            }
            return WHITE
        }

        private fun passes(fg: Int, behind: IntArray, min: Double): Boolean = behind.all { Contrast.ratio(fg, it) >= min }

        private fun raise(r: Lch, behind: IntArray, min: Double, maxL: Float) {
            while (!passes(r.argb(), behind, min) && r.l < maxL) r.l = (r.l + STEP).coerceAtMost(maxL)
        }

        private fun lower(r: Lch, behind: IntArray, min: Double, minL: Float) {
            while (!passes(r.argb(), behind, min) && r.l > minL) r.l = (r.l - STEP).coerceAtLeast(minL)
        }
    }
}
