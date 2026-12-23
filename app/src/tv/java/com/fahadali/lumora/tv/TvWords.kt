package com.fahadali.lumora.tv

import android.content.Context
import android.text.TextUtils
import android.widget.TextView

/**
 * A synopsis of a few lines that ends on a whole word: "a mysterious…", never "a mysterious fil…" (the platform cuts between letters, and
 * what is left can read as another word).
 */
internal class TvWords(context: Context) : TextView(context) {
    private var full: CharSequence = ""
    private var own = false
    private var fitted = -1

    override fun setText(text: CharSequence?, type: BufferType?) {
        if (!own) {
            full = text ?: ""
            fitted = -1
        }
        super.setText(text, type)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec)
        if (fitted == room) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (fitted >= 0) put(full)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val l = layout ?: return
        val last = minOf(l.lineCount, maxLines) - 1
        if (last >= 0 && l.getEllipsisCount(last) > 0) {
            put(wholeWords(full, l.getLineStart(last) + l.getEllipsisStart(last)))
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        fitted = room
    }

    private fun put(text: CharSequence) {
        own = true
        super.setText(text, BufferType.NORMAL)
        own = false
    }

    companion object {
        /** [text]'s words that end by [end], and "…"; a language without spaces is cut where it is. */
        fun wholeWords(text: CharSequence, end: Int): String {
            val cut = end.coerceIn(0, text.length)
            var to = cut
            if (cut < text.length && !text[cut].isWhitespace()) {
                val space = TextUtils.lastIndexOf(text, ' ', cut - 1)
                if (space > cut / 2) to = space
            }
            return text.substring(0, to).trimEnd { it.isWhitespace() || it in ",;:–—-(·" } + "…"
        }
    }
}

/** [TvWords] in the TV's text style. */
internal fun Context.tvWords(size: Float, color: Int, lines: Int): TextView = TvWords(this).apply {
    textSize = size
    setTextColor(color)
    maxLines = lines
    ellipsize = TextUtils.TruncateAt.END
    includeFontPadding = false
}
