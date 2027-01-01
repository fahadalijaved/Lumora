package com.fahadali.lumora.tv

import android.text.format.DateUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.data.update.Changes
import com.fahadali.lumora.ui.settings.dayOf
import com.fahadali.lumora.ui.settings.titleOf
import com.fahadali.lumora.ui.settings.UpdateOffer
import com.fahadali.lumora.data.AppLanguage
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.settings.SettingsKeys
import androidx.core.graphics.ColorUtils
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.Lang
import com.fahadali.lumora.data.Settings
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.settings.Notices
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings › Playback › "Addon subtitles automatically" (the phone's key; the TV player reads it). */
private const val KEY_SUBTITLES_AUTO = "subtitles_auto"

/**
 * Settings, TV style (two panes since 2026-12-23): what they are about at the left, its rows at the right as soon as the focus
 * rests there; Right or OK goes over to them, Left and Back come back. A row says what it is set to; OK changes it, or opens a
 * TV menu to pick from. Only what the TV app follows is here: a switch that does nothing is worse than none.
 */
class TvSettingsPage(private val act: TvMainActivity) : TvPage {
    private class Section(val key: String, val title: Int, val icon: Int, val fill: () -> Unit)

    private val menu = TvHaloRow(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(14), act.dp(10), act.dp(14), act.dp(40))
    }
    private val menuScroll = Roomy(menu)
    private val column = TvHaloRow(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(14), act.dp(10), act.dp(14), act.dp(60))
    }
    private val scroll = Roomy(column)

    /** A list that keeps the next row in view, and shows itself from the top for its first. */
    private inner class Roomy(private val list: LinearLayout) : ScrollView(act) {
        init {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            clipChildren = false
            addView(list)
        }

        override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect): Int {
            val first = (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.isFocusable }
            if (first == null || first.height == 0) return 0
            if (rect.top in first.top..first.bottom) return -scrollY
            val room = act.dp(FOCUS_ROOM_DP)
            val by = super.computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect(rect.left, rect.top - room, rect.right, rect.bottom + room))
            if (by == 0) return 0
            // Whole rows at the top, never one cut through its letters: on to the gap over the next one (or back to the one before).
            val to = scrollY + by
            val gap = act.dp(4)
            val cut = (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.top - gap < to && it.bottom > to } ?: return by
            val end = (list.height - height).coerceAtLeast(0)
            return (if (by > 0) cut.bottom + gap else cut.top - gap).coerceIn(0, end) - scrollY
        }
    }

    /** Rows scrolled up end under the bar: this clips them, the lists themselves don't (their rows' glow). */
    override val view = FrameLayout(act).apply {
        val left = act.dp(TvMainActivity.CONTENT_START - 14)
        addView(act.tvText(30f).apply { text = act.getString(R.string.tv_settings); typeface = TV_TITLE }, FrameLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(TvMainActivity.PAGE_LIFT + 8); marginStart = left + act.dp(14) })
        addView(FrameLayout(act).apply { addView(menuScroll) }, FrameLayout.LayoutParams(act.dp(MENU_DP), -1).apply { topMargin = act.dp(TvMainActivity.PAGE_LIFT + 58); marginStart = left })
        addView(FrameLayout(act).apply { addView(scroll) }, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(TvMainActivity.PAGE_LIFT); marginStart = left + act.dp(MENU_DP + 16); marginEnd = act.dp(34) })
    }
    private val prefs get() = act.app.settings.prefs
    private var update: com.fahadali.lumora.ui.settings.UpdateUi = com.fahadali.lumora.ui.settings.UpdateUi.Idle

    private var sections: List<Section> = emptyList()
    private var at = 0

    init {
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(act.active, act.playlistsFlow, act.refreshing, UpdateOffer.state(act)) { a, list, busy, up ->
                    // A download tells how far it is many times a second: the row only says that it is on its way.
                    update = up
                    listOf(a, list, busy, TvUpdates.line(act, up))
                }.distinctUntilChanged().collect { refresh() }
            }
        }
    }

    // ── Focus ──

    private var keep: String? = null

    /** The row in focus last; null once the focus is among the sections. */
    private var last: String? = null

    /** Holds the focus while the rows are made again: without it Android gives it to the first section, which then opens. */
    private val park = View(act).apply { defaultFocusHighlightEnabled = false }.also { view.addView(it, FrameLayout.LayoutParams(1, 1)) }

    private companion object {
        const val MENU_DP = 278
        const val REST_MS = 110L
        /** The row that had the app made again ([relook]), and its section. */
        var cameFrom: Pair<String, String>? = null
    }

    private fun rows() = (0 until column.childCount).map { column.getChildAt(it) }.filter { it.isFocusable }
    private fun cells() = (0 until menu.childCount).map { menu.getChildAt(it) }

    /** The row that had the focus before the list was made again. */
    private fun focusKept(): Boolean {
        val row = rows().firstOrNull { it.tag == keep } ?: return false
        if (!row.requestFocus()) return false
        keep = null
        // The rows aren't laid out yet: into view once they are.
        row.doOnLayout { it.post { if (row.isFocused) row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height), true) } }
        return true
    }

    override fun focusDefault(): Boolean = (keep != null && focusKept()) || cells().getOrNull(at)?.requestFocus() == true

    override fun onArrow(arrow: TvShellKeys.Arrow): Boolean {
        val f = view.findFocus() ?: return false
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val into = if (rtl) TvShellKeys.Arrow.LEFT else TvShellKeys.Arrow.RIGHT
        val list = if (f.parent === menu) cells() else rows()
        val i = list.indexOf(f)
        when (arrow) {
            TvShellKeys.Arrow.UP -> if (i > 0) list[i - 1].requestFocus() else act.openRail()
            TvShellKeys.Arrow.DOWN -> list.getOrNull(i + 1)?.requestFocus()
            into -> if (f.parent === menu) enter()
            else -> if (f.parent !== menu) cells().getOrNull(at)?.requestFocus()
        }
        return true
    }

    override fun onBack(): Boolean {
        val f = view.findFocus() ?: return false
        return f.parent === column && cells().getOrNull(at)?.requestFocus() == true
    }

    /** Over to the rows of the section in focus. */
    private fun enter() {
        view.removeCallbacks(open)
        if (shown != sections.getOrNull(at)?.key) show()
        rows().firstOrNull()?.requestFocus()
    }

    private var shown: String? = null
    private val open = Runnable { show() }

    /** The rows of section [at]. */
    private fun show() {
        val s = sections.getOrNull(at) ?: return
        val same = shown == s.key
        shown = s.key
        // By its name: the list may have another row before it now. Kept until it is really back (a panel over the page
        // blocks the focus until it has closed).
        val had = column.findFocus() != null
        (column.findFocus()?.tag as? String)?.let { keep = it }
        if (!had && same && act.overlayOpen) last?.let { keep = it }
        if (had) {
            park.isFocusable = true
            park.requestFocus()
        }
        column.removeAllViews()
        s.fill()
        if (!same) scroll.scrollTo(0, 0)
        if (keep != null && focusKept()) act.wantsPageFocus = false
        // Its row is gone (a playlist removed): the first one, else its section.
        else if (had && rows().firstOrNull()?.requestFocus() != true) cells().getOrNull(at)?.requestFocus()
        park.isFocusable = false
    }

    private fun refresh() {
        val active = act.active.value
        val now = sections(active)
        if (now.map { it.key } != sections.map { it.key }) {
            val key = sections.getOrNull(at)?.key
            val had = menu.findFocus() != null
            sections = now
            at = now.indexOfFirst { it.key == key }.coerceAtLeast(0)
            writeMenu()
            if (had) cells().getOrNull(at)?.requestFocus()
        } else sections = now
        cameFrom?.let { (section, row) ->
            cameFrom = null
            at = sections.indexOfFirst { it.key == section }.coerceAtLeast(0)
            keep = row
        }
        dressMenu()
        show()
    }

    private fun writeMenu() {
        menu.removeAllViews()
        sections.forEachIndexed { i, s ->
            val cell = act.tvText(17f).apply {
                setText(s.title)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(act.dp(18), 0, act.dp(18), 0)
                val d = androidx.core.content.ContextCompat.getDrawable(act, s.icon)?.mutate()?.apply { setBounds(0, 0, act.dp(22), act.dp(22)) }
                setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = act.dp(16)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            }
            TvFocus.row(cell, 24f, { if (i == at) ColorUtils.setAlphaComponent(TvLight.accent, 0x52) else 0 }) { has ->
                cell.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (has) TvColors.ON_FOCUS else TvColors.TEXT)
                if (has) last = null
                if (has && at != i) {
                    at = i
                    dressMenu()
                    view.removeCallbacks(open)
                    view.postDelayed(open, REST_MS)
                }
            }
            cell.setOnClickListener { at = i; enter() }
            menu.addView(cell, LinearLayout.LayoutParams(-1, act.dp(48)).apply { bottomMargin = act.dp(4) })
        }
    }

    private fun dressMenu() = cells().forEachIndexed { i, c ->
        (c as? android.widget.TextView)?.typeface = if (i == at) TV_BOLD else android.graphics.Typeface.DEFAULT
        if (!c.isFocused) (c.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (i == at) ColorUtils.setAlphaComponent(TvLight.accent, 0x52) else 0)
    }

    /** The whole app again in its new look, and back on the row that changed it. */
    private fun relook(row: Int) {
        cameFrom = (shown ?: "look") to act.getString(row)
        act.relook()
    }

    override fun onShown() {
        act.backdrop.show(null)
        act.light(null, null, null)
        if (sections.isNotEmpty()) refresh()
    }

    // ── Rows ──

    private fun header(title: String) {
        column.addView(act.tvText(14f, TvColors.TEXT3, bold = true).apply { text = title },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(if (column.childCount == 0) 8 else 22); bottomMargin = act.dp(10); marginStart = act.dp(10) })
    }

    /** [on]: it is a switch, and says so at its end. */
    private fun row(title: String, value: String? = null, icon: Int? = null, on: Boolean? = null, onClick: () -> Unit): TextView {
        val t = act.tvText(17f, TvColors.TEXT, bold = true)
        t.text = title
        val v = act.tvText(13.5f, TvColors.TEXT2, lines = 2)
        v.text = value.orEmpty()
        v.isVisible = !value.isNullOrBlank()
        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(t, LinearLayout.LayoutParams(-1, -2))
            addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(4) })
        }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(22), act.dp(12), act.dp(22), act.dp(12))
            minimumHeight = act.dp(62)
            if (icon != null) addView(ImageView(act).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            }, LinearLayout.LayoutParams(act.dp(24), act.dp(24)).apply { marginEnd = act.dp(18) })
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val mark = on?.let { TvSwitchMark(act, it) }?.also { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(16) }) }
        if (on != null) androidx.core.view.ViewCompat.setStateDescription(row, act.getString(if (on) R.string.tv_on else R.string.tv_off))
        TvFocus.row(row, 22f) { has -> if (has) last = title; mark?.lit = has }
        row.tag = title
        row.setOnClickListener { onClick() }
        column.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        return v
    }

    /** The lines that follow an import, in place: making the rows again would take the focus along. */
    private val following = ArrayList<kotlinx.coroutines.Job>()

    /** On or off: OK flips it. [words]: what it does. */
    private fun flip(key: SettingsKeys.Bool, title: Int, words: Int?, icon: Int) {
        val on = prefs.getBoolean(key.key, key.default)
        row(act.getString(title), words?.let(act::getString), icon, on) {
            prefs.edit().putBoolean(key.key, !on).apply()
            refresh()
        }
    }

    /** One of a list, from a TV menu. */
    private fun oneOf(key: SettingsKeys.Str, title: Int, icon: Int) {
        val names = act.resources.getStringArray(key.entries)
        val values = act.resources.getStringArray(key.values)
        val now = prefs.getString(key.key, key.default)
        row(act.getString(title), names.getOrNull(values.indexOf(now)), icon) {
            TvMenu.show(act, act.getString(title), null, names.mapIndexed { i, n ->
                TvMenu.Item(n, if (values[i] == now) R.drawable.tv_ic_check else null) { prefs.edit().putString(key.key, values[i]).apply(); refresh() }
            }, focus = values.indexOf(now).coerceAtLeast(0))
        }
    }

    // ── The sections ──

    private fun sections(active: PlaylistEntity?): List<Section> = buildList {
        add(Section("profile", R.string.tv_set_profile, R.drawable.tv_ic_profile, ::profile))
        add(Section("look", R.string.pref_cat_appearance, R.drawable.tv_ic_palette, ::look))
        add(Section("home", R.string.tv_set_home, R.drawable.ic_lumora_tab_home, ::home))
        if (active?.isStremio == true) add(Section("stremio", R.string.tv_section_stremio, R.drawable.ic_source_stremio, ::stremio))
        add(Section("iptv", R.string.tv_section_iptv, R.drawable.ic_source_iptv, ::iptv))
        if (active?.isStremio == true) add(Section("sources", R.string.tv_set_sources, R.drawable.tv_ic_sources, ::sources))
        add(Section("playback", R.string.pref_cat_playback, R.drawable.tv_ic_play, ::playback))
        add(Section("subs", R.string.tv_r3pnl_audio_subs, R.drawable.tv_ic_subtitles, ::subtitles))
        add(Section("voice", R.string.tv_set_voice, R.drawable.tv_ic_voice, ::voice))
        add(Section("about", R.string.tv_set_about, R.drawable.tv_ic_info, ::about))
    }

    private fun profile() {
        row(act.getString(R.string.tv_switch_profile), act.active.value?.name, R.drawable.tv_ic_profile) { act.showProfiles() }
        act.active.value?.let { p -> row(act.getString(R.string.tv_avatar), act.getString(R.string.tv_avatar_line), R.drawable.tv_ic_palette) { act.editPicture(p) } }
        act.active.value?.let { p -> row(act.getString(R.string.tv_set_edit_profile), act.getString(R.string.tv_set_edit_profile_line), R.drawable.tv_ic_edit) { act.editProfile(p) } }
        val phones = act.app.sync.peers.all().filterNot { it.tv }
        row(act.getString(R.string.devices), phones.joinToString(", ") { it.name }.ifEmpty { act.getString(R.string.devices_line) }, R.drawable.tv_ic_swap) { TvPhones.open(act) { refresh() } }
        val ask = prefs.getBoolean(KEY_TV_ASK_PROFILE, true)
        row(act.getString(R.string.tv_r1_pages_ask_profile), act.getString(if (ask) R.string.tv_r1_pages_ask_profile_on else R.string.tv_r1_pages_ask_profile_off), R.drawable.tv_ic_profiles, ask) {
            prefs.edit().putBoolean(KEY_TV_ASK_PROFILE, !ask).apply()
            refresh()
        }
        val hide = act.app.settings.hideAdult
        row(act.getString(R.string.tv_hide_adult), null, R.drawable.tv_ic_lock, hide) {
            prefs.edit().putBoolean(Settings.KEY_HIDE_ADULT, !hide).apply()
            refresh()
        }
    }

    private fun look() {
        val black = ThemePrefs.pureBlack
        row(act.getString(R.string.appearance_pure_black), act.getString(if (black) R.string.tv_pure_black_on else R.string.tv_pure_black_off), R.drawable.tv_ic_brightness, black) {
            ThemePrefs.setPureBlack(act, !black)
            relook(R.string.appearance_pure_black)
        }
        row(act.getString(R.string.app_colour), act.getString(AppColour.choice.label), R.drawable.tv_ic_palette) {
            TvMenu.show(act, act.getString(R.string.app_colour), null, AppColour.Choice.entries.map { c ->
                TvMenu.Item(act.getString(c.label), if (c == AppColour.choice) R.drawable.tv_ic_check else null) {
                    if (c != AppColour.choice) {
                        AppColour.set(act, c)
                        relook(R.string.app_colour)
                    }
                }
            }, focus = AppColour.Choice.entries.indexOf(AppColour.choice))
        }
        val art = LumoraPrefs.livingArt(act)
        row(act.getString(R.string.lumora_pref_living_art), act.getString(R.string.lumora_pref_living_art_summary), R.drawable.tv_ic_movies, art) {
            prefs.edit().putBoolean(LumoraPrefs.KEY_LIVING_ART, !art).apply()
            relook(R.string.lumora_pref_living_art)
        }
        val glow = LumoraPrefs.glow(act)
        row(act.getString(R.string.appearance_glow), null, R.drawable.tv_ic_brightness, glow) {
            LumoraPrefs.setGlow(act, !glow)
            relook(R.string.appearance_glow)
        }
        val follows = LumoraPrefs.profileFollows(act)
        row(act.getString(R.string.profile_follows), act.getString(R.string.profile_follows_summary), R.drawable.tv_ic_profile, follows) {
            prefs.edit().putBoolean(LumoraPrefs.KEY_PROFILE_FOLLOWS, !follows).apply()
            relook(R.string.profile_follows)
        }
        val sounds = TvSound.on(act)
        row(act.getString(R.string.tv_sounds), act.getString(R.string.tv_sounds_summary), R.drawable.tv_ic_volume, sounds) {
            TvSound.set(act, !sounds)
            refresh()
        }
        val rest = TvRest.on(act)
        row(act.getString(R.string.tv_rest), act.getString(R.string.tv_rest_summary), R.drawable.tv_ic_night, rest) {
            TvRest.set(act, !rest)
            refresh()
        }
        val trailers = LumoraPrefs.trailers(act)
        row(act.getString(R.string.lumora_pref_trailers), null, R.drawable.tv_ic_video, trailers) {
            prefs.edit().putString(LumoraPrefs.KEY_TRAILERS, if (trailers) LumoraPrefs.TRAILERS_NEVER else LumoraPrefs.TRAILERS_WIFI).apply()
            relook(R.string.lumora_pref_trailers)
        }
        val glow = LumoraPrefs.glow(act)
        row(act.getString(R.string.appearance_glow), null, R.drawable.tv_ic_night, glow) {
            LumoraPrefs.setGlow(act, !glow)
            relook(R.string.appearance_glow)
        }
        val language = AppLanguage.current()
        row(act.getString(R.string.tv_set_language), language?.name ?: act.getString(R.string.tv_set_language_tv), R.drawable.tv_ic_language) {
            TvMenu.show(act, act.getString(R.string.tv_set_language), null, listOf(TvMenu.Item(act.getString(R.string.tv_set_language_tv), if (language == null) R.drawable.tv_ic_check else null) { speak(null) }) +
                AppLanguage.ALL.map { l -> TvMenu.Item(l.name, if (l == language) R.drawable.tv_ic_check else null) { speak(l) } }, focus = AppLanguage.ALL.indexOf(language) + 1)
        }
    }

    /** Android makes the app again in it; Settings comes back. */
    private fun speak(l: AppLanguage.Language?) {
        act.keepSettings()
        AppLanguage.set(l)
    }

    private fun home() {
        val p = act.active.value ?: return
        if (p.isStremio) row(act.getString(R.string.services), TvServices.summary(act, p.id), R.drawable.tv_ic_video) { TvServices.show(act, p.id) { refresh() } }
        row(act.getString(R.string.tv_set_rows), act.getString(R.string.tv_set_rows_line), R.drawable.tv_ic_list) { TvHomeRows.show(act, p, null, R.string.tv_set_rows) }
        if (act.shows(TvMainActivity.NAV_MOVIES)) row(act.getString(R.string.tv_set_rows_movies), act.getString(R.string.tv_set_rows_line), R.drawable.ic_lumora_tab_movie) { TvHomeRows.show(act, p, Kind.MOVIE, R.string.tv_set_rows_movies) }
        if (act.shows(TvMainActivity.NAV_SERIES)) row(act.getString(R.string.tv_set_rows_series), act.getString(R.string.tv_set_rows_line), R.drawable.ic_lumora_tab_series) { TvHomeRows.show(act, p, Kind.SERIES, R.string.tv_set_rows_series) }
        flip(SettingsKeys.TONIGHT, R.string.lumora_pref_tonight, null, R.drawable.tv_ic_night)
    }

    private fun iptv() {
        following.forEach { it.cancel() }
        following.clear()
        val busy = act.refreshing.value
        act.playlistsFlow.value.filterNot { it.isStremio }.forEach { p ->
            val status = when {
                p.id in busy -> act.getString(R.string.updating)
                p.updatedAt == 0L -> act.getString(R.string.tv_never_updated)
                else -> act.getString(R.string.tv_items_updated, p.channelCount, DateUtils.getRelativeTimeSpanString(p.updatedAt))
            }
            val line = row(p.name, status, R.drawable.ic_source_iptv) { act.dialogs.showActions(p) { act.enter(p) } }
            if (p.id in busy) following += act.lifecycleScope.launch {
                com.fahadali.lumora.data.ImportProgress.of(p.id).collect { step ->
                    line.text = step?.let { com.fahadali.lumora.data.ImportProgress.line(act, it) } ?: status
                }
            }
        }
        row(act.getString(R.string.tv_add_playlist), act.getString(R.string.tv_add_iptv_hint), R.drawable.tv_ic_add) { act.dialogs.showAddChooser() }
        act.playlistsFlow.value.firstOrNull { it.id == act.active.value?.id && !it.isStremio }?.let { p ->
            row(act.getString(R.string.tv_iptv_groups), act.getString(R.string.tv_iptv_groups_line), R.drawable.tv_ic_list) { TvGroups.open(act, p) }
        }
        flip(SettingsKeys.TV_START_LAST, R.string.tv_iptv_start_last, R.string.tv_iptv_start_last_line, R.drawable.tv_ic_live)
        oneOf(SettingsKeys.AUTO_REFRESH_HOURS, R.string.pref_auto_refresh, R.drawable.tv_ic_refresh)
        oneOf(SettingsKeys.LIVE_FORMAT, R.string.pref_live_format, R.drawable.tv_ic_live)
    }

    private fun stremio() {
        val active = act.active.value ?: return
        val st = act.app.stremioFor(active.id)
        row(act.getString(R.string.tv_stremio_account), st.accountEmail ?: act.getString(R.string.tv_not_signed_in), R.drawable.tv_ic_account) {
            if (st.accountEmail == null) {
                TvStremioLink.show(act, active.id, beforeRefresh = { act.nameFromAccount(active.id) }) { refresh() }
            } else TvMenu.show(act, act.getString(R.string.tv_stremio_account), st.accountEmail, listOf(
                TvMenu.Item(act.getString(R.string.tv_sign_out), R.drawable.tv_ic_close) { st.signOut(); refresh() },
            ))
        }
        flip(SettingsKeys.STREMIO_SYNC_PROGRESS, R.string.pref_stremio_sync, R.string.pref_stremio_sync_summary, R.drawable.tv_ic_swap)
        header(act.getString(R.string.tv_addons))
        val addons = st.addons.value
        row(act.getString(R.string.tv_addons), act.getString(R.string.tv_addons_count, addons.size), R.drawable.tv_ic_addons) {
            TvMenu.show(act, act.getString(R.string.tv_addons), null, addons.map { a ->
                TvMenu.Item(a.manifest.name, null) {
                    val name = a.manifest.name
                    val first = com.fahadali.lumora.data.stremio.SourcePrefs.mainAddon(prefs, active.id) == name
                    TvMenu.show(act, name, a.manifestUrl.substringAfter("://").substringBefore('/'), listOfNotNull(
                        // The same as holding OK on its tab among the sources.
                        if (a.manifest.resources.none { it.name == "stream" }) null
                        else TvMenu.Item(act.getString(if (first) R.string.tv_main_addon_clear else R.string.tv_main_addon_make), R.drawable.tv_ic_check) {
                            com.fahadali.lumora.data.stremio.SourcePrefs.setMainAddon(prefs, active.id, if (first) null else name)
                        },
                        TvMenu.Item(act.getString(R.string.tv_remove_addon), R.drawable.tv_ic_close) { st.remove(a); refresh() },
                    ))
                }
            })
        }
        row(act.getString(R.string.tv_explore), act.getString(R.string.tv_explore_summary), R.drawable.tv_ic_grid) { TvAddons.explore(act, active.id) { refresh() } }
        row(act.getString(R.string.tv_install_addon), act.getString(R.string.tv_link_from_phone), R.drawable.tv_ic_add) { TvAddons.link(act, active.id) { refresh() } }
        row(act.getString(R.string.plugins), TvPlugins.summary(act), R.drawable.tv_ic_plugin) { TvPlugins.show(act) { refresh() } }
        row(act.getString(R.string.tv_refresh_now), if (active.id in act.refreshing.value) act.getString(R.string.updating) else null, R.drawable.tv_ic_refresh) {
            RefreshScheduler.refreshNow(act, active.id)
            TvNotice.show(act, R.string.tv_refresh_started)
        }
    }

    private fun sources() {
        val instant = TvSources.autoplayEnabled(act)
        row(act.getString(R.string.tv_instant_play), act.getString(if (instant) R.string.tv_instant_play_on else R.string.tv_instant_play_off), R.drawable.tv_ic_play, instant) {
            TvSources.setAutoplay(act, !instant)
            refresh()
        }
        val key = com.fahadali.lumora.ui.stremio.ResumeChoice.KEY
        val modes = listOf(
            com.fahadali.lumora.ui.stremio.ResumeChoice.ASK to R.string.tv_resume_ask,
            com.fahadali.lumora.ui.stremio.ResumeChoice.LAST to R.string.resume_choice_last,
            com.fahadali.lumora.ui.stremio.ResumeChoice.PICK to R.string.resume_choice_pick,
        )
        val now = prefs.getString(key, com.fahadali.lumora.ui.stremio.ResumeChoice.ASK)
        row(act.getString(R.string.tv_resume_mode), act.getString((modes.firstOrNull { it.first == now } ?: modes.first()).second), R.drawable.tv_ic_swap) {
            TvMenu.show(act, act.getString(R.string.tv_resume_mode), null, modes.map { (v, name) -> TvMenu.Item(act.getString(name), if (v == now) R.drawable.tv_ic_check else null) { prefs.edit().putString(key, v).apply(); refresh() } })
        }
        oneOf(SettingsKeys.SOURCE_MAX_QUALITY, R.string.pref_source_quality, R.drawable.tv_ic_quality)
        oneOf(SettingsKeys.SOURCE_MAX_SIZE, R.string.pref_source_max_size, R.drawable.tv_ic_video_file)
        oneOf(SettingsKeys.SOURCE_SORT, R.string.pref_source_sort, R.drawable.tv_ic_list)
        flip(SettingsKeys.SOURCE_HIDE_CAM, R.string.pref_source_hide_cam, R.string.pref_source_hide_cam_summary, R.drawable.tv_ic_not_for_me)
        val torrents = prefs.getBoolean(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_TORRENTS, com.fahadali.lumora.data.stremio.SourcePrefs.TORRENTS_DEFAULT)
        row(act.getString(R.string.tv_torrents_setting), act.getString(if (torrents) R.string.tv_torrents_on else R.string.tv_torrents_off), R.drawable.tv_ic_wifi, torrents) {
            prefs.edit().putBoolean(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_TORRENTS, !torrents).apply()
            refresh()
        }
    }

    private fun playback() {
        flip(SettingsKeys.RESUME_PLAYBACK, R.string.pref_resume, R.string.pref_resume_summary, R.drawable.tv_ic_history)
        flip(SettingsKeys.SMART_RESUME, R.string.pref_smart_resume, R.string.pref_smart_resume_summary, R.drawable.tv_ic_refresh)
        flip(SettingsKeys.AUTOPLAY_NEXT, R.string.pref_autoplay, R.string.pref_autoplay_summary, R.drawable.tv_ic_play)
        flip(SettingsKeys.ASK_STILL_WATCHING, R.string.r1_player_pref_ask_still_watching, R.string.tv_set_still_watching, R.drawable.tv_ic_profile)
        flip(SettingsKeys.SKIP_INTROS_AUTO, R.string.pref_skip_auto, R.string.r1_player_pref_skip_auto_summary, R.drawable.tv_ic_skip)
        flip(SettingsKeys.HIDE_SPOILERS, R.string.pref_hide_spoilers, R.string.pref_hide_spoilers_summary, R.drawable.tv_ic_locked)
        oneOf(SettingsKeys.SEEK_STEP, R.string.tv_set_seek_step, R.drawable.tv_ic_speed)
        val preview = com.fahadali.lumora.tv.player.TvPlayerActivity.KEY_SEEK_PREVIEW
        val shows = prefs.getBoolean(preview, true)
        row(act.getString(R.string.tv_seek_preview), act.getString(R.string.tv_seek_preview_summary), R.drawable.tv_ic_video, shows) {
            prefs.edit().putBoolean(preview, !shows).apply()
            refresh()
        }
        oneOf(SettingsKeys.DEFAULT_ASPECT, R.string.tv_r3pl_picture_shape, R.drawable.tv_ic_aspect)
        oneOf(SettingsKeys.BUFFER_SECONDS, R.string.pref_buffer, R.drawable.tv_ic_wifi)
        flip(SettingsKeys.SOFTWARE_DECODING, R.string.pref_sw_decode, R.string.pref_sw_decode_summary, R.drawable.tv_ic_tune)
    }

    private fun subtitles() {
        flip(SettingsKeys.SUBTITLES_ON, R.string.pref_subtitles, null, R.drawable.tv_ic_subtitles)
        flip(SettingsKeys.SUBTITLES_AUTO, R.string.pref_subs_auto, R.string.pref_subs_auto_summary, R.drawable.tv_ic_text)
        flip(SettingsKeys.SUBTITLES_LINE_UP, R.string.pref_subs_line_up, R.string.pref_subs_line_up_summary, R.drawable.tv_ic_swap)
        val subChoices = languages(Settings.KEY_SUB_LANG, listOf("" to act.getString(R.string.lang_same_as_audio)))
        row(act.getString(R.string.pref_subtitle_language), label(subChoices, Settings.KEY_SUB_LANG), R.drawable.tv_ic_translate) {
            pick(act.getString(R.string.pref_subtitle_language), Settings.KEY_SUB_LANG, subChoices)
        }
        val tvLanguage = Lang.name(java.util.Locale.getDefault().language)
        val audioChoices = languages(Settings.KEY_AUDIO_LANG, listOf(
            "" to act.getString(R.string.tv_r1_pages_lang_tv, tvLanguage),
            Settings.AUDIO_ORIGINAL to act.getString(R.string.lang_original),
        ))
        row(act.getString(R.string.pref_audio_language), label(audioChoices, Settings.KEY_AUDIO_LANG), R.drawable.tv_ic_audio) {
            pick(act.getString(R.string.pref_audio_language), Settings.KEY_AUDIO_LANG, audioChoices)
        }
        // Auto tells a phone's speaker from headphones: a TV is neither.
        val key = SettingsKeys.EVEN_SOUND
        val modes = listOf("off" to R.string.sound_off, "dialogue" to R.string.sound_dialogue, "night" to R.string.sound_night)
        val now = prefs.getString(key.key, key.default)
        val byTv = com.fahadali.lumora.tv.player.SpeakerSound.byTv(act)
        row(act.getString(R.string.tv_dolby_by_tv), act.getString(R.string.tv_dolby_by_tv_summary), R.drawable.tv_ic_volume, byTv) {
            com.fahadali.lumora.tv.player.SpeakerSound.setByTv(act, !byTv)
            refresh()
        }
        row(act.getString(R.string.pref_even_sound), act.getString((modes.firstOrNull { it.first == now } ?: modes.first()).second), R.drawable.tv_ic_volume) {
            TvMenu.show(act, act.getString(R.string.pref_even_sound), null, modes.map { (v, name) -> TvMenu.Item(act.getString(name), if (v == now) R.drawable.tv_ic_check else null) { prefs.edit().putString(key.key, v).apply(); refresh() } })
        }
        val level = prefs.getBoolean(SettingsKeys.EVEN_SOUND_LEVEL.key, SettingsKeys.EVEN_SOUND_LEVEL.default)
        row(act.getString(R.string.sound_level), act.getString(R.string.tv_set_level), R.drawable.tv_ic_live, level) {
            prefs.edit().putBoolean(SettingsKeys.EVEN_SOUND_LEVEL.key, !level).apply()
            refresh()
        }
    }

    private fun voice() {
        row(act.getString(R.string.tv_voice), null, R.drawable.tv_ic_voice) { TvVoice.open(act) }
        row(act.getString(R.string.tv_voice_languages), TvVoice.mine(act).joinToString(", ") { it.name }, R.drawable.tv_ic_language) {
            TvListPanel(act, act.getString(R.string.tv_voice_languages)) {
                val mine = TvVoice.mine(act).map { it.tag }
                note(act.getString(R.string.tv_set_voice_intro))
                for (l in TvVoice.LANGUAGES) row(l.tag, l.name, on = l.tag in mine) {
                    val next = if (l.tag in mine) mine - l.tag else mine + l.tag
                    if (next.isNotEmpty()) TvVoice.choose(act, next)
                    refresh()
                }
            }.open { refresh() }
        }
    }

    private fun about() {
        row(act.getString(R.string.update_check), TvUpdates.line(act, update), R.drawable.tv_ic_refresh) {
            if (UpdateOffer.waiting(update)) UpdateOffer.open(act) else UpdateOffer.check(act, show = true)
        }
        row(act.getString(R.string.changes), act.getString(R.string.changes_summary), R.drawable.tv_ic_history) { TvAbout.changes(act) }
        val version = com.fahadali.lumora.BuildConfig.VERSION_NAME
        row(act.getString(R.string.tv_about), act.getString(R.string.tv_r1_pages_about_value, version), R.drawable.tv_ic_info) { TvAbout.show(act) }
    }

    /** [first] (the special choices), then every offered language by name; a code typed on the phone stays. */
    private fun languages(key: String, first: List<Pair<String, String>>): List<Pair<String, String>> {
        val current = prefs.getString(key, "").orEmpty()
        val codes = Lang.CHOICES.sortedBy { Lang.name(it) }
        val extra = current.takeIf { it.isNotBlank() && it !in codes && first.none { f -> f.first == it } }
        return first + codes.map { it to Lang.name(it) } + listOfNotNull(extra?.let { it to Lang.name(it) })
    }

    private fun label(choices: List<Pair<String, String>>, key: String): String {
        val current = prefs.getString(key, "").orEmpty()
        return choices.firstOrNull { it.first == current }?.second ?: choices.first().second
    }

    /** A TV menu of [choices], the current one ticked (and named under the title). */
    private fun pick(title: String, key: String, choices: List<Pair<String, String>>) {
        val current = prefs.getString(key, "").orEmpty()
        TvMenu.show(act, title, label(choices, key), choices.map { (code, name) ->
            TvMenu.Item(name, if (code == current) R.drawable.tv_ic_check else null) {
                prefs.edit().putString(key, code).apply()
                refresh()
            }
        }, focus = choices.indexOfFirst { it.first == current }.coerceAtLeast(0))
    }
}

