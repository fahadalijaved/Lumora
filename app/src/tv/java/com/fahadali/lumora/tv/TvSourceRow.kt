package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem

/**
 * One source, on the Sources page and in the player's Sources (2026-12-23: the player had a look of its own): its quality on
 * a tile, then the size and one quiet line of facts, the release under them; who has it and how fast it starts at the end.
 * Its owner makes it focusable (TvFocus.row) and gives it its click.
 */
internal class TvSourceRow(context: Context) : LinearLayout(context) {
    /** A word before the facts: "Best", "Last used", "Playing". [lit]: in the light. */
    class Mark(val text: String, val lit: Boolean)

    /** The quality ("4K"), or a play glyph when the source doesn't say. */
    private val tile = context.tvTag("").apply { textSize = 16f; typeface = TV_TITLE; gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) }
    private val glyph = ImageView(context).apply {
        setImageResource(R.drawable.tv_ic_play)
        imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
    }
    private val tileBox = FrameLayout(context).apply {
        addView(tile, FrameLayout.LayoutParams(-1, -1))
        addView(glyph, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
    }
    private val size = context.tvText(17f, TvColors.TEXT, bold = true)
    private val facts = context.tvText(15f, TvColors.TEXT2)
    private val head = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(size, LayoutParams(-2, -2).apply { marginEnd = dp(12) })
        addView(facts, LayoutParams(0, -2, 1f))
    }
    /** The head says what it is, the tail who made it: the middle is what goes. */
    private val release = context.tvText(13f, TvColors.TEXT3).apply { ellipsize = TextUtils.TruncateAt.MIDDLE }
    private val addon = context.tvText(14f, TvColors.TEXT2).apply { maxWidth = dp(130) }
    private val quiet = context.tvText(13f, TvColors.TEXT3)
    private val side = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.END
        addView(addon, LayoutParams(-2, -2))
        addView(quiet, LayoutParams(-2, -2).apply { topMargin = dp(6) })
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(HEIGHT_DP)
        setPadding(dp(14), dp(8), dp(18), dp(8))
        addView(tileBox, LayoutParams(dp(TILE_W_DP), dp(TILE_H_DP)).apply { marginEnd = dp(16) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(head, LayoutParams(-1, -2))
            addView(release, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }, LayoutParams(0, -2, 1f))
        addView(side, LayoutParams(-2, -2).apply { marginStart = dp(14) })
        layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun words(v: TextView, text: String?, color: Int) {
        v.text = text.orEmpty()
        v.isVisible = !text.isNullOrBlank()
        v.setTextColor(color)
        // The colour just set is its resting one now: the focus tint saved the one the row had when it was first focused
        // (a note's TEXT2 came back on a source).
        v.setTag(R.id.tv_saved_color, null)
    }

    private fun clearMarks() {
        while (head.childCount > 2) head.removeViewAt(1)
    }

    private fun mark(text: String, fill: Int, ink: Int = TvColors.TEXT) =
        head.addView(context.tvTag(text, fill, ink), head.childCount - 1, LayoutParams(-2, -2).apply { marginEnd = dp(10) })

    /** A line of its own ("Torrentio didn't answer"). */
    fun note(text: String) {
        clearMarks()
        tileBox.isVisible = false
        side.isVisible = false
        words(size, null, TvColors.TEXT)
        facts.maxLines = 4
        words(facts, text, TvColors.TEXT2)
        words(release, null, TvColors.TEXT3)
        alpha = 1f
        relight()
    }

    /** [from]: whose it is, when that isn't said already. [able]: Lumora can play it. */
    fun source(s: StreamItem, info: StreamInfo, marks: List<Mark>, from: String?, able: Boolean = true) {
        clearMarks()
        val lines = TvSourceLines.of(s, info)
        tileBox.isVisible = true
        glyph.isVisible = lines.badge == null
        val (fill, ink) = when {
            lines.cam -> CAM_FILL to CAM_INK
            info.resolution >= 4 -> ColorUtils.blendARGB(TvLight.card, TvLight.accent, 0.30f) to TvColors.TEXT
            else -> TvLight.bone to TvColors.TEXT
        }
        (tile.background as GradientDrawable).apply { cornerRadius = dp(12).toFloat(); setColor(fill) }
        tile.setTag(R.id.tv_tag_rest, fill)
        words(tile, lines.badge, ink)
        tile.isVisible = true
        marks.forEach { m -> if (m.lit) mark(m.text, TvLight.accent, TvLight.onAccent) else mark(m.text, TvLight.bone) }
        if (info.dvUnsupported) mark(context.getString(R.string.dv_unsupported), CAM_FILL, CAM_INK)
        words(size, lines.size, TvColors.TEXT)
        facts.maxLines = 1
        words(facts, lines.facts, TvColors.TEXT2)
        // It keeps its room: it is what pushes the marks to the start.
        facts.isVisible = true
        words(release, lines.release, TvColors.TEXT3)
        words(addon, from, TvColors.TEXT2)
        // In the debrid cache: seeders say nothing about it any more.
        words(quiet, if (info.cached == true) context.getString(R.string.sources_instant)
            else if (info.cached == false) context.getString(R.string.tv_source_slow)
            else info.seeds?.let { resources.getQuantityString(R.plurals.tv_seeds, it, it) }, TvColors.TEXT3)
        side.isVisible = addon.isVisible || quiet.isVisible
        alpha = if (able) 1f else 0.55f
        relight()
    }

    /** Rebound while focused: its new words take the focused look too. */
    private fun relight() {
        if (isFocused) onFocusChangeListener?.onFocusChange(this, true)
    }

    companion object {
        const val HEIGHT_DP = 72
        const val RADIUS_DP = 20f
        const val TILE_W_DP = 68
        const val TILE_H_DP = 42

        /** A cinema recording is the one thing here that isn't in the title's colours. */
        private const val CAM_FILL = 0xFF8C1D18.toInt()
        private const val CAM_INK = 0xFFF9DEDC.toInt()
    }
}
