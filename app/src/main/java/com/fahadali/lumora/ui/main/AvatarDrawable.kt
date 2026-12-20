package com.fahadali.lumora.ui.main

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * Flat, friendly profile characters drawn in code (crisp at any size): a streaming "family" of
 * popcorn, robot, cat, fox, alien, ghost, astronaut, bear, owl, panda, frog and a film clapper.
 * The tile is a squircle filled with [top] → [bottom] gradient.
 */
class AvatarDrawable(
    private val style: Int,
    private val top: Int,
    private val bottom: Int,
    /** Natural size in px (toolbar icons need one to be centred like the other icons); -1 = none. */
    private val intrinsic: Int = -1,
    /** Round tile (the profile button in toolbars and chips); the picker keeps the rounded square. */
    private val circle: Boolean = false,
    /** An initial instead of a character (an IPTV playlist's button). */
    private val letter: String? = null,
    /**
     * Draw the coloured tile. False: only the character (or letter), on a transparent ground, for
     * a host that paints the disc itself (Settings' profile card takes Lumora's scheme).
     */
    private val tile: Boolean = true,
    /**
     * The initial's colour ([letter] only): white on a profile-style tile; the phone's shell passes
     * the page scheme's onPrimaryContainer with a primaryContainer disc (MainActivity.letterTint).
     */
    private val ink: Int = 0xFFFFFFFF.toInt(),
) : Drawable() {
    /**
     * An initial (an IPTV playlist's button), not a profile's own character: its colour is not one
     * the user picked, so the phone's shell paints it in the page's scheme (MainActivity.letterTint:
     * primaryContainer under, onPrimaryContainer [ink]), never the palette's indigo / violet by id.
     */
    val isLetter: Boolean get() = letter != null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        // Tile. Reset the paint first: the character's last colour (e.g. the panda's 33% blush) stayed
        // on it, and the gradient is multiplied by the paint's alpha, so every redraw after the first
        // painted the tile at a third of its strength (the "dark layer" on the chip avatar).
        p.style = Paint.Style.FILL
        p.color = 0xFF000000.toInt()
        p.alpha = baseAlpha
        p.shader = LinearGradient(0f, 0f, w, h, top, bottom, Shader.TileMode.CLAMP)
        r.set(0f, 0f, w, h)
        if (tile) {
            if (circle) c.drawOval(r, p) else c.drawRoundRect(r, w * 0.3f, h * 0.3f, p)
        }
        p.shader = null
        if (letter != null) {
            p.color = ink
            p.alpha = android.graphics.Color.alpha(ink) * baseAlpha / 255
            p.textAlign = Paint.Align.CENTER
            p.textSize = h * 0.5f
            p.typeface = letterFace()
            val fm = p.fontMetrics
            c.drawText(letter, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p)
            p.textAlign = Paint.Align.LEFT
            c.restore()
            return
        }
        // Character, drawn on a 100×100 grid
        c.scale(w / 100f, h / 100f)
        when (style.mod(COUNT)) {
            0 -> popcorn(c)
            1 -> robot(c)
            2 -> cat(c)
            3 -> fox(c)
            4 -> alien(c)
            5 -> ghost(c)
            6 -> astronaut(c)
            7 -> bear(c)
            8 -> owl(c)
            9 -> panda(c)
            10 -> frog(c)
            else -> clapper(c)
        }
        c.restore()
    }

    // ── helpers (all on the 100 grid) ──
    private fun color(v: Int) { p.color = v; p.style = Paint.Style.FILL }
    private fun circle(x: Float, y: Float, rad: Float, col: Int) { color(col); c?.drawCircle(x, y, rad, p) }
    private fun oval(l: Float, t: Float, rr: Float, bb: Float, col: Int) { color(col); r.set(l, t, rr, bb); c?.drawOval(r, p) }
    private fun rect(l: Float, t: Float, rr: Float, bb: Float, rad: Float, col: Int) { color(col); r.set(l, t, rr, bb); c?.drawRoundRect(r, rad, rad, p) }
    private fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, col: Int) {
        color(col); path.reset(); path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close(); c?.drawPath(path, p)
    }
    private fun smile(cx: Float, cy: Float, wdt: Float, col: Int, stroke: Float = 3f) {
        p.color = col; p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND
        r.set(cx - wdt, cy - wdt * 0.7f, cx + wdt, cy + wdt * 0.7f)
        c?.drawArc(r, 20f, 140f, false, p)
        p.style = Paint.Style.FILL
    }
    private fun eyes(y: Float, gap: Float, size: Float, col: Int = INK, shine: Boolean = true) {
        circle(50 - gap, y, size, col); circle(50 + gap, y, size, col)
        if (shine) { circle(50 - gap + size * 0.35f, y - size * 0.35f, size * 0.32f, WHITE); circle(50 + gap + size * 0.35f, y - size * 0.35f, size * 0.32f, WHITE) }
    }
    private fun blush(y: Float, gap: Float) { circle(50 - gap, y, 4.5f, 0x55FF6B81); circle(50 + gap, y, 4.5f, 0x55FF6B81) }
    private var c: Canvas? = null
    private fun with(canvas: Canvas, block: () -> Unit) { c = canvas; block(); c = null }

    private fun popcorn(cv: Canvas) = with(cv) {
        // puffs
        for ((x, y) in listOf(34f to 34f, 50f to 27f, 66f to 34f, 42f to 40f, 58f to 40f)) circle(x, y, 11f, 0xFFFFF4D6.toInt())
        circle(46f, 30f, 4f, 0xFFFFD36E.toInt()); circle(62f, 36f, 3.5f, 0xFFFFD36E.toInt())
        // bucket
        color(WHITE); path.reset(); path.moveTo(26f, 44f); path.lineTo(74f, 44f); path.lineTo(67f, 86f); path.lineTo(33f, 86f); path.close(); cv.drawPath(path, p)
        for (x in listOf(34f, 50f, 66f)) { color(0xFFE53950.toInt()); path.reset(); path.moveTo(x - 4.5f, 44f); path.lineTo(x + 4.5f, 44f); path.lineTo(x + 3f, 86f); path.lineTo(x - 3f, 86f); path.close(); cv.drawPath(path, p) }
        rect(36f, 56f, 64f, 74f, 7f, WHITE)
        eyes(62f, 6.5f, 2.6f); smile(50f, 66f, 5f, INK, 2.4f)
    }

    private fun robot(cv: Canvas) = with(cv) {
        rect(48.5f, 14f, 51.5f, 26f, 1f, 0xFFDDE3EA.toInt()); circle(50f, 13f, 4f, 0xFFFF6B6B.toInt())
        rect(24f, 26f, 76f, 72f, 14f, 0xFFDDE3EA.toInt())
        rect(18f, 40f, 24f, 56f, 3f, 0xFFB8C2CC.toInt()); rect(76f, 40f, 82f, 56f, 3f, 0xFFB8C2CC.toInt())
        rect(31f, 36f, 69f, 58f, 10f, 0xFF1E2A38.toInt())
        circle(41f, 47f, 5f, 0xFF5EEAD4.toInt()); circle(59f, 47f, 5f, 0xFF5EEAD4.toInt())
        rect(40f, 63f, 60f, 67f, 2f, 0xFF8895A7.toInt())
        rect(32f, 74f, 68f, 90f, 8f, 0xFFB8C2CC.toInt())
    }

    private fun cat(cv: Canvas) = with(cv) {
        val fur = 0xFFFFB86B.toInt()
        tri(24f, 40f, 30f, 14f, 46f, 30f, fur); tri(76f, 40f, 70f, 14f, 54f, 30f, fur)
        tri(28f, 34f, 31f, 21f, 40f, 30f, 0xFFFF8FA3.toInt()); tri(72f, 34f, 69f, 21f, 60f, 30f, 0xFFFF8FA3.toInt())
        oval(20f, 26f, 80f, 82f, fur)
        rect(44f, 28f, 48f, 40f, 2f, 0xFFF29D4B.toInt()); rect(52f, 28f, 56f, 40f, 2f, 0xFFF29D4B.toInt())
        eyes(52f, 12f, 4.6f); blush(62f, 18f)
        tri(46f, 60f, 54f, 60f, 50f, 65f, 0xFFFF6B81.toInt()); smile(46.5f, 64f, 3.5f, INK, 2.2f); smile(53.5f, 64f, 3.5f, INK, 2.2f)
    }

    private fun fox(cv: Canvas) = with(cv) {
        val orange = 0xFFFF8A3D.toInt()
        tri(20f, 44f, 26f, 12f, 46f, 32f, orange); tri(80f, 44f, 74f, 12f, 54f, 32f, orange)
        tri(26f, 38f, 28f, 22f, 39f, 32f, INK)
        tri(74f, 38f, 72f, 22f, 61f, 32f, INK)
        color(orange); path.reset(); path.moveTo(18f, 40f); path.quadTo(50f, 18f, 82f, 40f); path.quadTo(80f, 70f, 50f, 86f); path.quadTo(20f, 70f, 18f, 40f); cv.drawPath(path, p)
        color(WHITE); path.reset(); path.moveTo(26f, 56f); path.quadTo(38f, 60f, 50f, 72f); path.quadTo(62f, 60f, 74f, 56f); path.quadTo(68f, 76f, 50f, 86f); path.quadTo(32f, 76f, 26f, 56f); cv.drawPath(path, p)
        eyes(50f, 12f, 4.4f); circle(50f, 74f, 4f, INK)
    }

    private fun alien(cv: Canvas) = with(cv) {
        val green = 0xFF7BE495.toInt()
        rect(33f, 12f, 35f, 26f, 1f, green); circle(34f, 12f, 4f, 0xFFFFE066.toInt())
        rect(65f, 12f, 67f, 26f, 1f, green); circle(66f, 12f, 4f, 0xFFFFE066.toInt())
        oval(20f, 22f, 80f, 84f, green)
        oval(28f, 40f, 46f, 60f, INK); oval(54f, 40f, 72f, 60f, INK)
        circle(41f, 46f, 3f, WHITE); circle(67f, 46f, 3f, WHITE)
        smile(50f, 66f, 7f, 0xFF2F855A.toInt(), 3f)
    }

    private fun ghost(cv: Canvas) = with(cv) {
        color(WHITE); path.reset(); path.moveTo(24f, 50f); path.quadTo(24f, 16f, 50f, 16f); path.quadTo(76f, 16f, 76f, 50f); path.lineTo(76f, 84f)
        path.quadTo(70f, 76f, 63f, 84f); path.quadTo(56f, 92f, 50f, 84f); path.quadTo(44f, 76f, 37f, 84f); path.quadTo(30f, 92f, 24f, 84f); path.close(); cv.drawPath(path, p)
        oval(37f, 38f, 45f, 50f, INK); oval(55f, 38f, 63f, 50f, INK)
        oval(45f, 56f, 55f, 66f, INK); blush(56f, 19f)
    }

    private fun astronaut(cv: Canvas) = with(cv) {
        circle(50f, 50f, 34f, WHITE)
        rect(22f, 42f, 28f, 58f, 3f, 0xFFDDE3EA.toInt()); rect(72f, 42f, 78f, 58f, 3f, 0xFFDDE3EA.toInt())
        oval(26f, 30f, 74f, 70f, 0xFF1E2A38.toInt())
        p.shader = LinearGradient(30f, 30f, 70f, 70f, 0x553E82F7, 0x00000000, Shader.TileMode.CLAMP); r.set(26f, 30f, 74f, 70f); cv.drawOval(r, p); p.shader = null
        circle(40f, 40f, 4f, 0x99FFFFFF.toInt()); circle(34f, 48f, 2f, 0x66FFFFFF)
        eyes(52f, 9f, 3.4f, WHITE, shine = false); smile(50f, 58f, 5f, WHITE, 2.4f)
    }

    private fun bear(cv: Canvas) = with(cv) {
        val brown = 0xFFB07A55.toInt()
        circle(28f, 30f, 11f, brown); circle(72f, 30f, 11f, brown)
        circle(28f, 30f, 5.5f, 0xFFE8B98F.toInt()); circle(72f, 30f, 5.5f, 0xFFE8B98F.toInt())
        oval(20f, 24f, 80f, 84f, brown)
        oval(36f, 56f, 64f, 78f, 0xFFE8B98F.toInt())
        eyes(48f, 11f, 4.2f); oval(45f, 58f, 55f, 65f, INK); smile(50f, 67f, 4f, INK, 2.2f); blush(60f, 19f)
    }

    private fun owl(cv: Canvas) = with(cv) {
        val body = 0xFF8E6CEF.toInt()
        tri(24f, 30f, 28f, 14f, 40f, 26f, body); tri(76f, 30f, 72f, 14f, 60f, 26f, body)
        oval(20f, 20f, 80f, 86f, body)
        oval(30f, 52f, 70f, 84f, 0xFFC9B8FF.toInt())
        circle(38f, 42f, 11f, WHITE); circle(62f, 42f, 11f, WHITE)
        circle(38f, 43f, 5.5f, INK); circle(62f, 43f, 5.5f, INK)
        circle(40f, 41f, 1.8f, WHITE); circle(64f, 41f, 1.8f, WHITE)
        tri(46f, 52f, 54f, 52f, 50f, 60f, 0xFFFFB347.toInt())
    }

    private fun panda(cv: Canvas) = with(cv) {
        circle(28f, 28f, 10f, INK); circle(72f, 28f, 10f, INK)
        oval(20f, 22f, 80f, 84f, WHITE)
        oval(30f, 40f, 45f, 58f, INK); oval(55f, 40f, 70f, 58f, INK)
        circle(39f, 48f, 3.4f, WHITE); circle(61f, 48f, 3.4f, WHITE)
        oval(45f, 60f, 55f, 66f, INK); smile(50f, 68f, 4f, INK, 2.2f); blush(64f, 20f)
    }

    private fun frog(cv: Canvas) = with(cv) {
        val green = 0xFF4CD787.toInt()
        circle(34f, 32f, 12f, green); circle(66f, 32f, 12f, green)
        oval(18f, 34f, 82f, 84f, green)
        circle(34f, 32f, 7f, WHITE); circle(66f, 32f, 7f, WHITE)
        circle(35f, 33f, 3.6f, INK); circle(67f, 33f, 3.6f, INK)
        smile(50f, 58f, 16f, 0xFF1F7A4A.toInt(), 3.2f); blush(62f, 22f)
    }

    private fun clapper(cv: Canvas) = with(cv) {
        // top bar, tilted
        cv.save(); cv.rotate(-14f, 22f, 36f)
        rect(20f, 22f, 82f, 36f, 3f, 0xFF1E2A38.toInt())
        for (i in 0..3) tri(26f + i * 15f, 22f, 34f + i * 15f, 22f, 28f + i * 15f, 36f, WHITE)
        cv.restore()
        rect(20f, 38f, 80f, 82f, 6f, 0xFF1E2A38.toInt())
        rect(20f, 38f, 80f, 48f, 0f, 0xFF2C3A4B.toInt())
        for (i in 0..3) tri(24f + i * 15f, 38f, 32f + i * 15f, 38f, 26f + i * 15f, 48f, WHITE)
        eyes(62f, 9f, 3.6f, WHITE, shine = false); smile(50f, 70f, 6f, WHITE, 2.6f)
    }

    override fun getIntrinsicWidth() = intrinsic
    override fun getIntrinsicHeight() = intrinsic

    /** Alpha set from outside (fades); the drawing re-applies it each frame. */
    private var baseAlpha = 255

    override fun setAlpha(alpha: Int) { baseAlpha = alpha; p.alpha = alpha }

    /** A separate instance (own paint / alpha), e.g. for the chip, so the toolbar fading its icon can't dim it. */
    fun copy() = AvatarDrawable(style, top, bottom, intrinsic, circle, letter, tile, ink).also { it.bounds = bounds }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val COUNT = 12

        /**
         * The letter's face: Lumora's Roboto Flex at 700 (docs/M3E_MIGRATION.md "Type"), on the
         * phone and the TV alike (TV wave 1: the TV app is Lumora too; FocusRing initialises the
         * bundled face on every activity, the TV's included).
         */
        private fun letterFace(): android.graphics.Typeface = com.fahadali.lumora.ui.cine.CineType.typeface(700)
        private const val INK = 0xFF1B1B1F.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        /** A softer second stop for a single picked colour. */
        fun shade(color: Int): Int = ColorUtils.blendARGB(color, 0xFF000000.toInt(), 0.28f)
    }
}
