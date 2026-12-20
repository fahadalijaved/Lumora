package com.fahadali.lumora.ui.common

import java.util.Locale

/**
 * Provider ratings arrive as raw strings ("8.533", "7", "0.0", "N/A"). Shows them as
 * "★ 8.5" / "★ 7"; returns null for missing / zero / unparseable values.
 */
fun ratingLabel(raw: String?): String? {
    val v = raw?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return null
    if (v <= 0.0) return null
    val rounded = Math.round(v * 10) / 10.0
    val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString() else String.format(Locale.US, "%.1f", rounded)
    return "★ $text"
}
