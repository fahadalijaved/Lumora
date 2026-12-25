package com.fahadali.lumora.ui.main

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.HeroBand
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.TopBarEnd
import com.fahadali.lumora.ui.m3e.components.TopBarItem
import com.fahadali.lumora.ui.m3e.components.TopBarStart
import com.fahadali.lumora.ui.m3e.components.TopBarState

/**
 * The shell's top strip (W2-SHELL, docs/M3E_MIGRATION.md "Shell"): the M3E floating toolbar of
 * [TopBarStrip][com.fahadali.lumora.ui.m3e.components.TopBarEnd] rendered from the activity's
 * [ShellTopBarModel], in two small Compose hosts inside [host] (activity_main's `shell_top_strip`,
 * a plain FrameLayout: the middle of the row lets touches through to the page).
 *
 * - Start: the back button on the sub pages (categories, the guide). End: the actions folded into
 *   the profile avatar; a tap on the avatar opens them on the expressive spatial spring, they fold
 *   back after an action, on scroll, or after [AUTO_FOLD_MS]. A long press on the avatar opens Top
 *   bar buttons (ChipEditor).
 * - The strip sits [GAP_DP] under the status bar: [setTopInset] comes from the activity's insets
 *   listener (EdgeToEdge on the content frame); no insets listener on a ComposeView. Its start
 *   padding belongs to LumoraNavigationBar: the rail's width on an expanded screen, else 0.
 * - Scroll: it tucks away up with the bottom bar ([setScrollHidden]) in every "Navigation bar on
 *   scroll" mode, so the page's protection rises to the status bar with it. It used to stay (shrunk)
 *   in the compact modes: on the cover screen the avatar then sat alone in an empty band ~230 px
 *   tall over a hard-cut poster row, while the rail (where the compact modes are "Hide") tucked it
 *   away: two behaviours (round 4 critics). Pure View translation: no relayout.
 * - The status bar's protection (TopProtectionView, the one top treatment): [onTopBand] hears
 *   where the strip's band ends (the status bar's bottom while the strip is empty or tucked away)
 *   and how far content is under the top (a hero page's art gone under the strip, [setHeroProgress]).
 */
