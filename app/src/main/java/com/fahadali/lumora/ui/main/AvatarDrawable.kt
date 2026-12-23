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
 * A profile's picture: a small light of its own ([color] in the deep, two soft glows over it, the way Home's page breathes) with a
 * sign on it ([ProfileSigns]) or the profile's first letter. Drawn in code, crisp at any size, the same on phone and TV.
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
    private var baseAlpha = 255

    // The light, made once per size (all on a 100 x 100 grid).
    private val deep = tone(-8f, 0.17f, 0.8f)
    private val glows: List<Shader> by lazy {
        val turn = if (hue in 14f..72f) -32f else 34f
        listOf(
            glow(18f, 96f, 98f, tone(0f, 0.60f, 1.08f), 255, 0.62f),
            glow(96f, 4f, 82f, tone(turn, 0.56f, 1f), 225, 0.42f),
            glow(80f, 100f, 46f, tone(-turn * 0.7f, 0.55f, 1f), 130, 0.4f),
            // A little dark behind the sign, and a light from above.
            glow(50f, 52f, 40f, tone(0f, 0.10f, 0.7f), 92, 0.6f),
            LinearGradient(0f, 0f, 0f, 46f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP),
        )
    }
    private val rim: Shader by lazy { LinearGradient(0f, 0f, 0f, 100f, 0x60FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP) }
    private val white: Shader by lazy { LinearGradient(0f, 24f, 0f, 78f, 0xFFFFFFFF.toInt(), tone(0f, 0.88f, 0.9f), Shader.TileMode.CLAMP) }

    private val hue: Float get() = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }[0]

    /** The colour [turn] degrees on, at [light], its strength times [strong]. */
    private fun tone(turn: Float, light: Float, strong: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[0] = (hsl[0] + turn).mod(360f)
        hsl[1] = (hsl[1] * strong).coerceIn(0f, 1f)
        hsl[2] = light
        return ColorUtils.HSLToColor(hsl)
    }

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
            c.restore()
            return
        }
        val said = letter ?: if (style == ProfileSigns.INITIAL) initial ?: "?" else null
        // Reset the paint before every stroke of it: what the last one left (a shader, an alpha) stays on it otherwise.
        p.reset()
        p.isAntiAlias = true
        p.shader = white
        p.alpha = baseAlpha
        p.setShadowLayer(5f, 0f, 0.5f, ColorUtils.setAlphaComponent(tone(0f, 0.72f, 1f), 120 * baseAlpha / 255))
        if (said != null) {
            p.textAlign = Paint.Align.CENTER
            p.typeface = face()
            p.textSize = if (said.length > 1) 40f else 52f
            val fm = p.fontMetrics
            c.drawText(said, 50f, 50f - (fm.ascent + fm.descent) / 2f - 1f, p)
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
        if (!circle && !tile) return
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f
        p.shader = rim
        p.alpha = baseAlpha
        r.inset(0.8f, 0.8f)
        shape(c)
        r.inset(-0.8f, -0.8f)
    }

    private fun shape(c: Canvas) = when {
        circle -> c.drawOval(r, p)
        tile -> c.drawRoundRect(r, 30f, 30f, p)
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

        /** A softer second stop for a single picked colour. */
        fun shade(color: Int): Int = ColorUtils.blendARGB(color, 0xFF000000.toInt(), 0.28f)
    }
}