/** Which rows a page shows (the phone's Edit rows, its switches): every one it can have, OK hides it or brings it back. */
private object TvHomeRows {
    fun show(act: TvMainActivity, p: PlaylistEntity, kind: String?, title: Int) {
        val settings = act.app.settings
        val page = kind ?: "home"
        var all: List<Pair<String, String>> = emptyList()
        val panel = TvListPanel(act, act.getString(title)) {
            note(act.getString(R.string.tv_set_rows_intro))
            val hidden = settings.hiddenRows(p.id, page)
            for ((key, name) in all) row(key, name, on = key !in hidden) { settings.setHiddenRows(p.id, page, if (key in hidden) hidden - key else hidden + key); refresh() }
        }
        val follow = act.lifecycleScope.launch {
            TvRowsSource(act).allRows(p, kind).collect { rows ->
                val now = rows.filter { it.title.isNotBlank() }.map { it.key to it.title }.distinctBy { it.first }
                if (now != all) {
                    all = now
                    panel.refresh()
                }
            }
        }
        panel.open { follow.cancel() }
    }
}

/**
 * Settings › About, the TV way: a panel with the version, what Lumora keeps and where (worded for
 * this TV), and the open-source licences; each licence opens full screen, scrolled with the remote.
 */
internal object TvAbout {
    private const val PANEL_DP = 560

