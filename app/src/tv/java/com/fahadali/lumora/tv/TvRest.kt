package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.lumen.PaletteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * The screensaver (from the audit, 2026-12-24): Home left alone for [WAIT_MS] shows the profile's own titles one after another, each
 * picture drifting slowly under its logo, the time and the title's light. Any button comes back to where you were; OK opens the
 * title on screen. It never keeps the TV awake: the TV's own screensaver and sleep still come when they are due.
 *
 * The words stand a little elsewhere with every title, so nothing burns into the panel.
 */
internal class TvRest(private val act: TvMainActivity, private val titles: () -> List<TvHeroCards.Item>) {
    private var overlay: TvOverlay? = null
    private var job: Job? = null
    private var shown: TvHeroCards.Item? = null
    /** The button that woke it: its release is not the page's either. */
    private var waking = 0
    private val begin = Runnable { begin() }
    private val view get() = act.window.decorView

    private val pictures = List(2) { ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f } }
    private var front = 0
    private val shade = Shade(act)
    private val logo = TvLogoView(act)
    private val title = act.tvText(38f, lines = 2).apply { typeface = TV_TITLE }
    private val meta = act.tvText(17f, TvColors.TEXT)
    private val hint = act.tvText(15f, TvColors.TEXT2).apply { text = "OK  ·  ${act.getString(R.string.action_details)}" }
    private val clock = clock("hm", "Hm", 60f)
    private val date = clock("EEEEdMMMM", "EEEEdMMMM", 18f)

    private val words = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(logo, LinearLayout.LayoutParams(act.dp(320), act.dp(100)))
        addView(title, LinearLayout.LayoutParams(-1, -2))
        addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(14) })
        addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(10) })
    }
    private val time = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        addView(clock, LinearLayout.LayoutParams(-2, -2))
        addView(date, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(2) })
    }

    private fun clock(twelve: String, day: String, size: Float) = TextClock(act).apply {
        textSize = size
        typeface = TV_TITLE
        includeFontPadding = false
        setTextColor(TvColors.TEXT)
        val locale = Locale.getDefault()
        format12Hour = DateFormat.getBestDateTimePattern(locale, twelve)
        format24Hour = DateFormat.getBestDateTimePattern(locale, day)
    }

    /** The page is up: from now on it counts. */
    fun start() = again()

    /** The page went: nothing of it stays, and nothing starts behind another screen. */
    fun stop() {
        view.removeCallbacks(begin)
        close(atOnce = true)
    }

    private fun again() {
        view.removeCallbacks(begin)
        if (on(act)) view.postDelayed(begin, wait(act))
    }

    /** Every button comes here first. True: it was for the screensaver. */
    fun key(event: KeyEvent): Boolean {
        val up = overlay != null
        if (!up && waking == event.keyCode) {
            if (event.action == KeyEvent.ACTION_UP) waking = 0
            again()
            return true
        }
        if (!up) {
            again()
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            waking = event.keyCode
            val item = shown.takeIf { event.keyCode in OK }
            close()
            if (item != null) TvNav.open(act, item.ch)
        }
        return true
    }

    private fun begin() {
        val list = titles().distinctBy { it.key }
        // Nothing to show, or something is open that waits for an answer: later.
        if (list.isEmpty() || !act.mayRest() || overlay != null) return again()
        val root = FrameLayout(act).apply {
            setBackgroundColor(0xFF000000.toInt())
            isFocusable = true
            defaultFocusHighlightEnabled = false
            alpha = 0f
        }
        for (v in listOf(pictures[0], pictures[1], shade)) root.addView(v, FrameLayout.LayoutParams(-1, -1))
        root.addView(words, FrameLayout.LayoutParams(act.dp(460), -2, Gravity.BOTTOM or Gravity.START).apply { marginStart = act.dp(EDGE_DP); bottomMargin = act.dp(EDGE_DP) })
        root.addView(time, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { marginEnd = act.dp(EDGE_DP); bottomMargin = act.dp(EDGE_DP) })
        words.alpha = 0f
        val o = TvOverlay(act, root)
        overlay = o
        job = act.lifecycleScope.launch {
            var i = 0
            var missing = 0
            while (true) {
                val item = list[i % list.size]
                val picture = pictureOf(item)
                if (picture == null) {
                    // Offline, or none of them has a picture: the page stays as it is.
                    if (++missing >= list.size) { close(atOnce = true); return@launch }
                    i++
                    continue
                }
                missing = 0
                if (!o.isOpen) {
                    // A button may have been pressed, or a panel opened, while the first picture was on its way.
                    if (!act.mayRest()) { close(atOnce = true); return@launch }
                    o.open()
                    root.requestFocus()
                    root.animate().alpha(1f).setDuration(FADE_MS).withEndAction { if (o.isOpen) o.hideBehind() }.start()
                }
                show(item, picture, i)
                delay(STAY_MS)
                i++
            }
        }
    }

    private suspend fun show(item: TvHeroCards.Item, picture: Bitmap, turn: Int) {
        val palette = PaletteStore.keyFor(item.ch.url).let { PaletteStore.cached(it) ?: PaletteStore.of(act, it, TitleArt.backdrop(item.ch.url), item.ch.logo) }
        val info = try { TvMeta.of(act, item.ch) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val ink = logoOf(item, info)
        shown = item
        val next = pictures[1 - front]
        val out = pictures[front]
        front = 1 - front
        next.animate().cancel()
        next.setImageBitmap(picture)
        next.alpha = 0f
        next.scaleX = 1f
        next.scaleY = 1f
        // Drifting towards one side, then the other: slow enough not to be noticed, never still.
        next.pivotX = act.window.decorView.width * if (turn % 2 == 0) 0.7f else 0.3f
        next.pivotY = act.window.decorView.height * 0.35f
        next.animate().scaleX(DRIFT).scaleY(DRIFT).setDuration(STAY_MS + FADE_MS * 2).setInterpolator(LinearInterpolator()).start()
        android.animation.ObjectAnimator.ofFloat(next, View.ALPHA, 0f, 1f).setDuration(FADE_MS).start()
        android.animation.ObjectAnimator.ofFloat(out, View.ALPHA, out.alpha, 0f).setDuration(FADE_MS).start()
        words.animate().alpha(0f).setDuration(if (words.alpha == 0f) 0L else WORDS_MS).withEndAction {
            logo.setImageBitmap(ink)
            logo.isVisible = ink != null
            title.text = item.name
            title.isVisible = ink == null
            val line = listOfNotNull(info?.year, info?.runtime, info?.genres?.take(2)?.joinToString(", ")?.ifBlank { null })
            meta.text = line.joinToString("  ·  ")
            meta.isVisible = line.isNotEmpty()
            val light = (palette?.let(TvLight::field) ?: TvLight.resting).page(true)
            shade.light(light.glow)
            clock.setTextColor(ColorUtils.blendARGB(TvColors.TEXT, light.accent, 0.35f))
            val (x, y) = TvRestRules.shift(turn)
            for (v in listOf(words, time)) { v.translationX = act.dp(x).toFloat(); v.translationY = -act.dp(y).toFloat() }
            words.animate().alpha(1f).setDuration(WORDS_MS * 2).start()
        }.start()
    }

    private suspend fun pictureOf(item: TvHeroCards.Item): Bitmap? {
        val own = if (Stremio.parseKey(item.ch.url) != null) TitleArt.backdrop(item.ch.url) else null
        val url = own ?: try { TvMeta.of(act, item.ch)?.wide } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
        val r = act.imageLoader.execute(ImageRequest.Builder(act).data(url).size(1920, 1080).build())
        return (r as? SuccessResult)?.image?.toBitmap()
    }

    private suspend fun logoOf(item: TvHeroCards.Item, info: TvMeta.Info?): Bitmap? {
        for (url in listOfNotNull(TitleArt.logo(item.ch.url), info?.logo).filter { it.isNotBlank() }.distinct()) {
            val b = ArtPrefetch.awaitLogo(act, url) ?: continue
            return withContext(Dispatchers.Default) { TvArt.ink(b) } ?: b
        }
        return null
    }

    private fun close(atOnce: Boolean = false) {
        val o = overlay ?: return
        overlay = null
        job?.cancel()
        job = null
        val end = {
            for (p in pictures) { p.animate().cancel(); p.setImageDrawable(null); p.alpha = 0f }
            o.root.removeAllViews()
        }
        if (!o.isOpen) end()
        else if (atOnce) { o.root.animate().cancel(); o.close(); end() }
        else {
            o.root.animate().cancel()
            o.close { done -> o.root.animate().alpha(0f).setDuration(LEAVE_MS).withEndAction { done(); end() }.start() }
        }
        shown = null
        if (!atOnce) again()
    }

    /** The dark the words stand on and the title's light in the corner under them, in one picture. */
    private class Shade(context: Context) : View(context) {
        private val dark = Paint()
        private val glow = Paint()
        private var color = 0

        fun light(c: Int) {
            if (c == color) return
            color = c
            shaders()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shaders()

        private fun shaders() {
            if (width == 0) return
            dark.shader = LinearGradient(0f, height * TOP, 0f, height.toFloat(), 0, 0xE0000000.toInt(), Shader.TileMode.CLAMP)
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            glow.shader = RadialGradient(
                // It is gone where the drawn part begins: wider, it ended in a line across the picture.
                if (rtl) width * 0.85f else width * 0.15f, height * DEEP, height * (DEEP - TOP),
                ColorUtils.setAlphaComponent(color, if (color == 0) 0 else 0x78), ColorUtils.setAlphaComponent(color, 0), Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, height * TOP, width.toFloat(), height.toFloat(), dark)
            canvas.drawRect(0f, height * TOP, width.toFloat(), height.toFloat(), glow)
        }

        private companion object {
            const val TOP = 0.36f
            const val DEEP = 1.08f
        }
    }

    companion object {
        const val KEY = "tv_rest"
        private const val WAIT_MS = 4 * 60_000L
        private const val STAY_MS = 20_000L
        private const val FADE_MS = 1_400L
        private const val WORDS_MS = 350L
        private const val LEAVE_MS = 220L
        private const val DRIFT = 1.08f
        private const val EDGE_DP = 56
        private val OK = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

        fun on(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true)

        fun set(context: Context, on: Boolean) = PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY, on) }

        /** A debug build waits as many seconds as files/rest.txt says: nobody tests four minutes at a time. */
        private fun wait(context: Context): Long =
            (if (BuildConfig.DEBUG) runCatching { File(context.filesDir, "rest.txt").readText().trim().toLong() * 1000 }.getOrNull() else null) ?: WAIT_MS
    }
}

/** Pure (TvRestRulesTest): where the words stand for the [turn]-th title, in dp from their corner. */
internal object TvRestRules {
    private val PLACES = listOf(0 to 0, 14 to 10, -10 to 22, 6 to 34, -14 to 6)

    fun shift(turn: Int): Pair<Int, Int> = PLACES[turn.mod(PLACES.size)]
}
