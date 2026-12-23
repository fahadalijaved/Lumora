package com.fahadali.lumora.ui.main

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * A profile's picture: a Material 3 Expressive shape ([ProfileShapes]) in the tones of its colour, as a tonal button is, with a lit rim
 * and a sign ([ProfileSigns]), the profile's first letter, or a photo on it. It draws its whole self, crisp at any size, the same on
 * phone and TV: no host cuts it or paints under it. The glow round it is the host's (lumoraGlow / TvHalo).
 *
 * (2026-12-23, the owner, of a black disc in a thin ring: "should have been M3E like + glow". Before that: twelve cartoon characters.)
 */
class AvatarDrawable(
    /** A sign's number, [ProfileSigns.INITIAL] or [ProfileSigns.NONE] (the shape alone: a colour to choose). */
    private val style: Int,
    private val color: Int,
    /** Natural size in px (toolbar icons need one to be centred like the other icons); -1 = none. */
    private val intrinsic: Int = -1,
    /** An initial instead of a sign (an IPTV playlist's button). */
    private val letter: String? = null,
    /** False, with [letter]: the letter alone in [ink], for a host that paints the shape itself in the page's scheme (MainActivity.letterTint). */
    private val tile: Boolean = true,
    private val ink: Int = 0xFFFFFFFF.toInt(),
    /** The profile's first letter, drawn when [style] is [ProfileSigns.INITIAL]. */
    private val initial: String? = null,
    val shape: Int = 0,
    private val photo: android.graphics.Bitmap? = null,
) : Drawable() {
    /** An initial on the page's scheme, not a profile's own picture ([tile]: its host paints under it). */
    val isLetter: Boolean get() = letter != null && !tile

    /** Its own middle tone and its light, for a host that has something of it to paint (the button it stands on, the glow behind it). */
    val tone: Int get() = tones.bottom
    val light: Int get() = tones.rim

    /** A finger on it: 0 its shape, 1 a circle. Read at the next draw. */
    var press = 0f

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val sign = Path()
    private val box = android.graphics.Rect()
    private var baseAlpha = 255
    private var filter: ColorFilter? = null
    private val tones by lazy { tones(color) }
    private val still: Path by lazy { ProfileShapes.path(shape) }

    /** On a 100 x 100 grid. */
    private val fill: Shader by lazy {
        val b = photo
        if (b == null) LinearGradient(0f, 0f, 0f, 100f, tones.top, tones.bottom, Shader.TileMode.CLAMP)
        else android.graphics.BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(placed(b))
        }
    }

    /** Which square of the photo shows; null: its middle. Set while somebody moves it. */
    var part: FaceCrop.Square? = null
        set(v) {
            field = v
            if (photo != null) fill.setLocalMatrix(placed(photo))
            invalidateSelf()
        }

    private fun placed(b: android.graphics.Bitmap) = Matrix().apply {
        val side = minOf(b.width, b.height).toFloat()
        val q = part ?: FaceCrop.Square((b.width - side) / 2f, (b.height - side) / 2f, side)
        setTranslate(-q.left, -q.top)
        postScale(100f / q.side, 100f / q.side)
    }

    /** Reset before every stroke of it: what the last one left (a shader, an alpha) stays on a paint otherwise. */
    private fun fresh() {
        p.reset()
        p.isAntiAlias = true
        p.isFilterBitmap = true
        p.isDither = true
        p.colorFilter = filter
    }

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
        val outline = if (press > 0.004f) ProfileShapes.path(shape, press) else still
        fresh()
        p.shader = fill
        p.alpha = baseAlpha
        c.drawPath(outline, p)
        // The rim, inside the edge: its light is the glow's colour.
        c.save()
        c.scale(1f - RIM / 100f, 1f - RIM / 100f, 50f, 50f)
        fresh()
        p.style = Paint.Style.STROKE
        p.strokeWidth = RIM
        p.color = tones.rim
        p.alpha = (if (photo == null) 215 else 235) * baseAlpha / 255
        c.drawPath(outline, p)
        c.restore()
        val said = letter ?: if (style == ProfileSigns.INITIAL) initial ?: "?" else null
        if (photo == null && (said != null || style != ProfileSigns.NONE)) {
            fresh()
            p.color = tones.ink
            p.alpha = baseAlpha
            if (said != null) {
                p.typeface = face()
                p.textSize = if (said.length > 1) 38f else 48f
                // In the middle as it is drawn, not as its font's line is.
                p.getTextBounds(said, 0, said.length, box)
                c.drawText(said, 50f - box.exactCenterX(), 50f - box.exactCenterY(), p)
            } else c.drawPath(signPath(), p)
        }
        c.restore()
    }

    /** The sign in the middle, not quite half the picture wide. */
    private fun signPath(): Path {
        if (sign.isEmpty) {
            val from = ProfileSigns.path(style)
            val r = RectF()
            @Suppress("DEPRECATION") from.computeBounds(r, true)
            val k = minOf(47f / maxOf(r.width(), r.height()), 2.3f)
            sign.addPath(from, Matrix().apply { setTranslate(-r.centerX(), -r.centerY()); postScale(k, k); postTranslate(50f, 50f) })
            sign.fillType = from.fillType
        }
        return sign
    }

    private fun letterAlone(c: Canvas, w: Float, h: Float) {
        fresh()
        p.color = ink
        p.alpha = android.graphics.Color.alpha(ink) * baseAlpha / 255
        p.textSize = h * 0.5f
        p.typeface = letterFace()
        val said = letter.orEmpty()
        p.getTextBounds(said, 0, said.length, box)
        c.drawText(said, w / 2f - box.exactCenterX(), h / 2f - box.exactCenterY(), p)
    }

    override fun getIntrinsicWidth() = intrinsic
    override fun getIntrinsicHeight() = intrinsic

    /** Alpha set from outside (fades); the drawing re-applies it each frame. */
    override fun setAlpha(alpha: Int) {
        baseAlpha = alpha
        invalidateSelf()
    }

    /** A separate instance (own paint / alpha), e.g. for the chip, so the toolbar fading its icon can't dim it. */
    fun copy() = AvatarDrawable(style, color, intrinsic, letter, tile, ink, initial, shape, photo).also { it.bounds = bounds }
    override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter }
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

        /** [look] as it is drawn everywhere; [photo]: its picture, already read (a look with one and no [photo] yet shows its tones alone). */
        fun of(look: com.fahadali.lumora.data.stremio.StremioProfiles.Look, intrinsic: Int = -1, photo: android.graphics.Bitmap? = null) =
            AvatarDrawable(if (look.photo != null && photo == null) ProfileSigns.NONE else look.avatar, look.color, intrinsic, initial = look.initial, shape = look.shape, photo = photo)

        private const val RIM = 2.6f

        /** A colour's tones, as M3's containers have them: [top] to [bottom] under [ink], and the lit [rim]. */
        class Tones(val top: Int, val bottom: Int, val rim: Int, val ink: Int)

        fun tones(color: Int): Tones {
            val lch = com.fahadali.lumora.ui.lumen.Oklch.toLch(color)
            val c = maxOf(lch[1] * 1.6f, 0.05f)
            fun at(l: Float, most: Float) = com.fahadali.lumora.ui.lumen.Oklch.fromLch(l, minOf(c, most), lch[2])
            return Tones(at(0.51f, 0.15f), at(0.40f, 0.125f), at(0.82f, 0.17f), at(0.94f, 0.05f))
        }

        /** A softer second stop for a single picked colour. */
        fun shade(color: Int): Int = ColorUtils.blendARGB(color, 0xFF000000.toInt(), 0.28f)
    }
}
