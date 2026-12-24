package com.fahadali.lumora.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.fahadali.lumora.data.Transcript
import kotlin.math.ceil

/**
 * A second language over the first (from the audit, 2026-12-24): one of the addons' files for the title, read whole, its lines
 * shown by the film's clock on a layer of their own just above the player's subtitles, a little smaller and in the film's
 * colour, so the two are never taken for one. With the player's own subtitles off it stands in their place.
 */
@OptIn(UnstableApi::class)
class SecondSubtitles(context: Context, private val position: () -> Long, private val accent: () -> Int) {
    val view = SubtitleView(context)
    private var lines: Transcript? = null
    private var shown = ""
    private var running = false
    private val handler = Handler(Looper.getMainLooper())

    private var style = SubtitleStyle()
    private var scale = 1f
    private var bottom = style.bottom

    /** Rows of the player's own subtitles now, and the rows kept free under this line while it is up: it never jumps mid-sentence. */
    private var under = 0
    private var kept = 0

    private val tick = object : Runnable {
        override fun run() {
            show()
            if (running) handler.postDelayed(this, TICK_MS)
        }
    }

    /** The file's lines (null: none, the layer is empty). */
    fun set(file: List<Transcript.Line>?) {
        lines = file?.takeIf { it.isNotEmpty() }?.let { f -> Transcript().apply { setFile("second", f) } }
        shown = ""
        kept = 0
        view.setCues(null)
        if (lines != null && running) show()
    }

    /** The player is on screen, or not: nothing counts behind another app. */
    fun run(on: Boolean) {
        if (on == running) return
        running = on
        handler.removeCallbacks(tick)
        if (on) handler.post(tick)
    }

    /** As the player's own subtitles look now ([bottom]: over the controls while they are up). */
    fun look(style: SubtitleStyle, scale: Float, bottom: Float) {
        this.style = style
        this.scale = scale
        this.bottom = bottom
        if (shown.isNotEmpty()) place()
    }

    /** What the player shows itself: its text, or a picture ([text] empty, [any] true). */
    fun over(text: String, any: Boolean) {
        under = when {
            text.isNotBlank() -> rows(text, view.width, view.height * style.size * scale)
            any -> 2
            else -> 0
        }
        if (shown.isNotEmpty() && under > kept) {
            kept = under
            place()
        }
    }

    /** [over], from the player's own cues. Told once when the layer is made too: a line that was up already was drawn over (2026-12-24). */
    fun over(now: androidx.media3.common.text.CueGroup) =
        over(now.cues.mapNotNull { it.text?.toString() }.joinToString("\n"), now.cues.isNotEmpty())

    private fun show() {
        val file = lines ?: return
        val text = file.at(position()).joinToString("\n") { it.text }
        if (text == shown) return
        shown = text
        if (text.isEmpty()) {
            view.setCues(null)
            return
        }
        kept = under
        place()
        view.setCues(listOf(Cue.Builder().setText(text).build()))
    }

    private fun place() {
        style.copy(size = style.size * SMALLER, textColor = ink(accent()), bottom = bottom + kept * style.size * scale * ROW).applyTo(view, scale)
        // Never bold and heavier than the line it stands over.
        if (!style.bold) return
        view.setStyle(CaptionStyleCompat(ink(accent()), if (style.background == 0) Color.TRANSPARENT else 0x99000000.toInt(), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, Typeface.DEFAULT))
    }

    companion object {
        private const val TICK_MS = 100L
        private const val SMALLER = 0.82f
        /** A row's height for a text's size. */
        private const val ROW = 1.25f

        /** The film's colour, light enough to read over any picture. */
        internal fun ink(accent: Int): Int = androidx.core.graphics.ColorUtils.blendARGB(accent or 0xFF000000.toInt(), Color.WHITE, 0.45f)

        /** How many rows [text] takes on a layer [width] px wide at [size] px: its own breaks, and where a long line wraps. */
        internal fun rows(text: String, width: Int, size: Float): Int {
            val per = if (width <= 0 || size <= 0f) 48 else (width * 0.9f / (size * 0.5f)).toInt().coerceAtLeast(8)
            return text.trim().split('\n').sumOf { ceil(it.length.coerceAtLeast(1) / per.toDouble()).toInt() }
        }
    }
}
