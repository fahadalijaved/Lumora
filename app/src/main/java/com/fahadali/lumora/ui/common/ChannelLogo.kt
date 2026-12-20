package com.fahadali.lumora.ui.common

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.ViewOutlineProvider
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import coil3.decode.DataSource
import coil3.dispose
import coil3.load
import coil3.network.HttpException
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.CineType
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.cine.CineArt
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How a channel logo reads (P71): mostly LIGHT (a white word mark on transparent), mostly DARK (a
 * black one), or MIXED (colourful, or both). [ChannelLogo] picks the plate behind it from this, so
 * a white transparent logo no longer vanishes in light mode, nor a black one in dark mode.
 */
object LogoTone {

    enum class Tone { LIGHT, DARK, MIXED }

    /** A pixel at least this bright (relative luminance, 0..1) counts as light: white, light grey, yellow. */
    private const val LIGHT_LUM = 0.45
    /** At most this bright counts as dark: black, charcoal, navy. */
    private const val DARK_LUM = 0.10
    /** "Mostly": this share of the solid pixels... */
    private const val MAJOR = 0.5
    /** ...with at most this share of the other kind (a white mark with a black outline is MIXED). */
    private const val MINOR = 0.15
    /** Pixels fainter than this (alpha) are soft edges and shadows, not the logo. */
    private const val SOLID_ALPHA = 64
    /** The sampling grid's longer side. */
    private const val GRID = 48

    private val known = UrlLru<Tone>(256)

    /**
     * The tone of a logo's pixels (ARGB, not premultiplied): the alpha-weighted share of light and
     * dark among its solid pixels. Nothing solid (all transparent): MIXED. Pure.
     */
    fun classify(pixels: IntArray): Tone {
        var light = 0.0
        var dark = 0.0
        var total = 0.0
        for (c in pixels) {
            val a = c ushr 24
            if (a < SOLID_ALPHA) continue
            val w = a / 255.0
            val l = luminance(c)
            total += w
            if (l >= LIGHT_LUM) light += w else if (l <= DARK_LUM) dark += w
        }
        if (total == 0.0) return Tone.MIXED
        val lightShare = light / total
        val darkShare = dark / total
        return when {
            lightShare >= MAJOR && darkShare <= MINOR -> Tone.LIGHT
            darkShare >= MAJOR && lightShare <= MINOR -> Tone.DARK
            else -> Tone.MIXED
        }
    }

