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
 * The Android TV app's one screen: the floating bar at the top ([TvTopBar]), the current page under it, and the light of
 * the title in focus filling the background ([light]: the phone's field, held still).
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
    private lateinit var field: com.fahadali.lumora.ui.lumen.BreathingField
    private lateinit var rail: TvTopBar
    private lateinit var profiles: TvProfiles
    private val pages = HashMap<Int, TvPage>()
    var currentPage: TvPage? = null
        private set
    private var currentId = NAV_HOME

    /** When Back on Home's rail item said "Press Back again to exit" (0: it hasn't, or something else happened since). */
    private var exitArmedAt = 0L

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
        com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment.pageLight = { TvLight.now }
        super.onCreate(savedInstanceState)
        // "Play on that device", from a paired phone.
        if (app.sync.player == null) app.sync.player = TvFromPhone(app)
        if (com.fahadali.lumora.BuildConfig.DEBUG) { TvNits.watch(application); TvNits.look(this) }
        pageColour()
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
        // The page's light, under any picture a page still puts up (Search's titles).
        field = com.fahadali.lumora.ui.lumen.BreathingField(this).apply {
            still = true
            // Pure black is black, right up to the glows: no haze of the title behind them.
            isVisible = !com.fahadali.lumora.data.ThemePrefs.pureBlack
        }
        artHost.addView(field, FrameLayout.LayoutParams(-1, -1))
        backdrop = TvBackdrop(artHost)
        pageHost = FrameLayout(this).apply { clipChildren = false }
        root.addView(pageHost, FrameLayout.LayoutParams(-1, -1))
        rail = TvTopBar(this) { id ->
            when {
                id == NAV_PROFILE -> showProfiles()
                id == NAV_VOICE -> TvVoice.open(this)
                id == NAV_SWITCH -> switchKind()
                // The page already up: to its top (Netflix / Google TV), not a reload.
                id == currentId && currentPage != null && currentPage === pages[id] -> reselect()
                else -> select(id)
            }
        }
        root.addView(rail.view, FrameLayout.LayoutParams(-1, dp(TvTopBar.HEIGHT_DP)))
        profiles = TvProfiles(this)
        root.addView(profiles.view, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        com.fahadali.lumora.ui.settings.WhatsNewDialog.openAll = { a -> (a as? TvMainActivity)?.let(TvAbout::changes) }
        com.fahadali.lumora.ui.settings.UpdateOffer.follow(
            this, covered = { currentPage == null || profiles.isShowing },
            free = { currentPage != null && !profiles.isShowing && !overlayOpen && !TvPinPad.isOpen },
        )
        TvReminders.follow(this, free = { !overlayOpen && !profiles.isShowing }) { ch -> TvNav.open(this, ch) }
        // Only the page colour until it's known where the app starts (the picker, or straight into
        // Home): the rail never flashes up before the picker covers it.
        rail.view.visibility = View.INVISIBLE

        // Rail opens while it has focus; coming into it lands on the current page's item.
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            val inRail = new != null && rail.contains(new)
            val wasInRail = old != null && rail.contains(old)
            if (!inRail) rail.holdClosed = false
            // Coming into the bar always lands on the current page's item. Posted: moving focus from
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
        lifecycleScope.launch {
            combine(active, playlistsFlow) { p, all -> p?.isStremio?.takeIf { kind -> all.any { it.isStremio != kind } } }
                .distinctUntilChanged().collect { rail.bindSwitch(toIptv = it) }
        }
        lifecycleScope.launch { followKinds() }
        // Not again after the app was recreated (process death): the restored player came back.
        val fresh = savedInstanceState == null
        if (fresh && !hear(intent)) handleLink(intent)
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
        // From the map over a title or a grid.
        if (intent.hasExtra(TvMap.EXTRA_GO)) {
            go(intent.getIntExtra(TvMap.EXTRA_GO, NAV_HOME), intent.getStringExtra(TvMap.EXTRA_GO_GROUP), intent.getBooleanExtra(TvMap.EXTRA_GO_VOICE, false))
            // A genre's grid, over its tab. Ours only: this activity can be started from outside.
            androidx.core.content.IntentCompat.getParcelableExtra(intent, TvMap.EXTRA_GO_GRID, Intent::class.java)
                ?.takeIf { it.component == android.content.ComponentName(this, TvGridActivity::class.java) }
                ?.let(::startActivity)
            return
        }
        if (hear(intent)) return
        handleLink(intent)
        lifecycleScope.launch { resumeFromHome(intent) }
    }

    /** Something said: over another screen of ours, or to the TV's assistant. True: it is being done. */
    private fun hear(intent: Intent?): Boolean {
        val (said, spoken) = TvVoiceAct.said(intent) ?: return false
        lifecycleScope.launch {
            // Started by it: once the profile is in and a page is up.
            active.filterNotNull().first()
            while (currentPage == null || profiles.isShowing) kotlinx.coroutines.delay(200)
            TvVoiceAct.run(this@TvMainActivity, listOf(said), spoken)
        }
        return true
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
        backTo?.let { nav ->
            backTo = null
            if (last != null) {
                // Straight there: through Home, Home took the focus back a moment later.
                useProfile(last)
                rail.view.visibility = View.VISIBLE
                profiles.hide()
                select(nav)
                return
            }
        }
        if (last != null && (!ask || list.size == 1) && !app.profileLock.isLocked(last.id)) {
            mark("picker skipped")
            enter(last)
            return
        }
        profiles.show(first = true)
        if (last != null) prebuildHome()
    }

    /** Asked for in Settings: with IPTV, the TV is on at once, on the channel watched last. Once per start of the app. */
    private fun startOnLast(p: PlaylistEntity) {
        if (startedOnLast || p.isStremio || !com.fahadali.lumora.ui.settings.SettingsKeys.TV_START_LAST.get(settings.prefs)) return
        startedOnLast = true
        lifecycleScope.launch {
            val ch = repo.observeRecentChannels(p.id).first().firstOrNull { it.kind == Kind.LIVE } ?: return@launch
            if (active.value?.id == p.id && !overlayOpen) TvNav.open(this@TvMainActivity, ch)
        }
    }

    private var startedOnLast = false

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
                this, pinFace(target, getString(R.string.tv_r3_shell_pin_resume), phone = true),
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
            pages.values.forEach { (it as? TvHomePage)?.scrollToTop() }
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
            TvNotice.show(this, R.string.tv_r1_shell_no_file_picker, long = true)
        }
    }

    // ── Pages ──

    private fun page(id: Int): TvPage = pages.getOrPut(id) {
        val src = TvRowsSource(this)
        when (id) {
            NAV_SEARCH -> TvSearchPage(this)
            NAV_MOVIES -> TvHomePage(this, src, Kind.MOVIE)
            NAV_SERIES -> TvHomePage(this, src, Kind.SERIES)
            NAV_LIVE -> TvLivePage(this)
            NAV_LIBRARY -> TvHomePage(this, src, null, library = true)
            NAV_SETTINGS -> TvSettingsPage(this)
            else -> TvHomePage(this, src, null)
        }.also {
            // Home and its kin place themselves under the bar (they slide); the others start below it.
            val top = if (it is TvHomePage) 0 else dp(TvTopBar.HEIGHT_DP - PAGE_LIFT)
            pageHost.addView(it.view, FrameLayout.LayoutParams(-1, -1).apply { topMargin = top })
            it.view.isVisible = false
        }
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
            next.view.fadesWhole()
            next.view.alpha = 0f
            next.view.translationY = dp(18).toFloat()
            next.view.animate().alpha(1f).translationY(0f).setStartDelay(60).setDuration(320).setInterpolator(Motion.DECELERATE).start()
            next.onShown()
        }
        if (focus) next.view.post {
            // Another page came up meanwhile: the focus is its.
            if (currentPage !== next) return@post
            if (next.focusDefault()) {
                wantsPageFocus = false
            } else {
                // Nothing to focus yet (rows still loading): park on the rail, closed, and hand focus
                // to the page as soon as it has something (TvHomePage asks via [wantsPageFocus]).
                wantsPageFocus = true
                rail.holdClosed = true
                rail.itemFor(id)?.requestFocus()
            }
        }
    }

    /** OK on the tab of the page already up: the page goes back to its top / first item. */
    private fun reselect() {
        val page = currentPage ?: return
        wantsPageFocus = false
        rail.holdClosed = false
        if (page.onReselect()) return
        // Posted: this runs from the rail item's click, never move focus in the middle of it.
        page.view.post { if (!page.focusDefault()) wantsPageFocus = true }
    }

    /** Another look (Pure black, the app's colour): every page is made again in it, and Settings is back where it was. */
    fun relook() {
        keepSettings()
        recreate()
    }

    /** Android is about to make the app again (another language): Settings comes back. */
    fun keepSettings() {
        backTo = NAV_SETTINGS
    }

    // ── The map (hold Back: TvMap) ──

    /** The tab on screen. */
    val tab: Int get() = currentId

    private val backHold = TvBackHold { openMap() }

    private fun openMap(): Boolean = currentPage != null && !profiles.isShowing && !overlayOpen && TvMap.open(this)

    /** [nav]'s page on screen, the focus left alone (the map is still over it). */
    fun show(nav: Int) {
        if (nav != currentId) select(nav, focus = false)
    }

    /** [nav]'s page with the focus: one of its channel groups, the microphone, its top ([top]), or where it was left. */
    fun go(nav: Int, group: String? = null, voice: Boolean = false, top: Boolean = false) {
        if (currentPage == null || profiles.isShowing) return
        show(nav)
        wantsPageFocus = false
        val page = currentPage
        when {
            group != null && page is TvLivePage -> page.openGroup(group)
            voice && page is TvSearchPage -> page.startVoice()
            top -> reselect()
            else -> {
                focusPage()
                // A page that was away is laid out only now: once more when it is.
                if (wantsPageFocus) page?.view?.post { if (currentPage === page && wantsPageFocus && page.focusDefault()) wantsPageFocus = false }
            }
        }
    }

    /** The page on screen takes the focus where it starts; still loading: as soon as it can. */
    fun focusPage() {
        val page = currentPage ?: return
        if (profiles.isShowing) return
        wantsPageFocus = !page.focusDefault()
        // Nothing on it to land on (an empty library, rows still coming): its own tab, lit, never whatever had it before.
        if (wantsPageFocus) {
            rail.holdClosed = false
            rail.itemFor(currentId)?.requestFocus()
        }
    }

    /** The light is the app's: a title page or the player over this one had its own. */
    override fun onStart() {
        super.onStart()
        if (currentPage != null) putLight()
    }

    override fun onResume() {
        super.onResume()
        if (currentPage != null) putLight()
        rest.start()
    }

    override fun onPause() {
        rest.stop()
        super.onPause()
    }

    /**
     * Only while this page is the one on screen: the sources close a moment after the player is up, and gave the film's
     * colour back to Home's. What is skipped here is put on when the page comes back.
     */
    fun wearLight() {
        if (onTop()) putLight()
    }

    private fun onTop() = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)

    private fun putLight() {
        // The people's page is up: its light, whatever the page under it wears.
        if (profiles.isShowing) return profiles.wearAgain()
        TvLight.set(lightShown)
        TvFocus.relight()
    }

    private var lightOf: com.fahadali.lumora.ui.lumen.ArtPalette? = null
    private var lightShown: com.fahadali.lumora.ui.lumen.ArtPalette? = null

    /** The page wears [p]'s light: its field behind everything, and what lights up on it. Null: Lumora's own. */
    fun light(p: com.fahadali.lumora.ui.lumen.ArtPalette?, backdrop: String?, poster: String?) {
        if (p !== lightOf || p == null) {
            lightOf = p
            lightShown = p?.takeIf { com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(this) }?.let(TvLight::field)
        }
        val shown = lightShown
        if (!profiles.isShowing && onTop()) {
            TvLight.set(shown)
            TvFocus.relight()
        }
        // A page in the accent's colour takes no picture: its other colours are what the accent was chosen over.
        val own = shown != null && shown === p
        field.show(shown ?: TvLight.resting, backdrop.takeIf { own }, poster.takeIf { own })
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
        settings.prefs.edit().putLong(if (p.isStremio) KEY_LAST_STREMIO else KEY_LAST_IPTV, p.id).apply()
        if (p.isStremio) app.stremioProfiles.lastProfile = p.id
    }

    /** Over to the other kind, Stremio or IPTV: the profile of it used last (its PIN first when it has one). False: there is none. */
    fun switchKind(): Boolean {
        val stremio = active.value?.isStremio ?: return false
        val others = playlistsFlow.value.filter { it.isStremio != stremio }
        val last = settings.prefs.getLong(if (stremio) KEY_LAST_IPTV else KEY_LAST_STREMIO, -1)
        choose(others.firstOrNull { it.id == last } ?: others.firstOrNull() ?: return false)
        return true
    }

    /** The bar has [nav] for this profile. */
    fun shows(nav: Int): Boolean = rail.shows(nav)

    /** Opens a playlist / profile: Home, and a first import if it was never loaded. */
    fun enter(p: PlaylistEntity, forceSignIn: Boolean = false) {
        mark("profile chosen")
        useProfile(p)
        if (p.updatedAt == 0L && p.id !in refreshing.value) RefreshScheduler.refreshNow(this, p.id)
        // Pages built for another profile start from the top.
        pages.values.forEach { (it as? TvHomePage)?.scrollToTop() }
        rail.view.visibility = View.VISIBLE
        profiles.hide()
        select(NAV_HOME)
        startOnLast(p)
        if (p.isStremio) {
            val offered = "tv_stremio_offered_${p.id}"
            // One that came from a paired phone was asked there (data/sync/SyncPeople).
            val settled = settings.prefs.getBoolean(offered, false) || settings.prefs.getBoolean("stremio_signin_offered_${p.id}", false)
            if (app.stremioFor(p.id).accountEmail == null && (forceSignIn || !settled)) {
                settings.prefs.edit().putBoolean(offered, true).apply()
                // A QR code to scan, not an email + password typed with the remote.
                TvStremioLink.show(this, p.id, beforeRefresh = { nameFromAccount(p.id) })
            }
        }
    }

    fun showProfiles() = profiles.show(first = false)

    /** Its name, PIN and Delete (Settings; also held on its tile). */
    fun editProfile(p: PlaylistEntity) = profiles.edit(p)

    /** Its picture (Settings; also in its menu). */
    fun editPicture(p: PlaylistEntity) = profiles.picture(p)

    /** [p] looks different now: the bar shows it. */
    fun lookChanged(p: PlaylistEntity) {
        if (p.id == active.value?.id) rail.bindProfile(p)
        (currentPage as? TvSettingsPage)?.onShown()
    }

    // ── Profile PINs (R3-16, T18: the phone's per-profile lock, asked on the TV too) ──

    /** OK on [p] in Who's watching: its PIN first when it is locked. */
    internal fun choose(p: PlaylistEntity) {
        if (!app.profileLock.isLocked(p.id)) return enter(p)
        if (TvPinPad.isOpen) return
        gate = PinGate(p.id)
        TvPinPad.ask(
            this, pinFace(p, getString(R.string.tv_r3_shell_pin_enter), phone = true),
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
     * doors (Rename, Delete, Edit login, Change / Remove PIN, Open from Settings) go through. [phone]: a paired phone may
     * open it too; only for going in, what changes the profile wants the PIN.
     */
    fun unlockThen(p: PlaylistEntity, subtitle: Int = R.string.tv_r3_shell_pin_enter, phone: Boolean = false, then: () -> Unit) {
        if (!app.profileLock.isLocked(p.id)) return then()
        if (TvPinPad.isOpen) return
        TvPinPad.ask(this, pinFace(p, getString(subtitle), phone), check = { app.profileLock.check(p.id, it) }, onOk = then, onCancel = { refocus(p) })
    }

    /** The pad's head for [p]: its picture (as on its tile) and name, and what to do. */
    private fun pinFace(p: PlaylistEntity, subtitle: String, phone: Boolean = false) = TvPinPad.Face(p.name, subtitle, p.id.takeIf { phone }) { iv -> avatarFor(p, iv) }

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
        TvNotice.show(this, line)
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
            TvNotice.gone(this)
            finish()
            return
        }
        exitArmedAt = now
        TvNotice.show(this, R.string.tv_r1_shell_back_again)
    }

    private var lastRepeat = 0L

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = com.fahadali.lumora.tv.TvSound.key(this, event) { keys(event) }

    /** The titles of the page in front, else Home's. */
    private val rest by lazy {
        TvRest(this) { (currentPage as? TvHomePage)?.titles?.ifEmpty { null } ?: (pages[NAV_HOME] as? TvHomePage)?.titles.orEmpty() }
    }

    /** Nothing is open that waits for an answer, and this page is the one on screen. */
    fun mayRest(): Boolean = onTop() && currentPage != null && !profiles.isShowing && !overlayOpen && hasWindowFocus()

    private fun keys(event: KeyEvent): Boolean {
        if (rest.key(event)) return true
        if (backHold.key(event)) return true
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_MENU && event.repeatCount == 0 && openMap()) return true
            if (TvMap.isOpen(this)) return super.dispatchKeyEvent(event)
            TvMap.hint(this, code == KeyEvent.KEYCODE_DPAD_DOWN)
        }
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
            rail.holdClosed = false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { rail.move(-1); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { rail.move(1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> return true
            }
        }
        // Down from the bar goes back into the page, to where you were. It never stays stuck in
        // the bar: if the page can't say where, the nearest thing below takes it.
        if (code == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN && railHasFocus() && !profiles.isShowing) {
            // On another page's tab: Down is into that page, not back to the one behind.
            if (event.repeatCount == 0 && rail.opensFocused()) return true
            val page = currentPage ?: return true
            if (page.focusDefault()) return true
            // Nothing to land on yet (rows still coming): stay here; the page takes focus when they come.
            // A Compose page only waits: a focus search into it would land on whatever it puts first.
            if (!TvShellKeys.barDownSearches(page.view is AbstractComposeView) || !page.view.requestFocus(View.FOCUS_DOWN)) wantsPageFocus = true
            return true
        }
        // The remote's search key speaks (Search, where the TV has no recogniser). Not under a panel.
        if (code == KeyEvent.KEYCODE_SEARCH && !profiles.isShowing && currentPage != null) {
            if (event.action == KeyEvent.ACTION_UP && !overlayOpen) {
                if (TvVoice.available(this)) TvVoice.open(this) else select(NAV_SEARCH)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Up from the top of the page goes to the bar, on the page's own tab; nothing else wanders into it. True = handled. */
    private fun pageKey(code: Int): Boolean {
        val f = currentFocus ?: return false
        val arrow = TvShellKeys.arrow(code) ?: return false
        if (currentPage?.onArrow(arrow) == true) return true
        // Typing in a field: Left and Right move the cursor until it reaches that end.
        if (TvShellKeys.viewPassesFirst(arrow, cursorAfterStart = f is EditText && f.selectionStart > 0,
                cursorBeforeEnd = f is EditText && f.selectionEnd < f.length())) return false
        val dir = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            else -> View.FOCUS_DOWN
        }
        var next = f.focusSearch(dir)
        // Right from a row's last card: nothing. Not the bar, and not another row's card further right.
        if (arrow == TvShellKeys.Arrow.RIGHT) {
            val row = rowOf(f)
            if (row != null && (next == null || !isInside(next, row))) return true
        }
        // The bar is looked into only when the page has nothing further that way.
        if (next != null && rail.contains(next)) {
            next = (pageHost as? android.view.ViewGroup)?.let { android.view.FocusFinder.getInstance().findNextFocus(it, f, dir) }
            if (next != null && next !== f && next.requestFocus(dir)) return true
        }
        val leaves = next == null || next === f || rail.contains(next) || !isInside(next, pageHost)
        // A card in a row: only its own row's cards count as "further left".
        val rowEnds = arrow == TvShellKeys.Arrow.LEFT && run {
            val row = f.parent as? androidx.recyclerview.widget.RecyclerView
            val horizontal = row?.layoutManager?.canScrollHorizontally() == true
            horizontal && (row!!.getChildAdapterPosition(f) == 0 || next?.parent !== row)
        }
        return when (TvShellKeys.viewRoute(arrow, leaves, rowEnds)) {
            TvShellKeys.Route.OPEN_RAIL -> {
                openRail()
                true
            }
            // At the page's edge: stay put.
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
     * Up goes to the bar on the current page's tab; Left / Down / Right stay put. Always consumed:
     * returning true is what stops ViewRootImpl's own focus search from carrying focus out of the
     * page (into the rail).
     */
    private fun composePageKey(event: KeyEvent): Boolean {
        val arrow = TvShellKeys.arrow(event.keyCode) ?: return super.dispatchKeyEvent(event)
        val consumed = super.dispatchKeyEvent(event)
        if (TvShellKeys.composeRoute(arrow, consumed) == TvShellKeys.Route.OPEN_RAIL) openRail()
        return true
    }

    /** The sideways list [v] is a card of (or in a card of), inside the page. */
    private fun rowOf(v: View): androidx.recyclerview.widget.RecyclerView? {
        var p = v.parent as? View
        while (p != null && p !== pageHost) {
            if (p is androidx.recyclerview.widget.RecyclerView) return p.takeIf { it.layoutManager?.canScrollHorizontally() == true }
            p = p.parent as? View
        }
        return null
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
        }.distinctUntilChanged().collect { k ->
            rail.bindKinds(k.movies, k.series, k.live)
            TvMap.kinds = Triple(k.movies, k.series, k.live)
            // The page on screen went from the bar (the profile has none of it now): Home. Posted, and not under the
            // picker (choosing a profile goes to Home anyway).
            if (!rail.shows(currentId)) rail.view.post {
                if (!rail.shows(currentId) && currentPage != null && !profiles.isShowing) select(NAV_HOME)
            }
        }
    }

    private data class RailKinds(val movies: Boolean, val series: Boolean, val live: Boolean)

    /** Photos already read, by file and when it was written: the top bar's picture is made again with every colour of the page. */
    private val faces = HashMap<String, android.graphics.Bitmap>()

    /**
     * A profile's picture, drawn whole ([AvatarDrawable]: its shape, tones, rim, sign or photo). A playlist has one too: its first letter
     * until something else is chosen. [light]: in another colour than its own (the page's, in the top bar: one light on a screen).
     */
    internal fun avatarFor(p: PlaylistEntity?, iv: ImageView, light: Int? = null) {
        iv.imageTintList = null
        iv.setPadding(0, 0, 0, 0)
        iv.background = null
        iv.foreground = null
        // It draws its own shape: nothing cuts it.
        iv.clipToOutline = false
        iv.scaleType = ImageView.ScaleType.FIT_XY
        if (p == null) return iv.setImageDrawable(null)
        val look = app.stremioProfiles.look(p.id, p.name)
        val photo = look.photo?.let { path ->
            val key = path + "|" + java.io.File(path).lastModified()
            faces[key] ?: android.graphics.BitmapFactory.decodeFile(path)?.also { faces[key] = it }
        }
        iv.setImageDrawable(AvatarDrawable.of(if (light != null) look.copy(color = light) else com.fahadali.lumora.ui.main.ProfileLight.worn(look), photo = photo))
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
        /** Where page content starts (the overscan margin; the bar is at the top). */
        const val CONTENT_START = 48
        /** Search, Live and Settings bring some room of their own at the top: they start this much higher (dp). */
        const val PAGE_LIFT = 24
        private const val REPEAT_MS = 85L
        /** A second Back on Home's rail within this leaves the app. */
        private const val EXIT_WINDOW_MS = 2000L

        /** The PIN being asked when the activity went ([PinGate]). */
        private const val STATE_GATE_PROFILE = "tv_pin_gate_profile"
        private const val STATE_GATE_URL = "tv_pin_gate_url"
        private const val STATE_GATE_PID = "tv_pin_gate_pid"

        /** The page to come back to after [relook]. */
        private var backTo: Int? = null

        const val NAV_PROFILE = 0
        const val NAV_SEARCH = 1
        const val NAV_HOME = 2
        const val NAV_MOVIES = 3
        const val NAV_SERIES = 4
        const val NAV_LIVE = 5
        const val NAV_LIBRARY = 6
        const val NAV_SETTINGS = 7
        /** The bar's two that aren't pages: the microphone, and over to IPTV or Stremio. */
        const val NAV_VOICE = 8
        const val NAV_SWITCH = 9
        private const val KEY_LAST_STREMIO = "tv_last_stremio"
        private const val KEY_LAST_IPTV = "tv_last_iptv"

        /** Start-up marks already written (the first start in a process is the one measured). */
        private val marked = HashSet<String>()

        /** Debug builds: "tv start: [what] +N ms" since the process started (adb logcat -s Lumora-Perf). */
        internal fun mark(what: String) {
            if (!com.fahadali.lumora.BuildConfig.DEBUG || !marked.add(what)) return
            PerfLog.log("tv start: $what +${SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}ms")
        }
    }
}
