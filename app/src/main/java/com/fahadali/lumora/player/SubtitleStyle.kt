package com.fahadali.lumora.player

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.content.edit
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/** User's subtitle look, saved in prefs and applied to the player's SubtitleView. */
data class SubtitleStyle(
    /**
     * Text size as a fraction of the player's height (the SubtitleView covers the whole player, see
     * PlayerActivity.liftSubtitlesOutOfVideo), before the picture scale in [applyTo]. Media3's
     * default is 0.0533.
     */
    val size: Float = 0.055f,
    val textColor: Int = Color.WHITE,
    /** 0 = none, 1 = translucent box, 2 = solid box. */
    val background: Int = 0,
    /** 0 = outline, 1 = drop shadow, 2 = none. */
    val edge: Int = 0,
    /** Distance from the bottom as a fraction of the height. */
    val bottom: Float = 0.08f,
    val bold: Boolean = false,
) {
    /** [scale]: the picture's share of the player's height, so text keeps its size relative to it. */
    fun applyTo(view: SubtitleView, scale: Float = 1f) {
        val bg = when (background) {
            1 -> 0x99000000.toInt()
            2 -> Color.BLACK
            else -> Color.TRANSPARENT
        }
        val edgeType = when (edge) {
            1 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            2 -> CaptionStyleCompat.EDGE_TYPE_NONE
            else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        view.setStyle(
            CaptionStyleCompat(
                textColor, bg, Color.TRANSPARENT, edgeType, Color.BLACK,
                if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT,
            )
        )
        // Ignore the stream's own styling so the user's choice always wins.
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setFractionalTextSize(size * scale)
        view.setBottomPaddingFraction(bottom)
    }

    fun save(prefs: SharedPreferences) = prefs.edit {
        putFloat(K_SIZE, size)
        putInt(K_COLOR, textColor)
        putInt(K_BG, background)
        putInt(K_EDGE, edge)
        putFloat(K_BOTTOM, bottom)
        putBoolean(K_BOLD, bold)
    }

    companion object {
        private const val K_SIZE = "sub_size"
        private const val K_COLOR = "sub_color"
        private const val K_BG = "sub_bg"
        private const val K_EDGE = "sub_edge"
        private const val K_BOTTOM = "sub_bottom"
        private const val K_BOLD = "sub_bold"

        fun load(prefs: SharedPreferences) = SubtitleStyle(
            size = prefs.getFloat(K_SIZE, 0.055f),
            textColor = prefs.getInt(K_COLOR, Color.WHITE),
            background = prefs.getInt(K_BG, 0),
            edge = prefs.getInt(K_EDGE, 0),
            bottom = prefs.getFloat(K_BOTTOM, 0.08f),
            bold = prefs.getBoolean(K_BOLD, false),
        )

        val SIZES = floatArrayOf(0.04f, 0.048f, 0.055f, 0.065f, 0.078f)
        val COLORS = intArrayOf(Color.WHITE, 0xFFFFE14D.toInt(), 0xFF7CF3FF.toInt(), 0xFF9CFF8A.toInt())
        val POSITIONS = floatArrayOf(0.03f, 0.08f, 0.14f, 0.22f)
    }
}
