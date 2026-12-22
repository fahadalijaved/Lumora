package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.lumen.Roles
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import java.util.concurrent.CopyOnWriteArraySet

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

    /** The light with no title. */
    val resting: ArtPalette get() = AppColour.palette ?: amber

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
 * The glow around a focused view: the phone's halo ([drawLumoraHalo]: one baked mask drawn as nine slices; no blur, no
 * layer), bigger and softer for a sofa. A view can't draw outside a clip of its own, so its PARENT draws it, behind it:
 * [RowList][TvRowsView], [TvHaloRow] and the hero call [draw] from drawChild.
 */
object TvHalo {
    private class Halo(val radius: Float, val reach: Float) {
        var level = 0f
    }

    private val paint = Paint()
    private val dst = RectF()

    fun attach(v: View, radiusPx: Float, reachPx: Float) = v.setTag(R.id.tv_halo, Halo(radiusPx, reachPx))

    /** 0: dark, 1: lit in full. */
    fun light(v: View, level: Float) {
        val h = v.getTag(R.id.tv_halo) as? Halo ?: return
        if (h.level == level) return
        h.level = level
        if (LumoraPrefs.glow(v.context)) (v.parent as? View)?.invalidate()
    }

    fun level(v: View): Float = (v.getTag(R.id.tv_halo) as? Halo)?.level ?: 0f

    fun draw(canvas: Canvas, v: View) {
        val h = v.getTag(R.id.tv_halo) as? Halo ?: return
        if (h.level <= 0.01f || v.visibility != View.VISIBLE || !LumoraPrefs.glow(v.context)) return
        val w = v.width * v.scaleX
        val t = v.height * v.scaleY
        val save = canvas.save()
        canvas.translate(v.left + v.translationX + (v.width - w) / 2f, v.top + v.translationY + (v.height - t) / 2f)
        drawLumoraHalo(canvas, w, t, h.radius, h.reach, TvLight.glow, h.level, paint, dst)
        canvas.restoreToCount(save)
    }
}

/** A row (or column) of buttons whose focused one glows. */
open class TvHaloRow(context: Context) : LinearLayout(context) {
    init {
        clipChildren = false
        clipToPadding = false
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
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
