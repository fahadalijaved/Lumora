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
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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

/** Settings, TV style: big rows in sections, values on the right. Pickers are TV menus. */
class TvSettingsPage(private val act: TvMainActivity) : TvPage {
    private val column = TvHaloRow(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(TvMainActivity.CONTENT_START), act.dp(20), act.dp(56), act.dp(60))
    }
    private val scroll = object : ScrollView(act) {
        // Room around the focused row (no fading edges on a TV, which ScrollView would use for this).
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect): Int {
            val room = act.dp(FOCUS_ROOM_DP)
            // The first row brings the page's own title with it (it was left cut in half under the bar).
            val first = (0 until column.childCount).map { column.getChildAt(it) }.firstOrNull { it.isFocusable }
            if (first != null && rect.top <= first.bottom - 1 && rect.bottom <= first.bottom + room) return -scrollY
            return super.computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect(rect.left, rect.top - room, rect.right, rect.bottom + room))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        clipChildren = false
        addView(column)
    }
    /** Rows scrolled up end under the bar: this clips them, the list itself doesn't (its rows' glow). */
    override val view = FrameLayout(act).apply {
        addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(TvMainActivity.PAGE_LIFT) })
    }
    private val prefs get() = act.app.settings.prefs
    private var update: com.fahadali.lumora.ui.settings.UpdateUi = com.fahadali.lumora.ui.settings.UpdateUi.Idle

    init {
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(act.active, act.playlistsFlow, act.refreshing, TvUpdates.state(act)) { a, list, busy, up ->
                    // A download tells how far it is many times a second: the row only says that it is on its way.
                    update = up
                    listOf(a, list, busy, TvUpdates.line(act, up))
                }.distinctUntilChanged().collect { refresh() }
            }
        }
    }

    private var keep: String? = null

    private companion object {
        /** The row that had the app made again ([relook]). */
        var cameFrom: String? = null
    }

    /** The row that had the focus before the list was made again. */
    private fun focusKept(): Boolean {
        val row = (0 until column.childCount).map { column.getChildAt(it) }.firstOrNull { it.tag == keep } ?: return false
        if (!row.requestFocus()) return false
        keep = null
        // The rows aren't laid out yet: into view once they are.
        row.doOnLayout { it.post { if (row.isFocused) row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height), true) } }
        return true
    }

    override fun focusDefault(): Boolean = focusKept() || (0 until column.childCount).map { column.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus() == true

    private fun section(title: String) {
        column.addView(act.tvText(15f, TvColors.TEXT3, bold = true).apply { text = title.uppercase() },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(if (column.childCount <= 1) 28 else 36); bottomMargin = act.dp(12); marginStart = act.dp(8) })
    }

    private fun row(title: String, value: String? = null, icon: Int? = null, onClick: () -> Unit) {
        val t = act.tvText(18f, TvColors.TEXT, bold = true)
        t.text = title
        val v = act.tvText(14f, TvColors.TEXT2, lines = 2)
        v.text = value.orEmpty()
        v.isVisible = !value.isNullOrBlank()
        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(t)
            addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(5) })
        }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(24), act.dp(16), act.dp(24), act.dp(16))
            minimumHeight = act.dp(68)
            if (icon != null) addView(ImageView(act).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            }, LinearLayout.LayoutParams(act.dp(26), act.dp(26)).apply { marginEnd = act.dp(20) })
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        }
        TvFocus.row(row, 22f)
        row.tag = title
        row.setOnClickListener { onClick() }
        column.addView(row, LinearLayout.LayoutParams(act.dp(720), -2).apply { bottomMargin = act.dp(10) })
    }

    /** An on / off row: OK flips it (the value line says what each means). */
    private fun toggle(title: String, key: String, default: Boolean, on: String, off: String, icon: Int) {
        val now = prefs.getBoolean(key, default)
        row(title, if (now) on else off, icon) {
            prefs.edit().putBoolean(key, !now).apply()
            refresh()
        }
    }

    private fun build(active: PlaylistEntity?, list: List<PlaylistEntity>, busy: Set<Long>) {
        // By its name: the list may have another row before it now. Kept until it is really back (a panel over the page
        // blocks the focus until it has closed).
        (column.findFocus()?.tag as? String)?.let { keep = it }
        column.removeAllViews()
        column.addView(act.tvText(32f, bold = true).apply { text = act.getString(R.string.tv_settings); typeface = TV_TITLE })

        section(act.getString(R.string.tv_section_profile))
        row(act.getString(R.string.tv_switch_profile), active?.name, R.drawable.tv_ic_profile) { act.showProfiles() }
        toggle(
            act.getString(R.string.tv_r1_pages_ask_profile), KEY_TV_ASK_PROFILE, true,
            act.getString(R.string.tv_r1_pages_ask_profile_on), act.getString(R.string.tv_r1_pages_ask_profile_off),
            R.drawable.tv_ic_profiles,
        )

        section(act.getString(R.string.pref_cat_appearance))
        val black = ThemePrefs.pureBlack
        row(act.getString(R.string.appearance_pure_black), act.getString(if (black) R.string.tv_pure_black_on else R.string.tv_pure_black_off), R.drawable.tv_ic_brightness) {
            ThemePrefs.setPureBlack(act, !black)
            relook(R.string.appearance_pure_black)
        }
        row(act.getString(R.string.app_colour), act.getString(AppColour.choice.label), R.drawable.tv_ic_video) {
            TvMenu.show(act, act.getString(R.string.app_colour), null, AppColour.Choice.entries.map { c ->
                TvMenu.Item(act.getString(c.label), if (c == AppColour.choice) R.drawable.tv_ic_check else null) {
                    if (c != AppColour.choice) {
                        AppColour.set(act, c)
                        relook(R.string.app_colour)
                    }
                }
            })
        }

        section(act.getString(R.string.tv_section_iptv))
        list.filterNot { it.isStremio }.forEach { p ->
            val status = when {
                p.id in busy -> act.getString(R.string.updating)
                p.updatedAt == 0L -> act.getString(R.string.tv_never_updated)
                else -> act.getString(R.string.tv_items_updated, p.channelCount, DateUtils.getRelativeTimeSpanString(p.updatedAt))
            }
            row(p.name, status, R.drawable.ic_source_iptv) { act.dialogs.showActions(p) { act.enter(p) } }
        }
        row(act.getString(R.string.tv_add_playlist), act.getString(R.string.tv_add_iptv_hint), R.drawable.tv_ic_add) { act.dialogs.showAddChooser() }

        if (active?.isStremio == true) {
            val st = act.app.stremioFor(active.id)
            section(act.getString(R.string.tv_section_stremio))
            row(act.getString(R.string.tv_stremio_account), st.accountEmail ?: act.getString(R.string.tv_not_signed_in), R.drawable.tv_ic_account) {
                if (st.accountEmail == null) {
                    TvStremioLink.show(act, active.id, beforeRefresh = { act.nameFromAccount(active.id) }) { refresh() }
                } else TvMenu.show(act, act.getString(R.string.tv_stremio_account), st.accountEmail, listOf(
                    TvMenu.Item(act.getString(R.string.tv_sign_out), R.drawable.tv_ic_close) { st.signOut(); refresh() },
                ))
            }
            val addons = st.addons.value
            row(act.getString(R.string.tv_addons), act.getString(R.string.tv_addons_count, addons.size), R.drawable.tv_ic_addons) {
                TvMenu.show(act, act.getString(R.string.tv_addons), null, addons.map { a ->
                    TvMenu.Item(a.manifest.name, null) {
                        TvMenu.show(act, a.manifest.name, a.manifestUrl, listOf(
                            TvMenu.Item(act.getString(R.string.tv_remove_addon), R.drawable.tv_ic_close) { st.remove(a); refresh() },
                        ))
                    }
                })
            }
            row(act.getString(R.string.services), TvServices.summary(act, active.id), R.drawable.tv_ic_sources) {
                TvServices.show(act, active.id) { refresh() }
            }
            row(act.getString(R.string.tv_install_addon), act.getString(R.string.tv_install_addon_hint), R.drawable.tv_ic_add) {
                com.fahadali.lumora.ui.stremio.AddonsFragment.promptInstall(act, act.lifecycleScope, null)
            }
            val mode = prefs.getString(com.fahadali.lumora.ui.stremio.ResumeChoice.KEY, com.fahadali.lumora.ui.stremio.ResumeChoice.ASK)
            val modeLabel = when (mode) {
                com.fahadali.lumora.ui.stremio.ResumeChoice.LAST -> act.getString(R.string.resume_choice_last)
                com.fahadali.lumora.ui.stremio.ResumeChoice.PICK -> act.getString(R.string.resume_choice_pick)
                else -> act.getString(R.string.tv_resume_ask)
            }
            row(act.getString(R.string.tv_resume_mode), modeLabel, R.drawable.tv_ic_swap) {
                fun set(v: String) { prefs.edit().putString(com.fahadali.lumora.ui.stremio.ResumeChoice.KEY, v).apply(); refresh() }
                TvMenu.show(act, act.getString(R.string.tv_resume_mode), null, listOf(
                    TvMenu.Item(act.getString(R.string.tv_resume_ask)) { set(com.fahadali.lumora.ui.stremio.ResumeChoice.ASK) },
                    TvMenu.Item(act.getString(R.string.resume_choice_last)) { set(com.fahadali.lumora.ui.stremio.ResumeChoice.LAST) },
                    TvMenu.Item(act.getString(R.string.resume_choice_pick)) { set(com.fahadali.lumora.ui.stremio.ResumeChoice.PICK) },
                ))
            }
        }

        playback()

        section(act.getString(R.string.tv_section_general))
        if (active != null) row(act.getString(R.string.tv_refresh_now), if (active.id in busy) act.getString(R.string.updating) else null, R.drawable.tv_ic_refresh) {
            RefreshScheduler.refreshNow(act, active.id)
            android.widget.Toast.makeText(act, R.string.tv_refresh_started, android.widget.Toast.LENGTH_SHORT).show()
        }
        val instant = TvSources.autoplayEnabled(act)
        row(act.getString(R.string.tv_instant_play), act.getString(if (instant) R.string.tv_instant_play_on else R.string.tv_instant_play_off), R.drawable.tv_ic_play) {
            TvSources.setAutoplay(act, !instant)
            refresh()
        }
        toggle(
            act.getString(R.string.tv_torrents_setting), com.fahadali.lumora.data.stremio.SourcePrefs.KEY_TORRENTS,
            com.fahadali.lumora.data.stremio.SourcePrefs.TORRENTS_DEFAULT,
            act.getString(R.string.tv_torrents_on), act.getString(R.string.tv_torrents_off), R.drawable.tv_ic_list,
        )
        val hide = act.app.settings.hideAdult
        row(act.getString(R.string.tv_hide_adult), act.getString(if (hide) R.string.tv_on else R.string.tv_off), R.drawable.tv_ic_info) {
            prefs.edit().putBoolean(Settings.KEY_HIDE_ADULT, !hide).apply()
            refresh()
        }
        row(act.getString(R.string.update_check), TvUpdates.line(act, update), R.drawable.tv_ic_refresh) {
            if (TvUpdates.waiting(update)) TvUpdates.open(act) else TvUpdates.check(act, show = true)
        }
        val version = com.fahadali.lumora.BuildConfig.VERSION_NAME
        row(act.getString(R.string.tv_about), act.getString(R.string.tv_r1_pages_about_value, version), R.drawable.tv_ic_info) {
            TvAbout.show(act)
        }

        if (keep != null && focusKept()) act.wantsPageFocus = false
    }

    /**
     * Playback: the same keys as the phone's Settings › Subtitles & audio, which the TV player
     * reads (subtitles on, their language, the audio language, addon subtitles).
     */
    private fun playback() {
        val s = act.app.settings
        section(act.getString(R.string.pref_cat_playback))
        toggle(
            act.getString(R.string.pref_subtitles), Settings.KEY_SUBTITLES, false,
            act.getString(R.string.tv_r1_pages_subtitles_on), act.getString(R.string.tv_r1_pages_subtitles_off),
            R.drawable.tv_ic_subtitles,
        )
        // Only means something with subtitles on (the phone greys it out the same way).
        if (s.subtitlesOn) toggle(
            act.getString(R.string.tv_r1_pages_subs_auto), KEY_SUBTITLES_AUTO, true,
            act.getString(R.string.tv_r1_pages_subs_auto_on), act.getString(R.string.tv_r1_pages_subs_auto_off),
            R.drawable.tv_ic_text,
        )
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
            TvMenu.Item(name, if (code == current) R.drawable.ic_check else null) {
                prefs.edit().putString(key, code).apply()
                refresh()
            }
        })
    }

    private fun refresh() = build(act.active.value, act.playlistsFlow.value, act.refreshing.value)

    /** The whole app again in its new look, and back on the row that changed it. */
    private fun relook(row: Int) {
        cameFrom = act.getString(row)
        act.relook()
    }

    override fun onShown() {
        keep = cameFrom
        cameFrom = null
        act.backdrop.show(null)
        act.light(null, null, null)
    }
}

/**
 * Settings › About, the TV way: a panel with the version, what Lumora keeps and where (worded for
 * this TV), and the open-source licences; each licence opens full screen, scrolled with the remote.
 */
private object TvAbout {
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
            text = act.getString(R.string.tv_r1_pages_privacy)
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
            scroll.animate().translationX(act.dp(PANEL_DP).toFloat()).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
            root.animate().alpha(0f).setDuration(220).withEndAction { done() }.start()
        }
        overlay.onBack = { close() }
        overlay.open()
        scroll.translationX = act.dp(PANEL_DP).toFloat()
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

    /** One notice, full screen (opaque: the screen behind stops drawing), Up / Down to read on. */
    private fun notice(act: TvMainActivity, id: String, title: String) {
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
            val text = withContext(Dispatchers.IO) { Notices.text(act, id) }
            if (overlay.isOpen) body.text = text
        }
    }
}

/** The room kept above and below the focused settings row while scrolling (dp). */
private const val FOCUS_ROOM_DP = 72
