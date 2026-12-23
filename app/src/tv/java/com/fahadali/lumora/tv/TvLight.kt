package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.lumen.Roles
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The light the TV wears now (2026-12-22, the owner: "similar to our phone app ... glow and M3E stuff"): the colours of
 * the title in focus, for everything that lights up (a focused button, a card's rim, the bar's tab, progress). The page
 * behind is its light too (the activity's field). With no title: Lumora's own amber, never white or grey.
 *
 * The roles are the phone's ([ArtPalette], contrast-checked). Main thread only.
 */
object TvLight {
    private val amber by lazy { ArtPalette.fromSeed("tv:light", LUMORA_LIGHT_SEED, ArtPalette.Source.MOOD) }
    private var palette: ArtPalette? = null
    private val followers = CopyOnWriteArraySet<() -> Unit>()

    private val roles: Roles get() = (AppColour.palette ?: palette ?: amber).page(true)

    /**
     * [p] for the page behind: when a title's vivid colour and its picture's main one are far apart (a red accent over a
     * teal still), the page takes the accent's too, so the card, its buttons and the page are one colour. The phone's
     * rule (HomeFragment.fieldPalette).
     */
    fun field(p: ArtPalette): ArtPalette {
        if (p.neutral) return p
        val accent = Oklch.toLab(p.art.accent)
        val mid = Oklch.toLab(p.page(true).mid)
        val d = kotlin.math.abs(Oklch.hue(accent) - Oklch.hue(mid)) % 360f
        val gap = if (d > 180f) 360f - d else d
        return if (Oklch.chroma(accent) < 0.04f || gap < 45f) p else ArtPalette.fromSeed(p.key, p.art.accent, p.source)
    }

    val accent: Int get() = roles.accent
    val onAccent: Int get() = roles.onAccent
    val glow: Int get() = roles.glow
    val deep: Int get() = roles.deep

    /** A panel on the page, and a row on it or on the page: the page's own dark, a step and two steps up (opaque). */
    val sheet: Int get() = lift(0.045f)
    val card: Int get() = lift(0.10f)

    /** What waits (a grey row's bars) on [card]. */
    val bone: Int get() = lift(0.17f)

    /** Off black there is no colour to lift, so it comes from the light itself: a panel on Pure black isn't plain grey. */
    private fun lift(by: Float): Int = roles.let { r ->
        if (com.fahadali.lumora.data.ThemePrefs.pureBlack) androidx.core.graphics.ColorUtils.blendARGB(r.deep, androidx.core.graphics.ColorUtils.blendARGB(0xFFFFFFFF.toInt(), r.accent, 0.45f), by * 1.2f)
        else androidx.core.graphics.ColorUtils.blendARGB(r.deep, 0xFFFFFFFF.toInt(), by)
    }

    /** Whether [picture], blurred behind the page, is of [p]'s colour (or of none). */
    fun suits(p: ArtPalette, picture: android.graphics.Bitmap): Boolean {
        val tiny = android.graphics.Bitmap.createScaledBitmap(picture, 8, 6, true)
        var r = 0; var g = 0; var b = 0
        val n = tiny.width * tiny.height
        for (y in 0 until tiny.height) for (x in 0 until tiny.width) tiny.getPixel(x, y).let { r += it shr 16 and 0xFF; g += it shr 8 and 0xFF; b += it and 0xFF }
        val mean = Oklch.toLab(android.graphics.Color.rgb(r / n, g / n, b / n))
        val accent = Oklch.toLab(p.page(true).accent)
        if (Oklch.chroma(mean) < 0.012f || Oklch.chroma(accent) < 0.04f) return true
        val d = kotlin.math.abs(Oklch.hue(accent) - Oklch.hue(mean)) % 360f
        return (if (d > 180f) 360f - d else d) < 80f
    }

    /** The palette the light is of, whatever it is; [own]: a title's, with a picture of its colour to show behind it. */
    val now: ArtPalette get() = AppColour.palette ?: palette ?: amber
    val own: Boolean get() = AppColour.palette == null && palette?.source.let { it == ArtPalette.Source.BACKDROP || it == ArtPalette.Source.POSTER }

    /** The light with no title. */
    val resting: ArtPalette get() = AppColour.palette ?: amber

    /** A page of Lumora's own, no title behind it (the profile picker, signing in). */
    fun restingPage(): android.graphics.drawable.Drawable = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        resting.page(true).let { intArrayOf(it.mid, it.deep, it.deep) },
    )

    fun set(p: ArtPalette?) {
        if (p === palette) return
        palette = p
        followers.forEach { it() }
    }

    /** [changed] now and whenever the light changes, while [v] is on screen. */
    fun follow(v: View, changed: () -> Unit) {
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                followers += changed
                changed()
            }

            override fun onViewDetachedFromWindow(view: View) {
                followers -= changed
            }
        })
        if (v.isAttachedToWindow) {
            followers += changed
            changed()
        }
    }
}

