package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.request.allowHardware
import coil3.toBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.accentColor
import com.fahadali.lumora.ui.common.ratingLabel

/**
 * The full-screen artwork behind a TV page. The scrims (dark on the left for the text, at the
 * bottom for the rows) are painted INTO the picture once, off the main thread, so each frame draws
 * one opaque picture instead of picture + two full-screen gradients + backgrounds: TV GPUs pay
 * ~10 ms per full-screen layer, and that stack made scrolling crawl (61 ms frames on a 4K TV).
 * Changes crossfade with a slow settle from a slight zoom.
 */
class TvBackdrop(private val host: FrameLayout, private val dim: Float = 0f, private val beside: Boolean = false, private val card: Boolean = false) {
    private val ctx = host.context
    private val scope = (ctx as androidx.lifecycle.LifecycleOwner).lifecycleScope
    private val layers = List(2) {
        ImageView(ctx).apply {
            // Baked at the screen's shape: stretch exactly, the scrims stay where they belong.
            scaleType = ImageView.ScaleType.FIT_XY
            alpha = 0f
        }
    }
    private var front = 0
    private var current: String? = null
    private var job: kotlinx.coroutines.Job? = null
    private val empty = android.graphics.drawable.ColorDrawable(TvColors.BG)

    /** Pictures already baked (the focused title's neighbours are prepared ahead, NuvioTV-quick). */
    private val baked = object : android.util.LruCache<String, android.graphics.Bitmap>(6) {}
    private val inFlight = HashMap<String, kotlinx.coroutines.Deferred<android.graphics.Bitmap?>>()

    /** Prepares [url] in the background so showing it later is instant. */
    fun prefetch(url: String?) {
        if (url.isNullOrBlank() || baked.get(url) != null || url in inFlight) return
        inFlight[url] = scope.async { try { bake(url)?.also { baked.put(url, it) } } finally { inFlight.remove(url) } }
    }

    private suspend fun ready(url: String): android.graphics.Bitmap? =
        baked.get(url) ?: (inFlight[url] ?: scope.async { bake(url)?.also { baked.put(url, it) } }).await()

    init {
        host.background = empty
        layers.forEach { host.addView(it, FrameLayout.LayoutParams(-1, -1)) }
    }

    /** The url whose picture is up (or coming up: its fade has started); null: the plain page colour. */
    private var shown: String? = null
    /** Told how the picture for [current] went (true: it is up; false: it could not be had). */
    private var waiting: ((Boolean) -> Unit)? = null

    /**
     * Shows [url] (null: the page colour). [onResult] hears whether it came up: false when the
     * picture can't be had (a 404, no connection), and then what was up stays up and asking for the
     * same url again tries again. Not called when a newer [show] took over first.
     */
    fun show(url: String?, onResult: ((Boolean) -> Unit)? = null) {
        if (url == current) {
            if (onResult != null) {
                if (url.isNullOrBlank() || url == shown) onResult(true)
                else waiting = waiting?.let { before -> { ok: Boolean -> before(ok); onResult(ok) } } ?: onResult
            }
            return
        }
        current = url
        job?.cancel()
        waiting = onResult
        val out = layers[front]
        if (url.isNullOrBlank()) {
            shown = null
            host.background = empty
            // Both layers: one may still be fading in over the other, whose hiding was in that
            // fade's end (the old picture stayed up).
            layers.forEach { l ->
                l.animate().cancel()
                l.animate().alpha(0f).setDuration(380).withEndAction { if (current.isNullOrBlank()) l.setImageDrawable(null) }.start()
            }
            finish(true)
            return
        }
        job = scope.launch {
            val picture = ready(url)
            if (current != url) return@launch
            if (picture == null) {
                // Nothing to show: the picture that is up stays, and the next ask may try again.
                current = shown
                finish(false)
                return@launch
            }
            val next = layers[1 - front]
            front = 1 - front
            shown = url
            next.animate().cancel()
            next.setImageBitmap(picture)
            // On top of the old picture, fading in over it (no see-through moment, no backgrounds needed).
            next.bringToFront()
            next.alpha = 0f
            next.scaleX = 1.02f; next.scaleY = 1.02f
            finish(true)
            next.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(Motion.DECELERATE).withEndAction {
                if (current != url) return@withEndAction
                // The picture covers everything now: nothing underneath needs drawing.
                host.background = null
                out.animate().cancel()
                out.alpha = 0f
                // Not recycled: the bitmap may still be in the cache.
                out.setImageDrawable(null)
            }.start()
        }
    }

