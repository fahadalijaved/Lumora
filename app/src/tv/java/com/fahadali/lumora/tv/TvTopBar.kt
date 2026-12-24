package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.common.Motion

/**
 * The TV's bar (2026-12-22): the phone's floating pill at the top of the screen, its own tab icons over their names, one
 * selection in the title's light that slides between them; the profile at its left (and, with both kinds set up, the way over to
 * IPTV or Stremio), the microphone, Settings and the clock at its right.
 *
 * Up from the top of a page comes here, on the page's own tab; Left / Right move along it; Down goes back into the page.
 * With focus on it the selection is filled and glows; without, it is a quiet tint that says where you are.
 */
internal class TvTopBar(private val act: TvMainActivity, private val onPick: (Int) -> Unit) {

    private class Tab(val id: Int, val cell: LinearLayout, val icon: ImageView, val label: TextView, val rest: Int, val filled: Int)

    private val tabs = ArrayList<Tab>()
    private val pill = Pill()
    private val avatar = ImageView(act).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val profile = FrameLayout(act).apply {
        isFocusable = true
        addView(avatar, FrameLayout.LayoutParams(act.dp(AVATAR_DP), act.dp(AVATAR_DP), Gravity.CENTER))
    }
    private val settings = act.tvIconButton(R.drawable.tv_ic_settings, act.getString(R.string.tv_settings))
    private val voice = act.tvIconButton(R.drawable.tv_ic_voice, act.getString(R.string.tv_voice))

    /** To the other kind: only there when both are set up ([bindSwitch]). */
    private val other = act.tvIconButton(R.drawable.ic_source_iptv, act.getString(R.string.tv_switch_iptv)).apply { isVisible = false }
    private var selected = -1

    /** Focus was parked here by the app while a page loads, not steered here: the bar doesn't light up. */
    var holdClosed = false
        set(value) {
            if (field == value) return
            field = value
            restyle()
        }

