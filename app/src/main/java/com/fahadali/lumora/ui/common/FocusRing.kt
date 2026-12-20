package com.fahadali.lumora.ui.common

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.compose.ui.platform.AbstractComposeView
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.lumen.Lumen

/**
 * Remote / keyboard focus, app-wide (Android TV, a keyboard on the phone): the focused item gets
 * a ring and lifts slightly. Touch never shows it (the theme turns the stock grey focus highlight
 * off, which also hid focus from remote users). Installed once per activity by LumoraApp.
 *
 * The phone (docs/M3E_MIGRATION.md): the ring is ink white 70%, or the title's accent on a title
 * page ([Lumen.accent]); never One UI's accent. Compose draws its own focus (M3E's focus states,
 * the glow), so a ComposeView is never ringed: the ring went round the whole page. The TV app's
 * activities are all [Exempt] (they draw their own focus: lift + Lumora glow), so on the TV this
 * only initialises the bundled fonts; the TV branches below stay for a TV screen that is not.
 */
object FocusRing {
    private const val TAG_KEY = R.id.focus_ring_saved

    /** The TV app (its activities are [Exempt]; it keeps the theme-accent ring for any that is not). */
    private val TV = BuildConfig.FLAVOR == "tv"

    /** The phone's ring: ink white 70% (docs/DESIGN_ONE_SYSTEM.md 1). */
    private const val INK_70 = 0xB3FFFFFF.toInt()

    /** Screens that draw their own focus (the TV app's cards and buttons) opt out. */
    interface Exempt

    fun install(activity: Activity) {
        // Every screen passes through here as it is created (LumoraApp's activity callbacks): the
        // first Context for the bundled face, which drawables and objects without one then use.
        // The TV too (TV wave 1): its Lumora letter face (AvatarDrawable) and the TV kit's View
        // paints draw in the bundled faces. Before the Exempt return: every TV activity is Exempt.
        LumoraFonts.init(activity)
        if (activity is Exempt) return
        val decor = activity.window?.decorView ?: return
        decor.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            old?.let(::clear)
            if (new != null && !new.isInTouchMode && new.width > 0 && !isScroller(new) && !(!TV && isCompose(new))) show(new)
        }
    }

    /**
     * Compose content: the ComposeView itself, or the view Compose's focus lives in (its only
     * child, the platform's AndroidComposeView). Compose draws its own focus.
     */
    private fun isCompose(v: View): Boolean = v is AbstractComposeView || v.parent is AbstractComposeView

    /** The ring's colour: the theme accent on the TV; on the phone the title's accent on a title page, else ink white 70%. */
    private fun ringColor(v: View): Int = when {
        TV -> v.context.accentColor()
        Lumen.activityOf(v.context) is DetailsActivity -> Lumen.accent(v.context)
        else -> INK_70
    }

    private fun show(v: View) {
        val d = v.resources.displayMetrics.density
        // Keep whatever foreground the view had (ripples, progress rings) to restore later.
        v.setTag(TAG_KEY, Saved(v.foreground))
        // Follow the item's own corners (its rounded background), and keep the stroke fully inside
        // the edge: rounded items clip to their outline, which cut a centred stroke in half.
        val stroke = (3 * d).toInt()
        val bgRadius = (v.background as? GradientDrawable)?.let { runCatching { it.cornerRadius }.getOrNull() }?.takeIf { it > 0f }
        val radius = (bgRadius ?: (20 * d)).coerceAtMost(minOf(v.width, v.height) / 2f)
        val ring = GradientDrawable().apply {
            cornerRadius = (radius - stroke / 2f).coerceAtLeast(0f)
            setStroke(stroke, ringColor(v))
            setColor(0x14FFFFFF)
        }
        v.foreground = android.graphics.drawable.InsetDrawable(ring, stroke / 2)
        // Small items (posters, buttons) lift; wide ones (cards, list rows) don't: they'd outgrow
        // their container and get their sides clipped.
        val parentW = (v.parent as? View)?.width ?: 0
        val lift = if (parentW > 0 && v.width > parentW * 0.7f) 1f else 1.04f
        v.animate().scaleX(lift).scaleY(lift).setDuration(Motion.QUICK).setInterpolator(Motion.DECELERATE).start()
    }

    private fun clear(v: View) {
        val saved = v.getTag(TAG_KEY) as? Saved ?: return
        v.setTag(TAG_KEY, null)
        v.foreground = saved.foreground
        v.animate().scaleX(1f).scaleY(1f).setDuration(Motion.QUICK).start()
    }

    /**
     * A full-screen overlay page (welcome chooser, profile picker) added on top of the activity:
     * keep remote focus inside it (the D-pad otherwise wandered into the page underneath) and put
     * it on the first thing to press. [release] when the overlay goes.
     */
    fun trap(overlay: android.view.ViewGroup) {
        val content = overlay.parent as? android.view.ViewGroup ?: return
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i) as? android.view.ViewGroup ?: continue
            if (v === overlay || v.getTag(R.id.focus_trap_saved) != null) continue
            v.setTag(R.id.focus_trap_saved, v.descendantFocusability)
            v.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        // The page swallows touches (clickable), which made it the focus target itself: an invisible
        // full-screen layer holding the remote's focus. Focus belongs on its buttons.
        overlay.isFocusable = false
        overlay.post { firstFocusable(overlay)?.requestFocus() }
    }

    fun release(overlay: android.view.ViewGroup) {
        val content = overlay.parent as? android.view.ViewGroup ?: return
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i) as? android.view.ViewGroup ?: continue
            val saved = v.getTag(R.id.focus_trap_saved) as? Int ?: continue
            v.setTag(R.id.focus_trap_saved, null)
            v.descendantFocusability = saved
        }
    }

    /**
     * The first thing to press inside [root], depth first. A clickable group (a card) counts as one
     * item; plain focusable containers (ScrollView is focusable by default) are looked into, not
     * picked: the ring went round the whole page.
     */
    private fun firstFocusable(root: View): View? {
        if (!root.isShown) return null
        val item = root.isFocusable && (root.isClickable || root !is android.view.ViewGroup) && !isScroller(root)
        if (item) return root
        if (root !is android.view.ViewGroup || root.descendantFocusability == android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS) return null
        for (i in 0 until root.childCount) firstFocusable(root.getChildAt(i))?.let { return it }
        return root.takeIf { it.isFocusable && !isScroller(it) }
    }

    /** Lists and scroll views only take focus when they have nothing focusable inside: no ring on them. */
    private fun isScroller(v: View) = v is android.widget.ScrollView || v is android.widget.HorizontalScrollView ||
        v is androidx.core.widget.NestedScrollView || v is androidx.recyclerview.widget.RecyclerView

    private class Saved(val foreground: android.graphics.drawable.Drawable?)
}
