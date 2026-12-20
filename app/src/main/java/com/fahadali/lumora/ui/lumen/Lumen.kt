package com.fahadali.lumora.ui.lumen

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.view.View
import androidx.fragment.app.FragmentActivity

/**
 * The bold pass (docs/DESIGN_IDENTITY.md "As built" O.2): anything on a page that used to take the
 * theme accent (row bars, progress, ACCENT chips, links, rings) asks here instead: the page roles
 * of the palette the activity's [LumenHost] is showing now (the hero, the settled card, the page's
 * title), in the theme's light or dark. With no art (Living art off, or outside an activity with a
 * host) it is Lumora's neutral graphite ([ArtPalette.system], the seed LumoraTheme uses then),
 * never One UI's accent (the wallpaper purple).
 *
 * [follow] keeps a view in step with the host's cross-fade while it is attached (one listener per
 * view, removed on detach): no relayout, the callback only repaints.
 */
object Lumen {

    /** The FragmentActivity behind [c] (a view's context can be a wrapper), or null. */
    fun activityOf(c: Context): FragmentActivity? {
        var x: Context? = c
        while (x is ContextWrapper) {
            if (x is FragmentActivity) return x
            x = x.baseContext
        }
        return null
    }

    private fun night(c: Context): Boolean =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** The live host of [c]'s activity (never made for one going away), or null. */
    private fun hostOf(c: Context): LumenHost? {
        val act = activityOf(c) ?: return null
        if (act.isFinishing || act.isDestroyed) return null
        return LumenHost.of(act)
    }

    /** The page roles on screen now (mid-fade: the blend); the neutral graphite's with Living art off or no host. */
    fun page(c: Context): Roles {
        val f = frameOf(c) ?: return ArtPalette.system(c).page(night(c))
        return if (night(c)) f.pageDark else f.pageLight
    }

    /** The art roles on screen now; the neutral graphite's with Living art off or no host. */
    fun art(c: Context): Roles = frameOf(c)?.art ?: ArtPalette.system(c).art

    /** The page accent on screen now: the title's, else the neutral graphite's. */
    fun accent(c: Context): Int = page(c).accent

    /** The host's frame now; null with Living art off or no host. */
    private fun frameOf(c: Context): LumenHost.Frame? {
        if (!LumoraPrefs.livingArt(c)) return null
        return hostOf(c)?.frame()
    }

    /** The page roles of [f] for [c]'s theme. */
    fun pageOf(c: Context, f: LumenHost.Frame): Roles = if (night(c)) f.pageDark else f.pageLight

    /**
     * Calls [paint] with the host's frames while [v] is attached (and once on every attach, at
     * rest), or with null when Living art is off / there is no host (paint the plain look then).
     */
    fun follow(v: View, paint: (LumenHost.Frame?) -> Unit) {
        val listener = object : View.OnAttachStateChangeListener {
            var host: LumenHost? = null
            val onFrame: (LumenHost.Frame) -> Unit = { f -> paint(f) }

            override fun onViewAttachedToWindow(view: View) {
                val c = view.context
                if (!LumoraPrefs.livingArt(c)) {
                    paint(null)
                    return
                }
                val h = hostOf(c)
                host = h
                if (h == null) {
                    paint(null)
                    return
                }
                h.addListener(onFrame)
                paint(h.frame())
            }

            override fun onViewDetachedFromWindow(view: View) {
                host?.removeListener(onFrame)
                host = null
            }
        }
        v.addOnAttachStateChangeListener(listener)
        if (v.isAttachedToWindow) listener.onViewAttachedToWindow(v)
    }
}

/** The page accent on screen now (the title's palette), the neutral graphite's without one. */
fun Context.lumenAccent(): Int = Lumen.accent(this)
