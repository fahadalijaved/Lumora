package com.fahadali.lumora.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.fahadali.lumora.R

/**
 * The colour the page is actually painted with, for anything that fades into it (hero, details
 * header, frosted edges). A window background can be a drawable, not a colour, so reading the
 * attribute alone fell back to a darker grey and left a visible seam at the end of each fade.
 * Last resort: Lumora's page deep (Theme.Lumora's windowBackground).
 */
object PageColor {
    /**
     * The colour actually behind [view]: the first ancestor that paints a background (sampled from
     * whatever drawable it is), else the window. Needs [view] attached to its parents.
     */
    fun behind(view: android.view.View): Int {
        var p = view.parent
        while (p is android.view.View) {
            sample(p.background)?.let { return it }
            p = p.parent
        }
        return of(view.context)
    }

    private fun sample(bg: android.graphics.drawable.Drawable?): Int? {
        bg ?: return null
        if (bg is ColorDrawable) return if (android.graphics.Color.alpha(bg.color) == 255) bg.color else null
        return runCatching {
            val bmp = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
            val old = bg.copyBounds()
            bg.setBounds(0, 0, 8, 8)
            bg.draw(android.graphics.Canvas(bmp))
            bg.bounds = old
            bmp.getPixel(4, 4).also { bmp.recycle() }
        }.getOrNull()?.takeIf { android.graphics.Color.alpha(it) == 255 }
    }

    /**
     * Per screen, and per light / dark: the glass controls ask on every frame they draw, and each ask
     * painted the window background into a new bitmap. Keyed by uiMode too, because the player
     * handles a light / dark switch itself (the same activity, a new colour).
     */
    private val cache = java.util.WeakHashMap<Activity, Pair<Int, Int>>()

    fun of(context: Context): Int {
        val activity = activityOf(context)
        val mode = context.resources.configuration.uiMode
        activity?.let { a -> cache[a]?.takeIf { it.first == mode }?.let { return it.second } }
        return compute(context).also { c -> activity?.let { cache[it] = mode to c } }
    }

    private fun compute(context: Context): Int {
        activityOf(context)?.window?.decorView?.background?.let { bg ->
            if (bg is ColorDrawable) return bg.color or (0xFF shl 24)
            // Any other drawable (layer / shape): paint it small and sample the middle.
            runCatching {
                val bmp = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp)
                val old = bg.copyBounds()
                bg.setBounds(0, 0, 8, 8)
                bg.draw(c)
                bg.bounds = old
                val px = bmp.getPixel(4, 4)
                bmp.recycle()
                if (android.graphics.Color.alpha(px) == 255) return px
            }
        }
        val tv = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.windowBackground, tv, true) &&
            tv.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT
        ) return tv.data or (0xFF shl 24)
        if (context.theme.resolveAttribute(android.R.attr.colorBackground, tv, true) &&
            tv.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT
        ) return tv.data or (0xFF shl 24)
        return ContextCompat.getColor(context, R.color.lumora_page_deep)
    }

    private fun activityOf(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