/**
 * One screen's light: its title's colour, from art already here. Put back each time the screen comes up again: the light
 * is the app's, and the screen that was over it had its own.
 */
class TvPageLight(private val act: ComponentActivity) : DefaultLifecycleObserver {
    private var palette: ArtPalette? = null
    private var asked: String? = null
    private var job: Job? = null
    /** Its pictures as last told: a page often knows its title before it knows them. */
    private var backdropNow: String? = null
    private var posterNow: String? = null

    init {
        act.lifecycle.addObserver(this)
    }

    /** [url]'s title is what this screen is about now. Until its colour is found the light stays as it is. */
    fun of(url: String, backdrop: String?, poster: String?) {
        if (!LumoraPrefs.livingArt(act)) return
        val key = PaletteStore.keyFor(url)
        if (key != asked) { backdropNow = null; posterNow = null }
        backdrop?.takeIf { it.isNotBlank() }?.let { backdropNow = it }
        poster?.takeIf { it.isNotBlank() }?.let { posterNow = it }
        if (key == asked && (palette != null || job?.isActive == true)) return
        asked = key
        palette = null
        job?.cancel()
        PaletteStore.cached(key)?.let { return wear(it) }
        job = act.lifecycleScope.launch {
            // The picture may still be on its way: the store reads only what is already here.
            repeat(TRIES) { n ->
                PaletteStore.of(act, key, backdropNow, posterNow)?.let { p -> return@launch wear(p) }
                delay(if (n < 8) AGAIN_MS else AGAIN_MS * 3)
            }
        }
    }

    /** Nothing here has a colour of its own (a channel): Lumora's. */
    fun resting() {
        if (asked == RESTING) return
        job?.cancel()
        asked = RESTING
        wear(TvLight.resting)
    }

    private fun wear(p: ArtPalette) {
        palette = p
        // Stopped: another screen is up, in its own light; ours comes back with onStart.
        val state = act.lifecycle.currentState
        if (state == Lifecycle.State.INITIALIZED || state.isAtLeast(Lifecycle.State.STARTED)) show()
    }

    private fun show() {
        TvLight.set(palette?.let(TvLight::field) ?: return)
        TvFocus.relight()
    }

    override fun onStart(owner: LifecycleOwner) = show()

    private companion object {
        const val RESTING = "\u0000resting"
        const val TRIES = 24
        const val AGAIN_MS = 500L
    }
}

/**
 * The glow around a focused view: the phone's halo ([drawLumoraHalo]: one baked mask drawn as nine slices; no blur, no
 * layer), bigger and softer for a sofa. A view can't draw outside a clip of its own, so its PARENT draws it, behind it:
 * [RowList][TvRowsView], [TvHaloRow] and the hero call [draw] from drawChild.
 */
object TvHalo {
    private class Halo(val radius: Float, val reach: Float, val inset: Float) {
        var level = 0f
        /** Its own colour; null: the page's light. */
        var colour: Int? = null
    }

    private val paint = Paint()
    private val dst = RectF()

    /** [insetPx]: the light starts this far inside [v] (a shape with valleys covers its inner edge). */
    fun attach(v: View, radiusPx: Float, reachPx: Float, insetPx: Float = 0f) = v.setTag(R.id.tv_halo, Halo(radiusPx, reachPx, insetPx))

    /** 0: dark, 1: lit in full. [colour]: another light than the page's (a profile's own). */
    fun light(v: View, level: Float, colour: Int? = null) {
        val h = v.getTag(R.id.tv_halo) as? Halo ?: return
        if (h.level == level && h.colour == colour) return
        h.level = level
        h.colour = colour
        if (LumoraPrefs.glow(v.context)) (v.parent as? View)?.invalidate()
    }

