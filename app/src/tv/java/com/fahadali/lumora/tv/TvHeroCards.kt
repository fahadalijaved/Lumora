package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The top of the TV's Home, Movies and Series (2026-12-22): the phone's hero card, on its side. The title in the middle in its own
 * light (its halo around the card), a peek of the ones beside it, and its three buttons, which are where focus is.
 *
 * Left from the first button is the title before, Right from the last the one after ([arrow]); it also turns by itself
 * after a while without a key. The buttons and the dashes stay where they are: only the picture and the words change.
 * The scrims are painted into the picture once, off the main thread: one opaque bitmap a
 * frame, no full-screen layer.
 */
internal class TvHeroCards(private val act: TvMainActivity, private val listener: Listener) : FrameLayout(act) {

    interface Listener {
        /** [palette] is the light of the title in the middle now (null: Lumora's own). */
        fun onHeroLight(palette: ArtPalette?, backdrop: String?, poster: String?)

        /** The hero may turn by itself (its page is up and nothing is over it). */
        fun heroMayTurn(): Boolean
    }

    /** A title: [ch] for its page and meta; [resume] when it is the one being watched. */
    class Item(val key: String, val name: String, val ch: ChannelEntity, val resume: WatchProgressEntity? = null)

    /** [url] null: the picture's own colours are far from its light (teal stone behind a red title): the page takes the light alone. */
    private class Art(val picture: Bitmap, val palette: ArtPalette?, val url: String?)

    private var items: List<Item> = emptyList()
    private var index = 0
    private val current: Item? get() = items.getOrNull(index)
    val isEmpty: Boolean get() = items.isEmpty()

    private val arts = LruCache<String, Art>(5)
    private val logos = LruCache<String, Bitmap>(12)
    private var logoJob: Job? = null
    private var showJob: Job? = null
    private var turnJob: Job? = null
    private var listedJob: Job? = null
    private var listed = false
    private var light: Triple<ArtPalette?, String?, String?>? = null

    private val haloPaint = Paint()
    private val haloDst = RectF()