    fun show(act: TvMainActivity) {
        val root = FrameLayout(act).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
        val panel = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(40), act.dp(48), act.dp(40), act.dp(48))
            setBackgroundColor(0xF2161618.toInt())
            clipChildren = false
            clipToPadding = false
        }
        val scroll = ScrollView(act).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(panel)
        }
        root.addView(scroll, FrameLayout.LayoutParams(act.dp(PANEL_DP), -1, Gravity.END))
        panel.addView(act.tvText(26f, bold = true, lines = 2).apply { text = act.getString(R.string.tv_r1_pages_about_title); typeface = TV_HEAVY })
        panel.addView(act.tvText(15f, TvColors.TEXT2).apply {
            text = act.getString(R.string.tv_r1_pages_version, com.fahadali.lumora.BuildConfig.VERSION_NAME)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
        header(act, panel, act.getString(R.string.pref_privacy))
        panel.addView(act.tvText(15f, TvColors.TEXT2, lines = 10).apply {
            text = act.getString(R.string.tv_r1_pages_privacy) + " " + act.getString(R.string.people_privacy) + " " + act.getString(R.string.ratings_privacy) + " " + act.getString(R.string.devices_privacy)
            setLineSpacing(act.dp(4).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2))
        header(act, panel, act.getString(R.string.licences))
        val first = item(act, panel, act.getString(R.string.tv_r1_pages_app_licence), act.getString(R.string.pref_license_summary)) {
            notice(act, Notices.APP_LICENCE, act.getString(R.string.tv_r1_pages_app_licence))
        }
        Notices.libraries(act).forEach { lib ->
            val sub = if (lib.version.isEmpty()) lib.licence else act.getString(R.string.licence_row, lib.version, lib.licence)
            item(act, panel, lib.name, sub) { notice(act, lib.id, lib.name) }
        }
        val overlay = TvOverlay(act, root)
        fun close() = overlay.close { done ->
            scroll.animate().translationX(act.toEnd(PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
            root.animate().alpha(0f).setDuration(220).withEndAction { done() }.start()
        }
        overlay.onBack = { close() }
        overlay.open()
        scroll.translationX = act.toEnd(PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        scroll.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        first.requestFocus()
    }

    private fun header(act: TvMainActivity, panel: LinearLayout, title: String) {
        panel.addView(act.tvText(13f, TvColors.TEXT3, bold = true).apply { text = title.uppercase() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(28); bottomMargin = act.dp(10); marginStart = act.dp(4) })
    }

    private fun item(act: TvMainActivity, panel: LinearLayout, title: String, sub: String, onClick: () -> Unit): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(22), act.dp(12), act.dp(22), act.dp(12))
            minimumHeight = act.dp(60)
            addView(act.tvText(16f, bold = true).apply { text = title })
            addView(act.tvText(13f, TvColors.TEXT2).apply { text = sub }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(3) })
        }
        TvFocus.row(row, 24f)
        row.setOnClickListener { onClick() }
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(10) })
        return row
    }

    /** What's new: this version's notes, then every earlier version's, read on with the remote. */
    fun changes(act: TvMainActivity) = reader(act, act.getString(R.string.changes)) {
        val all = Changes.all(act)
        val now = Changes.installed(all)
        val locale = act.resources.configuration.locales[0]
        android.text.SpannableStringBuilder().apply {
            fun styled(text: CharSequence, vararg how: Any) = append(text).also { for (h in how) setSpan(h, length - text.length, length, 0) }
            fun colour(c: Int) = android.text.style.ForegroundColorSpan(c)
            fun bold() = android.text.style.StyleSpan(android.graphics.Typeface.BOLD)
            for (v in listOfNotNull(now) + all.filter { it !== now && it.name != null }) {
                if (isNotEmpty()) append("\n\n\n")
                val name = act.getString(R.string.update_dialog_title, if (v === now) com.fahadali.lumora.BuildConfig.VERSION_NAME.substringBefore('-') else v.name)
                styled(name, bold(), colour(TvColors.TEXT), android.text.style.RelativeSizeSpan(1.45f))
                val beside = listOfNotNull(act.getString(R.string.changes_this).takeIf { v === now }, dayOf(v.date, locale)).joinToString(" · ")
                if (beside.isNotEmpty()) styled("   $beside", colour(TvColors.TEXT3))
                for (p in v.parts) {
                    append("\n\n")
                    styled(act.getString(titleOf(p.kind)), bold(), colour(TvLight.accent))
                    for (l in p.lines) {
                        append("\n")
                        // Half a line of air between two of them.
                        styled("\n", android.text.style.RelativeSizeSpan(0.5f))
                        if (l.lead.isNotEmpty()) styled(l.lead, bold(), colour(TvColors.TEXT))
                        if (l.lead.isNotEmpty() && l.text.isNotEmpty()) append(' ')
                        append(l.text)
                    }
                }
            }
        }
    }

    /** One notice, full screen. */
    private fun notice(act: TvMainActivity, id: String, title: String) = reader(act, title) { Notices.text(act, id) }

    /** A long text, full screen (opaque: the screen behind stops drawing), Up / Down to read on. */
    private fun reader(act: TvMainActivity, title: String, read: () -> CharSequence) {
        val root = FrameLayout(act).apply { setBackgroundColor(TvColors.BG); alpha = 0f; isClickable = true }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(TvMainActivity.CONTENT_START), act.dp(44), act.dp(120), 0)
        }
        col.addView(act.tvText(28f, bold = true, lines = 2).apply { text = title; typeface = TV_HEAVY })
        col.addView(act.tvText(13f, TvColors.TEXT3).apply { text = act.getString(R.string.tv_r1_pages_scroll_hint) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(8) })
        val body = act.tvText(15f, TvColors.TEXT2).apply {
            maxLines = Int.MAX_VALUE
            ellipsize = null
            setLineSpacing(act.dp(4).toFloat(), 1f)
            text = act.getString(R.string.loading)
        }
        val reader = object : ScrollView(act) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            val step = maxOf(height / 3, dp(120))
                            smoothScrollBy(0, if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) step else -step)
                        }
                        return true
                    }
                    // Nothing else to go to in here.
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusable = true
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            setPadding(0, act.dp(20), 0, act.dp(48))
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        col.addView(reader, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = act.dp(8) })
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        val overlay = TvOverlay(act, root)
        overlay.onBack = { overlay.close { done -> root.animate().alpha(0f).setDuration(180).withEndAction { done() }.start() } }
        overlay.open()
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        reader.requestFocus()
        act.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) { read() }
            if (overlay.isOpen) body.text = text
        }
    }
}

/** The room kept above and below the focused settings row while scrolling (dp). */
private const val FOCUS_ROOM_DP = 72