    /**
     * [bitmap]'s tone, remembered for [url] (the same logo is drawn on many tiles and binds). A
     * hardware bitmap can't be read: MIXED, and not remembered.
     */
    fun of(url: String, bitmap: Bitmap): Tone {
        known[url]?.let { return it }
        if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE || bitmap.width <= 0 || bitmap.height <= 0) return Tone.MIXED
        val tone = try {
            classify(sample(bitmap))
        } catch (_: Exception) {
            return Tone.MIXED
        }
        known[url] = tone
        return tone
    }

    /** The tone already measured for [url]; null: not yet (or no url). */
    fun cached(url: String?): Tone? = url?.let { known[it] }

    /** A grid of about [GRID] x [GRID] of [b]'s pixels (a small decode is read whole). */
    private fun sample(b: Bitmap): IntArray {
        val sx = maxOf(1, b.width / GRID)
        val sy = maxOf(1, b.height / GRID)
        val cols = (b.width + sx - 1) / sx
        val rows = (b.height + sy - 1) / sy
        val out = IntArray(cols * rows)
        var i = 0
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                out[i++] = b.getPixel(x, y)
                x += sx
            }
            y += sy
        }
        return if (i == out.size) out else out.copyOf(i)
    }

    /** sRGB relative luminance (WCAG), 0..1, of an ARGB colour (alpha ignored). Pure. */
    fun luminance(argb: Int): Double {
        fun lin(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(argb shr 16 and 0xFF) + 0.7152 * lin(argb shr 8 and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }
}

/**
 * A channel's logo on one rounded plate that suits it (P71), for Home's channel tiles, the recent
 * strip, Events now, lists and search: a LIGHT logo on a dark plate, a DARK logo on a light plate,
 * MIXED on the tonal card colour. No logo, or one that fails: the channel's initials in white on
 * its own colour ([TitleArt.gradient]), never a generic icon.
 *
 * The plate is the view's background (clipped to its rounded outline), the logo fits inside it with
 * padding. A plate is artwork (Lumora Cinematic, docs/DESIGN_CINEMATIC.md 3.3): its corners are at
 * most 8dp (CineArt.RADIUS_DP), whatever radius a host still passes from before (Home and Library
 * passed 14dp: inside their 8dp frames the frame's placeholder showed in the corners around the
 * plate; Recent channels passed 20dp). A smaller radius is kept.
 *
 * While a logo is still unmeasured the plate is tonal; it settles into its colour in one short fade
 * when the logo arrives (from memory it is simply right). Hosts call [clear] when a tile is recycled
 * for something else.
 */
object ChannelLogo {

    /** The plate behind a light logo. */
    const val DARK_PLATE = 0xFF2A2C31.toInt()
    /** The plate behind a dark logo. */
    const val LIGHT_PLATE = 0xFFF2F3F5.toInt()

    private const val PLATE_FADE_MS = 180L

    /** Logos that failed this run (a dead link): straight to the initials next time. */
    private val failed = UrlLru<Boolean>(256)

    /** A plate's colour fade in flight, per view (cancelled when the view is bound again). */
    private val fades = WeakHashMap<ImageView, ValueAnimator>()

    /** The initials' face: Lumora's Roboto Flex at 700 (CineType caches it). */
    private val bold: Typeface get() = CineType.typeface(700)

    fun bind(view: ImageView, url: String?, name: String, radiusDp: Float = CineArt.RADIUS_DP) {
        clear(view)
        val radius = min(radiusDp, CineArt.RADIUS_DP) * view.resources.displayMetrics.density
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        view.clipToOutline = true
        ImageViewCompat.setImageTintList(view, null)
        val u = url?.trim()?.takeIf { it.isNotEmpty() }
        if (u == null || failed[u] == true) {
            showInitials(view, name, radius)
            return
        }
        val known = LogoTone.cached(u)
        view.background = plate(plateColor(view, known), radius)
        val pad = paddingFor(view)
        view.setPadding(pad, pad, pad, pad)
        view.load(u) {
            // Read on a software canvas (LogoTone); logos are small.
            allowHardware(false)
            crossfade(true)
            listener(
                onSuccess = { _, result ->
                    val bmp = try { result.image.toBitmap() } catch (_: Exception) { null }
                    val tone = bmp?.let { LogoTone.of(u, it) } ?: LogoTone.Tone.MIXED
                    if (tone != known) settlePlate(view, plateColor(view, tone), animate = result.dataSource != DataSource.MEMORY_CACHE)
                },
                onError = { _, result ->
                    if (!retryable(result.throwable)) failed[u] = true
                    showInitials(view, name, radius)
                },
            )
        }
    }

    /** No connection, a timeout, a server hiccup: worth asking again next time (a 404 isn't). */
    private fun retryable(e: Throwable): Boolean =
        e is java.io.IOException || (e is HttpException && e.response.code.let { it >= 500 || it == 408 || it == 429 })

    /** Nothing of the channel shown before: request cancelled, no picture, no plate. */
    fun clear(view: ImageView) {
        view.dispose()
        fades.remove(view)?.cancel()
        view.setImageDrawable(null)
        view.background = null
        view.setPadding(0, 0, 0, 0)
    }

    /**
     * Two letters for a channel without a logo: the first letters of its first two words ("BBC One"
     * -> "BO", "MBC 1" -> "M1"), the first two of a single word ("Netflix" -> "NE"), a short acronym
     * whole ("CNN"). Provider tags ("UK:", "|AR|") and quality words (HD, FHD, 4K) don't count. Pure.
     */
    fun initials(name: String): String {
        val words = WORD.findAll(Titles.clean(name)).map { it.value }
            .filter { it.uppercase(Locale.ROOT) !in NOISE }.toList()
            .ifEmpty { WORD.findAll(name).map { it.value }.toList() }
        if (words.isEmpty()) return ""
        val first = words[0]
        if (words.size == 1) {
            val acronym = first.length <= 3 && first.all { !it.isLetter() || it.isUpperCase() }
            return (if (acronym) first else first.take(2)).uppercase(Locale.ROOT)
        }
        return (firstChar(first) + firstChar(words[1])).uppercase(Locale.ROOT)
    }

    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val NOISE = setOf("HD", "FHD", "UHD", "SD", "4K", "8K", "HEVC", "H264", "H265", "HDR", "RAW", "VIP", "LIVE")

    private fun firstChar(s: String): String = s.substring(0, Character.charCount(s.codePointAt(0)))

    private fun plateColor(view: ImageView, tone: LogoTone.Tone?): Int = when (tone) {
        LogoTone.Tone.LIGHT -> DARK_PLATE
        LogoTone.Tone.DARK -> LIGHT_PLATE
        else -> ContextCompat.getColor(view.context, R.color.button_tonal)
    }

    private fun plate(color: Int, radius: Float) = GradientDrawable().apply {
        cornerRadius = radius
        setColor(color)
    }

    /** The plate takes its colour: at once (from memory, nothing to watch), else in one short fade. */
    private fun settlePlate(view: ImageView, to: Int, animate: Boolean) {
        val plate = view.background as? GradientDrawable ?: return
        val from = plate.color?.defaultColor ?: to
        fades.remove(view)?.cancel()
        if (!animate || from == to || !view.isAttachedToWindow) {
            plate.setColor(to)
            return
        }
        val anim = ValueAnimator.ofArgb(from, to).apply {
            duration = PLATE_FADE_MS
            interpolator = Motion.DECELERATE
            addUpdateListener { plate.setColor(it.animatedValue as Int) }
        }
        fades[view] = anim
        anim.start()
    }

    private fun showInitials(view: ImageView, name: String, radius: Float) {
        fades.remove(view)?.cancel()
        LumoraFonts.init(view.context)
        view.background = TitleArt.gradient(name).apply { cornerRadius = radius }
        view.setPadding(0, 0, 0, 0)
        view.setImageDrawable(InitialsDrawable(initials(name), bold))
    }

    /** ~14% of the tile's smaller side (its set size, else its laid-out one), 6..16dp. */
    private fun paddingFor(view: ImageView): Int {
        val d = view.resources.displayMetrics.density
        val lp = view.layoutParams
        val w = lp?.width?.takeIf { it > 0 } ?: view.width
        val h = lp?.height?.takeIf { it > 0 } ?: view.height
        val side = if (w > 0 && h > 0) min(w, h) else 0
        if (side == 0) return (10 * d).roundToInt()
        return (side * 0.14f).coerceIn(6 * d, 16 * d).roundToInt()
    }

    /** White initials centred on the plate, scaled to the tile. */
    private class InitialsDrawable(private val text: String, private val face: Typeface) : Drawable() {
        private val paint = Paint()
        private var alphaValue = 255
        private var filter: ColorFilter? = null

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (text.isEmpty() || b.isEmpty) return
            // Reset every draw (CLAUDE.md: a reused paint kept the last draw's alpha).
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.WHITE
            paint.alpha = alphaValue
            paint.colorFilter = filter
            paint.typeface = face
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = min(b.width(), b.height()) * (if (text.length > 2) 0.30f else 0.36f)
            val widest = b.width() * 0.8f
            val w = paint.measureText(text)
            if (w > widest) paint.textSize = paint.textSize * widest / w
            val fm = paint.fontMetrics
            canvas.drawText(text, b.exactCenterX(), b.exactCenterY() - (fm.ascent + fm.descent) / 2f, paint)
        }

        override fun setAlpha(alpha: Int) {
            alphaValue = alpha
            invalidateSelf()
        }

        override fun getAlpha(): Int = alphaValue

        override fun setColorFilter(colorFilter: ColorFilter?) {
            filter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

/**
 * A small least-recently-used map by url, safe from any thread. Plain JVM (no android.util), so the
 * pure parts of the objects that hold one stay unit-testable.
 */
internal class UrlLru<V>(private val max: Int) {
    private val map = object : LinkedHashMap<String, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?) = size > max
    }

    @Synchronized
    operator fun get(key: String): V? = map[key]

    @Synchronized
    operator fun set(key: String, value: V) {
        map[key] = value
    }
}
