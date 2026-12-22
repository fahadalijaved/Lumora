package com.fahadali.lumora.ui.common

import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * The frost of the floating bottom bar (2026-12-22, the owner: "a bit of frostedness to bottombar not
 * just opaque, like samsung bottombars"): the page behind the bar, blurred and toned
 * ([ShellPalette.frostMatrix]), cut to the bar's shape. The bar lays its own see-through surface over
 * it ([ShellPalette.FROST_FILL]).
 *
 * The page is [ShellRoot.page], the recording the shell draws anyway, played again: no bitmap, no
 * page capture. The graphics thread keeps the blurred picture until this recording changes, so it is
 * made again before every frame the window draws while the bar shows ([record], from the bar's
 * pre-draw): two draw commands, no allocation, and it never asks for a frame itself. A page at rest
 * costs nothing.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BarFrost(private val bar: View, night: Boolean) {

    /** Room around the bar's box, so the blur at its edges sees what lies beside it. */
    private val margin: Int
    private val picture = RenderNode("lumora.frost")
    private val pane = RenderNode("lumora.frostPane").apply { setClipToOutline(true) }
    private val outline = Outline()
    private val barAt = IntArray(2)
    private val rootAt = IntArray(2)

    private var left = 0
    private var top = 0
    private var width = 0
    private var height = 0
    private var radius = 0f
    private var base = 0

    init {
        val d = bar.resources.displayMetrics.density
        margin = (MARGIN_DP * d).roundToInt()
        val blur = RenderEffect.createBlurEffect(BLUR_DP * d, BLUR_DP * d, Shader.TileMode.CLAMP)
        val tone = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ShellPalette.frostMatrix(night)))
        picture.setRenderEffect(RenderEffect.createChainEffect(tone, blur))
    }

    /**
     * Draws the frost in the box at [l], [t] ([w] x [h], corners [r]) of the bar's view, over [deep]
     * (the page's colour, where the page itself draws nothing). False: nothing drawn (a software
     * canvas, or no page yet), and the bar is opaque.
     */
    fun draw(canvas: Canvas, root: ShellRoot, l: Float, t: Float, w: Float, h: Float, r: Float, deep: Int): Boolean {
        if (!canvas.isHardwareAccelerated || root.page == null) return false
        val nw = w.roundToInt()
        val nh = h.roundToInt()
        if (nw <= 0 || nh <= 0) return false
        val nl = l.roundToInt()
        val nt = t.roundToInt()
        if (nl != left || nt != top || nw != width || nh != height || r != radius) {
            left = nl
            top = nt
            width = nw
            height = nh
            radius = r
            pane.setPosition(nl, nt, nl + nw, nt + nh)
            outline.setRoundRect(0, 0, nw, nh, r)
            pane.setOutline(outline)
            picture.setPosition(0, 0, nw + 2 * margin, nh + 2 * margin)
        }
        base = deep or OPAQUE
        record(root)
        canvas.drawRenderNode(pane)
        return true
    }

    /** The page under the bar as it is now (both may have moved): before every frame the window draws. */
    fun record(root: ShellRoot) {
        if (width <= 0) return
        val page = root.page ?: return
        bar.getLocationInWindow(barAt)
        root.getLocationInWindow(rootAt)
        val c = picture.beginRecording()
        try {
            c.drawColor(base)
            c.translate((rootAt[0] - barAt[0] - left + margin).toFloat(), (rootAt[1] - barAt[1] - top + margin).toFloat())
            c.drawRenderNode(page)
        } finally {
            picture.endRecording()
        }
        // This one too, every time, though it never changes: while the window is hidden Android destroys
        // every recording in it, and with only the page's made again the bar came back with nothing
        // under its see-through surface (2026-12-22).
        val p = pane.beginRecording()
        try {
            p.translate(-margin.toFloat(), -margin.toFloat())
            p.drawRenderNode(picture)
        } finally {
            pane.endRecording()
        }
    }

    private companion object {
        const val BLUR_DP = 18f
        const val MARGIN_DP = 24f
        const val OPAQUE = -0x1000000 // 0xFF000000
    }
}