    private fun finish(ok: Boolean) {
        val cb = waiting ?: return
        waiting = null
        cb(ok)
    }

    private var dimNow = 0f
    private var dimAnim: android.animation.ValueAnimator? = null

    /**
     * Darkens the picture by [fraction] (0 = as baked, 0.35 = a third darker), easing there in
     * ~200 ms: the title page's sections over the art. A colour filter on the picture's own draw:
     * no second bake and no extra layer (each full-screen layer costs a TV GPU ~10 ms a frame).
     */
    fun setDim(fraction: Float) {
        val target = fraction.coerceIn(0f, 1f)
        dimAnim?.cancel()
        dimAnim = null
        if (target == dimNow) return
        dimAnim = android.animation.ValueAnimator.ofFloat(dimNow, target).apply {
            duration = DIM_MS
            interpolator = Motion.DECELERATE
            addUpdateListener { a ->
                dimNow = a.animatedValue as Float
                applyDim()
            }
            start()
        }
    }

    private fun applyDim() {
        val filter = if (dimNow <= 0.004f) null else {
            val m = (255 * (1f - dimNow)).toInt().coerceIn(0, 255)
            android.graphics.LightingColorFilter(android.graphics.Color.rgb(m, m, m), 0)
        }
        // Both layers: the one fading in over the other must match it.
        layers.forEach { it.colorFilter = filter }
    }