class ShellTopStrip(
    private val host: FrameLayout,
    private val onAction: (Int) -> Unit,
    private val onBack: () -> Unit,
    private val onProfileLongPress: () -> Unit,
    /** A section's page on screen (LUMORA goes with it). */
    pageOf: (Int) -> View? = { null },
) {
    private val context = host.context

    /** LUMORA on the strip's line, staying while the page scrolls; the strip's buttons still tuck away. */
    val mark = ShellMark(host, pageOf)

    fun showMark(section: Int, insetPx: Int, scale: Float) {
        mark.show(section, insetPx, scale)
        applyBand()
    }
    private val density = context.resources.displayMetrics.density

    /** What the composables read. */
    val bar = TopBarState()

    /** Where each button is, in its ComposeView's pixels (keyed like [TopBarItem.key]). */
    private val rects = HashMap<Int, Rect>()

    private val start = compose(end = false)
    private val end = compose(end = true)

    private fun compose(end: Boolean) = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            LumoraTheme {
                if (end) {
                    // An IPTV initial sits on the page's scheme, not the palette's indigo by id
                    // (ShellProfileTint). Read here, where the scheme is; only a change re-tints.
                    // Dark in both themes, as MainActivity.letterTint makes the initial's ink for it
                    // (a light scheme's pale container under that pale ink was a blank avatar).
                    val container = com.fahadali.lumora.ui.m3e.darkContainer(MaterialTheme.colorScheme.primaryContainer).toArgb()
                    SideEffect { setLetterContainer(container) }
                    TopBarEnd(bar, ::clicked, ::longClicked, ::placed)
                } else TopBarStart(bar, ::clicked, ::placed)
            }
        }
    }

    /** The scheme's container under an IPTV playlist's initial (null until the end side has composed). */
    private var letterContainer: Int? = null

    private fun setLetterContainer(argb: Int) {
        if (letterContainer == argb) return
        letterContainer = argb
        val a = bar.anchor ?: return
        if (!a.avatar || !ShellProfileTint.isLetter(a.drawable)) return
        val tinted = anchorItem(a.drawable!!)
        if (modelAnchor === a) modelAnchor = tinted
        if (lastAnchor === a) lastAnchor = tinted
        bar.anchor = tinted
    }

    /** The profile's avatar: its picture over its own colour, an initial over the page's scheme. */
    private fun anchorItem(picture: Drawable): TopBarItem = TopBarItem(
        R.id.action_profile, model.profileTitle, null, picture, avatar = true,
        tint = ShellProfileTint.resolve(picture, model.profileTint, letterContainer),
    )

    init {
        host.clipChildren = false
        host.clipToPadding = false
        val side = dp(SIDE_DP)
        host.addView(start, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { marginStart = side })
        host.addView(end, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { marginEnd = side })
        listOf(start, end).forEach { v -> v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyBand() } }
        // Pages find the strip through its host (Search keeps the profile on its idle page).
        host.setTag(R.id.shell_top_strip, this)
    }

    private fun dp(v: Int) = (v * density).toInt()

    // ── The model ──

    /** What the strip shows now. */
    var model: ShellTopBar = ShellTopBar()
        private set

    private var builtKeys: List<Int>? = null

    /** Renders [m] (MainActivity's ShellTopBarModel). The strip starts folded whenever its buttons change. */
    fun render(m: ShellTopBar) {
        model = m
        bar.nav = if (m.back) TopBarItem(KEY_NAV, context.getString(R.string.back), LumoraIcons.back, null) else null
        val items = m.actions.map { TopBarItem(it.id, it.title, it.icon, null) }
        // Only a real picture (a profile's AvatarDrawable or photo) is drawn as the avatar's face; the
        // placeholder (no playlist yet, a photo that failed to decode) is the Person symbol on a
        // container, like the old FloatingToolbarChips.itemOf, never a bare white silhouette.
        val anchor = m.profile?.let {
            if (isPicture(it)) anchorItem(it)
            else TopBarItem(R.id.action_profile, m.profileTitle, Icons.Rounded.Person, null)
        }
        modelAnchor = anchor
        if (anchor != null) lastAnchor = anchor
        bar.items = items
        bar.vibrant = true
        bar.download = m.download?.coerceIn(0f, 1f)
        syncAnchor()
        applyBand()
    }

    /** The profile avatar the model asks for (null on Search's page: [ShellTopBarRules.showsProfile]). */
    private var modelAnchor: TopBarItem? = null

    /** The last profile avatar the strip showed: Search's idle page keeps it on the strip's line. */
    private var lastAnchor: TopBarItem? = null

    /**
     * The avatar shown: the model's, or over search (where the model has none) the last one, so
     * Search's idle, lowered page keeps the profile at the top end like every other tab (round 2
     * critics: setSearchAvatar had nothing to show, the anchor was null there). It is visible only
     * while [applySearchAvatar] shows the end side; a tap is the profile at once ([clicked]).
     */
    private fun syncAnchor() {
        val anchor = modelAnchor ?: lastAnchor?.takeIf { suppressed }
        val items = bar.items
        val keys = items.map { it.key } + listOfNotNull(anchor?.key) + listOfNotNull(bar.nav?.key)
        bar.anchor = anchor
        bar.foldable = anchor != null && items.isNotEmpty()
        bar.more = if (bar.foldable && !suppressed) {
            TopBarItem(KEY_MORE, context.getString(R.string.more_options), Icons.Rounded.MoreVert, null)
        } else null
        bar.ringKey = R.id.action_downloads
        if (keys != builtKeys) {
            builtKeys = keys
            rects.keys.retainAll(keys.toSet())
            setFolded(true, animate = false)
        }
    }

    /** A profile's own picture (unwrapped first, CLAUDE.md "Drawables / icons"). */
    private fun isPicture(d: Drawable): Boolean = isProfilePicture(d)

    // ── Buttons ──

    private fun placed(key: Int, l: Int, t: Int, r: Int, b: Int) {
        val rect = rects.getOrPut(key) { Rect() }
        rect.set(l, t, r, b)
    }

    /** [key]'s button in window coordinates (null if it isn't laid out), e.g. the profile flight's landing. */
    fun boundsInWindow(key: Int): Rect? {
        val r = rects[key] ?: return null
        if (r.isEmpty) return null
        val v = if (key == KEY_NAV) start else end
        if (!v.isAttachedToWindow) return null
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        return Rect(r).apply { offset(at[0], at[1]) }
    }

    /** The profile avatar's spot in the window (the flight from "Who's watching?" lands there). */
    fun profileBounds(): Rect? = boundsInWindow(R.id.action_profile)

    /** Hides a button (the profile flight's landing spot) or shows it again (it settles in). */
    fun setButtonHidden(key: Int, hidden: Boolean) {
        bar.alphas[key] = if (hidden) 0f else 1f
    }

    private fun clicked(key: Int) {
        when (key) {
            KEY_NAV -> onBack()
            KEY_MORE -> expand()
            else -> {
                collapseSoon(now = true)
                onAction(key)
            }
        }
    }

    private fun longClicked(key: Int) {
        if (key != bar.anchor?.key) return
        Motion.tick(host)
        host.removeCallbacks(autoFold)
        onProfileLongPress()
    }

    /** The end side's width (the search field grows out of it). */
    fun endWidth(): Int = end.width

    // ── Folding into the profile ──

    private var collapsed = true
    private val autoFold = Runnable { collapseSoon(now = true) }

    /** The actions are out (ShellScreenTest). */
    val isOpen: Boolean get() = !collapsed && bar.foldable

    private fun setFolded(fold: Boolean, animate: Boolean) {
        val target = fold && bar.anchor != null && bar.items.isNotEmpty()
        collapsed = target
        val open = !target
        if (bar.expanded == open && animate) return
        bar.snap = !animate
        bar.expanded = open
        if (!animate) bar.snapToken++
    }

    /** Opens the actions out of the profile (they fold back by themselves after a while). */
    fun expand() {
        if (!collapsed) return
        host.removeCallbacks(autoFold)
        Motion.tick(host)
        setFolded(false, animate = true)
        collapsed = false
        host.postDelayed(autoFold, AUTO_FOLD_MS)
    }

    /** Folds the actions back into the profile (now, or after a while). */
    fun collapseSoon(now: Boolean = false) {
        host.removeCallbacks(autoFold)
        if (collapsed || bar.anchor == null) return
        if (now) {
            setFolded(true, animate = true)
            collapsed = true
        } else host.postDelayed(autoFold, AUTO_FOLD_MS)
    }

    // ── Insets, scroll, band ──

    /** Where the strip sticks: just under the status bar. */
    private var stickTop = 0

    /** The last real status bar (px): a bare re-dispatch never drops the strip under it. */
    private var lastStatusPx = 0

    fun setTopInset(statusPx: Int) {
        // A window over the page (a sheet, a dialog) can re-dispatch bare insets to it: the strip
        // then jumped up into the status bar behind the scrim (round 4 renders: the wordmark and the
        // avatar at y=70 instead of 160 with the playlist sheet, the PIN or a dialog open). The
        // status bar doesn't go away under MainActivity (it is never immersive, and a resize or a
        // fold recreates it), so a zero after a real height keeps the last real one.
        val status = if (statusPx > 0) statusPx.also { lastStatusPx = it } else lastStatusPx
        val top = status + dp(GAP_DP)
        if (top == stickTop && host.paddingTop == top) return
        stickTop = top
        // Keep the start padding: on an expanded screen it is the navigation rail's room
        // (LumoraNavigationBar), so the back button never sits on the rail.
        host.setPaddingRelative(host.paddingStart, top, host.paddingEnd, 0)
        applyBand()
    }

    private fun barHeight(): Int = maxOf(start.height, end.height).takeIf { it > 0 } ?: dp(52)

    /** Where the strip's band ends (window px): the protection fills in down to here. */
    val bandBottom: Int get() = stickTop + barHeight() + dp(8)

    private var heroBand = 0f

    /** A hero page whose art has passed under the strip: how far its band is in (0..1). */
    fun setHeroProgress(p: Float) {
        val v = p.coerceIn(0f, 1f)
        if (v == heroBand) return
        heroBand = v
        applyBand()
    }

    /** The band behind the strip's buttons now (0: none; the strip empty, suppressed, or nothing under it). */
    var bandShown = 0f
        private set

    /**
     * The protection's geometry (EdgeToEdge.setTopBand): [bottomPx] where the strip's band ends (the
     * status bar's bottom when the strip is empty or tucked away), [progress] how far content is
     * under the top (a hero page's art gone past the strip: [setHeroProgress]).
     */
    var onTopBand: ((bottomPx: Int, progress: Float) -> Unit)? = null

    private var suppressed = false

    /** Search's idle page has its field lowered under its title: the avatar may stay up there. */
    private var searchAvatar = false
    private val showSearchAvatar = Runnable { applySearchAvatar(animate = true) }

    /**
     * Hidden while search's field owns the top, all but the profile avatar while Search's idle page
     * has lowered the field ([setSearchAvatar]): the avatar stays on the strip's line like on every
     * other tab (round 3 critics: the profile control vanished on Search). [instant]: the field came
     * in with its page, so the avatar never leaves its spot.
     */
    fun setSuppressed(value: Boolean, instant: Boolean = false) {
        if (suppressed == value) return
        suppressed = value
        // Over search the model has no avatar: the last one stands in (Search's lowered page).
        syncAnchor()
        host.animate().cancel()
        host.removeCallbacks(showSearchAvatar)
        host.alpha = 1f
        host.visibility = View.VISIBLE
        start.animate().cancel()
        start.alpha = 1f
        start.visibility = if (value) View.INVISIBLE else View.VISIBLE
        if (value) {
            // Only the avatar over search: the actions folded into it, at once.
            setFolded(true, animate = false)
            end.animate().cancel()
            end.alpha = 0f
            end.visibility = View.INVISIBLE
            // The field grows out of the avatar's spot and lowers first; then the avatar comes back.
            if (searchAvatar) {
                if (instant || searchAvatarInstant) applySearchAvatar(animate = false)
                else host.postDelayed(showSearchAvatar, SEARCH_AVATAR_DELAY_MS)
            }
        } else {
            end.animate().cancel()
            end.alpha = 1f
            end.visibility = View.VISIBLE
        }
        applyBand()
    }

    /**
     * Search's idle page lowered its field under "Find something." ([lowered]): the avatar shows on
     * the strip's line over it; the field rising to its usual place (typing, a mood) takes it away.
     */
    fun setSearchAvatar(lowered: Boolean, instant: Boolean = false) {
        searchAvatarInstant = instant
        if (searchAvatar == lowered) {
            // Already lowered and now settled at once (a restore, the page's first look): no wait.
            if (lowered && instant && suppressed) {
                host.removeCallbacks(showSearchAvatar)
                applySearchAvatar(animate = false)
            }
            return
        }
        searchAvatar = lowered
        host.removeCallbacks(showSearchAvatar)
        if (!suppressed) return
        when {
            !lowered -> applySearchAvatar(animate = !instant)
            // The page came up already lowered (its first look, a restore, back from another tab):
            // nothing grows or lowers, so the avatar is simply there (round 1 critics: Search showed
            // its profile line with no avatar on the strip's line, unlike Library).
            instant -> applySearchAvatar(animate = false)
            else -> host.postDelayed(showSearchAvatar, SEARCH_AVATAR_DELAY_MS)
        }
    }

    /** The last [setSearchAvatar] said the page settled at once (no field animation to wait for). */
    private var searchAvatarInstant = false

    private fun applySearchAvatar(animate: Boolean) {
        if (!suppressed) return
        val show = searchAvatar && bar.anchor != null
        end.animate().cancel()
        if (show) {
            end.visibility = View.VISIBLE
            if (animate) end.animate().alpha(1f).setDuration(Motion.FADE).start() else end.alpha = 1f
        } else if (animate && end.visibility == View.VISIBLE) {
            end.animate().alpha(0f).setDuration(Motion.FADE).withEndAction { if (!searchAvatar) end.visibility = View.INVISIBLE }.start()
        } else {
            end.alpha = 0f
            end.visibility = View.INVISIBLE
        }
    }

    private var hideOffset = 0f

    /**
     * How far the strip has tucked away up right now (0: in place, 1: gone), as Compose state: a
     * page's own top protection follows the strip frame by frame with it (round 3 critics: the
     * strip came back after a scroll while Home's protection still waited to hear of it, so the
     * avatar sat alone on the posters and a row title ran on under the status bar). It only changes
     * while the strip moves: nothing to read at rest.
     */
    var tuckedFraction by mutableFloatStateOf(0f)
        private set
    private var hideAnim: android.animation.ValueAnimator? = null

    private fun applyBand() {
        val there = !suppressed && (bar.anchor != null || bar.items.isNotEmpty() || bar.nav != null)
        val full = (stickTop + barHeight() + dp(8)).toFloat()
        val hide = HeroBand.hideFraction(hideOffset, full)
        if (tuckedFraction != hide) tuckedFraction = hide
        bandShown = if (suppressed) 0f else HeroBand.shown(heroBand, 0f, there)
        // W5-TOPFADE: the protection's progress is the content under the top, strip or no strip
        // (round 3: content keeps its protection while the strip is tucked away, or scrolled rows ran
        // up to y = 0 under the status icons). Its bottom is the strip's band only while the strip has
        // buttons on screen: it rises with the strip's tuck to the status bar's, and sits there when
        // the strip is empty (the profile at the bottom, no actions). Then only the status bar fills
        // in, plus a short fade: never a band where no button is.
        val statusBottom = (stickTop - dp(GAP_DP)).coerceAtLeast(0)
        val named = mark.page != 0 && !suppressed
        mark.place(stickTop, host.paddingStart)
        // LUMORA stays when the buttons go: the fade reaches past its line as long as it is there.
        val strip = if (named) 1f else if (there) 1f - hide else 0f
        val under = if (suppressed) 0f else heroBand
        onTopBand?.invoke(Math.round(statusBottom + (full - statusBottom) * strip), under)
    }

    /**
     * While the page scrolls down (in step with the bottom bar, whether it slides away, shrinks or
     * collapses): slide away up; back when the bar comes back.
     */
    fun setScrollHidden(hidden: Boolean) {
        if (hidden) collapseSoon(now = true)
        val target = if (hidden) -(stickTop + barHeight() + dp(8)).toFloat() else 0f
        if (hideAnim == null && hideOffset == target) return
        hideAnim?.cancel()
        hideAnim = android.animation.ValueAnimator.ofFloat(hideOffset, target).apply {
            duration = if (hidden) 240 else 280
            interpolator = if (hidden) Motion.ACCELERATE else android.view.animation.PathInterpolator(0f, 0f, 0.2f, 1f)
            addUpdateListener {
                hideOffset = it.animatedValue as Float
                host.translationY = hideOffset
                applyBand()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (hideAnim === animation) hideAnim = null
                }
            })
            start()
        }
    }

    companion object {
        /** The activity's strip (null: no shell here, or not made yet). */
        fun of(activity: android.app.Activity): ShellTopStrip? =
            activity.findViewById<View>(R.id.shell_top_strip)?.getTag(R.id.shell_top_strip) as? ShellTopStrip

        /** The search field's grow-and-lower runs first; then the avatar fades back in. */
        private const val SEARCH_AVATAR_DELAY_MS = 360L

        /** The strip's gap under the status bar, and its distance from the screen's sides. */
        const val GAP_DP = 6
        const val SIDE_DP = 16

        private const val AUTO_FOLD_MS = 5000L

        /** The back button's key (not an action). */
        const val KEY_NAV = -2
        private const val KEY_MORE = -3
    }
}

/**
 * A profile's own picture (a profile's AvatarDrawable or photo), unwrapped first (CLAUDE.md
 * "Drawables / icons"); else a placeholder (the Person symbol). The strip and the profile FAB.
 */
internal fun isProfilePicture(d: Drawable): Boolean {
    var raw: Drawable? = d
    while (true) {
        raw = when (val r = raw) {
            is android.graphics.drawable.DrawableWrapper -> r.drawable
            else -> break
        }
    }
    return raw is AvatarDrawable || raw is androidx.core.graphics.drawable.RoundedBitmapDrawable
}
