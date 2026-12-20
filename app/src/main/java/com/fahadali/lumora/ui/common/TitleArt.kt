package com.fahadali.lumora.ui.common

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Stand-in artwork for titles without a poster: a two-tone gradient whose hue comes from the name. */
object TitleArt {
    fun gradient(name: String): GradientDrawable {
        val hue = ((name.hashCode() and 0x7fffffff) % 360).toFloat()
        val top = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f))
        val bottom = Color.HSVToColor(floatArrayOf((hue + 28f) % 360f, 0.70f, 0.30f))
        // Square: the poster frame clips the corners.
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom))
    }
}