    private val pictures = List(2) { ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f } }
    private var front = 0
    private val rim = GradientDrawable().apply { cornerRadius = act.dp(RADIUS_DP).toFloat() }
    private val card = FrameLayout(act).apply {
        background = GradientDrawable().apply { cornerRadius = act.dp(RADIUS_DP).toFloat(); setColor(TvColors.SURFACE) }
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        foreground = rim
        // The card's outline is the only edge: a button's glow isn't cut at the words' own box.
        clipChildren = false
        clipToPadding = false
    }
    private val peeks = List(2) {
        ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = act.dp(RADIUS_DP).toFloat(); setColor(TvColors.SURFACE) }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            imageAlpha = PEEK_ALPHA
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private val eyebrow = act.tvText(13f, TvColors.ACCENT).apply { typeface = TV_TITLE; letterSpacing = 0.06f }
    private val logo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_START }
    private val title = act.tvText(36f, lines = 2).apply { typeface = TV_TITLE }
    private val meta = act.tvText(16f, TvColors.TEXT)
    private val about = act.tvText(15f, TvColors.TEXT2, lines = 3).apply { setLineSpacing(0f, 1.16f) }
    private val play = act.tvPill(act.getString(R.string.play), R.drawable.tv_ic_play)
    private val list = act.tvIconButton(R.drawable.tv_ic_my_list, act.getString(R.string.tv_r1_shell_add_my_list))
    private val details = act.tvIconButton(R.drawable.tv_ic_info, act.getString(R.string.action_details))
    private val buttons = act.tvButtonRow(play, list, details)
    private val words = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.BOTTOM
        clipChildren = false
        clipToPadding = false
        addView(eyebrow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = act.dp(10) })
        addView(logo, LinearLayout.LayoutParams(act.dp(320), act.dp(LOGO_H_DP)))
        addView(title, LinearLayout.LayoutParams(-1, -2))
        addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(12) })
        addView(about, LinearLayout.LayoutParams(act.dp(ABOUT_DP), -2).apply { topMargin = act.dp(8) })
        fadesWhole()
    }
    /** The words over the buttons; only the words move when the title changes. */
    private val column = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(words, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(16) })
    }
    private val dashes = Dashes(act)

    init {
        fadesWhole()
        clipChildren = false
        clipToPadding = false
        val h = act.dp(CARD_H_DP)
        peeks.forEachIndexed { i, v ->
            addView(v, LayoutParams(act.dp(PEEK_DP + RADIUS_DP), h, (if (i == 0) Gravity.START else Gravity.END) or Gravity.TOP).apply {
                topMargin = act.dp(TOP_DP)
                // Its far corners are off the screen: only the near ones are seen.
                if (i == 0) marginStart = -act.dp(RADIUS_DP) else marginEnd = -act.dp(RADIUS_DP)
            })
        }
        addView(card, LayoutParams(-1, h).apply { topMargin = act.dp(TOP_DP); marginStart = act.dp(SIDE_DP); marginEnd = act.dp(SIDE_DP) })
        pictures.forEach { card.addView(it, LayoutParams(-1, -1)) }
        card.addView(column, LayoutParams(-1, -1).apply { marginStart = act.dp(34); marginEnd = act.dp(34); topMargin = act.dp(22); bottomMargin = act.dp(26) })
        // In the card, at its far foot: level with the buttons, over the dark the picture ends in.
        card.addView(dashes, LayoutParams(-2, act.dp(6), Gravity.BOTTOM or Gravity.END).apply { marginEnd = act.dp(30); bottomMargin = act.dp(26 + 23) })
        play.setOnClickListener { current?.let(::playNow) }
        details.setOnClickListener { current?.let { TvNav.open(act, it.ch) } }
        list.setOnClickListener { toggleListed() }
        for (b in listOf(play, list, details)) b.setOnLongClickListener {
            current?.let { TvNav.menu(act, if (it.resume != null) TvCard.Resume(it.resume) else TvCard.Title(it.ch)) }
            true
        }
        TvLight.follow(this) {
            rim.setStroke(act.dp(1.5f), ColorUtils.setAlphaComponent(TvLight.accent, 0x99))
            eyebrow.setTextColor(TvLight.accent)
            dashes.invalidate()
            invalidate()
        }
    }

    /** The title's halo around its card: brighter while focus is in it. */
    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        // The glow says where you are: with the focus elsewhere (the bar, the chips) only a faint edge is left.
        if (child === card) rim.alpha = if (hasFocus()) 255 else 80
        if (child === card && hasFocus() && LumoraPrefs.glow(context)) {
            canvas.save()
            canvas.translate(card.left.toFloat(), card.top.toFloat())
            drawLumoraHalo(canvas, card.width.toFloat(), card.height.toFloat(), dp(RADIUS_DP).toFloat(), dp(REACH_DP).toFloat(),
                TvLight.glow, 1f, haloPaint, haloDst)
            canvas.restore()
        }
        return super.drawChild(canvas, child, drawingTime)
    }

    fun submit(list: List<Item>) {
        if (list.map { it.key } == items.map { it.key }) {
            // The same titles, newer facts (a resume point moved on).
            items = list
            current?.let { words(it, TvMeta.cached(it.ch)) }
            return
        }
        val was = current?.key
        items = list
        index = list.indexOfFirst { it.key == was }.takeIf { it >= 0 } ?: 0
        dashes.count = list.size
        if (list.isNotEmpty()) show(0)
    }

    fun toFirst() {
        if (items.isEmpty() || index == 0) return
        index = 0
        show(0)
    }

    /** Any of its titles, for Pick for me when nothing is known yet. */
    fun random(): ChannelEntity? = items.filter { it.resume == null }.randomOrNull()?.ch

    fun focusPlay(): Boolean = items.isNotEmpty() && play.requestFocus()

    /** An arrow while focus is in here. True: it was a turn to another title. */
    fun arrow(a: TvShellKeys.Arrow): Boolean {
        turnLater()
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val back = if (rtl) TvShellKeys.Arrow.RIGHT else TvShellKeys.Arrow.LEFT
        val on = if (rtl) TvShellKeys.Arrow.LEFT else TvShellKeys.Arrow.RIGHT
        return when {
            a == back && play.isFocused -> turn(-1)
            a == on && details.isFocused -> turn(1)
            // Between the buttons here, never by the focus finder: the rows lie under the hero as it counts them.
            a == back -> (if (details.isFocused) list else play).requestFocus()
            a == on -> (if (play.isFocused) list else details).requestFocus()
            else -> false
        }
    }

    private fun turn(step: Int): Boolean {
        if (items.size < 2) return true
        index = (index + step).mod(items.size)
        show(step)
        // Onwards from the last button starts at the next title's first.
        if (hasFocus()) play.requestFocus()
        return true
    }

    /** The light of the title in the middle, told again (focus came back up from the rows). */
    fun shine() {
        light?.let { (p, b, s) -> listener.onHeroLight(p, b, s) }
        turnLater()
    }

    fun rest() {
        turnJob?.cancel()
        turnJob = null
    }

    private fun turnLater() {
        turnJob?.cancel()
        if (items.size < 2) return
        turnJob = act.lifecycleScope.launch {
            delay(TURN_MS)
            if (act.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && isShown && listener.heroMayTurn()) {
                val inside = hasFocus()
                index = (index + 1).mod(items.size)
                show(1)
                if (inside && !hasFocus()) play.requestFocus()
            }
            turnLater()
        }
    }

    // ── The title in the middle ──

    private fun show(step: Int) {
        val item = current ?: return
        dashes.at = index
        words(item, TvMeta.cached(item.ch))
        val rtl = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1
        if (step != 0) {
            words.animate().cancel()
            words.alpha = 0f
            words.translationX = dp(28).toFloat() * step * rtl
            words.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(Motion.EMPHASIZED).start()
        }
        listedJob?.cancel()
        listedJob = act.lifecycleScope.launch { setListed(act.app.repository.isFavorite(item.ch.playlistId, item.ch.url)) }
        showJob?.cancel()
        showJob = act.lifecycleScope.launch {
            // Its picture from the address every title has, then its facts, then the ones beside it.
            var art = artOf(item, TvMeta.cached(item.ch))
            if (art != null && current === item) up(item, art)
            val info = TvMeta.of(act, item.ch)
            if (current !== item) return@launch
            words(item, info)
            if (art == null) {
                art = artOf(item, info)
                if (current !== item) return@launch
                if (art != null) up(item, art) else bare(item)
            }
            peek(item, 0, -1)
            peek(item, 1, 1)
            // The ones beside it are ready before they are asked for: words, logo and all come in at once.
            ready(1)
            ready(-1)
        }
        turnLater()
    }

    private suspend fun ready(d: Int) {
        val other = items.getOrNull((index + d).mod(items.size.coerceAtLeast(1))) ?: return
        val info = TvMeta.of(act, other.ch)
        logoOf(other, info)
    }

    /** The title's logo, cut to its ink (many files carry a wide transparent margin, and sat far in from the words under them). */
    private suspend fun logoOf(item: Item, info: TvMeta.Info?): Bitmap? {
        logos.get(item.key)?.let { return it }
        for (url in listOfNotNull(TitleArt.logo(item.ch.url), info?.logo).filter { it.isNotBlank() }.distinct()) {
            val b = ArtPrefetch.awaitLogo(act, url) ?: continue
            return (withContext(Dispatchers.Default) { TvArt.ink(b) } ?: b).also { logos.put(item.key, it) }
        }
        return null
    }

    private suspend fun peek(middle: Item, side: Int, d: Int) {
        val v = peeks[side]
        if (items.size < 2) {
            v.isVisible = false
            return
        }
        v.isVisible = true
        val other = items[(index + d).mod(items.size)]
        val art = artOf(other, TvMeta.cached(other.ch))
        if (current === middle) v.setImageBitmap(art?.picture)
    }

    private fun up(item: Item, art: Art) {
        val next = pictures[1 - front]
        val out = pictures[front]
        front = 1 - front
        next.animate().cancel()
        next.setImageBitmap(art.picture)
        next.alpha = 0f
        // Over the old picture, under the words.
        card.removeView(next)
        card.addView(next, 1, LayoutParams(-1, -1))
        next.animate().alpha(1f).setDuration(340).setInterpolator(Motion.DECELERATE).withEndAction { out.setImageDrawable(null) }.start()
        tell(art.palette, art.url, item.ch.logo.takeIf { art.url != null })
        if (!drawn) {
            // Start-up is done when the first hero picture is up (am start -W).
            drawn = true
            runCatching { act.reportFullyDrawn() }
        }
    }

    /** No picture to be had: the card's own surface in Lumora's light. */
    private fun bare(item: Item) {
        pictures.forEach { it.animate().cancel(); it.setImageDrawable(null) }
        tell(null, null, item.ch.logo)
    }

    private fun tell(p: ArtPalette?, backdrop: String?, poster: String?) {
        light = Triple(p, backdrop, poster)
        if (listener.heroMayTurn() || hasFocus()) listener.onHeroLight(p, backdrop, poster)
    }

    private fun words(item: Item, info: TvMeta.Info?) {
        val facts = info ?: TvMeta.quick(item.ch)
        val look = item.resume?.let { ResumeLabels.of(act, it) }
        eyebrow.isVisible = look != null
        if (look != null) eyebrow.text = act.getString(R.string.m3e_hero_now_resume).uppercase(resources.configuration.locales[0])
        val parts = if (look != null) listOf(look.line, facts.rating?.let { "★ $it" }, facts.genres.firstOrNull())
        else listOf(facts.year, facts.runtime, facts.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" }, facts.genres.take(2).joinToString(", ").ifBlank { null })
        meta.text = parts.filterNot { it.isNullOrBlank() }.joinToString("  ·  ")
        meta.isVisible = meta.text.isNotEmpty()
        about.text = facts.description.orEmpty()
        about.isVisible = !facts.description.isNullOrBlank()
        play.text = act.getString(when {
            look != null -> R.string.action_resume
            item.ch.kind == Kind.SERIES -> R.string.cine_grids_quick_episodes
            else -> R.string.play
        })
        if (title.text != item.name || logo.tag != item.key) {
            title.text = item.name
            logo.tag = item.key
            putLogo(logos.get(item.key))
        }
        if (logo.isVisible) return
        logoJob?.cancel()
        logoJob = act.lifecycleScope.launch {
            val b = logoOf(item, info) ?: return@launch
            if (logo.tag == item.key) putLogo(b)
        }
    }

    /** The title as its logo, or in our own type while there is none. */
    private fun putLogo(b: Bitmap?) {
        logo.setImageBitmap(b)
        logo.isVisible = b != null
        title.isVisible = b == null
    }

    private fun setListed(on: Boolean) {
        listed = on
        list.setImageResource(if (on) R.drawable.tv_ic_in_my_list else R.drawable.tv_ic_my_list)
        list.contentDescription = act.getString(if (on) R.string.tv_r1_shell_remove_my_list else R.string.tv_r1_shell_add_my_list)
    }

    private fun toggleListed() {
        val item = current ?: return
        val on = !listed
        setListed(on)
        act.lifecycleScope.launch { act.app.repository.setFavorite(item.ch.playlistId, item.ch.url, on, item.ch) }
    }

    private fun playNow(item: Item) {
        val p = item.resume
        when {
            p != null -> TvNav.resume(act, p)
            item.ch.kind == Kind.SERIES -> TvNav.open(act, item.ch)
            else -> TvPeek.play(act, item.ch, resume = false)
        }
    }

    // ── Pictures ──

    private suspend fun artOf(item: Item, info: TvMeta.Info?): Art? {
        arts.get(item.key)?.let { return it }
        val urls = listOfNotNull(TitleArt.backdrop(item.ch.url), info?.wide, info?.backdrop, item.ch.logo).filter { it.isNotBlank() }.distinct()
        for (url in urls) {
            val req = ImageRequest.Builder(act).data(url).size(1280, 720).precision(Precision.INEXACT)
                .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
            val got = coil3.SingletonImageLoader.get(act).execute(req) as? SuccessResult ?: continue
            val src = got.image.toBitmap()
            val key = PaletteStore.keyFor(item.ch.url)
            // Its picture is in Coil's cache now: that is where the palette is read from.
            val palette = if (LumoraPrefs.livingArt(act)) PaletteStore.cached(key) ?: PaletteStore.of(act, key, url.takeIf { src.width >= src.height }, item.ch.logo) else null
            val baked = withContext(Dispatchers.Default) { bake(src, palette?.let(TvLight::field)?.page(true)?.deep ?: TvColors.BG) }
            val alike = palette == null || withContext(Dispatchers.Default) { TvLight.suits(palette, src) }
            return Art(baked, palette, url.takeIf { alike }).also { arts.put(item.key, it) }
        }
        return null
    }

    /** [src] cropped to the card, with the dark the words stand on painted in ([deep]: the title's own). */
    private fun bake(src: Bitmap, deep: Int): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(deep)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG)
        if (src.height > src.width) {
            // A poster standing in: its colours only, never its title twice.
            val tiny = Bitmap.createScaledBitmap(src, 8, 12, true)
            c.drawBitmap(tiny, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), filter.apply { alpha = 0xB0 })
            tiny.recycle()
        } else {
            val k = maxOf(W / src.width.toFloat(), H / src.height.toFloat())
            val dw = src.width * k
            val dh = src.height * k
            // Faces are in the upper part of a backdrop: more is cut from the foot than from the top.
            val top = (H - dh) * 0.3f
            c.drawBitmap(src, null, RectF((W - dw) / 2f, top, (W + dw) / 2f, top + dh), filter)
        }
        fun a(alpha: Float) = ColorUtils.setAlphaComponent(deep, (alpha * 255).toInt())
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, W.toFloat(), 0f, intArrayOf(a(0.90f), a(0.76f), a(0.36f), a(0f)), floatArrayOf(0f, 0.32f, 0.60f, 0.86f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        p.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(a(0f), a(0f), a(0.62f)), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        return out
    }

    /** Which title of how many: the phone's dashes. */
    private class Dashes(context: Context) : View(context) {
        var count = 0
            set(value) { field = value; requestLayout(); isVisible = value > 1 }
        var at = 0
            set(value) { field = value; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            setMeasuredDimension((count * dp(6) + (count - 1).coerceAtLeast(0) * dp(7) + dp(16)).coerceAtLeast(1), dp(6))

        override fun onDraw(canvas: Canvas) {
            var left = 0f
            for (i in 0 until count) {
                val on = i == at
                val w = if (on) dp(22).toFloat() else dp(6).toFloat()
                paint.color = if (on) TvLight.accent else 0x66FFFFFF
                canvas.drawRoundRect(left, 0f, left + w, height.toFloat(), height / 2f, height / 2f, paint)
                left += w + dp(7)
            }
        }
    }

    companion object {
        private var drawn = false

        /** The hero's whole height: its halo's room and the card. */
        const val HEIGHT_DP = 350
        /** The page's own margin (the avatar's): the chips and the rows start there. */
        const val PAGE_DP = 48
        /**
         * The card is 720 x 326 on a TV's 960 dp: 2.2 to 1. At 808 x 278 it was a letterbox of 2.9 to 1, a strip out of a
         * 16:9 picture (the owner: "too stretched"); what it gave up at the sides shows the titles beside it.
         */
        private const val SIDE_DP = 120
        private const val TOP_DP = 12
        private const val CARD_H_DP = 326
        private const val RADIUS_DP = 28
        private const val PEEK_DP = 102
        private const val REACH_DP = 44
        private const val LOGO_H_DP = 84
        private const val ABOUT_DP = 410
        private const val PEEK_ALPHA = 0x8C
        private const val TURN_MS = 14_000L
        private const val W = 1080
        private const val H = 489
    }
}