    val view: FrameLayout = object : FrameLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply {
        clipChildren = false
        clipToPadding = false
        val left = TvHaloRow(act).apply {
            says = true
            addView(profile, LinearLayout.LayoutParams(act.dp(DISC_DP), act.dp(DISC_DP)))
            addView(other, LinearLayout.LayoutParams(act.dp(DISC_DP), act.dp(DISC_DP)).apply { marginStart = act.dp(10) })
        }
        addView(left, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = act.dp(EDGE_DP) })
        addView(pill, FrameLayout.LayoutParams(-2, act.dp(PILL_H_DP), Gravity.CENTER))
        val clock = TextClock(act).apply {
            textSize = 17f
            typeface = TV_TITLE
            setTextColor(TvColors.TEXT)
            includeFontPadding = false
            // As the player writes it, and always as wide: the mic and the gear moved with the minutes.
            val twelve = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "hm").replace('\u202F', ' ')
            format12Hour = twelve
            gravity = Gravity.END
            minWidth = kotlin.math.ceil(paint.measureText(if (android.text.format.DateFormat.is24HourFormat(act)) "00:00" else "10:00 PM")).toInt()
        }
        val right = TvHaloRow(act).apply {
            says = true
            gravity = Gravity.CENTER_VERTICAL
            addView(voice, LinearLayout.LayoutParams(act.dp(DISC_DP), act.dp(DISC_DP)))
            addView(settings, LinearLayout.LayoutParams(act.dp(DISC_DP), act.dp(DISC_DP)).apply { marginStart = act.dp(10) })
            addView(clock, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(18) })
        }
        addView(right, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = act.dp(EDGE_DP) })
    }

    init {
        tab(TvMainActivity.NAV_HOME, R.string.nav_home, R.drawable.ic_lumora_tab_home, R.drawable.ic_lumora_tab_home_filled)
        tab(TvMainActivity.NAV_LIVE, R.string.tv_live_title, R.drawable.ic_lumora_tab_live, R.drawable.ic_lumora_tab_live_filled)
        tab(TvMainActivity.NAV_MOVIES, R.string.tv_movies, R.drawable.ic_lumora_tab_movie, R.drawable.ic_lumora_tab_movie_filled)
        tab(TvMainActivity.NAV_SERIES, R.string.tv_series, R.drawable.ic_lumora_tab_series, R.drawable.ic_lumora_tab_series_filled)
        tab(TvMainActivity.NAV_LIBRARY, R.string.library, R.drawable.ic_lumora_tab_library, R.drawable.ic_lumora_tab_library_filled)
        tab(TvMainActivity.NAV_SEARCH, R.string.search, R.drawable.ic_lumora_tab_search, R.drawable.ic_lumora_tab_search_filled)
        // Shown once the profile's kinds say so (IPTV, or a Stremio addon with channels).
        itemFor(TvMainActivity.NAV_LIVE)?.isVisible = false
        profile.setOnClickListener { onPick(TvMainActivity.NAV_PROFILE) }
        settings.setOnClickListener { onPick(TvMainActivity.NAV_SETTINGS) }
        voice.setOnClickListener { onPick(TvMainActivity.NAV_VOICE) }
        other.setOnClickListener { onPick(TvMainActivity.NAV_SWITCH) }
        val lights = settings.onFocusChangeListener
        settings.setOnFocusChangeListener { v, has ->
            lights?.onFocusChange(v, has)
            markSettings()
        }
        val inset = act.dp(8).toFloat()
        TvHalo.attach(profile, act.dp(DISC_DP) / 2f - inset, act.dp(18).toFloat(), inset)
        val dress = {
            wearProfile()
        }
        // The remote is on it: a ring in the light around the picture, a full halo, and it grows (8% and a little more light
        // couldn't be told on a real TV: the owner, 2026-12-24).
        profile.setOnFocusChangeListener { _, has ->
            TvHalo.attach(profile, act.dp(DISC_DP) / 2f - if (has) 0f else inset, act.dp(if (has) 24 else 18).toFloat(), if (has) 0f else inset)
            dress()
            val inner = if (has) RING_ROOM else 1f
            avatar.animate().scaleX(inner).scaleY(inner).setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
            profile.animate().scaleX(if (has) PROFILE_LIT else 1f).scaleY(if (has) PROFILE_LIT else 1f).setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
        }
        TvLight.follow(view) {
            dress()
            restyle()
        }
    }

    private fun tab(id: Int, name: Int, rest: Int, filled: Int) {
        val icon = ImageView(act).apply { setImageResource(rest) }
        val label = act.tvText(12.5f, TvColors.TEXT2).apply {
            typeface = TV_TITLE
            setText(name)
        }
        val cell = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            contentDescription = act.getString(name)
            addView(icon, LinearLayout.LayoutParams(act.dp(25), act.dp(25)))
            addView(label, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(3) })
            setOnFocusChangeListener { _, _ -> restyle() }
            setOnClickListener { onPick(id) }
        }
        tabs += Tab(id, cell, icon, label, rest, filled)
        pill.addView(cell, LinearLayout.LayoutParams(act.dp(TAB_W_DP), -1))
    }

    fun itemFor(id: Int): View? = when (id) {
        TvMainActivity.NAV_PROFILE -> profile
        TvMainActivity.NAV_SETTINGS -> settings
        TvMainActivity.NAV_VOICE -> voice
        TvMainActivity.NAV_SWITCH -> other
        else -> tabs.firstOrNull { it.id == id }?.cell
    }

    /** Movies, Series and Live come and go with the profile's kinds. */
    fun shows(id: Int): Boolean = itemFor(id)?.isVisible != false

    fun setSelected(id: Int) {
        selected = id
        restyle()
    }

    /** Down on a tab that isn't the page's: it goes there, as OK does. False: it is (or not a page at all). */
    fun opensFocused(): Boolean {
        val id = tabs.firstOrNull { it.cell.isFocused }?.id ?: if (settings.isFocused) TvMainActivity.NAV_SETTINGS else return false
        if (id == selected) return false
        onPick(id)
        return true
    }

    fun contains(v: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === view) return true
            p = p.parent as? View
        }
        return false
    }

    /** Left / Right along the bar ([step] -1 / 1): the profile, the switch, the tabs, the mic, Settings. At an end: nothing. */
    fun move(step: Int) {
        val all = listOf<View>(profile, other) + tabs.map { it.cell } + voice + settings
        val seen = all.filter { it.isVisible }
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val at = seen.indexOfFirst { it.isFocused }.takeIf { it >= 0 } ?: return
        seen.getOrNull(at + if (rtl) -step else step)?.requestFocus()
    }

    /** Every item drawn from its real state. */
    fun restyle() {
        val focused = tabs.firstOrNull { it.cell.isFocused }
        val lit = focused != null && !holdClosed
        // On the profile or Settings the selection stays on the page's tab; on Settings' page there is none.
        val at = (if (lit) focused else null) ?: tabs.firstOrNull { it.id == selected }
        tabs.forEach { t ->
            val here = t === at
            t.icon.setImageResource(if (here) t.filled else t.rest)
            val ink = when {
                here && lit -> TvLight.onAccent
                here -> TvColors.TEXT
                else -> TvColors.TEXT2
            }
            t.icon.imageTintList = ColorStateList.valueOf(ink)
            t.label.setTextColor(ink)
        }
        pill.own = tabs.firstOrNull { it.id == selected }?.cell?.takeIf { lit && it !== at?.cell }
        pill.show(at?.cell, lit)
        markSettings()
        if (settings.isFocused || selected != TvMainActivity.NAV_SETTINGS) settings.alpha = 1f
    }

    /** Its page is up: Settings wears the tint a chosen tab does. */
    private fun markSettings() {
        if (settings.isFocused) return
        val here = selected == TvMainActivity.NAV_SETTINGS
        (settings.background as? GradientDrawable)?.setColor(if (here) ColorUtils.setAlphaComponent(TvLight.accent, 0x73) else TvColors.CHIP)
    }

    /** Whose picture it is. */
    private var who: PlaylistEntity? = null

    fun bindProfile(p: PlaylistEntity?) {
        profile.contentDescription = p?.name
        who = p
        wearProfile()
    }

    /** In the page's light, as everything on it, or always in its own (Settings, Look: "Profile picture follows the page"); all of it with the remote on it. */
    private fun wearProfile() {
        val follows = com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(act) && com.fahadali.lumora.ui.lumen.LumoraPrefs.profileFollows(act)
        val p = who
        val own = if (follows || p == null) null else com.fahadali.lumora.ui.main.ProfileLight.halo(act.app.stremioProfiles.look(p.id, p.name))
        TvHalo.light(profile, if (profile.isFocused) 1f else 0.4f, own)
        profile.background = if (!profile.isFocused) null else GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(TvLight.deep)
            setStroke(act.dp(3), own ?: TvLight.accent)
        }
        act.avatarFor(p, avatar, if (follows) TvLight.accent else null)
    }

    /** The way over to the other kind; null: only one kind is set up, no switch. */
    fun bindSwitch(toIptv: Boolean?) {
        other.isVisible = toIptv != null
        if (toIptv == null) return
        other.setImageResource(if (toIptv) R.drawable.ic_source_iptv else R.drawable.ic_source_stremio)
        other.contentDescription = act.getString(if (toIptv) R.string.tv_switch_iptv else R.string.tv_switch_stremio)
    }

    fun bindKinds(movies: Boolean, series: Boolean, live: Boolean) {
        itemFor(TvMainActivity.NAV_MOVIES)?.isVisible = movies
        itemFor(TvMainActivity.NAV_SERIES)?.isVisible = series
        itemFor(TvMainActivity.NAV_LIVE)?.isVisible = live
        view.post { restyle() }
    }

    /** The floating pill: its body, the selection under the tabs, and the selection's glow. */
    private inner class Pill : LinearLayout(act) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val halo = Paint()
        private val rect = RectF()
        private val dst = RectF()
        private val body = GradientDrawable()
        private var target: View? = null
        private var on = false

        /** The tab of the page behind, while the focus is on another one: still marked. */
        var own: View? = null

        /** Where the selection is: its left edge and width (px), how lit it is, and how much of it there is. */
        private var selX = 0f
        private var selW = 0f
        private var lit = 0f
        private var here = 0f
        private var anim: ValueAnimator? = null

        init {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = body
            // A tab appearing or going moves the others: the selection goes with its tab.
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> settle(animate = false) }
        }

        fun show(cell: View?, lit: Boolean) {
            body.cornerRadius = dp(PILL_H_DP) / 2f
            body.setColor(ColorUtils.setAlphaComponent(ColorUtils.blendARGB(TvLight.deep, 0xFFFFFFFF.toInt(), 0.10f), 0xE6))
            body.setStroke(dp(1), 0x24FFFFFF)
            val moved = cell !== target || lit != on
            target = cell
            on = lit
            if (moved) settle(animate = isLaidOut && here > 0f) else invalidate()
        }

        private fun settle(animate: Boolean) {
            val t = target
            val toHere = if (t != null && t.isVisible) 1f else 0f
            val toLit = if (on) 1f else 0f
            val toX = t?.left?.toFloat() ?: selX
            val toW = t?.width?.toFloat() ?: selW
            if (!animate && anim?.isRunning == true && toX == selX) return
            anim?.cancel()
            if (!animate) {
                selX = toX; selW = toW; lit = toLit; here = toHere
                invalidate()
                return
            }
            val fx = selX; val fw = selW; val fl = lit; val fh = here
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260
                interpolator = Motion.EMPHASIZED
                addUpdateListener {
                    val f = it.animatedFraction
                    val e = it.animatedValue as Float
                    selX = fx + (toX - fx) * e
                    selW = fw + (toW - fw) * e
                    lit = fl + (toLit - fl) * f
                    here = fh + (toHere - fh) * f
                    invalidate()
                }
                start()
            }
        }

        override fun dispatchDraw(canvas: Canvas) {
            own?.takeIf { it.isVisible }?.let { o ->
                rect.set(o.left.toFloat(), paddingTop.toFloat(), o.right.toFloat(), (height - paddingBottom).toFloat())
                paint.reset()
                paint.isAntiAlias = true
                paint.color = ColorUtils.setAlphaComponent(TvLight.accent, 0x3A)
                canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
            }
            if (here > 0f && selW > 0f) {
                val top = paddingTop.toFloat()
                val bottom = (height - paddingBottom).toFloat()
                val r = (bottom - top) / 2f
                if (lit > 0f && com.fahadali.lumora.ui.lumen.LumoraPrefs.glow(context)) {
                    canvas.save()
                    canvas.translate(selX, top)
                    com.fahadali.lumora.ui.m3e.components.drawLumoraHalo(canvas, selW, bottom - top, r, dp(18).toFloat(), TvLight.glow, lit * here, halo, dst)
                    canvas.restore()
                }
                rect.set(selX, top, selX + selW, bottom)
                paint.reset()
                paint.isAntiAlias = true
                paint.color = ColorUtils.blendARGB(ColorUtils.setAlphaComponent(TvLight.accent, 0x52), TvLight.accent, lit)
                paint.alpha = (paint.alpha * here).toInt()
                canvas.drawRoundRect(rect, r, r, paint)
            }
            super.dispatchDraw(canvas)
        }
    }

    companion object {
        /** The bar's own height with the room around it: a page's content starts below. */
        const val HEIGHT_DP = 92
        private const val PILL_H_DP = 66
        private const val TAB_W_DP = 74
        private const val DISC_DP = 48
        /** The profile with the remote on it: how much it grows, and its picture inside the ring. */
        private const val PROFILE_LIT = 1.28f
        private const val RING_ROOM = 0.82f
        private const val AVATAR_DP = 44
        private const val EDGE_DP = 44
    }
}
