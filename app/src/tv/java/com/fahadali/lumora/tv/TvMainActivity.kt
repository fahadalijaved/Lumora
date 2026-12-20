package com.fahadali.lumora.tv

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.platform.AbstractComposeView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.ui.common.FocusRing
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.main.AvatarDrawable
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The Android TV app's one screen: a navigation rail on the left (icons; it opens with labels when
 * focused), the current page behind it, and the focused title's artwork filling the background.
 * Starts on "Who's watching?" (IPTV playlists and Stremio profiles side by side), with Home already
 * built behind it; or straight in when there's only one profile or Settings says not to ask.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvMainActivity : AppCompatActivity(), FocusRing.Exempt, TvShellHost {

    internal val repo by lazy { app.repository }
    internal val settings by lazy { app.settings }

    lateinit var backdrop: TvBackdrop
        private set
    /** IPTV playlists: TV menus for their actions, the shared dialog fragments for the typed forms. */
    lateinit var dialogs: TvPlaylistPanels
        private set
    lateinit var playlistsFlow: StateFlow<List<PlaylistEntity>>
        private set
    lateinit var active: StateFlow<PlaylistEntity?>
        private set
    val refreshing: StateFlow<Set<Long>> by lazy {
        RefreshScheduler.observeRefreshing(this).stateIn(lifecycleScope, SharingStarted.Eagerly, emptySet())
    }
    /** The playlists as stored (null: not read yet). */
    private lateinit var raw: StateFlow<List<PlaylistEntity>?>
    internal lateinit var loaded: StateFlow<Boolean>

    private lateinit var artHost: FrameLayout
    private lateinit var pageHost: FrameLayout
    private lateinit var dim: View
    private lateinit var rail: Rail
    private lateinit var profiles: TvProfiles
    private val pages = HashMap<Int, TvPage>()
    var currentPage: TvPage? = null
        private set
    private var currentId = NAV_HOME

    /** When Back on Home's rail item said "Press Back again to exit" (0: it hasn't, or something else happened since). */
    private var exitArmedAt = 0L
    private var exitToast: Toast? = null

    /**
     * A panel (sources, menu, the PIN pad) is open on top: a full-screen layer ([TvOverlay] adds
     * them match_parent). A notice at the bottom (Hud's Snackbar sits in the same content view) is
     * not one: it used to count, and while it showed the rail keys and the pages' focus hand-off
     * stood still (after "Remove from Continue watching" focus had nowhere to go).
     */
    val overlayOpen: Boolean
        get() {
            val content = findViewById<FrameLayout>(android.R.id.content)
            return (1 until content.childCount).any {
                content.getChildAt(it).layoutParams?.height == android.view.ViewGroup.LayoutParams.MATCH_PARENT
            }
        }

    /**
     * A locked profile's PIN being asked to open it ([resumeUrl]: to resume a home-screen card in
     * it). Kept through a recreation so the pad asks again; nothing typed is kept.
     */
    private data class PinGate(val profileId: Long, val resumeUrl: String? = null, val resumePid: Long = 0L)
    private var gate: PinGate? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            dialogs.showM3u(fileUri = uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        mark("onCreate")
        // The TV app is always dark (and so are the shared dialogs it opens).
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        // Lumora's header face for the TV's bold text, before any view is built.
        TvFonts.init(this)
        // No window / root backgrounds: the backdrop paints the whole screen (one layer, not three).
        window.setBackgroundDrawable(null)
        dialogs = TvPlaylistPanels(this) { openFilePicker() }

        raw = repo.observePlaylists().stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        playlistsFlow = raw.map { it.orEmpty() }.stateIn(lifecycleScope, SharingStarted.Eagerly, emptyList())
        loaded = raw.map { it != null }.stateIn(lifecycleScope, SharingStarted.Eagerly, false)
        active = combine(playlistsFlow, settings.activePlaylistFlow()) { list, id ->
            list.firstOrNull { it.id == id } ?: list.firstOrNull()
        }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)

        val root = FrameLayout(this)
        artHost = FrameLayout(this)
        root.addView(artHost, FrameLayout.LayoutParams(-1, -1))
        backdrop = TvBackdrop(artHost)
        pageHost = FrameLayout(this).apply { clipChildren = false }
        root.addView(pageHost, FrameLayout.LayoutParams(-1, -1))
        dim = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF20E0E0F.toInt(), 0xCC0E0E0F.toInt(), 0x000E0E0F))
            alpha = 0f
        }
        root.addView(dim, FrameLayout.LayoutParams(dp(560), -1))
        rail = Rail()
        root.addView(rail.view, FrameLayout.LayoutParams(dp(RAIL_EXPANDED), -1))
        profiles = TvProfiles(this)
        root.addView(profiles.view, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        // Only the page colour until it's known where the app starts (the picker, or straight into
        // Home): the rail never flashes up before the picker covers it.
        rail.view.visibility = View.INVISIBLE

        // Rail opens while it has focus; coming into it lands on the current page's item.
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            val inRail = new != null && rail.contains(new)
            val wasInRail = old != null && rail.contains(old)
            if (!inRail) rail.holdClosed = false
            rail.setExpanded(inRail && !rail.holdClosed)
            // Coming into the rail always lands on the current page's item. Posted: moving focus from
            // inside a focus callback left two items drawn as focused.
            if (inRail && !wasInRail && new !== rail.itemFor(currentId) && old != null && !profiles.isShowing) {
                rail.view.post { rail.itemFor(currentId)?.requestFocus() }
            }
            if (inRail || wasInRail) rail.view.post { rail.restyle() }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBack()
        })

        lifecycleScope.launch {
            active.collect { p -> rail.bindProfile(p) }
        }
        lifecycleScope.launch { followKinds() }
        // Not again after the app was recreated (process death): the restored player came back.
        val fresh = savedInstanceState == null
        if (fresh) handleLink(intent)
        // A PIN that was being asked when the app went: asked again (R3-16, T18).
        val restoredGate = savedInstanceState?.takeIf { it.containsKey(STATE_GATE_PROFILE) }?.let {
            PinGate(it.getLong(STATE_GATE_PROFILE), it.getString(STATE_GATE_URL), it.getLong(STATE_GATE_PID))
        }
        lifecycleScope.launch {
            if (fresh && resumeFromHome(intent)) return@launch
            start()
            if (restoredGate != null) reask(restoredGate)
        }
        lifecycleScope.launch {
            val list = playlistsFlow.first { loaded.value }
            list.filter { it.isStremio && it.id !in refreshing.value }.forEach { nameFromAccount(it.id) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
        lifecycleScope.launch { resumeFromHome(intent) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        gate?.let { g ->
            outState.putLong(STATE_GATE_PROFILE, g.profileId)
            if (g.resumeUrl != null) {
                outState.putString(STATE_GATE_URL, g.resumeUrl)
                outState.putLong(STATE_GATE_PID, g.resumePid)
            }
        }
    }

    /**
     * Where the app opens: straight into Home when there's no one to choose between (one profile,
     * or Settings › "Ask who's watching at start" is off; a PIN-locked profile always asks), else
     * the picker, with that profile's Home built behind it so choosing it shows Home at once.
     */
    private suspend fun start() {
        val list = raw.filterNotNull().first()
        rail.view.visibility = View.VISIBLE
        // A Home-screen card (onNewIntent) got there first.
        if (currentPage != null || profiles.isShowing) return
        val last = list.firstOrNull { it.id == settings.activePlaylistId } ?: list.firstOrNull()
        val ask = settings.prefs.getBoolean(KEY_TV_ASK_PROFILE, true)
        if (last != null && (!ask || list.size == 1) && !app.profileLock.isLocked(last.id)) {
            mark("picker skipped")
            enter(last)
            return
        }
        profiles.show(first = true)
        if (last != null) prebuildHome()
    }

    /**
     * Home for the profile the picker starts on, built while the picker is up: its rows bind and
     * the first posters load behind it. INVISIBLE (laid out, never drawn: a drawn page behind the
     * opaque picker is one more full-screen layer for a TV GPU) and not the current page until
     * [enter] shows it. Only Home, never the other pages; choosing another profile rebinds it.
     */
    private fun prebuildHome() {
        if (currentPage != null || NAV_HOME in pages) return
        page(NAV_HOME).view.visibility = View.INVISIBLE
    }

    /**
     * OK on a Lumora card in the TV home screen's Continue watching: straight back into it, in the
     * card's own profile. True: it took over the start.
     */
    private suspend fun resumeFromHome(intent: Intent?): Boolean {
        val url = intent?.getStringExtra(TvWatchNext.EXTRA_RESUME_URL) ?: return false
        val pid = intent.getLongExtra(TvWatchNext.EXTRA_RESUME_PLAYLIST, 0L)
        intent.removeExtra(TvWatchNext.EXTRA_RESUME_URL)
        intent.removeExtra(TvWatchNext.EXTRA_RESUME_PLAYLIST)
        return resumeInto(url, pid)
    }

    /**
     * Resumes [url] in its profile. A PIN-locked profile asks first (R3-16, T18: the card is a way
     * in that skips Who's watching): over the picker, and Cancel stays there.
     */
    private suspend fun resumeInto(url: String, pid: Long): Boolean {
        // Cards published by older builds carry the url only.
        val p = (if (pid > 0) repo.progressFor(pid, url) else progressAnyProfile(url)) ?: return false
        val owner = (p.playlistId.takeIf { it > 0 } ?: pid.takeIf { it > 0 })?.let { repo.getPlaylist(it) }
        // Where it plays: its own profile, else (an older card) the one in use.
        val target = owner ?: repo.getPlaylist(settings.activePlaylistId)
        if (target != null && app.profileLock.isLocked(target.id)) {
            // A PIN already being asked (another profile, a Change PIN): that one finishes first.
            if (TvPinPad.isOpen) return true
            mark("home screen card: locked profile")
            rail.view.visibility = View.VISIBLE
            if (!profiles.isShowing) profiles.show(first = currentPage == null)
            gate = PinGate(target.id, url, pid)
            TvPinPad.ask(
                this, pinFace(target, getString(R.string.tv_r3_shell_pin_resume)),
                check = { app.profileLock.check(target.id, it) },
                onOk = {
                    gate = null
                    resumeNow(owner, p)
                },
                onCancel = {
                    gate = null
                    refocus(target)
                },
            )
            return true
        }
        resumeNow(owner, p)
        return true
    }

    /** Into [owner] (if the card knows it), Home behind, and the title resumed on top. */
    private fun resumeNow(owner: PlaylistEntity?, p: WatchProgressEntity) {
        if (owner != null && owner.id != active.value?.id) {
            // Pages built for another profile start from the top.
            pages.values.forEach { (it as? TvHeroPage)?.scrollToTop() }
        }
        if (owner != null) useProfile(owner)
        mark("profile chosen (home screen card)")
        rail.view.visibility = View.VISIBLE
        profiles.hide()
        select(NAV_HOME)
        // After Home's first focus (the same view's queue): a panel it opens hands focus back there.
        (currentPage?.view ?: rail.view).post { TvNav.resume(this@TvMainActivity, p) }
    }

    @Suppress("DEPRECATION")
    private suspend fun progressAnyProfile(url: String): WatchProgressEntity? = repo.progressFor(url)

    override fun onStop() {
        super.onStop()
        TvWatchNext.sync(this)
    }

    private fun handleLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("stremio", true)) {
            com.fahadali.lumora.ui.stremio.AddonsFragment.promptInstall(this, lifecycleScope, data.toString())
        }
    }

    /** Add playlist › M3U file. Many TVs have no system file picker. */
    private fun openFilePicker() {
        try {
            pickFile.launch(arrayOf("*/*"))
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.tv_r1_shell_no_file_picker, Toast.LENGTH_LONG).show()
        }
    }

    // ── Pages ──

    private fun page(id: Int): TvPage = pages.getOrPut(id) {
        val src = TvRowsSource(this)
        when (id) {
            NAV_SEARCH -> TvSearchPage(this)
            NAV_MOVIES -> TvHeroPage(this, { p -> src.page(p, Kind.MOVIE) })
            NAV_SERIES -> TvHeroPage(this, { p -> src.page(p, Kind.SERIES) })
            NAV_LIVE -> TvLivePage(this)
            NAV_LIBRARY -> TvHeroPage(this, { p -> src.library(p) }, library = true)
            NAV_SETTINGS -> TvSettingsPage(this)
            else -> TvHeroPage(this, { p -> src.page(p, null) })
        }.also { pageHost.addView(it.view, FrameLayout.LayoutParams(-1, -1)); it.view.isVisible = false }
    }

    fun select(id: Int, focus: Boolean = true) {
        val next = page(id)
        val prev = currentPage
        currentId = id
        rail.setSelected(id)
        if (prev !== next) {
            prev?.let { p ->
                p.onHidden()
                p.view.animate().cancel()
                p.view.animate().alpha(0f).setDuration(140).withEndAction { p.view.isVisible = false }.start()
            }
            currentPage = next
            next.view.isVisible = true
            next.view.alpha = 0f
            next.view.translationY = dp(18).toFloat()
            next.view.animate().alpha(1f).translationY(0f).setStartDelay(60).setDuration(320).setInterpolator(Motion.DECELERATE).start()
            next.onShown()
        }
        if (focus) next.view.post {
            if (next.focusDefault()) {
                wantsPageFocus = false
            } else {
                // Nothing to focus yet (rows still loading): park on the rail, closed, and hand focus
                // to the page as soon as it has something (TvHeroPage asks via [wantsPageFocus]).
                wantsPageFocus = true
                rail.holdClosed = true
                rail.itemFor(id)?.requestFocus()
            }
        }
    }

    /** OK on the rail item of the page already up: the page goes back to its top / first item. */
    private fun reselect() {
        val page = currentPage ?: return
        wantsPageFocus = false
        rail.holdClosed = false
        if (page.onReselect()) return
        // Posted: this runs from the rail item's click, never move focus in the middle of it.
        page.view.post { if (!page.focusDefault()) wantsPageFocus = true }
    }

    /** The page should take focus as soon as it can (it had nothing focusable when shown). */
    override var wantsPageFocus = false

    override fun railHasFocus(): Boolean = currentFocus?.let { rail.contains(it) } == true

    fun openCard(card: TvCard) {
        when (card) {
            is TvCard.Title -> TvNav.open(this, card.ch)
            is TvCard.Live -> TvNav.open(this, card.ch)
            is TvCard.Resume -> TvNav.resume(this, card.p)
            // Loading stand-ins, and tiles that aren't a title (their rows open them).
            else -> Unit
        }
    }

    /** [p] becomes the profile in use (what the pages, ticks and resume points follow). */
    fun useProfile(p: PlaylistEntity) {
        settings.activePlaylistId = p.id
        if (p.isStremio) app.stremioProfiles.lastProfile = p.id
    }

    /** Opens a playlist / profile: Home, and a first import if it was never loaded. */
    fun enter(p: PlaylistEntity, forceSignIn: Boolean = false) {
        mark("profile chosen")
        useProfile(p)
        if (p.updatedAt == 0L && p.id !in refreshing.value) RefreshScheduler.refreshNow(this, p.id)
        // Pages built for another profile start from the top.
        pages.values.forEach { (it as? TvHeroPage)?.scrollToTop() }
        rail.view.visibility = View.VISIBLE
        profiles.hide()
        select(NAV_HOME)
        if (p.isStremio) {
            val offered = "tv_stremio_offered_${p.id}"
            if (app.stremioFor(p.id).accountEmail == null && (forceSignIn || !settings.prefs.getBoolean(offered, false))) {
                settings.prefs.edit().putBoolean(offered, true).apply()
                // A QR code to scan, not an email + password typed with the remote.
                TvStremioLink.show(this, p.id, beforeRefresh = { nameFromAccount(p.id) })
            }
        }
    }

    fun showProfiles() = profiles.show(first = false)

    // ── Profile PINs (R3-16, T18: the phone's per-profile lock, asked on the TV too) ──

    /** OK on [p] in Who's watching: its PIN first when it is locked. */
    internal fun choose(p: PlaylistEntity) {
        if (!app.profileLock.isLocked(p.id)) return enter(p)
        if (TvPinPad.isOpen) return
        gate = PinGate(p.id)
        TvPinPad.ask(
            this, pinFace(p, getString(R.string.tv_r3_shell_pin_enter)),
            check = { app.profileLock.check(p.id, it) },
            onOk = {
                gate = null
                enter(p)
            },
            onCancel = {
                gate = null
                refocus(p)
            },
        )
    }

    /** A PIN that was being asked when the app went (a recreation): asked again, from the start. */
    private suspend fun reask(g: PinGate) {
        if (g.resumeUrl != null) {
            resumeInto(g.resumeUrl, g.resumePid)
            return
        }
        val p = repo.getPlaylist(g.profileId) ?: return
        if (!app.profileLock.isLocked(p.id)) return
        if (!profiles.isShowing) profiles.show(first = currentPage == null)
        choose(p)
    }

    /**
     * [then] once [p]'s PIN is entered (at once when it has none): what a locked profile's other
     * doors (Rename, Delete, Edit login, Change / Remove PIN, Open from Settings) go through.
     */
    fun unlockThen(p: PlaylistEntity, subtitle: Int = R.string.tv_r3_shell_pin_enter, then: () -> Unit) {
        if (!app.profileLock.isLocked(p.id)) return then()
        if (TvPinPad.isOpen) return
        TvPinPad.ask(this, pinFace(p, getString(subtitle)), check = { app.profileLock.check(p.id, it) }, onOk = then, onCancel = { refocus(p) })
    }

    /** The pad's head for [p]: its picture (as on its tile) and name, and what to do. */
    private fun pinFace(p: PlaylistEntity, subtitle: String) = TvPinPad.Face(p.name, subtitle) { iv -> avatarFor(p, iv) }

    /** Hold OK's PIN rows for [p]: Lock with a PIN, or Change PIN and Remove PIN (the current PIN first). */
    fun pinItems(p: PlaylistEntity): List<TvMenu.Item> {
        val lock = app.profileLock
        if (!lock.isLocked(p.id)) {
            return listOf(TvMenu.Item(getString(R.string.tv_r3_shell_pin_lock), R.drawable.tv_ic_lock) { newPin(p, changing = false) })
        }
        return listOf(
            TvMenu.Item(getString(R.string.tv_r3_shell_pin_change), R.drawable.tv_ic_locked) {
                unlockThen(p, R.string.tv_r3_shell_pin_current) { newPin(p, changing = true) }
            },
            TvMenu.Item(getString(R.string.tv_r3_shell_pin_remove), R.drawable.tv_ic_unlock) {
                unlockThen(p, R.string.tv_r3_shell_pin_current) {
                    lock.clear(p.id)
                    pinChanged(p, getString(R.string.tv_r3_shell_pin_removed, p.name))
                }
            },
        )
    }

    /** A new PIN for [p], typed twice. */
    private fun newPin(p: PlaylistEntity, changing: Boolean) {
        if (TvPinPad.isOpen) return
        TvPinPad.set(
            this, pinFace(p, getString(if (changing) R.string.tv_r3_shell_pin_choose_new else R.string.tv_r3_shell_pin_choose)),
            onSet = { pin ->
                app.profileLock.set(p.id, pin)
                pinChanged(p, getString(if (changing) R.string.tv_r3_shell_pin_changed else R.string.tv_r3_shell_pin_locked, p.name))
            },
            onCancel = { refocus(p) },
        )
    }

    private fun pinChanged(p: PlaylistEntity, line: String) {
        Toast.makeText(this, line, Toast.LENGTH_SHORT).show()
        // The tiles show the lock (or not) now.
        profiles.refresh()
        refocus(p)
    }

    /**
     * After a pad or panel opened from Who's watching: focus back on [p]'s tile when nothing has it
     * (the tile it came from was rebuilt meanwhile). Posted: never from inside a focus change.
     */
    private fun refocus(p: PlaylistEntity) {
        window.decorView.post {
            if (profiles.isShowing && !TvPinPad.isOpen && (currentFocus == null || currentFocus?.isShown != true)) profiles.focusTile(p.id)
        }
    }

    /**
     * A playlist came from the phone (TvAddFromPhone): it is the one in use already, as the typed
     * forms leave it. From Who's watching it opens, as a new Stremio profile does.
     */
    fun playlistAdded(id: Long) {
        lifecycleScope.launch {
            val p = repo.getPlaylist(id) ?: return@launch
            if (profiles.isShowing) enter(p) else useProfile(p)
        }
    }

    /**
     * A profile still called "Profile 2" takes the signed-in account's name ("fadi@…" -> "Fadi").
     * Runs before the catalogue refresh: the refresh saves the profile row and would undo it.
     */
    suspend fun nameFromAccount(id: Long) {
        val email = app.stremioFor(id).accountEmail ?: return
        val current = repo.getPlaylist(id)?.name ?: return
        if (!Regex("""^\S+ \d+$""").matches(current) || current.split(' ').first() != getString(R.string.tv_default_profile, 1).split(' ').first()) return
        val name = email.substringBefore('@').replace('.', ' ').replace('_', ' ').trim()
            .replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() } ?: return
        repo.renamePlaylist(id, name)
    }

    /**
     * Back, Netflix-style: inside a page the page goes first (its top row, its field, its groups),
     * then the rail; on another page's rail, Home; on Home's rail, "Press Back again to exit" and a
     * second Back within 2 s leaves. Every focus move is posted.
     */
    private fun onBack() {
        if (profiles.isShowing) {
            // Nothing chosen yet: leave. Otherwise back to where we were (Home if that page went).
            if (currentPage == null) finish() else { profiles.hide(); select(if (rail.shows(currentId)) currentId else NAV_HOME) }
            return
        }
        val page = currentPage ?: return finish()
        if (!railHasFocus()) {
            exitArmedAt = 0L
            if (page.onBack()) return
            railOpener.post { rail.view.post(it) }
            return
        }
        if (currentId != NAV_HOME) {
            exitArmedAt = 0L
            select(NAV_HOME, focus = false)
            rail.view.post { rail.itemFor(NAV_HOME)?.requestFocus() }
            return
        }
        val now = SystemClock.uptimeMillis()
        if (exitArmedAt > 0L && now - exitArmedAt <= EXIT_WINDOW_MS) {
            exitToast?.cancel()
            finish()
            return
        }
        exitArmedAt = now
        exitToast?.cancel()
        exitToast = Toast.makeText(this, R.string.tv_r1_shell_back_again, Toast.LENGTH_SHORT).also { it.show() }
    }

    private var lastRepeat = 0L

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        // Anything but Back in between: the next Back on Home's rail asks again.
        if (event.action == KeyEvent.ACTION_DOWN && code != KeyEvent.KEYCODE_BACK) exitArmedAt = 0L
        val dpad = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        if (dpad && event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
            // Held D-pad: a steady pace the animations can keep up with (remotes repeat very fast).
            val now = SystemClock.uptimeMillis()
            if (now - lastRepeat < REPEAT_MS) return true
            lastRepeat = now
        }
        if (dpad && event.action == KeyEvent.ACTION_DOWN && !railHasFocus() && !profiles.isShowing && !overlayOpen && currentPage != null) {
            // A Compose page has the key first (it moves its own focus); what it leaves is the shell's.
            if (composePageFocused()) return composePageKey(event)
            if (pageKey(code)) return true
        }
        if (dpad && event.action == KeyEvent.ACTION_DOWN && railHasFocus() && !profiles.isShowing) {
            // The user is steering the rail now.
            wantsPageFocus = false
            if (rail.holdClosed) { rail.holdClosed = false; rail.setExpanded(true) }
        }
        // Right from the rail goes back into the page, to where you were. It never stays stuck in
        // the rail: if the page can't say where, the nearest thing on the right takes it.
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN && railHasFocus() && !profiles.isShowing) {
            val page = currentPage ?: return true
            if (page.focusDefault()) return true
            // Nothing to land on yet (rows still coming): stay here; the page takes focus when they come.
            // A Compose page only waits: a focus search into it would land on whatever it puts first.
            if (!TvShellKeys.railRightSearches(page.view is AbstractComposeView) || !page.view.requestFocus(View.FOCUS_RIGHT)) wantsPageFocus = true
            return true
        }
        // The remote's search key: Search; pressed again on Search, voice search (the field where
        // the TV has no recogniser). Not under a panel.
        if (code == KeyEvent.KEYCODE_SEARCH && !profiles.isShowing && currentPage != null) {
            if (event.action == KeyEvent.ACTION_UP && !overlayOpen) {
                val page = currentPage
                if (currentId == NAV_SEARCH && page is TvSearchPage) page.startVoice() else select(NAV_SEARCH)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * NuvioTV-style rail: Left at the start of a row (or of anything with nothing further left)
     * opens the rail on the current page; Up / Down never wander into it. True = handled.
     */
    private fun pageKey(code: Int): Boolean {
        val f = currentFocus ?: return false
        val arrow = TvShellKeys.arrow(code) ?: return false
        // Right is the page's own. Typing in a field: Left moves the cursor until it reaches the start.
        if (TvShellKeys.viewPassesFirst(arrow, cursorAfterStart = f is EditText && f.selectionStart > 0)) return false
        val dir = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            else -> View.FOCUS_DOWN
        }
        var next = f.focusSearch(dir)
        // Up / Down never go into the rail, and the rail never blocks them: its rows are as wide
        // collapsed as open, so a step down from Search's field found the rail before the results
        // (seen on the Mi TV: Down from the field did nothing). Then look within the page only.
        if (code != KeyEvent.KEYCODE_DPAD_LEFT && next != null && rail.contains(next)) {
            next = (pageHost as? android.view.ViewGroup)?.let { android.view.FocusFinder.getInstance().findNextFocus(it, f, dir) }
            if (next != null && next !== f && next.requestFocus(dir)) return true
        }
        val leaves = next == null || next === f || rail.contains(next) || !isInside(next, pageHost)
        // A card in a row: only its own row's cards count as "further left".
        val firstInRow = arrow == TvShellKeys.Arrow.LEFT && run {
            val row = f.parent as? androidx.recyclerview.widget.RecyclerView
            val horizontal = row?.layoutManager?.canScrollHorizontally() == true
            horizontal && (row!!.getChildAdapterPosition(f) == 0 || next?.parent !== row)
        }
        return when (TvShellKeys.viewRoute(arrow, leaves, firstInRow)) {
            TvShellKeys.Route.OPEN_RAIL -> {
                openRail()
                true
            }
            // Up from the top / down from the bottom: stay put.
            TvShellKeys.Route.STAY -> true
            else -> false
        }
    }

    /**
     * Focus is inside the current page and that page is Compose (its view an AbstractComposeView,
     * a TvComposePage): its keys skip the FocusFinder rules and go to Compose first.
     */
    private fun composePageFocused(): Boolean {
        val page = currentPage ?: return false
        val f = currentFocus ?: return false
        return page.view is AbstractComposeView && isInside(f, page.view)
    }

    /**
     * The shell bridge for Compose pages: Compose has the arrow first (super.dispatchKeyEvent, after
     * the held-D-pad pace). What it leaves unconsumed is the shell's ([TvShellKeys.composeRoute]):
     * Left opens the rail on the current page's item; Up / Down / Right stay put. Always consumed:
     * returning true is what stops ViewRootImpl's own focus search from carrying focus out of the
     * page (into the rail).
     */
    private fun composePageKey(event: KeyEvent): Boolean {
        val arrow = TvShellKeys.arrow(event.keyCode) ?: return super.dispatchKeyEvent(event)
        val consumed = super.dispatchKeyEvent(event)
        if (TvShellKeys.composeRoute(arrow, consumed) == TvShellKeys.Route.OPEN_RAIL) openRail()
        return true
    }

    private fun isInside(v: View, parent: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === parent) return true
            p = p.parent as? View
        }
        return false
    }

    /** [openRail], made idempotent ([TvRailOpener]). */
    private val railOpener = TvRailOpener({ railHasFocus() }) {
        wantsPageFocus = false
        rail.holdClosed = false
        rail.itemFor(currentId)?.requestFocus()
    }

    /**
     * Focus onto the current page's rail item (the rail opens with labels). Idempotent: a call while
     * one is posted (Back), or while the rail already holds focus, does nothing.
     */
    override fun openRail() {
        railOpener.open()
    }

    // ── Shell hooks for the picker (TvProfiles) ──

    /** The picker is up: the rail and the pages can't take focus under it ([blocked] false: they can again). */
    internal fun setShellBlocked(blocked: Boolean) {
        val focusability = if (blocked) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        pageHost.descendantFocusability = focusability
        rail.view.descendantFocusability = focusability
    }

    /** The backdrop and the pages under the picker: laid out either way, drawn only when it isn't over them. */
    internal fun setShellBehindDrawn(drawn: Boolean) {
        val v = if (drawn) View.VISIBLE else View.INVISIBLE
        artHost.visibility = v
        pageHost.visibility = v
    }

    /**
     * The rail lists only what the profile has: Movies / Series once it has some, Live for IPTV and
     * for a Stremio profile whose addons bring channels. (During a first import every count is 0:
     * Home says it's setting up, and the items come as the titles do.)
     */
    private suspend fun followKinds() {
        // No profile (not read yet, or none left): the rail stays as it was.
        active.map { p -> p?.let { it.id to it.isStremio } }.filterNotNull().distinctUntilChanged().flatMapLatest { (id, stremio) ->
            repo.observeKinds(id).map { counts ->
                fun has(kind: String) = counts.any { it.kind == kind && it.count > 0 }
                RailKinds(movies = has(Kind.MOVIE), series = has(Kind.SERIES), live = !stremio || has(Kind.LIVE))
            }
        }.distinctUntilChanged().collect { kinds -> rail.bindKinds(kinds) }
    }

    private data class RailKinds(val movies: Boolean, val series: Boolean, val live: Boolean)

    // ── Navigation rail ──

    private inner class Rail {
        val view = LinearLayout(this@TvMainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(36), dp(18), dp(36))
            clipChildren = false
            clipToPadding = false
        }
        private val items = LinkedHashMap<Int, LinearLayout>()
        private val labels = ArrayList<TextView>()
        private val pills = ArrayList<RevealPill>()
        private var revealAnim: android.animation.ValueAnimator? = null
        private var expanded = false
        /** Focus was parked here by the app (not the user): stay closed. */
        var holdClosed = false
        private var selected = -1
        private val avatar = ImageView(this@TvMainActivity).apply {
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(TvColors.SURFACE_HI) }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        private val profileName = tvText(16f, bold = true)

        init {
            val profile = item(NAV_PROFILE, null, "")
            profile.removeAllViews()
            profile.addView(avatar, LinearLayout.LayoutParams(dp(34), dp(34)))
            profile.addView(profileName, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(18) })
            labels += profileName
            view.addView(View(this@TvMainActivity), LinearLayout.LayoutParams(1, 0, 0.6f))
            item(NAV_SEARCH, R.drawable.tv_ic_search, getString(R.string.search))
            item(NAV_HOME, R.drawable.tv_ic_home, getString(R.string.nav_home))
            item(NAV_MOVIES, R.drawable.tv_ic_movies, getString(R.string.tv_movies))
            item(NAV_SERIES, R.drawable.tv_ic_video, getString(R.string.tv_series))
            item(NAV_LIVE, R.drawable.ic_source_iptv, getString(R.string.tv_live_title))
            item(NAV_LIBRARY, R.drawable.tv_ic_library, getString(R.string.library))
            view.addView(View(this@TvMainActivity), LinearLayout.LayoutParams(1, 0, 1f))
            item(NAV_SETTINGS, R.drawable.tv_ic_settings, getString(R.string.tv_settings))
            labels.forEach { it.alpha = 0f }
            // Shown once the profile's kinds say so (IPTV, or a Stremio addon with channels).
            items[NAV_LIVE]?.isVisible = false
        }

        private fun item(id: Int, icon: Int?, label: String): LinearLayout {
            val row = LinearLayout(this@TvMainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15), 0, dp(20), 0)
                isFocusable = true
            }
            val iv = ImageView(this@TvMainActivity).apply {
                if (icon != null) setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT3)
            }
            val tv = tvText(17f, TvColors.TEXT2, bold = true).apply { text = label }
            if (icon != null) {
                row.addView(iv, LinearLayout.LayoutParams(dp(24), dp(24)))
                row.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(20) })
                labels += tv
            }
            // Hugs the icon while the rail is closed, stretches under the label as it opens.
            val bg = RevealPill(dp(15) * 2 + dp(if (icon == null) 34 else 24))
            row.background = bg
            pills += bg
            row.setOnFocusChangeListener { _, _ -> style(id, row, iv, tv, bg, row.isFocused) }
            row.setOnClickListener {
                when {
                    id == NAV_PROFILE -> showProfiles()
                    // The page already up: to its top (Netflix / Google TV), not a reload.
                    id == currentId && currentPage != null && currentPage === pages[id] -> reselect()
                    else -> select(id)
                }
            }
            items[id] = row
            view.addView(row, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(6) })
            style(id, row, iv, tv, bg, false)
            return row
        }

        private fun style(id: Int, row: View, iv: ImageView, tv: TextView, bg: RevealPill, focused: Boolean) {
            val sel = id == selected
            bg.setColor(when {
                focused -> TvColors.FOCUS_FILL
                else -> 0
            })
            val fg = when {
                focused -> TvColors.ON_FOCUS
                sel -> TvColors.TEXT
                else -> TvColors.TEXT3
            }
            if (id != NAV_PROFILE) iv.imageTintList = android.content.res.ColorStateList.valueOf(fg)
            tv.setTextColor(if (focused) fg else if (sel) TvColors.TEXT else TvColors.TEXT2)
            if (id == NAV_PROFILE) profileName.setTextColor(if (focused) TvColors.ON_FOCUS else TvColors.TEXT)
            row.animate().scaleX(if (focused) 1.04f else 1f).scaleY(if (focused) 1.04f else 1f).setDuration(150).start()
        }

        fun setSelected(id: Int) {
            selected = id
            items.forEach { (k, row) ->
                val iv = row.getChildAt(0) as? ImageView ?: return@forEach
                val tv = row.getChildAt(1) as? TextView ?: return@forEach
                style(k, row, iv, tv, row.background as RevealPill, row.isFocused)
            }
        }

        fun itemFor(id: Int): View? = items[id]

        /** The rail lists [id] (Movies, Series and Live come and go with the profile's kinds). */
        fun shows(id: Int): Boolean = items[id]?.isVisible != false

        /** Every item drawn from its real state (focused / selected / neither). */
        fun restyle() = setSelected(selected)

        fun contains(v: View): Boolean {
            var p: View? = v
            while (p != null) {
                if (p === view) return true
                p = p.parent as? View
            }
            return false
        }

        /** Open: labels slide in and the page behind darkens; closed: just the icons. No relayout. */
        fun setExpanded(on: Boolean) {
            if (on == expanded) return
            expanded = on
            labels.forEachIndexed { i, l ->
                l.animate().cancel()
                l.animate().alpha(if (on) 1f else 0f).translationX(if (on) 0f else -dp(12).toFloat())
                    .setStartDelay(if (on) 20L + i * 12L else 0L).setDuration(if (on) 220 else 120).setInterpolator(Motion.DECELERATE).start()
            }
            dim.animate().cancel()
            dim.animate().alpha(if (on) 1f else 0f).setDuration(if (on) 220 else 180).start()
            revealAnim?.cancel()
            revealAnim = android.animation.ValueAnimator.ofFloat(pills.firstOrNull()?.reveal ?: 0f, if (on) 1f else 0f).apply {
                duration = if (on) 260 else 160
                interpolator = if (on) Motion.EMPHASIZED else Motion.ACCELERATE
                addUpdateListener { a -> val r = a.animatedValue as Float; pills.forEach { it.reveal = r } }
                start()
            }
        }

        fun bindProfile(p: PlaylistEntity?) {
            profileName.text = p?.name.orEmpty()
            avatarFor(p, avatar)
        }

        fun bindKinds(k: RailKinds) {
            items[NAV_MOVIES]?.isVisible = k.movies
            items[NAV_SERIES]?.isVisible = k.series
            items[NAV_LIVE]?.isVisible = k.live
            // The page on screen went from the rail (the profile has none of it now): Home. Posted,
            // and not under the picker (choosing a profile goes to Home anyway).
            if (!shows(currentId)) view.post {
                if (!shows(currentId) && currentPage != null && !profiles.isShowing) select(NAV_HOME)
            }
        }
    }

    /** Rail item background: a pill [collapsedWidth] wide that grows to the full row by [reveal]. */
    private class RevealPill(private val collapsedWidth: Int) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val rect = android.graphics.RectF()
        private var color = 0
        var reveal = 0f
            set(value) { field = value; invalidateSelf() }

        fun setColor(c: Int) { color = c; invalidateSelf() }

        override fun draw(canvas: android.graphics.Canvas) {
            if (color ushr 24 == 0) return
            val b = bounds
            val w = collapsedWidth + (b.width() - collapsedWidth) * reveal
            rect.set(b.left.toFloat(), b.top.toFloat(), b.left + w, b.bottom.toFloat())
            paint.color = color
            val r = b.height() / 2f
            canvas.drawRoundRect(rect, r, r, paint)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** Profile picture: a Stremio profile's avatar, or the IPTV glyph on its colours. */
    internal fun avatarFor(p: PlaylistEntity?, iv: ImageView) {
        iv.imageTintList = null
        iv.setPadding(0, 0, 0, 0)
        when {
            p == null -> iv.setImageDrawable(null)
            p.isStremio -> {
                val look = app.stremioProfiles.look(p.id)
                if (look.photo != null) iv.setImageBitmap(android.graphics.BitmapFactory.decodeFile(look.photo))
                else iv.setImageDrawable(AvatarDrawable(look.avatar, look.gradient[0], look.gradient[1]))
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
            }
            else -> {
                iv.setImageResource(R.drawable.ic_source_iptv)
                iv.imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
                iv.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(AVATAR_TOP, AVATAR_BOTTOM)).apply {
                    cornerRadius = 999f
                }
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = (iv.layoutParams?.width ?: dp(34)) / 5
                iv.setPadding(pad, pad, pad, pad)
            }
        }
    }

    /**
     * An icon inset inside its tile as one drawable. Padding the ImageView instead left a lighter
     * square behind the icon on some TVs (the content box was drawn differently from the padding).
     */
    internal fun insetIcon(res: Int, inset: Int): android.graphics.drawable.Drawable? =
        androidx.core.content.ContextCompat.getDrawable(this, res)?.mutate()?.let {
            it.setTint(TvColors.TEXT)
            android.graphics.drawable.InsetDrawable(it, inset)
        }

    companion object {
        /** Where page content starts (right of the closed rail). */
        const val CONTENT_START = 112
        private const val RAIL_EXPANDED = 260
        private const val REPEAT_MS = 85L
        /** A second Back on Home's rail within this leaves the app. */
        private const val EXIT_WINDOW_MS = 2000L

        /** The PIN being asked when the activity went ([PinGate]). */
        private const val STATE_GATE_PROFILE = "tv_pin_gate_profile"
        private const val STATE_GATE_URL = "tv_pin_gate_url"
        private const val STATE_GATE_PID = "tv_pin_gate_pid"

        const val NAV_PROFILE = 0
        const val NAV_SEARCH = 1
        const val NAV_HOME = 2
        const val NAV_MOVIES = 3
        const val NAV_SERIES = 4
        const val NAV_LIVE = 5
        const val NAV_LIBRARY = 6
        const val NAV_SETTINGS = 7

        /** Start-up marks already written (the first start in a process is the one measured). */
        private val marked = HashSet<String>()

        /** Debug builds: "tv start: [what] +N ms" since the process started (adb logcat -s Lumora-Perf). */
        internal fun mark(what: String) {
            if (!com.fahadali.lumora.BuildConfig.DEBUG || !marked.add(what)) return
            PerfLog.log("tv start: $what +${SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}ms")
        }
    }
}