    private suspend fun bake(url: String): android.graphics.Bitmap? {
        val req = coil3.request.ImageRequest.Builder(ctx).data(url)
            .size(W, H).precision(Precision.INEXACT)
            .allowHardware(false)
            // Only the baked copy is kept (the source sat in memory beside it).
            .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
            .build()
        val result = coil3.SingletonImageLoader.get(ctx).execute(req) as? coil3.request.SuccessResult ?: return null
        val src = result.image.toBitmap()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val outBmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(outBmp)
            c.drawColor(if (beside) roomLight(src) else TvColors.BG)
            if (src.height > src.width) {
                // A poster standing in (no backdrop): its title would show again under the logo,
                // so only its colours, as a soft wash (shrunk to a few pixels and drawn back up:
                // a blur that needs no RenderEffect, which the API 30 TVs don't have).
                var tiny = android.graphics.Bitmap.createScaledBitmap(src, 8, 12, true)
                // Doubled a few times first: stretched in one go its pixels showed as a grid.
                repeat(4) { tiny = android.graphics.Bitmap.createScaledBitmap(tiny, tiny.width * 2, tiny.height * 2, true) }
                c.drawBitmap(tiny, null, android.graphics.RectF(0f, 0f, W.toFloat(), H.toFloat()),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = 0xA0 })
                tiny.recycle()
            } else {
                val k = maxOf(W / src.width.toFloat(), H / src.height.toFloat())
                val dw = src.width * k
                val dh = src.height * k
                // [beside]: a panel stands over the right, so the picture's middle moves to what is left of it.
                val off = if (beside) -W * BESIDE_SHIFT else 0f
                c.drawBitmap(src, null, android.graphics.RectF((W - dw) / 2f + off, (H - dh) / 2f, (W + dw) / 2f + off, (H + dh) / 2f),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            }
            // Ambient room light: the page's darkness takes the picture's own hue (like light
            // thrown around a TV), baked in here once, never per frame.
            val bg = roomLight(src)
            fun a(alpha: Float) = (bg and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)
            val p = android.graphics.Paint()
            if (card) {
                // A card of its own (TvFilmCard): the picture as it is, dark only under the words at its foot.
                p.shader = android.graphics.LinearGradient(0f, 0f, 0f, H.toFloat(),
                    intArrayOf(a(0f), a(0f), a(0.55f), a(0.90f)), floatArrayOf(0f, 0.42f, 0.74f, 1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
                return@withContext outBmp
            }
            if (beside) {
                // The words stand at the foot of the picture.
                p.shader = android.graphics.LinearGradient(0f, 0f, 0f, H.toFloat(),
                    intArrayOf(a(0.25f), a(0.05f), a(0.12f), a(0.82f), a(0.97f)), floatArrayOf(0f, 0.18f, 0.32f, 0.62f, 1f),
                    android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
                // Where the moved picture ends, behind the panel: into the room's colour, not a hard edge.
                p.shader = android.graphics.LinearGradient(W * 0.42f, 0f, W * (1f - BESIDE_SHIFT), 0f, a(0f), a(1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
                return@withContext outBmp
            }
            // The picture lives top-right: dark behind the text on the left, near-black under the rows.
            p.shader = android.graphics.LinearGradient(0f, 0f, W.toFloat(), 0f,
                intArrayOf(a(0.98f), a(0.85f), a(0.40f), a(0.06f), a(0f)), floatArrayOf(0f, 0.22f, 0.45f, 0.68f, 1f),
                android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
            p.shader = android.graphics.LinearGradient(0f, 0f, 0f, H.toFloat(),
                intArrayOf(a(0.30f), a(0f), a(0f), a(0.82f), a(1f)), floatArrayOf(0f, 0.16f, 0.40f, 0.60f, 0.76f),
                android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
            if (dim > 0f) c.drawColor(a(dim))
            outBmp
        }
    }

    /**
     * The room's light for a picture: its average colour, kept to a deep tone (value ~0.13) and a
     * moderate saturation, so the text over it stays white-on-dark. A grey picture keeps the page's
     * own near-black. Runs in the bake (Default dispatcher), on an 8 x 6 copy.
     */
    private fun roomLight(src: android.graphics.Bitmap): Int {
        // Pure black: the room is dark, only the picture and the glows are lit.
        if (com.fahadali.lumora.data.ThemePrefs.pureBlack) return TvColors.BG
        val tiny = android.graphics.Bitmap.createScaledBitmap(src, 8, 6, true)
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until tiny.height) for (x in 0 until tiny.width) {
            val c = tiny.getPixel(x, y)
            r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
        }
        val n = tiny.width * tiny.height
        tiny.recycle()
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (b / n).toInt(), hsv)
        if (hsv[1] < ROOM_MIN_SAT) return TvColors.BG
        hsv[1] = hsv[1].coerceAtMost(ROOM_MAX_SAT)
        hsv[2] = ROOM_VALUE
        return android.graphics.Color.HSVToColor(hsv)
    }

    private companion object {
        /** Below this saturation a picture is grey: the room stays the page's near-black. */
        const val ROOM_MIN_SAT = 0.12f
        const val ROOM_MAX_SAT = 0.6f
        /** How bright the room light is (HSV value): deep, so white text over it stays clear. */
        const val ROOM_VALUE = 0.14f
        /** How far left the picture moves with a panel beside it (of the width). */
        const val BESIDE_SHIFT = 0.30f
        const val W = 1280
        const val H = 720
        const val DIM_MS = 200L
    }
}

/**
 * Title block over the backdrop: clear logo (or the name), a meta line with tags, and the synopsis.
 * Text changes in place so moving across posters feels alive but never flickers.
 *
 * The logo and the name share one fixed-height box, so the meta line under them never moves when
 * one title has a logo and the next only a name. A title's first logo that actually shows stays
 * for that title (CLAUDE.md "first good artwork wins"): a later, different url for the same key is
 * only tried if the one in flight fails (a MetaHub 404 falls through to the meta's own logo).
 */
class TvHeroInfo(context: Context) : LinearLayout(context) {
    private val logo = ImageView(context).apply {
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_START
        maxWidth = context.dp(380)
        maxHeight = context.dp(LOGO_BOX_DP)
        isVisible = false
    }
    val title: TextView = context.tvText(30f, bold = true, lines = 2).apply {
        typeface = TV_HEAVY
        setShadowLayer(dp(12).toFloat(), 0f, dp(2).toFloat(), 0x99000000.toInt())
        setLineSpacing(0f, 0.95f)
    }
    private val titleBox = FrameLayout(context).apply {
        addView(logo, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
        addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM or Gravity.START))
    }
    private val metaRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    // One IMDb tag and one meta line for the hero's life, updated in place (a new tag view per
    // focus move was part of the row-move hitches, T1).
    // Plain text like the rest of the line (Nuvio), no yellow chip.
    private val imdb = context.tvTag("", 0x00000000, TvColors.TEXT).apply { setPadding(0, 0, 0, 0); isVisible = false }
    private val meta = context.tvText(META_SP, TvColors.TEXT2).apply { typeface = TV_BOLD; isVisible = false }
    /** What the meta line shows (its text and where the age rating's box is). */
    private var metaShown: String? = null

    /**
     * The callout line (T16, [setCallout]): ONE line of reserved height under the meta line, so a
     * title with a callout and the next without one never move anything (the text is empty, the
     * room stays). Its bar is the resume progress: the callout's own, else a Continue-watching
     * bind's ([bind]'s progress), drawn after the text.
     */
    private val calloutText = context.tvText(CALLOUT_SP, TvColors.TEXT2).apply {
        typeface = TV_BOLD
        // Exactly one line, empty or not: the line's room is reserved.
        setLines(1)
        maxWidth = context.dp(CALLOUT_TEXT_MAX_DP)
    }
    private val calloutBar = ProgressLine(context).apply { isVisible = false }
    private val calloutRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(calloutText, LayoutParams(-2, -2))
        addView(calloutBar, LayoutParams(context.dp(CALLOUT_BAR_DP), context.dp(4)).apply { marginStart = context.dp(14) })
    }
    private var callout: TvCallout? = null
    /** A Continue-watching bind's progress (out of 1000), shown in the callout line's bar. */
    private var bindProgress: Int? = null
    private val accent = context.accent()

    val description: TextView = context.tvText(DESCRIPTION_SP, TvColors.TEXT2, lines = 3).apply {
        setLineSpacing(context.dp(3).toFloat(), 1f)
        setShadowLayer(dp(8).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
    }
    private var shownKey: String? = null

    /** The logo being loaded or shown for [shownKey]; [logoShown] once it is actually up. */
    private var logoUrl: String? = null
    private var logoShown = false
    /** A later candidate for the same title, tried only if [logoUrl] fails. */
    private var logoNext: String? = null
    private val logoTried = HashSet<String>()

    /** A logo that takes long (slow network): the name shows meanwhile. */
    private val nameIfNoLogo = Runnable { if (!logoShown) title.isVisible = true }

    /**
     * Fixed-size hero (set by the page): its text changes re-measure only itself. Otherwise every
     * focus move re-laid out the whole page, rows included, which made the D-pad feel heavy.
     */
    var isLayoutBoundary = false
    private var selfLayoutPending = false

    override fun requestLayout() {
        if (!isLayoutBoundary || !isLaidOut || width == 0 || height == 0) {
            super.requestLayout()
            return
        }
        forceLayout()
        if (selfLayoutPending) return
        selfLayoutPending = true
        post {
            selfLayoutPending = false
            measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            layout(left, top, right, bottom)
        }
    }

    // Fading text needs no off-screen layer (one per focus change otherwise).
    override fun hasOverlappingRendering() = false

    init {
        orientation = VERTICAL
        addView(titleBox, LayoutParams(-1, dp(LOGO_BOX_DP)))
        metaRow.addView(imdb, LayoutParams(-2, -2).apply { marginEnd = dp(12) })
        metaRow.addView(meta, LayoutParams(-2, -2))
        addView(metaRow, LayoutParams(-1, -2).apply { topMargin = dp(14) })
        addView(calloutRow, LayoutParams(-1, -2).apply { topMargin = dp(CALLOUT_GAP_DP) })
        addView(description, LayoutParams(dp(470), -2).apply { topMargin = dp(10) })
    }

    /**
     * New item: name + whatever is known now; [info] fills in when it arrives (same [key] again).
     * [progress] (out of 1000) draws the thin bar in the callout line: Continue-watching binds only,
     * every other bind hides it. Another title ([key] changed) also empties the callout line (its
     * room stays): call [setCallout] after [bind].
     */
    fun bind(key: String, name: String, metaLine: String?, info: TvMeta.Info?, rating: String? = null, progress: Int? = null) {
        val changed = key != shownKey
        shownKey = key
        if (changed) {
            resetLogo(info?.logo)
            callout = null
        }
        if (title.text?.toString() != name) title.text = name
        setMeta(info, metaLine, rating)
        val d = info?.description.orEmpty()
        if (description.text?.toString() != d) description.text = d
        description.isVisible = d.isNotBlank()
        bindProgress = progress?.coerceIn(0, 1000)
        showCallout()
        offerLogo(key, info?.logo)
    }

    /**
     * The callout line (TvCallouts.of): its text, in the accent colour for news, and a resume bar
     * after it. Null empties the line; its height stays reserved, so the hero never jumps. For the
     * title on show: call it after [bind] (a bind for another title empties it).
     */
    fun setCallout(c: TvCallout?) {
        callout = c
        showCallout()
    }

    /**
     * The meta line's and the synopsis' text sizes (sp). The title page's (R3-14: 14 and 16); Home,
     * the grids and search keep the defaults (13 and 14). The callout line follows the meta line
     * (one sp larger, at least 14).
     */
    fun setTextSizes(metaSp: Float, descriptionSp: Float) {
        meta.textSize = metaSp
        calloutText.textSize = maxOf(CALLOUT_SP, metaSp + 1f)
        description.textSize = descriptionSp
    }

    /**
     * Whether the callout line is there at all. The grids' compact hero leaves it out (no room
     * under their fixed height); every other hero reserves it.
     */
    var showsCallouts: Boolean = true
        set(value) {
            field = value
            calloutRow.isVisible = value
        }

    /** The title page: one title, so an empty line needs no room kept for the next one's. */
    var keepsCalloutRoom: Boolean = true
        set(value) {
            field = value
            showCallout()
        }

    private fun showCallout() {
        val c = callout
        if (!keepsCalloutRoom) calloutRow.isVisible = showsCallouts && (!c?.text.isNullOrBlank() || c?.progress != null || bindProgress != null)
        val text: CharSequence = c?.text ?: ""
        if (!android.text.TextUtils.equals(calloutText.text, text)) calloutText.text = text
        val color = if (c?.accent == true) accent else TvColors.TEXT2
        if (calloutText.currentTextColor != color) calloutText.setTextColor(color)
        calloutText.contentDescription = c?.text?.toString()?.trim()
        val bar = c?.progress ?: bindProgress?.let { it / 1000f }
        calloutBar.isVisible = bar != null
        if (bar != null) calloutBar.permille = (bar * 1000).toInt().coerceIn(0, 1000)
    }

    /**
     * Another logo for the title on show ([key]): used only if none has shown yet and the one in
     * flight (if any) fails. A url known to have no logo (404) is skipped at once.
     */
    fun offerLogo(key: String, url: String?) {
        if (key != shownKey || url.isNullOrBlank() || logoShown || url == logoUrl || url in logoTried) return
        if (missingLogos.get(url) != null) {
            logoTried += url
            if (logoUrl == null) showName()
            return
        }
        if (logoUrl != null) {
            if (logoNext == null) logoNext = url
            return
        }
        loadLogo(url)
    }

    private fun resetLogo(expected: String?) {
        removeCallbacks(nameIfNoLogo)
        logo.animate().cancel()
        // A request still in flight for the last title would land on this one.
        logo.dispose()
        logo.setImageDrawable(null)
        logo.isVisible = false
        logoUrl = null
        logoShown = false
        logoNext = null
        logoTried.clear()
        // A logo is coming: its box stays empty a moment rather than showing the name and then
        // swapping it (unless it takes long).
        val coming = !expected.isNullOrBlank() && missingLogos.get(expected) == null
        title.isVisible = !coming
        if (coming) postDelayed(nameIfNoLogo, NAME_AFTER_MS)
    }

    private fun loadLogo(url: String) {
        logoUrl = url
        // Decoded already (the neighbours warm their logos): there with the text, no wait.
        ArtPrefetch.memoryBitmap(context, url)?.let { bmp ->
            logo.setImageBitmap(bmp)
            revealLogo(fade = false)
            return
        }
        logo.load(url) {
            crossfade(false)
            // Bounded like every logo (TMDB originals decode to ~19 MB).
            size(1280, 480)
            scale(coil3.size.Scale.FIT)
            precision(Precision.INEXACT)
            listener(
                onSuccess = { _, _ -> if (logoUrl == url) revealLogo(fade = true) },
                onError = { _, r -> if (logoUrl == url) logoFailed(url, r.throwable) },
            )
        }
    }

    private fun revealLogo(fade: Boolean) {
        logoShown = true
        logoNext = null
        removeCallbacks(nameIfNoLogo)
        logo.animate().cancel()
        logo.isVisible = true
        if (fade) {
            logo.alpha = 0f
            logo.animate().alpha(1f).setDuration(220).start()
        } else logo.alpha = 1f
        title.isVisible = false
        trimLogo()
    }

    /** Without the empty room its file has around it: the lines under it stood far off, and it wasn't at the margin. */
    private fun trimLogo() {
        val url = logoUrl
        val b = (logo.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        (context as? androidx.lifecycle.LifecycleOwner)?.lifecycleScope?.launch {
            val cut = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TvArt.ink(b) } ?: return@launch
            if (logoUrl == url && logoShown) logo.setImageBitmap(cut)
        }
    }

    private fun logoFailed(url: String, error: Throwable) {
        logoTried += url
        // A 404 or an image that doesn't decode: this title has no logo there, for the whole run.
        // No connection or a server hiccup may work later.
        val retry = error is java.io.IOException ||
            (error is coil3.network.HttpException && error.response.code.let { it >= 500 || it == 408 || it == 429 })
        if (!retry) missingLogos.put(url, true)
        logoUrl = null
        val next = logoNext
        logoNext = null
        if (next != null && next !in logoTried) loadLogo(next) else showName()
    }

    private fun showName() {
        removeCallbacks(nameIfNoLogo)
        logo.isVisible = false
        title.isVisible = true
    }

    /**
     * The meta line: the IMDb tag, then the years ("2016–2021" for a show that ended), the age
     * rating in an outlined box, the runtime, the seasons, the genres and the caller's [extra],
     * the words apart with "  ·  ". One text view, the box drawn by a span (no view per part).
     */
    private fun setMeta(info: TvMeta.Info?, extra: String?, fallbackRating: String?) {
        val r = ratingLabel(info?.rating ?: fallbackRating)
        // The rating leads the meta line with its own separator, one decimal ("IMDb 7.0  ·  2026"):
        // as a separate plain view it ran into the year ("IMDb 7 2026").
        val tag = r?.let { raw ->
            val v = raw.removePrefix("★ ").trim()
            "IMDb " + (v.toFloatOrNull()?.let { java.lang.String.format(java.util.Locale.US, "%.1f", it) } ?: v)
        }
        imdb.isVisible = false
        val years = listOfNotNull(tag, info?.year?.takeIf { it.isNotBlank() }).joinToString(SEPARATOR).ifEmpty { null }
        val cert = info?.certification?.takeIf { it.isNotBlank() }
        val rest = listOfNotNull(
            info?.runtime?.let { rt -> if (info.seasons == null) endsAt(rt)?.let { "$rt$SEPARATOR$it" } ?: rt else rt },
            info?.seasons?.let { resources.getQuantityString(com.fahadali.lumora.R.plurals.seasons, it, it) },
            info?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", "),
            extra,
        ).joinToString(SEPARATOR)
        // What is shown, the box's place included (the same words with and without a box differ).
        val shown = listOf(years.orEmpty(), cert.orEmpty(), rest).joinToString("\u0000")
        if (shown != metaShown) {
            metaShown = shown
            meta.text = metaText(years, cert, rest)
        }
        meta.isVisible = !years.isNullOrEmpty() || cert != null || rest.isNotEmpty()
        metaRow.isVisible = imdb.isVisible || meta.isVisible
    }

    private fun endsAt(runtime: String): String? = endsAtLabel(context, runtime)

    private fun metaText(years: String?, cert: String?, rest: String): CharSequence {
        if (cert == null) return listOfNotNull(years?.takeIf { it.isNotEmpty() }, rest.takeIf { it.isNotEmpty() }).joinToString(SEPARATOR)
        val out = SpannableStringBuilder()
        if (!years.isNullOrEmpty()) out.append(years).append(BOX_GAP)
        val at = out.length
        out.append(cert)
        out.setSpan(CertificationBox(context), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (rest.isNotEmpty()) out.append(BOX_GAP).append(rest)
        return out
    }

    fun clear() {
        shownKey = null
        title.text = ""
        description.text = ""
        description.isVisible = false
        imdb.isVisible = false
        meta.text = ""
        metaShown = null
        meta.isVisible = false
        metaRow.isVisible = false
        callout = null
        bindProgress = null
        showCallout()
        resetLogo(null)
    }

    /**
     * The age rating's box on the meta line: a 1dp outline in the line's colour (TEXT2), no fill,
     * the rating a little smaller inside, centred on the line. It takes the paint it is given and
     * puts back what it changes (the line's other words are drawn with it).
     */
    private class CertificationBox(context: Context) : ReplacementSpan() {
        private val stroke = context.dp(1).toFloat().coerceAtLeast(1f)
        private val padH = context.dp(5).toFloat()
        private val radius = context.dp(3).toFloat()
        private val box = RectF()

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            // The line's own height: the box never makes it taller.
            if (fm != null) paint.getFontMetricsInt(fm)
            val size = paint.textSize
            paint.textSize = size * INNER
            val w = paint.measureText(text, start, end)
            paint.textSize = size
            return (w + 2 * padH + 2 * stroke + 0.5f).toInt()
        }

        override fun draw(
            canvas: Canvas, text: CharSequence, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
        ) {
            val size = paint.textSize
            val style = paint.style
            val width = paint.strokeWidth
            val aa = paint.isAntiAlias
            // The line's middle (from its own metrics), the box around the smaller text.
            val fm = paint.fontMetrics
            val mid = y + (fm.ascent + fm.descent) / 2f
            paint.textSize = size * INNER
            val inner = paint.fontMetrics
            val textW = paint.measureText(text, start, end)
            // Inside the line's own height (the text view would cut a taller box).
            val half = (inner.descent - inner.ascent) / 2f + stroke / 2f
            box.set(x + stroke / 2f, mid - half, x + textW + 2 * padH + stroke * 1.5f, mid + half)
            paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            canvas.drawRoundRect(box, radius, radius, paint)
            paint.style = Paint.Style.FILL
            canvas.drawText(text, start, end, x + stroke + padH, mid - (inner.ascent + inner.descent) / 2f, paint)
            paint.textSize = size
            paint.style = style
            paint.strokeWidth = width
            paint.isAntiAlias = aa
        }

        private companion object {
            /** The rating's size inside the box, of the line's. */
            const val INNER = 0.82f
        }
    }

    /** A thin rounded track with the watched part in the accent colour (drawn, no ProgressBar). */
    private class ProgressLine(context: Context) : View(context) {
        private val paint = android.graphics.Paint()
        private val rect = android.graphics.RectF()
        private val accent = context.accent()
        var permille = 0
            set(value) {
                if (field != value) { field = value; invalidate() }
            }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val h = height.toFloat()
            val r = h / 2f
            // Every draw from a clean paint (CLAUDE.md: a reused paint kept the last alpha).
            paint.reset()
            paint.isAntiAlias = true
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = 0x40FFFFFF
            rect.set(0f, 0f, width.toFloat(), h)
            canvas.drawRoundRect(rect, r, r, paint)
            if (permille <= 0) return
            paint.color = accent
            rect.set(0f, 0f, maxOf(h, width * permille / 1000f), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    private companion object {
        /** The logo / name box (the logo's max height). */
        const val LOGO_BOX_DP = 84
        const val NAME_AFTER_MS = 700L

        /** Home's sizes (the title page sets its own, [setTextSizes]). */
        const val META_SP = 13f
        const val DESCRIPTION_SP = 14f
        const val CALLOUT_SP = 14f
        const val CALLOUT_GAP_DP = 8
        const val CALLOUT_BAR_DP = 120
        const val CALLOUT_TEXT_MAX_DP = 440
        const val SEPARATOR = "   ·   "
        /** Between the years, the age rating's box and the rest. */
        const val BOX_GAP = "  "

        /** Logo urls that 404'd this run (titles without a MetaHub logo), across every hero. */
        val missingLogos = android.util.LruCache<String, Boolean>(256)
    }
}

/** Shorthand for a FrameLayout child pinned to the top-left with margins. */
fun ViewGroup.addTopLeft(v: View, w: Int, h: Int, left: Int, top: Int) =
    addView(v, FrameLayout.LayoutParams(w, h).apply { leftMargin = left; topMargin = top; gravity = Gravity.TOP or Gravity.START })

/**
 * "Ends at 22:47": when a film of [runtime] ("1h45min", "2h 46m", "116 min") would end if it
 * started now, in the TV's own 12 / 24-hour format. Null when the runtime can't be read.
 */
internal fun endsAtLabel(context: Context, runtime: String): String? {
    val h = Regex("(\\d+)\\s*h").find(runtime)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val m = Regex("(\\d+)\\s*m").find(runtime)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val minutes = h * 60 + m
    if (minutes <= 0 || minutes > 600) return null
    val at = java.util.Date(System.currentTimeMillis() + minutes * 60_000L)
    return context.getString(com.fahadali.lumora.R.string.tv_ends_at, android.text.format.DateFormat.getTimeFormat(context).format(at))
}
