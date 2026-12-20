package com.fahadali.lumora.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import coil3.imageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.target
import coil3.toBitmap
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * A title's logo (TitleArt.logo), drawn fit-centred inside the view, aligned by [align].
 *
 * While loading something ([setProgress] 0..1), the logo is drawn dim and fills with its full colour
 * from left to right as the progress grows (like Stremio's player); the fill only ever grows.
 * [indeterminate]: no number to show, so the part not filled yet breathes. 1 is the plain logo.
 *
 * [onResult] says whether a logo arrived: titles without one (a 404) fall back to their text title.
 */
class LogoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    enum class Align { START, CENTER }

    var align = Align.CENTER
        set(value) { field = value; invalidate() }

    /** True once a logo has loaded (false while loading / when there is none). */
    var hasLogo = false
        private set

    var onResult: ((Boolean) -> Unit)? = null

    private var bitmap: Bitmap? = null
    private var url: String? = null
    /** The request for [url] while it runs: a second load() of it must not ask the host again. */
    private var request: Disposable? = null
    private val loading get() = request?.job?.isActive == true
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

    /** How much of the logo is filled with colour (0..1). Animated towards; see [setProgress]. */
    private var shown = 1f
    private var target = 1f
    private var anim: ValueAnimator? = null
    private var pulse: ValueAnimator? = null
    /** Added to [dimAlpha] while [indeterminate] breathes. */
    private var pulseAlpha = 0f

    /** Brightness of the not-yet-filled part. */
    var dimAlpha = 0.28f

    /**
     * Draw the logo in one colour (its shape only), e.g. the text colour for a white logo on a light
     * page, where the original would vanish. Null = the logo's own colours.
     */
    var tint: Int? = null
        set(value) {
            field = value
            paint.colorFilter = value?.let { android.graphics.PorterDuffColorFilter(it, android.graphics.PorterDuff.Mode.SRC_IN) }
            invalidate()
        }

    /**
     * A soft shadow of this colour around the logo's shape (its own colours stay): makes a white logo
     * read on a light page, like an outline on subtitles. Null = none.
     */
    var halo: Int? = null
        set(value) { field = value; invalidate() }
    private val haloPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val haloDst = RectF()

    /** The loaded logo (null until it arrives), e.g. to check how it reads on its background. */
    val logoBitmap: Bitmap? get() = bitmap

    fun load(logoUrl: String?) {
        if (logoUrl == url) when {
            bitmap != null -> { onResult?.invoke(true); return }
            logoUrl == null -> { onResult?.invoke(false); return }
            // Already on its way: the request in flight answers the onResult just set, so asking the
            // image host a second time for the same logo would only take a connection from another.
            loading -> return
        }
        request?.dispose()
        request = null
        url = logoUrl
        bitmap = null
        hasLogo = false
        invalidate()
        if (logoUrl == null) { onResult?.invoke(false); return }
        // Already decoded (warmed by Home or the tap): at once, with this frame.
        ArtPrefetch.memoryBitmap(context, logoUrl)?.let { setLogo(logoUrl, it); return }
        val request = ArtPrefetch.logoRequest(context, logoUrl)
            .target(
                onSuccess = { image ->
                    if (url != logoUrl) return@target
                    bitmap = image.toBitmap().also { ArtPrefetch.remember(logoUrl, it) }
                    hasLogo = true
                    requestLayout()
                    invalidate()
                    onResult?.invoke(true)
                },
                onError = { _ ->
                    if (url != logoUrl) return@target
                    hasLogo = false
                    onResult?.invoke(false)
                },
            )
            .build()
        this.request = context.imageLoader.enqueue(request)
    }

    /**
     * A logo that is already decoded (from the memory cache, or a fetch the caller already waited
     * for): shown at once, without a second trip through the image loader - that trip is always
     * asynchronous, so even a memory hit landed a frame or two late.
     */
    fun setLogo(logoUrl: String, decoded: Bitmap) {
        request?.dispose()
        request = null
        url = logoUrl
        bitmap = decoded
        hasLogo = true
        requestLayout()
        invalidate()
        onResult?.invoke(true)
    }

    /**
     * Fill to [p] (0..1), easing there; [animate] false jumps (0 starts a new load). Never drains:
     * a lower number while animating jumps instead. Stops an [indeterminate] pulse.
     */
    fun setProgress(p: Float, animate: Boolean = true) {
        stopPulse()
        target = p.coerceIn(0f, 1f)
        anim?.cancel()
        if (!animate || target < shown) { shown = target; invalidate(); return }
        anim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 600
            interpolator = Motion.DECELERATE
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /**
     * No number yet (finding a source, connecting): the part not filled yet breathes, dim to a bit
     * brighter and back. It used to be a fill that kept starting again, which read as the progress
     * going backwards. What is already filled stays filled.
     */
    fun indeterminate() {
        if (pulse?.isRunning == true) return
        anim?.cancel()
        shown = target
        pulse = ValueAnimator.ofFloat(0f, PULSE).apply {
            duration = 1100
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = Motion.STANDARD
            addUpdateListener { pulseAlpha = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        pulseAlpha = 0f
    }

    override fun onDetachedFromWindow() {
        anim?.cancel(); stopPulse()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Wrap height to the logo's aspect when the width is known and the height is free.
        val b = bitmap
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (b != null && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY && w > 0) {
            val maxH = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) MeasureSpec.getSize(heightMeasureSpec) else Int.MAX_VALUE
            val h = min((w.toFloat() * b.height / b.width).toInt(), maxH)
            setMeasuredDimension(w, max(h, suggestedMinimumHeight))
            return
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        val aw = (width - paddingLeft - paddingRight).toFloat()
        val ah = (height - paddingTop - paddingBottom).toFloat()
        if (aw <= 0 || ah <= 0) return
        val s = min(aw / b.width, ah / b.height)
        val w = b.width * s
        val h = b.height * s
        val left = paddingLeft + when (align) {
            Align.START -> if (layoutDirection == LAYOUT_DIRECTION_RTL) aw - w else 0f
            Align.CENTER -> (aw - w) / 2f
        }
        val top = paddingTop + (ah - h) / 2f
        dst.set(left, top, left + w, top + h)
        halo?.let { c ->
            // Made once per logo, off the main thread (LogoHalos); plain logo until it is ready.
            val key = url
            val made = if (key != null) LogoHalos.get(key, b, this) else null
            val hb = made?.bitmap
            if (made != null && hb != null) {
                haloPaint.color = c
                haloPaint.alpha = (android.graphics.Color.alpha(c) * if (shown < 1f) dimAlpha + pulseAlpha else 1f).toInt()
                // The halo is in the small copy's pixels: one of them is (logo width / small width)
                // of the logo's, which the view draws at [s].
                val k = s * b.width / made.smallWidth
                val hl = dst.left + made.offsetX * k
                val ht = dst.top + made.offsetY * k
                haloDst.set(hl, ht, hl + hb.width * k, ht + hb.height * k)
                canvas.drawBitmap(hb, null, haloDst, haloPaint)
            }
        }
        val fill = shown
        if (fill < 1f) {
            paint.alpha = (255 * (dimAlpha + pulseAlpha).coerceAtMost(1f)).toInt()
            canvas.drawBitmap(b, null, dst, paint)
        }
        if (fill > 0f) {
            paint.alpha = 255
            canvas.save()
            canvas.clipRect(dst.left, dst.top, dst.left + dst.width() * fill, dst.bottom)
            canvas.drawBitmap(b, null, dst, paint)
            canvas.restore()
        }
    }

    /** A halo [LogoHalos] finished for [forUrl]: drawn if this view still shows that logo. */
    internal fun haloReady(forUrl: String) {
        if (forUrl == url && halo != null) invalidate()
    }

    private companion object {
        /** How much brighter the unfilled part gets at the top of a breath (0.28 → 0.5). */
        const val PULSE = 0.22f
    }
}

/**
 * The soft shadows of [LogoView.halo], one per logo url. Blurring a logo's alpha is a software
 * blur over up to 1280 x 480 pixels: it ran on the main thread inside onDraw, once per view. Now it
 * runs on Dispatchers.Default, once per url, from a copy at most [MAX_W] px wide (the blur is soft
 * anyway, so it scales up without showing it), and is kept in a small cache.
 */
internal object LogoHalos {
    /** [bitmap] (ALPHA_8, null: it couldn't be made) and where it sits, in [smallWidth]-wide pixels. */
    class Halo(val bitmap: Bitmap?, val offsetX: Int, val offsetY: Int, val smallWidth: Int)

    private const val MAX_W = 256

    private val cache = object : android.util.LruCache<String, Halo>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Halo) = (value.bitmap?.allocationByteCount ?: 0) + 64
    }
    private val waiting = HashMap<String, MutableList<java.lang.ref.WeakReference<LogoView>>>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** The halo for [url] made from [logo], or null while it is made (then [view] is told). Main thread. */
    fun get(url: String, logo: Bitmap, view: LogoView): Halo? {
        cache.get(url)?.let { return it }
        val list = waiting[url]
        if (list != null) {
            if (list.none { it.get() === view }) list += java.lang.ref.WeakReference(view)
            return null
        }
        waiting[url] = mutableListOf(java.lang.ref.WeakReference(view))
        scope.launch {
            val made = make(logo)
            main.post {
                cache.put(url, made)
                waiting.remove(url)?.forEach { it.get()?.haloReady(url) }
            }
        }
        return null
    }

    /** The blurred alpha of [logo], from a copy at most [MAX_W] px wide; same radius, relative to the logo. */
    private fun make(logo: Bitmap): Halo = try {
        val src = if (logo.config == Bitmap.Config.HARDWARE) logo.copy(Bitmap.Config.ARGB_8888, false) else logo
        val w = minOf(src.width, MAX_W)
        val small = if (w == src.width) src
        else Bitmap.createScaledBitmap(src, w, maxOf(1, Math.round(src.height.toFloat() * w / src.width)), true)
        // The radius it always had (in the logo's own pixels), scaled with the copy.
        val r = maxOf(4f, src.width / 60f) * w / src.width
        val off = IntArray(2)
        val alpha = small.extractAlpha(
            Paint().apply { maskFilter = android.graphics.BlurMaskFilter(r, android.graphics.BlurMaskFilter.Blur.NORMAL) }, off,
        )
        if (small !== src) small.recycle()
        Halo(alpha, off[0], off[1], w)
    } catch (e: Exception) {
        // Not tried again for this url (it was tried on every draw before).
        Halo(null, 0, 0, 1)
    } catch (e: OutOfMemoryError) {
        Halo(null, 0, 0, 1)
    }
}
