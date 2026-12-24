@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.common

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraDialogTheme
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import kotlinx.coroutines.delay
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Short notices ("Removed / Undo"): a Material 3 snackbar (M3E round 3; it was One UI's SESL
 * Snackbar). One Compose overlay per window ([Host]: a ComposeView at the bottom of that window's
 * content, added while a notice is up and removed after), so a notice raised from a sheet or a
 * dialog (pass a view of it as the anchor) shows in that window, over it. It sits above the
 * floating tab bar on pages that have one, above the navigation bar and the keyboard elsewhere.
 * One at a time: a new notice replaces the one up (that one hears onDismissed(false)).
 *
 * Never a Toast on the phone while one of our screens is up (M3E W1): a notice whose own screen has
 * gone (or that came from the app's work with no screen) goes on the screen that is resumed, or
 * waits for the next one to resume ([later]). A Toast only when the app has no screen at all. The
 * TV app keeps its Toasts exactly as they were.
 */
object Hud {

    /**
     * An optional extra lift over the bottom bar (W4-PROFILE: the profile FAB above it): how many
     * px above the bar's top ([barTopInWindow]) a notice must sit. Default none (0): every other
     * caller, and the TV, are unchanged.
     */
    fun interface ExtraLift {
        fun px(barTopInWindow: Int): Int

        /**
         * The column a notice lines up with while something rides above the bar (W6-DLVISIBLE: the
         * download pill), null for none: the notice is centred, as before. Read with [px].
         */
        fun column(): NoticeColumn? = null
    }

    /**
     * A column at the bottom of the window a notice lines up with: its [right] edge (else its left
     * one; physical sides, as the download pill places itself) at [edgeInWindow] (px, window
     * coordinates). The download pill's (round 1 critics: centred at up to 560dp, the notice sat
     * staggered above the end-aligned pill).
     */
    data class NoticeColumn(val right: Boolean, val edgeInWindow: Int)

    /**
     * The one look of the notices at the bottom of a phone page (W6 round 1 critics: the
     * "Couldn't download X · View" notice and the download pill read as two systems in one corner):
     * Hud's notice and the shell's download pill wear the same tonal container (secondaryContainer
     * under onSecondaryContainer, the action in primary), the same corners (24dp: a full pill at one
     * line's 48dp, the same round on a taller notice), the same type (the words in bodyMedium, the
     * action in labelLarge), the same shadow, and a failure the same error glyph. The TV keeps its own.
     */
    object Look {
        val Shape: Shape = RoundedCornerShape(24.dp)

        /** M3's snackbar shadow (its container elevation, level 3). */
        val Elevation: Dp = 6.dp

        /** A failure's glyph (ErrorOutline in the error colour). */
        val ErrorGlyph: Dp = 24.dp
    }

    /** Sets (or clears, null) [bar]'s [ExtraLift]: kept on the bar's view, read while a notice is up. */
    fun setExtraLift(bar: View, lift: ExtraLift?) {
        bar.setTag(R.id.hud_extra_lift, lift)
    }

    fun show(anchor: View, @StringRes text: Int, long: Boolean = false) =
        show(anchor, anchor.context.getString(text), long)

    fun show(context: Context, @StringRes text: Int, long: Boolean = false) =
        show(context, context.getString(text), long)

    fun show(context: Context, text: CharSequence, long: Boolean = false) {
        watch(context)
        val decor = activityOf(context)?.takeIf { !it.isFinishing }?.findViewById<View>(android.R.id.content)
        if (decor != null) show(decor, text, long)
        else elsewhere(context, text, long, action = null, onAction = null, onDismissed = null)
    }

    /** [later] with a string resource. */
    fun later(context: Context, @StringRes text: Int, long: Boolean = false) =
        later(context, context.getString(text), long)

    /**
     * A notice for the NEXT of our screens to resume: a page that closes says why on the page
     * underneath ("This title is no longer in your playlist"), once that page is back. Kept
     * [LATER_MAX_MS] at most. When no screen of ours resumes within [LATER_GRACE_MS] and the app has
     * no screen left at all, it is a Toast; when the screen that asked simply stays up, it shows there.
     * The TV app: a Toast at once, as before.
     */
    fun later(context: Context, text: CharSequence, long: Boolean = false) {
        if (TV) {
            toast(context, text, long)
            return
        }
        watch(context)
        queue(context.applicationContext, text, long)
    }

    /** A notice with one action (Undo); stays long enough to reach it ([ACTION_MS]). */
    fun show(context: Context, text: CharSequence, action: CharSequence, onAction: () -> Unit) =
        show(context, text, action, onAction, onDismissed = null)

    /**
     * The same, and [onDismissed] hears when it goes: byAction = the action was tapped (else it timed
     * out, was swiped away or was replaced by the next notice). Leaving [onDismissed] out is the
     * overload above (a trailing lambda there stays the action, as every caller has it).
     */
    fun show(
        context: Context,
        text: CharSequence,
        action: CharSequence,
        onAction: () -> Unit,
        onDismissed: ((byAction: Boolean) -> Unit)?,
    ) {
        watch(context)
        val decor = activityOf(context)?.takeIf { !it.isFinishing }?.findViewById<View>(android.R.id.content)
        if (decor == null) {
            // Its screen has gone: on the phone, the screen that is up now takes it (Undo and all).
            val front = if (TV) null else resumed()
            if (front == null || !post(front, text, long = true, action = action, onAction = onAction, onDismissed = onDismissed)) {
                onDismissed?.invoke(false)
            }
            return
        }
        show(decor, text, long = true, action = action, onAction = onAction, onDismissed = onDismissed)
    }

    /**
     * A failure with one action ("Couldn't download X · View"): the notice with the error glyph
     * before its words ([Look]), as the download pill says a failure; else as [show] with an action.
     */
    fun showFailure(context: Context, text: CharSequence, action: CharSequence, onAction: () -> Unit) {
        watch(context)
        val decor = activityOf(context)?.takeIf { !it.isFinishing }?.findViewById<View>(android.R.id.content)
        if (decor == null) {
            val front = if (TV) null else resumed()
            if (front != null) post(front, text, long = true, action = action, onAction = onAction, onDismissed = null, error = true)
            return
        }
        notice(decor, text, long = true, action = action, onAction = onAction, onDismissed = null, error = true)
    }

    fun show(anchor: View, text: CharSequence, long: Boolean = false, action: CharSequence? = null, onAction: (() -> Unit)? = null) =
        show(anchor, text, long, action, onAction, onDismissed = null)

    /** The notice itself; [onDismissed] as above (pass action and onAction, or name them). */
    fun show(
        anchor: View,
        text: CharSequence,
        long: Boolean = false,
        action: CharSequence?,
        onAction: (() -> Unit)?,
        onDismissed: ((byAction: Boolean) -> Unit)?,
    ) = notice(anchor, text, long, action, onAction, onDismissed, error = false)

    /** [show]'s work; [error]: a failure, the error glyph before the words. */
    private fun notice(
        anchor: View,
        text: CharSequence,
        long: Boolean,
        action: CharSequence?,
        onAction: (() -> Unit)?,
        onDismissed: ((byAction: Boolean) -> Unit)?,
        error: Boolean,
    ) {
        watch(anchor.context)
        val content = if (anchor.isAttachedToWindow) contentOf(anchor) else null
        if (content == null) {
            elsewhere(anchor.context, text, long, action, onAction, onDismissed, error)
            return
        }
        val ms = when {
            action != null && onAction != null -> ACTION_MS.toLong()
            long -> LONG_MS
            else -> SHORT_MS
        }
        // Above the floating tab bar (same window only), never underneath it. Pages without a bar
        // (Settings, the player) keep the bottom position.
        val tabBar = anchor.rootView.findViewById<View>(R.id.floating_tab_bar)?.takeIf { it.isShown }
        if (tabBar == null) {
            Host.of(content).post(Notice(text, ms, action?.takeIf { onAction != null }, onAction, onDismissed, null, error) {})
            return
        }
        // Never above a bar that has slid away off screen (docs/DESIGN_CINEMATIC.md 15.I): it comes
        // back first and the notice rises onto it once it is in place; shrunk to icons, the notice
        // sits on the small bar and follows it when it grows back. While the notice is up the bar
        // stays (scrolling doesn't tuck it away from under it).
        val hider = FloatingBarHider.of(tabBar)
        hider.hold()
        var held = true
        val release = {
            if (held) { held = false; hider.release() }
        }
        val wait = hider.bringBack()
        val go = Runnable {
            if (!anchor.isAttachedToWindow || !content.isAttachedToWindow) {
                // The page went while the bar came back: say it on the screen that is up now.
                release()
                elsewhere(anchor.context, text, long, action, onAction, onDismissed, error)
                return@Runnable
            }
            Host.of(content).post(
                Notice(text, ms, action?.takeIf { onAction != null }, onAction, onDismissed, tabBar.takeIf { it.isShown }, error, release),
            )
        }
        if (wait > 0L) tabBar.postDelayed(go, wait) else go.run()
    }

    private fun toast(context: Context, text: CharSequence, long: Boolean) =
        Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    /** The TV app keeps the notices it had (Toasts where a page has no window for one). */
    private val TV = BuildConfig.FLAVOR == "tv"

    /**
     * A notice whose own window can't take it (its page has gone or is going). The TV: a Toast, as
     * it always was. The phone: the screen that is resumed takes it (its action too); else it waits
     * for the next screen to resume ([queue], plain text: an action can't wait), a Toast only when
     * the app has no screen at all. A notice that isn't shown with its action is as good as gone:
     * [onDismissed] hears false (a caller waiting to commit a removal can).
     */
    private fun elsewhere(
        context: Context,
        text: CharSequence,
        long: Boolean,
        action: CharSequence?,
        onAction: (() -> Unit)?,
        onDismissed: ((Boolean) -> Unit)?,
        error: Boolean = false,
    ) {
        if (TV) {
            toast(context, text, long || action != null)
            onDismissed?.invoke(false)
            return
        }
        val front = resumed()
        if (front != null && post(front, text, long, action, onAction, onDismissed, error)) return
        queue(context.applicationContext, text, long || action != null)
        onDismissed?.invoke(false)
    }

    /**
     * Puts the notice on [activity]'s window when that window can take one now (attached, with the
     * owners Compose needs). False: it couldn't.
     */
    private fun post(
        activity: Activity,
        text: CharSequence,
        long: Boolean,
        action: CharSequence?,
        onAction: (() -> Unit)?,
        onDismissed: ((Boolean) -> Unit)?,
        error: Boolean = false,
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        val content = activity.findViewById<View>(android.R.id.content) ?: return false
        if (!content.isAttachedToWindow || contentOf(content) == null) return false
        notice(content, text, long, action, onAction, onDismissed, error)
        return true
    }

    // ── Which of our screens is up (the phone's notices without a window of their own) ──

    private val main = Handler(Looper.getMainLooper())

    /** The Application Hud hears the screens of (a new one in each screen test). */
    @Volatile private var watched: WeakReference<Application>? = null

    /** The screen of ours that is resumed now (null between screens and while the app is away). */
    private var resumedRef: WeakReference<Activity>? = null

    /** A notice waiting for the next screen to resume ([later]). One at a time: the latest wins. */
    private class Waiting(val text: CharSequence, val long: Boolean, val at: Long)

    private var waiting: Waiting? = null

    /** How long a [later] notice may wait for a screen. */
    private const val LATER_MAX_MS = 10_000L

    /** After this, a [later] notice that no screen took goes on the one up, or is a Toast when there is none. */
    private const val LATER_GRACE_MS = 1_500L

    /** Hears our screens come and go, from the first notice on (once: LumoraApp has its own callbacks). */
    private fun watch(context: Context) {
        // The TV app never needs it (its notices are as they were).
        if (TV) return
        val app = context.applicationContext as? Application ?: return
        if (watched?.get() === app) return
        synchronized(this) {
            if (watched?.get() === app) return
            watched = WeakReference(app)
            appRef = WeakReference(app)
            resumedRef = null
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedRef = WeakReference(activity)
                if (waiting != null) activity.window?.decorView?.post { deliver(activity) }
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumedRef?.get() === activity) resumedRef = null
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (resumedRef?.get() === activity) resumedRef = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    /**
     * The screen of ours that is resumed and staying. Before Hud heard its first resume (it starts
     * listening at its first notice), the app's own record of the screen in front, if it is resumed.
     */
    private fun resumed(): Activity? {
        resumedRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }?.let { return it }
        val app = appRef?.get() as? LumoraApp ?: return null
        return app.frontActivity?.takeIf {
            !it.isFinishing && (it as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
        }
    }

    private var appRef: WeakReference<Context>? = null

    /** Keeps [text] for the next screen to resume; after [LATER_GRACE_MS], see [settleWaiting]. */
    private fun queue(app: Context, text: CharSequence, long: Boolean) {
        val w = Waiting(text, long, SystemClock.uptimeMillis())
        waiting = w
        main.postDelayed({ settleWaiting(app, w) }, LATER_GRACE_MS)
    }

    /** A screen resumed: the waiting notice goes on it (once its window is in place). */
    private fun deliver(activity: Activity) {
        val w = waiting ?: return
        if (SystemClock.uptimeMillis() - w.at > LATER_MAX_MS) {
            waiting = null
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        if (post(activity, w.text, w.long, null, null, null)) waiting = null
    }

    /**
     * [w] is still waiting after [LATER_GRACE_MS]: the screen up now takes it (the one that asked,
     * staying); no screen up and none left at all: a Toast. Screens left but away (the app in the
     * background): it keeps waiting for the next resume, until [LATER_MAX_MS].
     */
    private fun settleWaiting(app: Context, w: Waiting) {
        if (waiting !== w) return
        val front = resumed()
        if (front != null) {
            if (post(front, w.text, w.long, null, null, null)) waiting = null
            return
        }
        if ((app as? LumoraApp)?.frontActivity == null) {
            waiting = null
            toast(app, w.text, w.long)
        }
    }

    /** The text of the notice up on [activity]'s window, if any (the screen tests). */
    @VisibleForTesting
    internal fun shownOn(activity: Activity): CharSequence? {
        val content = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
        return Host.peek(content)?.notice?.text
    }

    /**
     * The window content the notice goes in: the anchor's own window's `android.R.id.content` (a
     * page, a dialog, a Compose sheet's window), when Compose can live there (it needs the view-tree
     * owners every ComponentActivity / ComponentDialog sets). Null: [elsewhere] says it.
     */
    private fun contentOf(anchor: View): FrameLayout? {
        var v: View? = anchor
        var found: FrameLayout? = null
        while (v != null) {
            if (v.id == android.R.id.content && v is FrameLayout) { found = v; break }
            v = v.parent as? View
        }
        val content = found ?: anchor.rootView?.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
        if (content.findViewTreeLifecycleOwner() == null || content.findViewTreeSavedStateRegistryOwner() == null) return null
        return content
    }

    private fun activityOf(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        return c as? Activity
    }

    /** How long a notice with an action stays (long enough to reach Undo). */
    const val ACTION_MS = 5000

    /**
     * How long a plain notice stays: M3's SnackbarDuration.Short (4 s); a long one 6 s (round 2
     * critics: at the old View Snackbar's 1.5 s a notice was often gone before it was read). The
     * TV keeps the old Snackbar's LENGTH_SHORT / LENGTH_LONG.
     */
    private val SHORT_MS get() = if (TV) 1500L else 4000L
    private val LONG_MS get() = if (TV) 2750L else 6000L

    /** The notice's distance from the window's sides (on top of the side insets). */
    private val SIDE = 16.dp

    /** The least room under a notice, gesture strip or not (it sat on the bottom edge). */
    private val EDGE_MIN = 24.dp

    /**
     * How much of the title's primary lifts the TV notice's container (the phone's wears [Look]). No
     * hairline: an M3 snackbar is a plain filled container (round 1 critics: the 1dp primary stroke
     * read as an outlined box).
     */
    private const val NOTICE_TINT = 0.22f

    /** After the last notice has gone (its exit animation included), the overlay is taken away. */
    private const val REMOVE_AFTER_MS = 700L

    /** A swipe this far (of the notice's width), or this fast (px/s), sends it away. */
    private const val SWIPE_AWAY = 0.35f
    private const val SWIPE_VELOCITY = 1500f

    /** One notice: what it says, for how long, its action, who hears how it went. */
    private class Notice(
        val text: CharSequence,
        val ms: Long,
        val action: CharSequence?,
        val onAction: (() -> Unit)?,
        val onDismissed: ((Boolean) -> Unit)?,
        /** The floating tab bar it sits on (null: the bottom of the window). */
        val bar: View?,
        /** A failure: the error glyph before the words ([Look]). */
        val error: Boolean,
        /** Lets go of the bar (scrolling may tuck it away again). */
        val release: () -> Unit,
    ) {
        var ended = false
    }

    /** One window's notices: the overlay view, the notice up, how high the tab bar lifts it. */
    private class Host(private val content: FrameLayout) {

        var notice by mutableStateOf<Notice?>(null)
            private set

        /** Pixels from the content's bottom to the tab bar's top (0: no bar). */
        var lift by mutableIntStateOf(0)
            private set

        /**
         * The column the notice lines up with ([ExtraLift.column]: the download pill while it is
         * up): [COLUMN_NONE] centred, else [COLUMN_LEFT] / [COLUMN_RIGHT] with its edge
         * [columnInset] px in from the content's side.
         */
        var columnSide by mutableIntStateOf(COLUMN_NONE)
            private set
        var columnInset by mutableIntStateOf(0)
            private set

        private val view = ComposeView(content.context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            // Never in the way of the page's keys: only a notice with an action can take focus.
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isFocusable = false
            // Over the page's own children whatever their elevation (no outline: no shadow).
            translationZ = 64f * resources.displayMetrics.density
            // Phone: the kit's own theme, as the dialogs and menus wear (the title palette, else
            // Lumora's amber light): plain LumoraTheme fell to the hue-free graphite on art-less
            // pages, so the notice was the one grey slab among warm surfaces (menus_hud_later,
            // round 4 critics). TV keeps its look.
            setContent { if (TV) LumoraTheme { Notices(this@Host) } else LumoraDialogTheme { Notices(this@Host) } }
        }

        private var tracked: View? = null
        private val loc = IntArray(2)
        private val follow = ViewTreeObserver.OnPreDrawListener {
            measureLift()
            true
        }

        fun post(n: Notice) {
            val old = notice
            if (view.parent == null) {
                content.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            } else if (content.indexOfChild(view) != content.childCount - 1) {
                content.bringChildToFront(view)
            }
            view.descendantFocusability = if (n.action != null) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
            track(n.bar)
            notice = n
            old?.let { end(it, byAction = false) }
        }

        /** [n] has gone (timed out, swiped away, replaced, its action tapped): once. */
        fun end(n: Notice, byAction: Boolean) {
            if (n.ended) return
            n.ended = true
            // (The bar is still followed while it leaves: the overlay goes in removeIfIdle.)
            if (notice === n) notice = null
            n.release()
            n.onDismissed?.invoke(byAction)
        }

        /** Nothing up any more (its exit animation done): the overlay goes, until the next notice. */
        fun removeIfIdle() {
            if (notice != null) return
            track(null)
            (view.parent as? ViewGroup)?.removeView(view)
            hosts.remove(content)
        }

        /** The tab bar moves (slides back, grows from icons): the notice stays on it, every frame. */
        private fun track(bar: View?) {
            if (tracked === bar) return
            tracked?.let { if (content.viewTreeObserver.isAlive) content.viewTreeObserver.removeOnPreDrawListener(follow) }
            tracked = bar
            if (bar == null) {
                lift = 0
                columnSide = COLUMN_NONE
                return
            }
            content.viewTreeObserver.addOnPreDrawListener(follow)
            measureLift()
        }

        private fun measureLift() {
            val bar = tracked ?: return
            if (!bar.isShown) {
                lift = 0
                columnSide = COLUMN_NONE
                return
            }
            content.getLocationInWindow(loc)
            val left = loc[0]
            val right = loc[0] + content.width
            val bottom = loc[1] + content.height
            bar.getLocationInWindow(loc)
            // Anything that sits on the bar (the profile FAB, W4-PROFILE) lifts the notice over it.
            val hook = bar.getTag(R.id.hud_extra_lift) as? ExtraLift
            val extra = hook?.px(loc[1]) ?: 0
            val l = (bottom - loc[1]).coerceAtLeast(0) + extra.coerceAtLeast(0)
            if (l != lift) lift = l
            // ...and what rides above it (the download pill) gives it a column to line up with.
            val col = hook?.column()
            val side = when {
                col == null -> COLUMN_NONE
                col.right -> COLUMN_RIGHT
                else -> COLUMN_LEFT
            }
            val inset = when (side) {
                COLUMN_RIGHT -> (right - col!!.edgeInWindow).coerceAtLeast(0)
                COLUMN_LEFT -> (col!!.edgeInWindow - left).coerceAtLeast(0)
                else -> 0
            }
            if (side != columnSide) columnSide = side
            if (inset != columnInset) columnInset = inset
        }

        companion object {
            private val hosts = WeakHashMap<FrameLayout, Host>()

            fun of(content: FrameLayout): Host = hosts.getOrPut(content) { Host(content) }

            fun peek(content: FrameLayout): Host? = hosts[content]

            const val COLUMN_NONE = 0
            const val COLUMN_LEFT = 1
            const val COLUMN_RIGHT = 2
        }
    }

    /** The overlay's content: the notice up (or the last one leaving), at the bottom of the window. */
    @Composable
    private fun Notices(host: Host) {
        val n = host.notice
        val density = LocalDensity.current
        val a11y = LocalAccessibilityManager.current
        val view = LocalView.current
        // Above the navigation bar, the gesture strip (also where the bars are hidden: the immersive
        // player) and the keyboard, or on the tab bar. Never closer than [EDGE_MIN] to the bottom edge.
        val insets = WindowInsets.navigationBars.union(WindowInsets.ime).union(WindowInsets.mandatorySystemGestures)
        val inset = insets.getBottom(density)
        val bottomPx = with(density) {
            val plain = maxOf(inset + 12.dp.roundToPx(), EDGE_MIN.roundToPx())
            if (host.lift > 0) maxOf(host.lift + 8.dp.roundToPx(), plain) else plain
        }
        val dir = LocalLayoutDirection.current
        // The side insets by physical side (the column below is in window coordinates).
        val left = with(density) { insets.getLeft(this, dir).toDp() }
        val right = with(density) { insets.getRight(this, dir).toDp() }
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
        val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        // Lined up with what rides above the bar (the download pill: its end edge, or its start
        // beside the profile FAB) while it is up, else centred (every other page, the TV); a column
        // that comes or goes moves the notice on the spatial spring (at rest nothing animates).
        val side = host.columnSide
        val colDp = with(density) { host.columnInset.toDp() }
        val leftCol = side == Host.COLUMN_LEFT
        val rightCol = side == Host.COLUMN_RIGHT
        val bias by animateFloatAsState(
            if (leftCol) -1f else if (rightCol) 1f else 0f,
            MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "hudColumn",
        )
        // Clamped: a spatial spring overshoots at both ends, and a padding throws on a negative
        // (TopBarStrip's avatar ring killed the app that way, 2026-12-20).
        val padLeftRaw by animateDpAsState(if (leftCol) colDp else SIDE + left, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "hudLeft")
        val padRightRaw by animateDpAsState(if (rightCol) colDp else SIDE + right, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "hudRight")
        val padLeft = padLeftRaw.coerceAtLeast(0.dp)
        val padRight = padRightRaw.coerceAtLeast(0.dp)
        val align = BiasAbsoluteAlignment(bias, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                // (Top: room for the snackbar's shadow inside the overlay, which clips to its bounds.)
                .absolutePadding(left = padLeft, top = LumoraGlowDefaults.HaloSmall, right = padRight, bottom = with(density) { bottomPx.toDp() }),
            contentAlignment = align,
        ) {
            AnimatedContent(
                targetState = n,
                transitionSpec = {
                    (slideInVertically(spatial) { it } + fadeIn(fadeInSpec))
                        .togetherWith(slideOutVertically(spatial) { it / 2 } + fadeOut(fadeOutSpec))
                        .using(SizeTransform(clip = false))
                },
                contentAlignment = align,
                label = "hud",
            ) { shown ->
                if (shown != null) NoticeBar(shown, host)
            }
        }
        LaunchedEffect(n) {
            if (n == null) {
                delay(REMOVE_AFTER_MS)
                // Not from inside the composition being taken away.
                view.post { host.removeIfIdle() }
                return@LaunchedEffect
            }
            // TalkBack and friends may want notices up longer (as the M3 SnackbarHost does).
            val ms = a11y?.calculateRecommendedTimeoutMillis(n.ms, containsIcons = false, containsText = true, containsControls = n.action != null) ?: n.ms
            delay(ms)
            host.end(n, byAction = false)
        }
    }

    /**
     * The notice: an M3 snackbar in Lumora's always-dark kit, NOT the stock inverse (a near-white
     * slab on the dark pages read as a legacy toast). On the phone it wears the bottom notices' one
     * [Look] (the download pill's too, W6 round 1 critics): the tonal secondaryContainer under
     * onSecondaryContainer, the action in the title's primary, 24dp corners (a full pill at one
     * line), M3's own 6dp snackbar shadow, the words in bodyMedium, a failure's error glyph before
     * them. The TV keeps its look: the highest dark container lifted with the title's primary
     * ([NOTICE_TINT]), the M3E large corner. No stroke (M3's snackbar is a plain fill), no soft halo
     * (around a small slab over a dark page it read as a grey smudge, menus_hud_later, round 4
     * critics). Swiped sideways, it goes.
     */
    @Composable
    private fun NoticeBar(n: Notice, host: Host) {
        val view = LocalView.current
        var dx by remember(n) { mutableFloatStateOf(0f) }
        var width by remember(n) { mutableIntStateOf(1) }
        val action = n.action
        val cs = MaterialTheme.colorScheme
        val shape = if (TV) MaterialTheme.shapes.large else Look.Shape
        val container = if (TV) cs.primary.copy(alpha = NOTICE_TINT).compositeOver(cs.surfaceContainerHighest) else cs.secondaryContainer
        val ink = if (TV) cs.onSurface else cs.onSecondaryContainer
        Snackbar(
            shape = shape,
            containerColor = container,
            contentColor = ink,
            actionContentColor = cs.primary,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .onSizeChanged { width = it.width.coerceAtLeast(1) }
                .semantics { liveRegion = LiveRegionMode.Polite }
                .graphicsLayer {
                    translationX = dx
                    alpha = 1f - (abs(dx) / width).coerceIn(0f, 1f)
                }
                .draggable(
                    state = rememberDraggableState { delta -> dx += delta },
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        if (abs(dx) > width * SWIPE_AWAY || abs(velocity) > SWIPE_VELOCITY) {
                            host.end(n, byAction = false)
                        } else {
                            animate(dx, 0f) { v, _ -> dx = v }
                        }
                    },
                ),
            action = if (action == null) null else {
                {
                    TextButton(
                        onClick = {
                            if (n.ended) return@TextButton
                            Motion.confirm(view)
                            n.onAction?.invoke()
                            host.end(n, byAction = true)
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(action.toString()) }
                }
            },
        ) {
            val words = n.text.toString()
            if (n.error && !TV) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(Look.ErrorGlyph))
                    Spacer(Modifier.width(12.dp))
                    Text(words, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(words, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
