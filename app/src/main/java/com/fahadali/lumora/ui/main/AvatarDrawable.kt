package com.fahadali.lumora.ui.main

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * A profile's picture: dark inside, a ring of its light round it ([color]; brighter at two sides) that falls a little way in, as a hero
 * card is lit, with a sign on it ([ProfileSigns]) or the profile's first letter. Drawn in code, crisp at any size, the same on phone and
 * TV. (2026-12-23, the owner, of a circle filled with colour: "it should have been something like hero cards where glow is on the
 * ring's sides".)
 *
 * Until 2026-12-23 these were twelve cartoon characters on flat tiles (the owner: "very basic ... copy paste of Netflix").
 */
class AvatarDrawable(
    /** A sign's number, or [ProfileSigns.INITIAL]. */
    private val style: Int,
    private val color: Int,
    /** Not drawn any more (the light makes its own second colour); kept for the callers that pass the pair. */
    private val bottom: Int = color,
    /** Natural size in px (toolbar icons need one to be centred like the other icons); -1 = none. */
    private val intrinsic: Int = -1,
    /** A round picture (the profile button in toolbars and chips). */
    private val circle: Boolean = false,
    /** An initial instead of a sign (an IPTV playlist's button). */
    private val letter: String? = null,
    /**
     * A shape of its own: a rounded square. False: with [letter], the letter alone, for a host that paints the disc itself
     * (Settings' profile card takes Lumora's scheme); without, the light to the very edges, for a host that cuts it (the cookie).
     */
    private val tile: Boolean = true,
    /**
     * The initial's colour ([letter] only): white on a profile-style tile; the phone's shell passes
     * the page scheme's onPrimaryContainer with a primaryContainer disc (MainActivity.letterTint).
     */
    private val ink: Int = 0xFFFFFFFF.toInt(),
    /** The profile's first letter, drawn when [style] is [ProfileSigns.INITIAL]. */
    private val initial: String? = null,
) : Drawable() {
    /**
     * An initial (an IPTV playlist's button), not a profile's own picture: its colour is not one
     * the user picked, so the phone's shell paints it in the page's scheme (MainActivity.letterTint:
     * primaryContainer under, onPrimaryContainer [ink]), never the palette's indigo / violet by id.
     */
    val isLetter: Boolean get() = letter != null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val sign = Path()
    private val ink2 = android.graphics.Rect()
    private var baseAlpha = 255

    // The light, made once per size (all on a 100 x 100 grid): dark inside, lit from its edge, like a hero card in focus.
    // The app's own roles for this colour (a page's deep, its accent, its glow), not the raw colour: that was louder than any accent beside it.
    private val roles by lazy { ProfileLight.roles(color) }
    private val deep get() = ColorUtils.blendARGB(roles.deep, 0xFF000000.toInt(), 0.34f)
    private val edge get() = roles.accent
    private val glows: List<Shader> by lazy {
        fun at(a: Int) = ColorUtils.setAlphaComponent(edge, a)
        listOf(
            // From the ring inwards, all round and thin; and more of it at two sides, low left and high right.
            if (circle || !tile) RadialGradient(50f, 50f, 50f, intArrayOf(at(0), at(0), at(46), at(150)), floatArrayOf(0f, 0.62f, 0.86f, 1f), Shader.TileMode.CLAMP)
            else RadialGradient(50f, 50f, 68f, intArrayOf(at(0), at(0), at(46), at(130)), floatArrayOf(0f, 0.54f, 0.78f, 1f), Shader.TileMode.CLAMP),
            glow(4f, 82f, 46f, edge, 150, 0.36f),
            glow(96f, 18f, 46f, edge, 125, 0.36f),
        )
    }
    /** The ring: brightest at the same two sides. */
    private val rim: Shader by lazy {
        val lit = roles.accent
        val bright = roles.glow
        fun at(c: Int, a: Int) = ColorUtils.setAlphaComponent(c, a)
        android.graphics.SweepGradient(
            50f, 50f,
            intArrayOf(at(lit, 235), at(lit, 105), at(lit, 110), at(bright, 255), at(lit, 110), at(lit, 90), at(bright, 240), at(lit, 235)),
            floatArrayOf(0f, 0.12f, 0.27f, 0.39f, 0.52f, 0.72f, 0.90f, 1f),
        )
    }
    private val white: Shader by lazy { LinearGradient(0f, 24f, 0f, 78f, 0xFFFFFFFF.toInt(), ColorUtils.blendARGB(0xFFFFFFFF.toInt(), roles.glow, 0.42f), Shader.TileMode.CLAMP) }

    private fun glow(x: Float, y: Float, radius: Float, c: Int, alpha: Int, middle: Float) = RadialGradient(
        x, y, radius,
        intArrayOf(ColorUtils.setAlphaComponent(c, alpha), ColorUtils.setAlphaComponent(c, (alpha * middle).toInt()), ColorUtils.setAlphaComponent(c, 0)),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
    )

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        if (letter != null && !tile) {
            letterAlone(c, b.width().toFloat(), b.height().toFloat())
            c.restore()
            return
        }
        c.scale(b.width() / 100f, b.height() / 100f)
        r.set(0f, 0f, 100f, 100f)
        light(c)
        if (letter == null && style == ProfileSigns.NONE) {
            // A colour to choose: the colour itself, in its ring.
            p.reset()
            p.isAntiAlias = true
            p.color = roles.accent
            p.alpha = baseAlpha
            c.drawCircle(50f, 50f, 27f, p)
            c.restore()
            return
        }
        val said = letter ?: if (style == ProfileSigns.INITIAL) initial ?: "?" else null
        // Reset the paint before every stroke of it: what the last one left (a shader, an alpha) stays on it otherwise.
        p.reset()
        p.isAntiAlias = true
        p.shader = white
        p.alpha = baseAlpha
        if (said != null) {
            p.textAlign = Paint.Align.CENTER
            p.typeface = face()
            p.textSize = if (said.length > 1) 38f else 50f
            // In the middle as it is drawn, not as its font's line is.
            p.textAlign = Paint.Align.LEFT
            p.getTextBounds(said, 0, said.length, ink2)
            c.drawText(said, 50f - ink2.exactCenterX(), 50f - ink2.exactCenterY(), p)
        } else {
            c.drawPath(signPath(), p)
        }
        c.restore()
    }

    /** The sign in the middle, half the picture wide. */
    private fun signPath(): Path {
        if (sign.isEmpty) {
            val from = ProfileSigns.path(style)
            val box = RectF()
            @Suppress("DEPRECATION") from.computeBounds(box, true)
            val k = minOf(50f / maxOf(box.width(), box.height()), 2.45f)
            sign.addPath(from, Matrix().apply { setTranslate(-box.centerX(), -box.centerY()); postScale(k, k); postTranslate(50f, 50f) })
            sign.fillType = from.fillType
        }
        return sign
    }

    private fun light(c: Canvas) {
        fun fill(shader: Shader?, plain: Int = 0xFF000000.toInt()) {
            p.reset()
            p.isAntiAlias = true
            p.color = plain
            p.shader = shader
            p.alpha = baseAlpha
            shape(c)
        }
        fill(null, deep)
        glows.forEach { fill(it) }
        ringStroke(c)
    }

    private fun ringOnly(c: Canvas, b: android.graphics.Rect) {
        if (b.isEmpty) return
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        c.scale(b.width() / 100f, b.height() / 100f)
        r.set(0f, 0f, 100f, 100f)
        ringStroke(c)
        c.restore()
    }

    private fun ringStroke(c: Canvas) {
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f
        p.shader = rim
        p.alpha = baseAlpha
        r.inset(1.1f, 1.1f)
        shape(c)
        r.inset(-1.1f, -1.1f)
    }

    private fun shape(c: Canvas) = when {
        circle -> c.drawOval(r, p)
        tile -> c.drawRoundRect(r, 30f, 30f, p)
        // To the very edges for the host's own cut; the ring is the circle it cuts.
        p.style == Paint.Style.STROKE -> c.drawOval(r, p)
        else -> c.drawRect(r, p)
    }

    private fun letterAlone(c: Canvas, w: Float, h: Float) {
        p.reset()
        p.isAntiAlias = true
        p.color = ink
        p.alpha = android.graphics.Color.alpha(ink) * baseAlpha / 255
        p.textAlign = Paint.Align.CENTER
        p.textSize = h * 0.5f
        p.typeface = letterFace()
        val fm = p.fontMetrics
        c.drawText(letter.orEmpty(), w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p)
    }

    override fun getIntrinsicWidth() = intrinsic
    override fun getIntrinsicHeight() = intrinsic

    /** Alpha set from outside (fades); the drawing re-applies it each frame. */
    override fun setAlpha(alpha: Int) {
        baseAlpha = alpha
        invalidateSelf()
    }

    /** A separate instance (own paint / alpha), e.g. for the chip, so the toolbar fading its icon can't dim it. */
    fun copy() = AvatarDrawable(style, color, bottom, intrinsic, circle, letter, tile, ink, initial).also { it.bounds = bounds }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val COUNT = ProfileSigns.COUNT

        /**
         * The letter's face: Lumora's Roboto Flex at 700 (docs/M3E_MIGRATION.md "Type"), on the
         * phone and the TV alike (TV wave 1: the TV app is Lumora too; FocusRing initialises the
         * bundled face on every activity, the TV's included).
         */
        private fun letterFace(): android.graphics.Typeface = com.fahadali.lumora.ui.cine.CineType.typeface(700)

        /** Where the rounded face of the titles and the tabs comes from (LumoraApp): read once, when the first letter is drawn. */
        var roundFace: (() -> android.graphics.Typeface?)? = null
        private val round: android.graphics.Typeface? by lazy { runCatching { roundFace?.invoke() }.getOrNull() }
        private fun face(): android.graphics.Typeface = round ?: letterFace()

        /** [look] as it is drawn everywhere ([circle], [tile]: as the constructor has them); a photo is the host's to show. */
        fun of(look: com.fahadali.lumora.data.stremio.StremioProfiles.Look, intrinsic: Int = -1, circle: Boolean = false, tile: Boolean = true) =
            AvatarDrawable(look.avatar, look.color, look.color, intrinsic, circle, null, tile, initial = look.initial)

        /** The ring alone, over a photo that is a profile's picture ([color]: [ProfileLight.halo]). */
        fun ring(color: Int): Drawable = object : Drawable() {
            private val look = AvatarDrawable(ProfileSigns.NONE, color, circle = true)
            override fun draw(canvas: Canvas) = look.ringOnly(canvas, bounds)
            override fun setAlpha(alpha: Int) { look.baseAlpha = alpha }
            override fun setColorFilter(colorFilter: ColorFilter?) = Unit
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }

        /** A softer second stop for a single picked colour. */
        fun shade(color: Int): Int = ColorUtils.blendARGB(color, 0xFF000000.toInt(), 0.28f)
    }
}
