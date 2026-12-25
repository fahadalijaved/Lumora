package com.fahadali.lumora.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The status bar's protection (Material 3 edge to edge, 2026-10-29), the ONE top treatment of every
 * page in the shell (W5-TOPFADE, 2026-11-04: Home's own HomeTopProtection is gone). It replaced the
 * frosted top edge and the collapsed header's solid band (P77), whose hard bottom edge cut through
 * Home's Now card behind the profile: a soft vertical gradient in the page's deep colour (the
 * breathing field's, with Living art), easing out to clear. Short and light (the owner, 2026-11-04:
 * "during scrolling sometimes the frost or glow is too much area": a ~135dp dark top dimmed the
 * first row header):
 *
 *  - At rest: one soft fade from the top edge, over the status bar and [TopScrim.FADE_DP] past it
 *    (no solid strip, no edge: round 4). It is ALSO the whole protection of every page that never
 *    reports content under the top (Home, Movies and Series do: MainActivity.onArtBottom; so do the
 *    pages with their own title on the strip's line: MainActivity.onOwnTitle), so their scrolled
 *    rows keep it under the status bar and behind the strip's back button / avatar. It stays the
 *    long one for them; on the reporting pages it never reaches a row (their rows are still under
 *    the band's bottom at progress 0). A page whose own title sits on the strip's line (Live TV)
 *    has it end above that title ([restEndPx]): it never veils the page's heading.
 *  - Content under the top ([setBand] progress 1) with the strip empty or tucked away ([setBand]'s
 *    bottom at the status bar's: the profile at the bottom and no actions, or the strip gone on
 *    scroll): only the status bar fills in, then a short [TopScrim.BARE_DP] fade. No band for a
 *    strip that isn't there.
 *  - Content under a strip holding ONLY the avatar ([setStripLight]: no back button, the actions
 *    folded into it or none, the usual Home / Movies / Series top): the status bar fills in and ONE
 *    long fade runs from its bottom out to the band's bottom (~66dp: the whole strip's line, never
 *    past it). Round 4 critics: holding the page colour solid down to the avatar's lower edge read
 *    as a ~94dp dark slab over the page, and its 20dp fade cut the first poster row's rating pills
 *    in half, all to seat one opaque avatar.
 *  - Content under a strip with buttons (the actions out, a back button; the bottom at the strip's
 *    band): the page colour holds behind the WHOLE strip's line, down to just above its lower edge
 *    (no button sits on a busy poster, not even its lower half), then a short soft
 *    [TopScrim.STRIP_FADE_DP] fade that runs out [TopScrim.TAIL_DP] under the band, so the next row
 *    header is never dimmed. A page-coloured row right under the band (Discover's filters) ends it
 *    there. The strip opening or folding cross-fades the two geometries; the strip tucking away
 *    moves the bottom frame by frame, so one geometry slides into the other.
 *  - Over a hero's art ([setOverArt]): a light dark scrim instead, so the picture shows under the
 *    white status icons; the two cross-fade.
 *
 * Always a soft gradient (DESIGN_ONE_SYSTEM 4): the curve leaves the page colour flat (no seam where
 * the solid part ends, at any progress) and reaches clear flat (no lower edge, no hairline).
 *
 * Cheap by construction: no blur, no capture of the page, no saveLayer and no allocation per frame.
 * The fades are unit-height shaders the canvas stretches (built once per colour), the progress and
 * the art cross-fade are geometry and paint alphas, and nothing redraws while the page scrolls
 * unless the band's bottom or progress moves. Lumora is dark only (2026-10-29): the page colour is
 * the dark one.
 */
class TopProtectionView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    /** The status bar's height (px). */
    var statusPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** The resting fade past the status bar. */
    private val fadePx = TopScrim.FADE_DP * density

    /**
     * Where the resting fade must have ended (px from the top; 0: no limit): the top of a title the
     * page draws on the strip's line (Live TV, MainActivity.onOwnTitle). [TopScrim.restFade].
     */
    var restEndPx: Int = 0
        set(value) {
            val v = value.coerceAtLeast(0)
            if (field == v) return
            field = v
            invalidate()
        }

    /** The resting fade's length now ([fadePx], or shorter to end above the page's own title). */
    private val restFadePx: Float get() = TopScrim.restFade(statusPx.toFloat(), fadePx, restEndPx.toFloat())
    /** Content under a bare status bar (no strip, or tucked away): the short fade under it. */
    private val barePx = TopScrim.BARE_DP * density
    /** Content under a strip with buttons: how far past the band's bottom the fade runs out... */
    private val tailPx = TopScrim.TAIL_DP * density
    /** ...and how long that fade is (the page colour holds above it, behind the strip's line). */
    private val stripFadePx = TopScrim.STRIP_FADE_DP * density
    /** The art scrim's fade under the status bar. */
    private val artFadePx = TopScrim.ART_FADE_DP * density

    private var bandBottom = 0
    private var bandProgress = 0f
    private var rowBelow = false

    /**
     * Content under the top: [bottomPx] = where the strip's band ends (window px; the status bar's
     * bottom when the strip is empty or tucked away), [progress] 0..1 how far the content is in,
     * [rowBelow] = a page-coloured row starts at [bottomPx] (the fade stops there, never over its chips).
     */
    fun setBand(bottomPx: Int, progress: Float, rowBelow: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        if (bottomPx == bandBottom && p == bandProgress && rowBelow == this.rowBelow) return
        bandBottom = bottomPx
        bandProgress = p
        this.rowBelow = rowBelow
        invalidate()
    }

    /** Where the page's protection reaches clear now (px from the top; tests: ProfileFabScreenTest). */
    internal val fadeEndPx: Float
        get() = TopScrim.fadeEnd(statusPx.toFloat(), restFadePx, bandBottom.toFloat(), barePx, tailPx, bandProgress, rowBelow, lightK)

    /** Where the page colour stops holding solid and the fade starts (px from the top; 0 at rest). */
    internal val fadeStartPx: Float
        get() = TopScrim.fadeStart(statusPx.toFloat(), bandBottom.toFloat(), barePx, tailPx, stripFadePx, bandProgress, rowBelow, lightK)

    // ── The strip holding only the avatar: the light geometry, cross-faded with the band ──

    private var stripLight = false
    /** How far the light geometry is in (0: a strip with buttons, 1: only the avatar on it). */
    private var lightK = 0f
    private var lightFrom = 0f
    private val lightAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = LIGHT_MS
        interpolator = Motion.STANDARD
        // The fraction, not animatedValue: no boxed Float per frame.
        addUpdateListener { a ->
            val f = a.animatedFraction
            lightK = lightFrom + ((if (stripLight) 1f else 0f) - lightFrom) * f
            invalidate()
        }
    }

    /**
     * The strip holds only the profile avatar ([light]: no back button, its actions folded into it
     * or none; MainActivity follows the strip's state): content under it gets the status bar filled
     * in and one long fade over the strip's line instead of the page colour held behind it
     * ([TopScrim.fadeStart]). The actions coming out cross-fade back to the band behind them; at
     * rest (nothing under the top), off screen or before the first layout it switches at once.
     */
    fun setStripLight(light: Boolean) {
        if (light == stripLight) return
        stripLight = light
        lightAnim.cancel()
        if (!isLaidOut || !isShown || bandProgress == 0f) {
            lightK = if (light) 1f else 0f
            invalidate()
            return
        }
        lightFrom = lightK
        lightAnim.start()
    }

    // ── Over art: the scrim cross-fades with the page colour ──

    private var overArt = false
    /** How much of the art scrim shows (0: the page colour, 1: the scrim). */
    private var artK = 0f
    private var artFrom = 0f
    private val artAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = ART_MS
        interpolator = Motion.STANDARD
        // The fraction, not animatedValue: no boxed Float per frame.
        addUpdateListener { a ->
            val f = a.animatedFraction
            artK = artFrom + ((if (overArt) 1f else 0f) - artFrom) * f
            invalidate()
        }
    }

    /** Hero artwork behind the status bar: the dark scrim (cross-faded; at once before the first frame). */
    fun setOverArt(on: Boolean) {
        if (on == overArt) return
        overArt = on
        artAnim.cancel()
        if (!isLaidOut || !isShown) {
            artK = if (on) 1f else 0f
            invalidate()
            return
        }
        artFrom = artK
        artAnim.start()
    }

    // ── Colour: the page's deep colour, following the Lumora host ──

    private val plainPage: Int by lazy { PageColor.of(context) }
    private var lumenDeep = 0

    /**
     * The breathing field's colour behind the band, while a page with a field is on screen
     * ([setFieldTop]; 0: none, the page's deep colour as before). The band hides content scrolling
     * under the strip; in the field's own colour it reads as the glow carrying on, where the page
     * colour (the bottom bar's) read as a dark slab over a lit field, and with Pure black as a
     * black one (the owner, 2026-12-21).
     */
    private var fieldTop = 0
    private var fieldFrom = 0
    private var fieldTo = 0
    private var fieldOwner: java.lang.ref.WeakReference<Any>? = null
    private val fieldAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = com.fahadali.lumora.ui.lumen.LumenHost.FADE_MS
        interpolator = Motion.STANDARD
        addUpdateListener { a ->
            val f = a.animatedFraction
            fieldTop = if (fieldFrom == 0 || fieldTo == 0) fieldTo else mixArgb(fieldFrom, fieldTo, f)
            invalidate()
        }
    }

    private val pageColor: Int get() = when {
        fieldTop != 0 -> fieldTop or OPAQUE
        lumenDeep != 0 -> lumenDeep
        else -> plainPage
    }

    /** [owner]'s field is on screen and shows [color] behind the band: the band takes it. */
    fun setFieldTop(owner: Any, color: Int) {
        fieldOwner = java.lang.ref.WeakReference(owner)
        moveFieldTo(color or OPAQUE)
    }

    /** [owner]'s field left the screen: back to the page colour, unless another field took over. */
    fun clearFieldTop(owner: Any) {
        if (fieldOwner?.get() !== owner) return
        fieldOwner = null
        moveFieldTo(0)
    }

    // ── LUMORA's own halo (ShellMark) ──

    private var markX = 0f
    private var markY = 0f
    private var markRx = 0f
    private val halo = Paint().apply { isDither = true }
    private var haloColor = 0

    /**
     * LUMORA stands around [x], [y] (px), [halfWidth] to each side (0: not there). What scrolls under it is put out just around the
     * letters, in the page's own colour: its words ran through the name, and a firmer band across the whole top reads as a slab.
     */
    fun setMark(x: Float, y: Float, halfWidth: Float) {
        val rx = if (halfWidth <= 0f) 0f else halfWidth * 1.35f + HALO_SIDE_DP * density
        if (x == markX && y == markY && rx == markRx) return
        markX = x
        markY = y
        markRx = rx
        invalidate()
    }

    private fun drawHalo(canvas: Canvas, color: Int, k: Float) {
        if (halo.shader == null || haloColor != color) {
            haloColor = color
            val rgb = color and 0x00FFFFFF
            halo.shader = android.graphics.RadialGradient(
                0f, 0f, 1f, intArrayOf(rgb or (0xF2 shl 24), rgb or (0xE6 shl 24), rgb or (0x80 shl 24), rgb), floatArrayOf(0f, 0.5f, 0.75f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        halo.alpha = (k * 255).roundToInt()
        canvas.save()
        canvas.translate(markX, markY)
        canvas.scale(markRx, HALO_UP_DP * density)
        canvas.drawCircle(0f, 0f, 1f, halo)
        canvas.restore()
    }

    private fun moveFieldTo(c: Int) {
        if (c == fieldTo) return
        fieldAnim.cancel()
        fieldFrom = fieldTop
        fieldTo = c
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() || fieldFrom == 0 || c == 0) {
            // From or to the page colour: the field's own cross-fade covers it; a snap reads cleaner.
            fieldTop = c
            invalidate()
        } else {
            fieldAnim.start()
        }
    }

    // Never anti-aliased: the solid part and the fade share an edge, and two partial coverages of one
    // pixel row let the content through ([onDraw]'s seam).
    private val solid = Paint().apply { isAntiAlias = false }
    private val fade = Paint().apply {
        isAntiAlias = false
        isDither = true
    }
    private val artSolid = Paint().apply { color = (TopScrim.ART_ALPHA * 255).roundToInt() shl 24 }
    private val artFade = Paint().apply {
        isDither = true
        shader = unitFade(0, TopScrim.ART_ALPHA)
    }
    /** The colour [fade]'s shader was built with. */
    private var builtColor = 0

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // Lumen.follow re-attaches itself on every attach: once is enough. During the host's 600 ms
        // fade the colour is taken in visible steps ([COLOR_STEP] in a channel) and on its last frame.
        com.fahadali.lumora.ui.lumen.Lumen.follow(this) { f ->
            val c = f?.let { com.fahadali.lumora.ui.lumen.Lumen.pageOf(context, it).deep or OPAQUE } ?: 0
            if (c == lumenDeep) return@follow
            val last = f == null || f.t >= 1f || lumenDeep == 0 || c == 0
            if (!last && channelDelta(c, lumenDeep) < COLOR_STEP) return@follow
            lumenDeep = c
            invalidate()
        }
    }

    override fun hasOverlappingRendering() = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (context as? android.app.Activity)?.let { registry[it] = java.lang.ref.WeakReference(this) }
    }

    override fun onDetachedFromWindow() {
        fieldAnim.cancel()
        fieldTop = fieldTo
        artAnim.cancel()
        artK = if (overArt) 1f else 0f
        lightAnim.cancel()
        lightK = if (stripLight) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0) return
        val w = width.toFloat()
        val status = statusPx.toFloat()
        val pageK = 1f - artK
        if (pageK > 0f) {
            val c = pageColor
            if (c != builtColor) {
                builtColor = c
                fade.shader = unitFade(c and 0x00FFFFFF, 1f)
            }
            val a = (pageK * TopScrim.BAND_ALPHA * 255).roundToInt()
            // ONE curve at every progress: the page colour solid down to [start] (nothing at rest:
            // round 4's opaque strip over a fade read as a band), then the fade, which leaves the
            // solid part flat at full strength (no seam where it ends) and reaches clear flat.
            // The edge between them is on a whole pixel ([TopScrim.pixelEdge]): at a fractional y
            // (STRIP_FADE_DP and TAIL_DP are fractional px at most densities, 33.75 px at the Fold's
            // 450) that row was only partly covered by each, and a 1px seam of the content showed
            // through across every poster under the band (round 3 critics, y=262 on the cover).
            // Under a strip holding only the avatar ([lightK]) the solid part is the status bar alone.
            val p = bandProgress
            val band = bandBottom.toFloat()
            val start = TopScrim.pixelEdge(TopScrim.fadeStart(status, band, barePx, tailPx, stripFadePx, p, rowBelow, lightK))
            val end = TopScrim.fadeEnd(status, restFadePx, band, barePx, tailPx, p, rowBelow, lightK)
            if (start > 0f) {
                solid.color = c
                solid.alpha = a
                canvas.drawRect(0f, 0f, w, start, solid)
            }
            fade.alpha = a
            stretch(canvas, start, end, w, fade)
            if (markRx > 0f && p > 0f) drawHalo(canvas, c, p * pageK)
        }
        if (artK > 0f) {
            val a = (artK * 255).roundToInt()
            artSolid.alpha = (TopScrim.ART_ALPHA * a).roundToInt()
            if (status > 0f) canvas.drawRect(0f, 0f, w, status, artSolid)
            artFade.alpha = a
            stretch(canvas, status, status + artFadePx, w, artFade)
        }
    }

    /** [paint]'s unit-height fade drawn from [top] to [bottom]: a canvas scale, no new shader. */
    private fun stretch(canvas: Canvas, top: Float, bottom: Float, w: Float, paint: Paint) {
        val h = bottom - top
        if (h <= 0f) return
        val saved = canvas.save()
        canvas.translate(0f, top)
        canvas.scale(1f, h)
        canvas.drawRect(0f, 0f, w, 1f, paint)
        canvas.restoreToCount(saved)
    }

    companion object {
        /** The halo's reach past LUMORA's ends, and over and under its middle. */
        private const val HALO_SIDE_DP = 26f
        private const val HALO_UP_DP = 34f

        /**
         * The shell's protection in [root] (EdgeToEdge adds it to the shell root, right above the
         * page host), or null before EdgeToEdge.install: MainActivity hands it the strip's state.
         */
        private val registry = java.util.WeakHashMap<android.app.Activity, java.lang.ref.WeakReference<TopProtectionView>>()

        /** [context]'s activity's protection, once it is attached (main thread). */
        fun forContext(context: Context): TopProtectionView? {
            var c: Context? = context
            while (c != null && c !is android.app.Activity) c = (c as? android.content.ContextWrapper)?.baseContext
            val activity = c as? android.app.Activity ?: return null
            return registry[activity]?.get()?.takeIf { it.isAttachedToWindow }
        }

        /** [a] towards [b] by [f], per channel (a colour step of the band's 600 ms fade). */
        internal fun mixArgb(a: Int, b: Int, f: Float): Int {
            fun ch(shift: Int) = ((a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * f).roundToInt() and 0xFF
            return OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        fun of(root: android.view.ViewGroup): TopProtectionView? {
            for (i in 0 until root.childCount) (root.getChildAt(i) as? TopProtectionView)?.let { return it }
            return null
        }

        private const val ART_MS = 220L
        /** The strip opening / folding: about the toolbar's own spring. */
        private const val LIGHT_MS = 280L
        private const val OPAQUE = -0x1000000 // 0xFF000000
        /** A Lumen fade is followed once its colour has moved this much in a channel (and at its end). */
        private const val COLOR_STEP = 10

        /** The fade over 0..1 in [rgb], from [maxAlpha] down to clear along [TopScrim.ALPHAS]. */
        private fun unitFade(rgb: Int, maxAlpha: Float): LinearGradient {
            val colors = IntArray(TopScrim.STOPS.size) {
                rgb or ((TopScrim.ALPHAS[it] * maxAlpha * 255).roundToInt().coerceIn(0, 255) shl 24)
            }
            return LinearGradient(0f, 0f, 0f, 1f, colors, TopScrim.STOPS, Shader.TileMode.CLAMP)
        }

        private fun channelDelta(a: Int, b: Int): Int = maxOf(
            abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
            abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
            abs((a and 0xFF) - (b and 0xFF)),
        )
    }
}

/**
 * The protection's geometry and curve, pure so they are unit-tested (TopProtectionTest). All in px
 * from the screen's top (the tests work in dp). The page's protection is the page colour solid down
 * to [fadeStart], then the [ALPHAS] curve down to clear at [fadeEnd].
 */
internal object TopScrim {
    /**
     * The resting fade past the status bar. It starts at the screen's top edge (no solid strip), so
     * the curve is still ~70% where the status bar ends, ~24% behind the strip's line (its back
     * button, the avatar's centre) and runs out softly this far below it.
     *
     * Kept at 56 (W5-TOPFADE review): the pages that never report content under the top (Library,
     * Live TV, the guide, the categories, Search) have only this over their scrolled rows. 32 left
     * them about half strength at the status bar's edge and nothing behind the back button
     * (CLAUDE.md "Top of the screen": content never shows behind the arrow). It still ends above the
     * band's bottom (the strip's line plus its gaps, 66dp), so a reporting page's first row, which is
     * at or under that while its progress is 0, is never dimmed by it.
     */
    const val FADE_DP = 56f

    /**
     * The resting fade's length past the status bar ([status]): [fade], or shorter so it has run out
     * by [limit] (px from the top: the top of a title the page draws on the strip's line, Live TV's).
     * Round 1 critics: the 56dp fade ran down over "Live TV" (its glyphs at ~status + 20dp) and
     * dulled it to a muddy gradient, the dullest text on the page. Such a page reports its scroll
     * (MainActivity.onOwnTitle), so the band takes over once anything goes under the strip. A
     * [limit] at or above the status bar's bottom (none, or insets not in yet) keeps [fade].
     */
    fun restFade(status: Float, fade: Float, limit: Float): Float =
        if (limit > status) minOf(fade, limit - status) else fade

    /** Content under the top with no strip on it (or the strip tucked away): the fade under the filled status bar. */
    const val BARE_DP = 12f
    /** Content under a strip with buttons: the fade runs out this far under the strip's band (20 → 8)... */
    // 2026-12-21 (the owner: "the top shadow during scroll is too big", then "still too tall and
    // too opaque"): the tail 8 -> 2 and the fade 20 -> 40, so the band holds full only to 38dp
    // above its bottom (the avatar's centre sits at the top of the fade, ~0.97) and ends 6dp
    // sooner; the bare fade under a tucked strip 18 -> 12; at most BAND_ALPHA strong. It wears
    // the breathing field's colour, so it reads as the glow carrying on rather than a slab.
    const val TAIL_DP = 2f

    /**
     * The band's strength at its most (2026-12-21, the owner: the band during scroll felt "too
     * opaque"): content under it stays faintly visible, the status icons still read on it. With
     * the band in the field's own colour, a solid band read as a wall across the top.
     */
    const val BAND_ALPHA = 0.8f
    /**
     * ...over this length (48 → 20, round 2 critics). Above it the page colour holds, so the whole
     * strip's line (the avatar's 52dp cookie, 6dp under the status bar, the band 8dp under it) sits
     * on it: solid to 4dp above the avatar's lower edge, ~0.92 at that edge, clear [TAIL_DP] under
     * the band. 48dp started the fade at the avatar's centre: its lower half and the row under it
     * showed through at up to ~65% (the avatar sat on the VisionQuest poster on the cover screen,
     * and over "Top rated movies"' chevron as one stacked glyph on a medium window). The clear point
     * is unchanged, so no more of the page is dimmed (the owner's "too much area"); 20dp still
     * leaves the solid part flat and reaches clear flat (no seam, TopProtectionTest).
     * Round 4: only while the strip has buttons out (or a back button). The folded avatar alone gets
     * the long fade from the status bar instead ([underHold]'s light): the solid hold down to its
     * lower edge was a ~94dp slab whose 20dp end cut the first poster row like a hard edge.
     */
    const val STRIP_FADE_DP = 40f
    /** Over art: black at this strength behind the status icons, easing out over [ART_FADE_DP]. */
    const val ART_ALPHA = 0.42f
    const val ART_FADE_DP = 36f
    /** The tallest the protection can reach under the status bar (the view's height past it). */
    const val MAX_EXTENT_DP = 132f

    /** Where the fade starts (0) and ends (1), and its strength there. */
    val STOPS = floatArrayOf(0f, 0.15f, 0.3f, 0.45f, 0.6f, 0.75f, 0.9f, 1f)

    /**
     * cos(t·π/2)^1.5: flat where it leaves the page colour (no seam), and flat again where it
     * reaches clear (no visible lower edge, the band's hard line is what this replaced).
     */
    val ALPHAS = FloatArray(STOPS.size) { i -> cos(STOPS[i] * Math.PI / 2).coerceAtLeast(0.0).pow(1.5).toFloat() }

    /**
     * Content fully under the top: where the fade reaches clear. [bandBottom] at the status bar
     * ([status]: no strip, or tucked away) = the status bar plus [bare]; at the strip's band =
     * [tail] past it (the band itself with a page-coloured row under it, [rowBelow]); in between
     * (the strip tucking away), in between. Never shorter than [bare].
     *
     * [light] (0..1, [lightOf]): the strip holds only the avatar. Then the fade reaches clear AT the
     * band's bottom, never past it: one long fade over the strip's line (~66dp on a phone, the
     * critics' "at least 40-56dp"), and the row header under the band is at full ink. It shortens
     * to [bare] with the strip's tuck, as the band's bottom rises to the status bar's.
     */
    fun underEnd(status: Float, bandBottom: Float, bare: Float, tail: Float, rowBelow: Boolean, light: Float = 0f): Float {
        val withButtons = maxOf(status + bare, if (rowBelow) bandBottom else bandBottom + tail)
        val k = lightOf(light, rowBelow)
        if (k == 0f) return withButtons
        val avatarOnly = maxOf(status + bare, bandBottom)
        return withButtons + (avatarOnly - withButtons) * k
    }

    /**
     * Content fully under the top: the page colour holds solid down to here. The status bar's bottom
     * for a bare status bar; with a strip with buttons, [stripFade] above its band's bottom plus
     * [tail]: just above the strip line's bottom, so all of every button is on it (where it is
     * whether or not a page-coloured row ends the fade at the band). With only the avatar on the
     * strip ([light] 1): the status bar's bottom, the avatar on the long fade (round 4 critics: the
     * solid hold down to its lower edge read as a ~94dp dark slab with a near-hard edge that sliced
     * the first poster row). The opaque avatar needs no slab to read.
     */
    fun underHold(status: Float, bandBottom: Float, tail: Float, stripFade: Float, light: Float = 0f): Float {
        val withButtons = maxOf(status, bandBottom + tail - stripFade)
        val k = light.coerceIn(0f, 1f)
        return withButtons + (status - withButtons) * k
    }

    /**
     * How much of the avatar-only geometry applies: [light], except over a page-coloured row right
     * under the band ([rowBelow]), which the band must reach solid (its top edge would be a hard
     * line against content seen through a fade).
     */
    fun lightOf(light: Float, rowBelow: Boolean): Float = if (rowBelow) 0f else light.coerceIn(0f, 1f)

    /**
     * Where the fade starts (px from the top): the screen's top edge at rest ([progress] 0: one soft
     * gradient over the status bar and past it), [underHold] once content is under the top. The
     * solid part grows in with [progress]; the curve leaves it at full strength, so no seam at any
     * progress. [light]: the strip holds only the avatar ([underHold]).
     */
    fun fadeStart(
        status: Float, bandBottom: Float, bare: Float, tail: Float, stripFade: Float, progress: Float, rowBelow: Boolean,
        light: Float = 0f,
    ): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p == 0f) return 0f
        val k = lightOf(light, rowBelow)
        val hold = underHold(status, bandBottom, tail, stripFade, k)
        return minOf(hold, underEnd(status, bandBottom, bare, tail, rowBelow, k)) * p
    }

    /**
     * Where the fade reaches clear (px from the top): [status] + [fade] at rest, [underEnd] once
     * content is under the top ([progress] 1), in between on the way. [light]: the strip holds only
     * the avatar ([underEnd]).
     */
    fun fadeEnd(
        status: Float, fade: Float, bandBottom: Float, bare: Float, tail: Float, progress: Float, rowBelow: Boolean,
        light: Float = 0f,
    ): Float {
        val rest = status + fade
        val p = progress.coerceIn(0f, 1f)
        if (p == 0f) return rest
        return rest + (underEnd(status, bandBottom, bare, tail, rowBelow, light) - rest) * p
    }

    /**
     * [y] on a whole pixel: the solid part's bottom and the fade's top are drawn there, so no pixel
     * row is split between them (a split row is covered by neither in full, and the content showed
     * through as a 1px seam).
     */
    fun pixelEdge(y: Float): Float = kotlin.math.round(y)

    /**
     * The protection's strength (0..1) at [y], as drawn: solid above [start], the curve between the
     * stops (linear, as the gradient interpolates) down to clear at [end]. Tests only.
     */
    fun alphaAt(y: Float, start: Float, end: Float): Float {
        if (y < start) return 1f
        if (y >= end || end <= start) return 0f
        val t = (y - start) / (end - start)
        var i = 1
        while (i < STOPS.size - 1 && STOPS[i] < t) i++
        val f = ((t - STOPS[i - 1]) / (STOPS[i] - STOPS[i - 1])).coerceIn(0f, 1f)
        return ALPHAS[i - 1] + (ALPHAS[i] - ALPHAS[i - 1]) * f
    }
}
