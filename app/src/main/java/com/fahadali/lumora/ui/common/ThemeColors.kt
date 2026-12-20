package com.fahadali.lumora.ui.common

import android.content.Context
import android.util.TypedValue
import androidx.core.content.ContextCompat

/**
 * The app's accent: the theme's primary, so it follows the wallpaper palette when dynamic colour
 * is on (blue otherwise). Use this instead of R.color.badge_new.
 */
fun Context.accentColor(): Int = themeColor(androidx.appcompat.R.attr.colorPrimary)

/** A theme colour attribute (e.g. android.R.attr.textColorPrimary) resolved to a plain colour. */
fun Context.themeColor(attr: Int): Int {
    val tv = TypedValue()
    theme.resolveAttribute(attr, tv, true)
    return if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
}