    /** How far [v]'s light goes out from it, in px. */
    fun reach(v: View): Float = (v.getTag(R.id.tv_halo) as? Halo)?.reach ?: 0f

    fun level(v: View): Float = (v.getTag(R.id.tv_halo) as? Halo)?.level ?: 0f

    fun draw(canvas: Canvas, v: View) {
        val h = v.getTag(R.id.tv_halo) as? Halo ?: return
        if (h.level <= 0.01f || v.visibility != View.VISIBLE || !LumoraPrefs.glow(v.context)) return
        val w = (v.width - 2 * h.inset) * v.scaleX
        val t = (v.height - 2 * h.inset) * v.scaleY
        val save = canvas.save()
        canvas.translate(v.left + v.translationX + (v.width - w) / 2f, v.top + v.translationY + (v.height - t) / 2f)
        drawLumoraHalo(canvas, w, t, h.radius, h.reach, h.colour ?: TvLight.glow, h.level, paint, dst)
        canvas.restoreToCount(save)
    }
}

/** A fill in the light's colour as it is when drawn (a panel built before its title's colour was known wears it too). */
class TvLit(private val role: () -> Int) : android.graphics.drawable.GradientDrawable() {
    private var now = role()

    init {
        setColor(now)
    }

    override fun draw(canvas: Canvas) {
        val c = role()
        if (c != now) {
            now = c
            setColor(c)
        }
        super.draw(canvas)
    }
}

/**
 * This fades as it is, glow and all. Android draws a fading view into a layer of exactly its own size, so whatever reaches
 * past it (a button's glow, the name under it) was cut off for as long as the fade took and then jumped in (the owner,
 * 2026-12-23: "the icons cutout for a second"). Every view that fades with something glowing in it goes through here.
 */
internal fun <V : View> V.fadesWhole(): V = apply { forceHasOverlappingRendering(false) }

/** The window behind a screen in the page's colour: with Pure black on it is black too (the theme's own is a hair above). */
internal fun android.app.Activity.pageColour() {
    if (com.fahadali.lumora.data.ThemePrefs.pureBlack) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(TvColors.BG))
}

/** A row (or column) of buttons whose focused one glows. */
open class TvHaloRow @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : LinearLayout(context, attrs) {
    /** The focused round button's name under it: an icon alone is a guess, and there is no hovering on a TV. */
    var says = false
    private val ink by lazy {
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 13f * resources.displayMetrics.scaledDensity
            typeface = TV_BOLD
            color = TvColors.TEXT
            textAlign = Paint.Align.CENTER
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        fadesWhole()
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        TvHalo.draw(canvas, child)
        val more = super.drawChild(canvas, child, drawingTime)
        if (says && child is android.widget.ImageView && child.isFocused) child.contentDescription?.let { name ->
            val x = child.left + child.width / 2f
            val y = child.bottom + context.dp(18).toFloat()
            val level = TvHalo.level(child).coerceIn(0f, 1f)
            // A dark copy under it, for a bright picture (a blurred shadow is slow on a TV's GPU).
            ink.color = android.graphics.Color.BLACK
            ink.alpha = (190 * level).toInt()
            canvas.drawText(name.toString(), x + context.dp(1), y + context.dp(1), ink)
            ink.color = TvColors.TEXT
            ink.alpha = (255 * level).toInt()
            canvas.drawText(name.toString(), x, y, ink)
        }
        return more
    }
}

/** A list whose focused row glows, over its neighbours. */
open class TvHaloList(context: Context) : RecyclerView(context) {
    init {
        isChildrenDrawingOrderEnabled = true
        fadesWhole()
    }

    /** A rail whose cards line up at its padding: one that went past it is gone, so the glow can have its room there. */
    var anchored = false

    override fun getChildDrawingOrder(childCount: Int, i: Int): Int = focusedLast(childCount, i, focusedChild)

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (anchored && child.right <= paddingLeft && layoutDirection != LAYOUT_DIRECTION_RTL) return false
        TvHalo.draw(canvas, child)
        return super.drawChild(canvas, child, drawingTime)
    }
}

/** [v]'s index in its parent drawn last, so its halo lies over its neighbours. */
internal fun ViewGroup.focusedLast(count: Int, i: Int, focused: View?): Int {
    val f = focused?.let(::indexOfChild) ?: -1
    return when {
        f < 0 -> i
        i == count - 1 -> f
        i >= f -> i + 1
        else -> i
    }
}
