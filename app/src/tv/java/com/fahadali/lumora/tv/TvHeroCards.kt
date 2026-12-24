package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.BitmapShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.fahadali.lumora.data.stremio.PrintCheck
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
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The top of the TV's Home, Movies and Series: the phone's hero carousel, wide. The title in the middle in its own light, the
 * ones beside it as slivers.
 *
 * It is ONE stop for the remote: Left / Right is always the title before / after ([arrow]), OK opens it (its page has Play under
 * the thumb and the rest in sight; what is being watched goes on at once). Nothing is only behind a held button: "we cant just do
 * hold on stuff in tvs". It had three buttons to walk through before the next title came (the owner, 2026-12-23:
 * "shouldnt it be something better?"). It also turns by itself after a while without a key.
 *
 * A turn is the phone's ("the sliding in animation on mobile is so nice"): the whole card glides aside and closes to a sliver
 * while the next one opens in the middle, each with its own words, button and glow. [Strip] draws every card itself, a rounded
 * rectangle of its picture a frame ([TvHeroSlide] says where), so nothing is laid out or clipped while it moves; the words are
 * two [Words] that only move and fade.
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
    private class Art(val picture: Bitmap, val palette: ArtPalette?, val url: String?) {
        val shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val roles = (palette?.let(TvLight::field) ?: TvLight.resting).page(true)
        val born = android.os.SystemClock.uptimeMillis()
    }

    private var items: List<Item> = emptyList()

    /** The title in the middle, counted on and on (past the last comes the first again): a slide never runs backwards. */
    private var at = 0
    private val index: Int get() = if (items.isEmpty()) 0 else at.mod(items.size)
    private val current: Item? get() = items.getOrNull(index)
    val isEmpty: Boolean get() = items.isEmpty()

    /** What it turns through (the screensaver shows the same). */
    val titles: List<Item> get() = items

    /** Where the strip stands, in titles: [at] at rest, in between while it slides. */
    private var place = 0f

    private val arts = LruCache<String, Art>(7)
    private val logos = LruCache<String, Bitmap>(12)
    private var showJob: Job? = null
    private var turnJob: Job? = null
    private var listedJob: Job? = null
    private var light: Triple<ArtPalette?, String?, String?>? = null

    private val strip = Strip()
    private val words = List(2) { Words() }
    private var front = 0

    /** What the remote stands on: the card itself, seen only by the light it gives. */
    private val stop = View(act).apply {
        isFocusable = true
        defaultFocusHighlightEnabled = false
        setOnClickListener { meant?.let(::playNow) }
        setOnLongClickListener {
            current?.let { TvNav.menu(act, if (it.resume != null) TvCard.Resume(it.resume) else TvCard.Title(it.ch)) }
            true
        }
    }

    /** 1: the focus is here and the card is lit; 0: it is elsewhere. */
    private var lit = 0f
    private var litAnim: ValueAnimator? = null

    /** The slide's drive. It keeps its speed when the next arrow comes before it is there: held, the strip runs on. */
    private val spring = TvSpring(SLIDE_STIFFNESS, SLIDE_DAMPING)
    private var frameAt = 0L
    private val frame = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.uptimeMillis()
            val moving = spring.step(now - frameAt)
            frameAt = now
            moved(spring.at)
            if (moving) postOnAnimation(this)
        }
    }

    private fun slideTo(to: Float, animate: Boolean) {
        removeCallbacks(frame)
        if (!animate) {
            spring.rest(to)
            moved(to)
            return
        }
        spring.to = to
        frameAt = android.os.SystemClock.uptimeMillis()
        postOnAnimation(frame)
    }

    init {
        fadesWhole()
        clipChildren = false
        clipToPadding = false
        addView(strip, LayoutParams(-1, -1))
        fun onCard() = LayoutParams(-1, act.dp(CARD_H_DP)).apply { topMargin = act.dp(TOP_DP); marginStart = act.dp(SIDE_DP); marginEnd = act.dp(SIDE_DP) }
        words.forEach { addView(it, onCard()) }
        addView(stop, onCard())
        stop.setOnFocusChangeListener { _, has ->
            litAnim?.cancel()
            litAnim = ValueAnimator.ofFloat(lit, if (has) 1f else 0f).apply {
                duration = if (has) 200 else 130
                addUpdateListener { shed(it.animatedValue as Float) }
                start()
            }
        }
        TvLight.follow(this) { shed(lit) }
    }

    private fun shed(level: Float) {
        lit = level
        words.forEach { it.dress() }
        strip.invalidate()
    }

    private fun moved(value: Float) {
        place = value
        words.forEach { it.stand() }
        strip.invalidate()
    }

    /** The title in the middle is still this one (its row may have been written again meanwhile, with newer facts). */
    private fun still(item: Item) = current?.key == item.key

    fun submit(list: List<Item>) {
        if (list.map { it.key } == items.map { it.key }) {
            // The same titles, newer facts (a resume point moved on).
            items = list
            current?.let { words[front].fill(it, TvMeta.cached(it.ch)) }
            return
        }
        val was = current?.key
        items = list
        at = list.indexOfFirst { it.key == was }.coerceAtLeast(0)
        if (list.isNotEmpty()) show(slides = false)
        else {
            showJob?.cancel()
            printJob?.cancel()
            rest()
        }
        strip.invalidate()
    }

    fun toFirst() {
        if (items.isEmpty() || index == 0) return
        at = 0
        show(slides = false)
    }

    /** Its titles that aren't being watched, for Pick for me when nothing is known yet. */
    fun titles(): List<ChannelEntity> = items.filter { it.resume == null }.map { it.ch }

    fun focusPlay(): Boolean = items.isNotEmpty() && stop.requestFocus()

    /** An arrow while focus is in here. True: it was a turn to another title. */
    fun arrow(a: TvShellKeys.Arrow): Boolean {
        val step = when (a) {
            TvShellKeys.Arrow.LEFT -> -1
            TvShellKeys.Arrow.RIGHT -> 1
            else -> 0
        }
        if (step == 0) {
            turnLater()
            return false
        }
        val now = android.os.SystemClock.uptimeMillis()
        // A held arrow goes at a pace each title can be seen at.
        if (now - turnedAt >= TURN_PACE_MS) {
            turnedAt = now
            turn(if (rtl) -step else step)
            if (items.size > 1) TvSound.moved()
        }
        return true
    }

    private var turnedAt = 0L

    /** The title the card turned away from by itself, and when: OK right after it is still meant for that one. */
    private var turnedFrom: Item? = null
    private var turnedByItself = 0L
    private val meant: Item? get() = turnedFrom?.takeIf { android.os.SystemClock.uptimeMillis() - turnedByItself < MEANT_MS } ?: current
    private val rtl: Boolean get() = layoutDirection == LAYOUT_DIRECTION_RTL

    private fun turn(step: Int) {
        if (items.size < 2) return
        at += step
        show(slides = true)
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
                turnedFrom = current
                turnedByItself = android.os.SystemClock.uptimeMillis()
                turn(1)
            } else turnLater()
        }
    }

    // ── What print it can be watched in ──

    private val prints = HashMap<String, PrintCheck.Print?>()
    private var printJob: Job? = null

    /** Asked once a title has stood in the middle for a moment: it is a search among the sources, never one per card passed. */
    private fun printOf(item: Item) {
        printJob?.cancel()
        if (item.key in prints || item.ch.kind == Kind.SERIES) return
        printJob = act.lifecycleScope.launch {
            delay(PRINT_AFTER_MS)
            prints[item.key] = act.app.repository.heroPrint(item.ch)
            if (current?.key == item.key) words[front].say(prints[item.key])
        }
    }

    // ── The title in the middle ──

    private fun show(slides: Boolean) {
        val item = current ?: return
        if (slides) front = 1 - front else words[1 - front].at = NOWHERE
        val w = words[front]
        w.at = at
        w.fill(item, TvMeta.cached(item.ch))
        printOf(item)
        stop.contentDescription = item.name
        slideTo(at.toFloat(), animate = slides && ValueAnimator.areAnimatorsEnabled())
        listedJob?.cancel()
        listedJob = act.lifecycleScope.launch { act.app.repository.observeIsFavorite(item.ch.playlistId, item.ch.url).collect { w.saved.isVisible = it } }
        showJob?.cancel()
        showJob = act.lifecycleScope.launch {
            // Its picture from the address every title has, then its facts, then the ones beside it.
            var art = artOf(item, TvMeta.cached(item.ch))
            if (art != null && still(item)) up(item, art)
            val info = TvMeta.of(act, item.ch)
            if (!still(item)) return@launch
            w.fill(item, info)
            if (art == null) {
                art = artOf(item, info)
                if (!still(item)) return@launch
                if (art != null) up(item, art) else tell(null, null, item.ch.logo)
            }
            // The ones beside it, and the ones that come in at the edge as those move up: ready before they are asked for,
            // words, logo and all.
            for (d in intArrayOf(1, -1, 2, -2)) {
                // Another profile meanwhile: the list may be empty by now.
                if (!still(item)) return@launch
                val other = items.getOrNull((at + d).mod(items.size)) ?: continue
                if (artOf(other, TvMeta.cached(other.ch)) != null) strip.invalidate()
                if (abs(d) == 1) logoOf(other, TvMeta.of(act, other.ch))
            }
        }
        turnLater()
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

    private fun up(item: Item, art: Art) {
        strip.invalidate()
        tell(art.palette, art.url, item.ch.logo.takeIf { art.url != null })
        if (!drawn) {
            // Start-up is done when the first hero picture is up (am start -W).
            drawn = true
            runCatching { act.reportFullyDrawn() }
        }
    }

    private fun tell(p: ArtPalette?, backdrop: String?, poster: String?) {
        light = Triple(p, backdrop, poster)
        if (listener.heroMayTurn() || hasFocus()) listener.onHeroLight(p, backdrop, poster)
    }

    private fun playNow(item: Item) {
        val p = item.resume
        when {
            p != null -> TvNav.resume(act, p)
            else -> TvNav.open(act, item.ch)
        }
    }

    // ── The strip of cards ──

    private inner class Strip : View(act) {
        private val rect = RectF()
        private val matrix = Matrix()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = act.dp(1.5f).toFloat() }
        private val halo = Paint()
        private val haloDst = RectF()
        private var fading = false

        override fun onDraw(canvas: Canvas) {
            if (items.isEmpty()) return
            fading = false
            val middle = place.roundToInt()
            // The one nearest the middle last: its glow lies over its neighbours.
            if (items.size > 1) for (k in floor(place).toInt() - 1..floor(place).toInt() + 2) if (k != middle) card(canvas, k)
            card(canvas, middle)
            if (fading) postInvalidateOnAnimation()
        }

        private fun card(canvas: Canvas, k: Int) {
            val full = width - 2f * dp(SIDE_DP)
            val d = k - place
            val w = TvHeroSlide.width(d, full, dp(PEEK_DP + RADIUS_DP).toFloat())
            var l = TvHeroSlide.left(d, dp(SIDE_DP).toFloat(), full, dp(SIDE_DP - PEEK_DP).toFloat(), dp(PEEK_DP + RADIUS_DP).toFloat())
            if (rtl) l = width - l - w
            if (l > width || l + w < 0f) return
            val top = dp(TOP_DP).toFloat()
            val h = dp(CARD_H_DP).toFloat()
            val r = dp(RADIUS_DP).toFloat()
            // 1 in the middle, 0 for a sliver.
            val near = (1f - abs(d)).coerceIn(0f, 1f)
            val art = arts.get(items[k.mod(items.size)].key)
            val roles = art?.roles ?: TvLight.resting.page(true)
            // The glow says where you are, and goes along: the leaving card's goes out as the coming one's comes up.
            if (near * lit > 0.01f && LumoraPrefs.glow(context)) {
                val save = canvas.save()
                canvas.translate(l, top)
                drawLumoraHalo(canvas, w, h, r, dp(REACH_DP).toFloat(), roles.glow, near * lit, halo, haloDst)
                canvas.restoreToCount(save)
            }
            rect.set(l, top, l + w, top + h)
            val strength = PEEK_ALPHA + (255 - PEEK_ALPHA) * near
            fill.color = TvLight.card
            fill.alpha = strength.toInt()
            canvas.drawRoundRect(rect, r, r, fill)
            if (art != null) {
                val age = (android.os.SystemClock.uptimeMillis() - art.born) / ART_IN_MS
                if (age < 1f) fading = true
                // The picture keeps its size and its middle; the card is a window on it that closes and opens.
                matrix.setScale(full / art.picture.width, h / art.picture.height)
                matrix.postTranslate(rect.centerX() - full / 2f, top)
                art.shader.setLocalMatrix(matrix)
                pic.shader = art.shader
                pic.alpha = (strength * age.coerceIn(0f, 1f)).toInt()
                canvas.drawRoundRect(rect, r, r, pic)
            }
            // With the focus elsewhere (the bar, the chips) only a faint edge is left.
            rim.color = ColorUtils.setAlphaComponent(roles.accent, (0x99 * near * (0.32f + 0.68f * lit)).toInt())
            rect.inset(rim.strokeWidth / 2f, rim.strokeWidth / 2f)
            canvas.drawRoundRect(rect, r, r, rim)
        }
    }

    // ── What stands on a card ──

    private inner class Words : FrameLayout(act) {
        /** The title these are for, as [TvHeroCards.at] counts them. */
        var at = NOWHERE
        private var logoJob: Job? = null

        private val eyebrow = act.tvText(13f, TvColors.ACCENT).apply { typeface = TV_TITLE; letterSpacing = 0.06f }
        private val logo = TvLogoView(act)
        private val title = act.tvText(28f, lines = 2).apply { typeface = TV_TITLE }
        private val meta = act.tvText(15f, TvColors.TEXT)
        private val about = act.tvWords(14f, TvColors.TEXT2, 2).apply { setLineSpacing(0f, 1.14f) }
        private val pill = GradientDrawable().apply { cornerRadius = act.dp(28).toFloat() }

        /** What OK does. It shows the focus; the card has it. */
        private val play = act.tvPill(act.getString(R.string.play), R.drawable.tv_ic_play).apply {
            isFocusable = false
            isClickable = false
            background = pill
        }

        /** What it can be watched in: "4K", "HD", or a filmed-in-the-cinema "CAM", in red ([PrintCheck], the phone's own mark). */
        private val print = act.tvText(12.5f, bold = true).apply {
            setPadding(act.dp(8), act.dp(2), act.dp(8), act.dp(2))
            isVisible = false
        }

        fun say(p: PrintCheck.Print?) {
            print.isVisible = p != null
            if (p == null) return
            print.text = p.label
            print.setTextColor(if (p.cam) 0xFFFFDAD6.toInt() else TvColors.TEXT)
            print.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = act.dp(6).toFloat()
                if (p.cam) setColor(0xFF93000A.toInt()) else setStroke(act.dp(1), 0x66FFFFFF)
            }
        }

        /** It is in My List. */
        val saved = ImageView(act).apply {
            setImageResource(R.drawable.tv_ic_in_my_list)
            imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            contentDescription = act.getString(R.string.my_list)
            isVisible = false
        }
        private val dashes = Dashes(act)

        init {
            fadesWhole()
            clipChildren = false
            clipToPadding = false
            isFocusable = false
            val column = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                gravity = Gravity.BOTTOM
                addView(eyebrow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = act.dp(6) })
                addView(logo, LinearLayout.LayoutParams(act.dp(270), act.dp(LOGO_H_DP)))
                addView(title, LinearLayout.LayoutParams(-1, -2))
                addView(LinearLayout(act).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(meta, LinearLayout.LayoutParams(-2, -2))
                    addView(print, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(12) })
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(8) })
                addView(about, LinearLayout.LayoutParams(act.dp(ABOUT_DP), -2).apply { topMargin = act.dp(6) })
                addView(act.tvButtonRow(play).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    play.layoutParams = play.layoutParams.apply { height = act.dp(PLAY_H_DP) }
                    addView(saved, LinearLayout.LayoutParams(act.dp(22), act.dp(22)).apply { marginStart = act.dp(6) })
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(12) })
            }
            addView(column, LayoutParams(-1, -1).apply { marginStart = act.dp(PAD_DP); marginEnd = act.dp(PAD_DP); topMargin = act.dp(12); bottomMargin = act.dp(FOOT_DP) })
            // At the card's far foot, level with the button, over the dark the picture ends in.
            addView(dashes, LayoutParams(-2, act.dp(6), Gravity.BOTTOM or Gravity.END).apply { marginEnd = act.dp(PAD_DP); bottomMargin = act.dp(FOOT_DP + PLAY_H_DP / 2 - 3) })
        }

        /** Where the card is, moving with it; gone before it has closed to a sliver. */
        fun stand() {
            val d = if (at == NOWHERE) 9f else at - place
            alpha = (1f - abs(d) * WORDS_OUT).coerceIn(0f, 1f)
            // On its own card's edge all the way: any slower and they run out over the card before it.
            val side = dp(SIDE_DP).toFloat()
            val go = TvHeroSlide.left(d.coerceIn(-1f, 1f), side, width.toFloat(), dp(SIDE_DP - PEEK_DP).toFloat(), dp(PEEK_DP + RADIUS_DP).toFloat()) - side
            translationX = if (rtl) -go else go
        }

        fun dress() {
            pill.setColor(ColorUtils.blendARGB(TvColors.CHIP, TvColors.FOCUS_FILL, lit))
            val ink = if (lit > 0.5f) TvColors.ON_FOCUS else TvColors.TEXT
            play.setTextColor(ink)
            play.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(ink)
            play.scaleX = 1f + 0.06f * lit
            play.scaleY = play.scaleX
            // The card is what glows; a second glow inside it was one too many.
            eyebrow.setTextColor(TvLight.accent)
            dashes.invalidate()
        }

        fun fill(item: Item, info: TvMeta.Info?) {
            say(prints[item.key])
            val facts = info ?: TvMeta.quick(item.ch)
            val look = item.resume?.let { ResumeLabels.of(act, it) }
            dashes.count = items.size
            dashes.at = index
            eyebrow.isVisible = look != null
            if (look != null) eyebrow.text = act.getString(R.string.m3e_hero_now_resume).uppercase(resources.configuration.locales[0])
            val parts = if (look != null) listOf(look.line, facts.rating?.let { "★ $it" }, facts.genres.firstOrNull())
            else listOf(facts.year, facts.runtime, facts.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" }, facts.genres.take(2).joinToString(", ").ifBlank { null })
            meta.text = parts.filterNot { it.isNullOrBlank() }.joinToString("  ·  ")
            meta.isVisible = meta.text.isNotEmpty()
            about.text = facts.description.orEmpty()
            // One being watched has a line more above.
            about.maxLines = if (look != null) 1 else 2
            about.isVisible = !facts.description.isNullOrBlank()
            play.text = act.getString(when {
                look != null -> R.string.action_resume
                item.ch.kind == Kind.SERIES -> R.string.cine_grids_quick_episodes
                else -> R.string.action_details
            })
            play.setCompoundDrawablesRelative(mark(if (look != null) R.drawable.tv_ic_play else if (item.ch.kind == Kind.SERIES) R.drawable.tv_ic_list else R.drawable.tv_ic_info), null, null, null)
            if (logo.tag != item.key || title.text != item.name) {
                title.text = item.name
                logo.tag = item.key
                saved.isVisible = false
                put(logos.get(item.key))
            }
            if (logo.isVisible) return
            logoJob?.cancel()
            logoJob = act.lifecycleScope.launch {
                val b = logoOf(item, info) ?: return@launch
                if (logo.tag == item.key) put(b)
            }
        }

        private fun mark(res: Int) = androidx.core.content.ContextCompat.getDrawable(act, res)?.mutate()?.apply { setBounds(0, 0, act.dp(22), act.dp(22)) }

        /** The title as its logo, or in our own type while there is none. */
        private fun put(b: Bitmap?) {
            logo.setImageBitmap(b)
            logo.isVisible = b != null
            title.isVisible = b == null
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
        const val HEIGHT_DP = 246
        /** The page's own margin (the avatar's): the chips and the rows start there. */
        const val PAGE_DP = 48
        /**
         * The card is 544 x 236 on a TV's 960 x 540 dp: 2.3 to 1. At 808 x 278 it was a letterbox of 2.9 to 1, a strip out of a
         * 16:9 picture (the owner: "too stretched"); at 720 x 326 it had the screen to itself, with not one poster of the rows
         * in sight (on his TCL: "too big ... there should be some portion showing the below cards also"). So: more than half
         * a poster under it, and what it gave up at the sides shows the titles beside it.
         */
        private const val SIDE_DP = 208
        private const val TOP_DP = 4
        private const val CARD_H_DP = 236
        private const val RADIUS_DP = 26
        private const val PEEK_DP = 192
        private const val REACH_DP = 44
        private const val LOGO_H_DP = 60
        private const val ABOUT_DP = 380
        private const val PLAY_H_DP = 44
        private const val PAD_DP = 26
        private const val FOOT_DP = 18
        private const val PEEK_ALPHA = 0x8C
        private const val TURN_MS = 14_000L
        private const val TURN_PACE_MS = 220L
        private const val ART_IN_MS = 340f
        private const val SLIDE_STIFFNESS = 170f
        private const val SLIDE_DAMPING = 0.88f
        /** The words are gone when their card has gone this share of the way (1 / it), and move this share of its width. */
        private const val WORDS_OUT = 2.2f
        private const val PRINT_AFTER_MS = 900L
        private const val MEANT_MS = 700L
        private const val NOWHERE = Int.MIN_VALUE
        private const val W = 1080
        private const val H = 469
    }
}
